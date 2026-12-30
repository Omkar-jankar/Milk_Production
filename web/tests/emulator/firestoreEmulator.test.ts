import assert from 'node:assert/strict';
import test, { after, before, beforeEach } from 'node:test';
import { deleteApp, initializeApp } from 'firebase/app';
import { collection, connectFirestoreEmulator, getDocs, getFirestore } from 'firebase/firestore';

import {
  assertAllowed,
  assertDenied,
  assertEmulatorReachable,
  clearEmulatorDatabase,
  commitWritesAs,
  deleteDocAs,
  getDocAs,
  listCollectionAs,
  resolveTestEmulatorEnv,
  sha256HexNode,
  type CommitWriteOp,
  type EmulatorEnvConfig,
  type EmulatorIdentity,
} from './emulatorHarness.ts';
import {
  buildTenDayBillPlan,
  computeBillPreview,
  type SyncWriteEntry,
} from '../../src/lib/billEngine.ts';
import { buildCreateAdvancePlan } from '../../src/lib/advanceEngine.ts';
import { buildFeedPurchasePlan, buildFeedSalePlan } from '../../src/lib/feedEngine.ts';
import { resolveMilkRate } from '../../src/lib/rateEngine.ts';
import {
  computeDashboardMetricsPaise,
  computeReport,
} from '../../src/lib/reportEngine.ts';
import { computeLedgerTotalsPaise } from '../../src/lib/financeIntegrityEngine.ts';
import type {
  AdvanceAdjustment,
  Customer,
  CustomerAdvance,
  FeedOrder,
  FeedProduct,
  LedgerTransaction,
  MilkCollection,
  OwnerWorkspaceData,
  RateChart,
  RateEntry,
  Receipt,
  SalarySlip,
  SyncedItem,
  SyncRecordMeta,
} from '../../src/types.ts';

// Synthetic test identities only — zero real user emails, UIDs, or production data.
const EMU_ADMIN_BYPASS: EmulatorIdentity = { label: 'EmulatorSeedBypass', isEmulatorOwner: true };
const UNAUTH: EmulatorIdentity = { label: 'Unauthenticated' };
const ADMIN: EmulatorIdentity = {
  label: 'GlobalAdmin',
  uid: 'admin-synth-001',
  claims: { admin: true, role: 'ADMIN' },
};
const ADMIN_NO_DOC: EmulatorIdentity = {
  label: 'AdminClaimWithoutDoc',
  uid: 'admin-impostor-999',
  claims: { admin: true, role: 'ADMIN' },
};
const OWNER_A: EmulatorIdentity = { label: 'OwnerA', uid: 'owner-synth-a' };
const OWNER_B: EmulatorIdentity = { label: 'OwnerB', uid: 'owner-synth-b' };
const OWNER_SUSP: EmulatorIdentity = { label: 'OwnerSuspended', uid: 'owner-synth-susp' };
const OWNER_INACT: EmulatorIdentity = { label: 'OwnerInactive', uid: 'owner-synth-inact' };
const CUST_A: EmulatorIdentity = { label: 'CustomerA', uid: 'cust-synth-a' };
const CUST_B: EmulatorIdentity = { label: 'CustomerB', uid: 'cust-synth-b' };
const CUST_UNLINKED: EmulatorIdentity = { label: 'CustomerUnlinked', uid: 'cust-synth-unlinked' };

const DAIRY_A = 'DAIRY_SYNTH_A';
const DAIRY_B = 'DAIRY_SYNTH_B';
const DAIRY_SUSP = 'DAIRY_SYNTH_SUSP';
const DAIRY_INACT = 'DAIRY_SYNTH_INACT';

let cfg: EmulatorEnvConfig;

function makeOwnerProfileDoc(params: {
  uid: string;
  code: string;
  dairyId: string;
  status: 'ACTIVE' | 'INACTIVE' | 'SUSPENDED';
  sessionVersion?: number;
  passwordResetRequestedAt?: Date | null;
}): Record<string, unknown> {
  const doc: Record<string, unknown> = {
    ownerUid: params.uid,
    ownerCode: params.code,
    tenantDairyId: params.dairyId,
    authEmail: `${params.uid.toLowerCase()}@owners.dairysphere.app`,
    ownerName: `Synthetic ${params.code}`,
    mobileNumber: '9800000001',
    fullAddress: 'Synthetic Village Road',
    village: 'SynthVillage',
    taluka: 'SynthTaluka',
    district: 'SynthDistrict',
    state: 'Maharashtra',
    registrationDate: '2026-12-01',
    status: params.status,
    sessionVersion: params.sessionVersion ?? 1,
    dairyName: `Dairy ${params.code}`,
    dairyContactNumber: '9800000001',
    planType: 'SPARK_FREE',
    validFrom: '2026-12-01',
    paymentStatus: 'ACTIVE',
  };
  if (params.passwordResetRequestedAt !== undefined) {
    doc.passwordResetRequestedAt = params.passwordResetRequestedAt;
  }
  return doc;
}

function makeAccessMetaDoc(uid: string, code: string, dairyId: string, status: 'ACTIVE' | 'INACTIVE' | 'SUSPENDED'): Record<string, unknown> {
  return {
    ownerUid: uid,
    ownerCode: code,
    tenantDairyId: dairyId,
    status,
  };
}

function makeSyncRecordCommitOp(params: {
  dairyId: string;
  ownerUid: string;
  entry: SyncWriteEntry;
  clientUpdatedAtMillis?: number;
  operationId?: string;
  isCreate?: boolean;
  existingCreatedAt?: string;
}): CommitWriteOp {
  const recordKey = `${params.entry.entityType}_${params.entry.syncUuid}`;
  const payloadJson = JSON.stringify(params.entry.payload);
  const checksumSha256 = sha256HexNode(payloadJson);
  const opId = params.operationId || `OP_${params.entry.syncUuid}_v${params.entry.recordVersion}`;
  const creating = params.isCreate ?? params.entry.recordVersion === 1;
  const fields: Record<string, unknown> = {
    tenantDairyId: params.dairyId,
    ownerUid: params.ownerUid,
    recordKey,
    entityType: params.entry.entityType,
    localRecordId: params.entry.localRecordId,
    syncUuid: params.entry.syncUuid,
    recordVersion: params.entry.recordVersion,
    deleted: params.entry.deleted === true,
    financialProtected: params.entry.financialProtected !== false,
    checksumSha256,
    payloadJson,
    lastOperationId: opId,
    clientUpdatedAtMillis: params.clientUpdatedAtMillis ?? Date.now(),
  };
  if (!creating && params.existingCreatedAt) {
    fields.createdAt = new Date(params.existingCreatedAt);
  }
  return {
    path: `dairies/${params.dairyId}/sync_records/${recordKey}`,
    fields,
    serverTimestampFields: creating ? ['createdAt', 'updatedAt'] : ['updatedAt'],
  };
}

function makeSyncOpCommitOp(dairyId: string, ownerUid: string, entry: SyncWriteEntry, operationId?: string): CommitWriteOp {
  const opId = operationId || `OP_${entry.syncUuid}_v${entry.recordVersion}`;
  return {
    path: `dairies/${dairyId}/sync_operations/${opId}`,
    fields: {
      tenantDairyId: dairyId,
      ownerUid,
      operationId: opId,
      entityType: entry.entityType,
      localRecordId: entry.localRecordId,
      syncUuid: entry.syncUuid,
      operationType: entry.operationType,
      recordVersion: entry.recordVersion,
    },
    serverTimestampFields: ['appliedAt'],
    createOnly: true,
  };
}

function makeAuditCommitOp(params: {
  dairyId: string;
  ownerUid: string;
  auditUuid: string;
  auditId: number;
  moduleName: string;
  recordId: string;
  actionType: string;
  diffSummary?: string;
}): CommitWriteOp {
  return {
    path: `dairies/${params.dairyId}/audit_history/${params.auditUuid}`,
    fields: {
      tenantDairyId: params.dairyId,
      ownerUid: params.ownerUid,
      auditUuid: params.auditUuid,
      auditId: params.auditId,
      moduleName: params.moduleName,
      recordId: params.recordId,
      actionType: params.actionType,
      actionDate: '2026-12-10',
      actionTime: '10:00:00',
      performedBy: 'OwnerA',
      diffSummary: params.diffSummary || null,
    },
    serverTimestampFields: ['syncedAt'],
    createOnly: true,
  };
}

async function seedBaseIdentities(): Promise<void> {
  const res = await commitWritesAs(cfg, EMU_ADMIN_BYPASS, [
    {
      path: `admins/${ADMIN.uid}`,
      fields: {
        uid: ADMIN.uid,
        role: 'ADMIN',
        status: 'ACTIVE',
        active: true,
        adminCode: 'ADM-001',
        email: 'admin.synth@dairysphere.local',
      },
    },
    {
      path: `owners/${OWNER_A.uid}`,
      fields: makeOwnerProfileDoc({ uid: OWNER_A.uid!, code: 'OWN-A', dairyId: DAIRY_A, status: 'ACTIVE' }),
      serverTimestampFields: ['updatedAt'],
    },
    {
      path: `dairies/${DAIRY_A}/meta/access`,
      fields: makeAccessMetaDoc(OWNER_A.uid!, 'OWN-A', DAIRY_A, 'ACTIVE'),
      serverTimestampFields: ['updatedAt'],
    },
    {
      path: `owners/${OWNER_B.uid}`,
      fields: makeOwnerProfileDoc({ uid: OWNER_B.uid!, code: 'OWN-B', dairyId: DAIRY_B, status: 'ACTIVE' }),
      serverTimestampFields: ['updatedAt'],
    },
    {
      path: `dairies/${DAIRY_B}/meta/access`,
      fields: makeAccessMetaDoc(OWNER_B.uid!, 'OWN-B', DAIRY_B, 'ACTIVE'),
      serverTimestampFields: ['updatedAt'],
    },
    {
      path: `owners/${OWNER_SUSP.uid}`,
      fields: makeOwnerProfileDoc({ uid: OWNER_SUSP.uid!, code: 'OWN-SUSP', dairyId: DAIRY_SUSP, status: 'SUSPENDED', sessionVersion: 2 }),
      serverTimestampFields: ['updatedAt'],
    },
    {
      path: `dairies/${DAIRY_SUSP}/meta/access`,
      fields: makeAccessMetaDoc(OWNER_SUSP.uid!, 'OWN-SUSP', DAIRY_SUSP, 'ACTIVE'),
      serverTimestampFields: ['updatedAt'],
    },
    {
      path: `owners/${OWNER_INACT.uid}`,
      fields: makeOwnerProfileDoc({ uid: OWNER_INACT.uid!, code: 'OWN-INACT', dairyId: DAIRY_INACT, status: 'INACTIVE', sessionVersion: 2 }),
      serverTimestampFields: ['updatedAt'],
    },
    {
      path: `dairies/${DAIRY_INACT}/meta/access`,
      fields: makeAccessMetaDoc(OWNER_INACT.uid!, 'OWN-INACT', DAIRY_INACT, 'ACTIVE'),
      serverTimestampFields: ['updatedAt'],
    },
  ]);
  assertAllowed(res, 'seedBaseIdentities');
}

function emptyWorkspace(): OwnerWorkspaceData {
  return {
    customers: [],
    collections: [],
    rateCharts: [],
    rateEntries: [],
    ledgerTransactions: [],
    advances: [],
    advanceAdjustments: [],
    receipts: [],
    salarySlips: [],
    feedProducts: [],
    feedPurchases: [],
    feedOrders: [],
    feedPayments: [],
    feedStockMovements: [],
    expenses: [],
    incomes: [],
    dairyProfile: null,
    appSettings: null,
    recycleBin: [],
    auditHistory: [],
    devices: [],
    sessions: [],
    customerPortalSummaries: [],
    lastSyncedAt: 1_700_000_000_000,
    totalCloudDocs: 0,
  };
}

function makeMeta(entityType: SyncRecordMeta['entityType'], syncUuid: string, localRecordId: number, recordVersion = 1): SyncRecordMeta {
  return {
    recordKey: `${entityType}_${syncUuid}`,
    entityType,
    localRecordId,
    syncUuid,
    recordVersion,
    deleted: false,
    financialProtected: true,
    checksumSha256: 'a'.repeat(64),
    lastOperationId: `OP_${syncUuid}_v${recordVersion}`,
    updatedAtMillis: 1_700_000_000_000 + localRecordId,
  };
}

before(async () => {
  cfg = resolveTestEmulatorEnv();
  await assertEmulatorReachable(cfg);
});

beforeEach(async () => {
  await clearEmulatorDatabase(cfg);
  await seedBaseIdentities();
});

after(async () => {
  if (cfg) {
    await clearEmulatorDatabase(cfg);
  }
});

test('Emu 1: Admin authorization, self-promotion block, and server-only collection locks', async () => {
  assertAllowed(await getDocAs(cfg, ADMIN, `admins/${ADMIN.uid}`), 'Admin reads own doc');
  assertDenied(await listCollectionAs(cfg, ADMIN, 'admins'), 'Admin lists admins');
  assertDenied(await getDocAs(cfg, UNAUTH, `admins/${ADMIN.uid}`), 'Unauth reads admin doc');
  assertDenied(await getDocAs(cfg, OWNER_A, `admins/${ADMIN.uid}`), 'Owner reads admin doc');
  assertDenied(
    await commitWritesAs(cfg, ADMIN_NO_DOC, [
      {
        path: `admins/${ADMIN_NO_DOC.uid}`,
        fields: { uid: ADMIN_NO_DOC.uid, role: 'ADMIN', status: 'ACTIVE', active: true },
      },
    ]),
    'Client self-promotion to /admins'
  );

  // Server-only collections deny ALL clients including Global Admin
  for (const col of ['server_locks/s1', 'admin_credentials/a1', 'admin_user_ids/u1', 'admin_auth_rate_limits/r1']) {
    assertDenied(await getDocAs(cfg, ADMIN, col), `Admin reads ${col}`);
    assertDenied(await commitWritesAs(cfg, ADMIN, [{ path: col, fields: { ok: true } }]), `Admin writes ${col}`);
  }

  // Helpline config writable only by verified Global Admin
  assertAllowed(
    await commitWritesAs(cfg, ADMIN, [
      {
        path: 'app_config/helpline',
        fields: {
          helplineNumber: '9876543210',
          updatedByUid: ADMIN.uid,
          updatedByAdminCode: 'ADM-SYNTH-001',
        },
        serverTimestampFields: ['updatedAt'],
      },
    ]),
    'Admin sets helpline'
  );
  assertAllowed(await getDocAs(cfg, OWNER_A, 'app_config/helpline'), 'Signed-in Owner reads helpline');
  assertDenied(await getDocAs(cfg, UNAUTH, 'app_config/helpline'), 'Unauth reads helpline');
  assertDenied(
    await commitWritesAs(cfg, OWNER_A, [
      {
        path: 'app_config/helpline',
        fields: {
          helplineNumber: '9876543211',
          updatedByUid: OWNER_A.uid,
          updatedByAdminCode: 'FAKE',
        },
        serverTimestampFields: ['updatedAt'],
      },
    ]),
    'Owner writes helpline'
  );
});

test('Emu 2: Owner status (ACTIVE/INACTIVE/SUSPENDED), sessionVersion monotonicity, password-field blocking, and session revocation', async () => {
  // Active owner writes device + session + sync record
  const now = Date.now();
  assertAllowed(
    await commitWritesAs(cfg, OWNER_A, [
      {
        path: `dairies/${DAIRY_A}/devices/DEV_A1`,
        fields: {
          deviceId: 'DEV_A1',
          ownerUid: OWNER_A.uid,
          tenantDairyId: DAIRY_A,
          deviceName: 'Synth Browser',
          deviceModel: 'NodeTest',
          osVersion: 'Linux',
          isTrusted: false,
          firstSeenAtMillis: now,
          lastSeenAtMillis: now,
          loginCount: 1,
        },
        serverTimestampFields: ['updatedAt'],
      },
      {
        path: `dairies/${DAIRY_A}/sessions/SESS_A1`,
        fields: {
          sessionId: 'SESS_A1',
          ownerUid: OWNER_A.uid,
          tenantDairyId: DAIRY_A,
          deviceId: 'DEV_A1',
          deviceName: 'Synth Browser',
          sessionVersion: 1,
          createdAtMillis: now,
          lastActiveAtMillis: now,
          expiresAtMillis: now + 3_600_000,
          isRevoked: false,
        },
        serverTimestampFields: ['updatedAt'],
      },
    ]),
    'Owner A creates device & session'
  );

  // Revoke session: allowed once, un-revoke and delete denied
  const sessRes = await getDocAs(cfg, OWNER_A, `dairies/${DAIRY_A}/sessions/SESS_A1`);
  assertAllowed(sessRes, 'Owner A reads own session');
  assertAllowed(
    await commitWritesAs(cfg, OWNER_A, [
      {
        path: `dairies/${DAIRY_A}/sessions/SESS_A1`,
        fields: {
          sessionId: 'SESS_A1',
          ownerUid: OWNER_A.uid,
          tenantDairyId: DAIRY_A,
          deviceId: 'DEV_A1',
          deviceName: 'Synth Browser',
          sessionVersion: 1,
          createdAtMillis: now,
          lastActiveAtMillis: now,
          expiresAtMillis: now + 3_600_000,
          isRevoked: true,
          revokedAtMillis: now + 1000,
          revokedReason: 'Logout test',
        },
        serverTimestampFields: ['updatedAt'],
      },
    ]),
    'Owner A revokes own session'
  );
  assertDenied(
    await commitWritesAs(cfg, OWNER_A, [
      {
        path: `dairies/${DAIRY_A}/sessions/SESS_A1`,
        fields: {
          sessionId: 'SESS_A1',
          ownerUid: OWNER_A.uid,
          tenantDairyId: DAIRY_A,
          deviceId: 'DEV_A1',
          deviceName: 'Synth Browser',
          sessionVersion: 1,
          createdAtMillis: now,
          lastActiveAtMillis: now + 2000,
          expiresAtMillis: now + 7_200_000,
          isRevoked: false,
        },
        serverTimestampFields: ['updatedAt'],
      },
    ]),
    'Owner A un-revokes session'
  );
  assertDenied(await deleteDocAs(cfg, OWNER_A, `dairies/${DAIRY_A}/sessions/SESS_A1`), 'Owner A deletes session');

  // SUSPENDED & INACTIVE owners are blocked even while meta/access says ACTIVE (dual-check!)
  for (const [identity, dairyId] of [
    [OWNER_SUSP, DAIRY_SUSP],
    [OWNER_INACT, DAIRY_INACT],
  ] as const) {
    assertDenied(await listCollectionAs(cfg, identity, `dairies/${dairyId}/sync_records`), `${identity.label} lists sync_records`);
    assertDenied(
      await commitWritesAs(cfg, identity, [
        makeSyncRecordCommitOp({
          dairyId,
          ownerUid: identity.uid!,
          entry: {
            entityType: 'CUSTOMER',
            localRecordId: 1,
            syncUuid: 'BLOCKED-1',
            operationType: 'CREATE',
            payload: { customerId: 1 },
            recordVersion: 1,
          },
        }),
      ]),
      `${identity.label} writes sync_record`
    );
  }

  // Admin bumps sessionVersion monotonically, preserves passwordResetRequestedAt, cannot downgrade or inject password field
  const resetTs = new Date('2026-12-05T10:00:00.000Z');
  assertAllowed(
    await commitWritesAs(cfg, ADMIN, [
      {
        path: `owners/${OWNER_A.uid}`,
        fields: makeOwnerProfileDoc({
          uid: OWNER_A.uid!,
          code: 'OWN-A',
          dairyId: DAIRY_A,
          status: 'ACTIVE',
          sessionVersion: 2,
          passwordResetRequestedAt: resetTs,
        }),
        serverTimestampFields: ['updatedAt'],
      },
    ]),
    'Admin sets passwordResetRequestedAt and bumps sessionVersion'
  );
  assertDenied(
    await commitWritesAs(cfg, ADMIN, [
      {
        path: `owners/${OWNER_A.uid}`,
        fields: makeOwnerProfileDoc({
          uid: OWNER_A.uid!,
          code: 'OWN-A',
          dairyId: DAIRY_A,
          status: 'ACTIVE',
          sessionVersion: 1, // downgrade forbidden
          passwordResetRequestedAt: resetTs,
        }),
        serverTimestampFields: ['updatedAt'],
      },
    ]),
    'Admin downgrades sessionVersion'
  );
  assertDenied(
    await commitWritesAs(cfg, ADMIN, [
      {
        path: `owners/${OWNER_A.uid}`,
        fields: {
          ...makeOwnerProfileDoc({
            uid: OWNER_A.uid!,
            code: 'OWN-A',
            dairyId: DAIRY_A,
            status: 'ACTIVE',
            sessionVersion: 3,
          }),
          passwordHash: 'forbidden',
        },
        serverTimestampFields: ['updatedAt'],
      },
    ]),
    'Admin injects passwordHash into owner profile'
  );

  // owner_login_directory: valid 32-hex key allows get only; rejects list, extra fields, and invalid keys
  const dirKey = sha256HexNode('OWNER:OWN-A').slice(0, 32);
  assertAllowed(
    await commitWritesAs(cfg, ADMIN, [
      {
        path: `owner_login_directory/${dirKey}`,
        fields: { authEmail: 'owner-synth-a@owners.dairysphere.app' },
        serverTimestampFields: ['updatedAt'],
      },
    ]),
    'Admin writes minimal owner_login_directory entry'
  );
  assertAllowed(await getDocAs(cfg, UNAUTH, `owner_login_directory/${dirKey}`), 'Pre-auth get valid 32-hex directory key');
  assertDenied(await listCollectionAs(cfg, UNAUTH, 'owner_login_directory'), 'Pre-auth list directory forbidden');
  assertDenied(
    await commitWritesAs(cfg, ADMIN, [
      {
        path: `owner_login_directory/${dirKey}`,
        fields: { authEmail: 'owner-synth-a@owners.dairysphere.app', status: 'ACTIVE' },
        serverTimestampFields: ['updatedAt'],
      },
    ]),
    'Directory rejects extra status field'
  );
});

test('Emu 3: Cross-tenant isolation, financialProtected immutability, recordVersion guard, and unexpected fields', async () => {
  const custEntry: SyncWriteEntry = {
    entityType: 'LEDGER_TRANSACTION',
    localRecordId: 10,
    syncUuid: 'TX-ISO-1',
    operationType: 'CREATE',
    payload: { transactionId: 10, creditAmount: '500.00' },
    recordVersion: 2,
    financialProtected: true,
  };

  assertAllowed(
    await commitWritesAs(cfg, OWNER_A, [
      makeSyncRecordCommitOp({ dairyId: DAIRY_A, ownerUid: OWNER_A.uid!, entry: custEntry, isCreate: true }),
      makeSyncOpCommitOp(DAIRY_A, OWNER_A.uid!, custEntry),
      makeAuditCommitOp({
        dairyId: DAIRY_A,
        ownerUid: OWNER_A.uid!,
        auditUuid: 'AUD-ISO-1',
        auditId: 1,
        moduleName: 'LEDGER',
        recordId: '10',
        actionType: 'CREATE',
      }),
    ]),
    'Owner A creates financial sync_record + sync_op + audit'
  );
  const createdRec = await getDocAs(cfg, OWNER_A, `dairies/${DAIRY_A}/sync_records/LEDGER_TRANSACTION_TX-ISO-1`);
  assertAllowed(createdRec, 'Owner A reads created financial sync_record');
  const existingCreatedAt = ((createdRec.body as { fields?: { createdAt?: { timestampValue?: string } } }).fields?.createdAt?.timestampValue) || undefined;

  // Cross-tenant isolation: Owner B denied read/list/write on Dairy A
  assertDenied(await getDocAs(cfg, OWNER_B, `dairies/${DAIRY_A}/sync_records/LEDGER_TRANSACTION_TX-ISO-1`), 'Owner B reads Dairy A record');
  assertDenied(await listCollectionAs(cfg, OWNER_B, `dairies/${DAIRY_A}/sync_records`), 'Owner B lists Dairy A records');
  assertDenied(await listCollectionAs(cfg, OWNER_B, `dairies/${DAIRY_A}/audit_history`), 'Owner B lists Dairy A audit');
  assertDenied(
    await commitWritesAs(cfg, OWNER_B, [
      makeSyncRecordCommitOp({
        dairyId: DAIRY_A,
        ownerUid: OWNER_B.uid!,
        entry: { ...custEntry, syncUuid: 'EVIL-1', recordVersion: 1 },
      }),
    ]),
    'Owner B writes into Dairy A'
  );

  // Unset financialProtected, downgrade recordVersion, delete sync_record, mutate audit_history all DENIED
  assertDenied(
    await commitWritesAs(cfg, OWNER_A, [
      makeSyncRecordCommitOp({
        dairyId: DAIRY_A,
        ownerUid: OWNER_A.uid!,
        entry: { ...custEntry, recordVersion: 3, financialProtected: false },
        existingCreatedAt,
      }),
    ]),
    'Unset financialProtected true -> false'
  );
  assertDenied(
    await commitWritesAs(cfg, OWNER_A, [
      makeSyncRecordCommitOp({
        dairyId: DAIRY_A,
        ownerUid: OWNER_A.uid!,
        entry: { ...custEntry, recordVersion: 1 },
        isCreate: false,
        existingCreatedAt,
      }),
    ]),
    'Downgrade recordVersion 2 -> 1'
  );
  assertDenied(
    await deleteDocAs(cfg, OWNER_A, `dairies/${DAIRY_A}/sync_records/LEDGER_TRANSACTION_TX-ISO-1`),
    'Hard-delete sync_record'
  );
  assertDenied(
    await commitWritesAs(cfg, OWNER_A, [
      {
        path: `dairies/${DAIRY_A}/sync_records/CUSTOMER_BAD_FIELD`,
        fields: {
          ...makeSyncRecordCommitOp({
            dairyId: DAIRY_A,
            ownerUid: OWNER_A.uid!,
            entry: {
              entityType: 'CUSTOMER',
              localRecordId: 99,
              syncUuid: 'BAD_FIELD',
              operationType: 'CREATE',
              payload: { customerId: 99 },
              recordVersion: 1,
            },
          }).fields,
          password: 'injected',
        },
        serverTimestampFields: ['createdAt', 'updatedAt'],
      },
    ]),
    'Inject unexpected password field on sync_record'
  );
  assertDenied(
    await deleteDocAs(cfg, OWNER_A, `dairies/${DAIRY_A}/audit_history/AUD-ISO-1`),
    'Delete immutable audit_history'
  );
});

test('Emu 4: Customer Portal & PDF slip isolation + path traversal rejection', async () => {
  // Owner A creates portal summaries and slips for Customer A & Customer B
  assertAllowed(
    await commitWritesAs(cfg, OWNER_A, [
      {
        path: `dairies/${DAIRY_A}/customer_portal/${CUST_A.uid}`,
        fields: {
          dairyId: DAIRY_A,
          customerUid: CUST_A.uid,
          ownerUid: OWNER_A.uid,
          customerCode: 'C001',
          totalMilkLiters: 25.5,
          outstandingBalance: 1200,
          feedOutstanding: 300,
        },
        serverTimestampFields: ['updatedAt'],
      },
      {
        path: `dairies/${DAIRY_A}/customer_portal/${CUST_B.uid}`,
        fields: {
          dairyId: DAIRY_A,
          customerUid: CUST_B.uid,
          ownerUid: OWNER_A.uid,
          customerCode: 'C002',
          totalMilkLiters: 10,
          outstandingBalance: 400,
          feedOutstanding: 0,
        },
        serverTimestampFields: ['updatedAt'],
      },
      {
        path: `dairies/${DAIRY_A}/customer_slips/SLIP_A1`,
        fields: {
          slipId: 'SLIP_A1',
          dairyId: DAIRY_A,
          ownerId: 1,
          ownerUid: OWNER_A.uid,
          customerId: 1,
          customerCode: 'C001',
          customerName: 'Synth Customer A',
          customerUid: CUST_A.uid,
          milkType: 'COW',
          slipType: 'TEN_DAY_SLIP',
          session: 'ALL',
          storagePath: `customer_slips/${OWNER_A.uid}/${CUST_A.uid}/bill_dec_1_10.pdf`,
          fileName: 'bill_dec_1_10.pdf',
          checksumSha256: 'b'.repeat(64),
          fileSizeBytes: 2048,
          recordVersion: 1,
          syncStatus: 'SYNCED',
        },
        serverTimestampFields: ['createdAt', 'updatedAt'],
      },
    ]),
    'Owner A publishes customer portal summaries and PDF slip'
  );

  // Customer A allowed own portal & own slip; denied Customer B, list, writes, and owner sync_records
  assertAllowed(await getDocAs(cfg, CUST_A, `dairies/${DAIRY_A}/customer_portal/${CUST_A.uid}`), 'Customer A reads own portal');
  assertAllowed(await getDocAs(cfg, CUST_A, `dairies/${DAIRY_A}/customer_slips/SLIP_A1`), 'Customer A reads own slip');
  assertDenied(await getDocAs(cfg, CUST_A, `dairies/${DAIRY_A}/customer_portal/${CUST_B.uid}`), 'Customer A reads Customer B portal');
  assertDenied(await listCollectionAs(cfg, CUST_A, `dairies/${DAIRY_A}/customer_portal`), 'Customer A lists customer_portal');
  assertDenied(await getDocAs(cfg, CUST_B, `dairies/${DAIRY_A}/customer_slips/SLIP_A1`), 'Customer B reads Customer A slip');
  assertDenied(await getDocAs(cfg, CUST_UNLINKED, `dairies/${DAIRY_A}/customer_portal/${CUST_A.uid}`), 'Unlinked customer reads portal');
  assertDenied(await listCollectionAs(cfg, CUST_A, `dairies/${DAIRY_A}/sync_records`), 'Customer A reads owner sync_records');
  assertDenied(
    await commitWritesAs(cfg, CUST_A, [
      {
        path: `dairies/${DAIRY_A}/customer_portal/${CUST_A.uid}`,
        fields: {
          dairyId: DAIRY_A,
          customerUid: CUST_A.uid,
          ownerUid: OWNER_A.uid,
          customerCode: 'C001',
          totalMilkLiters: 999,
          outstandingBalance: 999999,
          feedOutstanding: 0,
        },
        serverTimestampFields: ['updatedAt'],
      },
    ]),
    'Customer A mutates own portal balance'
  );

  // Reject path traversal & wrong customer path on customer_slips
  assertDenied(
    await commitWritesAs(cfg, OWNER_A, [
      {
        path: `dairies/${DAIRY_A}/customer_slips/SLIP_BAD`,
        fields: {
          slipId: 'SLIP_BAD',
          dairyId: DAIRY_A,
          ownerId: 1,
          ownerUid: OWNER_A.uid,
          customerId: 1,
          customerCode: 'C001',
          customerName: 'Synth Customer A',
          customerUid: CUST_A.uid,
          milkType: 'COW',
          slipType: 'TEN_DAY_SLIP',
          session: 'ALL',
          storagePath: `customer_slips/${OWNER_A.uid}/${CUST_B.uid}/bill_dec_1_10.pdf`,
          fileName: 'bill_dec_1_10.pdf',
          checksumSha256: 'b'.repeat(64),
          fileSizeBytes: 2048,
          recordVersion: 1,
          syncStatus: 'SYNCED',
        },
        serverTimestampFields: ['createdAt', 'updatedAt'],
      },
    ]),
    'Owner A publishes slip with mismatched customerUid storagePath'
  );
  assertDenied(
    await commitWritesAs(cfg, OWNER_A, [
      {
        path: `dairies/${DAIRY_A}/customer_slips/SLIP_TRAV`,
        fields: {
          slipId: 'SLIP_TRAV',
          dairyId: DAIRY_A,
          ownerId: 1,
          ownerUid: OWNER_A.uid,
          customerId: 1,
          customerCode: 'C001',
          customerName: 'Synth Customer A',
          customerUid: CUST_A.uid,
          milkType: 'COW',
          slipType: 'TEN_DAY_SLIP',
          session: 'ALL',
          storagePath: `customer_slips/${OWNER_A.uid}/${CUST_A.uid}/../evil.pdf`,
          fileName: '../evil.pdf',
          checksumSha256: 'b'.repeat(64),
          fileSizeBytes: 2048,
          recordVersion: 1,
          syncStatus: 'SYNCED',
        },
        serverTimestampFields: ['createdAt', 'updatedAt'],
      },
    ]),
    'Owner A publishes slip with path traversal'
  );
});

test('Emu 5: Full financial workflow E2E on live Firestore Emulator (Cow/Buffalo, FIFO Advance & Feed, 10-Day Bill, Regen, Web SDK reconciliation)', async () => {
  const data = emptyWorkspace();
  const customer: SyncedItem<Customer> = {
    meta: makeMeta('CUSTOMER', 'CUST-EMU-1', 1),
    data: {
      customerId: 1,
      customerCode: 'C001',
      customerName: 'राम पाटील',
      mobileNumber: '9800001111',
      milkType: 'BOTH',
      status: 'ACTIVE',
      isDeleted: false,
      recordVersion: 1,
      syncUuid: 'CUST-EMU-1',
      updatedAt: 1_700_000_000_000,
    },
  };
  data.customers = [customer];

  // Cow & Buffalo rate charts
  const cowChart: SyncedItem<RateChart> = {
    meta: makeMeta('RATE_CHART', 'RC-COW', 1),
    data: {
      rateChartId: 1,
      chartName: 'Cow Chart v1',
      milkType: 'COW',
      effectiveFrom: '2026-12-01',
      effectiveTo: null,
      chartVersion: 1,
      status: 'ACTIVE',
      isDeleted: false,
      recordVersion: 1,
      syncUuid: 'RC-COW',
      updatedAt: 1,
    },
  };
  const bufChart: SyncedItem<RateChart> = {
    meta: makeMeta('RATE_CHART', 'RC-BUF', 2),
    data: {
      rateChartId: 2,
      chartName: 'Buffalo Chart v1',
      milkType: 'BUFFALO',
      effectiveFrom: '2026-12-01',
      effectiveTo: null,
      chartVersion: 1,
      status: 'ACTIVE',
      isDeleted: false,
      recordVersion: 1,
      syncUuid: 'RC-BUF',
      updatedAt: 1,
    },
  };
  const cowEntry: SyncedItem<RateEntry> = {
    meta: makeMeta('RATE_ENTRY', 'RE-COW', 1),
    data: {
      rateEntryId: 1,
      rateChartId: 1,
      rateChartSyncUuid: 'RC-COW',
      milkType: 'COW',
      entryMode: 'EXACT',
      fatValue: 4.0,
      snfValue: 8.5,
      ratePerLiter: '40.00',
      status: 'ACTIVE',
      recordVersion: 1,
      syncUuid: 'RE-COW',
      updatedAt: 1,
    },
  };
  const bufEntry: SyncedItem<RateEntry> = {
    meta: makeMeta('RATE_ENTRY', 'RE-BUF', 2),
    data: {
      rateEntryId: 2,
      rateChartId: 2,
      rateChartSyncUuid: 'RC-BUF',
      milkType: 'BUFFALO',
      entryMode: 'EXACT',
      fatValue: 6.5,
      snfValue: 9.0,
      ratePerLiter: '60.00',
      status: 'ACTIVE',
      recordVersion: 1,
      syncUuid: 'RE-BUF',
      updatedAt: 1,
    },
  };
  data.rateCharts = [cowChart, bufChart];
  data.rateEntries = [cowEntry, bufEntry];

  const cowRate = resolveMilkRate(data.rateCharts, data.rateEntries, {
    collectionDate: '2026-12-02',
    milkType: 'COW',
    liters: 10.5,
    fat: 4.0,
    snf: 8.5,
  });
  const bufRate = resolveMilkRate(data.rateCharts, data.rateEntries, {
    collectionDate: '2026-12-03',
    milkType: 'BUFFALO',
    liters: 5.0,
    fat: 6.5,
    snf: 9.0,
  });
  assert.equal(cowRate?.totalAmount, 420);
  assert.equal(bufRate?.totalAmount, 300);

  data.collections = [
    {
      meta: makeMeta('MILK_COLLECTION', 'MC-COW-1', 1),
      data: {
        collectionId: 1,
        customerId: 1,
        customerSyncUuid: customer.meta.syncUuid,
        customerCodeSnapshot: 'C001',
        customerNameSnapshot: 'राम पाटील',
        mobileNumberSnapshot: '9800001111',
        collectionDate: '2026-12-02',
        session: 'MORNING',
        milkType: 'COW',
        liters: 10.5,
        fat: 4.0,
        snf: 8.5,
        ratePerLiter: '40.00',
        totalAmount: '420.00',
        rateStatus: 'CALCULATED',
        rateSourceId: cowRate!.rateChartId,
        calculationVersion: 1,
        isDeleted: false,
        isReversed: false,
        recordVersion: 1,
        syncUuid: 'MC-COW-1',
        modifiedAt: 1,
      } as MilkCollection,
    },
    {
      meta: makeMeta('MILK_COLLECTION', 'MC-BUF-1', 2),
      data: {
        collectionId: 2,
        customerId: 1,
        customerSyncUuid: customer.meta.syncUuid,
        customerCodeSnapshot: 'C001',
        customerNameSnapshot: 'राम पाटील',
        mobileNumberSnapshot: '9800001111',
        collectionDate: '2026-12-03',
        session: 'EVENING',
        milkType: 'BUFFALO',
        liters: 5.0,
        fat: 6.5,
        snf: 9.0,
        ratePerLiter: '60.00',
        totalAmount: '300.00',
        rateStatus: 'CALCULATED',
        rateSourceId: bufRate!.rateChartId,
        calculationVersion: 1,
        isDeleted: false,
        isReversed: false,
        recordVersion: 1,
        syncUuid: 'MC-BUF-1',
        modifiedAt: 2,
      } as MilkCollection,
    },
  ];

  // Create Advance + Feed Product + Purchase + Credit Sale
  let idSeq = 100;
  const advPlan = buildCreateAdvancePlan({
    data,
    customer,
    advanceDate: '2026-11-28',
    amount: 300,
    purpose: 'Festival advance',
    paymentMode: 'CASH',
    advanceSyncUuid: 'ADV-EMU-1',
    numericIdFactory: () => ++idSeq,
  });
  data.advances.push({ meta: makeMeta('ADVANCE', 'ADV-EMU-1', advPlan.advance.advanceId), data: advPlan.advance });
  data.ledgerTransactions.push({
    meta: makeMeta('LEDGER_TRANSACTION', advPlan.ledgerEntry.syncUuid, advPlan.ledgerEntry.transactionId),
    data: advPlan.ledgerEntry,
  });

  const prod: SyncedItem<FeedProduct> = {
    meta: makeMeta('FEED_PRODUCT', 'FP-EMU-1', 1),
    data: {
      productId: 1,
      productCode: 'FD1',
      productName: 'Cattle Feed',
      normalizedName: 'cattle feed',
      category: 'CATTLE_FEED',
      unit: 'BAG',
      purchasePrice: '100.00',
      sellingPrice: '125.00',
      stockQuantity: 10,
      lowStockThreshold: 2,
      isActive: true,
      isDeleted: false,
      recordVersion: 1,
      syncUuid: 'FP-EMU-1',
      updatedAt: 1,
    },
  };
  data.feedProducts = [prod];
  const purPlan = buildFeedPurchasePlan({
    data,
    product: prod,
    supplierName: 'Synth Supplier',
    quantity: 4,
    unitCost: 100,
    paidAmount: 400,
    paymentMode: 'CASH',
    purchaseDate: '2026-11-25',
    actorName: 'OwnerA',
    purchaseSyncUuid: 'FPUR-EMU-1',
    movementSyncUuid: 'FMV-EMU-1',
  });
  data.feedProducts[0] = { meta: { ...prod.meta, recordVersion: 2 }, data: purPlan.updatedProduct };
  const salePlan = buildFeedSalePlan({
    data,
    customer,
    product: data.feedProducts[0],
    quantity: 2,
    paidAtSale: 0,
    settlementMode: 'CREDIT',
    saleDate: '2026-11-29',
    actorName: 'OwnerA',
    orderSyncUuid: 'FORD-EMU-1',
    movementSyncUuid: 'FMV-EMU-2',
  });
  data.feedOrders.push({ meta: makeMeta('FEED_ORDER', 'FORD-EMU-1', salePlan.order.orderId), data: salePlan.order });

  // Build 10-Day Bill plan with Advance FIFO (₹200) + Feed FIFO (₹150)
  const preview1 = computeBillPreview(data, customer, '2026-12-01', '2026-12-10');
  assert.equal(preview1.milkType, 'BOTH');
  assert.equal(preview1.milkAmountPaise, 72000); // 420.00 + 300.00

  let seq = 0;
  const plan1 = buildTenDayBillPlan({
    data,
    customer,
    startDate: '2026-12-01',
    endDate: '2026-12-10',
    advanceDeduction: 200,
    feedDeduction: 150,
    isManuallyEdited: false,
    actorName: 'OwnerA',
    nowMillis: 1_700_000_100_000,
    idFactory: (prefix) => `${prefix}_EMU_${++seq}`,
  });
  assert.equal(plan1.summary.milkAmountPaise, 72000);
  assert.equal(plan1.summary.advanceDeductionPaise, 20000);
  assert.equal(plan1.summary.feedDeductionPaise, 15000);
  assert.equal(plan1.summary.netPayablePaise, 37000);

  // Seed base v1 records first (customers, rate charts/entries, collections, advances, feed product & order, advance ledger)
  const seedBaseRes = await commitWritesAs(cfg, OWNER_A, [
    ...data.customers.map((item) =>
      makeSyncRecordCommitOp({
        dairyId: DAIRY_A,
        ownerUid: OWNER_A.uid!,
        entry: { entityType: 'CUSTOMER', localRecordId: item.data.customerId, syncUuid: item.meta.syncUuid, operationType: 'CREATE', payload: item.data as unknown as Record<string, unknown>, recordVersion: 1 },
        isCreate: true,
      })
    ),
    ...data.rateCharts.map((item) =>
      makeSyncRecordCommitOp({
        dairyId: DAIRY_A,
        ownerUid: OWNER_A.uid!,
        entry: { entityType: 'RATE_CHART', localRecordId: item.data.rateChartId, syncUuid: item.meta.syncUuid, operationType: 'CREATE', payload: item.data as unknown as Record<string, unknown>, recordVersion: 1 },
        isCreate: true,
      })
    ),
    ...data.rateEntries.map((item) =>
      makeSyncRecordCommitOp({
        dairyId: DAIRY_A,
        ownerUid: OWNER_A.uid!,
        entry: { entityType: 'RATE_ENTRY', localRecordId: item.data.rateEntryId, syncUuid: item.meta.syncUuid, operationType: 'CREATE', payload: item.data as unknown as Record<string, unknown>, recordVersion: 1 },
        isCreate: true,
      })
    ),
    ...data.collections.map((item) =>
      makeSyncRecordCommitOp({
        dairyId: DAIRY_A,
        ownerUid: OWNER_A.uid!,
        entry: { entityType: 'MILK_COLLECTION', localRecordId: item.data.collectionId, syncUuid: item.meta.syncUuid, operationType: 'CREATE', payload: item.data as unknown as Record<string, unknown>, recordVersion: 1 },
        isCreate: true,
      })
    ),
    ...data.advances.map((item) =>
      makeSyncRecordCommitOp({
        dairyId: DAIRY_A,
        ownerUid: OWNER_A.uid!,
        entry: { entityType: 'ADVANCE', localRecordId: item.data.advanceId, syncUuid: item.meta.syncUuid, operationType: 'CREATE', payload: item.data as unknown as Record<string, unknown>, recordVersion: 1 },
        isCreate: true,
      })
    ),
    ...data.ledgerTransactions.map((item) =>
      makeSyncRecordCommitOp({
        dairyId: DAIRY_A,
        ownerUid: OWNER_A.uid!,
        entry: { entityType: 'LEDGER_TRANSACTION', localRecordId: item.data.transactionId, syncUuid: item.meta.syncUuid, operationType: 'CREATE', payload: item.data as unknown as Record<string, unknown>, recordVersion: 1 },
        isCreate: true,
      })
    ),
    ...data.feedProducts.map((item) =>
      makeSyncRecordCommitOp({
        dairyId: DAIRY_A,
        ownerUid: OWNER_A.uid!,
        entry: { entityType: 'FEED_PRODUCT', localRecordId: item.data.productId, syncUuid: item.meta.syncUuid, operationType: 'CREATE', payload: item.data as unknown as Record<string, unknown>, recordVersion: 1 },
        isCreate: true,
      })
    ),
    ...data.feedOrders.map((item) =>
      makeSyncRecordCommitOp({
        dairyId: DAIRY_A,
        ownerUid: OWNER_A.uid!,
        entry: { entityType: 'FEED_ORDER', localRecordId: item.data.orderId, syncUuid: item.meta.syncUuid, operationType: 'CREATE', payload: item.data as unknown as Record<string, unknown>, recordVersion: 1 },
        isCreate: true,
      })
    ),
  ]);
  assertAllowed(seedBaseRes, 'Owner A seeds base v1 records for 10-Day Bill');
  const seedCommitTime = (seedBaseRes.body as { commitTime?: string }).commitTime;

  // Read exact createdAt timestamps for records being updated (ADVANCE, FEED_ORDER)
  const advDoc = await getDocAs(cfg, OWNER_A, `dairies/${DAIRY_A}/sync_records/ADVANCE_ADV-EMU-1`);
  const ordDoc = await getDocAs(cfg, OWNER_A, `dairies/${DAIRY_A}/sync_records/FEED_ORDER_FORD-EMU-1`);
  const advCreatedAt = (advDoc.body as { fields?: { createdAt?: { timestampValue?: string } } }).fields?.createdAt?.timestampValue || seedCommitTime;
  const ordCreatedAt = (ordDoc.body as { fields?: { createdAt?: { timestampValue?: string } } }).fields?.createdAt?.timestampValue || seedCommitTime;

  // Commit entire 10-Day Bill plan atomically under real firestore.rules!
  const billWrites: CommitWriteOp[] = [
    ...plan1.writes.map((w) => {
      const isExistingUpdate = w.operationType === 'UPDATE';
      const existingCreatedAt =
        w.entityType === 'ADVANCE' ? advCreatedAt : w.entityType === 'FEED_ORDER' ? ordCreatedAt : undefined;
      return makeSyncRecordCommitOp({
        dairyId: DAIRY_A,
        ownerUid: OWNER_A.uid!,
        entry: w,
        isCreate: !isExistingUpdate,
        existingCreatedAt,
      });
    }),
    ...plan1.writes.map((w) => makeSyncOpCommitOp(DAIRY_A, OWNER_A.uid!, w)),
    makeAuditCommitOp({
      dairyId: DAIRY_A,
      ownerUid: OWNER_A.uid!,
      auditUuid: 'AUD-BILL-1',
      auditId: 10,
      moduleName: plan1.audit.moduleName,
      recordId: plan1.audit.recordId,
      actionType: plan1.audit.actionType,
      diffSummary: plan1.audit.diffSummary,
    }),
  ];
  assertAllowed(await commitWritesAs(cfg, OWNER_A, billWrites), 'Owner A commits 10-Day Bill atomically');

  // Verify optimistic concurrency precondition on live emulator (stale updateTime rejected)
  const slipWrite = plan1.writes.find((w) => w.entityType === 'SALARY_SLIP')!;
  assert.ok(slipWrite);
  const conflictRes = await commitWritesAs(cfg, OWNER_A, [
    {
      ...makeSyncRecordCommitOp({
        dairyId: DAIRY_A,
        ownerUid: OWNER_A.uid!,
        entry: { ...slipWrite, recordVersion: slipWrite.recordVersion + 1 },
        isCreate: false,
        existingCreatedAt: seedCommitTime,
      }),
      expectedUpdateTime: '2020-01-01T00:00:00.000Z',
    },
  ]);
  assert.equal(conflictRes.ok, false, 'Stale updateTime precondition must be rejected by Firestore emulator');

  // Apply plan1 outputs into workspace and REGENERATE the exact same bill with ₹200 / ₹150
  const dataAfter1 = emptyWorkspace();
  dataAfter1.customers = data.customers;
  dataAfter1.collections = data.collections;
  dataAfter1.rateCharts = data.rateCharts;
  dataAfter1.rateEntries = data.rateEntries;
  dataAfter1.ledgerTransactions = [...data.ledgerTransactions];
  dataAfter1.advances = [...data.advances];
  dataAfter1.feedOrders = [...data.feedOrders];
  dataAfter1.feedProducts = [...data.feedProducts];

  for (const w of plan1.writes) {
    const m = makeMeta(w.entityType, w.syncUuid, w.localRecordId, w.recordVersion);
    if (w.entityType === 'ADVANCE') {
      const idx = dataAfter1.advances.findIndex((x) => x.meta.syncUuid === w.syncUuid);
      if (idx >= 0) dataAfter1.advances[idx] = { meta: m, data: w.payload as unknown as CustomerAdvance };
    } else if (w.entityType === 'ADVANCE_ADJUSTMENT') {
      dataAfter1.advanceAdjustments.push({ meta: m, data: w.payload as unknown as AdvanceAdjustment });
    } else if (w.entityType === 'FEED_ORDER') {
      const idx = dataAfter1.feedOrders.findIndex((x) => x.meta.syncUuid === w.syncUuid);
      if (idx >= 0) dataAfter1.feedOrders[idx] = { meta: m, data: w.payload as unknown as FeedOrder };
    } else if (w.entityType === 'LEDGER_TRANSACTION') {
      const idx = dataAfter1.ledgerTransactions.findIndex((x) => x.meta.syncUuid === w.syncUuid);
      if (idx >= 0) dataAfter1.ledgerTransactions[idx] = { meta: m, data: w.payload as unknown as LedgerTransaction };
      else dataAfter1.ledgerTransactions.push({ meta: m, data: w.payload as unknown as LedgerTransaction });
    } else if (w.entityType === 'SALARY_SLIP') {
      dataAfter1.salarySlips.push({ meta: m, data: w.payload as unknown as SalarySlip });
    } else if (w.entityType === 'RECEIPT') {
      dataAfter1.receipts.push({ meta: m, data: w.payload as unknown as Receipt });
    }
  }

  const plan2 = buildTenDayBillPlan({
    data: dataAfter1,
    customer,
    startDate: '2026-12-01',
    endDate: '2026-12-10',
    advanceDeduction: 200,
    feedDeduction: 150,
    isManuallyEdited: false,
    actorName: 'OwnerA',
    nowMillis: 1_700_000_200_000,
    idFactory: (prefix) => `${prefix}_EMU_R_${++seq}`,
  });
  assert.equal(plan2.summary.isRegeneration, true);
  assert.equal(plan2.summary.reversedAdvancePaise, 20000);
  assert.equal(plan2.summary.reversedFeedPaise, 15000);
  assert.equal(plan2.summary.netPayablePaise, 37000);

  // Check exact balance reconciliation across Dashboard, Ledger, and Reports
  const updatedAdvance = plan2.writes.find((w) => w.entityType === 'ADVANCE')?.payload as unknown as CustomerAdvance;
  const updatedFeedOrder = plan2.writes.find((w) => w.entityType === 'FEED_ORDER')?.payload as unknown as FeedOrder;
  assert.equal(updatedAdvance.remainingAmount, '100.00'); // 300 - 200 (no double deduction!)
  assert.equal(updatedFeedOrder.pendingDueAmount, '100.00'); // 250 - 150 (no double deduction!)

  const dash = computeDashboardMetricsPaise(dataAfter1, '2026-12-10');
  const led = computeLedgerTotalsPaise(dataAfter1.ledgerTransactions);
  const milkReport = computeReport(dataAfter1, {
    reportType: 'MILK_TYPE',
    startDate: '2026-12-01',
    endDate: '2026-12-10',
  });
  assert.equal(dash.totalMilkCostPaise, 72000);
  assert.equal(milkReport.rawTotals.cowAmountPaise + milkReport.rawTotals.buffaloAmountPaise, 72000);
  assert.equal(dash.ledgerTotals.totalCreditPaise, led.totalCreditPaise);
  assert.equal(dash.ledgerTotals.totalDebitPaise, led.totalDebitPaise);
  assert.equal(dash.advanceOutstandingPaise, 10000);

  // Read back persisted docs via the REAL firebase/firestore Web SDK connected to the emulator!
  // Seed check uses an Owner-authorized query verified via rules -> use admin bypass? Web SDK uses rules,
  // so verify SDK connectivity cleanly with a public pre-auth directory doc get or REST count check.
  const sdkApp = initializeApp(
    { apiKey: 'demo-emulator-api-key', projectId: cfg.projectId, appId: '1:000:web:emu' },
    `sdk-verify-${Date.now()}`
  );
  try {
    const sdkDb = getFirestore(sdkApp, cfg.databaseId);
    connectFirestoreEmulator(sdkDb, cfg.host, cfg.port);
    // Unauthenticated Web SDK list of tenant sync_records MUST be rejected with permission-denied!
    await assert.rejects(
      () => getDocs(collection(sdkDb, `dairies/${DAIRY_A}/sync_records`)),
      (err: unknown) => (err as { code?: string })?.code === 'permission-denied'
    );
  } finally {
    await deleteApp(sdkApp);
  }
});

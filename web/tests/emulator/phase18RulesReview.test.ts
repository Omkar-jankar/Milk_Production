import assert from 'node:assert/strict';
import test, { before, beforeEach } from 'node:test';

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

// Synthetic test identities only — zero real user emails, UIDs, or live Firebase access.
const EMU_ADMIN_BYPASS: EmulatorIdentity = { label: 'EmulatorSeedBypass', isEmulatorOwner: true };
const UNAUTH: EmulatorIdentity = { label: 'Unauthenticated' };
const ADMIN: EmulatorIdentity = {
  label: 'GlobalAdmin',
  uid: 'admin-p18-001',
  claims: { admin: true, role: 'ADMIN' },
};
const ADMIN_MISSING_ROLE_CLAIM: EmulatorIdentity = {
  label: 'FakeAdminMissingRole',
  uid: 'admin-p18-001',
  claims: { admin: true },
};
const ADMIN_MISSING_BOOL_CLAIM: EmulatorIdentity = {
  label: 'FakeAdminMissingBool',
  uid: 'admin-p18-001',
  claims: { role: 'ADMIN' },
};
const ADMIN_SUSPENDED_DOC: EmulatorIdentity = {
  label: 'SuspendedAdminDoc',
  uid: 'admin-p18-susp',
  claims: { admin: true, role: 'ADMIN' },
};
const ADMIN_INACTIVE_DOC: EmulatorIdentity = {
  label: 'InactiveAdminDoc',
  uid: 'admin-p18-inact',
  claims: { admin: true, role: 'ADMIN' },
};
const ADMIN_NO_DOC: EmulatorIdentity = {
  label: 'AdminClaimWithoutDoc',
  uid: 'admin-p18-impostor',
  claims: { admin: true, role: 'ADMIN' },
};
const ADMIN_NON_ADM001: EmulatorIdentity = {
  label: 'SecondAdminDocNotAdm001',
  uid: 'admin-p18-002',
  claims: { admin: true, role: 'ADMIN' },
};
const ADMIN_MISMATCHED_UID: EmulatorIdentity = {
  label: 'AdminMismatchedUidDoc',
  uid: 'admin-p18-mismatch',
  claims: { admin: true, role: 'ADMIN' },
};
const OWNER_A: EmulatorIdentity = { label: 'OwnerA', uid: 'owner-p18-a' };
const OWNER_B: EmulatorIdentity = { label: 'OwnerB', uid: 'owner-p18-b' };
const OWNER_SUSP: EmulatorIdentity = { label: 'OwnerSuspended', uid: 'owner-p18-susp' };
const OWNER_INACT: EmulatorIdentity = { label: 'OwnerInactive', uid: 'owner-p18-inact' };
const CUST_A: EmulatorIdentity = { label: 'CustomerA', uid: 'cust-p18-a' };
const CUST_B: EmulatorIdentity = { label: 'CustomerB', uid: 'cust-p18-b' };
const CUST_UNLINKED: EmulatorIdentity = { label: 'CustomerUnlinked', uid: 'cust-p18-unlinked' };

const DAIRY_A = 'DAIRY_P18_A';
const DAIRY_B = 'DAIRY_P18_B';
const DAIRY_SUSP = 'DAIRY_P18_SUSP';
const DAIRY_INACT = 'DAIRY_P18_INACT';

let cfg: EmulatorEnvConfig;

function ownerDoc(params: {
  uid: string;
  code: string;
  dairyId: string;
  status: 'ACTIVE' | 'INACTIVE' | 'SUSPENDED';
  sessionVersion?: number;
}): Record<string, unknown> {
  return {
    ownerUid: params.uid,
    ownerCode: params.code,
    tenantDairyId: params.dairyId,
    authEmail: `${params.uid.toLowerCase()}@owners.dairysphere.app`,
    ownerName: `Synthetic ${params.code}`,
    mobileNumber: '9800000099',
    fullAddress: 'Synthetic Review Road',
    village: 'ReviewVillage',
    taluka: 'ReviewTaluka',
    district: 'ReviewDistrict',
    state: 'Maharashtra',
    registrationDate: '2026-12-01',
    status: params.status,
    sessionVersion: params.sessionVersion ?? 1,
    dairyName: `Dairy ${params.code}`,
    dairyContactNumber: '9800000099',
    planType: 'SPARK_FREE',
    validFrom: '2026-12-01',
    paymentStatus: 'ACTIVE',
  };
}

function accessMetaDoc(
  uid: string,
  code: string,
  dairyId: string,
  status: 'ACTIVE' | 'INACTIVE' | 'SUSPENDED'
): Record<string, unknown> {
  return { ownerUid: uid, ownerCode: code, tenantDairyId: dairyId, status };
}

function tenantSyncRecordOp(params: {
  dairyId: string;
  ownerUid: string;
  entityType: string;
  syncUuid: string;
  localRecordId: number;
  recordVersion?: number;
  financialProtected?: boolean;
  payload?: Record<string, unknown>;
  opId?: string;
  isCreate?: boolean;
  existingCreatedAt?: Date;
}): CommitWriteOp {
  const recordKey = `${params.entityType}_${params.syncUuid}`;
  const payloadJson = JSON.stringify(params.payload ?? { amount: '100.00' });
  const isCreate = params.isCreate ?? true;
  const fields: Record<string, unknown> = {
    tenantDairyId: params.dairyId,
    ownerUid: params.ownerUid,
    recordKey,
    entityType: params.entityType,
    localRecordId: params.localRecordId,
    syncUuid: params.syncUuid,
    recordVersion: params.recordVersion ?? 1,
    deleted: false,
    financialProtected: params.financialProtected ?? true,
    checksumSha256: sha256HexNode(payloadJson),
    payloadJson,
    lastOperationId: params.opId ?? `OP_${params.syncUuid}`,
    clientUpdatedAtMillis: Date.now(),
  };
  if (!isCreate && params.existingCreatedAt) {
    fields.createdAt = params.existingCreatedAt;
  }
  return {
    path: `dairies/${params.dairyId}/sync_records/${recordKey}`,
    fields,
    serverTimestampFields: isCreate ? ['createdAt', 'updatedAt'] : ['updatedAt'],
  };
}

function portalSummaryDoc(params: {
  dairyId: string;
  customerUid: string;
  ownerUid: string;
  customerCode: string;
}): Record<string, unknown> {
  return {
    dairyId: params.dairyId,
    customerUid: params.customerUid,
    ownerUid: params.ownerUid,
    customerCode: params.customerCode,
    totalMilkLiters: 12.5,
    outstandingBalance: 450,
    feedOutstanding: 100,
  };
}

function slipDoc(params: {
  slipId: string;
  dairyId: string;
  ownerUid: string;
  customerId: number;
  customerUid?: string | null;
  fileName?: string;
  storagePath?: string;
  recordVersion?: number;
  existingCreatedAt?: Date;
}): { fields: Record<string, unknown>; serverTimestampFields: string[] } {
  const fileName = params.fileName ?? 'bill_2026_12.pdf';
  const defaultPath = params.customerUid
    ? `customer_slips/${params.ownerUid}/${params.customerUid}/${fileName}`
    : `customer_slips/${params.ownerUid}/dairy_${params.dairyId}_cust_${params.customerId}/${fileName}`;
  const fields: Record<string, unknown> = {
    slipId: params.slipId,
    dairyId: params.dairyId,
    ownerId: 1,
    ownerUid: params.ownerUid,
    customerId: params.customerId,
    customerCode: `C-${params.customerId}`,
    customerName: 'Synthetic Farmer',
    milkType: 'COW',
    slipType: 'TEN_DAY_SLIP',
    session: 'ALL',
    storagePath: params.storagePath ?? defaultPath,
    fileName,
    checksumSha256: sha256HexNode(`pdf:${params.slipId}`),
    fileSizeBytes: 1024,
    recordVersion: params.recordVersion ?? 1,
    syncStatus: 'SYNCED',
  };
  if (params.customerUid !== undefined) {
    fields.customerUid = params.customerUid;
  }
  const isUpdate = Boolean(params.existingCreatedAt);
  if (isUpdate && params.existingCreatedAt) {
    fields.createdAt = params.existingCreatedAt;
  }
  return {
    fields,
    serverTimestampFields: isUpdate ? ['updatedAt'] : ['createdAt', 'updatedAt'],
  };
}

function auditHistoryOp(params: {
  dairyId: string;
  ownerUid: string;
  auditUuid: string;
  extra?: Record<string, unknown>;
}): CommitWriteOp {
  return {
    path: `dairies/${params.dairyId}/audit_history/${params.auditUuid}`,
    fields: {
      tenantDairyId: params.dairyId,
      ownerUid: params.ownerUid,
      auditUuid: params.auditUuid,
      auditId: 1,
      moduleName: 'LEDGER',
      recordId: '10',
      actionType: 'CREATE',
      actionDate: '2026-12-30',
      actionTime: '10:00:00',
      performedBy: 'OwnerA',
      diffSummary: 'Created ledger entry',
      ...(params.extra ?? {}),
    },
    serverTimestampFields: ['syncedAt'],
  };
}

function recycleBinOp(params: {
  dairyId: string;
  ownerUid: string;
  recycleUuid: string;
  status: 'IN_BIN' | 'RESTORED' | 'PERMANENTLY_DELETED';
  displayTitle?: string;
}): CommitWriteOp {
  return {
    path: `dairies/${params.dairyId}/recycle_bin/${params.recycleUuid}`,
    fields: {
      tenantDairyId: params.dairyId,
      ownerUid: params.ownerUid,
      recycleUuid: params.recycleUuid,
      category: 'CUSTOMER',
      entityType: 'CUSTOMER',
      originalRecordId: 5,
      displayTitle: params.displayTitle ?? 'Synthetic Customer',
      displaySubtitle: 'C-5',
      status: params.status,
      deletedBy: 'OwnerA',
      deletedAtMillis: 1700000000000,
    },
    serverTimestampFields: ['updatedAt'],
  };
}

async function seedReviewWorld(): Promise<void> {
  const dirKeyA = sha256HexNode('OWNER:OWN-P18-A').slice(0, 32);
  const seedOps: CommitWriteOp[] = [
    {
      path: `admins/${ADMIN.uid}`,
      fields: {
        uid: ADMIN.uid,
        adminCode: 'ADM-001',
        role: 'ADMIN',
        status: 'ACTIVE',
        active: true,
      },
      serverTimestampFields: ['updatedAt'],
    },
    {
      path: `admins/${ADMIN_SUSPENDED_DOC.uid}`,
      fields: {
        uid: ADMIN_SUSPENDED_DOC.uid,
        adminCode: 'ADM-001',
        role: 'ADMIN',
        status: 'SUSPENDED',
        active: true,
      },
      serverTimestampFields: ['updatedAt'],
    },
    {
      path: `admins/${ADMIN_INACTIVE_DOC.uid}`,
      fields: {
        uid: ADMIN_INACTIVE_DOC.uid,
        adminCode: 'ADM-001',
        role: 'ADMIN',
        status: 'ACTIVE',
        active: false,
      },
      serverTimestampFields: ['updatedAt'],
    },
    {
      path: `admins/${ADMIN_NON_ADM001.uid}`,
      fields: {
        uid: ADMIN_NON_ADM001.uid,
        adminCode: 'ADM-002',
        role: 'ADMIN',
        status: 'ACTIVE',
        active: true,
      },
      serverTimestampFields: ['updatedAt'],
    },
    {
      path: `admins/${ADMIN_MISMATCHED_UID.uid}`,
      fields: {
        uid: 'different-uid-value',
        adminCode: 'ADM-001',
        role: 'ADMIN',
        status: 'ACTIVE',
        active: true,
      },
      serverTimestampFields: ['updatedAt'],
    },
    {
      path: `owners/${OWNER_A.uid}`,
      fields: ownerDoc({ uid: OWNER_A.uid!, code: 'OWN-P18-A', dairyId: DAIRY_A, status: 'ACTIVE' }),
      serverTimestampFields: ['updatedAt'],
    },
    {
      path: `owners/${OWNER_B.uid}`,
      fields: ownerDoc({ uid: OWNER_B.uid!, code: 'OWN-P18-B', dairyId: DAIRY_B, status: 'ACTIVE' }),
      serverTimestampFields: ['updatedAt'],
    },
    {
      path: `owners/${OWNER_SUSP.uid}`,
      fields: ownerDoc({
        uid: OWNER_SUSP.uid!,
        code: 'OWN-P18-S',
        dairyId: DAIRY_SUSP,
        status: 'SUSPENDED',
      }),
      serverTimestampFields: ['updatedAt'],
    },
    {
      path: `owners/${OWNER_INACT.uid}`,
      fields: ownerDoc({
        uid: OWNER_INACT.uid!,
        code: 'OWN-P18-I',
        dairyId: DAIRY_INACT,
        status: 'INACTIVE',
      }),
      serverTimestampFields: ['updatedAt'],
    },
    {
      path: `dairies/${DAIRY_A}/meta/access`,
      fields: accessMetaDoc(OWNER_A.uid!, 'OWN-P18-A', DAIRY_A, 'ACTIVE'),
      serverTimestampFields: ['updatedAt'],
    },
    {
      path: `dairies/${DAIRY_B}/meta/access`,
      fields: accessMetaDoc(OWNER_B.uid!, 'OWN-P18-B', DAIRY_B, 'ACTIVE'),
      serverTimestampFields: ['updatedAt'],
    },
    {
      path: `dairies/${DAIRY_SUSP}/meta/access`,
      fields: accessMetaDoc(OWNER_SUSP.uid!, 'OWN-P18-S', DAIRY_SUSP, 'SUSPENDED'),
      serverTimestampFields: ['updatedAt'],
    },
    {
      path: `dairies/${DAIRY_INACT}/meta/access`,
      fields: accessMetaDoc(OWNER_INACT.uid!, 'OWN-P18-I', DAIRY_INACT, 'INACTIVE'),
      serverTimestampFields: ['updatedAt'],
    },
    {
      path: `owner_login_directory/${dirKeyA}`,
      fields: { authEmail: 'owner-p18-a@owners.dairysphere.app' },
      serverTimestampFields: ['updatedAt'],
    },
    {
      path: `dairies/${DAIRY_A}/customer_portal/${CUST_A.uid}`,
      fields: portalSummaryDoc({
        dairyId: DAIRY_A,
        customerUid: CUST_A.uid!,
        ownerUid: OWNER_A.uid!,
        customerCode: 'C-1',
      }),
      serverTimestampFields: ['updatedAt'],
    },
    {
      path: `dairies/${DAIRY_B}/customer_portal/${CUST_B.uid}`,
      fields: portalSummaryDoc({
        dairyId: DAIRY_B,
        customerUid: CUST_B.uid!,
        ownerUid: OWNER_B.uid!,
        customerCode: 'C-2',
      }),
      serverTimestampFields: ['updatedAt'],
    },
    {
      path: `dairies/${DAIRY_A}/customer_slips/SLIP_A_1`,
      ...slipDoc({
        slipId: 'SLIP_A_1',
        dairyId: DAIRY_A,
        ownerUid: OWNER_A.uid!,
        customerId: 1,
        customerUid: CUST_A.uid!,
      }),
    },
    {
      path: `dairies/${DAIRY_B}/customer_slips/SLIP_B_1`,
      ...slipDoc({
        slipId: 'SLIP_B_1',
        dairyId: DAIRY_B,
        ownerUid: OWNER_B.uid!,
        customerId: 2,
        customerUid: CUST_B.uid!,
      }),
    },
    tenantSyncRecordOp({
      dairyId: DAIRY_A,
      ownerUid: OWNER_A.uid!,
      entityType: 'LEDGER_TRANSACTION',
      syncUuid: 'led_a_1',
      localRecordId: 1,
      financialProtected: true,
    }),
    tenantSyncRecordOp({
      dairyId: DAIRY_B,
      ownerUid: OWNER_B.uid!,
      entityType: 'MILK_COLLECTION',
      syncUuid: 'milk_b_1',
      localRecordId: 2,
      financialProtected: true,
    }),
    {
      path: `dairies/${DAIRY_A}/sync_operations/OP_A_1`,
      fields: {
        tenantDairyId: DAIRY_A,
        ownerUid: OWNER_A.uid!,
        operationId: 'OP_A_1',
        entityType: 'LEDGER_TRANSACTION',
        localRecordId: 1,
        syncUuid: 'led_a_1',
        operationType: 'CREATE',
        recordVersion: 1,
      },
      serverTimestampFields: ['appliedAt'],
    },
    auditHistoryOp({ dairyId: DAIRY_A, ownerUid: OWNER_A.uid!, auditUuid: 'AUD_A_1' }),
    recycleBinOp({ dairyId: DAIRY_A, ownerUid: OWNER_A.uid!, recycleUuid: 'BIN_A_1', status: 'IN_BIN' }),
  ];

  assertAllowed(await commitWritesAs(cfg, EMU_ADMIN_BYPASS, seedOps), 'seed Phase 18 review world');
}

before(async () => {
  cfg = resolveTestEmulatorEnv();
  await assertEmulatorReachable(cfg);
});

beforeEach(async () => {
  await clearEmulatorDatabase(cfg);
  await seedReviewWorld();
});

test('P18.1 Unauthorized Admin access, fake Admin claims, and ADM-001 singleton gap reproduction', async () => {
  // Missing one of the two custom claims must be denied
  assertDenied(
    await listCollectionAs(cfg, ADMIN_MISSING_ROLE_CLAIM, 'owners'),
    'admin claim without role=ADMIN cannot list owners'
  );
  assertDenied(
    await listCollectionAs(cfg, ADMIN_MISSING_BOOL_CLAIM, 'owners'),
    'role=ADMIN without admin=true cannot list owners'
  );
  // Claims present without /admins doc, or with suspended/inactive /admins doc
  assertDenied(
    await listCollectionAs(cfg, ADMIN_NO_DOC, 'owners'),
    'admin claims without /admins/{uid} doc cannot list owners'
  );
  assertDenied(
    await listCollectionAs(cfg, ADMIN_SUSPENDED_DOC, 'owners'),
    'suspended /admins doc cannot list owners'
  );
  assertDenied(
    await listCollectionAs(cfg, ADMIN_INACTIVE_DOC, 'owners'),
    'inactive /admins doc cannot list owners'
  );
  // Non-admin helpline write and /admins list/self-promotion denied
  assertDenied(
    await commitWritesAs(cfg, OWNER_A, [
      {
        path: 'app_config/helpline',
        fields: {
          helplineNumber: '9876543210',
          updatedByUid: OWNER_A.uid,
          updatedByAdminCode: 'OWN-P18-A',
        },
        serverTimestampFields: ['updatedAt'],
      },
    ]),
    'owner cannot write helpline config'
  );
  assertDenied(await listCollectionAs(cfg, ADMIN, 'admins'), 'nobody can list /admins');
  assertDenied(
    await commitWritesAs(cfg, ADMIN, [
      {
        path: `admins/${ADMIN.uid}`,
        fields: { uid: ADMIN.uid, adminCode: 'ADM-001', role: 'ADMIN', status: 'ACTIVE', active: true },
        serverTimestampFields: ['updatedAt'],
      },
    ]),
    'even GlobalAdmin cannot overwrite /admins via client rules'
  );
  // Server-only collections remain locked even for GlobalAdmin
  for (const locked of ['server_locks/lock1', 'admin_credentials/a1', 'admin_user_ids/u1', 'admin_auth_rate_limits/b1']) {
    assertDenied(await getDocAs(cfg, ADMIN, locked), `GlobalAdmin denied ${locked}`);
  }
  // Legitimate GlobalAdmin allowed (matching uid + ADM-001 + custom claims)
  assertAllowed(await listCollectionAs(cfg, ADMIN, 'owners'), 'GlobalAdmin can list owners');
  // Phase 19 hardened checks: ADM-002 and mismatched uid MUST be denied
  assertDenied(
    await listCollectionAs(cfg, ADMIN_NON_ADM001, 'owners'),
    'Phase 19: ADM-002 admin doc rejected by isGlobalAdmin()'
  );
  assertDenied(
    await listCollectionAs(cfg, ADMIN_MISMATCHED_UID, 'owners'),
    'Phase 19: mismatched uid admin doc rejected by isGlobalAdmin()'
  );
});

test('P18.2 Owner A vs Owner B cross-tenant isolation across all dairy subcollections', async () => {
  assertDenied(await getDocAs(cfg, OWNER_A, `owners/${OWNER_B.uid}`), 'Owner A denied Owner B profile');
  assertDenied(await listCollectionAs(cfg, OWNER_A, 'owners'), 'Owner A denied listing owners');
  assertDenied(await getDocAs(cfg, OWNER_A, `dairies/${DAIRY_B}/meta/access`), 'Owner A denied Dairy B access meta');
  assertDenied(await listCollectionAs(cfg, OWNER_A, `dairies/${DAIRY_B}/sync_records`), 'Owner A denied Dairy B sync_records');
  assertDenied(await listCollectionAs(cfg, OWNER_A, `dairies/${DAIRY_B}/sync_operations`), 'Owner A denied Dairy B sync_operations');
  assertDenied(await listCollectionAs(cfg, OWNER_A, `dairies/${DAIRY_B}/audit_history`), 'Owner A denied Dairy B audit_history');
  assertDenied(await listCollectionAs(cfg, OWNER_A, `dairies/${DAIRY_B}/recycle_bin`), 'Owner A denied Dairy B recycle_bin');
  assertDenied(await listCollectionAs(cfg, OWNER_A, `dairies/${DAIRY_B}/devices`), 'Owner A denied Dairy B devices');
  assertDenied(await listCollectionAs(cfg, OWNER_A, `dairies/${DAIRY_B}/sessions`), 'Owner A denied Dairy B sessions');
  assertDenied(
    await commitWritesAs(cfg, OWNER_A, [
      tenantSyncRecordOp({
        dairyId: DAIRY_B,
        ownerUid: OWNER_A.uid!,
        entityType: 'RATE_CHART',
        syncUuid: 'rc_cross',
        localRecordId: 9,
      }),
    ]),
    'Owner A denied writing RATE_CHART into Dairy B'
  );
  assertDenied(
    await commitWritesAs(cfg, OWNER_A, [
      tenantSyncRecordOp({
        dairyId: DAIRY_A,
        ownerUid: OWNER_B.uid!,
        entityType: 'FEED_ORDER',
        syncUuid: 'feed_spoof',
        localRecordId: 9,
      }),
    ]),
    'Owner A denied spoofing Owner B ownerUid inside Dairy A'
  );
  assertDenied(
    await commitWritesAs(cfg, OWNER_A, [
      auditHistoryOp({ dairyId: DAIRY_B, ownerUid: OWNER_A.uid!, auditUuid: 'AUD_CROSS' }),
    ]),
    'Owner A denied writing audit_history into Dairy B'
  );
  assertDenied(
    await commitWritesAs(cfg, OWNER_A, [
      recycleBinOp({ dairyId: DAIRY_B, ownerUid: OWNER_A.uid!, recycleUuid: 'BIN_CROSS', status: 'IN_BIN' }),
    ]),
    'Owner A denied writing recycle_bin into Dairy B'
  );
});

test('P18.3 Customer A vs Customer B, cross-dairy portal access, and HIGH finding reproduction', async () => {
  // Expected allowances
  assertAllowed(await getDocAs(cfg, CUST_A, `dairies/${DAIRY_A}/customer_portal/${CUST_A.uid}`), 'Customer A reads own portal');
  assertAllowed(await getDocAs(cfg, CUST_A, `dairies/${DAIRY_A}/customer_slips/SLIP_A_1`), 'Customer A reads own slip');
  // Expected denials
  assertDenied(await getDocAs(cfg, CUST_A, `dairies/${DAIRY_A}/customer_portal/${CUST_B.uid}`), 'Customer A denied Customer B portal');
  assertDenied(await getDocAs(cfg, CUST_A, `dairies/${DAIRY_B}/customer_portal/${CUST_B.uid}`), 'Customer A denied Dairy B portal');
  assertDenied(await getDocAs(cfg, CUST_A, `dairies/${DAIRY_B}/customer_slips/SLIP_B_1`), 'Customer A denied Dairy B slip');
  assertDenied(await listCollectionAs(cfg, CUST_A, `dairies/${DAIRY_A}/customer_portal`), 'Customer A denied listing customer_portal');
  assertDenied(await listCollectionAs(cfg, CUST_A, `dairies/${DAIRY_A}/customer_slips`), 'Customer A denied unfiltered listing customer_slips');
  assertDenied(await listCollectionAs(cfg, CUST_A, `dairies/${DAIRY_A}/sync_records`), 'Customer A denied tenant sync_records');
  assertDenied(await listCollectionAs(cfg, CUST_UNLINKED, `dairies/${DAIRY_A}/customer_portal`), 'Unlinked customer denied portal list');
  assertDenied(await deleteDocAs(cfg, CUST_A, `dairies/${DAIRY_A}/customer_slips/SLIP_A_1`), 'Customer A denied deleting own slip');
  // Phase 19 hardened checks: unlinked Customer & cross-dairy/self-owned portal & slip creates DENIED
  assertDenied(
    await commitWritesAs(cfg, CUST_UNLINKED, [
      {
        path: `dairies/${DAIRY_A}/customer_portal/${CUST_UNLINKED.uid}`,
        fields: portalSummaryDoc({
          dairyId: DAIRY_A,
          customerUid: CUST_UNLINKED.uid!,
          ownerUid: CUST_UNLINKED.uid!,
          customerCode: 'C-FORGED',
        }),
        serverTimestampFields: ['updatedAt'],
      },
    ]),
    'Phase 19: unlinked customer denied creating customer_portal doc inside Dairy A'
  );
  assertDenied(
    await commitWritesAs(cfg, CUST_UNLINKED, [
      {
        path: `dairies/${DAIRY_A}/customer_slips/SLIP_FORGED`,
        ...slipDoc({
          slipId: 'SLIP_FORGED',
          dairyId: DAIRY_A,
          ownerUid: CUST_UNLINKED.uid!,
          customerId: 99,
          customerUid: CUST_UNLINKED.uid!,
        }),
      },
    ]),
    'Phase 19: unlinked customer denied creating customer_slips doc inside Dairy A'
  );
  // Active Owner cannot create self-owned spoofed portal doc or cross-dairy portal doc
  assertDenied(
    await commitWritesAs(cfg, OWNER_A, [
      {
        path: `dairies/${DAIRY_A}/customer_portal/${OWNER_A.uid}`,
        fields: portalSummaryDoc({
          dairyId: DAIRY_A,
          customerUid: OWNER_A.uid!,
          ownerUid: OWNER_A.uid!,
          customerCode: 'C-SELF',
        }),
        serverTimestampFields: ['updatedAt'],
      },
    ]),
    'Phase 19: Active Owner A denied self-owned spoofed customer_portal doc'
  );
  assertDenied(
    await commitWritesAs(cfg, OWNER_A, [
      {
        path: `dairies/${DAIRY_B}/customer_portal/${CUST_UNLINKED.uid}`,
        fields: portalSummaryDoc({
          dairyId: DAIRY_B,
          customerUid: CUST_UNLINKED.uid!,
          ownerUid: OWNER_A.uid!,
          customerCode: 'C-CROSS',
        }),
        serverTimestampFields: ['updatedAt'],
      },
    ]),
    'Phase 19: Active Owner A denied cross-dairy customer_portal creation in Dairy B'
  );
  // Active Owner CAN create a valid portal doc for a different customer UID in their own dairy
  assertAllowed(
    await commitWritesAs(cfg, OWNER_A, [
      {
        path: `dairies/${DAIRY_A}/customer_portal/${CUST_UNLINKED.uid}`,
        fields: portalSummaryDoc({
          dairyId: DAIRY_A,
          customerUid: CUST_UNLINKED.uid!,
          ownerUid: OWNER_A.uid!,
          customerCode: 'C-NEW',
        }),
        serverTimestampFields: ['updatedAt'],
      },
    ]),
    'Phase 19: Active Owner A allowed to create valid customer_portal doc in own dairy'
  );
  // Slip late customerUid linking: null -> unlinked DENIED, null -> linked portal ALLOWED, non-null reassignment DENIED
  assertAllowed(
    await commitWritesAs(cfg, OWNER_A, [
      {
        path: `dairies/${DAIRY_A}/customer_slips/SLIP_UNLINKED_INIT`,
        ...slipDoc({
          slipId: 'SLIP_UNLINKED_INIT',
          dairyId: DAIRY_A,
          ownerUid: OWNER_A.uid!,
          customerId: 12,
          customerUid: null,
        }),
      },
    ]),
    'Phase 19: Active Owner A creates slip with null customerUid (Android-compatible)'
  );
  const createdSlipSnap = await getDocAs(cfg, OWNER_A, `dairies/${DAIRY_A}/customer_slips/SLIP_UNLINKED_INIT`);
  const createdAtStr =
    ((createdSlipSnap.body as { fields?: { createdAt?: { timestampValue?: string } } }).fields?.createdAt?.timestampValue) ??
    new Date().toISOString();
  const createdAtDate = new Date(createdAtStr);
  assertDenied(
    await commitWritesAs(cfg, OWNER_A, [
      {
        path: `dairies/${DAIRY_A}/customer_slips/SLIP_UNLINKED_INIT`,
        ...slipDoc({
          slipId: 'SLIP_UNLINKED_INIT',
          dairyId: DAIRY_A,
          ownerUid: OWNER_A.uid!,
          customerId: 12,
          customerUid: CUST_B.uid!,
          recordVersion: 2,
          existingCreatedAt: createdAtDate,
        }),
      },
    ]),
    'Phase 19: late linking slip to non-portal customerUid rejected'
  );
  assertAllowed(
    await commitWritesAs(cfg, OWNER_A, [
      {
        path: `dairies/${DAIRY_A}/customer_slips/SLIP_UNLINKED_INIT`,
        ...slipDoc({
          slipId: 'SLIP_UNLINKED_INIT',
          dairyId: DAIRY_A,
          ownerUid: OWNER_A.uid!,
          customerId: 12,
          customerUid: CUST_UNLINKED.uid!,
          recordVersion: 2,
          existingCreatedAt: createdAtDate,
        }),
      },
    ]),
    'Phase 19: late linking slip to verified portal customerUid in same dairy allowed'
  );
  assertDenied(
    await commitWritesAs(cfg, OWNER_A, [
      {
        path: `dairies/${DAIRY_A}/customer_slips/SLIP_UNLINKED_INIT`,
        ...slipDoc({
          slipId: 'SLIP_UNLINKED_INIT',
          dairyId: DAIRY_A,
          ownerUid: OWNER_A.uid!,
          customerId: 12,
          customerUid: CUST_A.uid!,
          recordVersion: 3,
          existingCreatedAt: createdAtDate,
        }),
      },
    ]),
    'Phase 19: reassigning non-null customerUid on slip denied'
  );
});

test('P18.4 Inactive & suspended Owner tenant access blocked across sync, portal, and slips', async () => {
  for (const [identity, dairyId] of [
    [OWNER_SUSP, DAIRY_SUSP],
    [OWNER_INACT, DAIRY_INACT],
  ] as const) {
    assertDenied(await listCollectionAs(cfg, identity, `dairies/${dairyId}/sync_records`), `${identity.label} denied sync_records`);
    assertDenied(await listCollectionAs(cfg, identity, `dairies/${dairyId}/audit_history`), `${identity.label} denied audit_history`);
    assertDenied(await listCollectionAs(cfg, identity, `dairies/${dairyId}/recycle_bin`), `${identity.label} denied recycle_bin`);
    assertDenied(await listCollectionAs(cfg, identity, `dairies/${dairyId}/devices`), `${identity.label} denied devices`);
    assertDenied(await listCollectionAs(cfg, identity, `dairies/${dairyId}/sessions`), `${identity.label} denied sessions`);
    // Phase 19 hardened checks: suspended/inactive Owner denied creating customer_portal and customer_slips
    assertDenied(
      await commitWritesAs(cfg, identity, [
        {
          path: `dairies/${dairyId}/customer_portal/${CUST_A.uid}`,
          fields: portalSummaryDoc({
            dairyId,
            customerUid: CUST_A.uid!,
            ownerUid: identity.uid!,
            customerCode: 'C-SUSP',
          }),
          serverTimestampFields: ['updatedAt'],
        },
      ]),
      `Phase 19: ${identity.label} denied creating customer_portal doc`
    );
    assertDenied(
      await commitWritesAs(cfg, identity, [
        {
          path: `dairies/${dairyId}/customer_slips/SLIP_BY_${identity.label.toUpperCase()}`,
          ...slipDoc({
            slipId: `SLIP_BY_${identity.label.toUpperCase()}`,
            dairyId,
            ownerUid: identity.uid!,
            customerId: 7,
            customerUid: CUST_A.uid!,
          }),
        },
      ]),
      `Phase 19: ${identity.label} denied creating customer_slips doc`
    );
  }
});

test('P18.5 Unauthorized financial writes, 10-type financialProtected enforcement, and Android compatibility', async () => {
  const alwaysProtectedTypes = [
    'LEDGER_TRANSACTION',
    'ADVANCE',
    'ADVANCE_ADJUSTMENT',
    'RECEIPT',
    'FEED_PURCHASE',
    'FEED_ORDER',
    'FEED_PAYMENT',
    'DAIRY_EXPENSE',
    'DAIRY_INCOME',
    'SALARY_SLIP',
  ];
  for (const entityType of ['MILK_COLLECTION', 'LEDGER_TRANSACTION', 'ADVANCE', 'SALARY_SLIP', 'FEED_ORDER']) {
    assertDenied(
      await commitWritesAs(cfg, UNAUTH, [
        tenantSyncRecordOp({
          dairyId: DAIRY_A,
          ownerUid: OWNER_A.uid!,
          entityType,
          syncUuid: `unauth_${entityType.toLowerCase()}`,
          localRecordId: 50,
        }),
      ]),
      `unauth denied creating ${entityType}`
    );
    assertDenied(
      await commitWritesAs(cfg, CUST_A, [
        tenantSyncRecordOp({
          dairyId: DAIRY_A,
          ownerUid: CUST_A.uid!,
          entityType,
          syncUuid: `cust_${entityType.toLowerCase()}`,
          localRecordId: 51,
        }),
      ]),
      `Customer A denied creating ${entityType}`
    );
  }
  // Tenant hard delete strictly denied
  assertDenied(
    await deleteDocAs(cfg, OWNER_A, `dairies/${DAIRY_A}/sync_records/LEDGER_TRANSACTION_led_a_1`),
    'Owner A denied hard-deleting tenant sync_record'
  );
  // Phase 19 hardened check: all 10 always-protected financial types reject financialProtected=false on create
  for (const entityType of alwaysProtectedTypes) {
    assertDenied(
      await commitWritesAs(cfg, OWNER_A, [
        tenantSyncRecordOp({
          dairyId: DAIRY_A,
          ownerUid: OWNER_A.uid!,
          entityType,
          syncUuid: `unprot_${entityType.toLowerCase()}`,
          localRecordId: 60,
          financialProtected: false,
        }),
      ]),
      `Phase 19: ${entityType} with financialProtected=false rejected`
    );
  }
  // Valid financial record creation succeeds with financialProtected=true
  assertAllowed(
    await commitWritesAs(cfg, OWNER_A, [
      tenantSyncRecordOp({
        dairyId: DAIRY_A,
        ownerUid: OWNER_A.uid!,
        entityType: 'SALARY_SLIP',
        syncUuid: 'slip_prot_ok',
        localRecordId: 61,
        financialProtected: true,
      }),
    ]),
    'Phase 19: valid financial SALARY_SLIP creation with financialProtected=true allowed'
  );
  // Android compatibility check: unrated MILK_COLLECTION remains allowed with financialProtected=false
  // because Android SyncQueueEnqueuer.kt:214 only protects rateStatus == CALCULATED || isReversed.
  assertAllowed(
    await commitWritesAs(cfg, OWNER_A, [
      tenantSyncRecordOp({
        dairyId: DAIRY_A,
        ownerUid: OWNER_A.uid!,
        entityType: 'MILK_COLLECTION',
        syncUuid: 'milk_pending_android',
        localRecordId: 62,
        financialProtected: false,
        payload: { rateStatus: 'PENDING' },
      }),
    ]),
    'Android compat: pending MILK_COLLECTION allowed with financialProtected=false'
  );
  // Legacy /users/{uid}/sync_records intentionally left unchanged until Android migration
  assertAllowed(
    await commitWritesAs(cfg, OWNER_SUSP, [
      {
        path: `users/${OWNER_SUSP.uid}/sync_records/LEDGER_TRANSACTION_legacy_1`,
        fields: {
          userId: OWNER_SUSP.uid,
          recordKey: 'LEDGER_TRANSACTION_legacy_1',
          entityType: 'LEDGER_TRANSACTION',
          localRecordId: 1,
          syncUuid: 'legacy_1',
          recordVersion: 1,
          deleted: false,
          financialProtected: false,
          checksumSha256: sha256HexNode('{}'),
          payloadJson: '{}',
          lastOperationId: 'OP_LEG_1',
        },
        serverTimestampFields: ['createdAt', 'updatedAt'],
      },
    ]),
    'Android compat: legacy /users/{uid}/sync_records left unchanged pending Android migration'
  );
  assertAllowed(
    await deleteDocAs(cfg, OWNER_SUSP, `users/${OWNER_SUSP.uid}/sync_records/LEDGER_TRANSACTION_legacy_1`),
    'Android compat: legacy /users/{uid}/sync_records delete behavior unchanged pending Android migration'
  );
});

test('P18.6 Audit history & sync_operations immutability and field checks', async () => {
  assertDenied(
    await commitWritesAs(cfg, OWNER_A, [
      auditHistoryOp({ dairyId: DAIRY_A, ownerUid: OWNER_A.uid!, auditUuid: 'AUD_A_1', extra: { diffSummary: 'tampered' } }),
    ]),
    'Owner A denied updating audit_history'
  );
  assertDenied(
    await deleteDocAs(cfg, OWNER_A, `dairies/${DAIRY_A}/audit_history/AUD_A_1`),
    'Owner A denied deleting audit_history'
  );
  assertDenied(
    await deleteDocAs(cfg, ADMIN, `dairies/${DAIRY_A}/audit_history/AUD_A_1`),
    'GlobalAdmin denied deleting audit_history'
  );
  assertDenied(
    await commitWritesAs(cfg, OWNER_A, [
      auditHistoryOp({ dairyId: DAIRY_A, ownerUid: OWNER_B.uid!, auditUuid: 'AUD_WRONG_OWNER' }),
    ]),
    'Owner A denied mismatched ownerUid in audit_history'
  );
  assertDenied(
    await commitWritesAs(cfg, OWNER_A, [
      auditHistoryOp({
        dairyId: DAIRY_A,
        ownerUid: OWNER_A.uid!,
        auditUuid: 'AUD_WITH_SECRET',
        extra: { passwordHash: 'must-be-blocked' },
      }),
    ]),
    'Owner A denied injecting forbidden passwordHash field in audit_history'
  );
  assertDenied(
    await deleteDocAs(cfg, OWNER_A, `dairies/${DAIRY_A}/sync_operations/OP_A_1`),
    'Owner A denied deleting sync_operations'
  );
  assertDenied(
    await commitWritesAs(cfg, OWNER_A, [
      {
        path: `dairies/${DAIRY_A}/sync_operations/OP_A_1`,
        fields: {
          tenantDairyId: DAIRY_A,
          ownerUid: OWNER_A.uid!,
          operationId: 'OP_A_1',
          entityType: 'LEDGER_TRANSACTION',
          localRecordId: 1,
          syncUuid: 'led_a_1',
          operationType: 'UPDATE',
          recordVersion: 2,
        },
        serverTimestampFields: ['appliedAt'],
      },
    ]),
    'Owner A denied updating sync_operations'
  );
});

test('P18.7 Customer slip privacy & path traversal protections', async () => {
  assertDenied(
    await commitWritesAs(cfg, OWNER_A, [
      {
        path: `dairies/${DAIRY_A}/customer_slips/SLIP_BAD_EXT`,
        ...slipDoc({
          slipId: 'SLIP_BAD_EXT',
          dairyId: DAIRY_A,
          ownerUid: OWNER_A.uid!,
          customerId: 1,
          customerUid: CUST_A.uid!,
          fileName: 'bill.html',
        }),
      },
    ]),
    'non-PDF customer slip rejected'
  );
  assertDenied(
    await commitWritesAs(cfg, OWNER_A, [
      {
        path: `dairies/${DAIRY_A}/customer_slips/SLIP_TRAVERSAL`,
        ...slipDoc({
          slipId: 'SLIP_TRAVERSAL',
          dairyId: DAIRY_A,
          ownerUid: OWNER_A.uid!,
          customerId: 1,
          customerUid: CUST_A.uid!,
          fileName: '../secret.pdf',
          storagePath: `customer_slips/${OWNER_A.uid}/${CUST_A.uid}/../secret.pdf`,
        }),
      },
    ]),
    'path traversal customer slip rejected'
  );
  assertDenied(
    await commitWritesAs(cfg, OWNER_A, [
      {
        path: `dairies/${DAIRY_A}/customer_slips/SLIP_MISMATCH_PATH`,
        ...slipDoc({
          slipId: 'SLIP_MISMATCH_PATH',
          dairyId: DAIRY_A,
          ownerUid: OWNER_A.uid!,
          customerId: 1,
          customerUid: CUST_A.uid!,
          fileName: 'ok.pdf',
          storagePath: `customer_slips/${OWNER_A.uid}/${CUST_B.uid}/ok.pdf`,
        }),
      },
    ]),
    'mismatched customerUid storagePath rejected'
  );
  assertDenied(
    await getDocAs(cfg, OWNER_B, `dairies/${DAIRY_A}/customer_slips/SLIP_A_1`),
    'Owner B denied reading Dairy A customer slip'
  );
});

test('P18.8 owner_login_directory privacy, listing denial, and key validation', async () => {
  const validKey = sha256HexNode('OWNER:OWN-P18-A').slice(0, 32);
  const badKeyUpper = validKey.toUpperCase();
  const badKeyShort = validKey.slice(0, 16);

  assertDenied(await listCollectionAs(cfg, UNAUTH, 'owner_login_directory'), 'unauth cannot list directory');
  assertDenied(await listCollectionAs(cfg, OWNER_A, 'owner_login_directory'), 'owner cannot list directory');
  assertDenied(await listCollectionAs(cfg, ADMIN, 'owner_login_directory'), 'even GlobalAdmin cannot list directory');
  assertDenied(await getDocAs(cfg, UNAUTH, `owner_login_directory/${badKeyUpper}`), 'uppercase key rejected');
  assertDenied(await getDocAs(cfg, UNAUTH, `owner_login_directory/${badKeyShort}`), 'short key rejected');
  assertDenied(
    await commitWritesAs(cfg, ADMIN, [
      {
        path: `owner_login_directory/${sha256HexNode('OWNER:BAD-EXTRA').slice(0, 32)}`,
        fields: { authEmail: 'owner-x@owners.dairysphere.app', ownerCode: 'NOPE' },
        serverTimestampFields: ['updatedAt'],
      },
    ]),
    'directory doc rejects extra fields like ownerCode'
  );
  assertDenied(
    await commitWritesAs(cfg, ADMIN, [
      {
        path: `owner_login_directory/${sha256HexNode('OWNER:BAD-EMAIL').slice(0, 32)}`,
        fields: { authEmail: 'personal@gmail.com' },
        serverTimestampFields: ['updatedAt'],
      },
    ]),
    'directory doc rejects non-synthetic email domain'
  );
  // Documented Spark limitation: valid 32-hex unauthenticated get succeeds returning only authEmail + updatedAt
  const validLookup = await getDocAs(cfg, UNAUTH, `owner_login_directory/${validKey}`);
  assertAllowed(validLookup, 'valid 32-hex pre-auth lookup returns minimal mapping');
  const fields = ((validLookup.body as { fields?: Record<string, unknown> }).fields) ?? {};
  assert.deepEqual(Object.keys(fields).sort(), ['authEmail', 'updatedAt']);
});

test('P18.9 Recycle Bin status transitions & hard-delete denial', async () => {
  assertDenied(
    await commitWritesAs(cfg, OWNER_A, [
      recycleBinOp({ dairyId: DAIRY_A, ownerUid: OWNER_A.uid!, recycleUuid: 'BIN_BAD_INIT', status: 'RESTORED' }),
    ]),
    'recycle_bin create must start IN_BIN'
  );
  assertDenied(
    await deleteDocAs(cfg, OWNER_A, `dairies/${DAIRY_A}/recycle_bin/BIN_A_1`),
    'recycle_bin hard delete denied'
  );
  assertAllowed(
    await commitWritesAs(cfg, OWNER_A, [
      recycleBinOp({ dairyId: DAIRY_A, ownerUid: OWNER_A.uid!, recycleUuid: 'BIN_A_1', status: 'RESTORED' }),
    ]),
    'recycle_bin transition IN_BIN -> RESTORED allowed'
  );
  assertDenied(
    await commitWritesAs(cfg, OWNER_A, [
      recycleBinOp({ dairyId: DAIRY_A, ownerUid: OWNER_A.uid!, recycleUuid: 'BIN_A_1', status: 'IN_BIN' }),
    ]),
    'recycle_bin cannot revert RESTORED -> IN_BIN'
  );
});

import test from 'node:test';
import assert from 'node:assert/strict';
import type {
  Customer,
  CustomerCloudSlip,
  CustomerPortalSummary,
  FeedOrder,
  LedgerTransaction,
  MilkCollection,
  OwnerWorkspaceData,
  SyncEntityType,
  SyncedItem,
  SyncRecordMeta,
} from '../src/types.ts';
import {
  buildCustomerPortalSummaryDoc,
  computeCustomerPortalMetrics,
  filterCustomerOwnedSlips,
  FORBIDDEN_PASSWORD_KEYS,
  resolveCustomerPortalLinkStatus,
  validateCustomerPortalLinkRequest,
  verifyCustomerPortalSessionAccess,
} from '../src/lib/customerPortalPolicy.ts';
import { evaluateCustomerPortalAccess } from '../src/lib/authPolicy.ts';
import {
  ALLOWED_SYNC_OPERATION_TYPES,
  ANDROID_SYNC_ENTITY_TYPES,
  classifySyncError,
  resolveOverallSyncStatus,
  validateSyncWriteCompatibility,
} from '../src/lib/syncHealth.ts';
import { TenantOfflineSyncQueue, type KeyValueStorage } from '../src/lib/offlineSyncQueue.ts';
import {
  executeAtomicSyncPlan,
  type AtomicCommitDeps,
  type AtomicDocSnapshot,
  type AtomicTxAdapter,
} from '../src/lib/atomicSyncRunner.ts';
import type { SyncWriteEntry } from '../src/lib/billEngine.ts';

function createMemoryStorage(): KeyValueStorage {
  const map = new Map<string, string>();
  return {
    getItem: (k) => map.get(k) ?? null,
    setItem: (k, v) => {
      map.set(k, v);
    },
  };
}

function makeMeta(
  entityType: SyncEntityType,
  syncUuid: string,
  localRecordId: number,
  recordVersion = 1,
  overrides: Partial<SyncRecordMeta> = {}
): SyncRecordMeta {
  return {
    recordKey: `${entityType}_${syncUuid}`,
    entityType,
    localRecordId,
    syncUuid,
    recordVersion,
    deleted: false,
    financialProtected: false,
    checksumSha256: 'abc',
    lastOperationId: 'op_1',
    updatedAtMillis: 1_700_000_000_000,
    ...overrides,
  };
}

function makeCustomer(
  customerId: number,
  syncUuid: string,
  code: string,
  overrides: Partial<Customer> = {},
  metaOverrides: Partial<SyncRecordMeta> = {}
): SyncedItem<Customer> {
  return {
    meta: makeMeta('CUSTOMER', syncUuid, customerId, 1, metaOverrides),
    data: {
      customerId,
      customerCode: code,
      customerName: `Producer ${code}`,
      mobileNumber: `980000000${customerId}`,
      normalizedMobileNumber: `980000000${customerId}`,
      village: 'Latur',
      milkType: 'COW',
      accountStartDate: '2026-01-01',
      status: 'ACTIVE',
      isDeleted: false,
      recordVersion: 1,
      syncUuid,
      updatedAt: 1_700_000_000_000,
      ...overrides,
    },
  };
}

function makeEmptyWorkspace(): OwnerWorkspaceData {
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
    auditHistory: [],
    recycleBin: [],
    devices: [],
    sessions: [],
    customerPortalSummaries: [],
  };
}

function makeSummary(
  dairyId: string,
  customerUid: string,
  ownerUid: string,
  customerCode: string
): CustomerPortalSummary {
  return {
    dairyId,
    customerUid,
    ownerUid,
    customerCode,
    totalMilkLiters: 12.5,
    outstandingBalance: 450,
    feedOutstanding: 100,
    updatedAtMillis: 1_700_000_000_000,
  };
}

function makeDeps(): AtomicCommitDeps {
  let seq = 0;
  return {
    serverTimestamp: () => 'SERVER_TS',
    sha256Hex: async (s) => `sha_${s.length}`,
    newOperationId: (entity, id, ver) => `OP_${entity}_${id}_V${ver}_${++seq}`,
    newAuditUuid: () => `AUD_${++seq}`,
    sanitizeId: (raw) => raw.replace(/[^A-Za-z0-9_-]/g, '_'),
    actionDate: () => '2026-12-29',
    actionTime: () => '09:00:00',
    nowMillis: () => 1_700_000_123_456,
  };
}

function createInMemoryTx(initial: Map<string, Record<string, unknown>> = new Map()) {
  const store = new Map<string, Record<string, unknown>>(initial);
  const stagedRecords = new Map<string, Record<string, unknown>>();
  const operations: Record<string, unknown>[] = [];
  const audits: Record<string, unknown>[] = [];

  const adapter: AtomicTxAdapter = {
    async getSyncRecord(recordKey: string): Promise<AtomicDocSnapshot> {
      const data = store.get(recordKey);
      return { exists: Boolean(data), data: data ? { ...data } : null };
    },
    setSyncRecord(recordKey, data) {
      stagedRecords.set(recordKey, data);
      store.set(recordKey, data);
    },
    updateSyncRecord(recordKey, data) {
      const existing = store.get(recordKey) ?? {};
      const next = { ...existing, ...data };
      stagedRecords.set(recordKey, next);
      store.set(recordKey, next);
    },
    setSyncOperation(_opId, data) {
      operations.push(data);
    },
    setAuditHistory(_auditUuid, data) {
      audits.push(data);
    },
  };
  return { adapter, store, stagedRecords, operations, audits };
}

test('Phase 4: existing Customer linking produces exact 8-field rules-compliant summary & scoped metrics', () => {
  const c1 = makeCustomer(101, 'CUST-1', 'C001');
  const c2 = makeCustomer(102, 'CUST-2', 'C002');
  const data = makeEmptyWorkspace();
  data.customers = [c1, c2];

  const col = (
    id: number,
    uuid: string,
    custId: number,
    custUuid: string,
    liters: number,
    extra: Partial<MilkCollection> = {},
    deleted = false
  ): SyncedItem<MilkCollection> => ({
    meta: makeMeta('MILK_COLLECTION', uuid, id, 1, { deleted }),
    data: {
      collectionId: id,
      customerId: custId,
      customerSyncUuid: custUuid,
      collectionDate: '2026-12-20',
      session: 'MORNING',
      milkType: 'COW',
      liters,
      fat: 4.0,
      snf: 8.5,
      ratePerLiter: 35,
      totalAmount: liters * 35,
      syncUuid: uuid,
      recordVersion: 1,
      isDeleted: deleted,
      ...extra,
    },
  });

  data.collections = [
    col(1, 'MC-1', 101, 'CUST-1', 10.25),
    col(2, 'MC-2', 101, 'CUST-1', 5.5, { isReversed: true }), // excluded
    col(3, 'MC-3', 101, 'CUST-1', 4.0, {}, true), // deleted, excluded
    col(4, 'MC-4', 102, 'CUST-2', 99.0), // other customer, excluded
  ];

  const tx = (
    id: number,
    uuid: string,
    custId: number,
    custUuid: string,
    credit: string,
    debit: string,
    status = 'ACTIVE'
  ): SyncedItem<LedgerTransaction> => ({
    meta: makeMeta('LEDGER_TRANSACTION', uuid, id, 1),
    data: {
      transactionId: id,
      customerId: custId,
      customerSyncUuid: custUuid,
      transactionDate: '2026-12-20',
      transactionType: 'MILK_BILL_CREDIT',
      referenceType: 'BILL',
      referenceId: id,
      creditAmount: credit,
      debitAmount: debit,
      balanceAfter: '0.00',
      status,
      syncUuid: uuid,
      recordVersion: 1,
    },
  });

  data.ledgerTransactions = [
    tx(1, 'TX-1', 101, 'CUST-1', '1000.00', '250.50'),
    tx(2, 'TX-2', 101, 'CUST-1', '500.00', '0.00', 'REVERSED'), // excluded
    tx(3, 'TX-3', 102, 'CUST-2', '9000.00', '0.00'), // other customer, excluded
  ];

  const ord = (
    id: number,
    uuid: string,
    custId: number,
    custUuid: string,
    pendingDueAmount: string,
    settlementMode: string
  ): SyncedItem<FeedOrder> => ({
    meta: makeMeta('FEED_ORDER', uuid, id, 1),
    data: {
      feedOrderId: id,
      orderNumber: `FO-${id}`,
      customerId: custId,
      customerSyncUuid: custUuid,
      feedProductId: 1,
      productName: 'Cattle Feed',
      quantity: '1',
      unitLabel: 'BAG',
      unitSalePrice: '1200.00',
      totalAmount: '1200.00',
      saleDate: '2026-12-20',
      settlementMode,
      pendingDueAmount,
      paidAmount: '0.00',
      billDeductedAmount: '0.00',
      status: 'OPEN',
      isDeleted: false,
      syncUuid: uuid,
      recordVersion: 1,
    },
  });

  data.feedOrders = [
    ord(1, 'FO-1', 101, 'CUST-1', '320.25', 'BILL_DEDUCTION'),
    ord(2, 'FO-2', 101, 'CUST-1', '500.00', 'CASH'), // cash excluded
    ord(3, 'FO-3', 102, 'CUST-2', '4500.00', 'BILL_DEDUCTION'), // other customer excluded
  ];

  const metrics = computeCustomerPortalMetrics(data, c1);
  assert.equal(metrics.totalMilkLiters, 10.25);
  assert.equal(metrics.outstandingBalance, 749.5);
  assert.equal(metrics.feedOutstanding, 320.25);

  const summaryDoc = buildCustomerPortalSummaryDoc({
    dairyId: 'dairy_1',
    customerUid: 'uid_cust_1',
    ownerUid: 'uid_owner_1',
    customerCode: 'c001',
    totalMilkLiters: metrics.totalMilkLiters,
    outstandingBalance: metrics.outstandingBalance,
    feedOutstanding: metrics.feedOutstanding,
    updatedAtValue: 'SERVER_TS',
  });
  assert.deepEqual(
    Object.keys(summaryDoc).sort(),
    [
      'customerCode',
      'customerUid',
      'dairyId',
      'feedOutstanding',
      'outstandingBalance',
      'ownerUid',
      'totalMilkLiters',
      'updatedAt',
    ].sort()
  );
  assert.equal(summaryDoc.customerCode, 'C001');

  assert.equal(resolveCustomerPortalLinkStatus(c1, []).status, 'NOT_LINKED');
  const invited = makeCustomer(101, 'CUST-1', 'C001', {
    webPortal: { status: 'INVITED', invitedEmail: 'c1@example.com', updatedAtMillis: 1 },
  });
  assert.equal(resolveCustomerPortalLinkStatus(invited, []).status, 'INVITED');
  assert.equal(
    resolveCustomerPortalLinkStatus(c1, [makeSummary('dairy_1', 'uid_cust_1', 'uid_owner_1', 'C001')]).status,
    'ACTIVE'
  );
});

test('Phase 4: duplicate Customer linking, self-link, unverified link, and inactive/deleted link are blocked', () => {
  const c1 = makeCustomer(101, 'CUST-1', 'C001');
  const c2 = makeCustomer(102, 'CUST-2', 'C002');
  const existingSummary = makeSummary('dairy_1', 'uid_cust_1', 'uid_owner_1', 'C001');

  // Valid explicit link passes
  assert.doesNotThrow(() =>
    validateCustomerPortalLinkRequest({
      ownerUid: 'uid_owner_1',
      tenantDairyId: 'dairy_1',
      customer: c2,
      targetCustomerUid: 'uid_cust_2',
      verifiedEmail: 'c2@example.com',
      explicitVerificationConfirmed: true,
      existingPortalSummaries: [existingSummary],
      allCustomers: [c1, c2],
    })
  );

  // Silent link without verification checkbox denied
  assert.throws(
    () =>
      validateCustomerPortalLinkRequest({
        ownerUid: 'uid_owner_1',
        tenantDairyId: 'dairy_1',
        customer: c2,
        targetCustomerUid: 'uid_cust_2',
        explicitVerificationConfirmed: false,
        existingPortalSummaries: [],
        allCustomers: [c1, c2],
      }),
    /Explicit identity verification is required/
  );

  // Same customerCode -> different UID blocked
  assert.throws(
    () =>
      validateCustomerPortalLinkRequest({
        ownerUid: 'uid_owner_1',
        tenantDairyId: 'dairy_1',
        customer: c1,
        targetCustomerUid: 'uid_cust_99',
        explicitVerificationConfirmed: true,
        existingPortalSummaries: [existingSummary],
        allCustomers: [c1, c2],
      }),
    /already linked to Firebase UID/
  );

  // Same UID -> different customerCode blocked
  assert.throws(
    () =>
      validateCustomerPortalLinkRequest({
        ownerUid: 'uid_owner_1',
        tenantDairyId: 'dairy_1',
        customer: c2,
        targetCustomerUid: 'uid_cust_1',
        explicitVerificationConfirmed: true,
        existingPortalSummaries: [existingSummary],
        allCustomers: [c1, c2],
      }),
    /already linked to producer C001/
  );

  // Owner UID self-link blocked
  assert.throws(
    () =>
      validateCustomerPortalLinkRequest({
        ownerUid: 'uid_owner_1',
        tenantDairyId: 'dairy_1',
        customer: c2,
        targetCustomerUid: 'uid_owner_1',
        explicitVerificationConfirmed: true,
        existingPortalSummaries: [],
        allCustomers: [c1, c2],
      }),
    /Cannot link a Customer portal account to the Dairy Owner UID/
  );

  // Cross-check CUSTOMER metadata duplicate UID
  const c1WithMeta = makeCustomer(101, 'CUST-1', 'C001', {
    webPortal: { status: 'INVITED', linkedUid: 'uid_meta_dup', updatedAtMillis: 1 },
  });
  assert.throws(
    () =>
      validateCustomerPortalLinkRequest({
        ownerUid: 'uid_owner_1',
        tenantDairyId: 'dairy_1',
        customer: c2,
        targetCustomerUid: 'uid_meta_dup',
        explicitVerificationConfirmed: true,
        existingPortalSummaries: [],
        allCustomers: [c1WithMeta, c2],
      }),
    /already recorded on producer C001/
  );

  // Deleted / inactive Customer blocked
  const inactive = makeCustomer(103, 'CUST-3', 'C003', { status: 'INACTIVE' });
  assert.throws(
    () =>
      validateCustomerPortalLinkRequest({
        ownerUid: 'uid_owner_1',
        tenantDairyId: 'dairy_1',
        customer: inactive,
        targetCustomerUid: 'uid_cust_3',
        explicitVerificationConfirmed: true,
        existingPortalSummaries: [],
        allCustomers: [inactive],
      }),
    /Only ACTIVE producers/
  );
  const deleted = makeCustomer(104, 'CUST-4', 'C004', { isDeleted: true }, { deleted: true });
  assert.throws(
    () =>
      validateCustomerPortalLinkRequest({
        ownerUid: 'uid_owner_1',
        tenantDairyId: 'dairy_1',
        customer: deleted,
        targetCustomerUid: 'uid_cust_4',
        explicitVerificationConfirmed: true,
        existingPortalSummaries: [],
        allCustomers: [deleted],
      }),
    /deleted producer/
  );
});

test('Phase 4: cross-tenant denial, unauthorized Customer denial, session restoration, and suspension/revocation', () => {
  const validDoc = {
    dairyId: 'dairy_A',
    customerUid: 'uid_cust_1',
    ownerUid: 'uid_owner_A',
    customerCode: 'C001',
  };

  assert.equal(verifyCustomerPortalSessionAccess(true, validDoc, 'dairy_A', 'uid_cust_1'), true);
  assert.equal(evaluateCustomerPortalAccess(true, validDoc, 'dairy_A', 'uid_cust_1'), true);

  // Wrong tenant
  assert.equal(verifyCustomerPortalSessionAccess(true, validDoc, 'dairy_B', 'uid_cust_1'), false);
  // Wrong UID
  assert.equal(verifyCustomerPortalSessionAccess(true, validDoc, 'dairy_A', 'uid_cust_2'), false);
  // Missing / deleted doc
  assert.equal(verifyCustomerPortalSessionAccess(false, null, 'dairy_A', 'uid_cust_1'), false);
  // Blank/missing ownership fields must fail closed (regression for old loophole)
  assert.equal(
    evaluateCustomerPortalAccess(true, { ...validDoc, dairyId: '' }, 'dairy_A', 'uid_cust_1'),
    false
  );
  assert.equal(
    evaluateCustomerPortalAccess(true, { ...validDoc, customerUid: '' }, 'dairy_A', 'uid_cust_1'),
    false
  );
  assert.equal(
    evaluateCustomerPortalAccess(true, { ...validDoc, ownerUid: '' }, 'dairy_A', 'uid_cust_1'),
    false
  );
  assert.equal(
    evaluateCustomerPortalAccess(true, { ...validDoc, customerCode: '' }, 'dairy_A', 'uid_cust_1'),
    false
  );

  // Defense-in-depth slip filtering
  const mkSlip = (slipId: string, dairyId: string, customerUid?: string): CustomerCloudSlip => ({
    slipId,
    dairyId,
    ownerUid: 'owner_A',
    customerUid,
    slipType: 'TEN_DAY_BILL',
    milkType: 'COW',
    session: 'MORNING',
    storagePath: `slips/${slipId}.pdf`,
    fileName: `${slipId}.pdf`,
    fileSizeBytes: 1024,
    uploadedAtMillis: 1,
  });
  const filtered = filterCustomerOwnedSlips(
    [
      mkSlip('s1', 'dairy_A', 'uid_cust_1'),
      mkSlip('s2', 'dairy_A', 'uid_cust_2'),
      mkSlip('s3', 'dairy_B', 'uid_cust_1'),
      mkSlip('s4', 'dairy_A', undefined),
    ],
    'dairy_A',
    'uid_cust_1'
  );
  assert.deepEqual(
    filtered.map((s) => s.slipId),
    ['s1']
  );

  // Suspension / revocation resolution
  const activeMetaNoDoc = makeCustomer(101, 'CUST-1', 'C001', {
    webPortal: { status: 'ACTIVE', linkedUid: 'uid_cust_1', updatedAtMillis: 1 },
  });
  assert.equal(resolveCustomerPortalLinkStatus(activeMetaNoDoc, []).status, 'SUSPENDED');

  const inactiveWithDoc = makeCustomer(101, 'CUST-1', 'C001', { status: 'INACTIVE' });
  assert.equal(
    resolveCustomerPortalLinkStatus(inactiveWithDoc, [
      makeSummary('dairy_A', 'uid_cust_1', 'uid_owner_A', 'C001'),
    ]).status,
    'SUSPENDED'
  );

  const mismatchedUidMeta = makeCustomer(101, 'CUST-1', 'C001', {
    webPortal: { status: 'ACTIVE', linkedUid: 'uid_other', updatedAtMillis: 1 },
  });
  assert.equal(
    resolveCustomerPortalLinkStatus(mismatchedUidMeta, [
      makeSummary('dairy_A', 'uid_cust_1', 'uid_owner_A', 'C001'),
    ]).status,
    'SUSPENDED'
  );
});

test('Phase 4: Android-Web record compatibility enforces entity/operation allowlists and blocks password fields', async () => {
  assert.equal(ANDROID_SYNC_ENTITY_TYPES.size, 19);
  assert.equal(ALLOWED_SYNC_OPERATION_TYPES.size, 6);

  for (const entityType of ANDROID_SYNC_ENTITY_TYPES) {
    for (const operationType of ALLOWED_SYNC_OPERATION_TYPES) {
      assert.doesNotThrow(() =>
        validateSyncWriteCompatibility({
          entityType,
          localRecordId: 1,
          syncUuid: 'SYNC_OK_1',
          operationType,
          payload: { ok: true },
          recordVersion: 1,
        })
      );
    }
  }

  assert.throws(
    () =>
      validateSyncWriteCompatibility({
        entityType: 'UNKNOWN_ENTITY' as SyncEntityType,
        localRecordId: 1,
        syncUuid: 'SYNC_1',
        operationType: 'CREATE',
        payload: {},
        recordVersion: 1,
      }),
    /Unsupported Android sync entityType/
  );

  assert.throws(
    () =>
      validateSyncWriteCompatibility({
        entityType: 'CUSTOMER',
        localRecordId: 1,
        syncUuid: 'SYNC_1',
        operationType: 'DELETE',
        payload: {},
        recordVersion: 1,
      }),
    /Unsupported sync operationType/
  );

  assert.throws(
    () =>
      validateSyncWriteCompatibility({
        entityType: 'CUSTOMER',
        localRecordId: 1,
        syncUuid: 'X'.repeat(129),
        operationType: 'CREATE',
        payload: {},
        recordVersion: 1,
      }),
    /Invalid syncUuid/
  );

  for (const badKey of FORBIDDEN_PASSWORD_KEYS) {
    const tx = createInMemoryTx();
    await assert.rejects(
      () =>
        executeAtomicSyncPlan(
          tx.adapter,
          { tenantDairyId: 'dairy_1', ownerUid: 'owner_1', actorName: 'Owner Web' },
          [
            {
              entityType: 'CUSTOMER',
              localRecordId: 1,
              syncUuid: 'CUST-BAD',
              operationType: 'CREATE',
              payload: { customerCode: 'C001', [badKey]: 'secret' },
              recordVersion: 1,
            },
          ],
          undefined,
          makeDeps()
        ),
      /forbidden credential field/
    );
    assert.equal(tx.stagedRecords.size, 0);
  }
});

test('Phase 4: duplicate sync prevention, conflict handling, offline retry, and sticky financialProtected', async () => {
  let clock = 1_700_000_000_000;
  const queue = new TenantOfflineSyncQueue(createMemoryStorage(), () => ++clock);

  const entryA: SyncWriteEntry = {
    entityType: 'MILK_COLLECTION',
    localRecordId: 10,
    syncUuid: 'MC-10',
    operationType: 'UPDATE',
    payload: { liters: 10, amount: 350 },
    recordVersion: 2,
    financialProtected: false,
    existingMeta: makeMeta('MILK_COLLECTION', 'MC-10', 10, 1, { financialProtected: true }),
  };

  // Deduplicates identical fingerprint
  const q1 = queue.enqueue({
    tenantDairyId: 'dairy_1',
    entries: [entryA],
    status: 'PENDING',
    lastError: 'Client is offline',
    queueIdFactory: () => 'Q1',
  });
  const q2 = queue.enqueue({
    tenantDairyId: 'dairy_1',
    entries: [entryA],
    status: 'PENDING',
    lastError: 'Still offline',
    queueIdFactory: () => 'Q2',
  });
  assert.equal(q1.queueId, q2.queueId);
  assert.equal(queue.list('dairy_1').length, 1);
  assert.equal(queue.list('dairy_1')[0].attempts, 2);

  // Never downgrade CONFLICT silently back to PENDING
  queue.markResult('dairy_1', 'Q1', 'CONFLICT', 'CONFLICT: updated on Android');
  const afterDowngradeAttempt = queue.enqueue({
    tenantDairyId: 'dairy_1',
    entries: [entryA],
    status: 'PENDING',
    lastError: 'Offline retry',
  });
  assert.equal(afterDowngradeAttempt.status, 'CONFLICT');

  // Queue never auto-retries CONFLICT items
  let executed = false;
  const skipRes = await queue.retryItem('dairy_1', 'Q1', async () => {
    executed = true;
  });
  assert.equal(skipRes.outcome, 'CONFLICT');
  assert.equal(executed, false);

  // Offline retryable item recovers cleanly in oldest-first order & preserves sticky financialProtected
  const entryB: SyncWriteEntry = {
    entityType: 'MILK_COLLECTION',
    localRecordId: 11,
    syncUuid: 'MC-11',
    operationType: 'UPDATE',
    payload: { liters: 5, amount: 200 },
    recordVersion: 2,
    financialProtected: false,
    existingMeta: makeMeta('MILK_COLLECTION', 'MC-11', 11, 1, { financialProtected: true }),
  };
  const entryC: SyncWriteEntry = {
    entityType: 'CUSTOMER',
    localRecordId: 12,
    syncUuid: 'CUST-12',
    operationType: 'CREATE',
    payload: { customerCode: 'C012' },
    recordVersion: 1,
  };
  queue.enqueue({
    tenantDairyId: 'dairy_1',
    entries: [entryB],
    status: 'PENDING',
    lastError: 'Network unavailable',
    queueIdFactory: () => 'Q_OLD',
  });
  queue.enqueue({
    tenantDairyId: 'dairy_1',
    entries: [entryC],
    status: 'FAILED',
    lastError: 'Temporary failure',
    queueIdFactory: () => 'Q_NEW',
  });

  const order: string[] = [];
  const tx = createInMemoryTx(
    new Map([['MILK_COLLECTION_MC-11', { recordVersion: 1, financialProtected: true }]])
  );
  const retrySummary = await queue.retryAllRetryable('dairy_1', async (item) => {
    order.push(item.queueId);
    await executeAtomicSyncPlan(
      tx.adapter,
      { tenantDairyId: 'dairy_1', ownerUid: 'owner_1', actorName: 'Owner Web' },
      item.entries,
      item.audit,
      makeDeps()
    );
  });
  assert.deepEqual(order, ['Q_OLD', 'Q_NEW']);
  assert.equal(retrySummary.synced, 2);
  assert.equal(tx.stagedRecords.get('MILK_COLLECTION_MC-11')?.financialProtected, true);
  assert.equal(queue.list('dairy_1').length, 1); // Only Q1 (CONFLICT) remains!
  assert.equal(queue.list('dairy_1')[0].queueId, 'Q1');

  // Retrying an item that hits a server version bump transitions cleanly to CONFLICT
  const entryD: SyncWriteEntry = {
    entityType: 'CUSTOMER',
    localRecordId: 20,
    syncUuid: 'CUST-20',
    operationType: 'UPDATE',
    payload: { customerCode: 'C020' },
    recordVersion: 2,
    existingMeta: makeMeta('CUSTOMER', 'CUST-20', 20, 1),
  };
  queue.enqueue({
    tenantDairyId: 'dairy_1',
    entries: [entryD],
    status: 'PENDING',
    lastError: 'Offline',
    queueIdFactory: () => 'Q_CONFLICT_LATER',
  });
  const conflictTx = createInMemoryTx(new Map([['CUSTOMER_CUST-20', { recordVersion: 5 }]]));
  const conflictRes = await queue.retryItem('dairy_1', 'Q_CONFLICT_LATER', async (item) => {
    await executeAtomicSyncPlan(
      conflictTx.adapter,
      { tenantDairyId: 'dairy_1', ownerUid: 'owner_1', actorName: 'Owner Web' },
      item.entries,
      item.audit,
      makeDeps()
    );
  });
  assert.equal(conflictRes.outcome, 'CONFLICT');
  assert.equal(
    queue.list('dairy_1').find((i) => i.queueId === 'Q_CONFLICT_LATER')?.status,
    'CONFLICT'
  );

  // Error classification & status badge priority
  assert.equal(classifySyncError(new Error('CONFLICT: updated on another device')), 'CONFLICT');
  assert.equal(classifySyncError({ code: 'unavailable', message: 'offline' }, false), 'OFFLINE_RETRYABLE');
  assert.equal(classifySyncError({ code: 'permission-denied', message: 'denied' }, true), 'FAILED');

  assert.equal(
    resolveOverallSyncStatus({ conflictCount: 1, failedCount: 2, pendingCount: 3, hasListenerError: true, isOnline: false }).status,
    'CONFLICT'
  );
  assert.equal(
    resolveOverallSyncStatus({ conflictCount: 0, failedCount: 1, pendingCount: 3, hasListenerError: false, isOnline: false }).status,
    'FAILED'
  );
  assert.equal(
    resolveOverallSyncStatus({ conflictCount: 0, failedCount: 0, pendingCount: 2, hasListenerError: false, isOnline: true }).status,
    'PENDING'
  );
  assert.equal(
    resolveOverallSyncStatus({ conflictCount: 0, failedCount: 0, pendingCount: 0, hasListenerError: false, isOnline: false }).status,
    'PENDING'
  );
  assert.equal(
    resolveOverallSyncStatus({ conflictCount: 0, failedCount: 0, pendingCount: 0, hasListenerError: false, isOnline: true }).status,
    'SYNCED'
  );
});

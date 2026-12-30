import test from 'node:test';
import assert from 'node:assert/strict';

import type {
  Customer,
  CustomerAdvance,
  FeedOrder,
  FeedPayment,
  MilkCollection,
  OwnerWorkspaceData,
  SyncedItem,
  SyncRecordMeta,
} from '../src/types.ts';
import {
  assertNoForbiddenOrCircularPayload,
  computeCustomerPortalMetrics,
  executeLinkCustomerPortalAtomic,
  findForbiddenPasswordKey,
  matchesCustomerIdentity,
  validateCustomerSlipStoragePath,
  verifyPortalDocOwnershipForMutation,
} from '../src/lib/customerPortalPolicy.ts';
import { validateSyncWriteCompatibility } from '../src/lib/syncHealth.ts';
import { executeAtomicSyncPlan, type AtomicTxAdapter } from '../src/lib/atomicSyncRunner.ts';
import { computeBillPreview, type SyncWriteEntry } from '../src/lib/billEngine.ts';
import { buildFeedPaymentPlan } from '../src/lib/feedEngine.ts';
import { buildCreateAdvancePlan } from '../src/lib/advanceEngine.ts';
import { validateMilkCollectionInput } from '../src/lib/collectionValidation.ts';
import {
  queueHasSensitivePii,
  TenantOfflineSyncQueue,
  type KeyValueStorage,
} from '../src/lib/offlineSyncQueue.ts';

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
    auditHistory: [],
    recycleBin: [],
    devices: [],
    sessions: [],
    customerPortalSummaries: [],
  };
}

function makeMeta(
  entityType: SyncRecordMeta['entityType'],
  syncUuid: string,
  localRecordId: number,
  recordVersion: number,
  extra?: Partial<SyncRecordMeta>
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
    lastOperationId: `OP_${syncUuid}_${recordVersion}`,
    updatedAtMillis: 1_700_000_000_000,
    ...extra,
  };
}

function makeCustomer(
  customerId: number,
  syncUuid: string,
  code: string,
  name: string
): SyncedItem<Customer> {
  return {
    meta: makeMeta('CUSTOMER', syncUuid, customerId, 1),
    data: {
      customerId,
      customerCode: code,
      fullName: name,
      mobileNumber: '9876543210',
      address: 'Village A',
      milkType: 'COW',
      openingBalance: '0.00',
      status: 'ACTIVE',
      isDeleted: false,
      recordVersion: 1,
      syncUuid,
      updatedAt: 1_700_000_000_000,
    },
  };
}

function createMemoryStorage(): KeyValueStorage {
  const map = new Map<string, string>();
  return {
    getItem: (key) => map.get(key) ?? null,
    setItem: (key, val) => {
      map.set(key, val);
    },
    removeItem: (key) => {
      map.delete(key);
    },
  };
}

function makeSyncDeps() {
  let seq = 0;
  return {
    serverTimestamp: () => 'SERVER_TS',
    sha256Hex: async (s: string) => `sha_${s.length}`,
    newOperationId: (entityType: string, id: number, ver: number) => `OP_${entityType}_${id}_${ver}_${++seq}`,
    newAuditUuid: () => `AUD_${++seq}`,
    sanitizeId: (raw: string) => raw.replace(/[^A-Za-z0-9_-]/g, '_'),
    actionDate: () => '2026-12-29',
    actionTime: () => '10:00:00',
    nowMillis: () => 1_700_000_123_456,
  };
}

function createInMemorySyncTx(initial: Record<string, Record<string, unknown>> = {}) {
  const store = new Map<string, Record<string, unknown>>(Object.entries(initial));
  const staged = new Map<string, Record<string, unknown>>();
  const adapter: AtomicTxAdapter = {
    async getSyncRecord(key) {
      const data = store.get(key) ?? null;
      return { exists: data !== null, data };
    },
    setSyncRecord(key, data) {
      staged.set(`sync:${key}`, data);
    },
    updateSyncRecord(key, data) {
      staged.set(`sync:${key}`, data);
    },
    setSyncOperation(id, data) {
      staged.set(`op:${id}`, data);
    },
    setAuditHistory(id, data) {
      staged.set(`aud:${id}`, data);
    },
  };
  return { adapter, staged };
}

test('Phase 6.1: recursive password-key protection catches nested snake_case/camelCase/mixed keys while allowing harmless values', () => {
  const nestedObj = {
    customerCode: 'C001',
    meta: {
      profile: {
        security_info: {
          password_hash: 'bad-secret',
        },
      },
    },
  };
  assert.equal(findForbiddenPasswordKey(nestedObj), '$.meta.profile.security_info.password_hash');
  assert.throws(
    () =>
      validateSyncWriteCompatibility({
        entityType: 'CUSTOMER',
        localRecordId: 1,
        syncUuid: 'CUST-1',
        operationType: 'CREATE',
        payload: nestedObj,
        recordVersion: 1,
      }),
    /forbidden credential field/
  );

  // Mixed-case & hyphenated credential keys
  assert.equal(
    findForbiddenPasswordKey({ auth: { 'Password-Salt': 'xyz' } }),
    '$.auth.Password-Salt'
  );
  assert.equal(
    findForbiddenPasswordKey({ session: { refresh_token: 'tok' } }),
    '$.session.refresh_token'
  );
  assert.equal(
    findForbiddenPasswordKey({ oauth: { AccessToken: 'tok' } }),
    '$.oauth.AccessToken'
  );
  assert.equal(
    findForbiddenPasswordKey({ api: { client_secret: 'sec' } }),
    '$.api.client_secret'
  );

  // Harmless business text VALUES mentioning "password" MUST pass
  const safePayload = {
    customerCode: 'C001',
    remarks: 'Owner explained password reset policy over phone.',
    nested: {
      note: 'Do not write password on printed slip',
      statusReason: 'Customer forgot portal password and requested help',
    },
  };
  assert.equal(findForbiddenPasswordKey(safePayload), null);
  assert.doesNotThrow(() => assertNoForbiddenOrCircularPayload(safePayload, 'safe payload'));
});

test('Phase 6.2: forbidden credential keys inside arrays of objects are rejected before serialization or writes', async () => {
  const arrayPayload = {
    customerCode: 'C002',
    contacts: [
      { label: 'primary', phone: '9876543210' },
      { label: 'backup', credential: { access_token: 'leak' } },
    ],
  };
  assert.equal(findForbiddenPasswordKey(arrayPayload), '$.contacts[1].credential');

  const tx = createInMemorySyncTx();
  await assert.rejects(
    () =>
      executeAtomicSyncPlan(
        tx.adapter,
        { tenantDairyId: 'dairy_1', ownerUid: 'owner_1', actorName: 'Owner Web' },
        [
          {
            entityType: 'CUSTOMER',
            localRecordId: 2,
            syncUuid: 'CUST-ARR',
            operationType: 'CREATE',
            payload: arrayPayload,
            recordVersion: 1,
          },
        ],
        undefined,
        makeSyncDeps()
      ),
    /forbidden credential field/
  );
  assert.equal(tx.staged.size, 0);

  // Also test credential inside array inside nested audit object
  const deepArray = {
    items: [[{ pin_hash: '1234' }]],
  };
  assert.equal(findForbiddenPasswordKey(deepArray), '$.items[0][0].pin_hash');
});

test('Phase 6.3: circular objects throw safely without stack overflow', async () => {
  const selfRef: Record<string, unknown> = { name: 'loop' };
  selfRef.self = selfRef;
  assert.throws(() => findForbiddenPasswordKey(selfRef), /circular reference/i);

  const cycleArray: unknown[] = [];
  cycleArray.push({ child: cycleArray });
  assert.throws(
    () =>
      validateSyncWriteCompatibility({
        entityType: 'CUSTOMER',
        localRecordId: 3,
        syncUuid: 'CUST-CYC',
        operationType: 'CREATE',
        payload: { list: cycleArray },
        recordVersion: 1,
      }),
    /circular reference/i
  );

  // Shared non-circular DAG reference MUST still be allowed
  const shared = { note: 'ok' };
  assert.equal(findForbiddenPasswordKey({ a: shared, b: shared }), null);

  // Offline queue rejects circular objects before localStorage persistence
  const queue = new TenantOfflineSyncQueue(createMemoryStorage());
  assert.throws(
    () =>
      queue.enqueue({
        tenantDairyId: 'dairy_1',
        ownerUid: 'owner_1',
        entries: [
          {
            entityType: 'CUSTOMER',
            localRecordId: 3,
            syncUuid: 'CUST-CYC-Q',
            operationType: 'CREATE',
            payload: selfRef,
            recordVersion: 1,
          },
        ],
        status: 'PENDING',
        lastError: 'offline',
      }),
    /circular reference/i
  );
  assert.equal(queue.list('dairy_1', 'owner_1').length, 0);
});

test('Phase 6.4: strict customer identity rejects numeric customerId collision when customerSyncUuid disagrees', () => {
  const cA = makeCustomer(7, 'CUST-UUID-A', 'C001', 'Alpha');
  const cB = makeCustomer(7, 'CUST-UUID-B', 'C002', 'Beta');
  const allCustomers = [cA, cB];

  // Canonical matcher rejects mismatched UUID even with identical numeric ID
  assert.equal(matchesCustomerIdentity('CUST-UUID-B', 7, cA, allCustomers), false);
  assert.equal(matchesCustomerIdentity('CUST-UUID-A', 7, cA, allCustomers), true);

  const ws = emptyWorkspace();
  ws.customers = allCustomers;

  const colB: SyncedItem<MilkCollection> = {
    meta: makeMeta('MILK_COLLECTION', 'MC-B', 100, 1),
    data: {
      collectionId: 100,
      customerId: 7,
      customerSyncUuid: 'CUST-UUID-B',
      customerCodeSnapshot: 'C002',
      customerNameSnapshot: 'Beta',
      collectionDate: '2026-12-01',
      session: 'MORNING',
      milkType: 'COW',
      liters: 10,
      fat: 4.0,
      snf: 8.5,
      ratePerLiter: 40,
      totalAmount: '400.00',
      rateChartId: 1,
      rateStatus: 'CALCULATED',
      isDeleted: false,
      isReversed: false,
      recordVersion: 1,
      syncUuid: 'MC-B',
      modifiedAt: 1_700_000_000_000,
    },
  };
  const orderB: SyncedItem<FeedOrder> = {
    meta: makeMeta('FEED_ORDER', 'FO-B', 200, 1),
    data: {
      orderId: 200,
      orderNumber: 'FO-200',
      customerId: 7,
      customerSyncUuid: 'CUST-UUID-B',
      customerCodeSnapshot: 'C002',
      customerNameSnapshot: 'Beta',
      productId: 1,
      productNameSnapshot: 'Cattle Feed',
      quantity: 1,
      unitPrice: '500.00',
      totalAmount: '500.00',
      paidAmount: '0.00',
      billDeductedAmount: '0.00',
      pendingDueAmount: '500.00',
      settlementMode: 'DEDUCT_FROM_BILL',
      paymentMode: 'CREDIT',
      status: 'OPEN',
      saleDate: '2026-12-01',
      isDeleted: false,
      recordVersion: 1,
      syncUuid: 'FO-B',
      updatedAt: 1_700_000_000_000,
    },
  };
  const advB: SyncedItem<CustomerAdvance> = {
    meta: makeMeta('ADVANCE', 'ADV-B', 300, 1),
    data: {
      advanceId: 300,
      customerId: 7,
      customerSyncUuid: 'CUST-UUID-B',
      customerCodeSnapshot: 'C002',
      customerNameSnapshot: 'Beta',
      advanceDate: '2026-12-01',
      originalAmount: '1000.00',
      adjustedAmount: '0.00',
      remainingAmount: '1000.00',
      purpose: 'Personal',
      paymentMode: 'CASH',
      referenceNumber: 'DUP-REF',
      status: 'ACTIVE',
      recordVersion: 1,
      syncUuid: 'ADV-B',
      updatedAt: 1_700_000_000_000,
    },
  };
  const payB: SyncedItem<FeedPayment> = {
    meta: makeMeta('FEED_PAYMENT', 'FP-B', 400, 1),
    data: {
      paymentId: 400,
      customerId: 7,
      customerSyncUuid: 'CUST-UUID-B',
      customerCodeSnapshot: 'C002',
      paymentDate: '2026-12-02',
      amount: '100.00',
      paymentMode: 'CASH',
      referenceNumber: 'FP-REF-1',
      status: 'ACTIVE',
      recordVersion: 1,
      syncUuid: 'FP-B',
      updatedAt: 1_700_000_000_000,
    },
  };

  ws.collections = [colB];
  ws.feedOrders = [orderB];
  ws.advances = [advB];
  ws.feedPayments = [payB];

  // customerPortalPolicy ignores Beta's milk/feed when computing Alpha's metrics
  const portalA = computeCustomerPortalMetrics(ws, cA);
  assert.equal(portalA.totalMilkLiters, 0);
  assert.equal(portalA.feedOutstanding, 0);

  // billEngine ignores Beta's milk/advance/feed when previewing Alpha
  const previewA = computeBillPreview(ws, cA, '2026-12-01', '2026-12-10');
  assert.equal(previewA.entries, 0);
  assert.equal(previewA.livePendingAdvancePaise, 0);
  assert.equal(previewA.livePendingFeedPaise, 0);

  // collectionValidation does NOT falsely flag Beta's collection as a duplicate for Alpha
  const colCheck = validateMilkCollectionInput({
    customer: cA,
    collectionDate: '2026-12-01',
    todayDate: '2026-12-01',
    session: 'MORNING',
    milkType: 'COW',
    liters: 5,
    fat: 4.0,
    snf: 8.5,
    appSettings: null,
    existingCollections: [colB],
    allCustomers,
    hasResolvedRate: true,
  });
  assert.equal(colCheck.valid, true);

  // advanceEngine does NOT treat Beta's reference number as Alpha's duplicate
  assert.doesNotThrow(() =>
    buildCreateAdvancePlan({
      data: ws,
      customer: cA,
      advanceDate: '2026-12-02',
      amount: 200,
      purpose: 'Feed',
      paymentMode: 'CASH',
      referenceNumber: 'DUP-REF',
    })
  );

  // feedEngine does NOT allocate Alpha's payment to Beta's order or collide on Beta's reference
  const feedPayPlan = buildFeedPaymentPlan({
    data: ws,
    customer: cA,
    amount: 100,
    paymentDate: '2026-12-03',
    paymentMode: 'CASH',
    referenceNumber: 'FP-REF-1',
    actorName: 'Owner Web',
  });
  assert.equal(feedPayPlan.updatedOrders.length, 0);
});

test('Phase 6.5: legacy UUID-less records match unique numeric ID and fail closed on ambiguous IDs', () => {
  const uniqueCustomer = makeCustomer(42, 'CUST-UNIQUE', 'C042', 'Unique');
  assert.equal(matchesCustomerIdentity(null, 42, uniqueCustomer, [uniqueCustomer]), true);
  assert.equal(matchesCustomerIdentity(undefined, 42, uniqueCustomer, [uniqueCustomer]), true);
  assert.equal(matchesCustomerIdentity('   ', 42, uniqueCustomer, [uniqueCustomer]), true);
  assert.equal(matchesCustomerIdentity(null, 99, uniqueCustomer, [uniqueCustomer]), false);

  // Ambiguous duplicate numeric ID across two distinct UUIDs -> MUST fail closed
  const dup1 = makeCustomer(42, 'CUST-DUP-1', 'C042A', 'First');
  const dup2 = makeCustomer(42, 'CUST-DUP-2', 'C042B', 'Second');
  assert.equal(matchesCustomerIdentity(null, 42, dup1, [dup1, dup2]), false);
  assert.equal(matchesCustomerIdentity('', 42, dup2, [dup1, dup2]), false);
});

test('Phase 6.6: offline queue strictly isolates accounts and preserves CONFLICT + sticky financialProtected', () => {
  const queue = new TenantOfflineSyncQueue(createMemoryStorage());
  const customerEntry: SyncWriteEntry = {
    entityType: 'CUSTOMER',
    localRecordId: 1,
    syncUuid: 'CUST-1',
    operationType: 'UPDATE',
    payload: { customerCode: 'C001', fullName: 'Private Farmer', mobileNumber: '9999999999' },
    recordVersion: 2,
    financialProtected: false,
    existingMeta: makeMeta('CUSTOMER', 'CUST-1', 1, 1, { financialProtected: true }),
  };

  queue.enqueue({
    tenantDairyId: 'dairy_shared',
    ownerUid: 'owner_A',
    entries: [customerEntry],
    status: 'CONFLICT',
    lastError: 'CONFLICT: updated elsewhere',
    queueIdFactory: () => 'QA1',
  });

  // Account switch to owner_B on SAME dairy or different dairy sees ZERO items
  assert.equal(queue.list('dairy_shared', 'owner_B').length, 0);
  assert.equal(queue.list('dairy_other', 'owner_A').length, 0);
  assert.equal(queue.list('dairy_shared').length, 0);

  // owner_A retains CONFLICT and sticky financialProtected
  const itemsA = queue.list('dairy_shared', 'owner_A');
  assert.equal(itemsA.length, 1);
  assert.equal(itemsA[0].status, 'CONFLICT');
  assert.equal(itemsA[0].entries[0].financialProtected, true);

  // Re-enqueue / markResult cannot silently downgrade CONFLICT -> PENDING
  queue.enqueue({
    tenantDairyId: 'dairy_shared',
    ownerUid: 'owner_A',
    entries: [{ ...customerEntry, financialProtected: false }],
    status: 'PENDING',
    lastError: 'offline',
    queueIdFactory: () => 'QA2',
  });
  queue.markResult('dairy_shared', 'QA1', 'PENDING', 'tried downgrade', 'owner_A');
  assert.equal(queue.list('dairy_shared', 'owner_A')[0].status, 'CONFLICT');
  assert.equal(queue.list('dairy_shared', 'owner_A')[0].entries[0].financialProtected, true);
});

test('Phase 6.7: logout pending PII detection, unencrypted recovery JSON export, and scoped clear', () => {
  const queue = new TenantOfflineSyncQueue(createMemoryStorage(), () => 1_700_000_000_000);
  queue.enqueue({
    tenantDairyId: 'dairy_1',
    ownerUid: 'owner_A',
    entries: [
      {
        entityType: 'ADVANCE',
        localRecordId: 50,
        syncUuid: 'ADV-50',
        operationType: 'CREATE',
        payload: { customerCodeSnapshot: 'C001', originalAmount: '5000.00' },
        recordVersion: 1,
      },
    ],
    status: 'PENDING',
    lastError: 'Client is offline',
    queueIdFactory: () => 'Q_PII',
  });
  queue.enqueue({
    tenantDairyId: 'dairy_1',
    ownerUid: 'owner_B',
    entries: [
      {
        entityType: 'RATE_CHART',
        localRecordId: 1,
        syncUuid: 'RC-1',
        operationType: 'CREATE',
        payload: { chartName: 'Cow Standard' },
        recordVersion: 1,
      },
    ],
    status: 'PENDING',
    lastError: 'offline',
    queueIdFactory: () => 'Q_NON_PII',
  });

  const countsA = queue.counts('dairy_1', 'owner_A');
  assert.equal(countsA.total, 1);
  assert.equal(countsA.hasSensitivePii, true);
  assert.equal(queueHasSensitivePii(queue.list('dairy_1', 'owner_A')), true);

  const countsB = queue.counts('dairy_1', 'owner_B');
  assert.equal(countsB.total, 1);
  assert.equal(countsB.hasSensitivePii, false);

  const json = queue.exportRecoveryJson('dairy_1', 'owner_A');
  const parsed = JSON.parse(json);
  assert.equal(parsed.containsSensitivePii, true);
  assert.equal(parsed.itemCount, 1);
  assert.match(parsed.unencryptedNotice, /unencrypted/i);

  // Clearing owner_A does NOT affect owner_B
  assert.equal(queue.clear('dairy_1', 'owner_A'), 1);
  assert.equal(queue.list('dairy_1', 'owner_A').length, 0);
  assert.equal(queue.list('dairy_1', 'owner_B').length, 1);
});

test('Phase 6.8: atomic Customer Portal linking prevents cross-owner/customer overwrite and leaves zero orphaned docs on failure', async () => {
  const customer = makeCustomer(10, 'CUST-LINK-1', 'C010', 'Sita');

  const makeLinkTx = (
    portal: { exists: boolean; data: Record<string, unknown> | null },
    custRecord: { exists: boolean; data: Record<string, unknown> | null }
  ) => {
    const writes: string[] = [];
    const stagedPortal: Record<string, unknown>[] = [];
    return {
      writes,
      stagedPortal,
      adapter: {
        async getPortalDoc() {
          return portal;
        },
        async getCustomerSyncRecord() {
          return custRecord;
        },
        setPortalDoc(uid: string, data: Record<string, unknown>) {
          writes.push(`portal:${uid}`);
          stagedPortal.push(data);
        },
        updateCustomerSyncRecord(key: string) {
          writes.push(`cust:${key}`);
        },
        setSyncOperation(id: string) {
          writes.push(`op:${id}`);
        },
        setAuditHistory(id: string) {
          writes.push(`aud:${id}`);
        },
      },
    };
  };

  const baseInput = {
    tenantDairyId: 'dairy_1',
    ownerUid: 'owner_1',
    actorName: 'Owner Web',
    customer,
    targetCustomerUid: 'custUid_1',
    verifiedEmail: 'sita@example.com',
    metrics: { totalMilkLiters: 120, outstandingBalance: 450, feedOutstanding: 50 },
    ...makeSyncDeps(),
  };

  // 1. Existing portal doc owned by different owner -> rejected, zero writes
  const wrongOwnerTx = makeLinkTx(
    {
      exists: true,
      data: {
        dairyId: 'dairy_1',
        ownerUid: 'owner_EVIL',
        customerUid: 'custUid_1',
        customerCode: 'C010',
      },
    },
    {
      exists: true,
      data: {
        tenantDairyId: 'dairy_1',
        ownerUid: 'owner_1',
        recordVersion: 1,
        deleted: false,
        payloadJson: JSON.stringify(customer.data),
      },
    }
  );
  await assert.rejects(
    () => executeLinkCustomerPortalAtomic(wrongOwnerTx.adapter, baseInput),
    /different dairy owner/
  );
  assert.equal(wrongOwnerTx.writes.length, 0);

  // 2. Existing portal doc bound to different customerCode -> rejected, zero writes
  assert.throws(
    () =>
      verifyPortalDocOwnershipForMutation({
        exists: true,
        data: {
          dairyId: 'dairy_1',
          ownerUid: 'owner_1',
          customerUid: 'custUid_1',
          customerCode: 'C999',
        },
        expectedDairyId: 'dairy_1',
        expectedOwnerUid: 'owner_1',
        expectedCustomerUid: 'custUid_1',
        expectedCustomerCode: 'C010',
      }),
    /already linked/
  );

  // 3. Stale CUSTOMER recordVersion -> rejected, zero portal writes (no orphan!)
  const staleTx = makeLinkTx(
    { exists: false, data: null },
    {
      exists: true,
      data: {
        tenantDairyId: 'dairy_1',
        ownerUid: 'owner_1',
        recordVersion: 3,
        deleted: false,
        payloadJson: JSON.stringify(customer.data),
      },
    }
  );
  await assert.rejects(
    () => executeLinkCustomerPortalAtomic(staleTx.adapter, baseInput),
    /updated on another device/
  );
  assert.equal(staleTx.writes.length, 0);
  assert.equal(staleTx.stagedPortal.length, 0);

  // 4. Deleted CUSTOMER on server -> rejected, zero portal writes
  const deletedTx = makeLinkTx(
    { exists: false, data: null },
    {
      exists: true,
      data: {
        tenantDairyId: 'dairy_1',
        ownerUid: 'owner_1',
        recordVersion: 1,
        deleted: true,
        payloadJson: JSON.stringify({ ...customer.data, isDeleted: true }),
      },
    }
  );
  await assert.rejects(
    () => executeLinkCustomerPortalAtomic(deletedTx.adapter, baseInput),
    /deleted producer/
  );
  assert.equal(deletedTx.writes.length, 0);

  // 5. Valid atomic link stages all 4 writes inside the single transaction
  const okTx = makeLinkTx(
    { exists: false, data: null },
    {
      exists: true,
      data: {
        tenantDairyId: 'dairy_1',
        ownerUid: 'owner_1',
        recordVersion: 1,
        deleted: false,
        payloadJson: JSON.stringify(customer.data),
      },
    }
  );
  const summary = await executeLinkCustomerPortalAtomic(okTx.adapter, baseInput);
  assert.equal(summary.customerUid, 'custUid_1');
  assert.equal(summary.ownerUid, 'owner_1');
  assert.equal(okTx.writes.length, 4);
  assert.equal(Object.keys(okTx.stagedPortal[0]).sort().join(','), [
    'customerCode',
    'customerUid',
    'dairyId',
    'feedOutstanding',
    'outstandingBalance',
    'ownerUid',
    'totalMilkLiters',
    'updatedAt',
  ].join(','));
});

test('Phase 6.9: PDF path validation rejects wrong owner or wrong customer paths', () => {
  const ctx = { expectedOwnerUid: 'owner_123', expectedCustomerUid: 'cust_456' };
  const valid = 'customer_slips/owner_123/cust_456/bill_2026_12.pdf';
  assert.equal(validateCustomerSlipStoragePath(valid, ctx), valid);

  assert.throws(
    () => validateCustomerSlipStoragePath('customer_slips/owner_999/cust_456/bill.pdf', ctx),
    /owner path/i
  );
  assert.throws(
    () => validateCustomerSlipStoragePath('customer_slips/owner_123/cust_999/bill.pdf', ctx),
    /customer path/i
  );
  assert.throws(
    () => validateCustomerSlipStoragePath(valid, { expectedOwnerUid: '', expectedCustomerUid: 'cust_456' }),
    /ownership context/i
  );
});

test('Phase 6.10: PDF path validation rejects encoded traversal, backslashes, null bytes, URLs, and extra segments', () => {
  const ctx = { expectedOwnerUid: 'owner_1', expectedCustomerUid: 'cust_1' };
  const badPaths = [
    'customer_slips/owner_1/cust_1/..%2f..%2fsecret.pdf',
    'customer_slips/owner_1/cust_1/%2e%2e/secret.pdf',
    'customer_slips/owner_1/cust_1/%2E%2E%5Csecret.pdf',
    'customer_slips/owner_1/cust_1/bad%E0%A4%A.pdf',
    'customer_slips/owner_1/cust_1/100%valid.pdf',
    'customer_slips/owner_1/cust_1\\evil.pdf',
    'customer_slips/owner_1/cust_1/bill.pdf\0.png',
    'customer_slips/owner_1/cust_1/bill.pdf?alt=media',
    'customer_slips/owner_1/cust_1/bill.pdf#page=1',
    'https://firebasestorage.googleapis.com/v0/b/x/o/bill.pdf',
    'gs://bucket/customer_slips/owner_1/cust_1/bill.pdf',
    'javascript:alert(1)',
    'customer_slips/owner_1/cust_1/extra/bill.pdf',
    'customer_slips/owner_1/bill.pdf',
    'other_root/owner_1/cust_1/bill.pdf',
    'customer_slips/owner_1/cust_1/.hidden.pdf',
    'customer_slips/owner_1/cust_1/bill.exe',
    'customer_slips/owner_1/cust_1/bill..pdf',
    '/customer_slips/owner_1/cust_1/bill.pdf',
    'customer_slips/owner_1//cust_1/bill.pdf',
  ];

  for (const bad of badPaths) {
    assert.throws(() => validateCustomerSlipStoragePath(bad, ctx), `Expected rejection for: ${bad}`);
  }
});

import assert from 'node:assert/strict';
import test from 'node:test';
import {
  buildCustomerGuardScopeKey,
  buildOwnerGuardScopeKey,
  buildOwnerWorkspaceScopeKey,
  computeDaysAgoIsoDate,
  evaluateFinancialCompleteness,
  filterItemsByDateWindow,
  FIRESTORE_QUERY_LIMITS,
  formatFirestoreErrorMessage,
  hasNextPage,
  isQuotaExceededError,
  mergePaginatedItems,
  mergeSyncRecordWindowMaps,
  normalizeDateWindow,
  SubscriptionRegistry,
  trimPeekPage,
  validatePageSize,
} from '../src/lib/quotaPolicy.ts';
import { TenantOfflineSyncQueue, type KeyValueStorage } from '../src/lib/offlineSyncQueue.ts';
import { computeLedgerTotalsPaise } from '../src/lib/financeIntegrityEngine.ts';
import type { LedgerTransaction, SyncedItem } from '../src/types.ts';

function createMemoryStorage(): KeyValueStorage {
  const map = new Map<string, string>();
  return {
    getItem: (k) => map.get(k) ?? null,
    setItem: (k, v) => {
      map.set(k, v);
    },
    removeItem: (k) => {
      map.delete(k);
    },
  };
}

test('Phase 8.1: query limits clamp invalid/oversized values and peek-page detection is exact', () => {
  assert.ok(FIRESTORE_QUERY_LIMITS.SYNC_RECORDS_PAGE_SIZE > 0);
  assert.ok(FIRESTORE_QUERY_LIMITS.SYNC_RECORDS_PAGE_SIZE <= FIRESTORE_QUERY_LIMITS.MAX_SINGLE_PAGE_SIZE);
  assert.ok(FIRESTORE_QUERY_LIMITS.AUDIT_HISTORY_PAGE_SIZE > 0);
  assert.ok(FIRESTORE_QUERY_LIMITS.RECYCLE_BIN_PAGE_SIZE > 0);
  assert.ok(FIRESTORE_QUERY_LIMITS.DEVICES_PAGE_SIZE > 0);
  assert.ok(FIRESTORE_QUERY_LIMITS.SESSIONS_PAGE_SIZE > 0);
  assert.ok(FIRESTORE_QUERY_LIMITS.CUSTOMER_PORTAL_PAGE_SIZE > 0);
  assert.ok(FIRESTORE_QUERY_LIMITS.CUSTOMER_SLIPS_PAGE_SIZE > 0);
  assert.ok(FIRESTORE_QUERY_LIMITS.OWNERS_ADMIN_PAGE_SIZE > 0);

  assert.equal(validatePageSize(undefined, 50), 50);
  assert.equal(validatePageSize(NaN, 50), 50);
  assert.equal(validatePageSize(0, 50), 1);
  assert.equal(validatePageSize(-10, 50), 1);
  assert.equal(validatePageSize(99999, 50), FIRESTORE_QUERY_LIMITS.MAX_SINGLE_PAGE_SIZE);
  assert.equal(validatePageSize(25.9, 50), 25);

  const exactPage = trimPeekPage([1, 2, 3], 3);
  assert.deepEqual(exactPage.page, [1, 2, 3]);
  assert.equal(exactPage.hasMore, false);

  const overflowPage = trimPeekPage([1, 2, 3, 4], 3);
  assert.deepEqual(overflowPage.page, [1, 2, 3]);
  assert.equal(overflowPage.hasMore, true);

  assert.equal(hasNextPage(50, 50, false), true);
  assert.equal(hasNextPage(49, 50, false), false);
  assert.equal(hasNextPage(51, 50, true), true);
  assert.equal(hasNextPage(50, 50, true), false);
});

test('Phase 8.2: pagination merging deduplicates overlapping records with deterministic ordering', () => {
  const page1 = [
    { id: 'a', ts: 300, label: 'v1' },
    { id: 'b', ts: 200, label: 'v1' },
  ];
  const page2 = [
    { id: 'b', ts: 200, label: 'v2' },
    { id: 'c', ts: 100, label: 'v1' },
  ];
  const merged = mergePaginatedItems(
    page1,
    page2,
    (x) => x.id,
    (a, b) => b.ts - a.ts || a.id.localeCompare(b.id)
  );
  assert.equal(merged.length, 3);
  assert.deepEqual(
    merged.map((x) => `${x.id}:${x.label}`),
    ['a:v1', 'b:v2', 'c:v1']
  );

  // When preferIncoming is false, existing copy wins on overlap.
  const kept = mergePaginatedItems(
    page1,
    page2,
    (x) => x.id,
    (a, b) => b.ts - a.ts || a.id.localeCompare(b.id),
    false
  );
  assert.equal(kept.find((x) => x.id === 'b')?.label, 'v1');
});

test('Phase 8.3: duplicate listener registration replaces prior same-scope listener cleanly', () => {
  const reg = new SubscriptionRegistry();
  let unsub1Calls = 0;
  let unsub2Calls = 0;

  const scope = buildOwnerWorkspaceScopeKey('dairy_1', 'owner_1');
  reg.register(scope, () => {
    unsub1Calls += 1;
  });
  assert.equal(reg.activeCount(), 1);

  const handle2 = reg.register(scope, () => {
    unsub2Calls += 1;
  });
  // First listener must be torn down automatically so only 1 remains active.
  assert.equal(unsub1Calls, 1);
  assert.equal(unsub2Calls, 0);
  assert.equal(reg.activeCount(), 1);

  handle2();
  handle2(); // idempotent
  assert.equal(unsub2Calls, 1);
  assert.equal(reg.activeCount(), 0);
});

test('Phase 8.4 & 8.5: logout unsubscribeAll tears down all listeners and clears quota blocks', () => {
  const reg = new SubscriptionRegistry();
  const calls: string[] = [];
  const wsScope = buildOwnerWorkspaceScopeKey('dairy_1', 'owner_1');
  const guardScope = buildOwnerGuardScopeKey('dairy_1', 'owner_1', 'sess_1');
  const custScope = buildCustomerGuardScopeKey('dairy_1', 'cust_1');

  reg.register(wsScope, () => calls.push('ws'));
  reg.register(guardScope, () => calls.push('guard'));
  reg.register(custScope, () => calls.push('cust'));
  reg.markQuotaBlocked(wsScope);
  assert.equal(reg.activeCount(), 3);
  assert.equal(reg.isQuotaBlocked(wsScope), true);

  const closed = reg.unsubscribeAll();
  assert.equal(closed, 3);
  assert.equal(reg.activeCount(), 0);
  assert.equal(reg.isQuotaBlocked(wsScope), false);
  assert.deepEqual(calls.sort(), ['cust', 'guard', 'ws']);
});

test('Phase 8.6: tenant switching isolates scope keys and unregisters previous tenant listeners only', () => {
  const reg = new SubscriptionRegistry();
  const tornDown: string[] = [];

  const t1Ws = buildOwnerWorkspaceScopeKey('dairy_A', 'owner_A');
  const t1Guard = buildOwnerGuardScopeKey('dairy_A', 'owner_A', 'sess_A');
  const t2Ws = buildOwnerWorkspaceScopeKey('dairy_B', 'owner_B');

  reg.register(t1Ws, () => tornDown.push('A:ws'));
  reg.register(t1Guard, () => tornDown.push('A:guard'));
  reg.register(t2Ws, () => tornDown.push('B:ws'));

  const removed = reg.unregisterByPrefix('owner-workspace:dairy_A:');
  assert.equal(removed, 1);
  assert.equal(reg.has(t1Ws), false);
  assert.equal(reg.has(t1Guard), true);
  assert.equal(reg.has(t2Ws), true);

  reg.unregisterByPrefix('owner-guard:dairy_A:');
  assert.deepEqual(tornDown.sort(), ['A:guard', 'A:ws']);
  assert.equal(reg.activeCount(), 1);
  assert.equal(reg.has(t2Ws), true);
});

test('Phase 8.7: date-window validation and filtering enforce inclusive ISO bounds', () => {
  const ref = new Date(2026, 11, 29); // Dec 29, 2026
  assert.equal(computeDaysAgoIsoDate(0, ref), '2026-12-29');
  assert.equal(computeDaysAgoIsoDate(29, ref), '2026-11-30');

  assert.equal(normalizeDateWindow('2026-12-01', '2026-12-31').error, null);
  assert.ok(normalizeDateWindow('2026-12-31', '2026-12-01').error);
  assert.ok(normalizeDateWindow('2026-02-30', '2026-03-01').error);
  assert.ok(normalizeDateWindow('not-a-date', '2026-03-01').error);

  const items = [
    { id: '1', actionDate: '2026-11-30' },
    { id: '2', actionDate: '2026-12-01' },
    { id: '3', actionDate: '2026-12-15' },
    { id: '4', actionDate: '2026-12-31' },
    { id: '5', actionDate: '2027-01-01' },
  ];
  const filtered = filterItemsByDateWindow(items, (i) => i.actionDate, '2026-12-01', '2026-12-31');
  assert.deepEqual(
    filtered.map((i) => i.id),
    ['2', '3', '4']
  );
  assert.throws(() =>
    filterItemsByDateWindow(items, (i) => i.actionDate, '2026-12-31', '2026-12-01')
  );
});

test('Phase 8.8: quota-exceeded errors are classified cleanly and halt batch retries immediately', async () => {
  assert.equal(isQuotaExceededError({ code: 'resource-exhausted', message: 'Quota exceeded' }), true);
  assert.equal(isQuotaExceededError(new Error('HTTP 429 Too Many Requests')), true);
  assert.equal(isQuotaExceededError({ code: 'permission-denied', message: 'denied' }), false);

  const msg = formatFirestoreErrorMessage({ code: 'resource-exhausted' }, 'loading audit history');
  assert.match(msg, /quota/i);
  assert.match(msg, /paused/i);
  assert.match(msg, /Spark/i);

  const queue = new TenantOfflineSyncQueue(createMemoryStorage(), () => 1700000000000);
  queue.enqueue({
    tenantDairyId: 'dairy_1',
    ownerUid: 'owner_1',
    entries: [
      {
        entityType: 'LEDGER_TRANSACTION',
        localRecordId: 101,
        syncUuid: 'LT-1',
        operationType: 'CREATE',
        payload: { amount: '100.00' },
        recordVersion: 1,
      },
    ],
    status: 'PENDING',
    lastError: 'offline',
    queueIdFactory: () => 'Q1',
  });
  queue.enqueue({
    tenantDairyId: 'dairy_1',
    ownerUid: 'owner_1',
    entries: [
      {
        entityType: 'LEDGER_TRANSACTION',
        localRecordId: 102,
        syncUuid: 'LT-2',
        operationType: 'CREATE',
        payload: { amount: '200.00' },
        recordVersion: 1,
      },
    ],
    status: 'PENDING',
    lastError: 'offline',
    queueIdFactory: () => 'Q2',
  });

  let attempts = 0;
  const res = await queue.retryAllRetryable(
    'dairy_1',
    async () => {
      attempts += 1;
      throw Object.assign(new Error('Quota exceeded'), { code: 'resource-exhausted' });
    },
    true,
    'owner_1'
  );
  // Must stop after the FIRST quota-exceeded item instead of burning extra writes on Q2.
  assert.equal(attempts, 1);
  assert.equal(res.quotaExceeded, true);
  assert.equal(res.pending, 1);
  assert.equal(queue.list('dairy_1', 'owner_1').length, 2);
});

test('Phase 8.9: bounded live window merges older pages without losing financial totals and warns when incomplete', () => {
  const mkLedger = (id: string, credit: string, debit: string): SyncedItem<LedgerTransaction> => ({
    meta: {
      recordKey: `LEDGER_TRANSACTION_${id}`,
      entityType: 'LEDGER_TRANSACTION',
      localRecordId: Number(id.replace(/\D/g, '') || 1),
      syncUuid: id,
      recordVersion: 1,
      deleted: false,
      financialProtected: true,
      checksumSha256: 'a'.repeat(64),
      lastOperationId: `OP_${id}`,
      updatedAtMillis: 1000,
    },
    data: {
      transactionId: Number(id.replace(/\D/g, '') || 1),
      customerId: 1,
      customerCodeSnapshot: 'C1',
      customerNameSnapshot: 'Producer',
      transactionDate: '2026-12-01',
      transactionType: Number(credit) > 0 ? 'MILK_BILL' : 'PAYMENT',
      creditAmount: credit,
      debitAmount: debit,
      balanceImpact: credit,
      sourceModule: 'TEST',
      status: 'POSTED',
      syncUuid: id,
      updatedAt: 1000,
    } as LedgerTransaction,
  });

  const liveById = new Map<string, SyncedItem<LedgerTransaction>>([
    ['doc1', mkLedger('LT1', '150.25', '0.00')],
    ['doc2', mkLedger('LT2', '249.75', '0.00')], // updated version in live window
  ]);
  const olderById = new Map<string, SyncedItem<LedgerTransaction>>([
    ['doc2', mkLedger('LT2', '100.00', '0.00')], // stale older copy must lose to live
    ['doc3', mkLedger('LT3', '500.00', '50.00')],
  ]);

  const merged = mergeSyncRecordWindowMaps(liveById, olderById);
  assert.equal(merged.length, 3);
  const totals = computeLedgerTotalsPaise(merged);
  assert.equal(totals.totalCreditPaise, 90000); // 150.25 + 249.75 + 500.00 = 900.00
  assert.equal(totals.totalDebitPaise, 5000); // 50.00
  assert.equal(totals.netPaise, 85000); // 850.00

  const partial = evaluateFinancialCompleteness({
    totalCloudDocs: 200,
    hasMore: true,
    truncated: false,
  });
  assert.equal(partial.complete, false);
  assert.match(partial.warning || '', /partial/i);

  const truncated = evaluateFinancialCompleteness({
    totalCloudDocs: 5000,
    hasMore: true,
    truncated: true,
  });
  assert.equal(truncated.complete, false);
  assert.equal(truncated.truncated, true);
  assert.match(truncated.warning || '', /safety cap/i);

  const complete = evaluateFinancialCompleteness({
    totalCloudDocs: 203,
    hasMore: false,
    truncated: false,
  });
  assert.equal(complete.complete, true);
  assert.equal(complete.warning, null);
});

test('Phase 8.10: offline queue retains pending items across bounded window loads and skips conflicts', async () => {
  const queue = new TenantOfflineSyncQueue(createMemoryStorage(), () => 1700000000000);
  queue.enqueue({
    tenantDairyId: 'dairy_1',
    ownerUid: 'owner_1',
    entries: [
      {
        entityType: 'MILK_COLLECTION',
        localRecordId: 501,
        syncUuid: 'MC-501',
        operationType: 'CREATE',
        payload: { liters: 10 },
        recordVersion: 1,
      },
    ],
    status: 'PENDING',
    lastError: 'offline',
    queueIdFactory: () => 'QPEND',
  });
  queue.enqueue({
    tenantDairyId: 'dairy_1',
    ownerUid: 'owner_1',
    entries: [
      {
        entityType: 'CUSTOMER',
        localRecordId: 502,
        syncUuid: 'C-502',
        operationType: 'UPDATE',
        payload: { customerName: 'Updated' },
        recordVersion: 2,
      },
    ],
    status: 'CONFLICT',
    lastError: 'CONFLICT: server version mismatch',
    queueIdFactory: () => 'QCONF',
  });

  // While offline, retry keeps PENDING item and skips CONFLICT.
  const offlineRes = await queue.retryAllRetryable(
    'dairy_1',
    async () => {
      throw new Error('Network offline');
    },
    false,
    'owner_1'
  );
  assert.equal(offlineRes.pending, 1);
  assert.equal(offlineRes.synced, 0);
  assert.equal(queue.counts('dairy_1', 'owner_1').conflict, 1);

  // When back online, only PENDING item commits; CONFLICT remains protected.
  const executed: string[] = [];
  const onlineRes = await queue.retryAllRetryable(
    'dairy_1',
    async (item) => {
      executed.push(item.queueId);
    },
    true,
    'owner_1'
  );
  assert.deepEqual(executed, ['QPEND']);
  assert.equal(onlineRes.synced, 1);
  assert.equal(queue.list('dairy_1', 'owner_1').length, 1);
  assert.equal(queue.list('dairy_1', 'owner_1')[0].status, 'CONFLICT');
});

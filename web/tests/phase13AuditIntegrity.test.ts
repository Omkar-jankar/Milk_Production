import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';

import type {
  Customer,
  DairyExpense,
  DairyIncome,
  LedgerTransaction,
  MilkCollection,
  OwnerWorkspaceData,
  RateChart,
  RateEntry,
  SyncedItem,
  SyncRecordMeta,
} from '../src/types.ts';
import { executeAtomicSyncPlan, type AtomicTxAdapter } from '../src/lib/atomicSyncRunner.ts';
import {
  allocateCollisionSafeRateChartId,
  buildBulkRateAdjustmentPlan,
  buildCreateExpensePlan,
  buildCreateIncomePlan,
  buildCreateLedgerEntryPlan,
  buildCreateRateEntryPlan,
  buildDeleteRateEntryPlan,
  buildReverseLedgerEntryPlan,
  buildToggleRateChartStatusPlan,
  computeAdjustedRatePaise,
  computeLedgerTotalsPaise,
  computeMilkSalesFinanceTotalsPaise,
} from '../src/lib/financeIntegrityEngine.ts';
import { computeNextChartVersion } from '../src/lib/rateChartVersion.ts';
import { computeDashboardMetricsPaise, computeReport } from '../src/lib/reportEngine.ts';
import { roundDivideHalfUp } from '../src/lib/billEngine.ts';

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
    checksumSha256: 'sha_initial',
    lastOperationId: `OP_${syncUuid}_${recordVersion}`,
    updatedAtMillis: 1_700_000_000_000,
    ...extra,
  };
}

function makeDeps(nowMillis: number = 1_700_001_000_000) {
  let seq = 0;
  return {
    serverTimestamp: () => 'SERVER_TS',
    sha256Hex: async (s: string) => `sha_${s.length}`,
    newOperationId: (entityType: string, id: number, ver: number) => `OP_${entityType}_${id}_${ver}_${++seq}`,
    newAuditUuid: () => `AUD_P13_${++seq}`,
    sanitizeId: (raw: string) => raw.replace(/[^A-Za-z0-9_-]/g, '_'),
    actionDate: () => '2026-12-30',
    actionTime: () => '09:15:00',
    nowMillis: () => nowMillis,
  };
}

function createInMemoryTx(initial: Record<string, Record<string, unknown>> = {}) {
  const store = new Map<string, Record<string, unknown>>(Object.entries(initial));
  const stagedSync = new Map<string, Record<string, unknown>>();
  const stagedOps = new Map<string, Record<string, unknown>>();
  const stagedAudits = new Map<string, Record<string, unknown>>();
  const adapter: AtomicTxAdapter = {
    async getSyncRecord(key) {
      const data = store.get(key) ?? null;
      return { exists: data !== null, data };
    },
    setSyncRecord(key, data) {
      stagedSync.set(key, data);
    },
    updateSyncRecord(key, data) {
      stagedSync.set(key, data);
    },
    setSyncOperation(id, data) {
      stagedOps.set(id, data);
    },
    setAuditHistory(id, data) {
      stagedAudits.set(id, data);
    },
  };
  return {
    adapter,
    store,
    stagedSync,
    stagedOps,
    stagedAudits,
    totalStaged: () => stagedSync.size + stagedOps.size + stagedAudits.size,
  };
}

function makeCtx() {
  return {
    tenantDairyId: 'dairy_p13',
    ownerUid: 'owner_uid_p13',
    actorName: 'Owner P13',
  };
}

function makeCustomer(syncUuid = 'CUST-P13-1', customerId = 101): SyncedItem<Customer> {
  return {
    meta: makeMeta('CUSTOMER', syncUuid, customerId, 1),
    data: {
      customerId,
      customerCode: 'C101',
      customerName: 'Suresh Deshmukh',
      mobileNumber: '9876543210',
      milkType: 'COW',
      status: 'ACTIVE',
      isDeleted: false,
      recordVersion: 1,
      syncUuid,
      updatedAt: 1_700_000_000_000,
    },
  };
}

function makeChart(
  rateChartId: number,
  syncUuid: string,
  chartName: string,
  milkType: 'COW' | 'BUFFALO',
  chartVersion: number,
  status: 'ACTIVE' | 'INACTIVE' = 'ACTIVE',
  deleted: boolean = false
): SyncedItem<RateChart> {
  return {
    meta: makeMeta('RATE_CHART', syncUuid, rateChartId, 1, { deleted }),
    data: {
      rateChartId,
      chartName,
      milkType,
      effectiveFrom: '2026-12-01',
      effectiveTo: null,
      status,
      chartVersion,
      remarks: null,
      isDeleted: deleted,
      recordVersion: 1,
      syncUuid,
      updatedAt: 1_700_000_000_000,
    },
  };
}

function makeRateEntry(
  rateEntryId: number,
  syncUuid: string,
  chart: SyncedItem<RateChart>,
  ratePerLiter: string,
  extra?: Partial<RateEntry>,
  metaExtra?: Partial<SyncRecordMeta>
): SyncedItem<RateEntry> {
  return {
    meta: makeMeta('RATE_ENTRY', syncUuid, rateEntryId, 1, metaExtra),
    data: {
      rateEntryId,
      rateChartId: chart.data.rateChartId,
      rateChartSyncUuid: chart.meta.syncUuid,
      milkType: chart.data.milkType,
      entryMode: 'EXACT',
      fatValue: 4.0,
      snfValue: 8.5,
      fatMin: null,
      fatMax: null,
      snfMin: null,
      snfMax: null,
      ratePerLiter,
      effectiveFrom: chart.data.effectiveFrom,
      status: 'ACTIVE',
      recordVersion: 1,
      syncUuid,
      updatedAt: 1_700_000_000_000,
      ...extra,
    },
  };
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
    auditHistory: [],
    recycleBin: [],
    devices: [],
    sessions: [],
    customerPortalSummaries: [],
  };
}

function assertNoForbiddenKeys(obj: unknown, label: string): void {
  const json = JSON.stringify(obj);
  assert.doesNotMatch(
    json,
    /"(password|passwordHash|passwordSalt|secret|token|idToken|refreshToken|accessToken|apiKey)"/i,
    `${label} must not contain password or token fields`
  );
}

test('Phase 13.1: Ledger create/reverse, Income create, Expense create commit atomic sanitized audit_history with syncUuid', async () => {
  const customer = makeCustomer();
  const ctx = makeCtx();

  // Ledger create
  const ledgerPlan = buildCreateLedgerEntryPlan({
    customer,
    allCustomers: [customer],
    existingTransactions: [],
    transactionDate: '2026-12-30',
    paymentType: 'BANK',
    paymentMode: 'NEFT',
    direction: 'DEBIT',
    amountRaw: '1250.50',
    referenceNumber: 'UTR-P13-001',
    syncUuid: 'LED-P13-1',
    nowMillis: 1_700_001_000_000,
    numericIdFactory: () => 5001,
  });

  const tx1 = createInMemoryTx();
  const [ledgerMeta] = await executeAtomicSyncPlan(tx1.adapter, ctx, ledgerPlan.writes, ledgerPlan.audit, makeDeps());
  assert.equal(ledgerMeta.financialProtected, true);
  assert.equal(tx1.stagedSync.size, 1);
  assert.equal(tx1.stagedOps.size, 1);
  assert.equal(tx1.stagedAudits.size, 1);

  const ledgerAudit = Array.from(tx1.stagedAudits.values())[0];
  assert.equal(ledgerAudit.moduleName, 'LEDGER');
  assert.equal(ledgerAudit.actionType, 'CREATE');
  assert.equal(ledgerAudit.performedBy, 'Owner P13');
  assert.equal(ledgerAudit.actionDate, '2026-12-30');
  assert.equal(ledgerAudit.syncedAt, 'SERVER_TS');
  const ledgerNewVal = JSON.parse(String(ledgerAudit.newValue));
  assert.equal(ledgerNewVal.syncUuid, 'LED-P13-1');
  assert.equal(ledgerNewVal.debitAmount, '1250.50');
  assert.equal(ledgerNewVal.status, 'ACTIVE');
  assertNoForbiddenKeys(ledgerAudit, 'Ledger create audit');

  // Ledger reverse
  const ledgerItem: SyncedItem<LedgerTransaction> = { meta: ledgerMeta, data: ledgerPlan.ledgerEntry };
  const revPlan = buildReverseLedgerEntryPlan(ledgerItem, 1_700_001_100_000);
  const tx2 = createInMemoryTx({
    [ledgerMeta.recordKey]: { recordVersion: 1, financialProtected: true },
  });
  await executeAtomicSyncPlan(tx2.adapter, ctx, revPlan.writes, revPlan.audit, makeDeps(1_700_001_100_000));
  const revAudit = Array.from(tx2.stagedAudits.values())[0];
  assert.equal(revAudit.actionType, 'REVERSE');
  assert.equal(JSON.parse(String(revAudit.previousValue)).status, 'ACTIVE');
  assert.equal(JSON.parse(String(revAudit.newValue)).status, 'REVERSED');
  assert.equal(JSON.parse(String(revAudit.newValue)).syncUuid, 'LED-P13-1');
  assertNoForbiddenKeys(revAudit, 'Ledger reverse audit');

  // Income create
  const incomePlan = buildCreateIncomePlan({
    existingIncomes: [],
    incomeTitle: 'Morning Counter Sale',
    incomeCategory: 'MILK_SALES',
    amountRaw: '3450.75',
    incomeDate: '2026-12-30',
    paymentMode: 'CASH',
    receivedFrom: 'Retail Walk-in',
    actorName: ctx.actorName,
    syncUuid: 'INC-P13-1',
    incomeNumber: 'INC-1001',
    nowMillis: 1_700_001_200_000,
    numericIdFactory: () => 6001,
  });
  const tx3 = createInMemoryTx();
  const [incMeta] = await executeAtomicSyncPlan(tx3.adapter, ctx, incomePlan.writes, incomePlan.audit, makeDeps());
  assert.equal(incMeta.financialProtected, true);
  const incAudit = Array.from(tx3.stagedAudits.values())[0];
  assert.equal(incAudit.moduleName, 'FINANCE');
  assert.equal(incAudit.actionType, 'CREATE_INCOME');
  assert.equal(JSON.parse(String(incAudit.newValue)).syncUuid, 'INC-P13-1');
  assert.equal(JSON.parse(String(incAudit.newValue)).amount, '3450.75');
  assertNoForbiddenKeys(incAudit, 'Income create audit');

  // Expense create
  const expensePlan = buildCreateExpensePlan({
    existingExpenses: [],
    title: 'Chiller Electricity',
    category: 'UTILITY',
    amountRaw: '980.25',
    expenseDate: '2026-12-30',
    paymentMode: 'UPI',
    paidTo: 'MSEB',
    actorName: ctx.actorName,
    syncUuid: 'EXP-P13-1',
    expenseNumber: 'EXP-2001',
    nowMillis: 1_700_001_300_000,
    numericIdFactory: () => 7001,
  });
  const tx4 = createInMemoryTx();
  const [expMeta] = await executeAtomicSyncPlan(tx4.adapter, ctx, expensePlan.writes, expensePlan.audit, makeDeps());
  assert.equal(expMeta.financialProtected, true);
  const expAudit = Array.from(tx4.stagedAudits.values())[0];
  assert.equal(expAudit.moduleName, 'FINANCE');
  assert.equal(expAudit.actionType, 'CREATE_EXPENSE');
  assert.equal(JSON.parse(String(expAudit.newValue)).syncUuid, 'EXP-P13-1');
  assert.equal(JSON.parse(String(expAudit.newValue)).amount, '980.25');
  assertNoForbiddenKeys(expAudit, 'Expense create audit');
});

test('Phase 13.2: Rate Chart status toggle, add entry (EXACT & RANGE), and soft-delete entry commit atomic audit_history', async () => {
  const ctx = makeCtx();
  const chart = makeChart(10, 'RC-P13-1', 'Cow Standard', 'COW', 1, 'ACTIVE');

  // Toggle status ACTIVE -> INACTIVE
  const togglePlan = buildToggleRateChartStatusPlan(chart, 1_700_002_000_000);
  const txToggle = createInMemoryTx({
    [chart.meta.recordKey]: { recordVersion: 1, financialProtected: false },
  });
  await executeAtomicSyncPlan(txToggle.adapter, ctx, togglePlan.writes, togglePlan.audit, makeDeps());
  assert.equal(txToggle.stagedSync.size, 1);
  assert.equal(txToggle.stagedOps.size, 1);
  assert.equal(txToggle.stagedAudits.size, 1);
  const toggleAudit = Array.from(txToggle.stagedAudits.values())[0];
  assert.equal(toggleAudit.moduleName, 'RATE_CHART');
  assert.equal(toggleAudit.actionType, 'UPDATE_STATUS');
  assert.equal(JSON.parse(String(toggleAudit.previousValue)).status, 'ACTIVE');
  assert.equal(JSON.parse(String(toggleAudit.newValue)).status, 'INACTIVE');
  assert.equal(JSON.parse(String(toggleAudit.newValue)).syncUuid, 'RC-P13-1');

  // Add EXACT entry
  const exactPlan = buildCreateRateEntryPlan({
    chart,
    existingEntries: [],
    entryMode: 'EXACT',
    fatValue: 4.2,
    snfValue: 8.5,
    ratePerLiterRaw: '38.75',
    syncUuid: 'RE-EXACT-1',
    nowMillis: 1_700_002_100_000,
    numericIdFactory: () => 8001,
  });
  const txExact = createInMemoryTx();
  const [exactMeta] = await executeAtomicSyncPlan(txExact.adapter, ctx, exactPlan.writes, exactPlan.audit, makeDeps());
  const exactAudit = Array.from(txExact.stagedAudits.values())[0];
  assert.equal(exactAudit.actionType, 'CREATE_ENTRY');
  assert.equal(JSON.parse(String(exactAudit.newValue)).ratePerLiter, '38.75');
  assert.equal(JSON.parse(String(exactAudit.newValue)).syncUuid, 'RE-EXACT-1');

  // Add RANGE entry
  const existingExactItem: SyncedItem<RateEntry> = { meta: exactMeta, data: exactPlan.entry };
  const rangePlan = buildCreateRateEntryPlan({
    chart,
    existingEntries: [existingExactItem],
    entryMode: 'RANGE',
    fatMin: 3.5,
    fatMax: 4.0,
    snfMin: 8.2,
    snfMax: 8.6,
    ratePerLiterRaw: '35.50',
    syncUuid: 'RE-RANGE-1',
    nowMillis: 1_700_002_200_000,
    numericIdFactory: () => 8002,
  });
  const txRange = createInMemoryTx();
  await executeAtomicSyncPlan(txRange.adapter, ctx, rangePlan.writes, rangePlan.audit, makeDeps());
  assert.equal(txRange.stagedAudits.size, 1);

  // Soft-delete EXACT entry preserves history with previousValue / newValue
  const deletePlan = buildDeleteRateEntryPlan(existingExactItem, chart.data.chartName, 1_700_002_300_000);
  const txDel = createInMemoryTx({
    [exactMeta.recordKey]: { recordVersion: 1, financialProtected: false },
  });
  const [delMeta] = await executeAtomicSyncPlan(txDel.adapter, ctx, deletePlan.writes, deletePlan.audit, makeDeps());
  assert.equal(delMeta.deleted, true);
  assert.equal(delMeta.recordVersion, 2);
  const delAudit = Array.from(txDel.stagedAudits.values())[0];
  assert.equal(delAudit.actionType, 'DELETE_ENTRY');
  assert.equal(JSON.parse(String(delAudit.previousValue)).deleted, false);
  assert.equal(JSON.parse(String(delAudit.newValue)).deleted, true);
  assert.equal(JSON.parse(String(delAudit.newValue)).status, 'INACTIVE');

  // Reject invalid RANGE (fatMax < fatMin)
  assert.throws(
    () =>
      buildCreateRateEntryPlan({
        chart,
        existingEntries: [],
        entryMode: 'RANGE',
        fatMin: 5.0,
        fatMax: 4.0,
        snfMin: 8.0,
        snfMax: 8.5,
        ratePerLiterRaw: '40.00',
      }),
    /greater than or equal to Min/i
  );

  // Reject duplicate active EXACT rule
  assert.throws(
    () =>
      buildCreateRateEntryPlan({
        chart,
        existingEntries: [existingExactItem],
        entryMode: 'EXACT',
        fatValue: 4.2,
        snfValue: 8.5,
        ratePerLiterRaw: '39.00',
        syncUuid: 'RE-EXACT-2',
        numericIdFactory: () => 8003,
      }),
    /duplicate active rate rule/i
  );

  // Reject duplicate syncUuid & duplicate rateEntryId
  assert.throws(
    () =>
      buildCreateRateEntryPlan({
        chart,
        existingEntries: [existingExactItem],
        entryMode: 'EXACT',
        fatValue: 4.5,
        snfValue: 8.8,
        ratePerLiterRaw: '41.00',
        syncUuid: 'RE-EXACT-1',
        numericIdFactory: () => 8004,
      }),
    /Duplicate rate entry submission/i
  );
  assert.throws(
    () =>
      buildCreateRateEntryPlan({
        chart,
        existingEntries: [existingExactItem],
        entryMode: 'EXACT',
        fatValue: 4.5,
        snfValue: 8.8,
        ratePerLiterRaw: '41.00',
        syncUuid: 'RE-EXACT-NEW',
        numericIdFactory: () => 8001,
      }),
    /Duplicate or invalid rateEntryId/i
  );

  // Reject deleting an already soft-deleted entry
  assert.throws(
    () => buildDeleteRateEntryPlan({ meta: delMeta, data: deletePlan.deletedEntry }),
    /already removed/i
  );
});

test('Phase 13.3: Failed transactions leave zero partial business, sync_operation, or audit_history writes', async () => {
  const ctx = makeCtx();
  const chart = makeChart(20, 'RC-P13-FAIL', 'Cow Conflict', 'COW', 1);
  const togglePlan = buildToggleRateChartStatusPlan(chart);

  // 1) Missing remote doc on UPDATE
  const txMissing = createInMemoryTx({});
  await assert.rejects(
    executeAtomicSyncPlan(txMissing.adapter, ctx, togglePlan.writes, togglePlan.audit, makeDeps()),
    /CONFLICT:.*no longer exists/i
  );
  assert.equal(txMissing.totalStaged(), 0);

  // 2) Stale recordVersion on UPDATE (optimistic concurrency)
  const txStale = createInMemoryTx({
    [chart.meta.recordKey]: { recordVersion: 4, financialProtected: false },
  });
  await assert.rejects(
    executeAtomicSyncPlan(txStale.adapter, ctx, togglePlan.writes, togglePlan.audit, makeDeps()),
    /CONFLICT:.*local v1, server v4/i
  );
  assert.equal(txStale.totalStaged(), 0);

  // 3) Duplicate CREATE collision on server
  const customer = makeCustomer();
  const createPlan = buildCreateLedgerEntryPlan({
    customer,
    existingTransactions: [],
    transactionDate: '2026-12-30',
    paymentType: 'CASH',
    paymentMode: 'CASH',
    direction: 'CREDIT',
    amountRaw: '500.00',
    syncUuid: 'LED-COLLIDE-1',
    numericIdFactory: () => 9001,
  });
  const txDup = createInMemoryTx({
    ['LEDGER_TRANSACTION_LED-COLLIDE-1']: { recordVersion: 1, financialProtected: true },
  });
  await assert.rejects(
    executeAtomicSyncPlan(txDup.adapter, ctx, createPlan.writes, createPlan.audit, makeDeps()),
    /CONFLICT:.*already exists/i
  );
  assert.equal(txDup.totalStaged(), 0);

  // 4) Forbidden password key inside audit draft rejects before any write
  const txBadAudit = createInMemoryTx({
    [chart.meta.recordKey]: { recordVersion: 1, financialProtected: false },
  });
  await assert.rejects(
    executeAtomicSyncPlan(
      txBadAudit.adapter,
      ctx,
      togglePlan.writes,
      { ...togglePlan.audit, newValue: JSON.stringify({ passwordHash: 'leak' }) },
      makeDeps()
    ),
    /password|forbidden/i
  );
  assert.equal(txBadAudit.totalStaged(), 0);
});

test('Phase 13.4: financialProtected is sticky and cannot be downgraded via local or remote state', async () => {
  const ctx = makeCtx();
  const localProtected = makeMeta('LEDGER_TRANSACTION', 'LED-PROT-1', 501, 2, {
    financialProtected: true,
  });

  // Case A: local existingMeta is protected, caller tries financialProtected: false
  const txLocal = createInMemoryTx({
    [localProtected.recordKey]: { recordVersion: 2, financialProtected: false },
  });
  const [metaA] = await executeAtomicSyncPlan(
    txLocal.adapter,
    ctx,
    [
      {
        entityType: 'LEDGER_TRANSACTION',
        localRecordId: 501,
        syncUuid: 'LED-PROT-1',
        operationType: 'UPDATE',
        payload: { transactionId: 501, amount: '100.00', syncUuid: 'LED-PROT-1' },
        recordVersion: 3,
        financialProtected: false,
        existingMeta: localProtected,
      },
    ],
    undefined,
    makeDeps()
  );
  assert.equal(metaA.financialProtected, true);
  assert.equal(Array.from(txLocal.stagedSync.values())[0].financialProtected, true);

  // Case B: local meta is false, but remote server doc has financialProtected: true
  const localUnprotected = makeMeta('LEDGER_TRANSACTION', 'LED-PROT-2', 502, 2, {
    financialProtected: false,
  });
  const txRemote = createInMemoryTx({
    [localUnprotected.recordKey]: { recordVersion: 2, financialProtected: true },
  });
  const [metaB] = await executeAtomicSyncPlan(
    txRemote.adapter,
    ctx,
    [
      {
        entityType: 'LEDGER_TRANSACTION',
        localRecordId: 502,
        syncUuid: 'LED-PROT-2',
        operationType: 'UPDATE',
        payload: { transactionId: 502, amount: '200.00', syncUuid: 'LED-PROT-2' },
        recordVersion: 3,
        financialProtected: false,
        existingMeta: localUnprotected,
      },
    ],
    undefined,
    makeDeps()
  );
  assert.equal(metaB.financialProtected, true);
  assert.equal(Array.from(txRemote.stagedSync.values())[0].financialProtected, true);
});

test('Phase 13.5: Rate Chart version & ID allocation avoid collisions across active, inactive, and soft-deleted charts per milkType', () => {
  const charts: SyncedItem<RateChart>[] = [
    makeChart(1001, 'RC-C-1', 'Cow v1', 'COW', 1, 'INACTIVE', false),
    makeChart(1002, 'RC-C-2', 'Cow v2', 'COW', 2, 'ACTIVE', true),
    makeChart(1003, 'RC-B-1', 'Buffalo v1', 'BUFFALO', 1, 'ACTIVE', false),
  ];

  // Cow max version is 2 (soft-deleted still counts!) -> next is 3
  assert.equal(computeNextChartVersion(charts, 'COW'), 3);
  // Buffalo is independent -> next is 2
  assert.equal(computeNextChartVersion(charts, 'BUFFALO'), 2);

  // Collision-safe ID allocation skips colliding first random output
  const seq = [1001, 2002];
  let idx = 0;
  const allocated = allocateCollisionSafeRateChartId(
    charts,
    1_700_000_000_000,
    () => {
      // Deterministic values where first candidate triggers retry if matched
      return seq[idx++ % seq.length];
    },
    8
  );
  assert.ok(Number.isSafeInteger(allocated) && allocated > 0);
  assert.ok(!charts.some((c) => c.data.rateChartId === allocated));
});

test('Phase 13.6: Bulk Rate Adjustment uses exact BigInt half-up rounding, is all-or-none, and enforces 500-write limit', () => {
  // Exact half-up check: 1005 paise * (1 + 5%) = 1055.25 -> 1055; 1010 * 1.05 = 1060.5 -> 1061
  assert.equal(roundDivideHalfUp(10605, 10), 1061);
  assert.equal(computeAdjustedRatePaise('10.10', 'PERCENT', 5), 1061);
  assert.equal(computeAdjustedRatePaise('35.00', 'FLAT', 1.25), 3625);

  const chart = makeChart(30, 'RC-BULK-1', 'Cow Bulk', 'COW', 2, 'ACTIVE');
  const e1 = makeRateEntry(301, 'RE-B-1', chart, '40.00');
  const e2 = makeRateEntry(302, 'RE-B-2', chart, '10.00', { fatValue: 3.0 });

  // All-or-none: flat -12.00 makes e2 negative (-2.00) -> throws before returning any writes
  assert.throws(
    () =>
      buildBulkRateAdjustmentPlan({
        selectedCharts: [chart],
        allEntries: [e1, e2],
        mode: 'FLAT',
        delta: -12,
      }),
    /non-positive rate/i
  );

  // Empty chart throws
  const emptyChart = makeChart(31, 'RC-EMPTY', 'Empty Chart', 'COW', 3, 'ACTIVE');
  assert.throws(
    () =>
      buildBulkRateAdjustmentPlan({
        selectedCharts: [emptyChart],
        allEntries: [e1],
        mode: 'FLAT',
        delta: 1,
      }),
    /no active rate entries/i
  );

  // Successful bulk adjust includes compact before/after snapshots
  const okPlan = buildBulkRateAdjustmentPlan({
    selectedCharts: [chart],
    allEntries: [e1, e2],
    mode: 'PERCENT',
    delta: 5,
    nowMillis: 1_700_003_000_000,
  });
  assert.equal(okPlan.updatedCount, 2);
  assert.equal(okPlan.writes.length, 2);
  const prevSnap = JSON.parse(String(okPlan.audit.previousValue));
  const nextSnap = JSON.parse(String(okPlan.audit.newValue));
  assert.equal(prevSnap.entries[0].rate, '40.00');
  assert.equal(nextSnap.entries[0].rate, '42.00');
  assert.equal(nextSnap.entries[1].rate, '10.50');

  // 500-write atomic limit: 250 entries -> 250*2 + 1 = 501 writes -> MUST throw
  const manyEntries: SyncedItem<RateEntry>[] = Array.from({ length: 250 }, (_, i) =>
    makeRateEntry(1000 + i, `RE-LIM-${i}`, chart, '35.00', { fatValue: 3.0 + i * 0.01 })
  );
  assert.throws(
    () =>
      buildBulkRateAdjustmentPlan({
        selectedCharts: [chart],
        allEntries: manyEntries,
        mode: 'FLAT',
        delta: 1,
      }),
    /501.*500-write limit/i
  );
});

test('Phase 13.7: Duplicate submission rejection across Ledger, Income, and Expense', () => {
  const customer = makeCustomer();
  const ledgerPlan = buildCreateLedgerEntryPlan({
    customer,
    existingTransactions: [],
    transactionDate: '2026-12-30',
    paymentType: 'CASH',
    paymentMode: 'CASH',
    direction: 'DEBIT',
    amountRaw: '300.00',
    referenceNumber: 'REF-DUP-1',
    syncUuid: 'LED-DUP-1',
    numericIdFactory: () => 4001,
  });
  const existingLedger: SyncedItem<LedgerTransaction>[] = [
    { meta: makeMeta('LEDGER_TRANSACTION', 'LED-DUP-1', 4001, 1), data: ledgerPlan.ledgerEntry },
  ];
  assert.throws(
    () =>
      buildCreateLedgerEntryPlan({
        customer,
        existingTransactions: existingLedger,
        transactionDate: '2026-12-30',
        paymentType: 'CASH',
        paymentMode: 'CASH',
        direction: 'DEBIT',
        amountRaw: '300.00',
        referenceNumber: 'ref-dup-1',
        syncUuid: 'LED-DUP-2',
        numericIdFactory: () => 4002,
      }),
    /Duplicate ledger reference/i
  );
  assert.throws(
    () =>
      buildCreateLedgerEntryPlan({
        customer,
        existingTransactions: existingLedger,
        transactionDate: '2026-12-30',
        paymentType: 'CASH',
        paymentMode: 'CASH',
        direction: 'DEBIT',
        amountRaw: '300.00',
        syncUuid: 'LED-DUP-1',
        numericIdFactory: () => 4003,
      }),
    /Duplicate ledger transaction/i
  );

  const incPlan = buildCreateIncomePlan({
    existingIncomes: [],
    incomeTitle: 'Ghee Sale',
    incomeCategory: 'OTHER',
    amountRaw: '600.00',
    incomeDate: '2026-12-30',
    paymentMode: 'CASH',
    receivedFrom: 'Customer A',
    actorName: 'Owner',
    syncUuid: 'INC-DUP-1',
    incomeNumber: 'INC-900',
    numericIdFactory: () => 6101,
  });
  const existingInc: SyncedItem<DairyIncome>[] = [
    { meta: makeMeta('DAIRY_INCOME', 'INC-DUP-1', 6101, 1), data: incPlan.income },
  ];
  assert.throws(
    () =>
      buildCreateIncomePlan({
        existingIncomes: existingInc,
        incomeTitle: 'Ghee Sale',
        incomeCategory: 'OTHER',
        amountRaw: '600.00',
        incomeDate: '2026-12-30',
        paymentMode: 'CASH',
        receivedFrom: 'Customer A',
        actorName: 'Owner',
        syncUuid: 'INC-DUP-2',
        incomeNumber: 'INC-901',
        numericIdFactory: () => 6102,
      }),
    /Duplicate income entry/i
  );
  assert.throws(
    () =>
      buildCreateIncomePlan({
        existingIncomes: existingInc,
        incomeTitle: 'Different Title',
        incomeCategory: 'OTHER',
        amountRaw: '700.00',
        incomeDate: '2026-12-30',
        paymentMode: 'UPI',
        actorName: 'Owner',
        syncUuid: 'INC-DUP-3',
        incomeNumber: 'INC-900',
        numericIdFactory: () => 6103,
      }),
    /Duplicate income number/i
  );

  const expPlan = buildCreateExpensePlan({
    existingExpenses: [],
    title: 'Diesel',
    category: 'TRANSPORT',
    amountRaw: '450.00',
    expenseDate: '2026-12-30',
    paymentMode: 'CASH',
    paidTo: 'Pump',
    actorName: 'Owner',
    syncUuid: 'EXP-DUP-1',
    expenseNumber: 'EXP-900',
    numericIdFactory: () => 7101,
  });
  const existingExp: SyncedItem<DairyExpense>[] = [
    { meta: makeMeta('DAIRY_EXPENSE', 'EXP-DUP-1', 7101, 1), data: expPlan.expense },
  ];
  assert.throws(
    () =>
      buildCreateExpensePlan({
        existingExpenses: existingExp,
        title: 'Diesel',
        category: 'TRANSPORT',
        amountRaw: '450.00',
        expenseDate: '2026-12-30',
        paymentMode: 'CASH',
        paidTo: 'Pump',
        actorName: 'Owner',
        syncUuid: 'EXP-DUP-2',
        expenseNumber: 'EXP-901',
        numericIdFactory: () => 7102,
      }),
    /Duplicate expense entry/i
  );
  assert.throws(
    () =>
      buildCreateExpensePlan({
        existingExpenses: existingExp,
        title: 'Other',
        category: 'TRANSPORT',
        amountRaw: '150.00',
        expenseDate: '2026-12-30',
        paymentMode: 'CASH',
        actorName: 'Owner',
        syncUuid: 'EXP-DUP-3',
        expenseNumber: 'EXP-900',
        numericIdFactory: () => 7103,
      }),
    /Duplicate expense number/i
  );
});

test('Phase 13.8: Reversal preserves historical record while Dashboard, Ledger, MilkSalesFinance, and Reports reconcile to the exact paisa', () => {
  const customer = makeCustomer();
  const col: SyncedItem<MilkCollection> = {
    meta: makeMeta('MILK_COLLECTION', 'COL-P13-1', 1001, 1, { financialProtected: true }),
    data: {
      collectionId: 1001,
      customerId: customer.data.customerId,
      customerSyncUuid: customer.meta.syncUuid,
      customerCodeSnapshot: customer.data.customerCode,
      customerNameSnapshot: customer.data.customerName,
      collectionDate: '2026-12-30',
      session: 'MORNING',
      milkType: 'COW',
      liters: '10.00',
      fat: '4.0',
      snf: '8.5',
      ratePerLiter: '40.00',
      totalAmount: '400.00',
      isReversed: false,
      isDeleted: false,
      recordVersion: 1,
      syncUuid: 'COL-P13-1',
      updatedAt: 1_700_000_000_000,
    },
  };
  const inc: SyncedItem<DairyIncome> = {
    meta: makeMeta('DAIRY_INCOME', 'INC-R-1', 2001, 1, { financialProtected: true }),
    data: {
      incomeId: 2001,
      incomeNumber: 'INC-R-1',
      incomeTitle: 'Wholesale Milk Sale',
      incomeCategory: 'MILK_SALES',
      amount: '650.55',
      incomeDate: '2026-12-30',
      paymentMode: 'UPI',
      receivedFrom: 'Cafe',
      description: null,
      transactionStatus: 'COMPLETED',
      isDeleted: false,
      createdBy: 'Owner',
      updatedBy: 'Owner',
      recordVersion: 1,
      syncUuid: 'INC-R-1',
      updatedAt: 1_700_000_000_000,
    },
  };
  const exp: SyncedItem<DairyExpense> = {
    meta: makeMeta('DAIRY_EXPENSE', 'EXP-R-1', 3001, 1, { financialProtected: true }),
    data: {
      expenseId: 3001,
      expenseNumber: 'EXP-R-1',
      expenseDate: '2026-12-30',
      category: 'TRANSPORT',
      title: 'Delivery Fuel',
      amount: '120.30',
      paymentMode: 'CASH',
      paidTo: 'Pump',
      remarks: null,
      paymentStatus: 'PAID',
      isDeleted: false,
      createdBy: 'Owner',
      updatedBy: 'Owner',
      recordVersion: 1,
      syncUuid: 'EXP-R-1',
      updatedAt: 1_700_000_000_000,
    },
  };

  const activeLedPlan = buildCreateLedgerEntryPlan({
    customer,
    existingTransactions: [],
    transactionDate: '2026-12-30',
    paymentType: 'MILK',
    paymentMode: 'CREDIT',
    direction: 'CREDIT',
    amountRaw: '400.00',
    syncUuid: 'LED-R-1',
    numericIdFactory: () => 5101,
  });
  const reversedBasePlan = buildCreateLedgerEntryPlan({
    customer,
    existingTransactions: [],
    transactionDate: '2026-12-30',
    paymentType: 'CASH',
    paymentMode: 'CASH',
    direction: 'DEBIT',
    amountRaw: '150.25',
    syncUuid: 'LED-R-2',
    numericIdFactory: () => 5102,
  });
  const reversedPlan = buildReverseLedgerEntryPlan(
    {
      meta: makeMeta('LEDGER_TRANSACTION', 'LED-R-2', 5102, 1, { financialProtected: true }),
      data: reversedBasePlan.ledgerEntry,
    },
    1_700_000_500_000
  );

  const ledgerTransactions: SyncedItem<LedgerTransaction>[] = [
    {
      meta: makeMeta('LEDGER_TRANSACTION', 'LED-R-1', 5101, 1, { financialProtected: true }),
      data: activeLedPlan.ledgerEntry,
    },
    {
      meta: makeMeta('LEDGER_TRANSACTION', 'LED-R-2', 5102, 2, { financialProtected: true }),
      data: reversedPlan.reversedEntry,
    },
  ];

  // Reversed record stays present in history and protected
  assert.equal(ledgerTransactions.length, 2);
  assert.equal(ledgerTransactions[1].data.status, 'REVERSED');
  assert.equal(ledgerTransactions[1].meta.financialProtected, true);

  const ws: OwnerWorkspaceData = {
    ...emptyWorkspace(),
    customers: [customer],
    collections: [col],
    incomes: [inc],
    expenses: [exp],
    ledgerTransactions,
  };

  const ledgerTotals = computeLedgerTotalsPaise(ws.ledgerTransactions);
  const financeTotals = computeMilkSalesFinanceTotalsPaise(ws.incomes, ws.expenses, ws.collections);
  const dashboard = computeDashboardMetricsPaise(ws, '2026-12-30');
  const pnlReport = computeReport(ws, {
    reportType: 'PNL',
    startDate: '2026-12-01',
    endDate: '2026-12-31',
  });

  // Exact integer paise checks (reversed ₹150.25 excluded)
  assert.equal(ledgerTotals.totalCreditPaise, 40000);
  assert.equal(ledgerTotals.totalDebitPaise, 0);
  assert.equal(ledgerTotals.netPaise, 40000);

  // Milk Sales & Finance: 65055 - (12030 + 40000) = 13025
  assert.equal(financeTotals.totalIncomePaise, 65055);
  assert.equal(financeTotals.totalExpensePaise, 12030);
  assert.equal(financeTotals.totalMilkCostPaise, 40000);
  assert.equal(financeTotals.netPaise, 13025);

  // Dashboard matches Finance & Ledger & PNL Report to the exact paisa
  assert.equal(dashboard.totalIncomePaise, financeTotals.totalIncomePaise);
  assert.equal(dashboard.totalExpensePaise, financeTotals.totalExpensePaise);
  assert.equal(dashboard.totalMilkCostPaise, financeTotals.totalMilkCostPaise);
  assert.equal(dashboard.netPnLPaise, financeTotals.netPaise);
  assert.equal(dashboard.ledgerTotals.netPaise, ledgerTotals.netPaise);

  assert.equal(pnlReport.rawTotals.totalIncomePaise, dashboard.totalIncomePaise);
  assert.equal(pnlReport.rawTotals.totalExpensePaise, dashboard.totalExpensePaise);
  assert.equal(pnlReport.rawTotals.totalMilkAmountPaise, dashboard.totalMilkCostPaise);
  assert.equal(pnlReport.rawTotals.netPnLPaise, dashboard.netPnLPaise);
});

test('Phase 13.9: Static check confirms RateChartsPage and all owner financial pages use atomic commits with audit drafts', () => {
  const rateChartsSrc = fs.readFileSync(
    path.resolve(import.meta.dirname, '../src/pages/owner/RateChartsPage.tsx'),
    'utf8'
  );
  assert.doesNotMatch(rateChartsSrc, /upsertSyncRecord/);
  assert.match(rateChartsSrc, /buildToggleRateChartStatusPlan/);
  assert.match(rateChartsSrc, /buildCreateRateEntryPlan/);
  assert.match(rateChartsSrc, /buildDeleteRateEntryPlan/);
  assert.match(rateChartsSrc, /entryUuidRef/);

  const syncServiceSrc = fs.readFileSync(
    path.resolve(import.meta.dirname, '../src/services/syncService.ts'),
    'utf8'
  );
  assert.match(syncServiceSrc, /actionType:\s*'CREATE'[\s\S]{0,400}newValue:\s*JSON\.stringify\(\{\s*syncUuid/);

  const financialPages = [
    'AdvancesPage.tsx',
    'AnimalFeedPage.tsx',
    'BillsPage.tsx',
    'CollectionPage.tsx',
    'CustomersPage.tsx',
    'LedgerPage.tsx',
    'MilkSalesFinancePage.tsx',
    'OperationsPage.tsx',
    'RateChartsPage.tsx',
  ];
  for (const file of financialPages) {
    const src = fs.readFileSync(
      path.resolve(import.meta.dirname, `../src/pages/owner/${file}`),
      'utf8'
    );
    assert.doesNotMatch(src, /upsertSyncRecord/, `${file} must not bypass atomic audit commits`);
    assert.match(src, /commitSyncPlanAtomic/, `${file} must commit via commitSyncPlanAtomic`);
  }
});

import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';

import type {
  Customer,
  DairyExpense,
  DairyIncome,
  MilkCollection,
  OwnerWorkspaceData,
  RateChart,
  RateEntry,
  SyncedItem,
  SyncRecordMeta,
} from '../src/types.ts';
import { executeAtomicSyncPlan, type AtomicTxAdapter } from '../src/lib/atomicSyncRunner.ts';
import {
  buildReverseIncomePlan,
  buildUpdateExpensePlan,
  buildUpdateIncomePlan,
  buildUpdateRateChartPlan,
  buildUpdateRateEntryPlan,
  computeMilkSalesFinanceTotalsPaise,
} from '../src/lib/financeIntegrityEngine.ts';
import { computeDashboardMetricsPaise, computeReport } from '../src/lib/reportEngine.ts';
import { matchesCustomerIdentity } from '../src/lib/customerPortalPolicy.ts';
import { t } from '../src/lib/i18n.ts';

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

function makeDeps(nowMillis: number = 1_700_010_000_000) {
  let seq = 0;
  return {
    serverTimestamp: () => 'SERVER_TS',
    sha256Hex: async (s: string) => `sha_${s.length}`,
    newOperationId: (entityType: string, id: number, ver: number) =>
      `OP_${entityType}_${id}_${ver}_${++seq}`,
    newAuditUuid: () => `AUD_P14_${++seq}`,
    sanitizeId: (raw: string) => raw.replace(/[^A-Za-z0-9_-]/g, '_'),
    actionDate: () => '2026-12-30',
    actionTime: () => '10:30:00',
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
    tenantDairyId: 'dairy_p14',
    ownerUid: 'owner_uid_p14',
    actorName: 'Owner P14',
  };
}

function makeChart(
  rateChartId = 101,
  syncUuid = 'RC-P14-1',
  milkType: 'COW' | 'BUFFALO' = 'COW',
  chartVersion = 2,
  extra?: Partial<RateChart>,
  metaExtra?: Partial<SyncRecordMeta>
): SyncedItem<RateChart> {
  return {
    meta: makeMeta('RATE_CHART', syncUuid, rateChartId, 1, metaExtra),
    data: {
      rateChartId,
      chartName: 'Cow Winter Chart',
      milkType,
      effectiveFrom: '2026-12-01',
      effectiveTo: null,
      status: 'ACTIVE',
      chartVersion,
      remarks: 'Initial chart',
      isDeleted: false,
      recordVersion: 1,
      syncUuid,
      updatedAt: 1_700_000_000_000,
      ...extra,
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

function makeIncome(
  incomeId: number,
  syncUuid: string,
  amount: string,
  extra?: Partial<DairyIncome>,
  metaExtra?: Partial<SyncRecordMeta>
): SyncedItem<DairyIncome> {
  return {
    meta: makeMeta('DAIRY_INCOME', syncUuid, incomeId, 1, {
      financialProtected: true,
      ...metaExtra,
    }),
    data: {
      incomeId,
      incomeNumber: `INC-${incomeId}`,
      incomeTitle: 'Counter Milk Sale',
      incomeCategory: 'MILK_SALES',
      amount,
      incomeDate: '2026-12-30',
      paymentMode: 'CASH',
      receivedFrom: 'Walk-in Buyer',
      description: 'Morning counter',
      transactionStatus: 'COMPLETED',
      isDeleted: false,
      createdBy: 'Owner P14',
      updatedBy: 'Owner P14',
      recordVersion: 1,
      syncUuid,
      updatedAt: 1_700_000_000_000,
      ...extra,
    },
  };
}

function makeExpense(
  expenseId: number,
  syncUuid: string,
  amount: string,
  extra?: Partial<DairyExpense>,
  metaExtra?: Partial<SyncRecordMeta>
): SyncedItem<DairyExpense> {
  return {
    meta: makeMeta('DAIRY_EXPENSE', syncUuid, expenseId, 1, {
      financialProtected: true,
      ...metaExtra,
    }),
    data: {
      expenseId,
      expenseNumber: `EXP-${expenseId}`,
      expenseDate: '2026-12-30',
      category: 'TRANSPORT',
      title: 'Van Diesel',
      amount,
      paymentMode: 'CASH',
      paidTo: 'Fuel Station',
      remarks: 'Morning route',
      paymentStatus: 'PAID',
      isDeleted: false,
      createdBy: 'Owner P14',
      updatedBy: 'Owner P14',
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

test('Phase 14.1: buildUpdateRateChartPlan updates metadata atomically, locks identity/milkType/version, and validates dates', async () => {
  const ctx = makeCtx();
  const chart = makeChart(101, 'RC-P14-1', 'COW', 3);

  const plan = buildUpdateRateChartPlan({
    existing: chart,
    chartName: '  Cow Revised Winter  ',
    effectiveFrom: '2026-12-05',
    effectiveTo: '2027-01-31',
    remarks: 'Adjusted effective dates',
    status: 'INACTIVE',
    nowMillis: 1_700_010_000_000,
  });

  // Identity, milkType separation, and chartVersion MUST stay locked
  assert.equal(plan.updatedChart.rateChartId, 101);
  assert.equal(plan.updatedChart.syncUuid, 'RC-P14-1');
  assert.equal(plan.updatedChart.milkType, 'COW');
  assert.equal(plan.updatedChart.chartVersion, 3);
  assert.equal(plan.updatedChart.chartName, 'Cow Revised Winter');
  assert.equal(plan.updatedChart.effectiveFrom, '2026-12-05');
  assert.equal(plan.updatedChart.effectiveTo, '2027-01-31');
  assert.equal(plan.updatedChart.status, 'INACTIVE');
  assert.equal(plan.updatedChart.recordVersion, 2);

  const tx = createInMemoryTx({
    [chart.meta.recordKey]: { recordVersion: 1, financialProtected: false },
  });
  await executeAtomicSyncPlan(tx.adapter, ctx, plan.writes, plan.audit, makeDeps());
  assert.equal(tx.stagedSync.size, 1);
  assert.equal(tx.stagedOps.size, 1);
  assert.equal(tx.stagedAudits.size, 1);
  const audit = Array.from(tx.stagedAudits.values())[0];
  assert.equal(audit.actionType, 'UPDATE');
  assert.equal(JSON.parse(String(audit.previousValue)).chartName, 'Cow Winter Chart');
  assert.equal(JSON.parse(String(audit.newValue)).chartName, 'Cow Revised Winter');
  assert.equal(JSON.parse(String(audit.newValue)).status, 'INACTIVE');

  // Rejections
  assert.throws(
    () =>
      buildUpdateRateChartPlan({
        existing: chart,
        chartName: '   ',
        effectiveFrom: '2026-12-01',
        status: 'ACTIVE',
      }),
    /name is required/i
  );
  assert.throws(
    () =>
      buildUpdateRateChartPlan({
        existing: chart,
        chartName: 'Bad Dates',
        effectiveFrom: '2026-12-10',
        effectiveTo: '2026-12-05',
        status: 'ACTIVE',
      }),
    /earlier than Effective From/i
  );
  const deletedChart = makeChart(102, 'RC-DEL', 'BUFFALO', 1, { isDeleted: true }, { deleted: true });
  assert.throws(
    () =>
      buildUpdateRateChartPlan({
        existing: deletedChart,
        chartName: 'Revive Attempt',
        effectiveFrom: '2026-12-01',
        status: 'ACTIVE',
      }),
    /deleted rate chart/i
  );
});

test('Phase 14.2: buildUpdateRateEntryPlan edits EXACT/RANGE rules with integer paise, blocks duplicates & invalid ranges', async () => {
  const ctx = makeCtx();
  const chart = makeChart(101, 'RC-P14-1', 'COW', 3);
  const e1 = makeRateEntry(201, 'RE-P14-1', chart, '36.50', { fatValue: 4.0, snfValue: 8.5 });
  const e2 = makeRateEntry(202, 'RE-P14-2', chart, '39.00', { fatValue: 4.5, snfValue: 8.7 });

  // Keeping same FAT/SNF while changing rate MUST succeed (self-excluded from dup check)
  const selfEdit = buildUpdateRateEntryPlan({
    chart,
    existing: e1,
    allEntries: [e1, e2],
    entryMode: 'EXACT',
    fatValue: 4.0,
    snfValue: 8.5,
    ratePerLiterRaw: '37.75',
    remarks: 'Seasonal tweak',
  });
  assert.equal(selfEdit.updatedEntry.ratePerLiter, '37.75');
  assert.equal(selfEdit.updatedEntry.recordVersion, 2);

  // Switch e1 to RANGE rule and commit atomically
  const rangeEdit = buildUpdateRateEntryPlan({
    chart,
    existing: e1,
    allEntries: [e1, e2],
    entryMode: 'RANGE',
    fatMin: 3.5,
    fatMax: 4.2,
    snfMin: 8.2,
    snfMax: 8.6,
    ratePerLiterRaw: '35.25',
    status: 'ACTIVE',
  });
  const tx = createInMemoryTx({
    [e1.meta.recordKey]: { recordVersion: 1, financialProtected: false },
  });
  await executeAtomicSyncPlan(tx.adapter, ctx, rangeEdit.writes, rangeEdit.audit, makeDeps());
  const audit = Array.from(tx.stagedAudits.values())[0];
  assert.equal(audit.actionType, 'UPDATE_ENTRY');
  assert.equal(JSON.parse(String(audit.previousValue)).ratePerLiter, '36.50');
  assert.equal(JSON.parse(String(audit.newValue)).ratePerLiter, '35.25');
  assert.equal(JSON.parse(String(audit.newValue)).entryMode, 'RANGE');

  // Reject colliding with e2's active EXACT rule
  assert.throws(
    () =>
      buildUpdateRateEntryPlan({
        chart,
        existing: e1,
        allEntries: [e1, e2],
        entryMode: 'EXACT',
        fatValue: 4.5,
        snfValue: 8.7,
        ratePerLiterRaw: '40.00',
      }),
    /duplicate active rate rule/i
  );

  // Reject invalid range and non-positive rate
  assert.throws(
    () =>
      buildUpdateRateEntryPlan({
        chart,
        existing: e1,
        allEntries: [e1],
        entryMode: 'RANGE',
        fatMin: 4.5,
        fatMax: 4.0,
        snfMin: 8.0,
        snfMax: 8.5,
        ratePerLiterRaw: '35.00',
      }),
    /greater than or equal to Min/i
  );
  assert.throws(
    () =>
      buildUpdateRateEntryPlan({
        chart,
        existing: e1,
        allEntries: [e1],
        entryMode: 'EXACT',
        fatValue: 4.0,
        snfValue: 8.5,
        ratePerLiterRaw: '0',
      }),
    /positive rate/i
  );
});

test('Phase 14.3: buildUpdateIncomePlan preserves financialProtected, writes before/after audit, blocks REVERSED & duplicates', async () => {
  const ctx = makeCtx();
  const inc1 = makeIncome(301, 'INC-P14-1', '1200.50');
  const inc2 = makeIncome(302, 'INC-P14-2', '850.00', { incomeTitle: 'Ghee Pack' });

  const plan = buildUpdateIncomePlan({
    existing: inc1,
    allIncomes: [inc1, inc2],
    incomeTitle: 'Counter Milk Sale (Updated)',
    incomeCategory: 'MILK_SALES',
    amountRaw: '1250.75',
    incomeDate: '2026-12-30',
    paymentMode: 'UPI',
    receivedFrom: 'Walk-in Buyer',
    description: 'Corrected amount',
    actorName: ctx.actorName,
  });
  assert.equal(plan.writes[0].financialProtected, true);
  assert.equal(plan.income.amount, '1250.75');

  const tx = createInMemoryTx({
    [inc1.meta.recordKey]: { recordVersion: 1, financialProtected: true },
  });
  await executeAtomicSyncPlan(tx.adapter, ctx, plan.writes, plan.audit, makeDeps());
  const audit = Array.from(tx.stagedAudits.values())[0];
  assert.equal(audit.actionType, 'UPDATE_INCOME');
  assert.equal(JSON.parse(String(audit.previousValue)).amount, '1200.50');
  assert.equal(JSON.parse(String(audit.newValue)).amount, '1250.75');

  // Block editing REVERSED income
  const reversedInc = makeIncome(303, 'INC-P14-REV', '500.00', { transactionStatus: 'REVERSED' });
  assert.throws(
    () =>
      buildUpdateIncomePlan({
        existing: reversedInc,
        allIncomes: [reversedInc],
        incomeTitle: 'Edit Attempt',
        incomeCategory: 'MILK_SALES',
        amountRaw: '600.00',
        incomeDate: '2026-12-30',
        paymentMode: 'CASH',
        actorName: ctx.actorName,
      }),
    /reversed income/i
  );

  // Block duplicate tuple matching inc2
  assert.throws(
    () =>
      buildUpdateIncomePlan({
        existing: inc1,
        allIncomes: [inc1, inc2],
        incomeTitle: 'Ghee Pack',
        incomeCategory: 'MILK_SALES',
        amountRaw: '850.00',
        incomeDate: '2026-12-30',
        paymentMode: 'CASH',
        receivedFrom: 'Walk-in Buyer',
        description: 'Morning counter',
        actorName: ctx.actorName,
      }),
    /Duplicate income entry/i
  );
});

test('Phase 14.4: buildReverseIncomePlan preserves history & excludes reversed income across Finance, Dashboard, and Reports', async () => {
  const ctx = makeCtx();
  const activeInc = makeIncome(401, 'INC-KEEP-1', '1000.25');
  const targetInc = makeIncome(402, 'INC-REV-2', '450.55', { incomeTitle: 'Entered Twice' });
  const exp = makeExpense(501, 'EXP-KEEP-1', '200.10');
  const col: SyncedItem<MilkCollection> = {
    meta: makeMeta('MILK_COLLECTION', 'COL-P14-1', 601, 1, { financialProtected: true }),
    data: {
      collectionId: 601,
      customerId: 101,
      customerSyncUuid: 'CUST-1',
      customerCodeSnapshot: 'C101',
      customerNameSnapshot: 'Patil Farm',
      collectionDate: '2026-12-30',
      session: 'MORNING',
      milkType: 'COW',
      liters: '10.00',
      fat: '4.0',
      snf: '8.5',
      ratePerLiter: '30.00',
      totalAmount: '300.00',
      isReversed: false,
      isDeleted: false,
      recordVersion: 1,
      syncUuid: 'COL-P14-1',
      updatedAt: 1_700_000_000_000,
    },
  };

  const revPlan = buildReverseIncomePlan(targetInc, ctx.actorName, 'Duplicate entry');
  assert.equal(revPlan.reversedIncome.transactionStatus, 'REVERSED');
  assert.equal(revPlan.reversedIncome.isDeleted, false);
  assert.equal(revPlan.writes[0].deleted, false);
  assert.equal(revPlan.writes[0].financialProtected, true);

  const tx = createInMemoryTx({
    [targetInc.meta.recordKey]: { recordVersion: 1, financialProtected: true },
  });
  const [revMeta] = await executeAtomicSyncPlan(tx.adapter, ctx, revPlan.writes, revPlan.audit, makeDeps());
  assert.equal(revMeta.deleted, false);
  assert.equal(revMeta.financialProtected, true);
  const audit = Array.from(tx.stagedAudits.values())[0];
  assert.equal(audit.actionType, 'REVERSE_INCOME');
  assert.equal(audit.reasonRemark, 'Duplicate entry');
  assert.equal(JSON.parse(String(audit.previousValue)).status, 'COMPLETED');
  assert.equal(JSON.parse(String(audit.newValue)).status, 'REVERSED');

  // Double-reversal MUST throw
  const reversedItem: SyncedItem<DairyIncome> = { meta: revMeta, data: revPlan.reversedIncome };
  assert.throws(
    () => buildReverseIncomePlan(reversedItem, ctx.actorName),
    /already reversed/i
  );

  // Totals across Finance, Dashboard, FINANCE report, and PNL report MUST exclude ₹450.55 exactly
  const ws: OwnerWorkspaceData = {
    ...emptyWorkspace(),
    incomes: [activeInc, reversedItem],
    expenses: [exp],
    collections: [col],
  };

  const fin = computeMilkSalesFinanceTotalsPaise(ws.incomes, ws.expenses, ws.collections);
  const dash = computeDashboardMetricsPaise(ws, '2026-12-30');
  const finReport = computeReport(ws, {
    reportType: 'FINANCE',
    startDate: '2026-12-01',
    endDate: '2026-12-31',
  });
  const pnlReport = computeReport(ws, {
    reportType: 'PNL',
    startDate: '2026-12-01',
    endDate: '2026-12-31',
  });

  // 100025 income, 20010 expense, 30000 milk cost => net 50015
  assert.equal(fin.totalIncomePaise, 100025);
  assert.equal(fin.totalExpensePaise, 20010);
  assert.equal(fin.totalMilkCostPaise, 30000);
  assert.equal(fin.netPaise, 50015);

  assert.equal(dash.totalIncomePaise, 100025);
  assert.equal(dash.totalExpensePaise, 20010);
  assert.equal(dash.netPnLPaise, 50015);

  assert.equal(finReport.rawTotals.totalIncomePaise, 100025);
  assert.equal(finReport.rawTotals.totalExpensePaise, 20010);

  assert.equal(pnlReport.rawTotals.totalIncomePaise, 100025);
  assert.equal(pnlReport.rawTotals.totalExpensePaise, 20010);
  assert.equal(pnlReport.rawTotals.netPnLPaise, 50015);
});

test('Phase 14.5: buildUpdateExpensePlan strictly keeps PAID/PENDING compatibility, financialProtected, and rejects duplicates', async () => {
  const ctx = makeCtx();
  const exp1 = makeExpense(501, 'EXP-P14-1', '500.00', { paymentStatus: 'PAID' });
  const exp2 = makeExpense(502, 'EXP-P14-2', '900.00', { title: 'Electricity Bill' });

  const plan = buildUpdateExpensePlan({
    existing: exp1,
    allExpenses: [exp1, exp2],
    title: 'Van Diesel (Updated)',
    category: 'TRANSPORT',
    amountRaw: '550.25',
    expenseDate: '2026-12-30',
    paymentMode: 'UPI',
    paidTo: 'Fuel Station',
    remarks: 'Pending receipt',
    paymentStatus: 'PENDING',
    actorName: ctx.actorName,
  });
  assert.equal(plan.expense.paymentStatus, 'PENDING');
  assert.equal(plan.expense.amount, '550.25');
  assert.equal(plan.writes[0].financialProtected, true);

  const tx = createInMemoryTx({
    [exp1.meta.recordKey]: { recordVersion: 1, financialProtected: true },
  });
  await executeAtomicSyncPlan(tx.adapter, ctx, plan.writes, plan.audit, makeDeps());
  const audit = Array.from(tx.stagedAudits.values())[0];
  assert.equal(audit.actionType, 'UPDATE_EXPENSE');
  assert.equal(JSON.parse(String(audit.previousValue)).status, 'PAID');
  assert.equal(JSON.parse(String(audit.newValue)).status, 'PENDING');

  // Block duplicate colliding with exp2
  assert.throws(
    () =>
      buildUpdateExpensePlan({
        existing: exp1,
        allExpenses: [exp1, exp2],
        title: 'Electricity Bill',
        category: 'TRANSPORT',
        amountRaw: '900.00',
        expenseDate: '2026-12-30',
        paymentMode: 'CASH',
        paidTo: 'Fuel Station',
        remarks: 'Morning route',
        paymentStatus: 'PAID',
        actorName: ctx.actorName,
      }),
    /Duplicate expense entry/i
  );
});

test('Phase 14.6: Static checks confirm ConfirmDialog on destructive actions and no unsafe expense reversal or hard deletes', () => {
  const readPage = (file: string) =>
    fs.readFileSync(path.resolve(import.meta.dirname, `../src/pages/owner/${file}`), 'utf8');

  const rateCharts = readPage('RateChartsPage.tsx');
  assert.doesNotMatch(rateCharts, /upsertSyncRecord/);
  assert.match(rateCharts, /buildUpdateRateChartPlan/);
  assert.match(rateCharts, /buildUpdateRateEntryPlan/);
  assert.match(rateCharts, /ConfirmDialog/);

  const finance = readPage('MilkSalesFinancePage.tsx');
  assert.doesNotMatch(finance, /upsertSyncRecord/);
  assert.match(finance, /buildUpdateIncomePlan/);
  assert.match(finance, /buildReverseIncomePlan/);
  assert.match(finance, /buildUpdateExpensePlan/);
  assert.match(finance, /ConfirmDialog/);
  assert.doesNotMatch(finance, /buildReverseExpensePlan/);
  assert.doesNotMatch(finance, /paymentStatus:\s*'REVERSED'/);
  assert.doesNotMatch(finance, /deleteDoc\(/);

  const collection = readPage('CollectionPage.tsx');
  assert.match(collection, /deleteTarget/);
  assert.match(collection, /handleConfirmSingleDelete/);
  assert.match(collection, /entryMilkFilter/);

  const ledger = readPage('LedgerPage.tsx');
  assert.match(ledger, /ConfirmDialog/);
  assert.match(ledger, /reverseTarget/);
  assert.match(ledger, /statusFilter/);
  assert.match(ledger, /modeFilter/);

  const customers = readPage('CustomersPage.tsx');
  assert.match(customers, /statusFilter/);

  const advances = readPage('AdvancesPage.tsx');
  assert.match(advances, /statusFilter/);

  const feed = readPage('AnimalFeedPage.tsx');
  assert.match(feed, /lowStockOnly/);

  const bills = readPage('BillsPage.tsx');
  assert.match(bills, /slipSearch/);
});

test('Phase 14.7: Failed update/reversal transactions leave zero partial business, sync_op, or audit writes', async () => {
  const ctx = makeCtx();
  const inc = makeIncome(701, 'INC-CONFLICT', '300.00');
  const revPlan = buildReverseIncomePlan(inc, ctx.actorName);

  // Stale server recordVersion
  const txStale = createInMemoryTx({
    [inc.meta.recordKey]: { recordVersion: 5, financialProtected: true },
  });
  await assert.rejects(
    executeAtomicSyncPlan(txStale.adapter, ctx, revPlan.writes, revPlan.audit, makeDeps()),
    /CONFLICT:.*local v1, server v5/i
  );
  assert.equal(txStale.totalStaged(), 0);

  // Missing remote record on rate entry update
  const chart = makeChart();
  const entry = makeRateEntry(702, 'RE-MISSING', chart, '40.00');
  const entryPlan = buildUpdateRateEntryPlan({
    chart,
    existing: entry,
    allEntries: [entry],
    entryMode: 'EXACT',
    fatValue: 4.0,
    snfValue: 8.5,
    ratePerLiterRaw: '41.00',
  });
  const txMissing = createInMemoryTx({});
  await assert.rejects(
    executeAtomicSyncPlan(txMissing.adapter, ctx, entryPlan.writes, entryPlan.audit, makeDeps()),
    /CONFLICT:.*no longer exists/i
  );
  assert.equal(txMissing.totalStaged(), 0);
});

test('Phase 14.8: Customer isolation rejects mismatched UUID even when numeric customerId matches', () => {
  const c1: SyncedItem<Customer> = {
    meta: makeMeta('CUSTOMER', 'CUST-AAA', 10, 1),
    data: {
      customerId: 10,
      customerCode: 'C10',
      customerName: 'Alpha',
      mobileNumber: '9000000001',
      milkType: 'COW',
      status: 'ACTIVE',
      isDeleted: false,
      recordVersion: 1,
      syncUuid: 'CUST-AAA',
      updatedAt: 1,
    },
  };
  const c2: SyncedItem<Customer> = {
    meta: makeMeta('CUSTOMER', 'CUST-BBB', 10, 1),
    data: { ...c1.data, customerCode: 'C10B', customerName: 'Beta', syncUuid: 'CUST-BBB' },
  };
  assert.equal(matchesCustomerIdentity('CUST-AAA', 10, c1, [c1, c2]), true);
  assert.equal(matchesCustomerIdentity('CUST-BBB', 10, c1, [c1, c2]), false);
  // Ambiguous UUID-less legacy record fails closed when two customers share numeric ID
  assert.equal(matchesCustomerIdentity(null, 10, c1, [c1, c2]), false);
});

test('Phase 14.9: i18n EN and MR copy maps have matching non-empty keys', () => {
  const en = t('en');
  const mr = t('mr');
  const enKeys = Object.keys(en).sort();
  const mrKeys = Object.keys(mr).sort();
  assert.deepEqual(enKeys, mrKeys);
  for (const key of enKeys as Array<keyof typeof en>) {
    assert.ok(String(en[key]).trim().length > 0, `EN.${key} must not be empty`);
    assert.ok(String(mr[key]).trim().length > 0, `MR.${key} must not be empty`);
  }
});

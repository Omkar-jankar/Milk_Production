import assert from 'node:assert/strict';
import test from 'node:test';
import {
  SOURCE_TEN_DAY_BILL_ADVANCE,
  SOURCE_TEN_DAY_BILL_FEED_ADJ,
  buildTenDayBillPlan,
  computeBillPreview,
  parseFeedAllocations,
  type SyncWriteEntry,
} from '../src/lib/billEngine.ts';
import {
  executeAtomicSyncPlan,
  type AtomicCommitDeps,
  type AtomicTxAdapter,
} from '../src/lib/atomicSyncRunner.ts';
import {
  computeNextChartVersion,
  hasChartVersionCollision,
} from '../src/lib/rateChartVersion.ts';
import type {
  AdvanceAdjustment,
  Customer,
  CustomerAdvance,
  FeedOrder,
  LedgerTransaction,
  MilkCollection,
  OwnerWorkspaceData,
  RateChart,
  Receipt,
  SalarySlip,
  SyncRecordMeta,
  SyncedItem,
} from '../src/types.ts';

function makeMeta(
  entityType: SyncRecordMeta['entityType'],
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
    financialProtected: true,
    checksumSha256: 'a'.repeat(64),
    lastOperationId: `OP_${entityType}_${localRecordId}_v${recordVersion}`,
    updatedAtMillis: 1_700_000_000_000,
    ...overrides,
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
  };
}

function makeCustomer(overrides: Partial<Customer> = {}): SyncedItem<Customer> {
  const syncUuid = overrides.syncUuid ?? 'CUST_1';
  const customerId = overrides.customerId ?? 1;
  return {
    meta: makeMeta('CUSTOMER', syncUuid, customerId, overrides.recordVersion ?? 1, {
      financialProtected: false,
    }),
    data: {
      customerId,
      customerCode: 'C001',
      customerName: 'Test Producer',
      mobileNumber: '9876543210',
      normalizedMobileNumber: '9876543210',
      village: 'Test Village',
      milkType: 'COW',
      accountStartDate: '2026-01-01',
      status: 'ACTIVE',
      recordVersion: 1,
      syncUuid,
      updatedAt: 1_700_000_000_000,
      ...overrides,
    },
  };
}

function makeCollection(
  id: number,
  customer: SyncedItem<Customer>,
  date: string,
  amount: string,
  milkType: 'COW' | 'BUFFALO' = 'COW'
): SyncedItem<MilkCollection> {
  const syncUuid = `COL_${id}`;
  return {
    meta: makeMeta('MILK_COLLECTION', syncUuid, id, 1),
    data: {
      collectionId: id,
      customerId: customer.data.customerId,
      customerSyncUuid: customer.meta.syncUuid,
      customerCodeSnapshot: customer.data.customerCode,
      customerNameSnapshot: customer.data.customerName,
      mobileNumberSnapshot: customer.data.mobileNumber,
      collectionDate: date,
      session: 'MORNING',
      milkType,
      liters: 10,
      fat: 4.0,
      snf: 8.5,
      ratePerLiter: '40.00',
      totalAmount: amount,
      rateStatus: 'CALCULATED',
      recordVersion: 1,
      syncUuid,
      modifiedAt: 1_700_000_000_000,
    },
  };
}

function makeAdvance(
  id: number,
  customer: SyncedItem<Customer>,
  date: string,
  original: string,
  remaining: string,
  status = 'ACTIVE'
): SyncedItem<CustomerAdvance> {
  const syncUuid = `ADV_${id}`;
  return {
    meta: makeMeta('ADVANCE', syncUuid, id, 1),
    data: {
      advanceId: id,
      customerId: customer.data.customerId,
      customerSyncUuid: customer.meta.syncUuid,
      customerCodeSnapshot: customer.data.customerCode,
      advanceDate: date,
      originalAmount: original,
      remainingAmount: remaining,
      purpose: 'Personal',
      paymentMode: 'CASH',
      status,
      recordVersion: 1,
      syncUuid,
      updatedAt: 1_700_000_000_000,
    },
  };
}

function makeFeedOrder(
  id: number,
  customer: SyncedItem<Customer>,
  date: string,
  total: string,
  pending: string,
  settlementMode = 'CREDIT',
  status = 'DUE',
  billDeducted = '0.00'
): SyncedItem<FeedOrder> {
  const syncUuid = `FORD_${id}`;
  return {
    meta: makeMeta('FEED_ORDER', syncUuid, id, 1),
    data: {
      orderId: id,
      orderNumber: `FS-${String(id).padStart(4, '0')}`,
      customerId: customer.data.customerId,
      customerSyncUuid: customer.meta.syncUuid,
      customerCodeSnapshot: customer.data.customerCode,
      customerNameSnapshot: customer.data.customerName,
      saleDate: date,
      totalAmount: total,
      paidAtSaleAmount: '0.00',
      paidLaterAmount: '0.00',
      billDeductedAmount: billDeducted,
      pendingDueAmount: pending,
      settlementMode,
      status,
      items: [],
      recordVersion: 1,
      syncUuid,
      updatedAt: 1_700_000_000_000,
    },
  };
}

function makeRateChart(
  id: number,
  milkType: 'COW' | 'BUFFALO',
  chartVersion: number,
  overrides: Partial<RateChart> = {},
  deleted = false
): SyncedItem<RateChart> {
  const syncUuid = overrides.syncUuid ?? `RC_${milkType}_${id}`;
  return {
    meta: makeMeta('RATE_CHART', syncUuid, id, 1, {
      deleted,
      financialProtected: false,
    }),
    data: {
      rateChartId: id,
      chartName: `${milkType} Chart v${chartVersion}`,
      milkType,
      effectiveFrom: '2026-01-01',
      effectiveTo: null,
      chartVersion,
      status: deleted ? 'INACTIVE' : 'ACTIVE',
      isDeleted: deleted,
      recordVersion: 1,
      syncUuid,
      updatedAt: 1_700_000_000_000,
      ...overrides,
    },
  };
}

function deterministicIdFactory() {
  let seq = 0;
  return (prefix: string) => `${prefix}_DET_${++seq}`;
}

/** Applies a plan's writes onto a cloned workspace to simulate Firestore sync round-trip. */
function applyPlanToWorkspace(
  ws: OwnerWorkspaceData,
  writes: ReadonlyArray<SyncWriteEntry>
): OwnerWorkspaceData {
  const next: OwnerWorkspaceData = {
    ...ws,
    advances: [...ws.advances],
    advanceAdjustments: [...ws.advanceAdjustments],
    feedOrders: [...ws.feedOrders],
    ledgerTransactions: [...ws.ledgerTransactions],
    salarySlips: [...ws.salarySlips],
    receipts: [...ws.receipts],
  };

  const upsert = <T,>(
    list: SyncedItem<T>[],
    w: SyncWriteEntry
  ): SyncedItem<T>[] => {
    const idx = list.findIndex((item) => item.meta.syncUuid === w.syncUuid);
    const meta = makeMeta(w.entityType, w.syncUuid, w.localRecordId, w.recordVersion, {
      deleted: Boolean(w.deleted),
      financialProtected: Boolean(w.financialProtected || (idx >= 0 && list[idx].meta.financialProtected)),
    });
    const entry = { meta, data: w.payload as unknown as T };
    if (idx >= 0) {
      const copy = [...list];
      copy[idx] = entry;
      return copy;
    }
    return [...list, entry];
  };

  for (const w of writes) {
    switch (w.entityType) {
      case 'ADVANCE':
        next.advances = upsert<CustomerAdvance>(next.advances, w);
        break;
      case 'ADVANCE_ADJUSTMENT':
        next.advanceAdjustments = upsert<AdvanceAdjustment>(next.advanceAdjustments, w);
        break;
      case 'FEED_ORDER':
        next.feedOrders = upsert<FeedOrder>(next.feedOrders, w);
        break;
      case 'LEDGER_TRANSACTION':
        next.ledgerTransactions = upsert<LedgerTransaction>(next.ledgerTransactions, w);
        break;
      case 'SALARY_SLIP':
        next.salarySlips = upsert<SalarySlip>(next.salarySlips, w);
        break;
      case 'RECEIPT':
        next.receipts = upsert<Receipt>(next.receipts, w);
        break;
      default:
        break;
    }
  }
  return next;
}

function makeDeps(now = 1_700_000_123_000): AtomicCommitDeps {
  let opSeq = 0;
  let audSeq = 0;
  return {
    serverTimestamp: () => 'SERVER_TS',
    sha256Hex: async (input) => `${input.length}`.padStart(64, '0').slice(-64),
    newOperationId: (entityType, localId, version) =>
      `OP_${entityType}_${localId}_v${version}_${++opSeq}`,
    newAuditUuid: () => `AUD_${++audSeq}`,
    sanitizeId: (raw) => raw.replace(/[^a-zA-Z0-9_-]/g, '_').slice(0, 120),
    actionDate: () => '2026-12-10',
    actionTime: () => '10:00:00',
    nowMillis: () => now,
  };
}

class InMemoryFirestore {
  records = new Map<string, Record<string, unknown>>();
  operations = new Map<string, Record<string, unknown>>();
  audits = new Map<string, Record<string, unknown>>();
  callLog: string[] = [];

  async runTransaction<T>(
    fn: (tx: AtomicTxAdapter) => Promise<T>,
    options?: { failOnWriteNumber?: number }
  ): Promise<T> {
    const stagedRecords = new Map<string, Record<string, unknown>>();
    const stagedOps = new Map<string, Record<string, unknown>>();
    const stagedAudits = new Map<string, Record<string, unknown>>();
    let writeCount = 0;

    const assertNotFailed = () => {
      writeCount += 1;
      if (options?.failOnWriteNumber && writeCount === options.failOnWriteNumber) {
        throw new Error(`Injected failure at write #${writeCount}`);
      }
    };

    const adapter: AtomicTxAdapter = {
      getSyncRecord: async (key) => {
        this.callLog.push(`GET:${key}`);
        const d = this.records.get(key);
        return { exists: Boolean(d), data: d ? { ...d } : null };
      },
      setSyncRecord: (key, data) => {
        this.callLog.push(`SET:${key}`);
        assertNotFailed();
        stagedRecords.set(key, { ...data });
      },
      updateSyncRecord: (key, data) => {
        this.callLog.push(`UPDATE:${key}`);
        assertNotFailed();
        const existing = this.records.get(key);
        if (!existing) throw new Error(`Missing record on update: ${key}`);
        stagedRecords.set(key, { ...existing, ...data });
      },
      setSyncOperation: (opId, data) => {
        this.callLog.push(`OP:${opId}`);
        assertNotFailed();
        stagedOps.set(opId, { ...data });
      },
      setAuditHistory: (audId, data) => {
        this.callLog.push(`AUDIT:${audId}`);
        assertNotFailed();
        stagedAudits.set(audId, { ...data });
      },
    };

    const result = await fn(adapter);
    // Commit staged writes only if fn succeeded completely.
    for (const [k, v] of stagedRecords) this.records.set(k, v);
    for (const [k, v] of stagedOps) this.operations.set(k, v);
    for (const [k, v] of stagedAudits) this.audits.set(k, v);
    return result;
  }
}

test('Advance deduction allocates FIFO, updates remainingAmount & status, and creates adjustment + ledger tx', () => {
  const customer = makeCustomer();
  const ws = emptyWorkspace();
  ws.customers = [customer];
  ws.collections = [makeCollection(1, customer, '2026-12-05', '1200.00')];
  ws.advances = [
    makeAdvance(1, customer, '2026-11-01', '500.00', '400.00', 'PARTIALLY_ADJUSTED'),
    makeAdvance(2, customer, '2026-11-10', '600.00', '600.00', 'ACTIVE'),
  ];

  const plan = buildTenDayBillPlan({
    data: ws,
    customer,
    startDate: '2026-12-01',
    endDate: '2026-12-10',
    advanceDeduction: 650,
    feedDeduction: 0,
    isManuallyEdited: true,
    actorName: 'Owner',
    nowMillis: 1_700_000_000_001,
    idFactory: deterministicIdFactory(),
  });

  const next = applyPlanToWorkspace(ws, plan.writes);

  const adv1 = next.advances.find((a) => a.data.advanceId === 1)!;
  const adv2 = next.advances.find((a) => a.data.advanceId === 2)!;
  assert.equal(adv1.data.remainingAmount, '0.00');
  assert.equal(adv1.data.status, 'FULLY_ADJUSTED');
  assert.equal(adv2.data.remainingAmount, '350.00');
  assert.equal(adv2.data.status, 'PARTIALLY_ADJUSTED');

  assert.equal(next.advanceAdjustments.length, 2);
  assert.deepEqual(
    next.advanceAdjustments.map((a) => ({
      advId: a.data.advanceId,
      amt: a.data.adjustmentAmount,
      kind: a.data.adjustmentKind,
    })),
    [
      { advId: 1, amt: '400.00', kind: 'BILL_ADJUSTMENT' },
      { advId: 2, amt: '250.00', kind: 'BILL_ADJUSTMENT' },
    ]
  );

  const advTx = next.ledgerTransactions.find(
    (t) => t.data.sourceType === SOURCE_TEN_DAY_BILL_ADVANCE
  );
  assert.ok(advTx);
  assert.equal(advTx.data.transactionType, 'ADVANCE_ADJUSTMENT');
  assert.equal(advTx.data.debitAmount, '650.00');
  assert.equal(advTx.data.status, 'POSTED');
  assert.equal(plan.salarySlip.netPayableText, '550.00');
});

test('Feed deduction updates pendingDueAmount & billDeductedAmount FIFO, excludes CASH orders, and logs ledger tx', () => {
  const customer = makeCustomer();
  const ws = emptyWorkspace();
  ws.customers = [customer];
  ws.collections = [makeCollection(1, customer, '2026-12-03', '1500.00')];
  ws.feedOrders = [
    makeFeedOrder(1, customer, '2026-11-05', '300.00', '300.00', 'CASH_PAID', 'COMPLETED'),
    makeFeedOrder(2, customer, '2026-11-06', '400.00', '400.00', 'CREDIT', 'DUE'),
    makeFeedOrder(3, customer, '2026-11-12', '500.00', '500.00', 'CREDIT', 'COMPLETED'),
  ];

  const preview = computeBillPreview(ws, customer, '2026-12-01', '2026-12-10');
  // CASH_PAID order #1 MUST be excluded from available feed balance.
  assert.equal(preview.pendingFeed, 900);

  const plan = buildTenDayBillPlan({
    data: ws,
    customer,
    startDate: '2026-12-01',
    endDate: '2026-12-10',
    advanceDeduction: 0,
    feedDeduction: 650,
    isManuallyEdited: true,
    actorName: 'Owner',
    idFactory: deterministicIdFactory(),
  });

  const next = applyPlanToWorkspace(ws, plan.writes);

  const ord1 = next.feedOrders.find((o) => o.data.orderId === 1)!;
  const ord2 = next.feedOrders.find((o) => o.data.orderId === 2)!;
  const ord3 = next.feedOrders.find((o) => o.data.orderId === 3)!;
  assert.equal(ord1.data.pendingDueAmount, '300.00');
  assert.equal(ord1.data.billDeductedAmount, '0.00');

  assert.equal(ord2.data.pendingDueAmount, '0.00');
  assert.equal(ord2.data.billDeductedAmount, '400.00');
  assert.equal(ord2.data.settlementMode, 'DEDUCT_FROM_BILL');
  assert.equal(ord2.data.status, 'PAID');

  assert.equal(ord3.data.pendingDueAmount, '250.00');
  assert.equal(ord3.data.billDeductedAmount, '250.00');
  assert.equal(ord3.data.settlementMode, 'DEDUCT_FROM_BILL');
  assert.equal(ord3.data.status, 'COMPLETED'); // Preserves Android COMPLETED status.

  const feedTx = next.ledgerTransactions.find(
    (t) => t.data.sourceType === SOURCE_TEN_DAY_BILL_FEED_ADJ
  );
  assert.ok(feedTx);
  assert.equal(feedTx.data.transactionType, 'ANIMAL_FEED_ADJUSTMENT');
  assert.equal(feedTx.data.debitAmount, '650.00');
  assert.deepEqual(parseFeedAllocations(feedTx.data.remarks), [
    { u: 'FORD_2', a: '400.00' },
    { u: 'FORD_3', a: '250.00' },
  ]);
  assert.equal(plan.salarySlip.netPayableText, '850.00');
});

test('Bill regeneration reverses prior advance & feed allocations before reapplying and preserves history', () => {
  const customer = makeCustomer();
  let ws = emptyWorkspace();
  ws.customers = [customer];
  ws.collections = [makeCollection(1, customer, '2026-12-04', '1000.00')];
  ws.advances = [makeAdvance(1, customer, '2026-11-01', '500.00', '500.00', 'ACTIVE')];
  ws.feedOrders = [makeFeedOrder(1, customer, '2026-11-02', '400.00', '400.00', 'CREDIT', 'DUE')];

  // v1: fully deplete advance (500) + feed (300) -> net 200
  const v1 = buildTenDayBillPlan({
    data: ws,
    customer,
    startDate: '2026-12-01',
    endDate: '2026-12-10',
    advanceDeduction: 500,
    feedDeduction: 300,
    isManuallyEdited: true,
    actorName: 'Owner',
    idFactory: deterministicIdFactory(),
  });
  ws = applyPlanToWorkspace(ws, v1.writes);

  assert.equal(ws.advances[0].data.remainingAmount, '0.00');
  assert.equal(ws.advances[0].data.status, 'FULLY_ADJUSTED');
  assert.equal(ws.feedOrders[0].data.billDeductedAmount, '300.00');
  assert.equal(ws.feedOrders[0].data.pendingDueAmount, '100.00');
  assert.equal(ws.receipts.length, 1);

  // Preview for regeneration MUST include reversible deductions so owner sees full 500/400 available.
  const regenPreview = computeBillPreview(ws, customer, '2026-12-01', '2026-12-10');
  assert.equal(regenPreview.pendingAdvance, 500);
  assert.equal(regenPreview.pendingFeed, 400);

  // v2: reduce advance to 200 and raise feed to 400 -> net 400
  const v2 = buildTenDayBillPlan({
    data: ws,
    customer,
    startDate: '2026-12-01',
    endDate: '2026-12-10',
    advanceDeduction: 200,
    feedDeduction: 400,
    isManuallyEdited: true,
    actorName: 'Owner',
    idFactory: deterministicIdFactory(),
  });
  ws = applyPlanToWorkspace(ws, v2.writes);

  assert.equal(ws.advances[0].data.remainingAmount, '300.00');
  assert.equal(ws.advances[0].data.status, 'PARTIALLY_ADJUSTED');
  assert.equal(ws.feedOrders[0].data.billDeductedAmount, '400.00');
  assert.equal(ws.feedOrders[0].data.pendingDueAmount, '0.00');
  assert.equal(ws.feedOrders[0].data.status, 'PAID');

  // Exactly 1 receipt (updated, not duplicated) and 1 salary slip (v2).
  assert.equal(ws.receipts.length, 1);
  assert.equal(ws.receipts[0].data.amountText, '400.00');
  assert.equal(ws.receipts[0].meta.recordVersion, 2);
  assert.equal(ws.salarySlips.length, 1);
  assert.equal(ws.salarySlips[0].meta.recordVersion, 2);
  assert.equal(ws.salarySlips[0].data.netPayableText, '400.00');

  // Old advance adjustment & old ledger tx are REVERSED (preserved, never deleted).
  const reversedAdjs = ws.advanceAdjustments.filter((a) => a.data.adjustmentKind === 'REVERSED');
  const activeAdjs = ws.advanceAdjustments.filter((a) => a.data.adjustmentKind === 'BILL_ADJUSTMENT');
  assert.equal(reversedAdjs.length, 1);
  assert.equal(activeAdjs.length, 1);
  assert.equal(activeAdjs[0].data.adjustmentAmount, '200.00');

  const reversedTxs = ws.ledgerTransactions.filter((t) => t.data.status === 'REVERSED');
  const postedTxs = ws.ledgerTransactions.filter((t) => t.data.status === 'POSTED');
  assert.equal(reversedTxs.length, 2);
  assert.equal(postedTxs.length, 2);
});

test('Repeated bill regeneration prevents duplicate advance and feed deductions', () => {
  const customer = makeCustomer();
  let ws = emptyWorkspace();
  ws.customers = [customer];
  ws.collections = [makeCollection(1, customer, '2026-12-02', '1000.00')];
  ws.advances = [makeAdvance(1, customer, '2026-11-01', '1000.00', '1000.00', 'ACTIVE')];
  ws.feedOrders = [makeFeedOrder(1, customer, '2026-11-02', '600.00', '600.00', 'CREDIT', 'DUE')];

  const makeId = deterministicIdFactory();
  for (let i = 0; i < 3; i += 1) {
    const plan = buildTenDayBillPlan({
      data: ws,
      customer,
      startDate: '2026-12-01',
      endDate: '2026-12-10',
      advanceDeduction: 400,
      feedDeduction: 250,
      isManuallyEdited: false,
      actorName: 'Owner',
      idFactory: makeId,
    });
    // Ensure no duplicate document keys inside a single atomic plan.
    const keys = plan.writes.map((w) => `${w.entityType}_${w.syncUuid}`);
    assert.equal(new Set(keys).size, keys.length);
    ws = applyPlanToWorkspace(ws, plan.writes);
  }

  assert.equal(ws.advances[0].data.remainingAmount, '600.00');
  assert.equal(ws.feedOrders[0].data.billDeductedAmount, '250.00');
  assert.equal(ws.feedOrders[0].data.pendingDueAmount, '350.00');

  const activeAdvSum = ws.advanceAdjustments
    .filter((a) => a.data.adjustmentKind !== 'REVERSED')
    .reduce((s, a) => s + Number(a.data.adjustmentAmount), 0);
  assert.equal(activeAdvSum, 400);

  const postedFeedSum = ws.ledgerTransactions
    .filter((t) => t.data.sourceType === SOURCE_TEN_DAY_BILL_FEED_ADJ && t.data.status === 'POSTED')
    .reduce((s, t) => s + Number(t.data.debitAmount), 0);
  assert.equal(postedFeedSum, 250);

  // Over-deduction beyond available balance MUST throw.
  assert.throws(() =>
    buildTenDayBillPlan({
      data: ws,
      customer,
      startDate: '2026-12-01',
      endDate: '2026-12-10',
      advanceDeduction: 1001,
      feedDeduction: 0,
      isManuallyEdited: true,
      actorName: 'Owner',
      idFactory: makeId,
    })
  );
  assert.throws(() =>
    buildTenDayBillPlan({
      data: ws,
      customer,
      startDate: '2026-12-01',
      endDate: '2026-12-10',
      advanceDeduction: 0,
      feedDeduction: 601,
      isManuallyEdited: true,
      actorName: 'Owner',
      idFactory: makeId,
    })
  );
});

test('Legacy unlinked pre-Phase-1 bill does not inflate available balances on regeneration', () => {
  const customer = makeCustomer();
  const ws = emptyWorkspace();
  ws.customers = [customer];
  ws.collections = [makeCollection(1, customer, '2026-12-05', '1000.00')];
  ws.advances = [makeAdvance(1, customer, '2026-11-01', '500.00', '300.00', 'PARTIALLY_ADJUSTED')];
  ws.feedOrders = [makeFeedOrder(1, customer, '2026-11-02', '400.00', '200.00', 'CREDIT', 'DUE')];
  ws.salarySlips = [
    {
      meta: makeMeta('SALARY_SLIP', 'SLIP_LEGACY', 1, 1),
      data: {
        salarySlipId: 1,
        customerId: 1,
        customerSyncUuid: customer.meta.syncUuid,
        customerCodeSnapshot: 'C001',
        slipNumber: 'BILL-C001-20261201',
        periodStartDate: '2026-12-01',
        periodEndDate: '2026-12-10',
        milkType: 'COW',
        totalEntries: 1,
        totalLiters: 25,
        avgFat: 4,
        avgSnf: 8.5,
        ratePerLiterText: '40.00',
        milkAmountText: '1000.00',
        openingBalanceText: '500.00',
        deductionsText: '200.00',
        advancesAdjustedText: '200.00',
        netPayableText: '600.00',
        closingDueText: '100.00',
        recordVersion: 1,
        syncUuid: 'SLIP_LEGACY',
        updatedAt: 1_700_000_000_000,
      },
    },
  ];

  const preview = computeBillPreview(ws, customer, '2026-12-01', '2026-12-10');
  assert.equal(preview.reversibleAdvancePaise, 0);
  assert.equal(preview.reversibleFeedPaise, 0);
  assert.equal(preview.pendingAdvance, 300);
  assert.equal(preview.pendingFeed, 200);
});

test('Rate chart version allocation is collision-safe and independent for COW and BUFFALO', () => {
  const existingCharts: SyncedItem<RateChart>[] = [
    makeRateChart(1, 'COW', 1),
    makeRateChart(2, 'COW', 2, { status: 'INACTIVE' }, true), // soft-deleted Android chart still occupies v2
    makeRateChart(3, 'BUFFALO', 1),
  ];

  assert.equal(computeNextChartVersion(existingCharts, 'COW'), 3);
  assert.equal(computeNextChartVersion(existingCharts, 'BUFFALO'), 2);
  assert.equal(hasChartVersionCollision(existingCharts, 'COW', 1), true);
  assert.equal(hasChartVersionCollision(existingCharts, 'COW', 2), true);
  assert.equal(hasChartVersionCollision(existingCharts, 'COW', 3), false);
  assert.equal(hasChartVersionCollision(existingCharts, 'BUFFALO', 1), true);
  assert.equal(hasChartVersionCollision(existingCharts, 'BUFFALO', 2), false);
  assert.equal(computeNextChartVersion([], 'COW'), 1);
  assert.equal(computeNextChartVersion([], 'BUFFALO'), 1);
});

test('executeAtomicSyncPlan enforces read-before-write, detects conflicts, and rolls back on failure', async () => {
  const customer = makeCustomer();
  const ws = emptyWorkspace();
  ws.customers = [customer];
  ws.collections = [makeCollection(1, customer, '2026-12-05', '1000.00')];
  ws.advances = [makeAdvance(1, customer, '2026-11-01', '500.00', '500.00', 'ACTIVE')];
  ws.feedOrders = [makeFeedOrder(1, customer, '2026-11-02', '300.00', '300.00', 'CREDIT', 'DUE')];

  const db = new InMemoryFirestore();
  // Seed server state matching workspace.
  db.records.set('ADVANCE_ADV_1', {
    recordKey: 'ADVANCE_ADV_1',
    entityType: 'ADVANCE',
    recordVersion: 1,
    financialProtected: true,
  });
  db.records.set('FEED_ORDER_FORD_1', {
    recordKey: 'FEED_ORDER_FORD_1',
    entityType: 'FEED_ORDER',
    recordVersion: 1,
    financialProtected: true,
  });

  const ctx = { tenantDairyId: 'DAIRY_1', ownerUid: 'OWNER_1', actorName: 'Owner' };
  const plan = buildTenDayBillPlan({
    data: ws,
    customer,
    startDate: '2026-12-01',
    endDate: '2026-12-10',
    advanceDeduction: 300,
    feedDeduction: 200,
    isManuallyEdited: true,
    actorName: 'Owner',
    idFactory: deterministicIdFactory(),
  });

  // 1) Inject failure mid-transaction -> ZERO records/ops/audits may commit.
  await assert.rejects(
    () =>
      db.runTransaction(
        (tx) => executeAtomicSyncPlan(tx, ctx, plan.writes, plan.audit, makeDeps()),
        { failOnWriteNumber: 3 }
      ),
    /Injected failure at write #3/
  );
  assert.equal(db.records.get('ADVANCE_ADV_1')?.recordVersion, 1);
  assert.equal(db.records.get('FEED_ORDER_FORD_1')?.recordVersion, 1);
  assert.equal(db.operations.size, 0);
  assert.equal(db.audits.size, 0);

  // 2) Simulate Android updating ADVANCE_ADV_1 to v2 concurrently -> conflict aborts atomically.
  db.records.set('ADVANCE_ADV_1', {
    recordKey: 'ADVANCE_ADV_1',
    entityType: 'ADVANCE',
    recordVersion: 2,
    financialProtected: true,
  });
  await assert.rejects(
    () =>
      db.runTransaction((tx) =>
        executeAtomicSyncPlan(tx, ctx, plan.writes, plan.audit, makeDeps())
      ),
    /CONFLICT: ADVANCE/
  );
  assert.equal(db.operations.size, 0);
  assert.equal(db.audits.size, 0);

  // 3) Reset ADVANCE_ADV_1 to v1 -> succeeds atomically and executes ALL GETs before ANY write.
  db.records.set('ADVANCE_ADV_1', {
    recordKey: 'ADVANCE_ADV_1',
    entityType: 'ADVANCE',
    recordVersion: 1,
    financialProtected: true,
  });
  db.callLog = [];
  const committed = await db.runTransaction((tx) =>
    executeAtomicSyncPlan(tx, ctx, plan.writes, plan.audit, makeDeps())
  );
  assert.equal(committed.length, plan.writes.length);
  const lastGetIdx = db.callLog.reduce(
    (max, entry, idx) => (entry.startsWith('GET:') ? idx : max),
    -1
  );
  const firstWriteIdx = db.callLog.findIndex((entry) => !entry.startsWith('GET:'));
  assert.ok(lastGetIdx < firstWriteIdx, 'All transaction reads must happen before any writes');
  assert.equal(db.records.get('ADVANCE_ADV_1')?.recordVersion, 2);
  assert.equal(db.records.get('FEED_ORDER_FORD_1')?.recordVersion, 2);
  assert.equal(db.operations.size, plan.writes.length);
  assert.equal(db.audits.size, 1);

  // 4) Strict firestore.rules allowed keys check on UPDATE & CREATE.
  const advPayload = db.records.get('ADVANCE_ADV_1')!;
  assert.equal(advPayload.financialProtected, true);
  assert.equal(
    db.records.get('SALARY_SLIP_' + plan.salarySlip.syncUuid)?.financialProtected,
    true
  );

  // 5) Create collision aborts atomically.
  await assert.rejects(
    () =>
      db.runTransaction((tx) =>
        executeAtomicSyncPlan(
          tx,
          ctx,
          [
            {
              entityType: 'SALARY_SLIP',
              localRecordId: plan.salarySlip.salarySlipId,
              syncUuid: plan.salarySlip.syncUuid,
              operationType: 'CREATE',
              payload: plan.salarySlip as unknown as Record<string, unknown>,
              recordVersion: 1,
            },
          ],
          undefined,
          makeDeps()
        )
      ),
    /already exists on the server/
  );
});

import test from 'node:test';
import assert from 'node:assert/strict';

import type {
  Customer,
  DairyExpense,
  DairyIncome,
  LedgerTransaction,
  MilkCollection,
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
  buildReverseLedgerEntryPlan,
  computeAdjustedRatePaise,
  computeLedgerTotalsPaise,
  computeMilkSalesFinanceTotalsPaise,
} from '../src/lib/financeIntegrityEngine.ts';
import { formatPaise } from '../src/lib/billEngine.ts';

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

function makeDeps() {
  let seq = 0;
  return {
    serverTimestamp: () => 'SERVER_TS',
    sha256Hex: async (s: string) => `sha_${s.length}`,
    newOperationId: (entityType: string, id: number, ver: number) => `OP_${entityType}_${id}_${ver}_${++seq}`,
    newAuditUuid: () => `AUD_${++seq}`,
    sanitizeId: (raw: string) => raw.replace(/[^A-Za-z0-9_-]/g, '_'),
    actionDate: () => '2026-12-29',
    actionTime: () => '10:30:00',
    nowMillis: () => 1_700_000_555_000,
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
    stagedSync,
    stagedOps,
    stagedAudits,
    totalStaged: () => stagedSync.size + stagedOps.size + stagedAudits.size,
  };
}

function makeCustomer(): SyncedItem<Customer> {
  return {
    meta: makeMeta('CUSTOMER', 'CUST-1', 10, 1),
    data: {
      customerId: 10,
      customerCode: 'C010',
      customerName: 'Ramesh Patil',
      mobileNumber: '9876543210',
      milkType: 'COW',
      status: 'ACTIVE',
      isDeleted: false,
      recordVersion: 1,
      syncUuid: 'CUST-1',
      updatedAt: 1_700_000_000_000,
    },
  };
}

function makeRateChart(
  rateChartId: number,
  syncUuid: string,
  chartName: string,
  milkType: 'COW' | 'BUFFALO',
  chartVersion: number,
  effectiveFrom: string = '2026-12-01',
  extra?: Partial<RateChart>,
  metaExtra?: Partial<SyncRecordMeta>
): SyncedItem<RateChart> {
  return {
    meta: makeMeta('RATE_CHART', syncUuid, rateChartId, 1, metaExtra),
    data: {
      rateChartId,
      chartName,
      milkType,
      effectiveFrom,
      effectiveTo: null,
      chartVersion,
      status: 'ACTIVE',
      remarks: null,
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
  recordVersion: number = 1
): SyncedItem<RateEntry> {
  return {
    meta: makeMeta('RATE_ENTRY', syncUuid, rateEntryId, recordVersion),
    data: {
      rateEntryId,
      rateChartId: chart.data.rateChartId,
      rateChartSyncUuid: chart.meta.syncUuid,
      milkType: chart.data.milkType,
      entryMode: 'RANGE',
      fatValue: null,
      snfValue: null,
      fatMin: 3.5,
      fatMax: 4.5,
      snfMin: 8.2,
      snfMax: 9.0,
      ratePerLiter,
      effectiveFrom: chart.data.effectiveFrom,
      status: 'ACTIVE',
      recordVersion,
      syncUuid,
      updatedAt: 1_700_000_000_000,
    },
  };
}

test('Phase 7.1: atomic ledger save and reverse include audit_history and financialProtected in one transaction', async () => {
  const customer = makeCustomer();
  const plan = buildCreateLedgerEntryPlan({
    customer,
    allCustomers: [customer],
    existingTransactions: [],
    transactionDate: '2026-12-29',
    paymentType: 'REGULAR',
    paymentMode: 'UPI',
    direction: 'DEBIT',
    amountRaw: '1250.35',
    description: 'Bill payment',
    referenceNumber: 'UTR-9001',
    syncUuid: 'LED-100',
    nowMillis: 1_700_000_555_000,
    numericIdFactory: () => 999111222,
  });

  const tx = createInMemoryTx();
  const [meta] = await executeAtomicSyncPlan(
    tx.adapter,
    { tenantDairyId: 'dairy_1', ownerUid: 'owner_1', actorName: 'Owner Web' },
    plan.writes,
    plan.audit,
    makeDeps()
  );

  assert.equal(meta.financialProtected, true);
  assert.equal(meta.recordVersion, 1);
  assert.equal(tx.stagedSync.size, 1);
  assert.equal(tx.stagedOps.size, 1);
  assert.equal(tx.stagedAudits.size, 1);
  assert.equal(plan.ledgerEntry.debitAmount, '1250.35');
  assert.equal(plan.ledgerEntry.creditAmount, '0.00');

  // Reversal preserves amounts and stages REVERSE_OR_CORRECT + audit atomically
  const existingItem: SyncedItem<LedgerTransaction> = { meta, data: plan.ledgerEntry };
  const revPlan = buildReverseLedgerEntryPlan(existingItem, 1_700_000_600_000);
  const revTx = createInMemoryTx({
    [meta.recordKey]: { recordVersion: 1, financialProtected: true },
  });
  const [revMeta] = await executeAtomicSyncPlan(
    revTx.adapter,
    { tenantDairyId: 'dairy_1', ownerUid: 'owner_1', actorName: 'Owner Web' },
    revPlan.writes,
    revPlan.audit,
    makeDeps()
  );
  assert.equal(revMeta.recordVersion, 2);
  assert.equal(revMeta.financialProtected, true);
  assert.equal(revPlan.reversedEntry.debitAmount, '1250.35');
  assert.equal(revPlan.reversedEntry.status, 'REVERSED');
  assert.equal(revTx.stagedSync.size, 1);
  assert.equal(revTx.stagedAudits.size, 1);
});

test('Phase 7.2: atomic income and expense saves include audit_history and financialProtected', async () => {
  const incPlan = buildCreateIncomePlan({
    existingIncomes: [],
    incomeTitle: 'Evening Bulk Milk Sale',
    incomeCategory: 'MILK_SALES',
    amountRaw: '3450.75',
    incomeDate: '2026-12-29',
    paymentMode: 'BANK',
    receivedFrom: 'City Dairy',
    actorName: 'Owner Web',
    syncUuid: 'INC-1',
    incomeNumber: 'INC-W001',
    numericIdFactory: () => 500001,
  });

  const incTx = createInMemoryTx();
  const [incMeta] = await executeAtomicSyncPlan(
    incTx.adapter,
    { tenantDairyId: 'dairy_1', ownerUid: 'owner_1', actorName: 'Owner Web' },
    incPlan.writes,
    incPlan.audit,
    makeDeps()
  );
  assert.equal(incMeta.financialProtected, true);
  assert.equal(incTx.stagedSync.size, 1);
  assert.equal(incTx.stagedOps.size, 1);
  assert.equal(incTx.stagedAudits.size, 1);
  assert.equal(incPlan.income.amount, '3450.75');

  const expPlan = buildCreateExpensePlan({
    existingExpenses: [],
    title: 'Operator Salary',
    category: 'SALARY',
    amountRaw: '12000.50',
    expenseDate: '2026-12-29',
    paymentMode: 'CASH',
    paidTo: 'Suresh',
    actorName: 'Owner Web',
    syncUuid: 'EXP-1',
    expenseNumber: 'EXP-W001',
    numericIdFactory: () => 600001,
  });

  const expTx = createInMemoryTx();
  const [expMeta] = await executeAtomicSyncPlan(
    expTx.adapter,
    { tenantDairyId: 'dairy_1', ownerUid: 'owner_1', actorName: 'Owner Web' },
    expPlan.writes,
    expPlan.audit,
    makeDeps()
  );
  assert.equal(expMeta.financialProtected, true);
  assert.equal(expTx.stagedSync.size, 1);
  assert.equal(expTx.stagedOps.size, 1);
  assert.equal(expTx.stagedAudits.size, 1);
  assert.equal(expPlan.expense.amount, '12000.50');
});

test('Phase 7.3: duplicate submission prevention for ledger, income, and expense', () => {
  const customer = makeCustomer();
  const existingLed: SyncedItem<LedgerTransaction> = {
    meta: makeMeta('LEDGER_TRANSACTION', 'LED-DUP', 111, 1, { financialProtected: true }),
    data: {
      transactionId: 111,
      customerId: customer.data.customerId,
      customerSyncUuid: customer.meta.syncUuid,
      customerCodeSnapshot: customer.data.customerCode,
      transactionDate: '2026-12-29',
      transactionType: 'PAYMENT',
      creditAmount: '0.00',
      debitAmount: '500.00',
      description: 'Paid cash',
      referenceNumber: 'UTR-123',
      paymentMode: 'UPI',
      paymentType: 'REGULAR',
      status: 'ACTIVE',
      recordVersion: 1,
      syncUuid: 'LED-DUP',
      updatedAt: 1_700_000_000_000,
    },
  };

  assert.throws(
    () =>
      buildCreateLedgerEntryPlan({
        customer,
        allCustomers: [customer],
        existingTransactions: [existingLed],
        transactionDate: '2026-12-29',
        paymentType: 'REGULAR',
        paymentMode: 'UPI',
        direction: 'DEBIT',
        amountRaw: 500,
        syncUuid: 'LED-DUP',
      }),
    /Duplicate ledger transaction/
  );
  assert.throws(
    () =>
      buildCreateLedgerEntryPlan({
        customer,
        allCustomers: [customer],
        existingTransactions: [existingLed],
        transactionDate: '2026-12-29',
        paymentType: 'REGULAR',
        paymentMode: 'UPI',
        direction: 'DEBIT',
        amountRaw: 500,
        referenceNumber: 'utr-123',
      }),
    /Duplicate ledger reference/
  );

  const existingInc: SyncedItem<DairyIncome> = {
    meta: makeMeta('DAIRY_INCOME', 'INC-DUP', 222, 1, { financialProtected: true }),
    data: {
      incomeId: 222,
      incomeNumber: 'INC-W100',
      incomeTitle: 'Morning Milk Sale',
      incomeCategory: 'MILK_SALES',
      amount: '1000.00',
      incomeDate: '2026-12-29',
      paymentMode: 'CASH',
      receivedFrom: 'Buyer A',
      description: null,
      transactionStatus: 'COMPLETED',
      isDeleted: false,
      createdBy: 'Owner',
      updatedBy: 'Owner',
      recordVersion: 1,
      syncUuid: 'INC-DUP',
      updatedAt: 1_700_000_000_000,
    },
  };
  assert.throws(
    () =>
      buildCreateIncomePlan({
        existingIncomes: [existingInc],
        incomeTitle: 'morning milk sale',
        incomeCategory: 'MILK_SALES',
        amountRaw: '1000.00',
        incomeDate: '2026-12-29',
        paymentMode: 'CASH',
        receivedFrom: 'buyer a',
        actorName: 'Owner',
      }),
    /Duplicate income entry/
  );

  const existingExp: SyncedItem<DairyExpense> = {
    meta: makeMeta('DAIRY_EXPENSE', 'EXP-DUP', 333, 1, { financialProtected: true }),
    data: {
      expenseId: 333,
      expenseNumber: 'EXP-W100',
      expenseDate: '2026-12-29',
      category: 'ELECTRICITY',
      title: 'MSEB Bill',
      amount: '2500.00',
      paymentMode: 'UPI',
      paidTo: 'MSEB',
      remarks: null,
      paymentStatus: 'PAID',
      isDeleted: false,
      createdBy: 'Owner',
      updatedBy: 'Owner',
      recordVersion: 1,
      syncUuid: 'EXP-DUP',
      updatedAt: 1_700_000_000_000,
    },
  };
  assert.throws(
    () =>
      buildCreateExpensePlan({
        existingExpenses: [existingExp],
        title: 'mseb bill',
        category: 'ELECTRICITY',
        amountRaw: '2500',
        expenseDate: '2026-12-29',
        paymentMode: 'UPI',
        paidTo: 'mseb',
        actorName: 'Owner',
      }),
    /Duplicate expense entry/
  );
});

test('Phase 7.4: bulk rate adjustment succeeds atomically across multiple selected charts and preserves dates/versions', async () => {
  const cowChart = makeRateChart(101, 'RC-COW', 'Cow Standard', 'COW', 3, '2026-12-01');
  const bufChart = makeRateChart(102, 'RC-BUF', 'Buffalo Standard', 'BUFFALO', 2, '2026-11-15');
  const e1 = makeRateEntry(1, 'RE-1', cowChart, '40.00', 2);
  const e2 = makeRateEntry(2, 'RE-2', bufChart, '60.00', 4);

  const plan = buildBulkRateAdjustmentPlan({
    selectedCharts: [cowChart, bufChart],
    allEntries: [e1, e2],
    mode: 'PERCENT',
    delta: 5,
    nowMillis: 1_700_000_555_000,
  });

  assert.equal(plan.updatedCount, 2);
  assert.equal(plan.writes.length, 2);
  assert.equal((plan.writes[0].payload as unknown as RateEntry).ratePerLiter, '42.00');
  assert.equal((plan.writes[0].payload as unknown as RateEntry).effectiveFrom, '2026-12-01');
  assert.equal(plan.writes[0].recordVersion, 3);
  assert.equal((plan.writes[1].payload as unknown as RateEntry).ratePerLiter, '63.00');
  assert.equal((plan.writes[1].payload as unknown as RateEntry).effectiveFrom, '2026-11-15');
  assert.equal(plan.writes[1].recordVersion, 5);

  const tx = createInMemoryTx({
    [e1.meta.recordKey]: { recordVersion: 2 },
    [e2.meta.recordKey]: { recordVersion: 4 },
  });
  await executeAtomicSyncPlan(
    tx.adapter,
    { tenantDairyId: 'dairy_1', ownerUid: 'owner_1', actorName: 'Owner Web' },
    plan.writes,
    plan.audit,
    makeDeps()
  );
  assert.equal(tx.stagedSync.size, 2);
  assert.equal(tx.stagedOps.size, 2);
  assert.equal(tx.stagedAudits.size, 1);
});

test('Phase 7.5: bulk rate adjustment fails atomically with zero partial updates on invalid rate or deleted chart', () => {
  const cowChart = makeRateChart(101, 'RC-COW', 'Cow Standard', 'COW', 1, '2026-12-01');
  const e1 = makeRateEntry(1, 'RE-1', cowChart, '40.00');
  const e2 = makeRateEntry(2, 'RE-2', cowChart, '2.00');

  // Flat -2.00 would push e2 to 0.00 -> ENTIRE batch must abort, not skip e2!
  assert.throws(
    () =>
      buildBulkRateAdjustmentPlan({
        selectedCharts: [cowChart],
        allEntries: [e1, e2],
        mode: 'FLAT',
        delta: -2.0,
      }),
    /non-positive rate/
  );

  // Deleted chart rejected before staging
  const deletedChart = makeRateChart(
    103,
    'RC-DEL',
    'Old Chart',
    'COW',
    1,
    '2026-10-01',
    { isDeleted: true },
    { deleted: true }
  );
  assert.throws(
    () =>
      buildBulkRateAdjustmentPlan({
        selectedCharts: [cowChart, deletedChart],
        allEntries: [e1],
        mode: 'FLAT',
        delta: 1,
      }),
    /deleted rate chart/
  );
});

test('Phase 7.6: optimistic concurrency conflict rolls back entire bulk rate adjustment with zero writes', async () => {
  const cowChart = makeRateChart(101, 'RC-COW', 'Cow Standard', 'COW', 1);
  const e1 = makeRateEntry(1, 'RE-1', cowChart, '40.00', 2);
  const e2 = makeRateEntry(2, 'RE-2', cowChart, '45.00', 2);

  const plan = buildBulkRateAdjustmentPlan({
    selectedCharts: [cowChart],
    allEntries: [e1, e2],
    mode: 'FLAT',
    delta: 1.5,
  });

  // e1 matches v2, e2 was updated on Android to v3 -> ENTIRE atomic transaction must abort!
  const tx = createInMemoryTx({
    [e1.meta.recordKey]: { recordVersion: 2 },
    [e2.meta.recordKey]: { recordVersion: 3 },
  });
  await assert.rejects(
    () =>
      executeAtomicSyncPlan(
        tx.adapter,
        { tenantDairyId: 'dairy_1', ownerUid: 'owner_1', actorName: 'Owner Web' },
        plan.writes,
        plan.audit,
        makeDeps()
      ),
    /CONFLICT: RATE_ENTRY \(RE-2\) was updated on another device/
  );
  assert.equal(tx.totalStaged(), 0);
});

test('Phase 7.7: collision-safe RateChart IDs prevent concurrent collisions and reject exhausted duplicate IDs', () => {
  const existing = [
    makeRateChart(1, 'RC-ANDROID-1', 'Android Cow v1', 'COW', 1),
    makeRateChart(2, 'RC-ANDROID-2', 'Android Buffalo v1', 'BUFFALO', 1),
  ];

  // Simulate 50 concurrent chart creations at the EXACT same millisecond
  const allocated = new Set<number>();
  let entropy = 1000;
  for (let i = 0; i < 50; i += 1) {
    const id = allocateCollisionSafeRateChartId(
      existing,
      1_700_000_999_000,
      () => ++entropy
    );
    assert.equal(Number.isSafeInteger(id), true);
    assert.ok(id > 2); // Not sequential maxChartId + 1
    assert.equal(allocated.has(id), false);
    allocated.add(id);
  }

  // Simulate forced duplicate ID collision across all retry attempts -> MUST throw
  const fixedNow = 1_700_000_999_000;
  const fixedId = allocateCollisionSafeRateChartId([], fixedNow, () => 42);
  const collidingChart = makeRateChart(fixedId, 'RC-COL', 'Existing', 'COW', 1);
  assert.throws(
    () => allocateCollisionSafeRateChartId([collidingChart], fixedNow, () => 42, 4),
    /duplicate ID collision/i
  );
});

test('Phase 7.8: integer-paise financial calculations eliminate floating-point rounding drift', () => {
  // Classic IEEE-754 traps: 0.1 + 0.2 = 0.30000000000000004, 19.99 * 1.15, etc.
  const txns: SyncedItem<LedgerTransaction>[] = [
    {
      meta: makeMeta('LEDGER_TRANSACTION', 'L1', 1, 1),
      data: {
        transactionId: 1,
        customerId: 1,
        customerCodeSnapshot: 'C001',
        transactionDate: '2026-12-01',
        transactionType: 'MILK_CREDIT',
        creditAmount: '0.10',
        debitAmount: '0.00',
        description: 'a',
        paymentMode: 'CASH',
        paymentType: 'REGULAR',
        status: 'ACTIVE',
        recordVersion: 1,
        syncUuid: 'L1',
        updatedAt: 1,
      },
    },
    {
      meta: makeMeta('LEDGER_TRANSACTION', 'L2', 2, 1),
      data: {
        transactionId: 2,
        customerId: 1,
        customerCodeSnapshot: 'C001',
        transactionDate: '2026-12-02',
        transactionType: 'MILK_CREDIT',
        creditAmount: '0.20',
        debitAmount: '0.05',
        description: 'b',
        paymentMode: 'CASH',
        paymentType: 'REGULAR',
        status: 'ACTIVE',
        recordVersion: 1,
        syncUuid: 'L2',
        updatedAt: 2,
      },
    },
    {
      meta: makeMeta('LEDGER_TRANSACTION', 'L3', 3, 1),
      data: {
        transactionId: 3,
        customerId: 1,
        customerCodeSnapshot: 'C001',
        transactionDate: '2026-12-03',
        transactionType: 'MILK_CREDIT',
        creditAmount: '999.99',
        debitAmount: '0.00',
        description: 'reversed must be excluded',
        paymentMode: 'CASH',
        paymentType: 'REGULAR',
        status: 'REVERSED',
        recordVersion: 2,
        syncUuid: 'L3',
        updatedAt: 3,
      },
    },
  ];
  const ledTotals = computeLedgerTotalsPaise(txns);
  assert.equal(ledTotals.totalCreditPaise, 30);
  assert.equal(ledTotals.totalDebitPaise, 5);
  assert.equal(ledTotals.netPaise, 25);
  assert.equal(formatPaise(ledTotals.netPaise), '0.25');

  const incomes: SyncedItem<DairyIncome>[] = [
    {
      meta: makeMeta('DAIRY_INCOME', 'I1', 1, 1),
      data: {
        incomeId: 1,
        incomeNumber: 'INC-1',
        incomeTitle: 'Milk',
        incomeCategory: 'MILK_SALES',
        amount: '19.99',
        incomeDate: '2026-12-01',
        paymentMode: 'CASH',
        transactionStatus: 'COMPLETED',
        isDeleted: false,
        createdBy: 'o',
        updatedBy: 'o',
        recordVersion: 1,
        syncUuid: 'I1',
        updatedAt: 1,
      },
    },
    {
      meta: makeMeta('DAIRY_INCOME', 'I2', 2, 1),
      data: {
        incomeId: 2,
        incomeNumber: 'INC-2',
        incomeTitle: 'Ghee',
        incomeCategory: 'BY_PRODUCT',
        amount: '0.01',
        incomeDate: '2026-12-01',
        paymentMode: 'CASH',
        transactionStatus: 'COMPLETED',
        isDeleted: false,
        createdBy: 'o',
        updatedBy: 'o',
        recordVersion: 1,
        syncUuid: 'I2',
        updatedAt: 1,
      },
    },
  ];
  const expenses: SyncedItem<DairyExpense>[] = [
    {
      meta: makeMeta('DAIRY_EXPENSE', 'E1', 1, 1),
      data: {
        expenseId: 1,
        expenseNumber: 'EXP-1',
        expenseDate: '2026-12-01',
        category: 'OTHER',
        title: 'Supplies',
        amount: '0.10',
        paymentMode: 'CASH',
        paymentStatus: 'PAID',
        isDeleted: false,
        createdBy: 'o',
        updatedBy: 'o',
        recordVersion: 1,
        syncUuid: 'E1',
        updatedAt: 1,
      },
    },
  ];
  const collections: SyncedItem<MilkCollection>[] = [
    {
      meta: makeMeta('MILK_COLLECTION', 'M1', 1, 1),
      data: {
        collectionId: 1,
        customerId: 1,
        collectionDate: '2026-12-01',
        session: 'MORNING',
        milkType: 'COW',
        liters: 1,
        fat: 4,
        snf: 8.5,
        ratePerLiter: 0.2,
        totalAmount: '0.20',
        rateChartId: 1,
        rateStatus: 'CALCULATED',
        isDeleted: false,
        isReversed: false,
        recordVersion: 1,
        syncUuid: 'M1',
        modifiedAt: 1,
      },
    },
  ];
  const fin = computeMilkSalesFinanceTotalsPaise(incomes, expenses, collections);
  assert.equal(fin.totalMilkSalesPaise, 1999);
  assert.equal(fin.totalIncomePaise, 2000);
  assert.equal(fin.totalExpensePlusMilkCostPaise, 30);
  assert.equal(fin.netPaise, 1970);
  assert.equal(fin.netFormatted, '19.70');

  // Rate adjustments in exact integer paise
  assert.equal(computeAdjustedRatePaise('0.10', 'FLAT', 0.2), 30);
  assert.equal(computeAdjustedRatePaise('19.99', 'PERCENT', 15), 2299); // 1999 * 1.15 = 2298.85 -> 2299 paise
  assert.equal(computeAdjustedRatePaise('40.00', 'PERCENT', -2.5), 3900);
});

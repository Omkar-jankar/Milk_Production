import test from 'node:test';
import assert from 'node:assert/strict';

import type {
  AdvanceAdjustment,
  Customer,
  CustomerAdvance,
  DairyExpense,
  DairyIncome,
  FeedOrder,
  FeedProduct,
  FeedPurchase,
  LedgerTransaction,
  MilkCollection,
  OwnerWorkspaceData,
  RateChart,
  RateEntry,
  SalarySlip,
  SyncedItem,
  SyncRecordMeta,
} from '../src/types.ts';
import {
  buildTenDayBillPlan,
  computeBillPreview,
  computeMilkAmountPaise,
  computePercentageFormatted,
  computeWeightedRatePaise,
  formatMilliLiters,
  formatPaise,
  roundDivideHalfUp,
  toMilliUnits,
  toPaise,
} from '../src/lib/billEngine.ts';
import { resolveMilkRate } from '../src/lib/rateEngine.ts';
import { buildFeedPaymentPlan, buildFeedPurchasePlan, buildFeedSalePlan } from '../src/lib/feedEngine.ts';
import { buildAdjustAdvancePlan, buildCreateAdvancePlan } from '../src/lib/advanceEngine.ts';
import {
  computeLedgerTotalsPaise,
  computeMilkSalesFinanceTotalsPaise,
} from '../src/lib/financeIntegrityEngine.ts';
import {
  buildReportCsvContent,
  computeDashboardMetricsPaise,
  computeReport,
  deduplicateSyncedItems,
  escapeCsvCellStrict,
  formatCompletenessStatusText,
  formatInrFromPaise,
} from '../src/lib/reportEngine.ts';
import {
  evaluateFinancialCompleteness,
  FIRESTORE_QUERY_LIMITS,
  mergePaginatedItems,
} from '../src/lib/quotaPolicy.ts';

function meta(
  entityType: SyncRecordMeta['entityType'],
  syncUuid: string,
  localRecordId: number,
  recordVersion: number = 1,
  deleted: boolean = false
): SyncRecordMeta {
  return {
    recordKey: `${entityType}_${syncUuid}`,
    entityType,
    localRecordId,
    syncUuid,
    recordVersion,
    deleted,
    financialProtected: true,
    checksumSha256: 'a'.repeat(64),
    lastOperationId: `OP_${syncUuid}_v${recordVersion}`,
    updatedAtMillis: 1_700_000_000_000 + localRecordId,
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
    recycleBin: [],
    auditHistory: [],
    devices: [],
    sessions: [],
    customerPortalSummaries: [],
    lastSyncedAt: 1_700_000_000_000,
    totalCloudDocs: 0,
  };
}

function makeCustomer(id: number, code: string, name: string, milkType: 'COW' | 'BUFFALO' | 'BOTH' = 'BOTH'): SyncedItem<Customer> {
  return {
    meta: meta('CUSTOMER', `CUST-${id}`, id),
    data: {
      customerId: id,
      customerCode: code,
      customerName: name,
      mobileNumber: '9999999999',
      milkType,
      status: 'ACTIVE',
      isDeleted: false,
      recordVersion: 1,
      syncUuid: `CUST-${id}`,
      updatedAt: 1_700_000_000_000,
    },
  };
}

function makeCollection(
  id: number,
  customer: SyncedItem<Customer>,
  date: string,
  milkType: 'COW' | 'BUFFALO',
  session: 'MORNING' | 'EVENING',
  liters: number,
  fat: number,
  snf: number,
  ratePerLiter: string,
  totalAmount: string,
  extra?: Partial<MilkCollection>,
  deleted: boolean = false
): SyncedItem<MilkCollection> {
  return {
    meta: meta('MILK_COLLECTION', `MC-${id}`, id, 1, deleted),
    data: {
      collectionId: id,
      customerId: customer.data.customerId,
      customerSyncUuid: customer.meta.syncUuid,
      customerCodeSnapshot: customer.data.customerCode,
      customerNameSnapshot: customer.data.customerName,
      mobileNumberSnapshot: customer.data.mobileNumber,
      collectionDate: date,
      session,
      milkType,
      liters,
      fat,
      snf,
      ratePerLiter,
      totalAmount,
      rateStatus: 'CALCULATED',
      rateSourceId: 1,
      calculationVersion: 1,
      isDeleted: false,
      isReversed: false,
      recordVersion: 1,
      syncUuid: `MC-${id}`,
      modifiedAt: 1_700_000_000_000 + id,
      ...extra,
    },
  };
}

function buildReconciledFixture(): OwnerWorkspaceData {
  const data = emptyWorkspace();
  const c1 = makeCustomer(1, 'C001', 'राम पाटील', 'BOTH');
  const c2 = makeCustomer(2, 'C002', 'Sita Deshmukh', 'COW');
  data.customers = [c1, c2];

  // Collections spanning prior month (before Dec) and current month (Dec 2026)
  data.collections = [
    makeCollection(1, c1, '2026-11-28', 'COW', 'MORNING', 10.25, 4.0, 8.5, '38.00', '389.50'),
    makeCollection(2, c1, '2026-12-01', 'COW', 'MORNING', 10.50, 4.2, 8.6, '40.00', '420.00'),
    makeCollection(3, c1, '2026-12-01', 'BUFFALO', 'EVENING', 5.25, 6.8, 9.0, '60.10', '315.53'),
    makeCollection(4, c2, '2026-12-02', 'COW', 'MORNING', 8.00, 3.8, 8.3, '36.50', '292.00'),
    // Reversed & deleted entries must be excluded
    makeCollection(5, c2, '2026-12-02', 'COW', 'EVENING', 10.00, 4.0, 8.5, '40.00', '400.00', { isReversed: true }),
    makeCollection(6, c2, '2026-12-02', 'COW', 'EVENING', 10.00, 4.0, 8.5, '40.00', '400.00', {}, true),
  ];

  // Ledger with opening balance before 2026-12-01, period entries, and a reversed row
  data.ledgerTransactions = [
    {
      meta: meta('LEDGER_TRANSACTION', 'TX-1', 1),
      data: {
        transactionId: 1,
        customerId: 1,
        customerSyncUuid: c1.meta.syncUuid,
        customerCodeSnapshot: 'C001',
        transactionDate: '2026-11-30',
        transactionType: 'MILK_CREDIT',
        creditAmount: '389.50',
        debitAmount: '0.00',
        description: 'Nov milk',
        status: 'POSTED',
        recordVersion: 1,
        syncUuid: 'TX-1',
        updatedAt: 1,
      } as LedgerTransaction,
    },
    {
      meta: meta('LEDGER_TRANSACTION', 'TX-2', 2),
      data: {
        transactionId: 2,
        customerId: 1,
        customerSyncUuid: c1.meta.syncUuid,
        customerCodeSnapshot: 'C001',
        transactionDate: '2026-12-05',
        transactionType: 'PAYMENT',
        creditAmount: '0.00',
        debitAmount: '200.00',
        description: 'Cash payment',
        status: 'POSTED',
        recordVersion: 1,
        syncUuid: 'TX-2',
        updatedAt: 2,
      } as LedgerTransaction,
    },
    {
      meta: meta('LEDGER_TRANSACTION', 'TX-3', 3),
      data: {
        transactionId: 3,
        customerId: 1,
        customerSyncUuid: c1.meta.syncUuid,
        customerCodeSnapshot: 'C001',
        transactionDate: '2026-12-06',
        transactionType: 'MILK_CREDIT',
        creditAmount: '735.53',
        debitAmount: '0.00',
        description: 'Dec milk',
        status: 'POSTED',
        recordVersion: 1,
        syncUuid: 'TX-3',
        updatedAt: 3,
      } as LedgerTransaction,
    },
    {
      meta: meta('LEDGER_TRANSACTION', 'TX-REV', 4),
      data: {
        transactionId: 4,
        customerId: 1,
        customerSyncUuid: c1.meta.syncUuid,
        customerCodeSnapshot: 'C001',
        transactionDate: '2026-12-07',
        transactionType: 'PAYMENT',
        creditAmount: '0.00',
        debitAmount: '999.99',
        description: 'Reversed payment',
        status: 'REVERSED',
        recordVersion: 2,
        syncUuid: 'TX-REV',
        updatedAt: 4,
      } as LedgerTransaction,
    },
  ];

  // Income & Expense
  data.incomes = [
    {
      meta: meta('DAIRY_INCOME', 'INC-1', 1),
      data: {
        incomeId: 1,
        incomeTitle: 'Bulk Milk Sale',
        incomeCategory: 'MILK_SALES',
        amount: '2500.00',
        incomeDate: '2026-12-02',
        paymentMode: 'BANK',
        isDeleted: false,
        recordVersion: 1,
        syncUuid: 'INC-1',
        updatedAt: 1,
      } as DairyIncome,
    },
    {
      meta: meta('DAIRY_INCOME', 'INC-2', 2),
      data: {
        incomeId: 2,
        incomeTitle: 'Ghee Sale',
        incomeCategory: 'BY_PRODUCT',
        amount: '300.25',
        incomeDate: '2026-12-03',
        paymentMode: 'CASH',
        isDeleted: false,
        recordVersion: 1,
        syncUuid: 'INC-2',
        updatedAt: 2,
      } as DairyIncome,
    },
  ];

  data.expenses = [
    {
      meta: meta('DAIRY_EXPENSE', 'EXP-1', 1),
      data: {
        expenseId: 1,
        title: 'Electricity',
        category: 'ELECTRICITY',
        amount: '450.75',
        expenseDate: '2026-12-03',
        paymentMode: 'UPI',
        isDeleted: false,
        recordVersion: 1,
        syncUuid: 'EXP-1',
        updatedAt: 1,
      } as DairyExpense,
    },
  ];

  // Feed Product, Purchase, Order
  data.feedProducts = [
    {
      meta: meta('FEED_PRODUCT', 'FP-1', 1),
      data: {
        productId: 1,
        productCode: 'FD1',
        productName: 'Cattle Feed Gold',
        normalizedName: 'cattle feed gold',
        category: 'CATTLE_FEED',
        unit: 'BAG',
        purchasePrice: '1000.00',
        sellingPrice: '1200.00',
        stockQuantity: 10,
        lowStockThreshold: 5,
        isActive: true,
        isDeleted: false,
        recordVersion: 1,
        syncUuid: 'FP-1',
        updatedAt: 1,
      } as FeedProduct,
    },
  ];
  data.feedPurchases = [
    {
      meta: meta('FEED_PURCHASE', 'FPUR-1', 1),
      data: {
        purchaseId: 1,
        purchaseNumber: 'PUR-1',
        purchaseDate: '2026-12-01',
        supplierName: 'Agro Supp',
        totalAmount: '500.00',
        paidAmount: '300.00',
        pendingAmount: '200.00',
        paymentMode: 'CASH',
        status: 'PARTIAL',
        isDeleted: false,
        items: [],
        recordVersion: 1,
        syncUuid: 'FPUR-1',
        updatedAt: 1,
      } as FeedPurchase,
    },
  ];
  data.feedOrders = [
    {
      meta: meta('FEED_ORDER', 'FORD-1', 1),
      data: {
        orderId: 1,
        orderNumber: 'FS-1',
        customerId: 1,
        customerSyncUuid: c1.meta.syncUuid,
        customerCodeSnapshot: 'C001',
        customerNameSnapshot: 'राम पाटील',
        customerMobileSnapshot: '9999999999',
        saleDate: '2026-12-02',
        totalAmount: '600.00',
        paidAtSaleAmount: '100.00',
        paidLaterAmount: '0.00',
        billDeductedAmount: '0.00',
        pendingDueAmount: '500.00',
        settlementMode: 'CREDIT',
        status: 'DUE',
        isDeleted: false,
        items: [],
        recordVersion: 1,
        syncUuid: 'FORD-1',
        updatedAt: 1,
      } as FeedOrder,
    },
  ];

  // Advances (one active, one cancelled that must be excluded)
  data.advances = [
    {
      meta: meta('ADVANCE', 'ADV-1', 1),
      data: {
        advanceId: 1,
        customerId: 1,
        customerSyncUuid: c1.meta.syncUuid,
        customerCodeSnapshot: 'C001',
        advanceDate: '2026-12-01',
        originalAmount: '1000.00',
        remainingAmount: '650.25',
        purpose: 'Festival',
        paymentMode: 'CASH',
        status: 'PARTIALLY_ADJUSTED',
        recordVersion: 1,
        syncUuid: 'ADV-1',
        updatedAt: 1,
      } as CustomerAdvance,
    },
    {
      meta: meta('ADVANCE', 'ADV-CANCEL', 2),
      data: {
        advanceId: 2,
        customerId: 1,
        customerSyncUuid: c1.meta.syncUuid,
        customerCodeSnapshot: 'C001',
        advanceDate: '2026-12-02',
        originalAmount: '5000.00',
        remainingAmount: '5000.00',
        purpose: 'Void',
        paymentMode: 'CASH',
        status: 'CANCELLED',
        recordVersion: 2,
        syncUuid: 'ADV-CANCEL',
        updatedAt: 2,
      } as CustomerAdvance,
    },
  ];

  data.salarySlips = [
    {
      meta: meta('SALARY_SLIP', 'SLIP-1', 1),
      data: {
        salarySlipId: 1,
        customerId: 1,
        customerSyncUuid: c1.meta.syncUuid,
        customerCodeSnapshot: 'C001',
        slipNumber: 'BILL-C001-20261201',
        periodStartDate: '2026-12-01',
        periodEndDate: '2026-12-10',
        milkType: 'BOTH',
        totalEntries: 2,
        totalLiters: 15.75,
        avgFat: 5.07,
        avgSnf: 8.73,
        ratePerLiterText: '46.70',
        milkAmountText: '735.53',
        openingBalanceText: '1150.25',
        deductionsText: '200.00',
        advancesAdjustedText: '100.00',
        netPayableText: '435.53',
        closingDueText: '850.25',
        isManuallyEdited: false,
        modifiedBy: 'Owner',
        modifiedAt: 1,
        recordVersion: 1,
        syncUuid: 'SLIP-1',
        updatedAt: 1,
      } as SalarySlip,
    },
  ];

  return data;
}

test('Phase 9.1: exact decimal half-up paise & milli-liter arithmetic eliminates IEEE-754 drift', () => {
  assert.equal(toPaise('1.005'), 101);
  assert.equal(toPaise('1.135'), 114);
  assert.equal(toPaise('-1.005'), -101);
  assert.equal(toPaise(0.1 + 0.2), 30);
  assert.equal(formatPaise(toPaise('19.99') + toPaise('0.01') + toPaise('0.05')), '20.05');
  assert.equal(toMilliUnits('10.125'), 10125);
  assert.equal(formatMilliLiters(10125, 3), '10.125');
  assert.equal(formatMilliLiters(10125, 2), '10.13');
  assert.equal(roundDivideHalfUp(5, 2), 3);
  assert.equal(roundDivideHalfUp(-5, 2), -3);
  assert.equal(computeMilkAmountPaise(1.005, '10.00'), 1005);
  assert.equal(computeMilkAmountPaise(1.135, '1.00'), 114);
  assert.equal(computeWeightedRatePaise(73553, 15750), 4670);
  assert.equal(computePercentageFormatted(1, 3), '33.33%');
  assert.equal(formatInrFromPaise(-123456), '-₹1,234.56');

  // Verify rateEngine uses exact integer paise too
  const chart: SyncedItem<RateChart> = {
    meta: meta('RATE_CHART', 'RC-1', 1),
    data: {
      rateChartId: 1,
      chartName: 'Cow Chart',
      milkType: 'COW',
      effectiveFrom: '2026-01-01',
      effectiveTo: null,
      chartVersion: 1,
      status: 'ACTIVE',
      isDeleted: false,
      recordVersion: 1,
      syncUuid: 'RC-1',
      updatedAt: 1,
    },
  };
  const entry: SyncedItem<RateEntry> = {
    meta: meta('RATE_ENTRY', 'RE-1', 1),
    data: {
      rateEntryId: 1,
      rateChartId: 1,
      rateChartSyncUuid: 'RC-1',
      milkType: 'COW',
      entryMode: 'EXACT',
      fatValue: 4.0,
      snfValue: 8.5,
      ratePerLiter: '1.00',
      status: 'ACTIVE',
      recordVersion: 1,
      syncUuid: 'RE-1',
      updatedAt: 1,
    },
  };
  const resolved = resolveMilkRate([chart], [entry], {
    collectionDate: '2026-12-01',
    milkType: 'COW',
    liters: 1.135,
    fat: 4.0,
    snf: 8.5,
  });
  assert.equal(resolved?.totalAmount, 1.14);
});

test('Phase 9.2: Cow vs Buffalo separation and BOTH milkType detection on mixed 10-day bills', () => {
  const data = buildReconciledFixture();
  const c1 = data.customers[0];

  const preview = computeBillPreview(data, c1, '2026-12-01', '2026-12-10');
  assert.equal(preview.milkType, 'BOTH');
  assert.equal(preview.milkAmountPaise, 42000 + 31553);

  const milkTypeReport = computeReport(data, {
    reportType: 'MILK_TYPE',
    startDate: '2026-12-01',
    endDate: '2026-12-31',
  });
  assert.equal(milkTypeReport.rawTotals.cowLitersMilli, 18500); // 10.50 + 8.00
  assert.equal(milkTypeReport.rawTotals.cowAmountPaise, 71200); // 420.00 + 292.00
  assert.equal(milkTypeReport.rawTotals.buffaloLitersMilli, 5250);
  assert.equal(milkTypeReport.rawTotals.buffaloAmountPaise, 31553);
  assert.equal(milkTypeReport.rows.length, 2);
  assert.equal(milkTypeReport.rows[0][0], 'COW');
  assert.equal(milkTypeReport.rows[1][0], 'BUFFALO');
});

test('Phase 9.3: Dashboard, MilkSalesFinance, Ledger, and P&L Report match to the exact paisa', () => {
  const data = buildReconciledFixture();
  const dash = computeDashboardMetricsPaise(data, '2026-12-01');
  const fin = computeMilkSalesFinanceTotalsPaise(data.incomes, data.expenses, data.collections);
  const led = computeLedgerTotalsPaise(data.ledgerTransactions);
  const pnl = computeReport(data, {
    reportType: 'PNL',
    startDate: '2026-01-01',
    endDate: '2026-12-31',
  });

  // Operating P&L excludes feed and matches MilkSalesFinancePage exactly
  assert.equal(dash.operatingPnLPaise, fin.netPaise);
  assert.equal(dash.operatingPnLPaise, pnl.rawTotals.operatingPnLPaise);
  // Net P&L includes feed sales & purchases and matches Dashboard vs P&L Report exactly
  assert.equal(dash.netPnLPaise, pnl.rawTotals.netPnLPaise);
  assert.equal(dash.totalRevenuePaise, 250000 + 30025 + 60000);
  assert.equal(dash.totalMilkCostPaise, 38950 + 42000 + 31553 + 29200);
  assert.equal(dash.totalCostPaise, dash.totalMilkCostPaise + 45075 + 50000);
  assert.equal(dash.netPnLPaise, dash.totalRevenuePaise - dash.totalCostPaise);
  // Ledger matches and excludes REVERSED row (999.99)
  assert.equal(dash.ledgerTotals.totalCreditPaise, led.totalCreditPaise);
  assert.equal(dash.ledgerTotals.totalDebitPaise, 20000);
  assert.equal(dash.ledgerTotals.netPaise, 38950 + 73553 - 20000);
  // Cancelled advance excluded
  assert.equal(dash.advanceIssuedPaise, 100000);
  assert.equal(dash.advanceOutstandingPaise, 65025);
});

test('Phase 9.4: Customer Statement computes accurate Opening Balance, Period Activity, and Closing Balance', () => {
  const data = buildReconciledFixture();
  const stmt = computeReport(data, {
    reportType: 'CUSTOMER',
    startDate: '2026-12-01',
    endDate: '2026-12-31',
  });
  assert.equal(stmt.rawTotals.openingBalancePaise, 38950);
  assert.equal(stmt.rawTotals.ledgerCreditPaise, 73553);
  assert.equal(stmt.rawTotals.ledgerDebitPaise, 20000);
  assert.equal(stmt.rawTotals.closingBalancePaise, 38950 + 73553 - 20000);
  assert.equal(stmt.rawTotals.advanceOutstandingPaise, 65025);
  assert.equal(stmt.rawTotals.feedCustomerDuePaise, 50000);
  // Ensure no mobile number column is exposed in statements
  assert.equal(stmt.headers.some((h) => /mobile|phone/i.test(h)), false);
});

test('Phase 9.5: Advance FIFO deductions, Feed FIFO payments, duplicate guards, and 10-day bill regeneration', () => {
  const data = emptyWorkspace();
  const c = makeCustomer(10, 'C010', 'Ganesh', 'COW');
  data.customers = [c];
  data.collections = [makeCollection(1, c, '2026-12-02', 'COW', 'MORNING', 20, 4.0, 8.5, '50.00', '1000.00')];

  // Create two advances to verify FIFO order & duplicate prevention
  let idSeq = 100;
  const a1 = buildCreateAdvancePlan({
    data,
    customer: c,
    advanceDate: '2026-11-10',
    amount: 300,
    purpose: 'Old',
    paymentMode: 'CASH',
    referenceNumber: 'REF-1',
    advanceSyncUuid: 'ADV-OLD',
    numericIdFactory: () => ++idSeq,
  });
  data.advances.push({ meta: meta('ADVANCE', 'ADV-OLD', a1.advance.advanceId), data: a1.advance });
  assert.throws(() =>
    buildCreateAdvancePlan({
      data,
      customer: c,
      advanceDate: '2026-11-11',
      amount: 100,
      purpose: 'Dup',
      paymentMode: 'CASH',
      referenceNumber: 'REF-1',
    })
  );

  const a2 = buildCreateAdvancePlan({
    data,
    customer: c,
    advanceDate: '2026-11-20',
    amount: 400,
    purpose: 'New',
    paymentMode: 'UPI',
    advanceSyncUuid: 'ADV-NEW',
    numericIdFactory: () => ++idSeq,
  });
  data.advances.push({ meta: meta('ADVANCE', 'ADV-NEW', a2.advance.advanceId), data: a2.advance });

  // Create Feed product, purchase, and credit sale
  const prod: SyncedItem<FeedProduct> = {
    meta: meta('FEED_PRODUCT', 'FP-1', 1),
    data: {
      productId: 1,
      productCode: 'FD1',
      productName: 'Feed',
      normalizedName: 'feed',
      category: 'CATTLE_FEED',
      unit: 'BAG',
      purchasePrice: '100.00',
      sellingPrice: '150.00',
      stockQuantity: 10,
      lowStockThreshold: 2,
      isActive: true,
      isDeleted: false,
      recordVersion: 1,
      syncUuid: 'FP-1',
      updatedAt: 1,
    },
  };
  data.feedProducts = [prod];
  const pur = buildFeedPurchasePlan({
    data,
    product: prod,
    supplierName: 'Sup',
    quantity: 5,
    unitCost: 100,
    paidAmount: 200,
    paymentMode: 'CASH',
    purchaseDate: '2026-11-01',
    actorName: 'Owner',
    purchaseSyncUuid: 'FPUR-1',
    movementSyncUuid: 'FMV-1',
  });
  data.feedProducts[0] = { meta: { ...prod.meta, recordVersion: 2 }, data: pur.updatedProduct };
  const sale = buildFeedSalePlan({
    data,
    customer: c,
    product: data.feedProducts[0],
    quantity: 2,
    paidAtSale: 0,
    settlementMode: 'CREDIT',
    saleDate: '2026-11-15',
    actorName: 'Owner',
    orderSyncUuid: 'FORD-1',
    movementSyncUuid: 'FMV-2',
  });
  data.feedOrders.push({ meta: meta('FEED_ORDER', 'FORD-1', sale.order.orderId), data: sale.order });

  // Partial advance cash repayment
  const rep = buildAdjustAdvancePlan({
    data,
    existing: data.advances[0],
    adjustmentDate: '2026-11-25',
    amount: 100,
    adjustmentKind: 'CASH_RETURN',
    paymentMode: 'CASH',
    adjustmentSyncUuid: 'ADJ-REP',
  });
  data.advances[0] = { meta: { ...data.advances[0].meta, recordVersion: 2 }, data: rep.updatedAdvance };
  data.advanceAdjustments.push({ meta: meta('ADVANCE_ADJUSTMENT', 'ADJ-REP', rep.adjustment.adjustmentId), data: rep.adjustment });
  data.ledgerTransactions.push({ meta: meta('LEDGER_TRANSACTION', rep.ledgerEntry.syncUuid, rep.ledgerEntry.transactionId), data: rep.ledgerEntry });

  // Partial feed payment
  const fpay = buildFeedPaymentPlan({
    data,
    customer: c,
    amount: 50,
    paymentMode: 'CASH',
    paymentDate: '2026-11-26',
    paymentSyncUuid: 'FPAY-1',
  });
  data.feedOrders[0] = { meta: { ...data.feedOrders[0].meta, recordVersion: 2 }, data: fpay.updatedOrders[0] };
  data.feedPayments.push({ meta: meta('FEED_PAYMENT', 'FPAY-1', fpay.payment.paymentId), data: fpay.payment });

  // Generate 10-day bill deducting ₹350 advance (FIFO: ₹200 from OLD + ₹150 from NEW) and ₹150 feed
  const bill1 = buildTenDayBillPlan({
    data,
    customer: c,
    startDate: '2026-12-01',
    endDate: '2026-12-10',
    advanceDeduction: 350,
    feedDeduction: 150,
    isManuallyEdited: true,
    actorName: 'Owner',
    nowMillis: 1_700_000_010_000,
  });
  assert.equal(bill1.summary.netPayablePaise, 50000);
  assert.equal(bill1.summary.advanceAllocationsCount, 2);
  assert.equal(bill1.summary.feedAllocationsCount, 1);

  // Apply bill1 writes into workspace state
  for (const w of bill1.writes) {
    const m = meta(w.entityType, w.syncUuid, w.localRecordId, w.recordVersion);
    if (w.entityType === 'ADVANCE') {
      const idx = data.advances.findIndex((x) => x.meta.syncUuid === w.syncUuid);
      data.advances[idx] = { meta: m, data: w.payload as unknown as CustomerAdvance };
    } else if (w.entityType === 'FEED_ORDER') {
      data.feedOrders[0] = { meta: m, data: w.payload as unknown as FeedOrder };
    } else if (w.entityType === 'ADVANCE_ADJUSTMENT') {
      data.advanceAdjustments.push({ meta: m, data: w.payload as unknown as AdvanceAdjustment });
    } else if (w.entityType === 'LEDGER_TRANSACTION') {
      data.ledgerTransactions.push({ meta: m, data: w.payload as unknown as LedgerTransaction });
    } else if (w.entityType === 'SALARY_SLIP') {
      data.salarySlips = [{ meta: m, data: w.payload as unknown as SalarySlip }];
    }
  }

  // Regenerate bill with LOWER advance deduction (₹100) — must reverse ₹350 and re-apply ₹100 without double deduction!
  const bill2 = buildTenDayBillPlan({
    data,
    customer: c,
    startDate: '2026-12-01',
    endDate: '2026-12-10',
    advanceDeduction: 100,
    feedDeduction: 50,
    isManuallyEdited: true,
    actorName: 'Owner',
    nowMillis: 1_700_000_020_000,
  });
  assert.equal(bill2.summary.isRegeneration, true);
  assert.equal(bill2.summary.reversedAdvancePaise, 35000);
  assert.equal(bill2.summary.reversedFeedPaise, 15000);
  assert.equal(bill2.summary.netPayablePaise, 85000);
});

test('Phase 9.6: deduplication, date boundaries, and pagination never duplicate or drop records', () => {
  const data = buildReconciledFixture();
  // Inject a duplicate copy of collection #2
  data.collections.push({ ...data.collections[1] });
  assert.equal(deduplicateSyncedItems(data.collections).length, 6);

  const report = computeReport(data, {
    reportType: 'DAILY',
    startDate: '2026-12-01',
    endDate: '2026-12-01',
  });
  // Must only include 2026-12-01 once per record (420.00 + 315.53 = 735.53)
  assert.equal(report.rawTotals.totalMilkAmountPaise, 73553);
  assert.equal(report.rows.length, 1);

  // Invalid date boundary returns explicit dateError
  const invalid = computeReport(data, {
    reportType: 'DAILY',
    startDate: '2026-12-20',
    endDate: '2026-12-05',
  });
  assert.ok(invalid.dateError);
  assert.equal(invalid.rows.length, 0);

  // Invalid calendar date rejected cleanly
  const badCal = computeReport(data, {
    reportType: 'DAILY',
    startDate: '2026-02-30',
    endDate: '2026-03-01',
  });
  assert.ok(badCal.dateError);

  // Pagination merge deduplicates deterministically with zero skips
  const p1 = [
    { id: 'c', ts: 30 },
    { id: 'b', ts: 20 },
  ];
  const p2 = [
    { id: 'b', ts: 25 }, // updated version
    { id: 'a', ts: 10 },
  ];
  const merged = mergePaginatedItems(p1, p2, (x) => x.id, (a, b) => b.ts - a.ts);
  assert.deepEqual(
    merged.map((x) => `${x.id}:${x.ts}`),
    ['c:30', 'b:25', 'a:10']
  );
});

test('Phase 9.7: 5000-record safety cap and partial/complete labels never claim All-Time Totals', () => {
  const capped = evaluateFinancialCompleteness({
    totalCloudDocs: FIRESTORE_QUERY_LIMITS.MAX_SYNC_RECORDS_SAFETY_CAP,
    hasMore: true,
    truncated: true,
  });
  const cappedText = formatCompletenessStatusText(capped);
  assert.match(cappedText, /INCOMPLETE/i);
  assert.match(cappedText, /5000/);
  assert.doesNotMatch(cappedText, /All-Time/i);

  const partial = evaluateFinancialCompleteness({
    totalCloudDocs: 200,
    hasMore: true,
    truncated: false,
  });
  const partialText = formatCompletenessStatusText(partial);
  assert.match(partialText, /PARTIAL/i);
  assert.doesNotMatch(partialText, /All-Time/i);

  const complete = evaluateFinancialCompleteness({
    totalCloudDocs: 120,
    hasMore: false,
    truncated: false,
  });
  const completeText = formatCompletenessStatusText(complete);
  assert.match(completeText, /COMPLETE LOADED HISTORY/i);
  assert.doesNotMatch(completeText, /All-Time/i);
});

test('Phase 9.8: CSV export prevents formula injection, preserves UTF-8 Marathi, includes completeness metadata, and strips sensitive headers', () => {
  assert.equal(escapeCsvCellStrict('=CMD("calc")'), `"'=CMD(""calc"")"`);
  assert.equal(escapeCsvCellStrict('  +1+1'), `"'  +1+1"`);
  assert.equal(escapeCsvCellStrict('@SUM(A1:A2)'), `"'@SUM(A1:A2)"`);
  assert.equal(escapeCsvCellStrict('राम पाटील\nलाइन २'), '"राम पाटील लाइन २"');

  const data = buildReconciledFixture();
  // Inject a malicious producer name to test CSV formula neutralization
  data.customers[1].data.customerName = ' =HYPERLINK("http://evil")';
  const stmt = computeReport(data, {
    reportType: 'CUSTOMER',
    startDate: '2026-12-01',
    endDate: '2026-12-31',
  });
  // Ensure sensitive column stripping works even if a caller passes one
  const tampered = {
    ...stmt,
    headers: [...stmt.headers, 'Password Hash', 'Mobile Number'],
    rows: stmt.rows.map((r) => [...r, 'secret_hash', '9876543210']),
  };

  const partial = evaluateFinancialCompleteness({
    totalCloudDocs: 200,
    hasMore: true,
    truncated: false,
  });
  const csv = buildReportCsvContent(tampered, {
    dairyName: 'श्री गणेश डेअरी',
    generatedAtIso: '2026-12-29T10:00:00.000Z',
    completeness: partial,
  });

  assert.equal(csv.startsWith('\uFEFF'), true);
  assert.match(csv, /श्री गणेश डेअरी/);
  assert.match(csv, /राम पाटील/);
  assert.match(csv, /2026-12-01 to 2026-12-31/);
  assert.match(csv, /PARTIAL/);
  assert.match(csv, /' =HYPERLINK/);
  assert.doesNotMatch(csv, /secret_hash/);
  assert.doesNotMatch(csv, /9876543210/);
  assert.doesNotMatch(csv, /Password Hash/);
});

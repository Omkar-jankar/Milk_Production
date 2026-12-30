/**
 * Phase 9: Pure Integer-Paise Financial Reporting, Dashboard Consistency & Safe Export Engine.
 *
 * Guarantees:
 * - Zero floating-point summation for monetary totals (strict integer paise) or milk volumes (integer milli-liters).
 * - Deduplicates records by `recordKey`/`syncUuid` before aggregating so duplicates can never inflate totals.
 * - Uses strict local calendar `YYYY-MM-DD` comparisons (zero UTC timezone shift bugs).
 * - Separates COW and BUFFALO metrics across collection, statement, and P&L reports.
 * - Computes exact Opening Balance, Period Credit/Debit, and Closing Balance for Customer Statements.
 * - Keeps Dashboard, Ledger, Milk Sales/Finance, Bills, and Reports consistent to the exact paisa.
 * - Produces UTF-8 BOM CSV exports with metadata headers, completeness status, formula-injection protection,
 *   and sensitive-field stripping.
 */

import type {
  MilkCollection,
  OwnerWorkspaceData,
  SyncedItem,
} from '../types.ts';
import {
  computePercentageFormatted,
  computeWeightedRatePaise,
  formatMilliLiters,
  formatPaise,
  roundDivideHalfUp,
  toMilliUnits,
  toPaise,
} from './billEngine.ts';
import { matchesCustomerIdentity } from './customerPortalPolicy.ts';
import { computeLedgerTotalsPaise, type LedgerTotals } from './financeIntegrityEngine.ts';
import {
  normalizeDateWindow,
  type FinancialCompletenessStatus,
} from './quotaPolicy.ts';

export type ReportType =
  | 'DAILY'
  | 'MONTHLY'
  | 'YEARLY'
  | 'MILK_TYPE'
  | 'SESSION'
  | 'CUSTOMER'
  | 'FAT_SNF'
  | 'ADVANCES'
  | 'FEED_OUTSTANDING'
  | 'FEED'
  | 'BILLS'
  | 'PAYMENTS_DEDUCTIONS'
  | 'FINANCE'
  | 'PNL';

export interface ReportSummaryCard {
  label: string;
  value: string;
  subtitle?: string;
  accent: 'primary' | 'cow' | 'buffalo' | 'success' | 'danger' | 'warning' | 'neutral';
}

export interface ComputedReportResult {
  reportType: ReportType;
  title: string;
  startDate: string;
  endDate: string;
  headers: string[];
  rows: (string | number)[][];
  cards: ReportSummaryCard[];
  summaryTotals: Array<{ label: string; value: string }>;
  matchingRecordCount: number;
  dateError: string | null;
  /** Exact paise/milli-liter cross-check metrics exposed for tests and verification. */
  rawTotals: {
    cowLitersMilli: number;
    cowAmountPaise: number;
    buffaloLitersMilli: number;
    buffaloAmountPaise: number;
    totalLitersMilli: number;
    totalMilkAmountPaise: number;
    totalIncomePaise: number;
    milkSalesIncomePaise: number;
    totalExpensePaise: number;
    feedSalesPaise: number;
    feedPurchasesPaise: number;
    netPnLPaise: number;
    operatingPnLPaise: number;
    advanceIssuedPaise: number;
    advanceOutstandingPaise: number;
    feedCustomerDuePaise: number;
    feedSupplierPendingPaise: number;
    billsGrossPaise: number;
    billsAdvanceDedPaise: number;
    billsFeedDedPaise: number;
    billsNetPayablePaise: number;
    ledgerCreditPaise: number;
    ledgerDebitPaise: number;
    ledgerNetPaise: number;
    openingBalancePaise: number;
    closingBalancePaise: number;
  };
}

export interface DashboardMetricsPaise {
  activeProducers: number;
  cowTodayLitersMilli: number;
  cowTodayAmountPaise: number;
  buffaloTodayLitersMilli: number;
  buffaloTodayAmountPaise: number;
  morningTodayLitersMilli: number;
  eveningTodayLitersMilli: number;
  totalTodayLitersMilli: number;
  todayAmountPaise: number;
  todayCount: number;
  cowMilkCostPaise: number;
  buffaloMilkCostPaise: number;
  totalMilkCostPaise: number;
  milkSalesIncomePaise: number;
  otherIncomePaise: number;
  totalIncomePaise: number;
  totalExpensePaise: number;
  feedSalesPaise: number;
  feedPurchasesPaise: number;
  totalRevenuePaise: number;
  totalCostPaise: number;
  operatingPnLPaise: number;
  netPnLPaise: number;
  advanceIssuedPaise: number;
  advanceAdjustedPaise: number;
  advanceOutstandingPaise: number;
  feedCustomerDuePaise: number;
  feedSupplierPendingPaise: number;
  ledgerTotals: LedgerTotals;
}

/** Deduplicates synced records deterministically by recordKey (falling back to syncUuid). */
export function deduplicateSyncedItems<T>(items: ReadonlyArray<SyncedItem<T>>): SyncedItem<T>[] {
  const seen = new Set<string>();
  const out: SyncedItem<T>[] = [];
  for (const item of items) {
    const key = (item.meta.recordKey || item.meta.syncUuid || '').trim();
    if (key) {
      if (seen.has(key)) continue;
      seen.add(key);
    }
    out.push(item);
  }
  return out;
}

export function formatInrFromPaise(paise: number): string {
  const rounded = Math.round(paise);
  const negative = rounded < 0;
  const abs = Math.abs(rounded);
  const rupees = Math.floor(abs / 100);
  const frac = String(abs % 100).padStart(2, '0');
  return `${negative ? '-' : ''}₹${rupees.toLocaleString('en-IN')}.${frac}`;
}

export function formatCompletenessStatusText(
  completeness?: FinancialCompletenessStatus | null
): string {
  if (!completeness) return 'Loaded Records Only (completeness status unavailable)';
  if (completeness.truncated) {
    return `INCOMPLETE — SAFETY CAP REACHED (${completeness.loadedCount} records loaded; older history omitted)`;
  }
  if (completeness.hasMore) {
    return `PARTIAL (${completeness.loadedCount} records loaded; older records not yet loaded)`;
  }
  return `COMPLETE LOADED HISTORY (${completeness.loadedCount} records)`;
}

function isActiveCollection(c: SyncedItem<MilkCollection>): boolean {
  return !c.meta.deleted && !c.data.isDeleted && !c.data.isReversed;
}

function weightedFatOrSnfScaled(
  cols: ReadonlyArray<SyncedItem<MilkCollection>>,
  selector: (c: MilkCollection) => number
): string {
  let num = 0;
  let totalMilli = 0;
  for (const c of cols) {
    const lMilli = toMilliUnits(c.data.liters);
    if (lMilli <= 0) continue;
    const valCenti = Math.round(Number(selector(c.data) || 0) * 100);
    num += valCenti * lMilli;
    totalMilli += lMilli;
  }
  if (totalMilli <= 0) return '0.00';
  const avgCenti = roundDivideHalfUp(num, totalMilli);
  return formatPaise(avgCenti);
}

function computeMilkSplitTotals(cols: ReadonlyArray<SyncedItem<MilkCollection>>) {
  let cowEntries = 0;
  let cowLitersMilli = 0;
  let cowAmountPaise = 0;
  let buffaloEntries = 0;
  let buffaloLitersMilli = 0;
  let buffaloAmountPaise = 0;
  let morningLitersMilli = 0;
  let eveningLitersMilli = 0;

  for (const c of cols) {
    const lMilli = toMilliUnits(c.data.liters);
    const amtPaise = toPaise(c.data.totalAmount);
    if (c.data.milkType === 'BUFFALO') {
      buffaloEntries += 1;
      buffaloLitersMilli += lMilli;
      buffaloAmountPaise += amtPaise;
    } else {
      cowEntries += 1;
      cowLitersMilli += lMilli;
      cowAmountPaise += amtPaise;
    }
    if (c.data.session === 'EVENING') {
      eveningLitersMilli += lMilli;
    } else {
      morningLitersMilli += lMilli;
    }
  }

  return {
    cowEntries,
    cowLitersMilli,
    cowAmountPaise,
    buffaloEntries,
    buffaloLitersMilli,
    buffaloAmountPaise,
    morningLitersMilli,
    eveningLitersMilli,
    totalEntries: cowEntries + buffaloEntries,
    totalLitersMilli: cowLitersMilli + buffaloLitersMilli,
    totalAmountPaise: cowAmountPaise + buffaloAmountPaise,
  };
}

function isAdvanceExcluded(status: string | null | undefined): boolean {
  const s = String(status || '').trim().toUpperCase();
  return s === 'CANCELLED' || s === 'REVERSED';
}

function isAdvanceClosed(status: string | null | undefined): boolean {
  const s = String(status || '').trim().toUpperCase();
  return s === 'CLOSED' || s === 'FULLY_ADJUSTED';
}

/**
 * Computes exact integer-paise Dashboard metrics matching Reports (`PNL`),
 * Ledger (`computeLedgerTotalsPaise`), Advances, Animal Feed, and Milk Sales/Finance.
 */
export function computeDashboardMetricsPaise(
  data: OwnerWorkspaceData,
  todayIso: string
): DashboardMetricsPaise {
  const customers = deduplicateSyncedItems(data.customers).filter(
    (c) => !c.meta.deleted && !c.data.isDeleted && c.data.status === 'ACTIVE'
  );
  const activeCols = deduplicateSyncedItems(data.collections).filter(isActiveCollection);
  const todayCols = activeCols.filter((c) => c.data.collectionDate === todayIso);
  const todaySplit = computeMilkSplitTotals(todayCols);
  const allMilkSplit = computeMilkSplitTotals(activeCols);

  const activeIncomes = deduplicateSyncedItems(data.incomes).filter(
    (i) =>
      !i.meta.deleted &&
      !i.data.isDeleted &&
      String(i.data.transactionStatus || '').toUpperCase() !== 'REVERSED'
  );
  let totalIncomePaise = 0;
  let milkSalesIncomePaise = 0;
  for (const inc of activeIncomes) {
    const amt = toPaise(inc.data.amount);
    totalIncomePaise += amt;
    if (inc.data.incomeCategory === 'MILK_SALES') {
      milkSalesIncomePaise += amt;
    }
  }
  const otherIncomePaise = totalIncomePaise - milkSalesIncomePaise;

  const activeExpenses = deduplicateSyncedItems(data.expenses).filter(
    (e) => !e.meta.deleted && !e.data.isDeleted
  );
  const totalExpensePaise = activeExpenses.reduce((s, e) => s + toPaise(e.data.amount), 0);

  const activeOrders = deduplicateSyncedItems(data.feedOrders).filter(
    (o) =>
      !o.meta.deleted &&
      !o.data.isDeleted &&
      String(o.data.status || '').toUpperCase() !== 'CANCELLED'
  );
  const feedSalesPaise = activeOrders.reduce((s, o) => s + toPaise(o.data.totalAmount), 0);
  const feedCustomerDuePaise = activeOrders.reduce(
    (s, o) => s + Math.max(0, toPaise(o.data.pendingDueAmount)),
    0
  );

  const activePurchases = deduplicateSyncedItems(data.feedPurchases).filter(
    (p) => !p.meta.deleted && !p.data.isDeleted
  );
  const feedPurchasesPaise = activePurchases.reduce((s, p) => s + toPaise(p.data.totalAmount), 0);
  const feedSupplierPendingPaise = activePurchases.reduce(
    (s, p) => s + Math.max(0, toPaise(p.data.pendingAmount)),
    0
  );

  const activeAdvances = deduplicateSyncedItems(data.advances).filter(
    (a) => !a.meta.deleted && !isAdvanceExcluded(a.data.status)
  );
  const advanceIssuedPaise = activeAdvances.reduce(
    (s, a) => s + Math.max(0, toPaise(a.data.originalAmount)),
    0
  );
  const advanceOutstandingPaise = activeAdvances
    .filter((a) => !isAdvanceClosed(a.data.status))
    .reduce((s, a) => s + Math.max(0, toPaise(a.data.remainingAmount)), 0);
  const advanceAdjustedPaise = Math.max(0, advanceIssuedPaise - advanceOutstandingPaise);

  const totalRevenuePaise = totalIncomePaise + feedSalesPaise;
  const totalCostPaise = allMilkSplit.totalAmountPaise + totalExpensePaise + feedPurchasesPaise;
  const operatingPnLPaise = totalIncomePaise - (allMilkSplit.totalAmountPaise + totalExpensePaise);
  const netPnLPaise = totalRevenuePaise - totalCostPaise;

  const ledgerTotals = computeLedgerTotalsPaise(
    deduplicateSyncedItems(data.ledgerTransactions)
  );

  return {
    activeProducers: customers.length,
    cowTodayLitersMilli: todaySplit.cowLitersMilli,
    cowTodayAmountPaise: todaySplit.cowAmountPaise,
    buffaloTodayLitersMilli: todaySplit.buffaloLitersMilli,
    buffaloTodayAmountPaise: todaySplit.buffaloAmountPaise,
    morningTodayLitersMilli: todaySplit.morningLitersMilli,
    eveningTodayLitersMilli: todaySplit.eveningLitersMilli,
    totalTodayLitersMilli: todaySplit.totalLitersMilli,
    todayAmountPaise: todaySplit.totalAmountPaise,
    todayCount: todaySplit.totalEntries,
    cowMilkCostPaise: allMilkSplit.cowAmountPaise,
    buffaloMilkCostPaise: allMilkSplit.buffaloAmountPaise,
    totalMilkCostPaise: allMilkSplit.totalAmountPaise,
    milkSalesIncomePaise,
    otherIncomePaise,
    totalIncomePaise,
    totalExpensePaise,
    feedSalesPaise,
    feedPurchasesPaise,
    totalRevenuePaise,
    totalCostPaise,
    operatingPnLPaise,
    netPnLPaise,
    advanceIssuedPaise,
    advanceAdjustedPaise,
    advanceOutstandingPaise,
    feedCustomerDuePaise,
    feedSupplierPendingPaise,
    ledgerTotals,
  };
}

export const REPORT_TITLES: Record<ReportType, string> = {
  DAILY: 'Daily Milk Collection Report',
  MONTHLY: 'Monthly Milk Collection Report',
  YEARLY: 'Yearly Milk Collection Report',
  MILK_TYPE: 'Cow vs Buffalo Milk Report',
  SESSION: 'Morning vs Evening Session Report',
  CUSTOMER: 'Customer-wise Statement & Balances',
  FAT_SNF: 'FAT / SNF Quality Analysis',
  ADVANCES: 'Advance Outstanding Report',
  FEED_OUTSTANDING: 'Animal Feed Outstanding Report',
  FEED: 'Animal Feed Stock & Inventory Report',
  BILLS: '10-Day Bill Report',
  PAYMENTS_DEDUCTIONS: 'Payments & Deductions Report',
  FINANCE: 'Income & Expense Report',
  PNL: 'Profit & Loss (P&L) Report',
};

function emptyRawTotals() {
  return {
    cowLitersMilli: 0,
    cowAmountPaise: 0,
    buffaloLitersMilli: 0,
    buffaloAmountPaise: 0,
    totalLitersMilli: 0,
    totalMilkAmountPaise: 0,
    totalIncomePaise: 0,
    milkSalesIncomePaise: 0,
    totalExpensePaise: 0,
    feedSalesPaise: 0,
    feedPurchasesPaise: 0,
    netPnLPaise: 0,
    operatingPnLPaise: 0,
    advanceIssuedPaise: 0,
    advanceOutstandingPaise: 0,
    feedCustomerDuePaise: 0,
    feedSupplierPendingPaise: 0,
    billsGrossPaise: 0,
    billsAdvanceDedPaise: 0,
    billsFeedDedPaise: 0,
    billsNetPayablePaise: 0,
    ledgerCreditPaise: 0,
    ledgerDebitPaise: 0,
    ledgerNetPaise: 0,
    openingBalancePaise: 0,
    closingBalancePaise: 0,
  };
}

export function computeReport(
  data: OwnerWorkspaceData,
  params: {
    reportType: ReportType;
    startDate: string;
    endDate: string;
  }
): ComputedReportResult {
  const { reportType } = params;
  const window = normalizeDateWindow(params.startDate, params.endDate);
  const startDate = window.startDate || '';
  const endDate = window.endDate || '';
  const raw = emptyRawTotals();

  if (window.error) {
    return {
      reportType,
      title: REPORT_TITLES[reportType],
      startDate: params.startDate,
      endDate: params.endDate,
      headers: ['Message'],
      rows: [],
      cards: [],
      summaryTotals: [],
      matchingRecordCount: 0,
      dateError: window.error,
      rawTotals: raw,
    };
  }

  const inRange = (iso: string | null | undefined): boolean => {
    const d = (iso || '').trim();
    if (!d) return false;
    if (startDate && d < startDate) return false;
    if (endDate && d > endDate) return false;
    return true;
  };

  const allActiveCols = deduplicateSyncedItems(data.collections).filter(isActiveCollection);
  const cols = allActiveCols.filter((c) => inRange(c.data.collectionDate));
  const milkSplit = computeMilkSplitTotals(cols);

  raw.cowLitersMilli = milkSplit.cowLitersMilli;
  raw.cowAmountPaise = milkSplit.cowAmountPaise;
  raw.buffaloLitersMilli = milkSplit.buffaloLitersMilli;
  raw.buffaloAmountPaise = milkSplit.buffaloAmountPaise;
  raw.totalLitersMilli = milkSplit.totalLitersMilli;
  raw.totalMilkAmountPaise = milkSplit.totalAmountPaise;

  const avgFatStr = weightedFatOrSnfScaled(cols, (c) => c.fat);
  const avgSnfStr = weightedFatOrSnfScaled(cols, (c) => c.snf);
  const avgRatePaise = computeWeightedRatePaise(milkSplit.totalAmountPaise, milkSplit.totalLitersMilli);

  let headers: string[] = [];
  let rows: (string | number)[][] = [];
  let cards: ReportSummaryCard[] = [];
  let matchingRecordCount = cols.length;

  const defaultMilkCards = (): ReportSummaryCard[] => [
    {
      label: 'Entries',
      value: String(milkSplit.totalEntries),
      subtitle: `Cow: ${milkSplit.cowEntries} · Buf: ${milkSplit.buffaloEntries}`,
      accent: 'neutral',
    },
    {
      label: 'Cow Milk',
      value: `${formatMilliLiters(milkSplit.cowLitersMilli)} L`,
      subtitle: formatInrFromPaise(milkSplit.cowAmountPaise),
      accent: 'cow',
    },
    {
      label: 'Buffalo Milk',
      value: `${formatMilliLiters(milkSplit.buffaloLitersMilli)} L`,
      subtitle: formatInrFromPaise(milkSplit.buffaloAmountPaise),
      accent: 'buffalo',
    },
    {
      label: 'Total Value',
      value: formatInrFromPaise(milkSplit.totalAmountPaise),
      subtitle: `${formatMilliLiters(milkSplit.totalLitersMilli)} L · Avg ₹${formatPaise(avgRatePaise)}/L · F ${avgFatStr} / S ${avgSnfStr}`,
      accent: 'primary',
    },
  ];

  if (reportType === 'DAILY' || reportType === 'MONTHLY' || reportType === 'YEARLY') {
    const grouped = new Map<
      string,
      {
        cowCount: number;
        cowMilli: number;
        cowPaise: number;
        bufCount: number;
        bufMilli: number;
        bufPaise: number;
      }
    >();
    for (const c of cols) {
      const key =
        reportType === 'DAILY'
          ? c.data.collectionDate
          : reportType === 'MONTHLY'
            ? c.data.collectionDate.slice(0, 7)
            : c.data.collectionDate.slice(0, 4);
      const cur = grouped.get(key) || {
        cowCount: 0,
        cowMilli: 0,
        cowPaise: 0,
        bufCount: 0,
        bufMilli: 0,
        bufPaise: 0,
      };
      const lMilli = toMilliUnits(c.data.liters);
      const amtPaise = toPaise(c.data.totalAmount);
      if (c.data.milkType === 'BUFFALO') {
        cur.bufCount += 1;
        cur.bufMilli += lMilli;
        cur.bufPaise += amtPaise;
      } else {
        cur.cowCount += 1;
        cur.cowMilli += lMilli;
        cur.cowPaise += amtPaise;
      }
      grouped.set(key, cur);
    }
    headers = [
      'Period',
      'Cow Entries',
      'Cow Liters',
      'Cow Amount (INR)',
      'Buffalo Entries',
      'Buffalo Liters',
      'Buffalo Amount (INR)',
      'Total Liters',
      'Total Amount (INR)',
      'Avg Rate (INR/L)',
    ];
    rows = Array.from(grouped.entries())
      .sort(([a], [b]) => b.localeCompare(a))
      .map(([period, v]) => {
        const totMilli = v.cowMilli + v.bufMilli;
        const totPaise = v.cowPaise + v.bufPaise;
        return [
          period,
          v.cowCount,
          formatMilliLiters(v.cowMilli),
          formatPaise(v.cowPaise),
          v.bufCount,
          formatMilliLiters(v.bufMilli),
          formatPaise(v.bufPaise),
          formatMilliLiters(totMilli),
          formatPaise(totPaise),
          formatPaise(computeWeightedRatePaise(totPaise, totMilli)),
        ];
      });
    cards = defaultMilkCards();
  } else if (reportType === 'MILK_TYPE') {
    const cowCols = cols.filter((c) => c.data.milkType !== 'BUFFALO');
    const bufCols = cols.filter((c) => c.data.milkType === 'BUFFALO');
    headers = [
      'Milk Type',
      'Entries',
      'Liters',
      'Share %',
      'Amount (INR)',
      'Value Share %',
      'Avg FAT %',
      'Avg SNF %',
      'Avg Rate (INR/L)',
    ];
    rows = [
      [
        'COW',
        milkSplit.cowEntries,
        formatMilliLiters(milkSplit.cowLitersMilli),
        computePercentageFormatted(milkSplit.cowLitersMilli, milkSplit.totalLitersMilli),
        formatPaise(milkSplit.cowAmountPaise),
        computePercentageFormatted(milkSplit.cowAmountPaise, milkSplit.totalAmountPaise),
        weightedFatOrSnfScaled(cowCols, (c) => c.fat),
        weightedFatOrSnfScaled(cowCols, (c) => c.snf),
        formatPaise(computeWeightedRatePaise(milkSplit.cowAmountPaise, milkSplit.cowLitersMilli)),
      ],
      [
        'BUFFALO',
        milkSplit.buffaloEntries,
        formatMilliLiters(milkSplit.buffaloLitersMilli),
        computePercentageFormatted(milkSplit.buffaloLitersMilli, milkSplit.totalLitersMilli),
        formatPaise(milkSplit.buffaloAmountPaise),
        computePercentageFormatted(milkSplit.buffaloAmountPaise, milkSplit.totalAmountPaise),
        weightedFatOrSnfScaled(bufCols, (c) => c.fat),
        weightedFatOrSnfScaled(bufCols, (c) => c.snf),
        formatPaise(computeWeightedRatePaise(milkSplit.buffaloAmountPaise, milkSplit.buffaloLitersMilli)),
      ],
    ];
    cards = defaultMilkCards();
  } else if (reportType === 'SESSION') {
    const sessions: Array<'MORNING' | 'EVENING'> = ['MORNING', 'EVENING'];
    headers = ['Session', 'Entries', 'Cow Liters', 'Buffalo Liters', 'Total Liters', 'Total Amount (INR)', 'Avg Rate (INR/L)'];
    rows = sessions.map((sess) => {
      const sCols = cols.filter((c) => c.data.session === sess);
      const split = computeMilkSplitTotals(sCols);
      return [
        sess,
        split.totalEntries,
        formatMilliLiters(split.cowLitersMilli),
        formatMilliLiters(split.buffaloLitersMilli),
        formatMilliLiters(split.totalLitersMilli),
        formatPaise(split.totalAmountPaise),
        formatPaise(computeWeightedRatePaise(split.totalAmountPaise, split.totalLitersMilli)),
      ];
    });
    cards = defaultMilkCards();
  } else if (reportType === 'CUSTOMER') {
    const customers = deduplicateSyncedItems(data.customers).filter(
      (c) => !c.meta.deleted && !c.data.isDeleted
    );
    const activeLedger = deduplicateSyncedItems(data.ledgerTransactions).filter(
      (t) => !t.meta.deleted && String(t.data.status || '').toUpperCase() !== 'REVERSED'
    );
    const activeAdvances = deduplicateSyncedItems(data.advances).filter(
      (a) => !a.meta.deleted && !isAdvanceExcluded(a.data.status) && !isAdvanceClosed(a.data.status)
    );
    const activeOrders = deduplicateSyncedItems(data.feedOrders).filter(
      (o) =>
        !o.meta.deleted &&
        !o.data.isDeleted &&
        String(o.data.status || '').toUpperCase() !== 'CANCELLED' &&
        toPaise(o.data.pendingDueAmount) > 0
    );

    let totalOpeningPaise = 0;
    let totalCreditPaise = 0;
    let totalDebitPaise = 0;
    let totalClosingPaise = 0;
    let totalAdvDuePaise = 0;
    let totalFeedDuePaise = 0;

    headers = [
      'Code',
      'Producer Name',
      'Cow L',
      'Buffalo L',
      'Milk Value (INR)',
      'Opening Bal (INR)',
      'Period Credit (INR)',
      'Period Debit (INR)',
      'Closing Bal (INR)',
      'Advance Due (INR)',
      'Feed Due (INR)',
    ];

    rows = customers
      .map((cust) => {
        const custCols = cols.filter((c) =>
          matchesCustomerIdentity(c.data.customerSyncUuid, c.data.customerId, cust, customers)
        );
        const split = computeMilkSplitTotals(custCols);

        const custTx = activeLedger.filter((t) =>
          matchesCustomerIdentity(t.data.customerSyncUuid, t.data.customerId, cust, customers)
        );
        let openingPaise = 0;
        let periodCreditPaise = 0;
        let periodDebitPaise = 0;
        for (const tx of custTx) {
          const d = (tx.data.transactionDate || '').trim();
          const cP = toPaise(tx.data.creditAmount);
          const dP = toPaise(tx.data.debitAmount);
          if (startDate && d && d < startDate) {
            openingPaise += cP - dP;
          } else if (inRange(d)) {
            periodCreditPaise += cP;
            periodDebitPaise += dP;
          }
        }
        const closingPaise = openingPaise + periodCreditPaise - periodDebitPaise;

        const advDuePaise = activeAdvances
          .filter((a) =>
            matchesCustomerIdentity(a.data.customerSyncUuid, a.data.customerId, cust, customers)
          )
          .reduce((s, a) => s + Math.max(0, toPaise(a.data.remainingAmount)), 0);
        const feedDuePaise = activeOrders
          .filter((o) =>
            matchesCustomerIdentity(o.data.customerSyncUuid, o.data.customerId, cust, customers)
          )
          .reduce((s, o) => s + Math.max(0, toPaise(o.data.pendingDueAmount)), 0);

        totalOpeningPaise += openingPaise;
        totalCreditPaise += periodCreditPaise;
        totalDebitPaise += periodDebitPaise;
        totalClosingPaise += closingPaise;
        totalAdvDuePaise += advDuePaise;
        totalFeedDuePaise += feedDuePaise;

        return {
          hasActivity:
            split.totalEntries > 0 ||
            openingPaise !== 0 ||
            periodCreditPaise !== 0 ||
            periodDebitPaise !== 0 ||
            advDuePaise > 0 ||
            feedDuePaise > 0,
          code: cust.data.customerCode,
          row: [
            cust.data.customerCode,
            cust.data.customerName,
            formatMilliLiters(split.cowLitersMilli),
            formatMilliLiters(split.buffaloLitersMilli),
            formatPaise(split.totalAmountPaise),
            formatPaise(openingPaise),
            formatPaise(periodCreditPaise),
            formatPaise(periodDebitPaise),
            formatPaise(closingPaise),
            formatPaise(advDuePaise),
            formatPaise(feedDuePaise),
          ] as (string | number)[],
        };
      })
      .filter((entry) => entry.hasActivity)
      .sort((a, b) => a.code.localeCompare(b.code))
      .map((entry) => entry.row);

    matchingRecordCount = rows.length;
    raw.openingBalancePaise = totalOpeningPaise;
    raw.ledgerCreditPaise = totalCreditPaise;
    raw.ledgerDebitPaise = totalDebitPaise;
    raw.closingBalancePaise = totalClosingPaise;
    raw.advanceOutstandingPaise = totalAdvDuePaise;
    raw.feedCustomerDuePaise = totalFeedDuePaise;

    cards = [
      { label: 'Opening Balance', value: formatInrFromPaise(totalOpeningPaise), subtitle: `Before ${startDate || 'start'}`, accent: 'neutral' },
      { label: 'Period Credit / Debit', value: formatInrFromPaise(totalCreditPaise), subtitle: `Debit: ${formatInrFromPaise(totalDebitPaise)}`, accent: 'cow' },
      { label: 'Closing Balance', value: formatInrFromPaise(totalClosingPaise), subtitle: `As of ${endDate || 'latest'}`, accent: 'primary' },
      { label: 'Open Dues (Adv + Feed)', value: formatInrFromPaise(totalAdvDuePaise + totalFeedDuePaise), subtitle: `Adv: ${formatInrFromPaise(totalAdvDuePaise)} · Feed: ${formatInrFromPaise(totalFeedDuePaise)}`, accent: 'warning' },
    ];
  } else if (reportType === 'FAT_SNF') {
    headers = ['Date', 'Session', 'Code', 'Milk Type', 'Liters', 'FAT %', 'SNF %', 'Rate (INR/L)', 'Amount (INR)'];
    rows = [...cols]
      .sort((a, b) =>
        b.data.collectionDate.localeCompare(a.data.collectionDate) ||
        a.data.session.localeCompare(b.data.session) ||
        a.data.customerCodeSnapshot.localeCompare(b.data.customerCodeSnapshot)
      )
      .map((c) => [
        c.data.collectionDate,
        c.data.session,
        c.data.customerCodeSnapshot,
        c.data.milkType,
        formatMilliLiters(toMilliUnits(c.data.liters)),
        Number(c.data.fat || 0).toFixed(1),
        Number(c.data.snf || 0).toFixed(1),
        formatPaise(toPaise(c.data.ratePerLiter)),
        formatPaise(toPaise(c.data.totalAmount)),
      ]);
    cards = defaultMilkCards();
  } else if (reportType === 'ADVANCES') {
    const advs = deduplicateSyncedItems(data.advances)
      .filter((a) => !a.meta.deleted && inRange(a.data.advanceDate))
      .sort((a, b) => b.data.advanceDate.localeCompare(a.data.advanceDate) || a.data.advanceId - b.data.advanceId);

    const activeSet = advs.filter((a) => !isAdvanceExcluded(a.data.status));
    const issuedPaise = activeSet.reduce((s, a) => s + Math.max(0, toPaise(a.data.originalAmount)), 0);
    const remainingPaise = activeSet
      .filter((a) => !isAdvanceClosed(a.data.status))
      .reduce((s, a) => s + Math.max(0, toPaise(a.data.remainingAmount)), 0);
    const adjustedPaise = Math.max(0, issuedPaise - remainingPaise);

    raw.advanceIssuedPaise = issuedPaise;
    raw.advanceOutstandingPaise = remainingPaise;
    matchingRecordCount = advs.length;

    headers = ['Date', 'Producer Code', 'Purpose', 'Mode', 'Original (INR)', 'Adjusted (INR)', 'Remaining (INR)', 'Status'];
    rows = advs.map((a) => {
      const origP = Math.max(0, toPaise(a.data.originalAmount));
      const remP = isAdvanceExcluded(a.data.status) ? 0 : Math.max(0, toPaise(a.data.remainingAmount));
      const adjP = isAdvanceExcluded(a.data.status) ? 0 : Math.max(0, origP - remP);
      return [
        a.data.advanceDate,
        a.data.customerCodeSnapshot,
        a.data.purpose || 'Advance',
        a.data.paymentMode || 'CASH',
        formatPaise(origP),
        formatPaise(adjP),
        formatPaise(remP),
        a.data.status,
      ];
    });
    cards = [
      { label: 'Records in Window', value: String(advs.length), subtitle: `${activeSet.length} active/adjusted`, accent: 'neutral' },
      { label: 'Total Issued', value: formatInrFromPaise(issuedPaise), accent: 'primary' },
      { label: 'Recovered / Adjusted', value: formatInrFromPaise(adjustedPaise), accent: 'success' },
      { label: 'Remaining Outstanding', value: formatInrFromPaise(remainingPaise), accent: 'warning' },
    ];
  } else if (reportType === 'FEED_OUTSTANDING') {
    const orders = deduplicateSyncedItems(data.feedOrders)
      .filter(
        (o) =>
          !o.meta.deleted &&
          !o.data.isDeleted &&
          String(o.data.status || '').toUpperCase() !== 'CANCELLED' &&
          inRange(o.data.saleDate)
      )
      .sort((a, b) => b.data.saleDate.localeCompare(a.data.saleDate) || a.data.orderId - b.data.orderId);
    const purchases = deduplicateSyncedItems(data.feedPurchases).filter(
      (p) => !p.meta.deleted && !p.data.isDeleted && inRange(p.data.purchaseDate)
    );

    const salesPaise = orders.reduce((s, o) => s + toPaise(o.data.totalAmount), 0);
    const duePaise = orders.reduce((s, o) => s + Math.max(0, toPaise(o.data.pendingDueAmount)), 0);
    const billedPaise = orders.reduce((s, o) => s + Math.max(0, toPaise(o.data.billDeductedAmount)), 0);
    const supplierPendingPaise = purchases.reduce(
      (s, p) => s + Math.max(0, toPaise(p.data.pendingAmount)),
      0
    );
    const purTotalPaise = purchases.reduce((s, p) => s + toPaise(p.data.totalAmount), 0);

    raw.feedSalesPaise = salesPaise;
    raw.feedPurchasesPaise = purTotalPaise;
    raw.feedCustomerDuePaise = duePaise;
    raw.feedSupplierPendingPaise = supplierPendingPaise;
    matchingRecordCount = orders.length;

    headers = [
      'Sale Date',
      'Order #',
      'Producer Code',
      'Total (INR)',
      'Paid at Sale (INR)',
      'Paid Later (INR)',
      'Bill Deducted (INR)',
      'Pending Due (INR)',
      'Mode',
      'Status',
    ];
    rows = orders.map((o) => [
      o.data.saleDate,
      o.data.orderNumber,
      o.data.customerCodeSnapshot,
      formatPaise(toPaise(o.data.totalAmount)),
      formatPaise(toPaise(o.data.paidAtSaleAmount)),
      formatPaise(toPaise(o.data.paidLaterAmount)),
      formatPaise(toPaise(o.data.billDeductedAmount)),
      formatPaise(toPaise(o.data.pendingDueAmount)),
      o.data.settlementMode,
      o.data.status,
    ]);
    cards = [
      { label: 'Feed Sales (Window)', value: formatInrFromPaise(salesPaise), subtitle: `${orders.length} order(s)`, accent: 'primary' },
      { label: 'Deducted in Bills', value: formatInrFromPaise(billedPaise), accent: 'success' },
      { label: 'Customer Feed Due', value: formatInrFromPaise(duePaise), accent: 'warning' },
      { label: 'Supplier Pending (Window)', value: formatInrFromPaise(supplierPendingPaise), subtitle: `Purchases: ${formatInrFromPaise(purTotalPaise)}`, accent: 'danger' },
    ];
  } else if (reportType === 'FEED') {
    const products = deduplicateSyncedItems(data.feedProducts)
      .filter((p) => !p.meta.deleted && !p.data.isDeleted)
      .sort((a, b) => a.data.productCode.localeCompare(b.data.productCode));
    let inventoryCostPaise = 0;
    let lowStockCount = 0;
    for (const p of products) {
      const qtyMilli = Math.max(0, toMilliUnits(p.data.stockQuantity));
      const costPaise = Math.max(0, toPaise(p.data.purchasePrice));
      inventoryCostPaise += roundDivideHalfUp(qtyMilli * costPaise, 1000);
      if (p.data.stockQuantity <= p.data.lowStockThreshold) lowStockCount += 1;
    }
    const supplierPendingPaise = deduplicateSyncedItems(data.feedPurchases)
      .filter((p) => !p.meta.deleted && !p.data.isDeleted)
      .reduce((s, p) => s + Math.max(0, toPaise(p.data.pendingAmount)), 0);
    const customerDuePaise = deduplicateSyncedItems(data.feedOrders)
      .filter((o) => !o.meta.deleted && !o.data.isDeleted && String(o.data.status || '').toUpperCase() !== 'CANCELLED')
      .reduce((s, o) => s + Math.max(0, toPaise(o.data.pendingDueAmount)), 0);

    raw.feedSupplierPendingPaise = supplierPendingPaise;
    raw.feedCustomerDuePaise = customerDuePaise;
    matchingRecordCount = products.length;

    headers = ['Product Code', 'Name', 'Unit', 'Stock Qty', 'Purchase Price (INR)', 'Selling Price (INR)', 'Stock Value (INR)', 'Status'];
    rows = products.map((p) => {
      const qtyMilli = Math.max(0, toMilliUnits(p.data.stockQuantity));
      const costPaise = Math.max(0, toPaise(p.data.purchasePrice));
      const valPaise = roundDivideHalfUp(qtyMilli * costPaise, 1000);
      const low = p.data.stockQuantity <= p.data.lowStockThreshold;
      return [
        p.data.productCode,
        p.data.productName,
        p.data.unit,
        formatMilliLiters(qtyMilli),
        formatPaise(costPaise),
        formatPaise(toPaise(p.data.sellingPrice)),
        formatPaise(valPaise),
        low ? 'LOW STOCK' : 'IN STOCK',
      ];
    });
    cards = [
      { label: 'Active Products', value: String(products.length), subtitle: `${lowStockCount} low stock`, accent: lowStockCount > 0 ? 'danger' : 'neutral' },
      { label: 'Stock Value (Cost)', value: formatInrFromPaise(inventoryCostPaise), accent: 'primary' },
      { label: 'Customer Feed Due', value: formatInrFromPaise(customerDuePaise), accent: 'warning' },
      { label: 'Supplier Pending', value: formatInrFromPaise(supplierPendingPaise), accent: 'danger' },
    ];
  } else if (reportType === 'BILLS') {
    const slips = deduplicateSyncedItems(data.salarySlips)
      .filter((s) => !s.meta.deleted && inRange(s.data.periodEndDate))
      .sort((a, b) => b.data.periodEndDate.localeCompare(a.data.periodEndDate) || a.data.slipNumber.localeCompare(b.data.slipNumber));

    let grossPaise = 0;
    let advDedPaise = 0;
    let feedDedPaise = 0;
    let netPaise = 0;
    let totalLitersMilli = 0;

    headers = [
      'Slip #',
      'Producer Code',
      'Period Start',
      'Period End',
      'Milk Type',
      'Entries',
      'Liters',
      'Gross Milk (INR)',
      'Advance Ded. (INR)',
      'Feed Ded. (INR)',
      'Net Payable (INR)',
    ];
    rows = slips.map((s) => {
      const g = toPaise(s.data.milkAmountText);
      const a = toPaise(s.data.advancesAdjustedText);
      const f = toPaise(s.data.deductionsText);
      const n = toPaise(s.data.netPayableText);
      const lM = toMilliUnits(s.data.totalLiters);
      grossPaise += g;
      advDedPaise += a;
      feedDedPaise += f;
      netPaise += n;
      totalLitersMilli += lM;
      return [
        s.data.slipNumber,
        s.data.customerCodeSnapshot,
        s.data.periodStartDate,
        s.data.periodEndDate,
        s.data.milkType,
        s.data.totalEntries,
        formatMilliLiters(lM),
        formatPaise(g),
        formatPaise(a),
        formatPaise(f),
        formatPaise(n),
      ];
    });

    raw.billsGrossPaise = grossPaise;
    raw.billsAdvanceDedPaise = advDedPaise;
    raw.billsFeedDedPaise = feedDedPaise;
    raw.billsNetPayablePaise = netPaise;
    raw.totalLitersMilli = totalLitersMilli;
    matchingRecordCount = slips.length;

    cards = [
      { label: 'Bills in Window', value: String(slips.length), subtitle: `${formatMilliLiters(totalLitersMilli)} L`, accent: 'neutral' },
      { label: 'Gross Milk Amount', value: formatInrFromPaise(grossPaise), accent: 'cow' },
      { label: 'Total Deductions', value: formatInrFromPaise(advDedPaise + feedDedPaise), subtitle: `Adv: ${formatInrFromPaise(advDedPaise)} · Feed: ${formatInrFromPaise(feedDedPaise)}`, accent: 'warning' },
      { label: 'Net Payable', value: formatInrFromPaise(netPaise), accent: 'primary' },
    ];
  } else if (reportType === 'PAYMENTS_DEDUCTIONS') {
    const txs = deduplicateSyncedItems(data.ledgerTransactions)
      .filter((t) => !t.meta.deleted && inRange(t.data.transactionDate))
      .sort((a, b) => b.data.transactionDate.localeCompare(a.data.transactionDate) || b.data.transactionId - a.data.transactionId);

    const posted = computeLedgerTotalsPaise(txs);
    const reversedCount = txs.filter((t) => String(t.data.status || '').toUpperCase() === 'REVERSED').length;

    raw.ledgerCreditPaise = posted.totalCreditPaise;
    raw.ledgerDebitPaise = posted.totalDebitPaise;
    raw.ledgerNetPaise = posted.netPaise;
    matchingRecordCount = txs.length;

    headers = ['Date', 'Producer Code', 'Type', 'Mode', 'Reference', 'Credit (INR)', 'Debit (INR)', 'Status'];
    rows = txs.map((t) => [
      t.data.transactionDate,
      t.data.customerCodeSnapshot,
      t.data.transactionType,
      t.data.paymentMode || '—',
      t.data.referenceNumber || '—',
      formatPaise(toPaise(t.data.creditAmount)),
      formatPaise(toPaise(t.data.debitAmount)),
      t.data.status,
    ]);
    cards = [
      { label: 'Posted Credit', value: formatInrFromPaise(posted.totalCreditPaise), subtitle: `${txs.length - reversedCount} active txns`, accent: 'success' },
      { label: 'Posted Debit / Deductions', value: formatInrFromPaise(posted.totalDebitPaise), accent: 'danger' },
      { label: 'Net Movement', value: formatInrFromPaise(posted.netPaise), accent: 'primary' },
      { label: 'Reversed (Excluded)', value: String(reversedCount), subtitle: 'Preserved for audit trail', accent: 'neutral' },
    ];
  } else if (reportType === 'FINANCE') {
    const inc = deduplicateSyncedItems(data.incomes).filter(
      (i) =>
        !i.meta.deleted &&
        !i.data.isDeleted &&
        String(i.data.transactionStatus || '').toUpperCase() !== 'REVERSED' &&
        inRange(i.data.incomeDate)
    );
    const exp = deduplicateSyncedItems(data.expenses)
      .filter((e) => !e.meta.deleted && !e.data.isDeleted && inRange(e.data.expenseDate));

    let totalIncomePaise = 0;
    let milkSalesPaise = 0;
    for (const i of inc) {
      const a = toPaise(i.data.amount);
      totalIncomePaise += a;
      if (i.data.incomeCategory === 'MILK_SALES') milkSalesPaise += a;
    }
    const totalExpensePaise = exp.reduce((s, e) => s + toPaise(e.data.amount), 0);
    const netFinancePaise = totalIncomePaise - totalExpensePaise;

    raw.totalIncomePaise = totalIncomePaise;
    raw.milkSalesIncomePaise = milkSalesPaise;
    raw.totalExpensePaise = totalExpensePaise;
    raw.netPnLPaise = netFinancePaise;
    matchingRecordCount = inc.length + exp.length;

    headers = ['Date', 'Type', 'Category', 'Title', 'Mode', 'Amount (INR)'];
    rows = [
      ...inc.map((i) => ({
        date: i.data.incomeDate,
        title: i.data.incomeTitle,
        row: [i.data.incomeDate, 'INCOME', i.data.incomeCategory, i.data.incomeTitle, i.data.paymentMode, formatPaise(toPaise(i.data.amount))] as (string | number)[],
      })),
      ...exp.map((e) => ({
        date: e.data.expenseDate,
        title: e.data.title,
        row: [e.data.expenseDate, 'EXPENSE', e.data.category, e.data.title, e.data.paymentMode, formatPaise(toPaise(e.data.amount))] as (string | number)[],
      })),
    ]
      .sort((a, b) => b.date.localeCompare(a.date) || a.title.localeCompare(b.title))
      .map((x) => x.row);

    cards = [
      { label: 'Total Income', value: formatInrFromPaise(totalIncomePaise), subtitle: `Milk Sales: ${formatInrFromPaise(milkSalesPaise)}`, accent: 'success' },
      { label: 'Total Expenses', value: formatInrFromPaise(totalExpensePaise), subtitle: `${exp.length} expense item(s)`, accent: 'danger' },
      { label: 'Net Cash Margin', value: formatInrFromPaise(netFinancePaise), subtitle: 'Excludes milk payout & feed', accent: netFinancePaise >= 0 ? 'primary' : 'danger' },
      { label: 'Entries', value: String(matchingRecordCount), subtitle: `${inc.length} income · ${exp.length} expense`, accent: 'neutral' },
    ];
  } else {
    // PNL — matches DashboardPage & MilkSalesFinancePage exact integer-paise formulas.
    const inc = deduplicateSyncedItems(data.incomes).filter(
      (i) =>
        !i.meta.deleted &&
        !i.data.isDeleted &&
        String(i.data.transactionStatus || '').toUpperCase() !== 'REVERSED' &&
        inRange(i.data.incomeDate)
    );
    const exp = deduplicateSyncedItems(data.expenses).filter(
      (e) => !e.meta.deleted && !e.data.isDeleted && inRange(e.data.expenseDate)
    );
    const orders = deduplicateSyncedItems(data.feedOrders).filter(
      (o) =>
        !o.meta.deleted &&
        !o.data.isDeleted &&
        String(o.data.status || '').toUpperCase() !== 'CANCELLED' &&
        inRange(o.data.saleDate)
    );
    const purchases = deduplicateSyncedItems(data.feedPurchases).filter(
      (p) => !p.meta.deleted && !p.data.isDeleted && inRange(p.data.purchaseDate)
    );

    let totalIncomePaise = 0;
    let milkSalesPaise = 0;
    for (const i of inc) {
      const a = toPaise(i.data.amount);
      totalIncomePaise += a;
      if (i.data.incomeCategory === 'MILK_SALES') milkSalesPaise += a;
    }
    const otherIncomePaise = totalIncomePaise - milkSalesPaise;
    const totalExpensePaise = exp.reduce((s, e) => s + toPaise(e.data.amount), 0);
    const feedSalesPaise = orders.reduce((s, o) => s + toPaise(o.data.totalAmount), 0);
    const feedPurchasesPaise = purchases.reduce((s, p) => s + toPaise(p.data.totalAmount), 0);

    const totalRevenuePaise = totalIncomePaise + feedSalesPaise;
    const totalCostPaise = milkSplit.totalAmountPaise + totalExpensePaise + feedPurchasesPaise;
    const operatingPnLPaise = totalIncomePaise - (milkSplit.totalAmountPaise + totalExpensePaise);
    const netPnLPaise = totalRevenuePaise - totalCostPaise;

    raw.totalIncomePaise = totalIncomePaise;
    raw.milkSalesIncomePaise = milkSalesPaise;
    raw.totalExpensePaise = totalExpensePaise;
    raw.feedSalesPaise = feedSalesPaise;
    raw.feedPurchasesPaise = feedPurchasesPaise;
    raw.operatingPnLPaise = operatingPnLPaise;
    raw.netPnLPaise = netPnLPaise;
    matchingRecordCount = cols.length + inc.length + exp.length + orders.length + purchases.length;

    headers = ['Line Item', 'Category', 'Amount (INR)'];
    rows = [
      ['Milk Sales Income', 'REVENUE', formatPaise(milkSalesPaise)],
      ['Other Dairy Income', 'REVENUE', formatPaise(otherIncomePaise)],
      ['Animal Feed Sales', 'REVENUE', formatPaise(feedSalesPaise)],
      ['Total Revenue', 'SUBTOTAL_REVENUE', formatPaise(totalRevenuePaise)],
      ['Cow Milk Payout', 'COST', formatPaise(milkSplit.cowAmountPaise)],
      ['Buffalo Milk Payout', 'COST', formatPaise(milkSplit.buffaloAmountPaise)],
      ['Operating Expenses & Salaries', 'COST', formatPaise(totalExpensePaise)],
      ['Animal Feed Purchases', 'COST', formatPaise(feedPurchasesPaise)],
      ['Total Cost', 'SUBTOTAL_COST', formatPaise(totalCostPaise)],
      ['Operating P&L (Excl. Feed)', 'PROFIT_LOSS', formatPaise(operatingPnLPaise)],
      ['Net Dairy Profit / Loss (Incl. Feed)', 'PROFIT_LOSS', formatPaise(netPnLPaise)],
    ];

    cards = [
      { label: 'Total Revenue', value: formatInrFromPaise(totalRevenuePaise), subtitle: `Income ${formatInrFromPaise(totalIncomePaise)} + Feed ${formatInrFromPaise(feedSalesPaise)}`, accent: 'success' },
      { label: 'Total Cost', value: formatInrFromPaise(totalCostPaise), subtitle: `Milk ${formatInrFromPaise(milkSplit.totalAmountPaise)} + OpEx + Feed Pur.`, accent: 'danger' },
      { label: 'Operating P&L (Excl. Feed)', value: formatInrFromPaise(operatingPnLPaise), accent: operatingPnLPaise >= 0 ? 'cow' : 'danger' },
      { label: 'Net Dairy P&L (Incl. Feed)', value: formatInrFromPaise(netPnLPaise), subtitle: netPnLPaise >= 0 ? 'Net Profit' : 'Net Loss', accent: netPnLPaise >= 0 ? 'success' : 'danger' },
    ];
  }

  return {
    reportType,
    title: REPORT_TITLES[reportType],
    startDate,
    endDate,
    headers,
    rows,
    cards,
    summaryTotals: cards.map((c) => ({ label: c.label, value: c.value })),
    matchingRecordCount,
    dateError: null,
    rawTotals: raw,
  };
}

/**
 * Pure strict CSV cell escaping that neutralizes formula injection (even with leading whitespace)
 * and strips embedded newlines. Safe for Node unit tests and UTF-8 Marathi/English text.
 */
export function escapeCsvCellStrict(value: unknown): string {
  const str = String(value ?? '');
  const flattened = str.replace(/[\r\n]+/g, ' ');
  const neutralized = /^[\s]*[=+\-@\t\r]/.test(flattened) ? `'${flattened}` : flattened;
  return `"${neutralized.replace(/"/g, '""')}"`;
}

const SENSITIVE_EXPORT_HEADER_RE =
  /\b(password|passcode|passwd|hash|salt|token|secret|session|credential|authuid|uid|mobile|phone|email)\b/i;

export function isSensitiveExportHeader(header: string): boolean {
  return SENSITIVE_EXPORT_HEADER_RE.test(header);
}

export interface CsvExportMetadata {
  dairyName: string;
  generatedAtIso: string;
  completeness?: FinancialCompletenessStatus | null;
}

/**
 * Builds a complete, UTF-8 BOM-prefixed CSV string including metadata headers,
 * selected date range, completeness status, summary totals matching the displayed UI,
 * formula-injection protection, and sensitive-header stripping.
 */
export function buildReportCsvContent(
  report: ComputedReportResult,
  meta: CsvExportMetadata
): string {
  const allowedIndices: number[] = [];
  const safeHeaders: string[] = [];
  report.headers.forEach((h, idx) => {
    if (!isSensitiveExportHeader(h)) {
      allowedIndices.push(idx);
      safeHeaders.push(h);
    }
  });

  const enc = (row: unknown[]) => row.map(escapeCsvCellStrict).join(',');
  const lines: string[] = [
    enc(['Report', report.title]),
    enc(['Dairy', meta.dairyName]),
    enc(['Date Range', `${report.startDate || 'ALL'} to ${report.endDate || 'ALL'}`]),
    enc(['Generated At', meta.generatedAtIso]),
    enc(['Data Completeness', formatCompletenessStatusText(meta.completeness)]),
    enc(['Matching Rows', report.matchingRecordCount]),
    ...report.summaryTotals.map((s) => enc([`Summary — ${s.label}`, s.value])),
    enc([]),
    enc(safeHeaders),
  ];

  for (const r of report.rows) {
    lines.push(enc(allowedIndices.map((idx) => r[idx])));
  }

  return '\uFEFF' + lines.join('\r\n');
}

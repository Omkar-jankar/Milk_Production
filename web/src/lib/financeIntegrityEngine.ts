import type {
  Customer,
  DairyExpense,
  DairyIncome,
  LedgerTransaction,
  MilkCollection,
  RateChart,
  RateEntry,
  SyncedItem,
} from '../types.ts';
import {
  formatPaise,
  MAX_FIRESTORE_ATOMIC_WRITES,
  roundDivideHalfUp,
  toPaise,
  type AuditHistoryDraft,
  type SyncWriteEntry,
} from './billEngine.ts';
import { matchesCustomerIdentity } from './customerPortalPolicy.ts';
import { generateCollisionSafeCode, generateCollisionSafeNumericId } from './idGenerator.ts';

export interface LedgerTotals {
  totalCreditPaise: number;
  totalDebitPaise: number;
  netPaise: number;
  totalCredit: number;
  totalDebit: number;
  net: number;
}

export function computeLedgerTotalsPaise(
  txns: ReadonlyArray<SyncedItem<LedgerTransaction>>
): LedgerTotals {
  let totalCreditPaise = 0;
  let totalDebitPaise = 0;
  for (const item of txns) {
    if (item.meta.deleted) continue;
    if (String(item.data.status || '').toUpperCase() === 'REVERSED') continue;
    totalCreditPaise += toPaise(item.data.creditAmount);
    totalDebitPaise += toPaise(item.data.debitAmount);
  }
  const netPaise = totalCreditPaise - totalDebitPaise;
  return {
    totalCreditPaise,
    totalDebitPaise,
    netPaise,
    totalCredit: totalCreditPaise / 100,
    totalDebit: totalDebitPaise / 100,
    net: netPaise / 100,
  };
}

export interface MilkSalesFinanceTotals {
  totalIncomePaise: number;
  totalMilkSalesPaise: number;
  totalExpensePaise: number;
  totalMilkCostPaise: number;
  totalExpensePlusMilkCostPaise: number;
  netPaise: number;
  totalIncomeFormatted: string;
  totalMilkSalesFormatted: string;
  totalExpenseFormatted: string;
  totalMilkCostFormatted: string;
  totalExpensePlusMilkCostFormatted: string;
  netFormatted: string;
}

export function computeMilkSalesFinanceTotalsPaise(
  incomes: ReadonlyArray<SyncedItem<DairyIncome>>,
  expenses: ReadonlyArray<SyncedItem<DairyExpense>>,
  collections: ReadonlyArray<SyncedItem<MilkCollection>>
): MilkSalesFinanceTotals {
  let totalIncomePaise = 0;
  let totalMilkSalesPaise = 0;
  for (const inc of incomes) {
    if (inc.meta.deleted || inc.data.isDeleted) continue;
    if (String(inc.data.transactionStatus || '').toUpperCase() === 'REVERSED') continue;
    const amt = toPaise(inc.data.amount);
    totalIncomePaise += amt;
    if (inc.data.incomeCategory === 'MILK_SALES') {
      totalMilkSalesPaise += amt;
    }
  }

  let totalExpensePaise = 0;
  for (const exp of expenses) {
    if (exp.meta.deleted || exp.data.isDeleted) continue;
    totalExpensePaise += toPaise(exp.data.amount);
  }

  let totalMilkCostPaise = 0;
  for (const col of collections) {
    if (col.meta.deleted || col.data.isDeleted || col.data.isReversed) continue;
    totalMilkCostPaise += toPaise(col.data.totalAmount);
  }

  const totalExpensePlusMilkCostPaise = totalExpensePaise + totalMilkCostPaise;
  const netPaise = totalIncomePaise - totalExpensePlusMilkCostPaise;

  return {
    totalIncomePaise,
    totalMilkSalesPaise,
    totalExpensePaise,
    totalMilkCostPaise,
    totalExpensePlusMilkCostPaise,
    netPaise,
    totalIncomeFormatted: formatPaise(totalIncomePaise),
    totalMilkSalesFormatted: formatPaise(totalMilkSalesPaise),
    totalExpenseFormatted: formatPaise(totalExpensePaise),
    totalMilkCostFormatted: formatPaise(totalMilkCostPaise),
    totalExpensePlusMilkCostFormatted: formatPaise(totalExpensePlusMilkCostPaise),
    netFormatted: formatPaise(netPaise),
  };
}

function defaultUuid(prefix: string): string {
  const g = globalThis as { crypto?: { randomUUID?: () => string } };
  const rand =
    g.crypto?.randomUUID?.().replace(/-/g, '').slice(0, 10) ??
    Math.random().toString(16).slice(2, 12).padEnd(10, '0');
  return `${prefix}_${Date.now()}_${rand}`;
}

export interface AtomicSinglePlan {
  writes: SyncWriteEntry[];
  audit: AuditHistoryDraft;
}

export interface CreateLedgerEntryPlanInput {
  customer: SyncedItem<Customer>;
  allCustomers?: ReadonlyArray<SyncedItem<Customer>>;
  existingTransactions: ReadonlyArray<SyncedItem<LedgerTransaction>>;
  transactionDate: string;
  paymentType: string;
  paymentMode: string;
  direction: 'DEBIT' | 'CREDIT';
  amountRaw: string | number;
  description?: string;
  referenceNumber?: string | null;
  syncUuid?: string;
  nowMillis?: number;
  numericIdFactory?: () => number;
}

export function buildCreateLedgerEntryPlan(
  input: CreateLedgerEntryPlanInput
): AtomicSinglePlan & { ledgerEntry: LedgerTransaction } {
  if (input.customer.meta.deleted || input.customer.data.isDeleted) {
    throw new Error('Selected producer is inactive or deleted.');
  }
  const amountPaise = toPaise(input.amountRaw);
  if (!Number.isSafeInteger(amountPaise) || amountPaise <= 0) {
    throw new Error('Enter a valid positive ledger amount.');
  }
  const cleanDate = (input.transactionDate || '').trim();
  if (!/^\d{4}-\d{2}-\d{2}$/.test(cleanDate)) {
    throw new Error('Enter a valid transaction date (YYYY-MM-DD).');
  }

  const nowMillis = input.nowMillis ?? Date.now();
  const syncUuid = (input.syncUuid || defaultUuid('LED')).trim();
  if (input.existingTransactions.some((t) => t.meta.syncUuid === syncUuid)) {
    throw new Error(`Duplicate ledger transaction detected (${syncUuid}).`);
  }

  const cleanRef = input.referenceNumber?.trim() || null;
  if (
    cleanRef &&
    input.existingTransactions.some(
      (t) =>
        !t.meta.deleted &&
        String(t.data.status || '').toUpperCase() !== 'REVERSED' &&
        matchesCustomerIdentity(t.data.customerSyncUuid, t.data.customerId, input.customer, input.allCustomers) &&
        (t.data.referenceNumber || '').trim().toLowerCase() === cleanRef.toLowerCase()
    )
  ) {
    throw new Error(
      `Duplicate ledger reference "${cleanRef}" already exists for ${input.customer.data.customerCode}.`
    );
  }

  const usedIds = new Set(input.existingTransactions.map((t) => t.data.transactionId));
  let transactionId = input.numericIdFactory
    ? input.numericIdFactory()
    : generateCollisionSafeNumericId(nowMillis);
  if (!Number.isSafeInteger(transactionId) || transactionId <= 0 || usedIds.has(transactionId)) {
    throw new Error(`Duplicate or invalid ledger transactionId (${transactionId}).`);
  }

  const formattedAmount = formatPaise(amountPaise);
  const transactionType = input.direction === 'DEBIT' ? 'PAYMENT' : 'MILK_CREDIT';
  const ledgerEntry: LedgerTransaction = {
    transactionId,
    customerId: input.customer.data.customerId,
    customerSyncUuid: input.customer.meta.syncUuid,
    customerCodeSnapshot: input.customer.data.customerCode,
    transactionDate: cleanDate,
    transactionType,
    creditAmount: input.direction === 'CREDIT' ? formattedAmount : '0.00',
    debitAmount: input.direction === 'DEBIT' ? formattedAmount : '0.00',
    description:
      input.description?.trim() ||
      `${input.paymentType} ${input.direction === 'DEBIT' ? 'Payment' : 'Credit'}`,
    referenceNumber: cleanRef,
    paymentMode: input.paymentMode,
    paymentType: input.paymentType,
    status: 'ACTIVE',
    recordVersion: 1,
    syncUuid,
    updatedAt: nowMillis,
  };

  return {
    ledgerEntry,
    writes: [
      {
        entityType: 'LEDGER_TRANSACTION',
        localRecordId: transactionId,
        syncUuid,
        operationType: 'CREATE',
        payload: ledgerEntry as unknown as Record<string, unknown>,
        recordVersion: 1,
        financialProtected: true,
      },
    ],
    audit: {
      moduleName: 'LEDGER',
      recordId: String(transactionId),
      actionType: 'CREATE',
      diffSummary: `${input.customer.data.customerCode} · ${transactionType} · ₹${formattedAmount}`,
      newValue: JSON.stringify({
        syncUuid,
        transactionId,
        customerCode: input.customer.data.customerCode,
        transactionDate: cleanDate,
        transactionType,
        creditAmount: ledgerEntry.creditAmount,
        debitAmount: ledgerEntry.debitAmount,
        paymentMode: input.paymentMode,
        paymentType: input.paymentType,
        referenceNumber: cleanRef,
        status: 'ACTIVE',
      }),
    },
  };
}

export function buildReverseLedgerEntryPlan(
  item: SyncedItem<LedgerTransaction>,
  nowMillis: number = Date.now()
): AtomicSinglePlan & { reversedEntry: LedgerTransaction } {
  if (item.meta.deleted) {
    throw new Error('Cannot reverse a deleted ledger transaction.');
  }
  if (String(item.data.status || '').toUpperCase() === 'REVERSED') {
    throw new Error('This ledger transaction is already reversed.');
  }
  const nextVer = item.meta.recordVersion + 1;
  const reversedEntry: LedgerTransaction = {
    ...item.data,
    status: 'REVERSED',
    recordVersion: nextVer,
    updatedAt: nowMillis,
  };

  return {
    reversedEntry,
    writes: [
      {
        entityType: 'LEDGER_TRANSACTION',
        localRecordId: item.data.transactionId,
        syncUuid: item.meta.syncUuid,
        operationType: 'REVERSE_OR_CORRECT',
        payload: reversedEntry as unknown as Record<string, unknown>,
        recordVersion: nextVer,
        financialProtected: true,
        existingMeta: item.meta,
      },
    ],
    audit: {
      moduleName: 'LEDGER',
      recordId: String(item.data.transactionId),
      actionType: 'REVERSE',
      diffSummary: `Reversed ${item.data.transactionType} for ${item.data.customerCodeSnapshot}`,
      previousValue: JSON.stringify({
        syncUuid: item.meta.syncUuid,
        transactionId: item.data.transactionId,
        status: item.data.status,
        creditAmount: item.data.creditAmount,
        debitAmount: item.data.debitAmount,
      }),
      newValue: JSON.stringify({
        syncUuid: item.meta.syncUuid,
        transactionId: item.data.transactionId,
        status: 'REVERSED',
        creditAmount: reversedEntry.creditAmount,
        debitAmount: reversedEntry.debitAmount,
      }),
    },
  };
}

export interface CreateIncomePlanInput {
  existingIncomes: ReadonlyArray<SyncedItem<DairyIncome>>;
  incomeTitle: string;
  incomeCategory: string;
  amountRaw: string | number;
  incomeDate: string;
  paymentMode: string;
  receivedFrom?: string | null;
  description?: string | null;
  actorName: string;
  syncUuid?: string;
  incomeNumber?: string;
  nowMillis?: number;
  numericIdFactory?: () => number;
}

export function buildCreateIncomePlan(
  input: CreateIncomePlanInput
): AtomicSinglePlan & { income: DairyIncome } {
  const cleanTitle = (input.incomeTitle || '').trim();
  if (!cleanTitle) {
    throw new Error('Income title is required.');
  }
  const amountPaise = toPaise(input.amountRaw);
  if (!Number.isSafeInteger(amountPaise) || amountPaise <= 0) {
    throw new Error('Enter a valid positive income amount.');
  }
  const cleanDate = (input.incomeDate || '').trim();
  if (!/^\d{4}-\d{2}-\d{2}$/.test(cleanDate)) {
    throw new Error('Enter a valid income date (YYYY-MM-DD).');
  }

  const nowMillis = input.nowMillis ?? Date.now();
  const syncUuid = (input.syncUuid || defaultUuid('INC')).trim();
  const incomeNumber = (input.incomeNumber || generateCollisionSafeCode('INC', nowMillis)).trim();
  const cleanFrom = input.receivedFrom?.trim() || null;
  const cleanDesc = input.description?.trim() || null;

  if (input.existingIncomes.some((i) => i.meta.syncUuid === syncUuid)) {
    throw new Error(`Duplicate income submission detected (${syncUuid}).`);
  }
  if (
    input.existingIncomes.some(
      (i) =>
        !i.meta.deleted &&
        !i.data.isDeleted &&
        i.data.incomeNumber.trim().toUpperCase() === incomeNumber.toUpperCase()
    )
  ) {
    throw new Error(`Duplicate income number detected (${incomeNumber}).`);
  }

  const dupTuple = input.existingIncomes.find(
    (i) =>
      !i.meta.deleted &&
      !i.data.isDeleted &&
      i.data.incomeDate === cleanDate &&
      i.data.incomeCategory === input.incomeCategory &&
      i.data.paymentMode === input.paymentMode &&
      i.data.incomeTitle.trim().toLowerCase() === cleanTitle.toLowerCase() &&
      toPaise(i.data.amount) === amountPaise &&
      (i.data.receivedFrom || '').trim().toLowerCase() === (cleanFrom || '').toLowerCase() &&
      (i.data.description || '').trim().toLowerCase() === (cleanDesc || '').toLowerCase()
  );
  if (dupTuple) {
    throw new Error(
      `Duplicate income entry already exists (${dupTuple.data.incomeNumber}). Modify details or description if this is a separate transaction.`
    );
  }

  const usedIds = new Set(input.existingIncomes.map((i) => i.data.incomeId));
  const incomeId = input.numericIdFactory
    ? input.numericIdFactory()
    : generateCollisionSafeNumericId(nowMillis);
  if (!Number.isSafeInteger(incomeId) || incomeId <= 0 || usedIds.has(incomeId)) {
    throw new Error(`Duplicate or invalid incomeId (${incomeId}).`);
  }

  const formattedAmount = formatPaise(amountPaise);
  const income: DairyIncome = {
    incomeId,
    incomeNumber,
    incomeTitle: cleanTitle,
    incomeCategory: input.incomeCategory,
    amount: formattedAmount,
    incomeDate: cleanDate,
    paymentMode: input.paymentMode,
    receivedFrom: cleanFrom,
    description: cleanDesc,
    transactionStatus: 'COMPLETED',
    isDeleted: false,
    createdBy: input.actorName,
    updatedBy: input.actorName,
    recordVersion: 1,
    syncUuid,
    updatedAt: nowMillis,
  };

  return {
    income,
    writes: [
      {
        entityType: 'DAIRY_INCOME',
        localRecordId: incomeId,
        syncUuid,
        operationType: 'CREATE',
        payload: income as unknown as Record<string, unknown>,
        recordVersion: 1,
        financialProtected: true,
      },
    ],
    audit: {
      moduleName: 'FINANCE',
      recordId: income.incomeNumber,
      actionType: 'CREATE_INCOME',
      diffSummary: `${income.incomeCategory} · ${income.incomeTitle} · ₹${formattedAmount}`,
      newValue: JSON.stringify({
        syncUuid,
        incomeId,
        incomeNumber: income.incomeNumber,
        incomeCategory: income.incomeCategory,
        incomeDate: income.incomeDate,
        amount: formattedAmount,
        paymentMode: income.paymentMode,
        status: income.transactionStatus,
      }),
    },
  };
}

export interface CreateExpensePlanInput {
  existingExpenses: ReadonlyArray<SyncedItem<DairyExpense>>;
  title: string;
  category: string;
  amountRaw: string | number;
  expenseDate: string;
  paymentMode: string;
  paidTo?: string | null;
  remarks?: string | null;
  actorName: string;
  syncUuid?: string;
  expenseNumber?: string;
  nowMillis?: number;
  numericIdFactory?: () => number;
}

export function buildCreateExpensePlan(
  input: CreateExpensePlanInput
): AtomicSinglePlan & { expense: DairyExpense } {
  const cleanTitle = (input.title || '').trim();
  if (!cleanTitle) {
    throw new Error('Expense title is required.');
  }
  const amountPaise = toPaise(input.amountRaw);
  if (!Number.isSafeInteger(amountPaise) || amountPaise <= 0) {
    throw new Error('Enter a valid positive expense amount.');
  }
  const cleanDate = (input.expenseDate || '').trim();
  if (!/^\d{4}-\d{2}-\d{2}$/.test(cleanDate)) {
    throw new Error('Enter a valid expense date (YYYY-MM-DD).');
  }

  const nowMillis = input.nowMillis ?? Date.now();
  const syncUuid = (input.syncUuid || defaultUuid('EXP')).trim();
  const expenseNumber = (input.expenseNumber || generateCollisionSafeCode('EXP', nowMillis)).trim();
  const cleanPaidTo = input.paidTo?.trim() || null;
  const cleanRemarks = input.remarks?.trim() || null;

  if (input.existingExpenses.some((e) => e.meta.syncUuid === syncUuid)) {
    throw new Error(`Duplicate expense submission detected (${syncUuid}).`);
  }
  if (
    input.existingExpenses.some(
      (e) =>
        !e.meta.deleted &&
        !e.data.isDeleted &&
        e.data.expenseNumber.trim().toUpperCase() === expenseNumber.toUpperCase()
    )
  ) {
    throw new Error(`Duplicate expense number detected (${expenseNumber}).`);
  }

  const dupTuple = input.existingExpenses.find(
    (e) =>
      !e.meta.deleted &&
      !e.data.isDeleted &&
      e.data.expenseDate === cleanDate &&
      e.data.category === input.category &&
      e.data.paymentMode === input.paymentMode &&
      e.data.title.trim().toLowerCase() === cleanTitle.toLowerCase() &&
      toPaise(e.data.amount) === amountPaise &&
      (e.data.paidTo || '').trim().toLowerCase() === (cleanPaidTo || '').toLowerCase() &&
      (e.data.remarks || '').trim().toLowerCase() === (cleanRemarks || '').toLowerCase()
  );
  if (dupTuple) {
    throw new Error(
      `Duplicate expense entry already exists (${dupTuple.data.expenseNumber}). Modify details or remarks if this is a separate transaction.`
    );
  }

  const usedIds = new Set(input.existingExpenses.map((e) => e.data.expenseId));
  const expenseId = input.numericIdFactory
    ? input.numericIdFactory()
    : generateCollisionSafeNumericId(nowMillis);
  if (!Number.isSafeInteger(expenseId) || expenseId <= 0 || usedIds.has(expenseId)) {
    throw new Error(`Duplicate or invalid expenseId (${expenseId}).`);
  }

  const formattedAmount = formatPaise(amountPaise);
  const expense: DairyExpense = {
    expenseId,
    expenseNumber,
    expenseDate: cleanDate,
    category: input.category,
    title: cleanTitle,
    amount: formattedAmount,
    paymentMode: input.paymentMode,
    paidTo: cleanPaidTo,
    remarks: cleanRemarks,
    paymentStatus: 'PAID',
    isDeleted: false,
    createdBy: input.actorName,
    updatedBy: input.actorName,
    recordVersion: 1,
    syncUuid,
    updatedAt: nowMillis,
  };

  return {
    expense,
    writes: [
      {
        entityType: 'DAIRY_EXPENSE',
        localRecordId: expenseId,
        syncUuid,
        operationType: 'CREATE',
        payload: expense as unknown as Record<string, unknown>,
        recordVersion: 1,
        financialProtected: true,
      },
    ],
    audit: {
      moduleName: 'FINANCE',
      recordId: expense.expenseNumber,
      actionType: 'CREATE_EXPENSE',
      diffSummary: `${expense.category} · ${expense.title} · ₹${formattedAmount}`,
      newValue: JSON.stringify({
        syncUuid,
        expenseId,
        expenseNumber: expense.expenseNumber,
        category: expense.category,
        expenseDate: expense.expenseDate,
        amount: formattedAmount,
        paymentMode: expense.paymentMode,
        status: expense.paymentStatus,
      }),
    },
  };
}

/**
 * Adjusts a milk rate using exact integer paise math.
 * - `FLAT`: adds `toPaise(delta)`.
 * - `PERCENT`: scales using integer basis points (1/10,000th of 1%).
 */
export function computeAdjustedRatePaise(
  oldRateRaw: string | number,
  mode: 'FLAT' | 'PERCENT',
  delta: number
): number {
  const oldPaise = toPaise(oldRateRaw);
  if (!Number.isSafeInteger(oldPaise) || oldPaise <= 0) {
    throw new Error(`Invalid existing rate "${oldRateRaw}".`);
  }
  if (!Number.isFinite(delta) || delta === 0) {
    throw new Error('Adjustment delta must be a finite non-zero number.');
  }

  if (mode === 'FLAT') {
    const deltaPaise = toPaise(delta);
    if (deltaPaise === 0) {
      throw new Error('Flat adjustment rounds to ₹0.00; enter at least ±0.01.');
    }
    return oldPaise + deltaPaise;
  }

  // Integer scaled percentage (delta * 10,000 -> 4 decimal places of percentage precision) with exact half-up BigInt division.
  const scaledDelta = Math.round(delta * 10_000);
  if (scaledDelta === 0) {
    throw new Error('Percentage adjustment is too small to apply.');
  }
  return roundDivideHalfUp(oldPaise * (1_000_000 + scaledDelta), 1_000_000);
}

export interface BulkRateAdjustmentPlanInput {
  selectedCharts: ReadonlyArray<SyncedItem<RateChart>>;
  allEntries: ReadonlyArray<SyncedItem<RateEntry>>;
  mode: 'FLAT' | 'PERCENT';
  delta: number;
  nowMillis?: number;
}

/**
 * Pure atomic planner for bulk rate adjustments across one or more selected RateCharts.
 * Validates EVERY selected chart and EVERY active entry before returning any writes,
 * so partial adjustments cannot happen. Preserves chart versioning, effective dates,
 * and optimistic concurrency `existingMeta` on every updated RATE_ENTRY.
 */
export function buildBulkRateAdjustmentPlan(
  input: BulkRateAdjustmentPlanInput
): AtomicSinglePlan & { updatedCount: number; chartNames: string[] } {
  if (input.selectedCharts.length === 0) {
    throw new Error('Select at least one active rate chart to adjust.');
  }
  if (!Number.isFinite(input.delta) || input.delta === 0) {
    throw new Error('Enter a non-zero adjustment value.');
  }

  const nowMillis = input.nowMillis ?? Date.now();
  const seenChartUuids = new Set<string>();
  const chartNames: string[] = [];
  const entriesToAdjust: Array<{ chart: SyncedItem<RateChart>; entry: SyncedItem<RateEntry> }> = [];
  const seenEntryUuids = new Set<string>();

  for (const chart of input.selectedCharts) {
    if (seenChartUuids.has(chart.meta.syncUuid)) {
      throw new Error(`Duplicate rate chart selected (${chart.data.chartName}).`);
    }
    seenChartUuids.add(chart.meta.syncUuid);

    if (chart.meta.deleted || chart.data.isDeleted) {
      throw new Error(`Cannot adjust deleted rate chart "${chart.data.chartName}".`);
    }
    chartNames.push(`${chart.data.chartName} (v${chart.data.chartVersion})`);

    const matched = input.allEntries.filter((entry) => {
      if (entry.meta.deleted) return false;
      const entryChartUuid = (entry.data.rateChartSyncUuid || '').trim();
      if (entryChartUuid.length > 0) {
        return entryChartUuid === chart.meta.syncUuid;
      }
      return entry.data.rateChartId === chart.data.rateChartId;
    });

    if (matched.length === 0) {
      throw new Error(`Rate chart "${chart.data.chartName}" has no active rate entries to adjust.`);
    }

    for (const entry of matched) {
      if (seenEntryUuids.has(entry.meta.syncUuid)) {
        throw new Error(`Duplicate rate entry detected across selected charts (${entry.meta.syncUuid}).`);
      }
      seenEntryUuids.add(entry.meta.syncUuid);
      entriesToAdjust.push({ chart, entry });
    }
  }

  const requiredWrites = entriesToAdjust.length * 2 + 1;
  if (requiredWrites > MAX_FIRESTORE_ATOMIC_WRITES) {
    throw new Error(
      `Bulk adjustment requires ${requiredWrites} atomic writes (${entriesToAdjust.length} entries), exceeding Firestore's ${MAX_FIRESTORE_ATOMIC_WRITES}-write limit. Select fewer charts and retry.`
    );
  }

  const writes: SyncWriteEntry[] = [];
  const beforeSnapshots: Array<{ id: number; u: string; rate: string }> = [];
  const afterSnapshots: Array<{ id: number; u: string; rate: string }> = [];
  for (const { chart, entry } of entriesToAdjust) {
    const nextRatePaise = computeAdjustedRatePaise(entry.data.ratePerLiter, input.mode, input.delta);
    if (!Number.isSafeInteger(nextRatePaise) || nextRatePaise <= 0) {
      const label =
        entry.data.entryMode === 'EXACT'
          ? `FAT ${entry.data.fatValue}/SNF ${entry.data.snfValue}`
          : `FAT ${entry.data.fatMin}-${entry.data.fatMax}/SNF ${entry.data.snfMin}-${entry.data.snfMax}`;
      throw new Error(
        `Adjustment would produce a non-positive rate (₹${formatPaise(nextRatePaise)}) for "${chart.data.chartName}" [${label}]. No entries were modified.`
      );
    }

    const nextVersion = entry.meta.recordVersion + 1;
    const nextRateFormatted = formatPaise(nextRatePaise);
    const updatedPayload: RateEntry = {
      ...entry.data,
      ratePerLiter: nextRateFormatted,
      effectiveFrom: entry.data.effectiveFrom || chart.data.effectiveFrom,
      recordVersion: nextVersion,
      updatedAt: nowMillis,
    };
    beforeSnapshots.push({ id: entry.data.rateEntryId, u: entry.meta.syncUuid, rate: entry.data.ratePerLiter });
    afterSnapshots.push({ id: entry.data.rateEntryId, u: entry.meta.syncUuid, rate: nextRateFormatted });

    writes.push({
      entityType: 'RATE_ENTRY',
      localRecordId: entry.data.rateEntryId,
      syncUuid: entry.meta.syncUuid,
      operationType: 'UPDATE',
      payload: updatedPayload as unknown as Record<string, unknown>,
      recordVersion: nextVersion,
      existingMeta: entry.meta,
    });
  }

  const recordId =
    input.selectedCharts.length === 1
      ? String(input.selectedCharts[0].data.rateChartId)
      : `BULK_${input.selectedCharts.length}_CHARTS`;
  const deltaLabel = input.mode === 'PERCENT' ? `${input.delta > 0 ? '+' : ''}${input.delta}%` : `${input.delta > 0 ? '+' : ''}₹${formatPaise(toPaise(input.delta))}`;

  const prevJson = JSON.stringify({ mode: input.mode, delta: input.delta, entries: beforeSnapshots });
  const nextJson = JSON.stringify({ mode: input.mode, delta: input.delta, entries: afterSnapshots });

  return {
    writes,
    audit: {
      moduleName: 'RATE_CHART',
      recordId,
      actionType: 'BULK_ADJUST',
      diffSummary: `${input.mode} adjustment (${deltaLabel}) on ${entriesToAdjust.length} entries across ${chartNames.join(', ')}`.slice(0, 4000),
      previousValue: prevJson.length <= 16000 ? prevJson : JSON.stringify({ count: beforeSnapshots.length, truncated: true }),
      newValue: nextJson.length <= 16000 ? nextJson : JSON.stringify({ count: afterSnapshots.length, truncated: true }),
    },
    updatedCount: entriesToAdjust.length,
    chartNames,
  };
}

export function buildToggleRateChartStatusPlan(
  item: SyncedItem<RateChart>,
  nowMillis: number = Date.now()
): AtomicSinglePlan & { updatedChart: RateChart } {
  if (item.meta.deleted || item.data.isDeleted) {
    throw new Error(`Cannot change status of deleted rate chart "${item.data.chartName}".`);
  }
  const previousStatus = item.data.status;
  const nextStatus = previousStatus === 'ACTIVE' ? 'INACTIVE' : 'ACTIVE';
  const nextVersion = item.meta.recordVersion + 1;
  const updatedChart: RateChart = {
    ...item.data,
    status: nextStatus,
    recordVersion: nextVersion,
    updatedAt: nowMillis,
  };

  return {
    updatedChart,
    writes: [
      {
        entityType: 'RATE_CHART',
        localRecordId: item.data.rateChartId,
        syncUuid: item.meta.syncUuid,
        operationType: 'UPDATE',
        payload: updatedChart as unknown as Record<string, unknown>,
        recordVersion: nextVersion,
        existingMeta: item.meta,
      },
    ],
    audit: {
      moduleName: 'RATE_CHART',
      recordId: String(item.data.rateChartId),
      actionType: 'UPDATE_STATUS',
      diffSummary: `${item.data.chartName} (v${item.data.chartVersion}) changed from ${previousStatus} to ${nextStatus}`,
      previousValue: JSON.stringify({
        syncUuid: item.meta.syncUuid,
        rateChartId: item.data.rateChartId,
        chartVersion: item.data.chartVersion,
        status: previousStatus,
      }),
      newValue: JSON.stringify({
        syncUuid: item.meta.syncUuid,
        rateChartId: item.data.rateChartId,
        chartVersion: item.data.chartVersion,
        status: nextStatus,
      }),
    },
  };
}

export interface CreateRateEntryPlanInput {
  chart: SyncedItem<RateChart>;
  existingEntries: ReadonlyArray<SyncedItem<RateEntry>>;
  entryMode: 'EXACT' | 'RANGE';
  fatValue?: number | null;
  snfValue?: number | null;
  fatMin?: number | null;
  fatMax?: number | null;
  snfMin?: number | null;
  snfMax?: number | null;
  ratePerLiterRaw: string | number;
  syncUuid?: string;
  nowMillis?: number;
  numericIdFactory?: () => number;
}

export function buildCreateRateEntryPlan(
  input: CreateRateEntryPlanInput
): AtomicSinglePlan & { entry: RateEntry } {
  if (input.chart.meta.deleted || input.chart.data.isDeleted) {
    throw new Error('Cannot add rate entry to a deleted rate chart.');
  }
  const ratePaise = toPaise(input.ratePerLiterRaw);
  if (!Number.isSafeInteger(ratePaise) || ratePaise <= 0) {
    throw new Error('Enter a valid positive rate per liter.');
  }

  let fatValue: number | null = null;
  let snfValue: number | null = null;
  let fatMin: number | null = null;
  let fatMax: number | null = null;
  let snfMin: number | null = null;
  let snfMax: number | null = null;
  let ruleLabel = '';

  if (input.entryMode === 'EXACT') {
    fatValue = Number(input.fatValue);
    snfValue = Number(input.snfValue);
    if (!Number.isFinite(fatValue) || fatValue <= 0 || !Number.isFinite(snfValue) || snfValue <= 0) {
      throw new Error('Enter valid positive FAT and SNF values for an EXACT rate rule.');
    }
    ruleLabel = `EXACT FAT ${fatValue} / SNF ${snfValue}`;
  } else {
    fatMin = Number(input.fatMin);
    fatMax = Number(input.fatMax);
    snfMin = Number(input.snfMin);
    snfMax = Number(input.snfMax);
    if (
      !Number.isFinite(fatMin) ||
      !Number.isFinite(fatMax) ||
      !Number.isFinite(snfMin) ||
      !Number.isFinite(snfMax) ||
      fatMin <= 0 ||
      snfMin <= 0 ||
      fatMax < fatMin ||
      snfMax < snfMin
    ) {
      throw new Error('Enter valid positive FAT/SNF ranges where Max is greater than or equal to Min.');
    }
    ruleLabel = `RANGE FAT ${fatMin}-${fatMax} / SNF ${snfMin}-${snfMax}`;
  }

  const nowMillis = input.nowMillis ?? Date.now();
  const syncUuid = (input.syncUuid || defaultUuid('RE')).trim();
  if (input.existingEntries.some((e) => e.meta.syncUuid === syncUuid)) {
    throw new Error(`Duplicate rate entry submission detected (${syncUuid}).`);
  }

  const sameChartActive = input.existingEntries.filter(
    (e) =>
      !e.meta.deleted &&
      e.data.status === 'ACTIVE' &&
      ((e.data.rateChartSyncUuid && e.data.rateChartSyncUuid === input.chart.meta.syncUuid) ||
        e.data.rateChartId === input.chart.data.rateChartId)
  );
  const dupRule = sameChartActive.find((e) => {
    if (e.data.entryMode !== input.entryMode) return false;
    if (input.entryMode === 'EXACT') {
      return (
        Number(e.data.fatValue) === fatValue &&
        Number(e.data.snfValue) === snfValue
      );
    }
    return (
      Number(e.data.fatMin) === fatMin &&
      Number(e.data.fatMax) === fatMax &&
      Number(e.data.snfMin) === snfMin &&
      Number(e.data.snfMax) === snfMax
    );
  });
  if (dupRule) {
    throw new Error(`A duplicate active rate rule (${ruleLabel}) already exists in "${input.chart.data.chartName}".`);
  }

  const usedIds = new Set(input.existingEntries.map((e) => e.data.rateEntryId));
  const rateEntryId = input.numericIdFactory
    ? input.numericIdFactory()
    : generateCollisionSafeNumericId(nowMillis);
  if (!Number.isSafeInteger(rateEntryId) || rateEntryId <= 0 || usedIds.has(rateEntryId)) {
    throw new Error(`Duplicate or invalid rateEntryId (${rateEntryId}).`);
  }

  const formattedRate = formatPaise(ratePaise);
  const entry: RateEntry = {
    rateEntryId,
    rateChartId: input.chart.data.rateChartId,
    rateChartSyncUuid: input.chart.meta.syncUuid,
    milkType: input.chart.data.milkType,
    entryMode: input.entryMode,
    fatValue,
    snfValue,
    fatMin,
    fatMax,
    snfMin,
    snfMax,
    ratePerLiter: formattedRate,
    effectiveFrom: input.chart.data.effectiveFrom,
    status: 'ACTIVE',
    recordVersion: 1,
    syncUuid,
    updatedAt: nowMillis,
  };

  return {
    entry,
    writes: [
      {
        entityType: 'RATE_ENTRY',
        localRecordId: rateEntryId,
        syncUuid,
        operationType: 'CREATE',
        payload: entry as unknown as Record<string, unknown>,
        recordVersion: 1,
      },
    ],
    audit: {
      moduleName: 'RATE_CHART',
      recordId: String(rateEntryId),
      actionType: 'CREATE_ENTRY',
      diffSummary: `${input.chart.data.chartName} (v${input.chart.data.chartVersion}) · ${ruleLabel} · ₹${formattedRate}/L`,
      newValue: JSON.stringify({
        syncUuid,
        rateEntryId,
        rateChartId: input.chart.data.rateChartId,
        rateChartSyncUuid: input.chart.meta.syncUuid,
        milkType: input.chart.data.milkType,
        entryMode: input.entryMode,
        fatValue,
        snfValue,
        fatMin,
        fatMax,
        snfMin,
        snfMax,
        ratePerLiter: formattedRate,
        status: 'ACTIVE',
      }),
    },
  };
}

export function buildDeleteRateEntryPlan(
  entry: SyncedItem<RateEntry>,
  chartName?: string,
  nowMillis: number = Date.now()
): AtomicSinglePlan & { deletedEntry: RateEntry } {
  if (entry.meta.deleted) {
    throw new Error('This rate entry is already removed.');
  }
  const nextVersion = entry.meta.recordVersion + 1;
  const deletedEntry: RateEntry = {
    ...entry.data,
    status: 'INACTIVE',
    recordVersion: nextVersion,
    updatedAt: nowMillis,
  };
  const ruleLabel =
    entry.data.entryMode === 'EXACT'
      ? `EXACT FAT ${entry.data.fatValue} / SNF ${entry.data.snfValue}`
      : `RANGE FAT ${entry.data.fatMin}-${entry.data.fatMax} / SNF ${entry.data.snfMin}-${entry.data.snfMax}`;

  return {
    deletedEntry,
    writes: [
      {
        entityType: 'RATE_ENTRY',
        localRecordId: entry.data.rateEntryId,
        syncUuid: entry.meta.syncUuid,
        operationType: 'SOFT_DELETE',
        payload: deletedEntry as unknown as Record<string, unknown>,
        recordVersion: nextVersion,
        deleted: true,
        existingMeta: entry.meta,
      },
    ],
    audit: {
      moduleName: 'RATE_CHART',
      recordId: String(entry.data.rateEntryId),
      actionType: 'DELETE_ENTRY',
      diffSummary: `Removed ${ruleLabel} (₹${entry.data.ratePerLiter}/L)${chartName ? ` from ${chartName}` : ''}`,
      previousValue: JSON.stringify({
        syncUuid: entry.meta.syncUuid,
        rateEntryId: entry.data.rateEntryId,
        rateChartId: entry.data.rateChartId,
        ratePerLiter: entry.data.ratePerLiter,
        status: entry.data.status,
        deleted: false,
      }),
      newValue: JSON.stringify({
        syncUuid: entry.meta.syncUuid,
        rateEntryId: entry.data.rateEntryId,
        rateChartId: entry.data.rateChartId,
        ratePerLiter: entry.data.ratePerLiter,
        status: 'INACTIVE',
        deleted: true,
      }),
    },
  };
}

/**
 * Allocates a collision-safe numeric `rateChartId` using `generateCollisionSafeNumericId()`
 * instead of sequential `maxChartId + 1`. Checks all known active, inactive, and soft-deleted
 * charts (local + live server) and fails closed if a unique ID cannot be produced.
 */
export function allocateCollisionSafeRateChartId(
  existingCharts: ReadonlyArray<SyncedItem<RateChart>>,
  nowMillis: number = Date.now(),
  randomUint32?: () => number,
  maxAttempts: number = 16
): number {
  const existingIds = new Set<number>();
  for (const c of existingCharts) {
    const idVal = Number(c.data.rateChartId ?? 0);
    if (Number.isFinite(idVal) && idVal > 0) {
      existingIds.add(Math.floor(idVal));
    }
    const metaId = Number(c.meta.localRecordId ?? 0);
    if (Number.isFinite(metaId) && metaId > 0) {
      existingIds.add(Math.floor(metaId));
    }
  }

  const attempts = Math.max(1, Math.floor(maxAttempts));
  for (let i = 0; i < attempts; i += 1) {
    const candidate = generateCollisionSafeNumericId(nowMillis, randomUint32);
    if (Number.isSafeInteger(candidate) && candidate > 0 && !existingIds.has(candidate)) {
      return candidate;
    }
  }

  throw new Error(
    `Failed to allocate a collision-safe rateChartId after ${attempts} attempts due to duplicate ID collision.`
  );
}

// --- Phase 14: Safe Atomic Edit & Reversal Planners ---

export interface UpdateRateChartPlanInput {
  existing: SyncedItem<RateChart>;
  chartName: string;
  effectiveFrom: string;
  effectiveTo?: string | null;
  remarks?: string | null;
  status: 'ACTIVE' | 'INACTIVE';
  nowMillis?: number;
}

/**
 * Pure atomic planner for editing RateChart metadata.
 * Preserves `rateChartId`, `syncUuid`, `milkType`, and `chartVersion` to protect
 * Cow/Buffalo separation, version collision guarantees, and linked RateEntry rows.
 */
export function buildUpdateRateChartPlan(
  input: UpdateRateChartPlanInput
): AtomicSinglePlan & { updatedChart: RateChart } {
  const { existing } = input;
  if (existing.meta.deleted || existing.data.isDeleted) {
    throw new Error(`Cannot edit deleted rate chart "${existing.data.chartName}".`);
  }
  const cleanName = (input.chartName || '').trim();
  if (!cleanName) {
    throw new Error('Chart name is required.');
  }
  const cleanFrom = (input.effectiveFrom || '').trim();
  if (!/^\d{4}-\d{2}-\d{2}$/.test(cleanFrom)) {
    throw new Error('Enter a valid Effective From date (YYYY-MM-DD).');
  }
  const cleanTo = input.effectiveTo?.trim() || null;
  if (cleanTo) {
    if (!/^\d{4}-\d{2}-\d{2}$/.test(cleanTo)) {
      throw new Error('Enter a valid Effective To date (YYYY-MM-DD).');
    }
    if (cleanTo < cleanFrom) {
      throw new Error('Effective To date cannot be earlier than Effective From.');
    }
  }
  const cleanRemarks = input.remarks?.trim() || null;
  const nextStatus: 'ACTIVE' | 'INACTIVE' = input.status === 'INACTIVE' ? 'INACTIVE' : 'ACTIVE';
  const nowMillis = input.nowMillis ?? Date.now();
  const nextVersion = existing.meta.recordVersion + 1;

  const updatedChart: RateChart = {
    ...existing.data,
    chartName: cleanName,
    effectiveFrom: cleanFrom,
    effectiveTo: cleanTo,
    remarks: cleanRemarks,
    status: nextStatus,
    recordVersion: nextVersion,
    updatedAt: nowMillis,
  };

  return {
    updatedChart,
    writes: [
      {
        entityType: 'RATE_CHART',
        localRecordId: existing.data.rateChartId,
        syncUuid: existing.meta.syncUuid,
        operationType: 'UPDATE',
        payload: updatedChart as unknown as Record<string, unknown>,
        recordVersion: nextVersion,
        existingMeta: existing.meta,
      },
    ],
    audit: {
      moduleName: 'RATE_CHART',
      recordId: String(existing.data.rateChartId),
      actionType: 'UPDATE',
      diffSummary: `Updated ${existing.data.milkType} chart "${cleanName}" (v${existing.data.chartVersion}) · ${cleanFrom}→${cleanTo || 'Ongoing'} · ${nextStatus}`,
      previousValue: JSON.stringify({
        syncUuid: existing.meta.syncUuid,
        rateChartId: existing.data.rateChartId,
        chartName: existing.data.chartName,
        milkType: existing.data.milkType,
        chartVersion: existing.data.chartVersion,
        effectiveFrom: existing.data.effectiveFrom,
        effectiveTo: existing.data.effectiveTo ?? null,
        status: existing.data.status,
        remarks: existing.data.remarks ?? null,
      }),
      newValue: JSON.stringify({
        syncUuid: existing.meta.syncUuid,
        rateChartId: updatedChart.rateChartId,
        chartName: updatedChart.chartName,
        milkType: updatedChart.milkType,
        chartVersion: updatedChart.chartVersion,
        effectiveFrom: updatedChart.effectiveFrom,
        effectiveTo: updatedChart.effectiveTo ?? null,
        status: updatedChart.status,
        remarks: updatedChart.remarks ?? null,
      }),
    },
  };
}

export interface UpdateRateEntryPlanInput {
  chart: SyncedItem<RateChart>;
  existing: SyncedItem<RateEntry>;
  allEntries: ReadonlyArray<SyncedItem<RateEntry>>;
  entryMode: 'EXACT' | 'RANGE';
  fatValue?: number | null;
  snfValue?: number | null;
  fatMin?: number | null;
  fatMax?: number | null;
  snfMin?: number | null;
  snfMax?: number | null;
  ratePerLiterRaw: string | number;
  status?: 'ACTIVE' | 'INACTIVE';
  remarks?: string | null;
  nowMillis?: number;
}

/**
 * Pure atomic planner for editing an existing FAT/SNF RateEntry rule.
 * Enforces integer-paise rate math, EXACT/RANGE bounds, duplicate active rule
 * rejection (excluding the edited row itself), and optimistic concurrency.
 */
export function buildUpdateRateEntryPlan(
  input: UpdateRateEntryPlanInput
): AtomicSinglePlan & { updatedEntry: RateEntry } {
  const { chart, existing } = input;
  if (chart.meta.deleted || chart.data.isDeleted) {
    throw new Error('Cannot edit rate entry on a deleted rate chart.');
  }
  if (existing.meta.deleted) {
    throw new Error('Cannot edit a deleted rate entry.');
  }
  const ratePaise = toPaise(input.ratePerLiterRaw);
  if (!Number.isSafeInteger(ratePaise) || ratePaise <= 0) {
    throw new Error('Enter a valid positive rate per liter.');
  }

  let fatValue: number | null = null;
  let snfValue: number | null = null;
  let fatMin: number | null = null;
  let fatMax: number | null = null;
  let snfMin: number | null = null;
  let snfMax: number | null = null;
  let ruleLabel = '';

  if (input.entryMode === 'EXACT') {
    fatValue = Number(input.fatValue);
    snfValue = Number(input.snfValue);
    if (!Number.isFinite(fatValue) || fatValue <= 0 || !Number.isFinite(snfValue) || snfValue <= 0) {
      throw new Error('Enter valid positive FAT and SNF values for an EXACT rate rule.');
    }
    ruleLabel = `EXACT FAT ${fatValue} / SNF ${snfValue}`;
  } else {
    fatMin = Number(input.fatMin);
    fatMax = Number(input.fatMax);
    snfMin = Number(input.snfMin);
    snfMax = Number(input.snfMax);
    if (
      !Number.isFinite(fatMin) ||
      !Number.isFinite(fatMax) ||
      !Number.isFinite(snfMin) ||
      !Number.isFinite(snfMax) ||
      fatMin <= 0 ||
      snfMin <= 0 ||
      fatMax < fatMin ||
      snfMax < snfMin
    ) {
      throw new Error('Enter valid positive FAT/SNF ranges where Max is greater than or equal to Min.');
    }
    ruleLabel = `RANGE FAT ${fatMin}-${fatMax} / SNF ${snfMin}-${snfMax}`;
  }

  const nextStatus: 'ACTIVE' | 'INACTIVE' =
    input.status === 'INACTIVE' ? 'INACTIVE' : 'ACTIVE';

  if (nextStatus === 'ACTIVE') {
    const dupRule = input.allEntries.find((e) => {
      if (e.meta.deleted || e.meta.syncUuid === existing.meta.syncUuid) return false;
      if (e.data.status !== 'ACTIVE') return false;
      const belongsToChart =
        (e.data.rateChartSyncUuid && e.data.rateChartSyncUuid === chart.meta.syncUuid) ||
        e.data.rateChartId === chart.data.rateChartId;
      if (!belongsToChart || e.data.entryMode !== input.entryMode) return false;
      if (input.entryMode === 'EXACT') {
        return Number(e.data.fatValue) === fatValue && Number(e.data.snfValue) === snfValue;
      }
      return (
        Number(e.data.fatMin) === fatMin &&
        Number(e.data.fatMax) === fatMax &&
        Number(e.data.snfMin) === snfMin &&
        Number(e.data.snfMax) === snfMax
      );
    });
    if (dupRule) {
      throw new Error(
        `A duplicate active rate rule (${ruleLabel}) already exists in "${chart.data.chartName}".`
      );
    }
  }

  const nowMillis = input.nowMillis ?? Date.now();
  const nextVersion = existing.meta.recordVersion + 1;
  const formattedRate = formatPaise(ratePaise);
  const updatedEntry: RateEntry = {
    ...existing.data,
    entryMode: input.entryMode,
    fatValue,
    snfValue,
    fatMin,
    fatMax,
    snfMin,
    snfMax,
    ratePerLiter: formattedRate,
    effectiveFrom: chart.data.effectiveFrom,
    status: nextStatus,
    remarks: input.remarks?.trim() || null,
    recordVersion: nextVersion,
    updatedAt: nowMillis,
  };

  return {
    updatedEntry,
    writes: [
      {
        entityType: 'RATE_ENTRY',
        localRecordId: existing.data.rateEntryId,
        syncUuid: existing.meta.syncUuid,
        operationType: 'UPDATE',
        payload: updatedEntry as unknown as Record<string, unknown>,
        recordVersion: nextVersion,
        existingMeta: existing.meta,
      },
    ],
    audit: {
      moduleName: 'RATE_CHART',
      recordId: String(existing.data.rateEntryId),
      actionType: 'UPDATE_ENTRY',
      diffSummary: `Updated ${chart.data.chartName} (v${chart.data.chartVersion}) · ${ruleLabel} · ₹${existing.data.ratePerLiter} → ₹${formattedRate}/L`,
      previousValue: JSON.stringify({
        syncUuid: existing.meta.syncUuid,
        rateEntryId: existing.data.rateEntryId,
        entryMode: existing.data.entryMode,
        fatValue: existing.data.fatValue ?? null,
        snfValue: existing.data.snfValue ?? null,
        fatMin: existing.data.fatMin ?? null,
        fatMax: existing.data.fatMax ?? null,
        snfMin: existing.data.snfMin ?? null,
        snfMax: existing.data.snfMax ?? null,
        ratePerLiter: existing.data.ratePerLiter,
        status: existing.data.status,
      }),
      newValue: JSON.stringify({
        syncUuid: updatedEntry.syncUuid,
        rateEntryId: updatedEntry.rateEntryId,
        entryMode: updatedEntry.entryMode,
        fatValue: updatedEntry.fatValue ?? null,
        snfValue: updatedEntry.snfValue ?? null,
        fatMin: updatedEntry.fatMin ?? null,
        fatMax: updatedEntry.fatMax ?? null,
        snfMin: updatedEntry.snfMin ?? null,
        snfMax: updatedEntry.snfMax ?? null,
        ratePerLiter: updatedEntry.ratePerLiter,
        status: updatedEntry.status,
      }),
    },
  };
}

export interface UpdateIncomePlanInput {
  existing: SyncedItem<DairyIncome>;
  allIncomes: ReadonlyArray<SyncedItem<DairyIncome>>;
  incomeTitle: string;
  incomeCategory: string;
  amountRaw: string | number;
  incomeDate: string;
  paymentMode: string;
  receivedFrom?: string | null;
  description?: string | null;
  actorName: string;
  nowMillis?: number;
}

/**
 * Pure atomic planner for editing an active DairyIncome record.
 * Blocks editing REVERSED/deleted records, preserves `financialProtected: true`,
 * prevents duplicate active entries, and writes before/after audit snapshots.
 */
export function buildUpdateIncomePlan(
  input: UpdateIncomePlanInput
): AtomicSinglePlan & { income: DairyIncome } {
  const { existing } = input;
  if (existing.meta.deleted || existing.data.isDeleted) {
    throw new Error('Cannot edit a deleted income record.');
  }
  if (String(existing.data.transactionStatus || '').toUpperCase() === 'REVERSED') {
    throw new Error('Cannot edit a reversed income record. Record a new income entry instead.');
  }
  const cleanTitle = (input.incomeTitle || '').trim();
  if (!cleanTitle) {
    throw new Error('Income title is required.');
  }
  const amountPaise = toPaise(input.amountRaw);
  if (!Number.isSafeInteger(amountPaise) || amountPaise <= 0) {
    throw new Error('Enter a valid positive income amount.');
  }
  const cleanDate = (input.incomeDate || '').trim();
  if (!/^\d{4}-\d{2}-\d{2}$/.test(cleanDate)) {
    throw new Error('Enter a valid income date (YYYY-MM-DD).');
  }
  const cleanFrom = input.receivedFrom?.trim() || null;
  const cleanDesc = input.description?.trim() || null;

  const dupTuple = input.allIncomes.find(
    (i) =>
      i.meta.syncUuid !== existing.meta.syncUuid &&
      !i.meta.deleted &&
      !i.data.isDeleted &&
      String(i.data.transactionStatus || '').toUpperCase() !== 'REVERSED' &&
      i.data.incomeDate === cleanDate &&
      i.data.incomeCategory === input.incomeCategory &&
      i.data.paymentMode === input.paymentMode &&
      i.data.incomeTitle.trim().toLowerCase() === cleanTitle.toLowerCase() &&
      toPaise(i.data.amount) === amountPaise &&
      (i.data.receivedFrom || '').trim().toLowerCase() === (cleanFrom || '').toLowerCase() &&
      (i.data.description || '').trim().toLowerCase() === (cleanDesc || '').toLowerCase()
  );
  if (dupTuple) {
    throw new Error(
      `Duplicate income entry already exists (${dupTuple.data.incomeNumber}).`
    );
  }

  const nowMillis = input.nowMillis ?? Date.now();
  const nextVersion = existing.meta.recordVersion + 1;
  const formattedAmount = formatPaise(amountPaise);
  const income: DairyIncome = {
    ...existing.data,
    incomeTitle: cleanTitle,
    incomeCategory: input.incomeCategory,
    amount: formattedAmount,
    incomeDate: cleanDate,
    paymentMode: input.paymentMode,
    receivedFrom: cleanFrom,
    description: cleanDesc,
    updatedBy: input.actorName,
    recordVersion: nextVersion,
    updatedAt: nowMillis,
  };

  return {
    income,
    writes: [
      {
        entityType: 'DAIRY_INCOME',
        localRecordId: existing.data.incomeId,
        syncUuid: existing.meta.syncUuid,
        operationType: 'UPDATE',
        payload: income as unknown as Record<string, unknown>,
        recordVersion: nextVersion,
        financialProtected: true,
        existingMeta: existing.meta,
      },
    ],
    audit: {
      moduleName: 'FINANCE',
      recordId: existing.data.incomeNumber,
      actionType: 'UPDATE_INCOME',
      diffSummary: `Updated ${income.incomeCategory} · ${income.incomeTitle} · ₹${existing.data.amount} → ₹${formattedAmount}`,
      previousValue: JSON.stringify({
        syncUuid: existing.meta.syncUuid,
        incomeId: existing.data.incomeId,
        incomeNumber: existing.data.incomeNumber,
        incomeTitle: existing.data.incomeTitle,
        incomeCategory: existing.data.incomeCategory,
        incomeDate: existing.data.incomeDate,
        amount: existing.data.amount,
        paymentMode: existing.data.paymentMode,
        receivedFrom: existing.data.receivedFrom ?? null,
        status: existing.data.transactionStatus,
      }),
      newValue: JSON.stringify({
        syncUuid: income.syncUuid,
        incomeId: income.incomeId,
        incomeNumber: income.incomeNumber,
        incomeTitle: income.incomeTitle,
        incomeCategory: income.incomeCategory,
        incomeDate: income.incomeDate,
        amount: formattedAmount,
        paymentMode: income.paymentMode,
        receivedFrom: income.receivedFrom ?? null,
        status: income.transactionStatus,
      }),
    },
  };
}

/**
 * Pure atomic planner for reversing a DairyIncome entry.
 * Uses Android-compatible `FinanceTransactionStatus.REVERSED` without deleting history,
 * preserves `financialProtected: true`, and emits before/after audit snapshots.
 */
export function buildReverseIncomePlan(
  existing: SyncedItem<DairyIncome>,
  actorName: string,
  reasonRemark?: string,
  nowMillis: number = Date.now()
): AtomicSinglePlan & { reversedIncome: DairyIncome } {
  if (existing.meta.deleted || existing.data.isDeleted) {
    throw new Error('Cannot reverse a deleted income record.');
  }
  if (String(existing.data.transactionStatus || '').toUpperCase() === 'REVERSED') {
    throw new Error('This income record is already reversed.');
  }
  const nextVersion = existing.meta.recordVersion + 1;
  const cleanReason = reasonRemark?.trim() || undefined;
  const reversedIncome: DairyIncome = {
    ...existing.data,
    transactionStatus: 'REVERSED',
    updatedBy: actorName,
    recordVersion: nextVersion,
    updatedAt: nowMillis,
  };

  return {
    reversedIncome,
    writes: [
      {
        entityType: 'DAIRY_INCOME',
        localRecordId: existing.data.incomeId,
        syncUuid: existing.meta.syncUuid,
        operationType: 'REVERSE_OR_CORRECT',
        payload: reversedIncome as unknown as Record<string, unknown>,
        recordVersion: nextVersion,
        deleted: false,
        financialProtected: true,
        existingMeta: existing.meta,
      },
    ],
    audit: {
      moduleName: 'FINANCE',
      recordId: existing.data.incomeNumber,
      actionType: 'REVERSE_INCOME',
      diffSummary: `Reversed income ${existing.data.incomeNumber} (${existing.data.incomeTitle}) · ₹${existing.data.amount}`,
      reasonRemark: cleanReason,
      previousValue: JSON.stringify({
        syncUuid: existing.meta.syncUuid,
        incomeId: existing.data.incomeId,
        incomeNumber: existing.data.incomeNumber,
        amount: existing.data.amount,
        status: existing.data.transactionStatus,
      }),
      newValue: JSON.stringify({
        syncUuid: existing.meta.syncUuid,
        incomeId: existing.data.incomeId,
        incomeNumber: existing.data.incomeNumber,
        amount: existing.data.amount,
        status: 'REVERSED',
      }),
    },
  };
}

export interface UpdateExpensePlanInput {
  existing: SyncedItem<DairyExpense>;
  allExpenses: ReadonlyArray<SyncedItem<DairyExpense>>;
  title: string;
  category: string;
  amountRaw: string | number;
  expenseDate: string;
  paymentMode: string;
  paidTo?: string | null;
  remarks?: string | null;
  paymentStatus: 'PAID' | 'PENDING';
  actorName: string;
  nowMillis?: number;
}

/**
 * Pure atomic planner for editing an existing DairyExpense record.
 * Strictly constrains `paymentStatus` to Android-compatible `PAID` | `PENDING`
 * (`ExpensePaymentStatus`). Reverse Expense is intentionally NOT supported
 * until Android adds a REVERSED status value.
 */
export function buildUpdateExpensePlan(
  input: UpdateExpensePlanInput
): AtomicSinglePlan & { expense: DairyExpense } {
  const { existing } = input;
  if (existing.meta.deleted || existing.data.isDeleted) {
    throw new Error('Cannot edit a deleted expense record.');
  }
  const cleanTitle = (input.title || '').trim();
  if (!cleanTitle) {
    throw new Error('Expense title is required.');
  }
  const amountPaise = toPaise(input.amountRaw);
  if (!Number.isSafeInteger(amountPaise) || amountPaise <= 0) {
    throw new Error('Enter a valid positive expense amount.');
  }
  const cleanDate = (input.expenseDate || '').trim();
  if (!/^\d{4}-\d{2}-\d{2}$/.test(cleanDate)) {
    throw new Error('Enter a valid expense date (YYYY-MM-DD).');
  }
  const nextStatus: 'PAID' | 'PENDING' =
    input.paymentStatus === 'PENDING' ? 'PENDING' : 'PAID';
  const cleanPaidTo = input.paidTo?.trim() || null;
  const cleanRemarks = input.remarks?.trim() || null;

  const dupTuple = input.allExpenses.find(
    (e) =>
      e.meta.syncUuid !== existing.meta.syncUuid &&
      !e.meta.deleted &&
      !e.data.isDeleted &&
      e.data.expenseDate === cleanDate &&
      e.data.category === input.category &&
      e.data.paymentMode === input.paymentMode &&
      e.data.title.trim().toLowerCase() === cleanTitle.toLowerCase() &&
      toPaise(e.data.amount) === amountPaise &&
      (e.data.paidTo || '').trim().toLowerCase() === (cleanPaidTo || '').toLowerCase() &&
      (e.data.remarks || '').trim().toLowerCase() === (cleanRemarks || '').toLowerCase()
  );
  if (dupTuple) {
    throw new Error(
      `Duplicate expense entry already exists (${dupTuple.data.expenseNumber}).`
    );
  }

  const nowMillis = input.nowMillis ?? Date.now();
  const nextVersion = existing.meta.recordVersion + 1;
  const formattedAmount = formatPaise(amountPaise);
  const expense: DairyExpense = {
    ...existing.data,
    title: cleanTitle,
    category: input.category,
    amount: formattedAmount,
    expenseDate: cleanDate,
    paymentMode: input.paymentMode,
    paidTo: cleanPaidTo,
    remarks: cleanRemarks,
    paymentStatus: nextStatus,
    updatedBy: input.actorName,
    recordVersion: nextVersion,
    updatedAt: nowMillis,
  };

  return {
    expense,
    writes: [
      {
        entityType: 'DAIRY_EXPENSE',
        localRecordId: existing.data.expenseId,
        syncUuid: existing.meta.syncUuid,
        operationType: 'UPDATE',
        payload: expense as unknown as Record<string, unknown>,
        recordVersion: nextVersion,
        financialProtected: true,
        existingMeta: existing.meta,
      },
    ],
    audit: {
      moduleName: 'FINANCE',
      recordId: existing.data.expenseNumber,
      actionType: 'UPDATE_EXPENSE',
      diffSummary: `Updated ${expense.category} · ${expense.title} · ₹${existing.data.amount} → ₹${formattedAmount} (${nextStatus})`,
      previousValue: JSON.stringify({
        syncUuid: existing.meta.syncUuid,
        expenseId: existing.data.expenseId,
        expenseNumber: existing.data.expenseNumber,
        title: existing.data.title,
        category: existing.data.category,
        expenseDate: existing.data.expenseDate,
        amount: existing.data.amount,
        paymentMode: existing.data.paymentMode,
        paidTo: existing.data.paidTo ?? null,
        status: existing.data.paymentStatus,
      }),
      newValue: JSON.stringify({
        syncUuid: expense.syncUuid,
        expenseId: expense.expenseId,
        expenseNumber: expense.expenseNumber,
        title: expense.title,
        category: expense.category,
        expenseDate: expense.expenseDate,
        amount: formattedAmount,
        paymentMode: expense.paymentMode,
        paidTo: expense.paidTo ?? null,
        status: expense.paymentStatus,
      }),
    },
  };
}


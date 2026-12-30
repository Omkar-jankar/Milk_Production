import type {
  AdvanceAdjustment,
  Customer,
  CustomerAdvance,
  FeedOrder,
  LedgerTransaction,
  MilkType,
  OwnerWorkspaceData,
  Receipt,
  SalarySlip,
  SyncEntityType,
  SyncRecordMeta,
  SyncedItem,
} from '../types';
import { matchesCustomerIdentity } from './customerPortalPolicy.ts';
import { generateCollisionSafeNumericId } from './idGenerator.ts';

export const SOURCE_TEN_DAY_BILL_ADVANCE = 'TEN_DAY_BILL_ADVANCE';
export const SOURCE_TEN_DAY_BILL_FEED_ADJ = 'TEN_DAY_BILL_FEED_ADJ';
export const MAX_FIRESTORE_ATOMIC_WRITES = 500;
export const MAX_PAYLOAD_JSON_LENGTH = 64500;

export type SyncOperationKind =
  | 'CREATE'
  | 'UPDATE'
  | 'SOFT_DELETE'
  | 'RESTORE'
  | 'REVERSE_OR_CORRECT'
  | 'CONFLICT_RESOLVED';

export interface SyncWriteEntry {
  entityType: SyncEntityType;
  localRecordId: number;
  syncUuid: string;
  operationType: SyncOperationKind;
  payload: Record<string, unknown>;
  recordVersion: number;
  deleted?: boolean;
  financialProtected?: boolean;
  existingMeta?: SyncRecordMeta;
}

export interface AuditHistoryDraft {
  moduleName: string;
  recordId: string;
  actionType: string;
  diffSummary?: string;
  reasonRemark?: string;
  previousValue?: string | null;
  newValue?: string | null;
}

export interface FeedOrderAllocation {
  u: string; // FeedOrder syncUuid
  a: string; // Amount string scaled to 2 decimals
}

export interface TenDayBillPreview {
  entries: number;
  totalLiters: number;
  milkAmount: number;
  milkAmountPaise: number;
  avgFat: number;
  avgSnf: number;
  avgRate: number;
  /** Live pending advance balance currently stored on active ADVANCE records (paise). */
  livePendingAdvancePaise: number;
  /** Reversible advance deduction from the existing bill being regenerated (paise). */
  reversibleAdvancePaise: number;
  /** True available advance balance for this bill (live + reversible from existing bill). */
  pendingAdvance: number;
  pendingAdvancePaise: number;
  /** Live pending feed balance currently stored on eligible FEED_ORDER records (paise). */
  livePendingFeedPaise: number;
  /** Reversible feed deduction from the existing bill being regenerated (paise). */
  reversibleFeedPaise: number;
  /** True available feed balance for this bill (live + reversible from existing bill). */
  pendingFeed: number;
  pendingFeedPaise: number;
  existingSlip: SyncedItem<SalarySlip> | null;
  existingAdvanceTxCount: number;
  existingFeedTxCount: number;
  milkType: MilkType;
}

export interface TenDayBillPlanInput {
  data: OwnerWorkspaceData;
  customer: SyncedItem<Customer>;
  startDate: string;
  endDate: string;
  /** Desired advance deduction in INR (number or string). */
  advanceDeduction: number;
  /** Desired feed deduction in INR (number or string). */
  feedDeduction: number;
  isManuallyEdited: boolean;
  actorName: string;
  nowMillis?: number;
  idFactory?: (prefix: string) => string;
}

export interface TenDayBillPlanResult {
  writes: SyncWriteEntry[];
  salarySlip: SalarySlip;
  receipt: Receipt | null;
  audit: AuditHistoryDraft;
  summary: {
    milkAmountPaise: number;
    advanceDeductionPaise: number;
    feedDeductionPaise: number;
    netPayablePaise: number;
    reversedAdvancePaise: number;
    reversedFeedPaise: number;
    closingDuePaise: number;
    advanceAllocationsCount: number;
    feedAllocationsCount: number;
    isRegeneration: boolean;
  };
}

/** Exact half-away-from-zero integer division using BigInt to avoid float drift and overflow. */
export function roundDivideHalfUp(numerator: number, denominator: number): number {
  if (!Number.isFinite(numerator) || !Number.isFinite(denominator) || denominator === 0) return 0;
  const n = BigInt(Math.round(numerator));
  const d = BigInt(Math.round(denominator));
  const negative = (n < 0n) !== (d < 0n);
  const absN = n < 0n ? -n : n;
  const absD = d < 0n ? -d : d;
  const quotient = absN / absD;
  const remainder = absN % absD;
  const rounded = remainder * 2n >= absD ? quotient + 1n : quotient;
  return Number(negative ? -rounded : rounded);
}

/** Exact integer scaling from decimal string/number to integer minor units (half-up). */
export function toScaledInt(
  val: string | number | null | undefined,
  decimals: number
): number {
  const safeDecimals = Math.max(0, Math.min(6, Math.floor(decimals)));
  if (val === null || val === undefined || val === '') return 0;

  let str: string;
  if (typeof val === 'number') {
    if (!Number.isFinite(val)) return 0;
    if (Math.abs(val) > 1e13) {
      return Math.round(val * 10 ** safeDecimals);
    }
    str = val.toFixed(Math.max(safeDecimals + 4, 6));
  } else {
    str = String(val).trim();
  }

  const match = str.match(/^([+-])?(\d+)(?:\.(\d+))?(?:[eE]([+-]?\d+))?$/);
  if (!match) {
    // Handle leading decimal like ".50"
    const leadDec = str.match(/^([+-])?\.(\d+)$/);
    if (!leadDec) return 0;
    str = `${leadDec[1] || ''}0.${leadDec[2]}`;
    return toScaledInt(str, safeDecimals);
  }
  if (match[4]) {
    const parsed = Number(str);
    if (!Number.isFinite(parsed)) return 0;
    return toScaledInt(parsed.toFixed(Math.max(safeDecimals + 4, 6)), safeDecimals);
  }

  const negative = match[1] === '-';
  const intPart = match[2];
  const fracPart = match[3] || '';
  const scale = 10n ** BigInt(safeDecimals);
  const wholeScaled = BigInt(intPart) * scale;

  const paddedFrac = fracPart.padEnd(safeDecimals + 1, '0');
  const keepFrac = safeDecimals > 0 ? BigInt(paddedFrac.slice(0, safeDecimals)) : 0n;
  const roundDigit = Number(paddedFrac[safeDecimals] || '0');
  // Half-up rounding (matches Java BigDecimal RoundingMode.HALF_UP used on Android)
  let total = wholeScaled + keepFrac;
  if (roundDigit >= 5) {
    total += 1n;
  }
  const result = Number(negative ? -total : total);
  return Object.is(result, -0) ? 0 : result;
}

/** Exact integer paise conversion (half-up, zero IEEE-754 drift on strings like "1.005"). */
export function toPaise(val: string | number | null | undefined): number {
  return toScaledInt(val, 2);
}

/** Exact integer milli-units (e.g. milli-liters or milli-kg: 1.250 L = 1250). */
export function toMilliUnits(val: string | number | null | undefined): number {
  return toScaledInt(val, 3);
}

export function fromMilliUnits(milli: number): number {
  return Math.round(milli) / 1000;
}

export function formatMilliLiters(milli: number, decimals: number = 2): string {
  const safeDec = decimals === 3 ? 3 : 2;
  if (safeDec === 3) {
    const rounded = Math.round(milli);
    const sign = rounded < 0 ? '-' : '';
    const abs = Math.abs(rounded);
    return `${sign}${Math.floor(abs / 1000)}.${String(abs % 1000).padStart(3, '0')}`;
  }
  const centi = roundDivideHalfUp(milli, 10);
  const sign = centi < 0 ? '-' : '';
  const abs = Math.abs(centi);
  return `${sign}${Math.floor(abs / 100)}.${String(abs % 100).padStart(2, '0')}`;
}

export function fromPaise(paise: number): number {
  return Math.round(paise) / 100;
}

export function formatPaise(paise: number): string {
  const rounded = Math.round(paise);
  const sign = rounded < 0 ? '-' : '';
  const abs = Math.abs(rounded);
  return `${sign}${Math.floor(abs / 100)}.${String(abs % 100).padStart(2, '0')}`;
}

/** Exact milk value calculation: roundHalfUp(litersMilli * ratePaise / 1000). */
export function computeMilkAmountPaise(
  liters: string | number | null | undefined,
  ratePerLiter: string | number | null | undefined
): number {
  const litersMilli = toMilliUnits(liters);
  const ratePaise = toPaise(ratePerLiter);
  if (litersMilli <= 0 || ratePaise <= 0) return 0;
  return roundDivideHalfUp(litersMilli * ratePaise, 1000);
}

/** Exact weighted average rate in paise/L: roundHalfUp(amountPaise * 1000 / litersMilli). */
export function computeWeightedRatePaise(amountPaise: number, litersMilli: number): number {
  if (litersMilli <= 0 || amountPaise <= 0) return 0;
  return roundDivideHalfUp(amountPaise * 1000, litersMilli);
}

/** Exact percentage share in basis points (0..10000 -> e.g. 5425 = "54.25%"). */
export function computePercentageFormatted(part: number, whole: number): string {
  if (whole <= 0 || part <= 0) return '0.00%';
  const bps = roundDivideHalfUp(part * 10000, whole);
  const abs = Math.abs(bps);
  return `${Math.floor(abs / 100)}.${String(abs % 100).padStart(2, '0')}%`;
}

function sanitizeRecordKeyPart(raw: string): string {
  const cleaned = raw.replace(/[^a-zA-Z0-9_-]/g, '_').slice(0, 120);
  return cleaned || 'id_0';
}

function makeRecordKey(entityType: SyncEntityType, syncUuid: string): string {
  return sanitizeRecordKeyPart(`${entityType}_${syncUuid}`);
}

function defaultIdFactory(prefix: string): string {
  const g = globalThis as { crypto?: { randomUUID?: () => string } };
  const rand =
    g.crypto?.randomUUID?.().replace(/-/g, '').slice(0, 10) ??
    Math.random().toString(16).slice(2, 12).padEnd(10, '0');
  return `${prefix}_${Date.now()}_${rand}`;
}

// Strict customer identity matching is delegated to matchesCustomerIdentity (customerPortalPolicy.ts).

function isCashFeedOrder(order: FeedOrder): boolean {
  const mode = String(order.settlementMode || '').trim().toUpperCase();
  return mode === 'CASH' || mode === 'CASH_PAID';
}

function isAdvancePermanentlyClosed(adv: CustomerAdvance): boolean {
  const status = String(adv.status || '').trim().toUpperCase();
  return status === 'CANCELLED' || status === 'REVERSED';
}

function advanceStatusForBalance(remainingPaise: number, originalPaise: number): string {
  if (remainingPaise <= 0) return 'FULLY_ADJUSTED';
  if (remainingPaise >= originalPaise) return 'ACTIVE';
  return 'PARTIALLY_ADJUSTED';
}

function buildSlipMarker(slipSyncUuid: string): string {
  return `[SLIP:${slipSyncUuid}]`;
}

function buildTxMarker(txSyncUuid: string): string {
  return `[TX:${txSyncUuid}]`;
}

function buildFeedAllocRemarks(
  slipSyncUuid: string,
  version: number,
  allocations: FeedOrderAllocation[]
): string {
  return `${buildSlipMarker(slipSyncUuid)}[V:${version}][ALLOC:${JSON.stringify(allocations)}]`;
}

export function parseFeedAllocations(remarks: string | null | undefined): FeedOrderAllocation[] {
  if (!remarks) return [];
  const startIdx = remarks.indexOf('[ALLOC:');
  if (startIdx === -1) return [];
  const jsonStart = startIdx + '[ALLOC:'.length;
  const endIdx = remarks.indexOf(']]', jsonStart);
  if (endIdx === -1) return [];
  const rawJson = remarks.slice(jsonStart, endIdx + 1);
  try {
    const parsed = JSON.parse(rawJson);
    if (!Array.isArray(parsed)) return [];
    const result: FeedOrderAllocation[] = [];
    for (const entry of parsed) {
      if (
        entry &&
        typeof entry === 'object' &&
        typeof (entry as { u?: unknown }).u === 'string' &&
        (entry as { u: string }).u.trim().length > 0 &&
        typeof (entry as { a?: unknown }).a === 'string'
      ) {
        const amtPaise = toPaise((entry as { a: string }).a);
        if (amtPaise > 0) {
          result.push({ u: (entry as { u: string }).u, a: formatPaise(amtPaise) });
        }
      }
    }
    return result;
  } catch {
    return [];
  }
}

function isSlipLinkedLedgerTx(
  tx: SyncedItem<LedgerTransaction>,
  expectedSourceType: string,
  existingSlip: SyncedItem<SalarySlip>,
  customer: SyncedItem<Customer>,
  allCustomers: ReadonlyArray<SyncedItem<Customer>>
): boolean {
  if (tx.meta.deleted) return false;
  if (String(tx.data.status || '').toUpperCase() === 'REVERSED') return false;
  if (tx.data.sourceType !== expectedSourceType) return false;
  if (!matchesCustomerIdentity(tx.data.customerSyncUuid, tx.data.customerId, customer, allCustomers)) return false;

  if (tx.data.sourceSyncUuid && tx.data.sourceSyncUuid === existingSlip.meta.syncUuid) return true;
  if (tx.data.remarks && tx.data.remarks.includes(buildSlipMarker(existingSlip.meta.syncUuid))) return true;
  if (
    tx.data.sourceId != null &&
    tx.data.sourceId > 0 &&
    tx.data.sourceId === existingSlip.data.salarySlipId &&
    !tx.data.sourceSyncUuid
  ) {
    return true;
  }
  return false;
}

function findActiveLinkedAdvanceAdjustments(
  data: OwnerWorkspaceData,
  existingSlip: SyncedItem<SalarySlip>,
  linkedAdvTxs: SyncedItem<LedgerTransaction>[],
  customer: SyncedItem<Customer>
): SyncedItem<AdvanceAdjustment>[] {
  const slipMarker = buildSlipMarker(existingSlip.meta.syncUuid);
  const txMarkers = linkedAdvTxs.map((tx) => buildTxMarker(tx.meta.syncUuid));
  const txIds = new Set(linkedAdvTxs.map((tx) => tx.data.transactionId).filter((id) => id > 0));

  return data.advanceAdjustments.filter((adj) => {
    if (adj.meta.deleted) return false;
    if (String(adj.data.adjustmentKind || '').toUpperCase() === 'REVERSED') return false;
    if (!matchesCustomerIdentity(adj.data.customerSyncUuid, adj.data.customerId, customer, data.customers)) return false;
    const remarks = adj.data.remarks || '';
    if (remarks.includes(slipMarker)) return true;
    if (txMarkers.some((m) => remarks.includes(m))) return true;
    if (adj.data.targetTransactionId != null && txIds.has(adj.data.targetTransactionId)) return true;
    return false;
  });
}

function findExistingSlip(
  data: OwnerWorkspaceData,
  customer: SyncedItem<Customer>,
  startDate: string,
  endDate: string
): SyncedItem<SalarySlip> | null {
  return (
    data.salarySlips.find(
      (s) =>
        !s.meta.deleted &&
        matchesCustomerIdentity(s.data.customerSyncUuid, s.data.customerId, customer, data.customers) &&
        s.data.periodStartDate === startDate &&
        s.data.periodEndDate === endDate
    ) ?? null
  );
}

/**
 * Computes exact live bill preview metrics including reversible amounts from an
 * existing bill for the same producer and period (matching Android behavior so
 * regenerating a bill never hides its own prior deduction or over-deducts).
 */
export function computeBillPreview(
  data: OwnerWorkspaceData,
  customer: SyncedItem<Customer>,
  startDate: string,
  endDate: string
): TenDayBillPreview {
  const cols = data.collections.filter(
    (c) =>
      !c.meta.deleted &&
      !c.data.isDeleted &&
      !c.data.isReversed &&
      matchesCustomerIdentity(c.data.customerSyncUuid, c.data.customerId, customer, data.customers) &&
      c.data.collectionDate >= startDate &&
      c.data.collectionDate <= endDate
  );

  const totalLitersMilli = cols.reduce((s, c) => s + toMilliUnits(c.data.liters), 0);
  const totalLiters = fromMilliUnits(totalLitersMilli);
  const milkAmountPaise = cols.reduce((s, c) => s + toPaise(c.data.totalAmount), 0);
  const avgFat =
    totalLitersMilli > 0
      ? cols.reduce((s, c) => s + c.data.fat * toMilliUnits(c.data.liters), 0) / totalLitersMilli
      : 0;
  const avgSnf =
    totalLitersMilli > 0
      ? cols.reduce((s, c) => s + c.data.snf * toMilliUnits(c.data.liters), 0) / totalLitersMilli
      : 0;
  const avgRate = fromPaise(computeWeightedRatePaise(milkAmountPaise, totalLitersMilli));

  const existingSlip = findExistingSlip(data, customer, startDate, endDate);

  const livePendingAdvancePaise = data.advances
    .filter(
      (a) =>
        !a.meta.deleted &&
        matchesCustomerIdentity(a.data.customerSyncUuid, a.data.customerId, customer, data.customers) &&
        !isAdvancePermanentlyClosed(a.data)
    )
    .reduce((s, a) => s + Math.max(0, toPaise(a.data.remainingAmount)), 0);

  const livePendingFeedPaise = data.feedOrders
    .filter(
      (o) =>
        !o.meta.deleted &&
        !o.data.isDeleted &&
        matchesCustomerIdentity(o.data.customerSyncUuid, o.data.customerId, customer, data.customers) &&
        String(o.data.status || '').toUpperCase() !== 'CANCELLED' &&
        !isCashFeedOrder(o.data)
    )
    .reduce((s, o) => s + Math.max(0, toPaise(o.data.pendingDueAmount)), 0);

  let reversibleAdvancePaise = 0;
  let reversibleFeedPaise = 0;
  let existingAdvanceTxCount = 0;
  let existingFeedTxCount = 0;

  if (existingSlip) {
    const linkedAdvTxs = data.ledgerTransactions.filter((tx) =>
      isSlipLinkedLedgerTx(tx, SOURCE_TEN_DAY_BILL_ADVANCE, existingSlip, customer, data.customers)
    );
    existingAdvanceTxCount = linkedAdvTxs.length;
    const linkedAdjs = findActiveLinkedAdvanceAdjustments(data, existingSlip, linkedAdvTxs, customer);
    reversibleAdvancePaise = linkedAdjs.reduce((s, adj) => {
      const adv = data.advances.find(
        (a) =>
          !a.meta.deleted &&
          ((adj.data.advanceSyncUuid && a.meta.syncUuid === adj.data.advanceSyncUuid) ||
            a.data.advanceId === adj.data.advanceId)
      );
      if (!adv || isAdvancePermanentlyClosed(adv.data)) return s;
      const origPaise = Math.max(0, toPaise(adv.data.originalAmount));
      const curRemPaise = Math.max(0, toPaise(adv.data.remainingAmount));
      const adjPaise = Math.max(0, toPaise(adj.data.adjustmentAmount));
      const maxRestorable = Math.max(0, origPaise - curRemPaise);
      return s + Math.min(adjPaise, maxRestorable);
    }, 0);

    const linkedFeedTxs = data.ledgerTransactions.filter((tx) =>
      isSlipLinkedLedgerTx(tx, SOURCE_TEN_DAY_BILL_FEED_ADJ, existingSlip, customer, data.customers)
    );
    existingFeedTxCount = linkedFeedTxs.length;
    for (const ftx of linkedFeedTxs) {
      const allocs = parseFeedAllocations(ftx.data.remarks);
      for (const alloc of allocs) {
        const ord = data.feedOrders.find(
          (o) => !o.meta.deleted && !o.data.isDeleted && o.meta.syncUuid === alloc.u
        );
        if (!ord || isCashFeedOrder(ord.data)) continue;
        const billedPaise = Math.max(0, toPaise(ord.data.billDeductedAmount));
        const restorePaise = Math.min(toPaise(alloc.a), billedPaise);
        reversibleFeedPaise += restorePaise;
      }
    }
  }

  const pendingAdvancePaise = livePendingAdvancePaise + reversibleAdvancePaise;
  const pendingFeedPaise = livePendingFeedPaise + reversibleFeedPaise;
  const hasCow = cols.some((c) => c.data.milkType === 'COW');
  const hasBuffalo = cols.some((c) => c.data.milkType === 'BUFFALO');
  const milkType: MilkType =
    hasCow && hasBuffalo
      ? 'BOTH'
      : hasBuffalo
        ? 'BUFFALO'
        : hasCow
          ? 'COW'
          : customer.data.milkType;

  return {
    entries: cols.length,
    totalLiters,
    milkAmount: fromPaise(milkAmountPaise),
    milkAmountPaise,
    avgFat,
    avgSnf,
    avgRate,
    livePendingAdvancePaise,
    reversibleAdvancePaise,
    pendingAdvance: fromPaise(pendingAdvancePaise),
    pendingAdvancePaise,
    livePendingFeedPaise,
    reversibleFeedPaise,
    pendingFeed: fromPaise(pendingFeedPaise),
    pendingFeedPaise,
    existingSlip,
    existingAdvanceTxCount,
    existingFeedTxCount,
    milkType,
  };
}

/**
 * Pure atomic planner for 10-Day Bill generation & regeneration.
 *
 * Guarantees:
 * - Exact integer paise math.
 * - Reverses prior bill's linked ADVANCE_ADJUSTMENT + LEDGER_TRANSACTION + FEED_ORDER allocations
 *   exactly once before applying new deductions (zero duplicate deductions on regeneration).
 * - Preserves historical ADVANCE_ADJUSTMENT rows by marking them `adjustmentKind = 'REVERSED'`.
 * - Preserves historical LEDGER_TRANSACTION rows by marking them `status = 'REVERSED'`.
 * - Updates ADVANCE.remainingAmount & status (ACTIVE / PARTIALLY_ADJUSTED / FULLY_ADJUSTED).
 * - Updates FEED_ORDER.billDeductedAmount, pendingDueAmount, settlementMode='DEDUCT_FROM_BILL', status.
 * - Deduplicates every mutated document by recordKey so Firestore writes each doc at most once.
 * - Validates payload balance limits and Firestore atomic batch limits before returning.
 */
export function buildTenDayBillPlan(input: TenDayBillPlanInput): TenDayBillPlanResult {
  const { data, customer, startDate, endDate, actorName } = input;
  const nowMillis = input.nowMillis ?? Date.now();
  const makeUuid = input.idFactory ?? defaultIdFactory;

  if (!startDate || !endDate || startDate > endDate) {
    throw new Error('Invalid billing period. Start date must be on or before end date.');
  }

  const preview = computeBillPreview(data, customer, startDate, endDate);
  if (preview.entries === 0) {
    throw new Error('No milk collections found in this period for the selected producer.');
  }

  const requestedAdvPaise = toPaise(input.advanceDeduction);
  const requestedFeedPaise = toPaise(input.feedDeduction);
  if (requestedAdvPaise < 0 || requestedFeedPaise < 0) {
    throw new Error('Deduction amounts cannot be negative.');
  }

  const existingSlip = preview.existingSlip;
  const isRegeneration = existingSlip !== null;
  const salarySlipId = existingSlip
    ? existingSlip.data.salarySlipId
    : generateCollisionSafeNumericId(nowMillis);
  const slipSyncUuid = existingSlip ? existingSlip.meta.syncUuid : makeUuid('SLIP');
  const nextSlipVersion = existingSlip ? existingSlip.meta.recordVersion + 1 : 1;
  const slipNumber =
    existingSlip?.data.slipNumber ||
    `BILL-${customer.data.customerCode}-${startDate.replace(/-/g, '')}`;

  // Track writes keyed by recordKey so each Firestore document is mutated at most once.
  const writeMap = new Map<string, SyncWriteEntry>();
  const stageWrite = (entry: SyncWriteEntry) => {
    const key = makeRecordKey(entry.entityType, entry.syncUuid);
    const prev = writeMap.get(key);
    if (prev && prev.existingMeta && !entry.existingMeta) {
      entry = { ...entry, existingMeta: prev.existingMeta };
    }
    writeMap.set(key, entry);
  };

  // Working copies of customer's advances and feed orders keyed by syncUuid.
  const advState = new Map<string, { meta: SyncRecordMeta; data: CustomerAdvance; dirty: boolean }>();
  for (const item of data.advances) {
    if (item.meta.deleted) continue;
    if (!matchesCustomerIdentity(item.data.customerSyncUuid, item.data.customerId, customer, data.customers)) continue;
    if (isAdvancePermanentlyClosed(item.data)) continue;
    advState.set(item.meta.syncUuid, { meta: item.meta, data: { ...item.data }, dirty: false });
  }

  const feedState = new Map<string, { meta: SyncRecordMeta; data: FeedOrder; dirty: boolean }>();
  for (const item of data.feedOrders) {
    if (item.meta.deleted || item.data.isDeleted) continue;
    if (!matchesCustomerIdentity(item.data.customerSyncUuid, item.data.customerId, customer, data.customers)) continue;
    if (String(item.data.status || '').toUpperCase() === 'CANCELLED') continue;
    if (isCashFeedOrder(item.data)) continue;
    feedState.set(item.meta.syncUuid, { meta: item.meta, data: { ...item.data }, dirty: false });
  }

  // Track collision-safe IDs for newly generated ledger transactions and adjustments.
  const nextGeneratedId = () => generateCollisionSafeNumericId(nowMillis);

  let reversedAdvancePaise = 0;
  let reversedFeedPaise = 0;

  // Step 1: If regenerating an existing bill, reverse its linked ledger transactions,
  //         advance adjustments, and feed order allocations EXACTLY ONCE on working state.
  if (existingSlip) {
    const linkedAdvTxs = data.ledgerTransactions.filter((tx) =>
      isSlipLinkedLedgerTx(tx, SOURCE_TEN_DAY_BILL_ADVANCE, existingSlip, customer, data.customers)
    );
    const linkedAdjs = findActiveLinkedAdvanceAdjustments(data, existingSlip, linkedAdvTxs, customer);

    for (const adj of linkedAdjs) {
      const targetAdv =
        (adj.data.advanceSyncUuid ? advState.get(adj.data.advanceSyncUuid) : undefined) ??
        Array.from(advState.values()).find((a) => a.data.advanceId === adj.data.advanceId);

      if (targetAdv) {
        const origPaise = Math.max(0, toPaise(targetAdv.data.originalAmount));
        const curRemPaise = Math.max(0, toPaise(targetAdv.data.remainingAmount));
        const restoreRaw = Math.max(0, toPaise(adj.data.adjustmentAmount));
        const restoredPaise = Math.min(origPaise, curRemPaise + restoreRaw);
        reversedAdvancePaise += Math.max(0, restoredPaise - curRemPaise);

        targetAdv.data = {
          ...targetAdv.data,
          remainingAmount: formatPaise(restoredPaise),
          status: advanceStatusForBalance(restoredPaise, origPaise),
          updatedAt: nowMillis,
        };
        targetAdv.dirty = true;
      }

      const revAdjVersion = adj.meta.recordVersion + 1;
      const revRemarks = [
        adj.data.remarks?.trim() || '',
        `Reversed: superseded by ${slipNumber} v${nextSlipVersion} (orig=${adj.data.adjustmentKind})`,
      ]
        .filter(Boolean)
        .join(' | ');
      const reversedAdjPayload: AdvanceAdjustment = {
        ...adj.data,
        adjustmentKind: 'REVERSED',
        remarks: revRemarks,
        recordVersion: revAdjVersion,
        updatedAt: nowMillis,
      };
      stageWrite({
        entityType: 'ADVANCE_ADJUSTMENT',
        localRecordId: adj.data.adjustmentId,
        syncUuid: adj.meta.syncUuid,
        operationType: 'UPDATE',
        payload: reversedAdjPayload as unknown as Record<string, unknown>,
        recordVersion: revAdjVersion,
        financialProtected: true,
        existingMeta: adj.meta,
      });
    }

    for (const advTx of linkedAdvTxs) {
      const revTxVersion = advTx.meta.recordVersion + 1;
      const reversedTxPayload: LedgerTransaction = {
        ...advTx.data,
        status: 'REVERSED',
        remarks: [
          advTx.data.remarks?.trim() || '',
          `Reversed by ${slipNumber} v${nextSlipVersion}`,
        ]
          .filter(Boolean)
          .join(' | '),
        recordVersion: revTxVersion,
        updatedAt: nowMillis,
      };
      stageWrite({
        entityType: 'LEDGER_TRANSACTION',
        localRecordId: advTx.data.transactionId,
        syncUuid: advTx.meta.syncUuid,
        operationType: 'REVERSE_OR_CORRECT',
        payload: reversedTxPayload as unknown as Record<string, unknown>,
        recordVersion: revTxVersion,
        financialProtected: true,
        existingMeta: advTx.meta,
      });
    }

    const linkedFeedTxs = data.ledgerTransactions.filter((tx) =>
      isSlipLinkedLedgerTx(tx, SOURCE_TEN_DAY_BILL_FEED_ADJ, existingSlip, customer, data.customers)
    );
    for (const ftx of linkedFeedTxs) {
      const allocs = parseFeedAllocations(ftx.data.remarks);
      for (const alloc of allocs) {
        const ord = feedState.get(alloc.u);
        if (!ord) continue;
        const billedPaise = Math.max(0, toPaise(ord.data.billDeductedAmount));
        const pendingPaise = Math.max(0, toPaise(ord.data.pendingDueAmount));
        const totalPaise = Math.max(0, toPaise(ord.data.totalAmount));
        const paidAtSalePaise = Math.max(0, toPaise(ord.data.paidAtSaleAmount));
        const paidLaterPaise = Math.max(0, toPaise(ord.data.paidLaterAmount));
        const maxPending = Math.max(0, totalPaise - paidAtSalePaise - paidLaterPaise);
        const restorePaise = Math.min(toPaise(alloc.a), billedPaise);
        if (restorePaise <= 0) continue;

        const nextBilledPaise = Math.max(0, billedPaise - restorePaise);
        const nextPendingPaise = Math.min(maxPending, pendingPaise + restorePaise);
        const currentStatus = String(ord.data.status || '').toUpperCase();
        const nextStatus =
          nextPendingPaise > 0 && currentStatus === 'PAID' ? 'DUE' : ord.data.status;

        reversedFeedPaise += restorePaise;
        ord.data = {
          ...ord.data,
          billDeductedAmount: formatPaise(nextBilledPaise),
          pendingDueAmount: formatPaise(nextPendingPaise),
          status: nextStatus,
          updatedAt: nowMillis,
        };
        ord.dirty = true;
      }

      const revFeedTxVersion = ftx.meta.recordVersion + 1;
      const reversedFeedTxPayload: LedgerTransaction = {
        ...ftx.data,
        status: 'REVERSED',
        remarks: [
          ftx.data.remarks?.trim() || '',
          `Reversed by ${slipNumber} v${nextSlipVersion}`,
        ]
          .filter(Boolean)
          .join(' | '),
        recordVersion: revFeedTxVersion,
        updatedAt: nowMillis,
      };
      stageWrite({
        entityType: 'LEDGER_TRANSACTION',
        localRecordId: ftx.data.transactionId,
        syncUuid: ftx.meta.syncUuid,
        operationType: 'REVERSE_OR_CORRECT',
        payload: reversedFeedTxPayload as unknown as Record<string, unknown>,
        recordVersion: revFeedTxVersion,
        financialProtected: true,
        existingMeta: ftx.meta,
      });
    }
  }

  // Step 2: Validate requested deductions against restored live balances.
  const availableAdvPaise = Array.from(advState.values()).reduce(
    (s, a) => s + Math.max(0, toPaise(a.data.remainingAmount)),
    0
  );
  const availableFeedPaise = Array.from(feedState.values()).reduce(
    (s, o) => s + Math.max(0, toPaise(o.data.pendingDueAmount)),
    0
  );

  if (requestedAdvPaise > availableAdvPaise) {
    throw new Error(
      `Advance deduction (₹${formatPaise(requestedAdvPaise)}) exceeds pending advance (₹${formatPaise(availableAdvPaise)}).`
    );
  }
  if (requestedFeedPaise > availableFeedPaise) {
    throw new Error(
      `Feed deduction (₹${formatPaise(requestedFeedPaise)}) exceeds pending feed due (₹${formatPaise(availableFeedPaise)}).`
    );
  }

  // Step 3: Allocate new advance deduction FIFO across working advances.
  let advanceAllocationsCount = 0;
  if (requestedAdvPaise > 0) {
    const advTxId = nextGeneratedId();
    const advTxUuid = makeUuid('TX');
    const advTxPayload: LedgerTransaction = {
      transactionId: advTxId,
      customerId: customer.data.customerId,
      customerSyncUuid: customer.meta.syncUuid,
      customerCodeSnapshot: customer.data.customerCode,
      transactionDate: endDate,
      transactionType: 'ADVANCE_ADJUSTMENT',
      creditAmount: '0.00',
      debitAmount: formatPaise(requestedAdvPaise),
      description: `10-day bill advance deduction (${slipNumber} v${nextSlipVersion})`,
      sourceType: SOURCE_TEN_DAY_BILL_ADVANCE,
      sourceId: salarySlipId,
      sourceSyncUuid: slipSyncUuid,
      referenceNumber: `${slipNumber}-V${nextSlipVersion}`,
      status: 'POSTED',
      remarks: `${buildSlipMarker(slipSyncUuid)}[V:${nextSlipVersion}]`,
      recordVersion: 1,
      syncUuid: advTxUuid,
      updatedAt: nowMillis,
    };
    stageWrite({
      entityType: 'LEDGER_TRANSACTION',
      localRecordId: advTxId,
      syncUuid: advTxUuid,
      operationType: 'CREATE',
      payload: advTxPayload as unknown as Record<string, unknown>,
      recordVersion: 1,
      financialProtected: true,
    });

    const sortedAdvances = Array.from(advState.values()).sort((a, b) => {
      const dateCmp = a.data.advanceDate.localeCompare(b.data.advanceDate);
      if (dateCmp !== 0) return dateCmp;
      return a.data.advanceId - b.data.advanceId;
    });

    let remainingToAllocate = requestedAdvPaise;
    for (const adv of sortedAdvances) {
      if (remainingToAllocate <= 0) break;
      const curRemPaise = Math.max(0, toPaise(adv.data.remainingAmount));
      if (curRemPaise <= 0) continue;
      const origPaise = Math.max(curRemPaise, toPaise(adv.data.originalAmount));
      const takePaise = Math.min(curRemPaise, remainingToAllocate);
      const nextRemPaise = Math.max(0, curRemPaise - takePaise);

      adv.data = {
        ...adv.data,
        remainingAmount: formatPaise(nextRemPaise),
        status: advanceStatusForBalance(nextRemPaise, origPaise),
        updatedAt: nowMillis,
      };
      adv.dirty = true;

      const adjId = nextGeneratedId();
      const adjUuid = makeUuid('ADJ');
      const adjPayload: AdvanceAdjustment = {
        adjustmentId: adjId,
        advanceId: adv.data.advanceId,
        advanceSyncUuid: adv.meta.syncUuid,
        customerId: customer.data.customerId,
        customerSyncUuid: customer.meta.syncUuid,
        customerCodeSnapshot: customer.data.customerCode,
        adjustmentDate: endDate,
        adjustmentAmount: formatPaise(takePaise),
        adjustmentKind: 'BILL_ADJUSTMENT',
        targetTransactionId: advTxId,
        remarks: `10-day bill ${slipNumber} v${nextSlipVersion} ${buildSlipMarker(slipSyncUuid)}${buildTxMarker(advTxUuid)}`,
        recordVersion: 1,
        syncUuid: adjUuid,
        updatedAt: nowMillis,
      };
      stageWrite({
        entityType: 'ADVANCE_ADJUSTMENT',
        localRecordId: adjId,
        syncUuid: adjUuid,
        operationType: 'CREATE',
        payload: adjPayload as unknown as Record<string, unknown>,
        recordVersion: 1,
        financialProtected: true,
      });

      remainingToAllocate -= takePaise;
      advanceAllocationsCount += 1;
    }

    if (remainingToAllocate > 0) {
      throw new Error('Unable to allocate full advance deduction across active advance records.');
    }
  }

  // Step 4: Allocate new feed deduction FIFO across working feed orders.
  const feedAllocations: FeedOrderAllocation[] = [];
  if (requestedFeedPaise > 0) {
    const sortedOrders = Array.from(feedState.values()).sort((a, b) => {
      const dateCmp = a.data.saleDate.localeCompare(b.data.saleDate);
      if (dateCmp !== 0) return dateCmp;
      return a.data.orderId - b.data.orderId;
    });

    let remainingToAllocate = requestedFeedPaise;
    for (const ord of sortedOrders) {
      if (remainingToAllocate <= 0) break;
      const curPendingPaise = Math.max(0, toPaise(ord.data.pendingDueAmount));
      if (curPendingPaise <= 0) continue;
      const curBilledPaise = Math.max(0, toPaise(ord.data.billDeductedAmount));
      const takePaise = Math.min(curPendingPaise, remainingToAllocate);
      const nextBilledPaise = curBilledPaise + takePaise;
      const nextPendingPaise = Math.max(0, curPendingPaise - takePaise);
      const currentStatus = String(ord.data.status || '').toUpperCase();
      // Preserve Android COMPLETED status; transition Web DUE orders to PAID when settled.
      const nextStatus =
        nextPendingPaise === 0 && currentStatus === 'DUE' ? 'PAID' : ord.data.status;

      ord.data = {
        ...ord.data,
        billDeductedAmount: formatPaise(nextBilledPaise),
        pendingDueAmount: formatPaise(nextPendingPaise),
        settlementMode: 'DEDUCT_FROM_BILL',
        status: nextStatus,
        updatedAt: nowMillis,
      };
      ord.dirty = true;
      feedAllocations.push({ u: ord.meta.syncUuid, a: formatPaise(takePaise) });
      remainingToAllocate -= takePaise;
    }

    if (remainingToAllocate > 0) {
      throw new Error('Unable to allocate full feed deduction across pending feed orders.');
    }

    const feedTxId = nextGeneratedId();
    const feedTxUuid = makeUuid('TX');
    const feedTxPayload: LedgerTransaction = {
      transactionId: feedTxId,
      customerId: customer.data.customerId,
      customerSyncUuid: customer.meta.syncUuid,
      customerCodeSnapshot: customer.data.customerCode,
      transactionDate: endDate,
      transactionType: 'ANIMAL_FEED_ADJUSTMENT',
      creditAmount: '0.00',
      debitAmount: formatPaise(requestedFeedPaise),
      description: `10-day bill feed deduction (${slipNumber} v${nextSlipVersion})`,
      sourceType: SOURCE_TEN_DAY_BILL_FEED_ADJ,
      sourceId: salarySlipId,
      sourceSyncUuid: slipSyncUuid,
      referenceNumber: `${slipNumber}-FD-V${nextSlipVersion}`,
      status: 'POSTED',
      remarks: buildFeedAllocRemarks(slipSyncUuid, nextSlipVersion, feedAllocations),
      recordVersion: 1,
      syncUuid: feedTxUuid,
      updatedAt: nowMillis,
    };
    stageWrite({
      entityType: 'LEDGER_TRANSACTION',
      localRecordId: feedTxId,
      syncUuid: feedTxUuid,
      operationType: 'CREATE',
      payload: feedTxPayload as unknown as Record<string, unknown>,
      recordVersion: 1,
      financialProtected: true,
    });
  }

  // Stage every dirty ADVANCE and FEED_ORDER exactly ONCE with incremented recordVersion.
  for (const adv of advState.values()) {
    if (!adv.dirty) continue;
    const nextVersion = adv.meta.recordVersion + 1;
    const updatedPayload: CustomerAdvance = {
      ...adv.data,
      recordVersion: nextVersion,
      updatedAt: nowMillis,
    };
    stageWrite({
      entityType: 'ADVANCE',
      localRecordId: adv.data.advanceId,
      syncUuid: adv.meta.syncUuid,
      operationType: 'UPDATE',
      payload: updatedPayload as unknown as Record<string, unknown>,
      recordVersion: nextVersion,
      financialProtected: true,
      existingMeta: adv.meta,
    });
  }

  for (const ord of feedState.values()) {
    if (!ord.dirty) continue;
    const nextVersion = ord.meta.recordVersion + 1;
    const updatedPayload: FeedOrder = {
      ...ord.data,
      recordVersion: nextVersion,
      updatedAt: nowMillis,
    };
    stageWrite({
      entityType: 'FEED_ORDER',
      localRecordId: ord.data.orderId,
      syncUuid: ord.meta.syncUuid,
      operationType: 'UPDATE',
      payload: updatedPayload as unknown as Record<string, unknown>,
      recordVersion: nextVersion,
      financialProtected: true,
      existingMeta: ord.meta,
    });
  }

  // Step 5: Build SalarySlip & matching Receipt.
  const netPayablePaise = Math.max(
    0,
    preview.milkAmountPaise - requestedAdvPaise - requestedFeedPaise
  );
  const closingDuePaise = Math.max(
    0,
    availableAdvPaise - requestedAdvPaise + availableFeedPaise - requestedFeedPaise
  );

  const salarySlip: SalarySlip = {
    salarySlipId,
    customerId: customer.data.customerId,
    customerSyncUuid: customer.meta.syncUuid,
    customerCodeSnapshot: customer.data.customerCode,
    slipNumber,
    periodStartDate: startDate,
    periodEndDate: endDate,
    milkType: preview.milkType,
    totalEntries: preview.entries,
    totalLiters: Number(preview.totalLiters.toFixed(2)),
    avgFat: Number(preview.avgFat.toFixed(2)),
    avgSnf: Number(preview.avgSnf.toFixed(2)),
    ratePerLiterText: formatPaise(Math.round(preview.avgRate * 100)),
    milkAmountText: formatPaise(preview.milkAmountPaise),
    openingBalanceText: formatPaise(availableAdvPaise + availableFeedPaise),
    deductionsText: formatPaise(requestedFeedPaise),
    advancesAdjustedText: formatPaise(requestedAdvPaise),
    netPayableText: formatPaise(netPayablePaise),
    closingDueText: formatPaise(closingDuePaise),
    isManuallyEdited: input.isManuallyEdited,
    modifiedBy: actorName,
    modifiedAt: nowMillis,
    recordVersion: nextSlipVersion,
    syncUuid: slipSyncUuid,
    updatedAt: nowMillis,
  };

  stageWrite({
    entityType: 'SALARY_SLIP',
    localRecordId: salarySlipId,
    syncUuid: slipSyncUuid,
    operationType: existingSlip ? 'UPDATE' : 'CREATE',
    payload: salarySlip as unknown as Record<string, unknown>,
    recordVersion: nextSlipVersion,
    financialProtected: true,
    existingMeta: existingSlip?.meta,
  });

  const existingReceipt = data.receipts.find(
    (r) =>
      !r.meta.deleted &&
      (r.data.receiptNumber === `RCPT-${slipNumber}` ||
        (r.data.receiptType === 'TEN_DAY_SLIP' &&
          matchesCustomerIdentity(r.data.customerSyncUuid, r.data.customerId, customer, data.customers) &&
          r.data.periodStartDate === startDate &&
          r.data.periodEndDate === endDate))
  );

  let receipt: Receipt | null = null;
  if (!existingReceipt) {
    const receiptId = generateCollisionSafeNumericId(nowMillis);
    const rUuid = makeUuid('RCPT');
    receipt = {
      receiptId,
      receiptNumber: `RCPT-${slipNumber}`,
      receiptType: 'TEN_DAY_SLIP',
      customerId: customer.data.customerId,
      customerSyncUuid: customer.meta.syncUuid,
      customerCodeSnapshot: customer.data.customerCode,
      periodStartDate: startDate,
      periodEndDate: endDate,
      amountText: formatPaise(netPayablePaise),
      rateStatusSnapshot: 'CALCULATED',
      generatedAt: nowMillis,
      fileName: `${slipNumber}.pdf`,
      status: 'GENERATED',
      recordVersion: 1,
      syncUuid: rUuid,
      updatedAt: nowMillis,
    };
    stageWrite({
      entityType: 'RECEIPT',
      localRecordId: receiptId,
      syncUuid: rUuid,
      operationType: 'CREATE',
      payload: receipt as unknown as Record<string, unknown>,
      recordVersion: 1,
      financialProtected: true,
    });
  } else {
    const nextReceiptVersion = existingReceipt.meta.recordVersion + 1;
    receipt = {
      ...existingReceipt.data,
      amountText: formatPaise(netPayablePaise),
      status: 'GENERATED',
      recordVersion: nextReceiptVersion,
      updatedAt: nowMillis,
    };
    stageWrite({
      entityType: 'RECEIPT',
      localRecordId: existingReceipt.data.receiptId,
      syncUuid: existingReceipt.meta.syncUuid,
      operationType: 'UPDATE',
      payload: receipt as unknown as Record<string, unknown>,
      recordVersion: nextReceiptVersion,
      financialProtected: true,
      existingMeta: existingReceipt.meta,
    });
  }

  const writes = Array.from(writeMap.values());
  // Each SyncWriteEntry writes 2 Firestore docs (sync_records + sync_operations) + 1 audit_history doc.
  const totalFirestoreWrites = writes.length * 2 + 1;
  if (totalFirestoreWrites > MAX_FIRESTORE_ATOMIC_WRITES) {
    throw new Error(
      `Bill requires ${totalFirestoreWrites} atomic Firestore writes, exceeding the ${MAX_FIRESTORE_ATOMIC_WRITES}-write transaction limit. Reduce the number of open advances/feed orders or settle older entries first.`
    );
  }

  const audit: AuditHistoryDraft = {
    moduleName: 'BILL',
    recordId: slipNumber,
    actionType: isRegeneration ? 'REGENERATE' : 'GENERATE',
    previousValue: existingSlip
      ? `v${existingSlip.meta.recordVersion}: adv=${existingSlip.data.advancesAdjustedText}, feed=${existingSlip.data.deductionsText}, net=${existingSlip.data.netPayableText}`
      : null,
    newValue: `v${nextSlipVersion}: adv=${formatPaise(requestedAdvPaise)}, feed=${formatPaise(requestedFeedPaise)}, net=${formatPaise(netPayablePaise)}`,
    diffSummary: `${customer.data.customerCode} · Milk ₹${formatPaise(preview.milkAmountPaise)} · Adv -₹${formatPaise(requestedAdvPaise)} · Feed -₹${formatPaise(requestedFeedPaise)} · Net ₹${formatPaise(netPayablePaise)}${
      isRegeneration
        ? ` (reversed adv ₹${formatPaise(reversedAdvancePaise)}, feed ₹${formatPaise(reversedFeedPaise)})`
        : ''
    }`,
  };

  return {
    writes,
    salarySlip,
    receipt,
    audit,
    summary: {
      milkAmountPaise: preview.milkAmountPaise,
      advanceDeductionPaise: requestedAdvPaise,
      feedDeductionPaise: requestedFeedPaise,
      netPayablePaise,
      reversedAdvancePaise,
      reversedFeedPaise,
      closingDuePaise,
      advanceAllocationsCount,
      feedAllocationsCount: feedAllocations.length,
      isRegeneration,
    },
  };
}

import type {
  AdvanceAdjustment,
  Customer,
  CustomerAdvance,
  LedgerTransaction,
  OwnerWorkspaceData,
  SyncedItem,
} from '../types';
import {
  formatPaise,
  toPaise,
  type AuditHistoryDraft,
  type SyncWriteEntry,
} from './billEngine.ts';
import { matchesCustomerIdentity } from './customerPortalPolicy.ts';
import { generateCollisionSafeNumericId } from './idGenerator.ts';

function defaultUuid(prefix: string): string {
  const g = globalThis as { crypto?: { randomUUID?: () => string } };
  const rand =
    g.crypto?.randomUUID?.().replace(/-/g, '').slice(0, 10) ??
    Math.random().toString(16).slice(2, 12).padEnd(10, '0');
  return `${prefix}_${Date.now()}_${rand}`;
}

function makeUniqueNumericId(usedIds: Set<number>, nowMillis: number, idFactory?: () => number): number {
  let candidate = idFactory ? idFactory() : generateCollisionSafeNumericId(nowMillis);
  while (usedIds.has(candidate) || !Number.isSafeInteger(candidate) || candidate <= 0) {
    candidate = idFactory ? idFactory() : generateCollisionSafeNumericId(nowMillis);
  }
  usedIds.add(candidate);
  return candidate;
}

// Strict customer identity matching is delegated to matchesCustomerIdentity (customerPortalPolicy.ts).

function isAdvanceLockedStatus(status: string | null | undefined): boolean {
  const s = String(status || '').trim().toUpperCase();
  return s === 'CANCELLED' || s === 'REVERSED';
}

export function resolveAdvanceStatus(remainingPaise: number, originalPaise: number): string {
  if (remainingPaise <= 0) return 'FULLY_ADJUSTED';
  if (remainingPaise >= originalPaise) return 'ACTIVE';
  return 'PARTIALLY_ADJUSTED';
}

export interface AdvancePlanOutput {
  writes: SyncWriteEntry[];
  audit: AuditHistoryDraft;
}

export interface CreateAdvancePlanInput {
  data: OwnerWorkspaceData;
  customer: SyncedItem<Customer>;
  advanceDate: string;
  amount: number;
  purpose: string;
  paymentMode: string;
  referenceNumber?: string | null;
  remarks?: string | null;
  advanceSyncUuid?: string;
  nowMillis?: number;
  numericIdFactory?: () => number;
  uuidFactory?: (prefix: string) => string;
}

export function buildCreateAdvancePlan(input: CreateAdvancePlanInput): AdvancePlanOutput & {
  advance: CustomerAdvance;
  ledgerEntry: LedgerTransaction;
} {
  if (input.customer.meta.deleted || input.customer.data.isDeleted || input.customer.data.status !== 'ACTIVE') {
    throw new Error('Selected producer is inactive or deleted.');
  }
  const amountPaise = toPaise(input.amount);
  if (amountPaise <= 0) {
    throw new Error('Advance amount must be greater than zero.');
  }

  const nowMillis = input.nowMillis ?? Date.now();
  const makeUuid = input.uuidFactory ?? defaultUuid;
  const usedIds = new Set<number>();

  const advanceSyncUuid = input.advanceSyncUuid || makeUuid('ADV');
  const cleanRef = input.referenceNumber?.trim() || null;

  if (input.data.advances.some((a) => a.meta.syncUuid === advanceSyncUuid)) {
    throw new Error(`Duplicate advance record detected (${advanceSyncUuid}).`);
  }
  if (
    cleanRef &&
    input.data.advances.some(
      (a) =>
        !a.meta.deleted &&
        !isAdvanceLockedStatus(a.data.status) &&
        matchesCustomerIdentity(a.data.customerSyncUuid, a.data.customerId, input.customer, input.data.customers) &&
        (a.data.referenceNumber || '').trim().toLowerCase() === cleanRef.toLowerCase()
    )
  ) {
    throw new Error(
      `Duplicate advance reference "${cleanRef}" already exists for ${input.customer.data.customerCode}.`
    );
  }

  const advanceId = makeUniqueNumericId(usedIds, nowMillis, input.numericIdFactory);
  const txId = makeUniqueNumericId(usedIds, nowMillis, input.numericIdFactory);
  const txUuid = makeUuid('TX');

  const advance: CustomerAdvance = {
    advanceId,
    customerId: input.customer.data.customerId,
    customerSyncUuid: input.customer.meta.syncUuid,
    customerCodeSnapshot: input.customer.data.customerCode,
    advanceDate: input.advanceDate,
    originalAmount: formatPaise(amountPaise),
    remainingAmount: formatPaise(amountPaise),
    purpose: input.purpose.trim() || 'Advance',
    paymentMode: input.paymentMode,
    referenceNumber: cleanRef,
    status: 'ACTIVE',
    remarks: input.remarks?.trim() || null,
    recordVersion: 1,
    syncUuid: advanceSyncUuid,
    updatedAt: nowMillis,
  };

  const ledgerEntry: LedgerTransaction = {
    transactionId: txId,
    customerId: input.customer.data.customerId,
    customerSyncUuid: input.customer.meta.syncUuid,
    customerCodeSnapshot: input.customer.data.customerCode,
    transactionDate: input.advanceDate,
    transactionType: 'ADVANCE_GIVEN',
    creditAmount: '0.00',
    debitAmount: formatPaise(amountPaise),
    description: `Advance given (Adv #${advanceId}) — ${advance.purpose}`,
    sourceType: 'ADVANCE',
    sourceId: advanceId,
    sourceSyncUuid: advanceSyncUuid,
    referenceNumber: cleanRef,
    paymentMode: input.paymentMode,
    paymentType: 'ADVANCE',
    status: 'POSTED',
    remarks: advance.remarks,
    recordVersion: 1,
    syncUuid: txUuid,
    updatedAt: nowMillis,
  };

  const writes: SyncWriteEntry[] = [
    {
      entityType: 'ADVANCE',
      localRecordId: advanceId,
      syncUuid: advanceSyncUuid,
      operationType: 'CREATE',
      payload: advance as unknown as Record<string, unknown>,
      recordVersion: 1,
      financialProtected: true,
    },
    {
      entityType: 'LEDGER_TRANSACTION',
      localRecordId: txId,
      syncUuid: txUuid,
      operationType: 'CREATE',
      payload: ledgerEntry as unknown as Record<string, unknown>,
      recordVersion: 1,
      financialProtected: true,
    },
  ];

  const audit: AuditHistoryDraft = {
    moduleName: 'ADVANCE',
    recordId: String(advanceId),
    actionType: 'CREATE',
    diffSummary: `${input.customer.data.customerCode} · Issued ₹${advance.originalAmount} (${input.paymentMode})`,
  };

  return { writes, audit, advance, ledgerEntry };
}

export interface EditAdvancePlanInput {
  data: OwnerWorkspaceData;
  existing: SyncedItem<CustomerAdvance>;
  advanceDate: string;
  originalAmount: number;
  purpose: string;
  paymentMode: string;
  referenceNumber?: string | null;
  remarks?: string | null;
  nowMillis?: number;
  numericIdFactory?: () => number;
  uuidFactory?: (prefix: string) => string;
}

export function buildEditAdvancePlan(input: EditAdvancePlanInput): AdvancePlanOutput & {
  updatedAdvance: CustomerAdvance;
  ledgerEntry: LedgerTransaction | null;
} {
  if (input.existing.meta.deleted || isAdvanceLockedStatus(input.existing.data.status)) {
    throw new Error('Cannot edit a deleted, cancelled, or reversed advance.');
  }
  const newOriginalPaise = toPaise(input.originalAmount);
  if (newOriginalPaise <= 0) {
    throw new Error('Advance amount must be greater than zero.');
  }

  const oldOriginalPaise = Math.max(0, toPaise(input.existing.data.originalAmount));
  const oldRemainingPaise = Math.max(0, toPaise(input.existing.data.remainingAmount));
  const alreadyAdjustedPaise = Math.max(0, oldOriginalPaise - oldRemainingPaise);

  if (newOriginalPaise < alreadyAdjustedPaise) {
    throw new Error(
      `Cannot reduce advance below already adjusted/repaid amount (₹${formatPaise(alreadyAdjustedPaise)}).`
    );
  }

  const cleanRef = input.referenceNumber?.trim() || null;
  if (
    cleanRef &&
    input.data.advances.some(
      (a) =>
        a.meta.syncUuid !== input.existing.meta.syncUuid &&
        !a.meta.deleted &&
        !isAdvanceLockedStatus(a.data.status) &&
        a.data.customerSyncUuid === input.existing.data.customerSyncUuid &&
        (a.data.referenceNumber || '').trim().toLowerCase() === cleanRef.toLowerCase()
    )
  ) {
    throw new Error(`Duplicate advance reference "${cleanRef}" already exists for this producer.`);
  }

  const nowMillis = input.nowMillis ?? Date.now();
  const makeUuid = input.uuidFactory ?? defaultUuid;
  const usedIds = new Set<number>();

  const newRemainingPaise = Math.max(0, newOriginalPaise - alreadyAdjustedPaise);
  const nextStatus =
    String(input.existing.data.status || '').toUpperCase() === 'CLOSED' && newRemainingPaise === 0
      ? 'CLOSED'
      : resolveAdvanceStatus(newRemainingPaise, newOriginalPaise);

  const nextVer = input.existing.meta.recordVersion + 1;
  const updatedAdvance: CustomerAdvance = {
    ...input.existing.data,
    advanceDate: input.advanceDate,
    originalAmount: formatPaise(newOriginalPaise),
    remainingAmount: formatPaise(newRemainingPaise),
    purpose: input.purpose.trim() || 'Advance',
    paymentMode: input.paymentMode,
    referenceNumber: cleanRef,
    status: nextStatus,
    remarks: input.remarks?.trim() || null,
    recordVersion: nextVer,
    updatedAt: nowMillis,
  };

  const writes: SyncWriteEntry[] = [
    {
      entityType: 'ADVANCE',
      localRecordId: input.existing.data.advanceId,
      syncUuid: input.existing.meta.syncUuid,
      operationType: 'UPDATE',
      payload: updatedAdvance as unknown as Record<string, unknown>,
      recordVersion: nextVer,
      financialProtected: true,
      existingMeta: input.existing.meta,
    },
  ];

  // Keep ledger net balance consistent when original advance amount changes without rewriting history.
  let ledgerEntry: LedgerTransaction | null = null;
  const deltaPaise = newOriginalPaise - oldOriginalPaise;
  if (deltaPaise !== 0) {
    const txId = makeUniqueNumericId(usedIds, nowMillis, input.numericIdFactory);
    const txUuid = makeUuid('TX');
    const absDelta = formatPaise(Math.abs(deltaPaise));
    ledgerEntry = {
      transactionId: txId,
      customerId: input.existing.data.customerId,
      customerSyncUuid: input.existing.data.customerSyncUuid,
      customerCodeSnapshot: input.existing.data.customerCodeSnapshot,
      transactionDate: input.advanceDate,
      transactionType: deltaPaise > 0 ? 'MANUAL_DEBIT_ADJUSTMENT' : 'MANUAL_CREDIT_ADJUSTMENT',
      creditAmount: deltaPaise < 0 ? absDelta : '0.00',
      debitAmount: deltaPaise > 0 ? absDelta : '0.00',
      description: `Advance #${input.existing.data.advanceId} edited (₹${formatPaise(oldOriginalPaise)} → ₹${formatPaise(newOriginalPaise)})`,
      sourceType: 'ADVANCE_EDIT',
      sourceId: input.existing.data.advanceId,
      sourceSyncUuid: input.existing.meta.syncUuid,
      referenceNumber: cleanRef,
      paymentMode: input.paymentMode,
      status: 'POSTED',
      remarks: updatedAdvance.remarks,
      recordVersion: 1,
      syncUuid: txUuid,
      updatedAt: nowMillis,
    };
    writes.push({
      entityType: 'LEDGER_TRANSACTION',
      localRecordId: txId,
      syncUuid: txUuid,
      operationType: 'CREATE',
      payload: ledgerEntry as unknown as Record<string, unknown>,
      recordVersion: 1,
      financialProtected: true,
    });
  }

  const audit: AuditHistoryDraft = {
    moduleName: 'ADVANCE',
    recordId: String(input.existing.data.advanceId),
    actionType: 'UPDATE',
    diffSummary: `${input.existing.data.customerCodeSnapshot} · ₹${formatPaise(oldOriginalPaise)} → ₹${formatPaise(newOriginalPaise)} (Remaining: ₹${updatedAdvance.remainingAmount})`,
  };

  return { writes, audit, updatedAdvance, ledgerEntry };
}

export interface AdjustAdvancePlanInput {
  data: OwnerWorkspaceData;
  existing: SyncedItem<CustomerAdvance>;
  adjustmentDate: string;
  amount: number;
  /** Matches Android AdvanceAdjustmentKind: BILL_ADJUSTMENT or CASH_RETURN (repayment). */
  adjustmentKind: 'BILL_ADJUSTMENT' | 'CASH_RETURN';
  paymentMode?: string | null;
  referenceNumber?: string | null;
  remarks?: string | null;
  adjustmentSyncUuid?: string;
  nowMillis?: number;
  numericIdFactory?: () => number;
  uuidFactory?: (prefix: string) => string;
}

export function buildAdjustAdvancePlan(input: AdjustAdvancePlanInput): AdvancePlanOutput & {
  updatedAdvance: CustomerAdvance;
  adjustment: AdvanceAdjustment;
  ledgerEntry: LedgerTransaction;
} {
  if (input.existing.meta.deleted || isAdvanceLockedStatus(input.existing.data.status)) {
    throw new Error('Cannot adjust or repay a deleted, cancelled, or reversed advance.');
  }
  const amountPaise = toPaise(input.amount);
  const originalPaise = Math.max(0, toPaise(input.existing.data.originalAmount));
  const remainingPaise = Math.max(0, toPaise(input.existing.data.remainingAmount));

  if (amountPaise <= 0) {
    throw new Error('Adjustment/repayment amount must be greater than zero.');
  }
  if (amountPaise > remainingPaise) {
    throw new Error(
      `Amount (₹${formatPaise(amountPaise)}) exceeds remaining advance balance (₹${formatPaise(remainingPaise)}).`
    );
  }

  const nowMillis = input.nowMillis ?? Date.now();
  const makeUuid = input.uuidFactory ?? defaultUuid;
  const usedIds = new Set<number>();
  const adjSyncUuid = input.adjustmentSyncUuid || makeUuid('ADJ');
  const cleanRef = input.referenceNumber?.trim() || null;
  const cleanRemarks = input.remarks?.trim() || (input.adjustmentKind === 'CASH_RETURN' ? 'Cash repayment (Web)' : 'Manual adjustment (Web)');

  // Duplicate adjustment guards
  if (input.data.advanceAdjustments.some((a) => a.meta.syncUuid === adjSyncUuid)) {
    throw new Error(`Duplicate advance adjustment detected (${adjSyncUuid}).`);
  }
  if (
    cleanRef &&
    input.data.ledgerTransactions.some(
      (tx) =>
        !tx.meta.deleted &&
        String(tx.data.status || '').toUpperCase() !== 'REVERSED' &&
        tx.data.sourceType === 'ADVANCE_ADJUSTMENT' &&
        tx.data.customerSyncUuid === input.existing.data.customerSyncUuid &&
        (tx.data.referenceNumber || '').trim().toLowerCase() === cleanRef.toLowerCase()
    )
  ) {
    throw new Error(`Duplicate advance adjustment/repayment reference "${cleanRef}".`);
  }

  const nextRemainingPaise = Math.max(0, remainingPaise - amountPaise);
  const nextStatus = resolveAdvanceStatus(nextRemainingPaise, originalPaise);
  const nextAdvVer = input.existing.meta.recordVersion + 1;

  const updatedAdvance: CustomerAdvance = {
    ...input.existing.data,
    remainingAmount: formatPaise(nextRemainingPaise),
    status: nextStatus,
    recordVersion: nextAdvVer,
    updatedAt: nowMillis,
  };

  const txId = makeUniqueNumericId(usedIds, nowMillis, input.numericIdFactory);
  const adjId = makeUniqueNumericId(usedIds, nowMillis, input.numericIdFactory);
  const txUuid = makeUuid('TX');

  const isRepayment = input.adjustmentKind === 'CASH_RETURN';
  const adjustment: AdvanceAdjustment = {
    adjustmentId: adjId,
    advanceId: input.existing.data.advanceId,
    advanceSyncUuid: input.existing.meta.syncUuid,
    customerId: input.existing.data.customerId,
    customerSyncUuid: input.existing.data.customerSyncUuid,
    customerCodeSnapshot: input.existing.data.customerCodeSnapshot,
    adjustmentDate: input.adjustmentDate,
    adjustmentAmount: formatPaise(amountPaise),
    adjustmentKind: input.adjustmentKind,
    targetTransactionId: txId,
    remarks: cleanRemarks,
    recordVersion: 1,
    syncUuid: adjSyncUuid,
    updatedAt: nowMillis,
  };

  const ledgerEntry: LedgerTransaction = {
    transactionId: txId,
    customerId: input.existing.data.customerId,
    customerSyncUuid: input.existing.data.customerSyncUuid,
    customerCodeSnapshot: input.existing.data.customerCodeSnapshot,
    transactionDate: input.adjustmentDate,
    transactionType: isRepayment ? 'ADVANCE_REPAYMENT' : 'ADVANCE_ADJUSTMENT',
    creditAmount: isRepayment ? formatPaise(amountPaise) : '0.00',
    debitAmount: isRepayment ? '0.00' : formatPaise(amountPaise),
    description: isRepayment
      ? `Advance repayment (Adv #${input.existing.data.advanceId})`
      : `Advance adjusted (Adv #${input.existing.data.advanceId})`,
    sourceType: 'ADVANCE_ADJUSTMENT',
    sourceId: adjId,
    sourceSyncUuid: adjSyncUuid,
    referenceNumber: cleanRef || input.existing.data.referenceNumber || null,
    paymentMode: isRepayment ? input.paymentMode || 'CASH' : null,
    paymentType: isRepayment ? 'REPAYMENT' : null,
    status: 'POSTED',
    remarks: cleanRemarks,
    recordVersion: 1,
    syncUuid: txUuid,
    updatedAt: nowMillis,
  };

  const writes: SyncWriteEntry[] = [
    {
      entityType: 'ADVANCE',
      localRecordId: input.existing.data.advanceId,
      syncUuid: input.existing.meta.syncUuid,
      operationType: 'UPDATE',
      payload: updatedAdvance as unknown as Record<string, unknown>,
      recordVersion: nextAdvVer,
      financialProtected: true,
      existingMeta: input.existing.meta,
    },
    {
      entityType: 'ADVANCE_ADJUSTMENT',
      localRecordId: adjId,
      syncUuid: adjSyncUuid,
      operationType: 'CREATE',
      payload: adjustment as unknown as Record<string, unknown>,
      recordVersion: 1,
      financialProtected: true,
    },
    {
      entityType: 'LEDGER_TRANSACTION',
      localRecordId: txId,
      syncUuid: txUuid,
      operationType: 'CREATE',
      payload: ledgerEntry as unknown as Record<string, unknown>,
      recordVersion: 1,
      financialProtected: true,
    },
  ];

  const audit: AuditHistoryDraft = {
    moduleName: 'ADVANCE',
    recordId: String(input.existing.data.advanceId),
    actionType: isRepayment ? 'REPAYMENT' : 'ADJUST',
    diffSummary: `${input.existing.data.customerCodeSnapshot} · ${isRepayment ? 'Repaid' : 'Adjusted'} ₹${formatPaise(amountPaise)} (Remaining: ₹${updatedAdvance.remainingAmount})`,
  };

  return { writes, audit, updatedAdvance, adjustment, ledgerEntry };
}

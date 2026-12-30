import type { SyncEntityType, SyncHealthStatus } from '../types.ts';
import type { SyncWriteEntry } from './billEngine.ts';
import { assertNoForbiddenOrCircularPayload } from './customerPortalPolicy.ts';

/** Matches firestore.rules `isValidSyncEntityType` allowlist identically. */
export const ANDROID_SYNC_ENTITY_TYPES: ReadonlySet<SyncEntityType> = new Set<SyncEntityType>([
  'CUSTOMER',
  'MILK_COLLECTION',
  'RATE_CHART',
  'RATE_ENTRY',
  'LEDGER_TRANSACTION',
  'ADVANCE',
  'ADVANCE_ADJUSTMENT',
  'RECEIPT',
  'DAIRY_PROFILE',
  'APP_SETTINGS',
  'FEED_PRODUCT',
  'FEED_STOCK_MOVEMENT',
  'FEED_PURCHASE',
  'FEED_ORDER',
  'FEED_PAYMENT',
  'DAIRY_EXPENSE',
  'DAIRY_INCOME',
  'SECURITY_EVENT',
  'SALARY_SLIP',
]);

/** Matches firestore.rules `isValidTenantSyncOperation` allowlist identically. */
export const ALLOWED_SYNC_OPERATION_TYPES: ReadonlySet<string> = new Set<string>([
  'CREATE',
  'UPDATE',
  'SOFT_DELETE',
  'RESTORE',
  'REVERSE_OR_CORRECT',
  'CONFLICT_RESOLVED',
]);

export function validateSyncWriteCompatibility(entry: SyncWriteEntry): void {
  if (!ANDROID_SYNC_ENTITY_TYPES.has(entry.entityType)) {
    throw new Error(`Unsupported Android sync entityType: "${entry.entityType}".`);
  }
  if (!ALLOWED_SYNC_OPERATION_TYPES.has(entry.operationType)) {
    throw new Error(`Unsupported sync operationType: "${entry.operationType}".`);
  }
  const syncUuid = String(entry.syncUuid || '').trim();
  if (!syncUuid || syncUuid.length > 128) {
    throw new Error(`Invalid syncUuid for ${entry.entityType} (must be 1-128 chars).`);
  }
  if (!Number.isSafeInteger(entry.localRecordId) || entry.localRecordId < 0) {
    throw new Error(`Invalid localRecordId for ${entry.entityType}: ${entry.localRecordId}`);
  }
  if (!Number.isSafeInteger(entry.recordVersion) || entry.recordVersion < 1 || entry.recordVersion > 100_000_000) {
    throw new Error(`Invalid recordVersion for ${entry.entityType}: ${entry.recordVersion}`);
  }
  if (!entry.payload || typeof entry.payload !== 'object') {
    throw new Error(`Missing payload object for ${entry.entityType}.`);
  }
  assertNoForbiddenOrCircularPayload(entry.payload, `${entry.entityType} sync payload`);
}

export type SyncErrorKind = 'CONFLICT' | 'OFFLINE_RETRYABLE' | 'FAILED';

export function classifySyncError(err: unknown, isOnline: boolean = true): SyncErrorKind {
  const code = String((err as { code?: string } | null)?.code || '').toLowerCase();
  const msg = (err instanceof Error ? err.message : String(err || '')).toLowerCase();

  if (
    msg.startsWith('conflict:') ||
    msg.includes('was updated on another device') ||
    msg.includes('already exists on the server') ||
    msg.includes('no longer exists on the server') ||
    msg.includes('recycle bin entry') ||
    code === 'aborted' ||
    code === 'already-exists'
  ) {
    return 'CONFLICT';
  }

  if (
    !isOnline ||
    code === 'unavailable' ||
    code === 'deadline-exceeded' ||
    code === 'resource-exhausted' ||
    msg.includes('offline') ||
    msg.includes('network') ||
    msg.includes('failed to fetch') ||
    msg.includes('client is offline')
  ) {
    return 'OFFLINE_RETRYABLE';
  }

  return 'FAILED';
}

export function resolveOverallSyncStatus(params: {
  conflictCount: number;
  failedCount: number;
  pendingCount: number;
  hasListenerError: boolean;
  isOnline: boolean;
}): { status: SyncHealthStatus; label: string; ok: boolean } {
  if (params.conflictCount > 0) {
    return { status: 'CONFLICT', label: `Conflict (${params.conflictCount})`, ok: false };
  }
  if (params.failedCount > 0 || params.hasListenerError) {
    const label = params.failedCount > 0 ? `Failed (${params.failedCount})` : 'Failed';
    return { status: 'FAILED', label, ok: false };
  }
  if (params.pendingCount > 0 || !params.isOnline) {
    const label = params.pendingCount > 0 ? `Pending (${params.pendingCount})` : 'Pending (Offline)';
    return { status: 'PENDING', label, ok: false };
  }
  return { status: 'SYNCED', label: 'Synced', ok: true };
}

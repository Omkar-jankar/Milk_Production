import type { AtomicRecycleBinOps } from './atomicSyncRunner.ts';
import type { AuditHistoryDraft, SyncWriteEntry } from './billEngine.ts';
import { assertNoForbiddenOrCircularPayload } from './customerPortalPolicy.ts';
import { isQuotaExceededError } from './quotaPolicy.ts';
import { classifySyncError } from './syncHealth.ts';

export type QueuedSyncItemStatus = 'PENDING' | 'FAILED' | 'CONFLICT';

export const SENSITIVE_PII_ENTITY_TYPES: ReadonlySet<string> = new Set<string>([
  'CUSTOMER',
  'MILK_COLLECTION',
  'LEDGER_TRANSACTION',
  'ADVANCE',
  'ADVANCE_ADJUSTMENT',
  'RECEIPT',
  'SALARY_SLIP',
  'FEED_ORDER',
  'FEED_PAYMENT',
  'DAIRY_PROFILE',
]);

export interface QueuedSyncItem {
  queueId: string;
  tenantDairyId: string;
  ownerUid?: string;
  fingerprint: string;
  summary: string;
  entityTypes: string[];
  entries: SyncWriteEntry[];
  audit?: AuditHistoryDraft;
  recycleOps?: AtomicRecycleBinOps;
  status: QueuedSyncItemStatus;
  attempts: number;
  lastError: string;
  createdAtMillis: number;
  updatedAtMillis: number;
}

export interface KeyValueStorage {
  getItem(key: string): string | null;
  setItem(key: string, value: string): void;
  removeItem?(key: string): void;
}

function sanitizeKeySegment(raw: string): string {
  return raw.replace(/[^A-Za-z0-9_-]/g, '_');
}

function storageKeyForScope(tenantDairyId: string, ownerUid?: string): string {
  const safeTenant = sanitizeKeySegment(tenantDairyId);
  const cleanOwner = typeof ownerUid === 'string' ? ownerUid.trim() : '';
  if (!cleanOwner) {
    return `dairysphere_web_sync_queue_${safeTenant}__unscoped`;
  }
  return `dairysphere_web_sync_queue_${safeTenant}__${sanitizeKeySegment(cleanOwner)}`;
}

export function itemContainsSensitivePii(item: QueuedSyncItem): boolean {
  if (item.entityTypes.some((t) => SENSITIVE_PII_ENTITY_TYPES.has(t))) {
    return true;
  }
  return item.entries.some((e) => SENSITIVE_PII_ENTITY_TYPES.has(e.entityType));
}

export function queueHasSensitivePii(items: ReadonlyArray<QueuedSyncItem>): boolean {
  return items.some(itemContainsSensitivePii);
}

export function buildSyncPlanFingerprint(
  entries: ReadonlyArray<SyncWriteEntry>,
  recycleOps?: AtomicRecycleBinOps
): string {
  const parts = entries
    .map((e) => `${e.entityType}:${e.syncUuid}:v${e.recordVersion}:${e.operationType}`)
    .sort();
  const rbCreateParts = (recycleOps?.creates ?? [])
    .map((c) => `RBC:${c.recycleUuid}:${c.entityType}:${c.originalRecordId}`)
    .sort();
  const rbUpdateParts = (recycleOps?.updates ?? [])
    .map((u) => `RBU:${u.recycleUuid}:${u.nextStatus}`)
    .sort();
  return [...parts, ...rbCreateParts, ...rbUpdateParts].join('|');
}

export function buildSyncPlanSummary(
  entries: ReadonlyArray<SyncWriteEntry>,
  audit?: AuditHistoryDraft
): string {
  if (audit?.diffSummary) {
    return `${audit.moduleName} ${audit.actionType}: ${audit.diffSummary}`.slice(0, 180);
  }
  const labels = entries.map((e) => `${e.entityType} (${e.operationType})`).slice(0, 3);
  return labels.join(', ') || 'Pending sync operation';
}

export class TenantOfflineSyncQueue {
  private readonly storage: KeyValueStorage;
  private readonly nowMillis: () => number;

  constructor(storage: KeyValueStorage, nowMillis: () => number = () => Date.now()) {
    this.storage = storage;
    this.nowMillis = nowMillis;
  }

  list(tenantDairyId: string, ownerUid?: string): QueuedSyncItem[] {
    const cleanOwner = typeof ownerUid === 'string' ? ownerUid.trim() : '';
    const raw = this.storage.getItem(storageKeyForScope(tenantDairyId, cleanOwner || undefined));
    if (!raw) return [];
    try {
      const parsed = JSON.parse(raw);
      if (!Array.isArray(parsed)) return [];
      return parsed.filter((item): item is QueuedSyncItem => {
        if (
          !item ||
          typeof item !== 'object' ||
          item.tenantDairyId !== tenantDairyId ||
          typeof item.queueId !== 'string' ||
          !Array.isArray(item.entries)
        ) {
          return false;
        }
        // Strict owner isolation: never expose another Owner's queued records on shared devices.
        if (cleanOwner) {
          return item.ownerUid === cleanOwner;
        }
        return !item.ownerUid;
      });
    } catch {
      return [];
    }
  }

  private save(tenantDairyId: string, items: QueuedSyncItem[], ownerUid?: string): void {
    const cleanOwner = typeof ownerUid === 'string' ? ownerUid.trim() : '';
    const key = storageKeyForScope(tenantDairyId, cleanOwner || undefined);
    if (items.length === 0 && this.storage.removeItem) {
      this.storage.removeItem(key);
      return;
    }
    this.storage.setItem(key, JSON.stringify(items));
  }

  /**
   * Removes all queued entries for the given tenant + owner scope only.
   * Never affects any other Owner's or tenant's queue.
   */
  clear(tenantDairyId: string, ownerUid?: string): number {
    const existing = this.list(tenantDairyId, ownerUid);
    const cleanOwner = typeof ownerUid === 'string' ? ownerUid.trim() : '';
    const key = storageKeyForScope(tenantDairyId, cleanOwner || undefined);
    if (this.storage.removeItem) {
      this.storage.removeItem(key);
    } else {
      this.storage.setItem(key, '[]');
    }
    return existing.length;
  }

  /**
   * Exports a plain JSON recovery bundle for the current tenant + owner scope so
   * users can back up pending/conflicting financial records before clearing a shared browser.
   * Note: this export is unencrypted JSON; users must store it safely.
   */
  exportRecoveryJson(tenantDairyId: string, ownerUid?: string): string {
    const items = this.list(tenantDairyId, ownerUid);
    return JSON.stringify(
      {
        format: 'dairysphere-web-offline-queue-recovery',
        version: 1,
        exportedAt: new Date(this.nowMillis()).toISOString(),
        tenantDairyId,
        ownerUid: ownerUid?.trim() || null,
        containsSensitivePii: queueHasSensitivePii(items),
        unencryptedNotice:
          'This file contains unencrypted business/customer records. Store it securely and delete it after recovery.',
        itemCount: items.length,
        items,
      },
      null,
      2
    );
  }

  /**
   * Enqueues a failed/offline/conflicting atomic sync plan idempotently.
   * Identical fingerprints update status/error without duplicating the entry.
   * Preserves CONFLICT status and sticky financialProtected flags.
   * Rejects circular references and forbidden credential keys before localStorage persistence.
   */
  enqueue(params: {
    tenantDairyId: string;
    ownerUid?: string;
    entries: ReadonlyArray<SyncWriteEntry>;
    audit?: AuditHistoryDraft;
    recycleOps?: AtomicRecycleBinOps;
    status: QueuedSyncItemStatus;
    lastError: string;
    queueIdFactory?: () => string;
  }): QueuedSyncItem {
    for (const entry of params.entries) {
      assertNoForbiddenOrCircularPayload(entry.payload, `offline queue ${entry.entityType} payload`);
    }
    if (params.audit) {
      assertNoForbiddenOrCircularPayload(params.audit, 'offline queue audit draft');
    }

    const cleanOwner = typeof params.ownerUid === 'string' ? params.ownerUid.trim() : '';
    const scopeOwner = cleanOwner || undefined;
    const normalizedEntries: SyncWriteEntry[] = params.entries.map((e) => ({
      ...e,
      financialProtected: e.existingMeta?.financialProtected ? true : Boolean(e.financialProtected),
    }));

    const items = this.list(params.tenantDairyId, scopeOwner);
    const fingerprint = buildSyncPlanFingerprint(normalizedEntries, params.recycleOps);
    const now = this.nowMillis();
    const existingIdx = items.findIndex((i) => i.fingerprint === fingerprint);

    if (existingIdx >= 0) {
      const existing = items[existingIdx];
      // Never downgrade a CONFLICT silently back to PENDING/FAILED without explicit review.
      const nextStatus: QueuedSyncItemStatus =
        existing.status === 'CONFLICT' && params.status !== 'CONFLICT'
          ? 'CONFLICT'
          : params.status;
      const mergedEntries = existing.entries.map((prev, idx) => {
        const incoming = normalizedEntries[idx];
        if (!incoming) return prev;
        return {
          ...prev,
          financialProtected: Boolean(
            prev.financialProtected ||
              prev.existingMeta?.financialProtected ||
              incoming.financialProtected ||
              incoming.existingMeta?.financialProtected
          ),
        };
      });
      const updated: QueuedSyncItem = {
        ...existing,
        entries: mergedEntries,
        status: nextStatus,
        attempts: existing.attempts + 1,
        lastError: params.lastError.slice(0, 500),
        updatedAtMillis: now,
      };
      items[existingIdx] = updated;
      this.save(params.tenantDairyId, items, scopeOwner);
      return updated;
    }

    const queueId = params.queueIdFactory
      ? params.queueIdFactory()
      : `QSYNC_${now}_${Math.random().toString(16).slice(2, 10)}`;
    const nextItem: QueuedSyncItem = {
      queueId,
      tenantDairyId: params.tenantDairyId,
      ...(scopeOwner ? { ownerUid: scopeOwner } : {}),
      fingerprint,
      summary: buildSyncPlanSummary(normalizedEntries, params.audit),
      entityTypes: Array.from(new Set(normalizedEntries.map((e) => e.entityType))),
      entries: normalizedEntries,
      audit: params.audit,
      recycleOps: params.recycleOps,
      status: params.status,
      attempts: 1,
      lastError: params.lastError.slice(0, 500),
      createdAtMillis: now,
      updatedAtMillis: now,
    };
    items.unshift(nextItem);
    this.save(params.tenantDairyId, items, scopeOwner);
    return nextItem;
  }

  remove(tenantDairyId: string, queueId: string, ownerUid?: string): boolean {
    const items = this.list(tenantDairyId, ownerUid);
    const next = items.filter((i) => i.queueId !== queueId);
    if (next.length === items.length) return false;
    this.save(tenantDairyId, next, ownerUid);
    return true;
  }

  markResult(
    tenantDairyId: string,
    queueId: string,
    status: QueuedSyncItemStatus,
    lastError: string,
    ownerUid?: string
  ): QueuedSyncItem | null {
    const items = this.list(tenantDairyId, ownerUid);
    const idx = items.findIndex((i) => i.queueId === queueId);
    if (idx < 0) return null;
    // Never downgrade an existing CONFLICT item silently.
    const nextStatus: QueuedSyncItemStatus =
      items[idx].status === 'CONFLICT' && status !== 'CONFLICT' ? 'CONFLICT' : status;
    const updated: QueuedSyncItem = {
      ...items[idx],
      status: nextStatus,
      attempts: items[idx].attempts + 1,
      lastError: lastError.slice(0, 500),
      updatedAtMillis: this.nowMillis(),
    };
    items[idx] = updated;
    this.save(tenantDairyId, items, ownerUid);
    return updated;
  }

  /**
   * Retries a single queued item safely.
   * CONFLICT items are NEVER retried automatically or blindly overwritten.
   */
  async retryItem(
    tenantDairyId: string,
    queueId: string,
    executor: (item: QueuedSyncItem) => Promise<void>,
    isOnline: boolean = true,
    ownerUid?: string
  ): Promise<{ outcome: 'SYNCED' | 'PENDING' | 'FAILED' | 'CONFLICT' | 'SKIPPED'; message: string }> {
    const item = this.list(tenantDairyId, ownerUid).find((i) => i.queueId === queueId);
    if (!item) {
      return { outcome: 'SKIPPED', message: 'Queued item not found.' };
    }
    if (item.status === 'CONFLICT') {
      return {
        outcome: 'CONFLICT',
        message: 'Conflict items cannot be auto-retried. Refresh server data and review before dismissing.',
      };
    }
    try {
      await executor(item);
      this.remove(tenantDairyId, queueId, ownerUid);
      return { outcome: 'SYNCED', message: 'Queued sync operation committed safely.' };
    } catch (err) {
      const msg = err instanceof Error ? err.message : String(err || 'Retry failed');
      const kind = classifySyncError(err, isOnline);
      const nextStatus: QueuedSyncItemStatus =
        kind === 'CONFLICT' ? 'CONFLICT' : kind === 'OFFLINE_RETRYABLE' ? 'PENDING' : 'FAILED';
      this.markResult(tenantDairyId, queueId, nextStatus, msg, ownerUid);
      return { outcome: nextStatus, message: msg };
    }
  }

  /**
   * Retries all non-conflict queued items in chronological (oldest-first) order.
   */
  async retryAllRetryable(
    tenantDairyId: string,
    executor: (item: QueuedSyncItem) => Promise<void>,
    isOnline: boolean = true,
    ownerUid?: string
  ): Promise<{
    synced: number;
    pending: number;
    failed: number;
    conflicts: number;
    quotaExceeded?: boolean;
  }> {
    const retryable = this.list(tenantDairyId, ownerUid)
      .filter((i) => i.status !== 'CONFLICT')
      .sort((a, b) => a.createdAtMillis - b.createdAtMillis);

    let synced = 0;
    let pending = 0;
    let failed = 0;
    let conflicts = 0;
    let quotaExceeded = false;
    for (const item of retryable) {
      const res = await this.retryItem(tenantDairyId, item.queueId, executor, isOnline, ownerUid);
      if (res.outcome === 'SYNCED') synced += 1;
      else if (res.outcome === 'PENDING') pending += 1;
      else if (res.outcome === 'CONFLICT') conflicts += 1;
      else if (res.outcome === 'FAILED') failed += 1;
      if (res.outcome !== 'SYNCED' && isQuotaExceededError(res.message)) {
        quotaExceeded = true;
        break;
      }
    }
    return { synced, pending, failed, conflicts, quotaExceeded };
  }

  counts(
    tenantDairyId: string,
    ownerUid?: string
  ): { pending: number; failed: number; conflict: number; total: number; hasSensitivePii: boolean } {
    const items = this.list(tenantDairyId, ownerUid);
    return {
      pending: items.filter((i) => i.status === 'PENDING').length,
      failed: items.filter((i) => i.status === 'FAILED').length,
      conflict: items.filter((i) => i.status === 'CONFLICT').length,
      total: items.length,
      hasSensitivePii: queueHasSensitivePii(items),
    };
  }
}

export function createBrowserOfflineSyncQueue(): TenantOfflineSyncQueue {
  const storage: KeyValueStorage = {
    getItem(key) {
      try {
        return window.localStorage.getItem(key);
      } catch {
        return null;
      }
    },
    setItem(key, value) {
      try {
        window.localStorage.setItem(key, value);
      } catch {
        // ignore quota / storage-disabled errors
      }
    },
    removeItem(key) {
      try {
        window.localStorage.removeItem(key);
      } catch {
        // ignore storage-disabled errors
      }
    },
  };
  return new TenantOfflineSyncQueue(storage);
}

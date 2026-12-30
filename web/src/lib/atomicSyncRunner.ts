import type { SyncRecordMeta } from '../types';
import {
  MAX_FIRESTORE_ATOMIC_WRITES,
  MAX_PAYLOAD_JSON_LENGTH,
  type AuditHistoryDraft,
  type SyncWriteEntry,
} from './billEngine.ts';
import { generateCollisionSafeNumericId } from './idGenerator.ts';
import { assertNoForbiddenOrCircularPayload } from './customerPortalPolicy.ts';
import { validateSyncWriteCompatibility } from './syncHealth.ts';

export interface AtomicDocSnapshot {
  exists: boolean;
  data: Record<string, unknown> | null;
}

export interface RecycleBinCreateDraft {
  recycleUuid: string;
  category: 'CUSTOMER' | 'MILK_COLLECTION' | 'RATE_CHART' | 'OTHER_MASTER' | 'NON_FINANCIAL';
  entityType: string;
  originalRecordId: number;
  displayTitle: string;
  displaySubtitle: string;
  deletionReason?: string;
}

export interface RecycleBinStatusUpdateDraft {
  recycleUuid: string;
  nextStatus: 'RESTORED' | 'PERMANENTLY_DELETED';
  expectedStatus?: 'IN_BIN';
}

export interface AtomicRecycleBinOps {
  creates?: ReadonlyArray<RecycleBinCreateDraft>;
  updates?: ReadonlyArray<RecycleBinStatusUpdateDraft>;
}

export interface AtomicTxAdapter {
  getSyncRecord(recordKey: string): Promise<AtomicDocSnapshot>;
  setSyncRecord(recordKey: string, data: Record<string, unknown>): void;
  updateSyncRecord(recordKey: string, data: Record<string, unknown>): void;
  setSyncOperation(operationId: string, data: Record<string, unknown>): void;
  setAuditHistory(auditUuid: string, data: Record<string, unknown>): void;
  getRecycleBin?(recycleUuid: string): Promise<AtomicDocSnapshot>;
  setRecycleBin?(recycleUuid: string, data: Record<string, unknown>): void;
  updateRecycleBin?(recycleUuid: string, data: Record<string, unknown>): void;
}

export interface AtomicCommitContext {
  tenantDairyId: string;
  ownerUid: string;
  actorName: string;
}

export interface AtomicCommitDeps {
  serverTimestamp: () => unknown;
  sha256Hex: (input: string) => Promise<string>;
  newOperationId: (entityType: string, localId: number, version: number) => string;
  newAuditUuid: () => string;
  sanitizeId: (raw: string) => string;
  actionDate: () => string;
  actionTime: () => string;
  nowMillis: () => number;
}

export interface PreparedSyncWrite {
  recordKey: string;
  operationId: string;
  entry: SyncWriteEntry;
  safeVersion: number;
  payloadJson: string;
  checksumSha256: string;
  deleted: boolean;
  financialProtected: boolean;
  nowMillis: number;
}

/**
 * Pure Firestore-rule-compliant atomic commit executor.
 *
 * Strictly enforces:
 * 1. Firestore read-before-write ordering (ALL getSyncRecord calls finish before ANY write).
 * 2. Optimistic concurrency check on every UPDATE (aborts if server recordVersion changed or doc missing).
 * 3. Collision check on every CREATE (aborts if doc already exists on server).
 * 4. Sticky `financialProtected` and monotonic `recordVersion`.
 * 5. Exact allowed affectedKeys matching firestore.rules `sync_records` update rule.
 * 6. Atomic write budget (<= 500 writes including audit_history).
 */
export async function executeAtomicSyncPlan(
  tx: AtomicTxAdapter,
  ctx: AtomicCommitContext,
  entries: ReadonlyArray<SyncWriteEntry>,
  audit: AuditHistoryDraft | undefined,
  deps: AtomicCommitDeps,
  recycleOps?: AtomicRecycleBinOps
): Promise<SyncRecordMeta[]> {
  const rbCreates = recycleOps?.creates ?? [];
  const rbUpdates = recycleOps?.updates ?? [];
  if (entries.length === 0 && !audit && rbCreates.length === 0 && rbUpdates.length === 0) return [];

  const totalWrites = entries.length * 2 + (audit ? 1 : 0) + rbCreates.length + rbUpdates.length;
  if (totalWrites > MAX_FIRESTORE_ATOMIC_WRITES) {
    throw new Error(
      `Atomic commit requires ${totalWrites} writes, exceeding the ${MAX_FIRESTORE_ATOMIC_WRITES}-write Firestore limit.`
    );
  }
  if (rbCreates.length > 0 && !tx.setRecycleBin) {
    throw new Error('Atomic transaction adapter does not support recycle_bin creates.');
  }
  if (rbUpdates.length > 0 && (!tx.getRecycleBin || !tx.updateRecycleBin)) {
    throw new Error('Atomic transaction adapter does not support recycle_bin updates.');
  }

  const nowMillis = deps.nowMillis();
  const prepared: PreparedSyncWrite[] = [];
  const seenKeys = new Set<string>();

  if (audit) {
    assertNoForbiddenOrCircularPayload(audit, 'audit_history draft');
    for (const field of ['previousValue', 'newValue'] as const) {
      const raw = audit[field];
      if (typeof raw !== 'string') continue;
      const trimmed = raw.trim();
      if (!trimmed.startsWith('{') && !trimmed.startsWith('[')) continue;
      try {
        const parsed: unknown = JSON.parse(trimmed);
        assertNoForbiddenOrCircularPayload(parsed, `audit_history.${field}`);
      } catch (err) {
        if (err instanceof Error && err.message.startsWith('Security violation:')) {
          throw err;
        }
        // Non-JSON string starting with '{' or '[' — ignore parse failure cleanly.
      }
    }
  }

  for (const entry of entries) {
    validateSyncWriteCompatibility(entry);
    const recordKey = deps.sanitizeId(`${entry.entityType}_${entry.syncUuid}`);
    if (seenKeys.has(recordKey)) {
      throw new Error(`Duplicate document key in atomic plan: ${recordKey}`);
    }
    seenKeys.add(recordKey);

    const safeVersion = Math.max(
      1,
      entry.existingMeta
        ? Math.max(entry.existingMeta.recordVersion + 1, entry.recordVersion)
        : entry.recordVersion
    );
    const payloadJson = JSON.stringify(entry.payload);
    if (payloadJson.length > MAX_PAYLOAD_JSON_LENGTH) {
      throw new Error(`Record payload (${entry.entityType}) exceeds Firestore 65KB sync limit.`);
    }
    const checksumSha256 = await deps.sha256Hex(payloadJson);
    const operationId = deps.newOperationId(entry.entityType, entry.localRecordId, safeVersion);
    const deleted = Boolean(entry.deleted);
    const financialProtected = entry.existingMeta?.financialProtected
      ? true
      : Boolean(entry.financialProtected);

    prepared.push({
      recordKey,
      operationId,
      entry,
      safeVersion,
      payloadJson,
      checksumSha256,
      deleted,
      financialProtected,
      nowMillis,
    });
  }

  // Phase 1: ALL reads before ANY writes (sync_records + recycle_bin updates).
  const snapshots: AtomicDocSnapshot[] = [];
  for (const p of prepared) {
    snapshots.push(await tx.getSyncRecord(p.recordKey));
  }
  const rbUpdateIds = rbUpdates.map((u) => deps.sanitizeId(u.recycleUuid));
  const rbSnapshots: AtomicDocSnapshot[] = [];
  for (const rbId of rbUpdateIds) {
    rbSnapshots.push(await tx.getRecycleBin!(rbId));
  }

  // Phase 2: Verify optimistic concurrency, collision & recycle_bin guards before staging ANY writes.
  for (let i = 0; i < prepared.length; i += 1) {
    const p = prepared[i];
    const snap = snapshots[i];
    if (p.entry.existingMeta) {
      if (!snap.exists || !snap.data) {
        throw new Error(
          `CONFLICT: ${p.entry.entityType} (${p.entry.syncUuid}) no longer exists on the server. Refresh and try again.`
        );
      }
      const remoteVersion = Number(snap.data.recordVersion ?? 0);
      if (remoteVersion !== p.entry.existingMeta.recordVersion) {
        throw new Error(
          `CONFLICT: ${p.entry.entityType} (${p.entry.syncUuid}) was updated on another device (local v${p.entry.existingMeta.recordVersion}, server v${remoteVersion}). Refresh and try again.`
        );
      }
      if (snap.data.financialProtected === true) {
        p.financialProtected = true;
      }
    } else if (snap.exists) {
      throw new Error(
        `CONFLICT: ${p.entry.entityType} (${p.entry.syncUuid}) already exists on the server. Refresh and try again.`
      );
    }
  }
  for (let i = 0; i < rbUpdates.length; i += 1) {
    const u = rbUpdates[i];
    const snap = rbSnapshots[i];
    if (!snap.exists || !snap.data) {
      throw new Error(
        `CONFLICT: Recycle Bin entry (${rbUpdateIds[i]}) no longer exists on the server. Refresh and try again.`
      );
    }
    const expectedStatus = u.expectedStatus ?? 'IN_BIN';
    const remoteStatus = String(snap.data.status ?? '');
    if (remoteStatus !== expectedStatus) {
      throw new Error(
        `CONFLICT: Recycle Bin entry (${rbUpdateIds[i]}) is already ${remoteStatus}. Refresh and try again.`
      );
    }
  }

  // Phase 3: Stage ALL writes atomically.
  const ts = deps.serverTimestamp();
  const committedMeta: SyncRecordMeta[] = [];

  for (const p of prepared) {
    if (!p.entry.existingMeta) {
      tx.setSyncRecord(p.recordKey, {
        tenantDairyId: ctx.tenantDairyId,
        ownerUid: ctx.ownerUid,
        recordKey: p.recordKey,
        entityType: p.entry.entityType,
        localRecordId: Math.max(0, Math.floor(p.entry.localRecordId)),
        syncUuid: p.entry.syncUuid,
        recordVersion: p.safeVersion,
        deleted: p.deleted,
        financialProtected: p.financialProtected,
        checksumSha256: p.checksumSha256,
        payloadJson: p.payloadJson,
        lastOperationId: p.operationId,
        clientUpdatedAtMillis: p.nowMillis,
        createdAt: ts,
        updatedAt: ts,
      });
    } else {
      // Strictly matches firestore.rules affectedKeys() allowlist.
      tx.updateSyncRecord(p.recordKey, {
        recordVersion: p.safeVersion,
        deleted: p.deleted,
        financialProtected: p.financialProtected,
        checksumSha256: p.checksumSha256,
        payloadJson: p.payloadJson,
        lastOperationId: p.operationId,
        clientUpdatedAtMillis: p.nowMillis,
        updatedAt: ts,
      });
    }

    tx.setSyncOperation(p.operationId, {
      tenantDairyId: ctx.tenantDairyId,
      ownerUid: ctx.ownerUid,
      operationId: p.operationId,
      entityType: p.entry.entityType,
      localRecordId: Math.max(0, Math.floor(p.entry.localRecordId)),
      syncUuid: p.entry.syncUuid,
      operationType: p.entry.operationType,
      recordVersion: p.safeVersion,
      appliedAt: ts,
    });

    committedMeta.push({
      recordKey: p.recordKey,
      entityType: p.entry.entityType,
      localRecordId: p.entry.localRecordId,
      syncUuid: p.entry.syncUuid,
      recordVersion: p.safeVersion,
      deleted: p.deleted,
      financialProtected: p.financialProtected,
      checksumSha256: p.checksumSha256,
      lastOperationId: p.operationId,
      updatedAtMillis: p.nowMillis,
    });
  }

  for (const rc of rbCreates) {
    const recycleUuid = deps.sanitizeId(rc.recycleUuid);
    const rbDoc: Record<string, unknown> = {
      tenantDairyId: ctx.tenantDairyId,
      ownerUid: ctx.ownerUid,
      recycleUuid,
      category: rc.category,
      entityType: rc.entityType.slice(0, 40),
      originalRecordId: Math.max(1, Math.floor(rc.originalRecordId)),
      displayTitle: rc.displayTitle.slice(0, 150) || 'Record',
      displaySubtitle: rc.displaySubtitle.slice(0, 250),
      status: 'IN_BIN',
      deletedBy: ctx.actorName.slice(0, 80) || 'Owner Web',
      deletedAtMillis: nowMillis,
      updatedAt: ts,
    };
    if (rc.deletionReason) {
      rbDoc.deletionReason = rc.deletionReason.slice(0, 500);
    }
    tx.setRecycleBin!(recycleUuid, rbDoc);
  }

  for (let i = 0; i < rbUpdates.length; i += 1) {
    const ru = rbUpdates[i];
    const rbId = rbUpdateIds[i];
    const patch: Record<string, unknown> = {
      status: ru.nextStatus,
      updatedAt: ts,
    };
    if (ru.nextStatus === 'RESTORED') {
      patch.restoredAtMillis = nowMillis;
    } else {
      patch.permanentlyDeletedAtMillis = nowMillis;
    }
    tx.updateRecycleBin!(rbId, patch);
  }

  if (audit) {
    const auditUuid = deps.sanitizeId(deps.newAuditUuid());
    const auditDoc: Record<string, unknown> = {
      tenantDairyId: ctx.tenantDairyId,
      ownerUid: ctx.ownerUid,
      auditUuid,
      auditId: generateCollisionSafeNumericId(nowMillis),
      moduleName: audit.moduleName.slice(0, 40),
      recordId: audit.recordId.slice(0, 64),
      actionType: audit.actionType.slice(0, 64),
      actionDate: deps.actionDate(),
      actionTime: deps.actionTime(),
      performedBy: ctx.actorName.slice(0, 80) || 'Owner Web',
      syncedAt: ts,
    };
    if (audit.diffSummary) auditDoc.diffSummary = audit.diffSummary.slice(0, 4000);
    if (audit.reasonRemark) auditDoc.reasonRemark = audit.reasonRemark.slice(0, 500);
    if (audit.previousValue) auditDoc.previousValue = audit.previousValue.slice(0, 16000);
    if (audit.newValue) auditDoc.newValue = audit.newValue.slice(0, 16000);
    tx.setAuditHistory(auditUuid, auditDoc);
  }

  return committedMeta;
}

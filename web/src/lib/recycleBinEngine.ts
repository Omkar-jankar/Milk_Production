import type {
  Customer,
  MilkCollection,
  OwnerWorkspaceData,
  RecycleBinItem,
  SyncedItem,
} from '../types';
import type { AuditHistoryDraft, SyncWriteEntry } from './billEngine.ts';
import type { RecycleBinStatusUpdateDraft } from './atomicSyncRunner.ts';

export const RESTORABLE_ENTITY_TYPES = new Set<string>(['CUSTOMER', 'MILK_COLLECTION']);

const SYNC_UUID_MARKER_RE = /\[SYNC_UUID:([A-Za-z0-9_-]{1,120})\]/;

/**
 * Embeds the exact target `syncUuid` inside the allowed `deletionReason` field
 * (max 500 chars per firestore.rules) without adding disallowed schema fields.
 */
export function formatDeletionReasonWithSyncUuid(
  reason: string | undefined,
  syncUuid: string
): string {
  const safeUuid = syncUuid.replace(/[^A-Za-z0-9_-]/g, '').slice(0, 120);
  const marker = safeUuid ? `[SYNC_UUID:${safeUuid}]` : '';
  const cleanReason = (reason || 'Deleted from Web Portal').replace(SYNC_UUID_MARKER_RE, '').trim();
  if (!marker) return cleanReason.slice(0, 500);
  const maxReasonLen = Math.max(0, 500 - marker.length - 1);
  return `${cleanReason.slice(0, maxReasonLen)} ${marker}`.trim();
}

export function extractSyncUuidFromDeletionReason(
  deletionReason: string | null | undefined
): string | null {
  if (!deletionReason) return null;
  const match = deletionReason.match(SYNC_UUID_MARKER_RE);
  return match?.[1] || null;
}

export function stripSyncUuidMarker(deletionReason: string | null | undefined): string {
  if (!deletionReason) return '';
  return deletionReason.replace(SYNC_UUID_MARKER_RE, '').trim();
}

export function isRestorableEntityType(entityType: string): boolean {
  return RESTORABLE_ENTITY_TYPES.has(entityType);
}

export interface RecycleBinRestorePlanResult {
  writes: SyncWriteEntry[];
  recycleUpdates: RecycleBinStatusUpdateDraft[];
  audit: AuditHistoryDraft;
  restoredSyncUuid: string;
}

function findTargetCustomer(
  data: OwnerWorkspaceData,
  item: RecycleBinItem,
  syncUuidHint: string | null
): SyncedItem<Customer> {
  if (syncUuidHint) {
    const exact = data.customers.find((c) => c.meta.syncUuid === syncUuidHint);
    if (!exact) {
      throw new Error(
        `Cannot restore: CUSTOMER record with syncUuid "${syncUuidHint}" was not found.`
      );
    }
    return exact;
  }
  const matches = data.customers.filter((c) => c.data.customerId === item.originalRecordId);
  if (matches.length === 0) {
    throw new Error(
      `Cannot restore: matching CUSTOMER record (ID ${item.originalRecordId}) was not found.`
    );
  }
  if (matches.length > 1) {
    throw new Error(
      `Cannot restore: ambiguous CUSTOMER ID ${item.originalRecordId} matches ${matches.length} records.`
    );
  }
  return matches[0];
}

function findTargetCollection(
  data: OwnerWorkspaceData,
  item: RecycleBinItem,
  syncUuidHint: string | null
): SyncedItem<MilkCollection> {
  if (syncUuidHint) {
    const exact = data.collections.find((c) => c.meta.syncUuid === syncUuidHint);
    if (!exact) {
      throw new Error(
        `Cannot restore: MILK_COLLECTION record with syncUuid "${syncUuidHint}" was not found.`
      );
    }
    return exact;
  }
  const matches = data.collections.filter((c) => c.data.collectionId === item.originalRecordId);
  if (matches.length === 0) {
    throw new Error(
      `Cannot restore: matching MILK_COLLECTION record (ID ${item.originalRecordId}) was not found.`
    );
  }
  if (matches.length > 1) {
    throw new Error(
      `Cannot restore: ambiguous MILK_COLLECTION ID ${item.originalRecordId} matches ${matches.length} records.`
    );
  }
  return matches[0];
}

/**
 * Builds an atomic Recycle Bin restore plan.
 * Strictly fails (never emits a RESTORED status update) if:
 * - Item is not IN_BIN.
 * - Entity type is not safely restorable.
 * - Target record is missing or ambiguous.
 * - Restoring would create a duplicate active record.
 */
export function buildRecycleBinRestorePlan(
  data: OwnerWorkspaceData,
  item: RecycleBinItem,
  nowMillis: number = Date.now()
): RecycleBinRestorePlanResult {
  if (item.status !== 'IN_BIN') {
    throw new Error(`Cannot restore: item is already ${item.status}.`);
  }
  if (!isRestorableEntityType(item.entityType)) {
    throw new Error(
      `Safe restore is not supported for entity type "${item.entityType}". Only CUSTOMER and MILK_COLLECTION can be restored from the Web Recycle Bin.`
    );
  }

  const syncUuidHint = extractSyncUuidFromDeletionReason(item.deletionReason);

  if (item.entityType === 'CUSTOMER') {
    const match = findTargetCustomer(data, item, syncUuidHint);
    const alreadyActive = !match.meta.deleted && !match.data.isDeleted;
    if (alreadyActive) {
      throw new Error(
        `Cannot restore: producer "${match.data.customerCode}" is already active.`
      );
    }

    // Prevent duplicate active customer code or normalized mobile number
    const duplicate = data.customers.find(
      (c) =>
        c.meta.syncUuid !== match.meta.syncUuid &&
        !c.meta.deleted &&
        !c.data.isDeleted &&
        (c.data.customerCode.trim().toUpperCase() === match.data.customerCode.trim().toUpperCase() ||
          (Boolean(match.data.normalizedMobileNumber) &&
            c.data.normalizedMobileNumber === match.data.normalizedMobileNumber))
    );
    if (duplicate) {
      throw new Error(
        `Cannot restore: another active producer (${duplicate.data.customerCode} — ${duplicate.data.customerName}) already uses the same code or mobile number.`
      );
    }

    const nextVer = match.meta.recordVersion + 1;
    const restored: Customer = {
      ...match.data,
      isDeleted: false,
      deletedAt: null,
      deletedBy: null,
      deletionReason: null,
      recordVersion: nextVer,
      updatedAt: nowMillis,
    };

    return {
      writes: [
        {
          entityType: 'CUSTOMER',
          localRecordId: match.data.customerId,
          syncUuid: match.meta.syncUuid,
          operationType: 'RESTORE',
          payload: restored as unknown as Record<string, unknown>,
          recordVersion: nextVer,
          deleted: false,
          financialProtected: match.meta.financialProtected,
          existingMeta: match.meta,
        },
      ],
      recycleUpdates: [
        { recycleUuid: item.recycleUuid, nextStatus: 'RESTORED', expectedStatus: 'IN_BIN' },
      ],
      audit: {
        moduleName: 'CUSTOMER',
        recordId: String(match.data.customerId),
        actionType: 'RESTORE',
        diffSummary: `Restored ${match.data.customerCode} · ${match.data.customerName} (${match.meta.syncUuid}) from Recycle Bin`,
      },
      restoredSyncUuid: match.meta.syncUuid,
    };
  }

  // MILK_COLLECTION
  const match = findTargetCollection(data, item, syncUuidHint);
  const alreadyActive = !match.meta.deleted && !match.data.isDeleted;
  if (alreadyActive) {
    throw new Error(
      `Cannot restore: milk collection #${match.data.collectionId} is already active.`
    );
  }

  const duplicate = data.collections.find((c) => {
    if (c.meta.syncUuid === match.meta.syncUuid) return false;
    if (c.meta.deleted || c.data.isDeleted || c.data.isReversed) return false;
    const sameCust =
      (Boolean(match.data.customerSyncUuid) && c.data.customerSyncUuid === match.data.customerSyncUuid) ||
      (match.data.customerId > 0 && c.data.customerId === match.data.customerId);
    return (
      sameCust &&
      c.data.collectionDate === match.data.collectionDate &&
      c.data.session === match.data.session &&
      c.data.milkType === match.data.milkType
    );
  });
  if (duplicate) {
    throw new Error(
      `Cannot restore: an active ${match.data.milkType} collection already exists for ${match.data.customerCodeSnapshot} on ${match.data.collectionDate} (${match.data.session}).`
    );
  }

  const nextVer = match.meta.recordVersion + 1;
  const restored: MilkCollection = {
    ...match.data,
    isDeleted: false,
    recordVersion: nextVer,
    modifiedAt: nowMillis,
  };

  return {
    writes: [
      {
        entityType: 'MILK_COLLECTION',
        localRecordId: match.data.collectionId,
        syncUuid: match.meta.syncUuid,
        operationType: 'RESTORE',
        payload: restored as unknown as Record<string, unknown>,
        recordVersion: nextVer,
        deleted: false,
        financialProtected: true,
        existingMeta: match.meta,
      },
    ],
    recycleUpdates: [
      { recycleUuid: item.recycleUuid, nextStatus: 'RESTORED', expectedStatus: 'IN_BIN' },
    ],
    audit: {
      moduleName: 'MILK_COLLECTION',
      recordId: String(match.data.collectionId),
      actionType: 'RESTORE',
      diffSummary: `Restored ${match.data.customerCodeSnapshot} · ${match.data.collectionDate} ${match.data.session} ${match.data.liters}L (${match.meta.syncUuid}) from Recycle Bin`,
    },
    restoredSyncUuid: match.meta.syncUuid,
  };
}

import {
  collection,
  doc,
  getDocs,
  getDocsFromServer,
  limit,
  onSnapshot,
  orderBy,
  query,
  runTransaction,
  setDoc,
  startAfter,
  updateDoc,
  where,
  serverTimestamp,
  type QueryConstraint,
  type QueryDocumentSnapshot,
  type DocumentData,
  type Unsubscribe,
} from 'firebase/firestore';
import { getFirebaseBundle } from '../lib/firebase';
import { newOperationId, newUuid, sanitizeId, sha256Hex } from '../lib/crypto';
import { nowTimeHms, todayIsoDate } from '../lib/format';
import {
  executeAtomicSyncPlan,
  type AtomicRecycleBinOps,
} from '../lib/atomicSyncRunner';
import type { AuditHistoryDraft, SyncWriteEntry } from '../lib/billEngine';
import { allocateCollisionSafeRateChartId } from '../lib/financeIntegrityEngine';
import { generateCollisionSafeNumericId } from '../lib/idGenerator';
import {
  createBrowserOfflineSyncQueue,
  type QueuedSyncItem,
} from '../lib/offlineSyncQueue';
import {
  appSubscriptionRegistry,
  buildOwnerWorkspaceScopeKey,
  FIRESTORE_QUERY_LIMITS,
  formatFirestoreErrorMessage,
  isQuotaExceededError,
  mergeSyncRecordWindowMaps,
  normalizeDateWindow,
  trimPeekPage,
  validatePageSize,
  type SyncRecordsWindowMeta,
} from '../lib/quotaPolicy';
import { computeNextChartVersion } from '../lib/rateChartVersion';
import { classifySyncError } from '../lib/syncHealth';
import type {
  AdvanceAdjustment,
  AppSettingsPayload,
  AuditHistoryItem,
  CloudDevice,
  CloudSession,
  Customer,
  CustomerAdvance,
  CustomerPortalSummary,
  DairyExpense,
  DairyIncome,
  DairyProfile,
  FeedOrder,
  FeedPayment,
  FeedProduct,
  FeedPurchase,
  FeedStockMovement,
  LedgerTransaction,
  MilkCollection,
  OwnerWorkspaceData,
  RateChart,
  RateEntry,
  Receipt,
  RecycleBinItem,
  SalarySlip,
  SyncEntityType,
  SyncedItem,
  SyncRecordMeta,
} from '../types';

export interface TenantWriteContext {
  tenantDairyId: string;
  ownerUid: string;
  actorName: string;
}

export type SyncOperationType =
  | 'CREATE'
  | 'UPDATE'
  | 'SOFT_DELETE'
  | 'RESTORE'
  | 'REVERSE_OR_CORRECT'
  | 'CONFLICT_RESOLVED';

export function emptyWorkspaceData(): OwnerWorkspaceData {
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
    auditHistory: [],
    recycleBin: [],
    devices: [],
    sessions: [],
    customerPortalSummaries: [],
  };
}

const browserSyncQueue = createBrowserOfflineSyncQueue();
const queueListeners = new Set<() => void>();

function notifyQueueListeners(): void {
  for (const listener of queueListeners) {
    try {
      listener();
    } catch {
      // ignore listener errors
    }
  }
}

export function subscribeOfflineSyncQueueChanges(listener: () => void): () => void {
  queueListeners.add(listener);
  return () => {
    queueListeners.delete(listener);
  };
}

export function listQueuedSyncItems(tenantDairyId: string, ownerUid: string): QueuedSyncItem[] {
  return browserSyncQueue.list(tenantDairyId, ownerUid);
}

export function getQueuedSyncCounts(tenantDairyId: string, ownerUid: string): {
  pending: number;
  failed: number;
  conflict: number;
  total: number;
  hasSensitivePii: boolean;
} {
  return browserSyncQueue.counts(tenantDairyId, ownerUid);
}

export function dismissQueuedSyncItem(
  tenantDairyId: string,
  queueId: string,
  ownerUid: string
): void {
  browserSyncQueue.remove(tenantDairyId, queueId, ownerUid);
  notifyQueueListeners();
}

export function clearQueuedSyncItems(tenantDairyId: string, ownerUid: string): number {
  const cleared = browserSyncQueue.clear(tenantDairyId, ownerUid);
  notifyQueueListeners();
  return cleared;
}

export function exportQueuedSyncItemsJson(tenantDairyId: string, ownerUid: string): string {
  return browserSyncQueue.exportRecoveryJson(tenantDairyId, ownerUid);
}

export async function retryQueuedSyncItem(
  ctx: TenantWriteContext,
  queueId: string
): Promise<{ outcome: 'SYNCED' | 'PENDING' | 'FAILED' | 'CONFLICT' | 'SKIPPED'; message: string }> {
  const isOnline = typeof navigator === 'undefined' ? true : navigator.onLine !== false;
  const result = await browserSyncQueue.retryItem(
    ctx.tenantDairyId,
    queueId,
    async (item) => {
      await commitSyncPlanAtomic(ctx, item.entries, item.audit, item.recycleOps, {
        skipAutoEnqueue: true,
      });
    },
    isOnline,
    ctx.ownerUid
  );
  notifyQueueListeners();
  return result;
}

export async function retryAllQueuedSyncItems(
  ctx: TenantWriteContext
): Promise<{
  synced: number;
  pending: number;
  failed: number;
  conflicts: number;
  quotaExceeded?: boolean;
}> {
  const isOnline = typeof navigator === 'undefined' ? true : navigator.onLine !== false;
  const result = await browserSyncQueue.retryAllRetryable(
    ctx.tenantDairyId,
    async (item) => {
      await commitSyncPlanAtomic(ctx, item.entries, item.audit, item.recycleOps, {
        skipAutoEnqueue: true,
      });
    },
    isOnline,
    ctx.ownerUid
  );
  notifyQueueListeners();
  return result;
}

export function unsubscribeAllActiveListeners(): number {
  return appSubscriptionRegistry.unsubscribeAll();
}

type ParsedSyncEntry = {
  entityType: SyncEntityType;
  meta: SyncRecordMeta;
  data: Record<string, unknown>;
};

function parseSingleSyncDoc(
  id: string,
  d: Record<string, unknown>
): ParsedSyncEntry | null {
  const entityType = String(d.entityType || '') as SyncEntityType;
  const payloadJson = typeof d.payloadJson === 'string' ? d.payloadJson : '';
  if (!payloadJson) return null;
  let parsed: unknown;
  try {
    parsed = JSON.parse(payloadJson);
  } catch {
    return null;
  }
  if (!parsed || typeof parsed !== 'object') return null;

  const meta: SyncRecordMeta = {
    recordKey: String(d.recordKey || id),
    entityType,
    localRecordId: Number(d.localRecordId || 0),
    syncUuid: String(d.syncUuid || ''),
    recordVersion: Number(d.recordVersion || 1),
    deleted: Boolean(d.deleted),
    financialProtected: Boolean(d.financialProtected),
    checksumSha256: String(d.checksumSha256 || ''),
    lastOperationId: String(d.lastOperationId || ''),
    updatedAtMillis: Number(d.clientUpdatedAtMillis || 0),
  };
  return { entityType, meta, data: parsed as Record<string, unknown> };
}

function syncDocSignature(d: Record<string, unknown>): string {
  return `${String(d.recordVersion || 0)}:${String(d.lastOperationId || '')}:${String(d.checksumSha256 || '')}:${d.deleted ? '1' : '0'}:${d.financialProtected ? '1' : '0'}:${String(d.clientUpdatedAtMillis || 0)}`;
}

function assembleParsedWorkspaceSlice(
  entries: ReadonlyArray<ParsedSyncEntry>
): Pick<
  OwnerWorkspaceData,
  | 'customers'
  | 'collections'
  | 'rateCharts'
  | 'rateEntries'
  | 'ledgerTransactions'
  | 'advances'
  | 'advanceAdjustments'
  | 'receipts'
  | 'salarySlips'
  | 'feedProducts'
  | 'feedPurchases'
  | 'feedOrders'
  | 'feedPayments'
  | 'feedStockMovements'
  | 'expenses'
  | 'incomes'
  | 'dairyProfile'
  | 'appSettings'
> {
  const out = {
    customers: [] as SyncedItem<Customer>[],
    collections: [] as SyncedItem<MilkCollection>[],
    rateCharts: [] as SyncedItem<RateChart>[],
    rateEntries: [] as SyncedItem<RateEntry>[],
    ledgerTransactions: [] as SyncedItem<LedgerTransaction>[],
    advances: [] as SyncedItem<CustomerAdvance>[],
    advanceAdjustments: [] as SyncedItem<AdvanceAdjustment>[],
    receipts: [] as SyncedItem<Receipt>[],
    salarySlips: [] as SyncedItem<SalarySlip>[],
    feedProducts: [] as SyncedItem<FeedProduct>[],
    feedPurchases: [] as SyncedItem<FeedPurchase>[],
    feedOrders: [] as SyncedItem<FeedOrder>[],
    feedPayments: [] as SyncedItem<FeedPayment>[],
    feedStockMovements: [] as SyncedItem<FeedStockMovement>[],
    expenses: [] as SyncedItem<DairyExpense>[],
    incomes: [] as SyncedItem<DairyIncome>[],
    dairyProfile: null as SyncedItem<DairyProfile> | null,
    appSettings: null as SyncedItem<AppSettingsPayload> | null,
  };

  for (const entry of entries) {
    const { entityType, meta, data } = entry;
    switch (entityType) {
      case 'CUSTOMER':
        out.customers.push({ meta, data: data as unknown as Customer });
        break;
      case 'MILK_COLLECTION':
        out.collections.push({ meta, data: data as unknown as MilkCollection });
        break;
      case 'RATE_CHART':
        out.rateCharts.push({ meta, data: data as unknown as RateChart });
        break;
      case 'RATE_ENTRY':
        out.rateEntries.push({ meta, data: data as unknown as RateEntry });
        break;
      case 'LEDGER_TRANSACTION':
        out.ledgerTransactions.push({ meta, data: data as unknown as LedgerTransaction });
        break;
      case 'ADVANCE':
        out.advances.push({ meta, data: data as unknown as CustomerAdvance });
        break;
      case 'ADVANCE_ADJUSTMENT':
        out.advanceAdjustments.push({ meta, data: data as unknown as AdvanceAdjustment });
        break;
      case 'RECEIPT':
        out.receipts.push({ meta, data: data as unknown as Receipt });
        break;
      case 'SALARY_SLIP':
        out.salarySlips.push({ meta, data: data as unknown as SalarySlip });
        break;
      case 'FEED_PRODUCT':
        out.feedProducts.push({ meta, data: data as unknown as FeedProduct });
        break;
      case 'FEED_PURCHASE':
        out.feedPurchases.push({ meta, data: data as unknown as FeedPurchase });
        break;
      case 'FEED_ORDER':
        out.feedOrders.push({ meta, data: data as unknown as FeedOrder });
        break;
      case 'FEED_PAYMENT':
        out.feedPayments.push({ meta, data: data as unknown as FeedPayment });
        break;
      case 'FEED_STOCK_MOVEMENT':
        out.feedStockMovements.push({ meta, data: data as unknown as FeedStockMovement });
        break;
      case 'DAIRY_EXPENSE':
        out.expenses.push({ meta, data: data as unknown as DairyExpense });
        break;
      case 'DAIRY_INCOME':
        out.incomes.push({ meta, data: data as unknown as DairyIncome });
        break;
      case 'DAIRY_PROFILE':
        if (!out.dairyProfile || meta.updatedAtMillis >= out.dairyProfile.meta.updatedAtMillis) {
          out.dairyProfile = { meta, data: data as unknown as DairyProfile };
        }
        break;
      case 'APP_SETTINGS':
        if (!out.appSettings || meta.updatedAtMillis >= out.appSettings.meta.updatedAtMillis) {
          out.appSettings = { meta, data: data as unknown as AppSettingsPayload };
        }
        break;
      default:
        break;
    }
  }

  out.customers.sort((a, b) => a.data.customerCode.localeCompare(b.data.customerCode));
  out.collections.sort((a, b) => {
    const dCmp = b.data.collectionDate.localeCompare(a.data.collectionDate);
    if (dCmp !== 0) return dCmp;
    return (b.data.modifiedAt || 0) - (a.data.modifiedAt || 0);
  });
  out.rateCharts.sort((a, b) => b.data.effectiveFrom.localeCompare(a.data.effectiveFrom));
  out.ledgerTransactions.sort((a, b) => b.data.transactionDate.localeCompare(a.data.transactionDate));
  out.advances.sort((a, b) => b.data.advanceDate.localeCompare(a.data.advanceDate));
  out.expenses.sort((a, b) => b.data.expenseDate.localeCompare(a.data.expenseDate));
  out.incomes.sort((a, b) => b.data.incomeDate.localeCompare(a.data.incomeDate));
  out.feedPurchases.sort((a, b) => b.data.purchaseDate.localeCompare(a.data.purchaseDate));
  out.feedOrders.sort((a, b) => b.data.saleDate.localeCompare(a.data.saleDate));
  out.feedPayments.sort((a, b) => b.data.paymentDate.localeCompare(a.data.paymentDate));
  out.feedStockMovements.sort((a, b) => (b.data.createdAt || 0) - (a.data.createdAt || 0));
  out.salarySlips.sort((a, b) => b.data.periodEndDate.localeCompare(a.data.periodEndDate));
  out.receipts.sort((a, b) => (b.data.generatedAt || 0) - (a.data.generatedAt || 0));
  return out;
}

export interface OwnerWorkspaceSubscriptionHandle {
  unsubscribe: Unsubscribe;
  /** Loads the next older page of `sync_records` using deterministic `startAfter` cursor. */
  loadMoreSyncRecords: () => Promise<{ loaded: number; hasMore: boolean; truncated: boolean }>;
  /**
   * Explicitly loads all remaining `sync_records` pages up to `MAX_SYNC_RECORDS_SAFETY_CAP`
   * so financial totals and historical reports can compute exact full-history figures.
   * Stops cleanly on Spark quota errors without retrying in a loop.
   */
  loadAllRemainingSyncRecords: () => Promise<{
    loaded: number;
    hasMore: boolean;
    truncated: boolean;
    quotaExceeded: boolean;
  }>;
}

/**
 * Phase 8 Spark-optimized Owner Workspace subscription:
 * - Opens ONLY ONE bounded real-time listener on `sync_records` (`orderBy('clientUpdatedAtMillis', 'desc'), limit(pageSize)`).
 *   Uses ONLY Firestore's automatic single-field index (zero composite index required).
 * - Auxiliary collections (`audit_history`, `recycle_bin`, `devices`, `sessions`, `customer_portal`)
 *   are NO longer subscribed on initial login/Dashboard load; they are fetched on demand with pagination.
 * - Tracks live top-window docs separately from paginated older docs and caches parsed JSON per doc signature
 *   so unchanged docs are never re-parsed.
 * - Registered in `appSubscriptionRegistry` to prevent duplicate listeners and ensure immediate logout cleanup.
 */
export async function createOwnerWorkspaceSubscription(
  tenantDairyId: string,
  onData: (data: OwnerWorkspaceData, meta: SyncRecordsWindowMeta) => void,
  onError: (message: string, info?: { quotaExceeded: boolean }) => void,
  options?: {
    ownerUid?: string;
    pageSize?: number;
  }
): Promise<OwnerWorkspaceSubscriptionHandle> {
  const { db } = await getFirebaseBundle();
  const pageSize = validatePageSize(
    options?.pageSize,
    FIRESTORE_QUERY_LIMITS.SYNC_RECORDS_PAGE_SIZE
  );
  const scopeKey = buildOwnerWorkspaceScopeKey(tenantDairyId, options?.ownerUid);
  appSubscriptionRegistry.clearQuotaBlocked(scopeKey);

  const parsedCache = new Map<string, { sig: string; entry: ParsedSyncEntry }>();
  let liveDocsById = new Map<string, ParsedSyncEntry>();
  const olderDocsById = new Map<string, ParsedSyncEntry>();
  let oldestCursor: QueryDocumentSnapshot<DocumentData> | null = null;
  let initialWindowReceived = false;
  let hasMore = false;
  let truncated = false;
  let quotaExceeded = false;
  let disposed = false;
  let paginationInFlight = false;

  const currentMeta = (): SyncRecordsWindowMeta => ({
    lastSyncedAt: Date.now(),
    totalCloudDocs: mergeSyncRecordWindowMaps(liveDocsById, olderDocsById).length,
    hasMore,
    truncated,
    quotaExceeded,
    liveWindowCount: liveDocsById.size,
    olderLoadedCount: olderDocsById.size,
  });

  const emit = () => {
    if (disposed) return;
    const merged = mergeSyncRecordWindowMaps(liveDocsById, olderDocsById);
    const slice = assembleParsedWorkspaceSlice(merged);
    onData({ ...emptyWorkspaceData(), ...slice }, currentMeta());
  };

  const cacheAndParseDoc = (id: string, raw: Record<string, unknown>): ParsedSyncEntry | null => {
    const sig = syncDocSignature(raw);
    const cached = parsedCache.get(id);
    if (cached && cached.sig === sig) {
      return cached.entry;
    }
    const entry = parseSingleSyncDoc(id, raw);
    if (entry) {
      parsedCache.set(id, { sig, entry });
    }
    return entry;
  };

  const topQuery = query(
    collection(db, 'dairies', tenantDairyId, 'sync_records'),
    orderBy('clientUpdatedAtMillis', 'desc'),
    limit(pageSize + 1)
  );

  const rawUnsub = onSnapshot(
    topQuery,
    (snap) => {
      if (disposed) return;
      const { page: pageDocs, hasMore: topHasMore } = trimPeekPage(snap.docs, pageSize);

      // Preserve any doc shifted past the top live window (sync_records are never hard-deleted).
      const nextLive = new Map<string, ParsedSyncEntry>();
      for (const docSnap of pageDocs) {
        const entry = cacheAndParseDoc(docSnap.id, docSnap.data() as Record<string, unknown>);
        if (entry) {
          nextLive.set(docSnap.id, entry);
          // If an older doc became newly updated and moved into the live window, drop stale copy.
          if (olderDocsById.has(docSnap.id)) {
            olderDocsById.delete(docSnap.id);
          }
        }
      }
      if (initialWindowReceived) {
        for (const [prevId, prevEntry] of liveDocsById.entries()) {
          if (!nextLive.has(prevId)) {
            olderDocsById.set(prevId, prevEntry);
          }
        }
      }

      liveDocsById = nextLive;
      if (!initialWindowReceived) {
        initialWindowReceived = true;
        hasMore = topHasMore;
        oldestCursor = pageDocs.length > 0 ? pageDocs[pageDocs.length - 1] : null;
      } else if (olderDocsById.size === 0) {
        hasMore = topHasMore;
        oldestCursor = pageDocs.length > 0 ? pageDocs[pageDocs.length - 1] : null;
      }

      quotaExceeded = false;
      appSubscriptionRegistry.clearQuotaBlocked(scopeKey);
      emit();
    },
    (err) => {
      if (disposed) return;
      const isQuota = isQuotaExceededError(err);
      if (isQuota) {
        quotaExceeded = true;
        appSubscriptionRegistry.markQuotaBlocked(scopeKey);
      }
      onError(formatFirestoreErrorMessage(err, 'syncing dairy records'), {
        quotaExceeded: isQuota,
      });
    }
  );

  const registryUnsub = appSubscriptionRegistry.register(scopeKey, () => {
    disposed = true;
    rawUnsub();
  });

  const loadMoreSyncRecords = async (): Promise<{
    loaded: number;
    hasMore: boolean;
    truncated: boolean;
  }> => {
    if (disposed || paginationInFlight || !hasMore || !oldestCursor) {
      return { loaded: 0, hasMore, truncated };
    }
    if (appSubscriptionRegistry.isQuotaBlocked(scopeKey)) {
      throw new Error(
        formatFirestoreErrorMessage({ code: 'resource-exhausted' }, 'loading older dairy records')
      );
    }
    const totalLoadedSoFar = mergeSyncRecordWindowMaps(liveDocsById, olderDocsById).length;
    if (totalLoadedSoFar >= FIRESTORE_QUERY_LIMITS.MAX_SYNC_RECORDS_SAFETY_CAP) {
      truncated = true;
      emit();
      return { loaded: 0, hasMore: true, truncated: true };
    }

    paginationInFlight = true;
    try {
      const remainingBudget = Math.max(
        1,
        FIRESTORE_QUERY_LIMITS.MAX_SYNC_RECORDS_SAFETY_CAP - totalLoadedSoFar
      );
      const nextLimit = Math.min(pageSize, remainingBudget);
      const nextQuery = query(
        collection(db, 'dairies', tenantDairyId, 'sync_records'),
        orderBy('clientUpdatedAtMillis', 'desc'),
        startAfter(oldestCursor),
        limit(nextLimit + 1)
      );
      const snap = await getDocs(nextQuery);
      if (disposed) return { loaded: 0, hasMore, truncated };

      const { page: pageDocs, hasMore: pageHasMore } = trimPeekPage(snap.docs, nextLimit);
      let newlyAdded = 0;
      for (const docSnap of pageDocs) {
        const entry = cacheAndParseDoc(docSnap.id, docSnap.data() as Record<string, unknown>);
        if (entry && !liveDocsById.has(docSnap.id) && !olderDocsById.has(docSnap.id)) {
          olderDocsById.set(docSnap.id, entry);
          newlyAdded += 1;
        }
      }
      if (pageDocs.length > 0) {
        oldestCursor = pageDocs[pageDocs.length - 1];
      }
      hasMore = pageHasMore;
      const newTotal = mergeSyncRecordWindowMaps(liveDocsById, olderDocsById).length;
      if (hasMore && newTotal >= FIRESTORE_QUERY_LIMITS.MAX_SYNC_RECORDS_SAFETY_CAP) {
        truncated = true;
      }
      quotaExceeded = false;
      emit();
      return { loaded: newlyAdded, hasMore, truncated };
    } catch (err) {
      const isQuota = isQuotaExceededError(err);
      if (isQuota) {
        quotaExceeded = true;
        appSubscriptionRegistry.markQuotaBlocked(scopeKey);
        emit();
      }
      throw new Error(formatFirestoreErrorMessage(err, 'loading older dairy records'));
    } finally {
      paginationInFlight = false;
    }
  };

  const loadAllRemainingSyncRecords = async (): Promise<{
    loaded: number;
    hasMore: boolean;
    truncated: boolean;
    quotaExceeded: boolean;
  }> => {
    let totalLoaded = 0;
    while (!disposed && hasMore && !truncated) {
      try {
        const res = await loadMoreSyncRecords();
        totalLoaded += res.loaded;
        if (res.loaded === 0 && !res.hasMore) break;
        if (res.truncated) break;
      } catch (err) {
        const hitQuota = isQuotaExceededError(err) || quotaExceeded;
        return { loaded: totalLoaded, hasMore, truncated, quotaExceeded: hitQuota };
      }
    }
    return { loaded: totalLoaded, hasMore, truncated, quotaExceeded };
  };

  return {
    unsubscribe: registryUnsub,
    loadMoreSyncRecords,
    loadAllRemainingSyncRecords,
  };
}

/**
 * Compatibility wrapper returning the unsubscribe function only.
 */
export async function subscribeOwnerWorkspace(
  tenantDairyId: string,
  onData: (data: OwnerWorkspaceData, meta: SyncRecordsWindowMeta) => void,
  onError: (message: string) => void,
  ownerUid?: string
): Promise<Unsubscribe> {
  const handle = await createOwnerWorkspaceSubscription(
    tenantDairyId,
    onData,
    (msg) => onError(msg),
    { ownerUid }
  );
  return handle.unsubscribe;
}

export interface PaginatedResult<T> {
  items: T[];
  hasMore: boolean;
  cursor: QueryDocumentSnapshot<DocumentData> | null;
}

/**
 * On-demand paginated fetch for `audit_history`.
 * Uses ONLY automatic single-field indexes:
 * - No date window: `orderBy('syncedAt', 'desc'), limit(pageSize + 1)`
 * - Date window: `where('actionDate', '>=', start), where('actionDate', '<=', end), orderBy('actionDate', 'desc'), limit(pageSize + 1)`
 */
export async function fetchAuditHistoryPage(
  tenantDairyId: string,
  options?: {
    pageSize?: number;
    cursor?: QueryDocumentSnapshot<DocumentData> | null;
    startDate?: string | null;
    endDate?: string | null;
  }
): Promise<PaginatedResult<AuditHistoryItem>> {
  const { db } = await getFirebaseBundle();
  const pageSize = validatePageSize(options?.pageSize, FIRESTORE_QUERY_LIMITS.AUDIT_HISTORY_PAGE_SIZE);
  const window = normalizeDateWindow(options?.startDate, options?.endDate);
  if (window.error) {
    throw new Error(window.error);
  }

  const constraints: QueryConstraint[] = [];
  if (window.startDate || window.endDate) {
    if (window.startDate) constraints.push(where('actionDate', '>=', window.startDate));
    if (window.endDate) constraints.push(where('actionDate', '<=', window.endDate));
    constraints.push(orderBy('actionDate', 'desc'));
  } else {
    constraints.push(orderBy('syncedAt', 'desc'));
  }
  if (options?.cursor) {
    constraints.push(startAfter(options.cursor));
  }
  constraints.push(limit(pageSize + 1));

  try {
    const snap = await getDocs(
      query(collection(db, 'dairies', tenantDairyId, 'audit_history'), ...constraints)
    );
    const { page, hasMore } = trimPeekPage(snap.docs, pageSize);
    const items: AuditHistoryItem[] = page.map((docSnap) => {
      const d = docSnap.data();
      const syncedAt = d.syncedAt?.toMillis?.() ?? 0;
      return {
        auditUuid: String(d.auditUuid || docSnap.id),
        auditId: Number(d.auditId || 0),
        moduleName: String(d.moduleName || ''),
        recordId: String(d.recordId || ''),
        actionType: String(d.actionType || ''),
        actionDate: String(d.actionDate || ''),
        actionTime: String(d.actionTime || ''),
        performedBy: String(d.performedBy || ''),
        previousValue: d.previousValue ?? null,
        newValue: d.newValue ?? null,
        diffSummary: d.diffSummary ?? null,
        reasonRemark: d.reasonRemark ?? null,
        syncedAtMillis: syncedAt,
      };
    });
    return {
      items,
      hasMore,
      cursor: page.length > 0 ? page[page.length - 1] : null,
    };
  } catch (err) {
    throw new Error(formatFirestoreErrorMessage(err, 'loading audit history'));
  }
}

/**
 * On-demand paginated fetch for `recycle_bin` (`orderBy('deletedAtMillis', 'desc')`).
 */
export async function fetchRecycleBinPage(
  tenantDairyId: string,
  options?: {
    pageSize?: number;
    cursor?: QueryDocumentSnapshot<DocumentData> | null;
  }
): Promise<PaginatedResult<RecycleBinItem>> {
  const { db } = await getFirebaseBundle();
  const pageSize = validatePageSize(options?.pageSize, FIRESTORE_QUERY_LIMITS.RECYCLE_BIN_PAGE_SIZE);
  const constraints: QueryConstraint[] = [orderBy('deletedAtMillis', 'desc')];
  if (options?.cursor) constraints.push(startAfter(options.cursor));
  constraints.push(limit(pageSize + 1));

  try {
    const snap = await getDocs(
      query(collection(db, 'dairies', tenantDairyId, 'recycle_bin'), ...constraints)
    );
    const { page, hasMore } = trimPeekPage(snap.docs, pageSize);
    const items: RecycleBinItem[] = page.map((docSnap) => {
      const d = docSnap.data();
      return {
        recycleUuid: String(d.recycleUuid || docSnap.id),
        category: (d.category || 'NON_FINANCIAL') as RecycleBinItem['category'],
        entityType: String(d.entityType || ''),
        originalRecordId: Number(d.originalRecordId || 0),
        displayTitle: String(d.displayTitle || ''),
        displaySubtitle: String(d.displaySubtitle || ''),
        status: (d.status || 'IN_BIN') as RecycleBinItem['status'],
        deletedBy: String(d.deletedBy || ''),
        deletionReason: d.deletionReason ?? null,
        deletedAtMillis: Number(d.deletedAtMillis || 0),
        restoredAtMillis: d.restoredAtMillis ?? null,
        permanentlyDeletedAtMillis: d.permanentlyDeletedAtMillis ?? null,
      };
    });
    return {
      items,
      hasMore,
      cursor: page.length > 0 ? page[page.length - 1] : null,
    };
  } catch (err) {
    throw new Error(formatFirestoreErrorMessage(err, 'loading recycle bin'));
  }
}

/**
 * On-demand paginated fetch for `devices` (`orderBy('lastSeenAtMillis', 'desc')`).
 */
export async function fetchDevicesPage(
  tenantDairyId: string,
  options?: {
    pageSize?: number;
    cursor?: QueryDocumentSnapshot<DocumentData> | null;
  }
): Promise<PaginatedResult<CloudDevice>> {
  const { db } = await getFirebaseBundle();
  const pageSize = validatePageSize(options?.pageSize, FIRESTORE_QUERY_LIMITS.DEVICES_PAGE_SIZE);
  const constraints: QueryConstraint[] = [orderBy('lastSeenAtMillis', 'desc')];
  if (options?.cursor) constraints.push(startAfter(options.cursor));
  constraints.push(limit(pageSize + 1));

  try {
    const snap = await getDocs(
      query(collection(db, 'dairies', tenantDairyId, 'devices'), ...constraints)
    );
    const { page, hasMore } = trimPeekPage(snap.docs, pageSize);
    const items: CloudDevice[] = page.map((docSnap) => {
      const d = docSnap.data();
      return {
        deviceId: String(d.deviceId || docSnap.id),
        ownerUid: String(d.ownerUid || ''),
        tenantDairyId: String(d.tenantDairyId || tenantDairyId),
        deviceName: String(d.deviceName || ''),
        deviceModel: String(d.deviceModel || ''),
        osVersion: String(d.osVersion || ''),
        isTrusted: Boolean(d.isTrusted),
        firstSeenAtMillis: Number(d.firstSeenAtMillis || 0),
        lastSeenAtMillis: Number(d.lastSeenAtMillis || 0),
        loginCount: Number(d.loginCount || 1),
      };
    });
    return {
      items,
      hasMore,
      cursor: page.length > 0 ? page[page.length - 1] : null,
    };
  } catch (err) {
    throw new Error(formatFirestoreErrorMessage(err, 'loading devices'));
  }
}

/**
 * On-demand paginated fetch for `sessions` (`orderBy('lastActiveAtMillis', 'desc')`).
 */
export async function fetchSessionsPage(
  tenantDairyId: string,
  options?: {
    pageSize?: number;
    cursor?: QueryDocumentSnapshot<DocumentData> | null;
  }
): Promise<PaginatedResult<CloudSession>> {
  const { db } = await getFirebaseBundle();
  const pageSize = validatePageSize(options?.pageSize, FIRESTORE_QUERY_LIMITS.SESSIONS_PAGE_SIZE);
  const constraints: QueryConstraint[] = [orderBy('lastActiveAtMillis', 'desc')];
  if (options?.cursor) constraints.push(startAfter(options.cursor));
  constraints.push(limit(pageSize + 1));

  try {
    const snap = await getDocs(
      query(collection(db, 'dairies', tenantDairyId, 'sessions'), ...constraints)
    );
    const { page, hasMore } = trimPeekPage(snap.docs, pageSize);
    const items: CloudSession[] = page.map((docSnap) => {
      const d = docSnap.data();
      return {
        sessionId: String(d.sessionId || docSnap.id),
        ownerUid: String(d.ownerUid || ''),
        tenantDairyId: String(d.tenantDairyId || tenantDairyId),
        deviceId: String(d.deviceId || ''),
        deviceName: String(d.deviceName || ''),
        sessionVersion: Number(d.sessionVersion || 1),
        createdAtMillis: Number(d.createdAtMillis || 0),
        lastActiveAtMillis: Number(d.lastActiveAtMillis || 0),
        expiresAtMillis: Number(d.expiresAtMillis || 0),
        isRevoked: Boolean(d.isRevoked),
        revokedAtMillis: d.revokedAtMillis ?? undefined,
        revokedReason: d.revokedReason ?? undefined,
      };
    });
    return {
      items,
      hasMore,
      cursor: page.length > 0 ? page[page.length - 1] : null,
    };
  } catch (err) {
    throw new Error(formatFirestoreErrorMessage(err, 'loading sessions'));
  }
}

/**
 * On-demand paginated fetch for `customer_portal` summaries owned by `ownerUid`.
 * Avoids adding `orderBy` on another field so zero composite indexes are required.
 */
export async function fetchCustomerPortalSummariesPage(
  tenantDairyId: string,
  ownerUid: string,
  options?: {
    pageSize?: number;
    cursor?: QueryDocumentSnapshot<DocumentData> | null;
  }
): Promise<PaginatedResult<CustomerPortalSummary>> {
  const { db } = await getFirebaseBundle();
  const pageSize = validatePageSize(
    options?.pageSize,
    FIRESTORE_QUERY_LIMITS.CUSTOMER_PORTAL_PAGE_SIZE
  );
  const constraints: QueryConstraint[] = [where('ownerUid', '==', ownerUid)];
  if (options?.cursor) constraints.push(startAfter(options.cursor));
  constraints.push(limit(pageSize + 1));

  try {
    const snap = await getDocs(
      query(collection(db, 'dairies', tenantDairyId, 'customer_portal'), ...constraints)
    );
    const { page, hasMore } = trimPeekPage(snap.docs, pageSize);
    const items: CustomerPortalSummary[] = page.map((docSnap) => {
      const d = docSnap.data();
      return {
        dairyId: String(d.dairyId || tenantDairyId),
        customerUid: String(d.customerUid || docSnap.id),
        ownerUid: String(d.ownerUid || ownerUid),
        customerCode: String(d.customerCode || ''),
        totalMilkLiters: Number(d.totalMilkLiters || 0),
        outstandingBalance: Number(d.outstandingBalance || 0),
        feedOutstanding: Number(d.feedOutstanding || 0),
        updatedAtMillis: d.updatedAt?.toMillis?.() ?? 0,
      };
    });
    return {
      items,
      hasMore,
      cursor: page.length > 0 ? page[page.length - 1] : null,
    };
  } catch (err) {
    throw new Error(formatFirestoreErrorMessage(err, 'loading customer portal links'));
  }
}

/**
 * Writes a record matching Android's TenantCloudSyncTransport schema inside a
 * Firestore transaction with server-side optimistic concurrency checks:
 * - For updates, reads the live server document first and aborts with CONFLICT if
 *   `recordVersion` differs from `existingMeta.recordVersion`.
 * - For creates, verifies the document key does not already exist on the server.
 * - Strictly touches only allowed affectedKeys (sticky financialProtected, monotonic recordVersion).
 */
export async function upsertSyncRecord(
  ctx: TenantWriteContext,
  params: {
    entityType: SyncEntityType;
    localRecordId: number;
    syncUuid: string;
    operationType: SyncOperationType;
    payload: Record<string, unknown>;
    recordVersion: number;
    deleted?: boolean;
    financialProtected?: boolean;
    existingMeta?: SyncRecordMeta;
  }
): Promise<SyncRecordMeta> {
  const [committed] = await commitSyncPlanAtomic(ctx, [
    {
      entityType: params.entityType,
      localRecordId: params.localRecordId,
      syncUuid: params.syncUuid,
      operationType: params.operationType,
      payload: params.payload,
      recordVersion: params.recordVersion,
      deleted: params.deleted,
      financialProtected: params.financialProtected,
      existingMeta: params.existingMeta,
    },
  ]);
  return committed;
}

export async function writeAuditHistory(
  ctx: TenantWriteContext,
  params: {
    moduleName: string;
    recordId: string;
    actionType: string;
    diffSummary?: string;
    reasonRemark?: string;
    previousValue?: string | null;
    newValue?: string | null;
  }
): Promise<void> {
  const { db } = await getFirebaseBundle();
  const auditUuid = sanitizeId(newUuid('AUD'));
  const docRef = doc(db, 'dairies', ctx.tenantDairyId, 'audit_history', auditUuid);
  const data: Record<string, unknown> = {
    tenantDairyId: ctx.tenantDairyId,
    ownerUid: ctx.ownerUid,
    auditUuid,
    auditId: generateCollisionSafeNumericId(),
    moduleName: params.moduleName.slice(0, 40),
    recordId: params.recordId.slice(0, 64),
    actionType: params.actionType.slice(0, 64),
    actionDate: todayIsoDate(),
    actionTime: nowTimeHms(),
    performedBy: ctx.actorName.slice(0, 80) || 'Owner Web',
    syncedAt: serverTimestamp(),
  };
  if (params.diffSummary) data.diffSummary = params.diffSummary.slice(0, 4000);
  if (params.reasonRemark) data.reasonRemark = params.reasonRemark.slice(0, 500);
  if (params.previousValue) data.previousValue = params.previousValue.slice(0, 16000);
  if (params.newValue) data.newValue = params.newValue.slice(0, 16000);
  await setDoc(docRef, data);
}

export async function writeRecycleBinEntry(
  ctx: TenantWriteContext,
  params: {
    category: RecycleBinItem['category'];
    entityType: string;
    originalRecordId: number;
    displayTitle: string;
    displaySubtitle: string;
    deletionReason?: string;
  }
): Promise<string> {
  const { db } = await getFirebaseBundle();
  const recycleUuid = sanitizeId(newUuid('BIN'));
  const docRef = doc(db, 'dairies', ctx.tenantDairyId, 'recycle_bin', recycleUuid);
  const payload: Record<string, unknown> = {
    tenantDairyId: ctx.tenantDairyId,
    ownerUid: ctx.ownerUid,
    recycleUuid,
    category: params.category,
    entityType: params.entityType.slice(0, 40),
    originalRecordId: Math.max(1, Math.floor(params.originalRecordId)),
    displayTitle: params.displayTitle.slice(0, 150) || 'Record',
    displaySubtitle: params.displaySubtitle.slice(0, 250),
    status: 'IN_BIN',
    deletedBy: ctx.actorName.slice(0, 80) || 'Owner Web',
    deletedAtMillis: Date.now(),
    updatedAt: serverTimestamp(),
  };
  if (params.deletionReason) {
    payload.deletionReason = params.deletionReason.slice(0, 500);
  }
  await setDoc(docRef, payload);
  return recycleUuid;
}

export async function updateRecycleBinStatus(
  ctx: TenantWriteContext,
  recycleUuid: string,
  nextStatus: 'RESTORED' | 'PERMANENTLY_DELETED'
): Promise<void> {
  const { db } = await getFirebaseBundle();
  const docRef = doc(db, 'dairies', ctx.tenantDairyId, 'recycle_bin', sanitizeId(recycleUuid));
  const updateData: Record<string, unknown> = {
    status: nextStatus,
    updatedAt: serverTimestamp(),
  };
  if (nextStatus === 'RESTORED') {
    updateData.restoredAtMillis = Date.now();
  } else {
    updateData.permanentlyDeletedAtMillis = Date.now();
  }
  await updateDoc(docRef, updateData);
}

/**
 * Commits a multi-record financial plan and optional audit entry atomically
 * using a Firestore transaction with read-before-write server version checks.
 *
 * Strictly complies with existing firestore.rules without any rule changes.
 */
export async function commitSyncPlanAtomic(
  ctx: TenantWriteContext,
  entries: ReadonlyArray<SyncWriteEntry>,
  audit?: AuditHistoryDraft,
  recycleOps?: AtomicRecycleBinOps,
  options?: { skipAutoEnqueue?: boolean }
): Promise<SyncRecordMeta[]> {
  const isOnline = typeof navigator === 'undefined' ? true : navigator.onLine !== false;
  try {
    const { db } = await getFirebaseBundle();
    return await runTransaction(db, async (tx) =>
      executeAtomicSyncPlan(
        {
          async getSyncRecord(recordKey) {
            const snap = await tx.get(doc(db, 'dairies', ctx.tenantDairyId, 'sync_records', recordKey));
            return {
              exists: snap.exists(),
              data: snap.exists() ? (snap.data() as Record<string, unknown>) : null,
            };
          },
          setSyncRecord(recordKey, payload) {
            tx.set(doc(db, 'dairies', ctx.tenantDairyId, 'sync_records', recordKey), payload);
          },
          updateSyncRecord(recordKey, payload) {
            tx.update(doc(db, 'dairies', ctx.tenantDairyId, 'sync_records', recordKey), payload);
          },
          setSyncOperation(operationId, payload) {
            tx.set(doc(db, 'dairies', ctx.tenantDairyId, 'sync_operations', operationId), payload);
          },
          setAuditHistory(auditUuid, payload) {
            tx.set(doc(db, 'dairies', ctx.tenantDairyId, 'audit_history', auditUuid), payload);
          },
          async getRecycleBin(recycleUuid) {
            const snap = await tx.get(doc(db, 'dairies', ctx.tenantDairyId, 'recycle_bin', recycleUuid));
            return {
              exists: snap.exists(),
              data: snap.exists() ? (snap.data() as Record<string, unknown>) : null,
            };
          },
          setRecycleBin(recycleUuid, payload) {
            tx.set(doc(db, 'dairies', ctx.tenantDairyId, 'recycle_bin', recycleUuid), payload);
          },
          updateRecycleBin(recycleUuid, payload) {
            tx.update(doc(db, 'dairies', ctx.tenantDairyId, 'recycle_bin', recycleUuid), payload);
          },
        },
        ctx,
        entries,
        audit,
        {
          serverTimestamp,
          sha256Hex,
          newOperationId,
          newAuditUuid: () => newUuid('AUD'),
          sanitizeId,
          actionDate: todayIsoDate,
          actionTime: nowTimeHms,
          nowMillis: () => Date.now(),
        },
        recycleOps
      )
    );
  } catch (err) {
    if (!options?.skipAutoEnqueue && entries.length > 0) {
      const kind = classifySyncError(err, isOnline);
      if (kind === 'CONFLICT' || kind === 'OFFLINE_RETRYABLE') {
        try {
          browserSyncQueue.enqueue({
            tenantDairyId: ctx.tenantDairyId,
            ownerUid: ctx.ownerUid,
            entries,
            audit,
            recycleOps,
            status: kind === 'CONFLICT' ? 'CONFLICT' : 'PENDING',
            lastError: err instanceof Error ? err.message : String(err || 'Sync error'),
            queueIdFactory: () => newUuid('QSYNC'),
          });
          notifyQueueListeners();
        } catch {
          // Never mask original error or persist unsafe payloads (forbidden keys / circular refs).
        }
      }
    }
    throw err;
  }
}

/**
 * Creates a new RATE_CHART with a collision-safe chartVersion per milkType.
 *
 * Queries the live server copy of all RATE_CHART sync_records (including
 * inactive and soft-deleted charts) before committing the chart, sync_operation,
 * and audit_history record atomically inside a Firestore transaction.
 * Never overwrites an existing Android or Web rate chart.
 */
export async function createRateChartAtomic(
  ctx: TenantWriteContext,
  params: {
    localCharts: ReadonlyArray<SyncedItem<RateChart>>;
    chartName: string;
    milkType: 'COW' | 'BUFFALO';
    effectiveFrom: string;
    effectiveTo: string | null;
    remarks: string | null;
  }
): Promise<RateChart> {
  const { db } = await getFirebaseBundle();
  const rateChartCheckLimit = FIRESTORE_QUERY_LIMITS.RATE_CHARTS_SERVER_CHECK_LIMIT;
  const chartsQuery = query(
    collection(db, 'dairies', ctx.tenantDairyId, 'sync_records'),
    where('entityType', '==', 'RATE_CHART'),
    limit(rateChartCheckLimit + 1)
  );
  const serverSnap = await getDocsFromServer(chartsQuery);
  if (serverSnap.docs.length > rateChartCheckLimit) {
    throw new Error(
      `More than ${rateChartCheckLimit} rate charts exist on the server. Creating a new version is blocked to prevent version collisions; archive old charts or review limits.`
    );
  }
  const serverCharts: SyncedItem<RateChart>[] = [];
  for (const docSnap of serverSnap.docs) {
    const d = docSnap.data() as Record<string, unknown>;
    const payloadJson = typeof d.payloadJson === 'string' ? d.payloadJson : '';
    if (!payloadJson) continue;
    try {
      const parsed = JSON.parse(payloadJson) as RateChart;
      if (!parsed || typeof parsed !== 'object') continue;
      serverCharts.push({
        meta: {
          recordKey: String(d.recordKey || docSnap.id),
          entityType: 'RATE_CHART',
          localRecordId: Number(d.localRecordId || 0),
          syncUuid: String(d.syncUuid || ''),
          recordVersion: Number(d.recordVersion || 1),
          deleted: Boolean(d.deleted),
          financialProtected: Boolean(d.financialProtected),
          checksumSha256: String(d.checksumSha256 || ''),
          lastOperationId: String(d.lastOperationId || ''),
          updatedAtMillis: Number(d.clientUpdatedAtMillis || 0),
        },
        data: parsed,
      });
    } catch {
      continue;
    }
  }

  const allKnownCharts = [...params.localCharts, ...serverCharts];
  const nextChartVersion = computeNextChartVersion(allKnownCharts, params.milkType);
  const rateChartId = allocateCollisionSafeRateChartId(allKnownCharts);
  const syncUuid = newUuid('RC');
  const nowMillis = Date.now();

  const payload: RateChart = {
    rateChartId,
    chartName: params.chartName.trim(),
    milkType: params.milkType,
    effectiveFrom: params.effectiveFrom,
    effectiveTo: params.effectiveTo || null,
    chartVersion: nextChartVersion,
    status: 'ACTIVE',
    remarks: params.remarks?.trim() || null,
    isDeleted: false,
    recordVersion: 1,
    syncUuid,
    updatedAt: nowMillis,
  };

  await commitSyncPlanAtomic(
    ctx,
    [
      {
        entityType: 'RATE_CHART',
        localRecordId: rateChartId,
        syncUuid,
        operationType: 'CREATE',
        payload: payload as unknown as Record<string, unknown>,
        recordVersion: 1,
      },
    ],
    {
      moduleName: 'RATE_CHART',
      recordId: String(rateChartId),
      actionType: 'CREATE',
      diffSummary: `${payload.chartName} (${payload.milkType} v${payload.chartVersion}) from ${payload.effectiveFrom}`,
      newValue: JSON.stringify({
        syncUuid: payload.syncUuid,
        rateChartId: payload.rateChartId,
        chartName: payload.chartName,
        milkType: payload.milkType,
        chartVersion: payload.chartVersion,
        effectiveFrom: payload.effectiveFrom,
        effectiveTo: payload.effectiveTo,
        status: payload.status,
      }),
    }
  );

  return payload;
}

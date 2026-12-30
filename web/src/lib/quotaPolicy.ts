/**
 * Phase 8: Spark Free Plan Quota Optimization, Pagination & Listener Lifecycle Policy.
 *
 * Pure module (zero Firebase SDK runtime imports, `.ts` relative imports) so every
 * query bound, pagination merge rule, subscription registry behavior, date-window
 * check, financial completeness notice, and quota-exceeded classifier can be unit-tested
 * directly with Node `--experimental-strip-types --test`.
 *
 * IMPORTANT:
 * - Every Firestore query shape referenced here uses ONLY automatic single-field indexes
 *   (no composite index additions and no firestore.rules changes required).
 * - Never silently omit records from financial totals or reports: when a bounded window
 *   has more server documents than loaded (`hasMore` or `truncated`), UI must display an
 *   explicit partial-data warning and provide explicit Load More / Load Full History controls.
 */

export const FIRESTORE_QUERY_LIMITS = {
  /** Initial real-time window for `sync_records` (ordered by `clientUpdatedAtMillis desc`). */
  SYNC_RECORDS_PAGE_SIZE: 200,
  /** Absolute client-side safety ceiling for manual "Load Full History" fetches. */
  MAX_SYNC_RECORDS_SAFETY_CAP: 5000,
  /** On-demand paginated fetch size for `audit_history`. */
  AUDIT_HISTORY_PAGE_SIZE: 50,
  /** On-demand paginated fetch size for `recycle_bin`. */
  RECYCLE_BIN_PAGE_SIZE: 50,
  /** On-demand paginated fetch size for `devices`. */
  DEVICES_PAGE_SIZE: 50,
  /** On-demand paginated fetch size for `sessions`. */
  SESSIONS_PAGE_SIZE: 50,
  /** On-demand paginated fetch size for `customer_portal` summaries (Owner view). */
  CUSTOMER_PORTAL_PAGE_SIZE: 100,
  /** Paginated fetch size for `customer_slips` (Customer view). */
  CUSTOMER_SLIPS_PAGE_SIZE: 50,
  /** Paginated fetch size for Admin `owners` directory. */
  OWNERS_ADMIN_PAGE_SIZE: 50,
  /** Bounded server check when creating a new Rate Chart (prevents version collisions). */
  RATE_CHARTS_SERVER_CHECK_LIMIT: 200,
  /** Max page size allowed for any caller-supplied override. */
  MAX_SINGLE_PAGE_SIZE: 500,
} as const;

export const DEFAULT_AUDIT_WINDOW_DAYS = 30;
export const MAX_RECOMMENDED_AUDIT_WINDOW_DAYS = 366;

export interface PaginatedSliceState<T, TCursor = unknown> {
  items: T[];
  loaded: boolean;
  loading: boolean;
  loadingMore: boolean;
  hasMore: boolean;
  error: string | null;
  isQuotaError: boolean;
  cursor: TCursor | null;
  loadedAtMillis: number;
}

export function emptyPaginatedSlice<T, TCursor = unknown>(): PaginatedSliceState<T, TCursor> {
  return {
    items: [],
    loaded: false,
    loading: false,
    loadingMore: false,
    hasMore: false,
    error: null,
    isQuotaError: false,
    cursor: null,
    loadedAtMillis: 0,
  };
}

export interface SyncRecordsWindowMeta {
  lastSyncedAt: number;
  /** Number of unique `sync_records` currently held in memory (live window + loaded older pages). */
  totalCloudDocs: number;
  /** True when the live top window returned a full page and older docs have not yet been exhausted. */
  hasMore: boolean;
  /** True when loading hit `MAX_SYNC_RECORDS_SAFETY_CAP` or `rateChart` bound. */
  truncated: boolean;
  /** True when a Firestore `resource-exhausted` error paused loading/retries. */
  quotaExceeded: boolean;
  /** Number of docs fetched in the latest live window snapshot. */
  liveWindowCount: number;
  /** Number of older docs loaded via explicit pagination. */
  olderLoadedCount: number;
}

export function emptySyncRecordsWindowMeta(): SyncRecordsWindowMeta {
  return {
    lastSyncedAt: 0,
    totalCloudDocs: 0,
    hasMore: false,
    truncated: false,
    quotaExceeded: false,
    liveWindowCount: 0,
    olderLoadedCount: 0,
  };
}

export function validatePageSize(
  requested: number | undefined,
  fallback: number,
  maxAllowed: number = FIRESTORE_QUERY_LIMITS.MAX_SINGLE_PAGE_SIZE
): number {
  const safeMax = Math.max(1, Math.floor(maxAllowed));
  const safeFallback = Math.min(safeMax, Math.max(1, Math.floor(fallback)));
  if (typeof requested !== 'number' || !Number.isFinite(requested)) {
    return safeFallback;
  }
  return Math.min(safeMax, Math.max(1, Math.floor(requested)));
}

const ISO_DATE_RE = /^\d{4}-\d{2}-\d{2}$/;

export function isValidIsoDateString(value: string): boolean {
  if (!ISO_DATE_RE.test(value)) return false;
  const [y, m, d] = value.split('-').map(Number);
  const dt = new Date(Date.UTC(y, m - 1, d));
  return (
    dt.getUTCFullYear() === y &&
    dt.getUTCMonth() === m - 1 &&
    dt.getUTCDate() === d
  );
}

export function computeDaysAgoIsoDate(daysAgo: number, refDate: Date = new Date()): string {
  const safeDays = Math.max(0, Math.floor(daysAgo));
  const dt = new Date(Date.UTC(refDate.getFullYear(), refDate.getMonth(), refDate.getDate()));
  dt.setUTCDate(dt.getUTCDate() - safeDays);
  const y = dt.getUTCFullYear();
  const m = String(dt.getUTCMonth() + 1).padStart(2, '0');
  const d = String(dt.getUTCDate()).padStart(2, '0');
  return `${y}-${m}-${d}`;
}

export function normalizeDateWindow(
  startDate?: string | null,
  endDate?: string | null
): { startDate: string | null; endDate: string | null; error: string | null } {
  const s = (startDate || '').trim();
  const e = (endDate || '').trim();
  if (!s && !e) {
    return { startDate: null, endDate: null, error: null };
  }
  if (s && !isValidIsoDateString(s)) {
    return { startDate: null, endDate: null, error: `Invalid start date "${s}". Use YYYY-MM-DD.` };
  }
  if (e && !isValidIsoDateString(e)) {
    return { startDate: null, endDate: null, error: `Invalid end date "${e}". Use YYYY-MM-DD.` };
  }
  if (s && e && s > e) {
    return {
      startDate: null,
      endDate: null,
      error: `Start date (${s}) cannot be after end date (${e}).`,
    };
  }
  return {
    startDate: s || null,
    endDate: e || null,
    error: null,
  };
}

export function filterItemsByDateWindow<T>(
  items: ReadonlyArray<T>,
  getDate: (item: T) => string | null | undefined,
  startDate?: string | null,
  endDate?: string | null
): T[] {
  const window = normalizeDateWindow(startDate, endDate);
  if (window.error) {
    throw new Error(window.error);
  }
  if (!window.startDate && !window.endDate) {
    return [...items];
  }
  return items.filter((item) => {
    const d = (getDate(item) || '').trim();
    if (!d) return false;
    if (window.startDate && d < window.startDate) return false;
    if (window.endDate && d > window.endDate) return false;
    return true;
  });
}

/**
 * Deduplicates and deterministically merges a paginated page onto existing records.
 * When duplicate keys exist, `preferIncoming` controls whether the newly fetched item wins.
 */
export function mergePaginatedItems<T>(
  existing: ReadonlyArray<T>,
  incoming: ReadonlyArray<T>,
  getKey: (item: T) => string,
  compare: (a: T, b: T) => number,
  preferIncoming: boolean = true
): T[] {
  const map = new Map<string, T>();
  for (const item of existing) {
    const key = getKey(item);
    if (key) map.set(key, item);
  }
  for (const item of incoming) {
    const key = getKey(item);
    if (!key) continue;
    if (preferIncoming || !map.has(key)) {
      map.set(key, item);
    }
  }
  return Array.from(map.values()).sort(compare);
}

/**
 * Merges the live top-window `sync_records` map with previously paginated older pages.
 * Live entries always override older entries with the same document ID so updates are reflected
 * immediately without re-reading older pages or duplicating rows.
 */
export function mergeSyncRecordWindowMaps<T>(
  liveById: ReadonlyMap<string, T>,
  olderById: ReadonlyMap<string, T>
): T[] {
  const merged = new Map<string, T>();
  for (const [id, item] of olderById.entries()) {
    merged.set(id, item);
  }
  for (const [id, item] of liveById.entries()) {
    merged.set(id, item);
  }
  return Array.from(merged.values());
}

/**
 * Determines whether a Firestore page query likely has additional records using the
 * standard `limit(pageSize)` saturation check (or `limit(pageSize + 1)` peek pattern).
 */
export function hasNextPage(returnedCount: number, pageSize: number, usedPeekPlusOne: boolean = false): boolean {
  const safeSize = Math.max(1, Math.floor(pageSize));
  if (usedPeekPlusOne) {
    return returnedCount > safeSize;
  }
  return returnedCount >= safeSize;
}

export function trimPeekPage<T>(items: ReadonlyArray<T>, pageSize: number): { page: T[]; hasMore: boolean } {
  const safeSize = Math.max(1, Math.floor(pageSize));
  const hasMore = items.length > safeSize;
  return {
    page: hasMore ? items.slice(0, safeSize) : [...items],
    hasMore,
  };
}

/**
 * Recognizes Firestore Spark quota-exceeded / rate-limit errors.
 */
export function isQuotaExceededError(err: unknown): boolean {
  const code = String((err as { code?: string } | null)?.code || '').toLowerCase();
  const msg = (err instanceof Error ? err.message : String(err || '')).toLowerCase();
  return (
    code === 'resource-exhausted' ||
    msg.includes('resource-exhausted') ||
    msg.includes('quota exceeded') ||
    msg.includes('quota limit') ||
    msg.includes('too many requests') ||
    msg.includes('429')
  );
}

/**
 * Formats Firestore listener / query errors into clear user-facing copy with Spark guidance.
 */
export function formatFirestoreErrorMessage(err: unknown, context: string): string {
  if (isQuotaExceededError(err)) {
    return `Firestore Spark quota temporarily reached while ${context}. Automatic retries are paused to protect your free plan. Please wait before refreshing manually.`;
  }
  const code = String((err as { code?: string } | null)?.code || '').toLowerCase();
  if (code === 'permission-denied') {
    return `Access denied while ${context}. Verify your account permissions and session status.`;
  }
  if (code === 'unauthenticated') {
    return `Your session expired while ${context}. Please sign in again.`;
  }
  if (code === 'failed-precondition') {
    return `Query index or precondition unavailable while ${context}. No configuration was changed automatically.`;
  }
  if (code === 'unavailable' || code === 'deadline-exceeded') {
    return `Cloud temporarily unreachable while ${context}. Check your connection and retry manually when online.`;
  }
  return err instanceof Error && err.message ? err.message : `Failed while ${context}.`;
}

export interface FinancialCompletenessStatus {
  complete: boolean;
  loadedCount: number;
  hasMore: boolean;
  truncated: boolean;
  warning: string | null;
}

/**
 * Ensures financial screens (`DashboardPage`, `ReportsPage`, etc.) NEVER silently display
 * totals calculated from only a partial page without clearly notifying the user.
 */
export function evaluateFinancialCompleteness(meta: {
  totalCloudDocs: number;
  hasMore: boolean;
  truncated: boolean;
  quotaExceeded?: boolean;
}): FinancialCompletenessStatus {
  if (meta.truncated) {
    return {
      complete: false,
      loadedCount: meta.totalCloudDocs,
      hasMore: true,
      truncated: true,
      warning: `Client safety cap reached (${meta.totalCloudDocs} records loaded). Displayed totals reflect loaded records only and may omit older history.`,
    };
  }
  if (meta.hasMore) {
    return {
      complete: false,
      loadedCount: meta.totalCloudDocs,
      hasMore: true,
      truncated: false,
      warning: meta.quotaExceeded
        ? `Showing the ${meta.totalCloudDocs} loaded record(s). Quota limit paused older history loading, so totals are partial.`
        : `Showing the latest ${meta.totalCloudDocs} synced record(s). Older records have not been loaded yet — totals are partial until full history is loaded.`,
    };
  }
  return {
    complete: true,
    loadedCount: meta.totalCloudDocs,
    hasMore: false,
    truncated: false,
    warning: null,
  };
}

/**
 * Deterministic registry for active Firestore listeners.
 *
 * Guarantees:
 * - Prevents duplicate concurrent subscriptions for the exact same scope key (replaces prior one cleanly).
 * - Guarantees idempotent unsubscribe on unmount, tenant switch, and logout.
 * - Exposes `unsubscribeAll()` so logout tears down every active listener synchronously.
 * - Tracks quota-blocked scopes so failed listeners never spin in infinite retry loops.
 */
export class SubscriptionRegistry {
  private readonly active = new Map<string, { unsubscribe: () => void; unsubscribed: boolean }>();
  private readonly quotaBlockedScopes = new Set<string>();

  register(scopeKey: string, unsubscribe: () => void): () => void {
    // Tear down any existing listener registered for the exact same scope first (prevents duplicates).
    this.unregister(scopeKey);

    const entry = { unsubscribe, unsubscribed: false };
    this.active.set(scopeKey, entry);

    return () => {
      if (entry.unsubscribed) return;
      entry.unsubscribed = true;
      if (this.active.get(scopeKey) === entry) {
        this.active.delete(scopeKey);
      }
      try {
        entry.unsubscribe();
      } catch {
        // ignore unsubscribe error
      }
    };
  }

  unregister(scopeKey: string): boolean {
    const entry = this.active.get(scopeKey);
    if (!entry) return false;
    entry.unsubscribed = true;
    this.active.delete(scopeKey);
    try {
      entry.unsubscribe();
    } catch {
      // ignore unsubscribe error
    }
    return true;
  }

  unregisterByPrefix(prefix: string): number {
    let count = 0;
    for (const key of Array.from(this.active.keys())) {
      if (key.startsWith(prefix)) {
        if (this.unregister(key)) count += 1;
      }
    }
    return count;
  }

  unsubscribeAll(): number {
    const entries = Array.from(this.active.values());
    this.active.clear();
    this.quotaBlockedScopes.clear();
    let count = 0;
    for (const entry of entries) {
      if (entry.unsubscribed) continue;
      entry.unsubscribed = true;
      count += 1;
      try {
        entry.unsubscribe();
      } catch {
        // ignore unsubscribe error
      }
    }
    return count;
  }

  markQuotaBlocked(scopeKey: string): void {
    this.quotaBlockedScopes.add(scopeKey);
  }

  clearQuotaBlocked(scopeKey?: string): void {
    if (scopeKey) {
      this.quotaBlockedScopes.delete(scopeKey);
    } else {
      this.quotaBlockedScopes.clear();
    }
  }

  isQuotaBlocked(scopeKey: string): boolean {
    return this.quotaBlockedScopes.has(scopeKey);
  }

  activeCount(): number {
    return this.active.size;
  }

  activeKeys(): string[] {
    return Array.from(this.active.keys());
  }

  has(scopeKey: string): boolean {
    return this.active.has(scopeKey);
  }
}

export function buildOwnerWorkspaceScopeKey(tenantDairyId: string, ownerUid?: string): string {
  return `owner-workspace:${tenantDairyId}:${(ownerUid || '').trim()}`;
}

export function buildOwnerGuardScopeKey(
  tenantDairyId: string,
  ownerUid: string,
  sessionId?: string
): string {
  return `owner-guard:${tenantDairyId}:${ownerUid}:${sessionId || 'no-session'}`;
}

export function buildCustomerGuardScopeKey(dairyId: string, customerUid: string): string {
  return `customer-guard:${dairyId}:${customerUid}`;
}

/** Shared cross-service registry guaranteeing no duplicate listeners and clean logout teardown. */
export const appSubscriptionRegistry = new SubscriptionRegistry();


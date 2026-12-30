import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import {
  AlertTriangle,
  BarChart3,
  BookOpen,
  ClipboardList,
  Droplets,
  FileSpreadsheet,
  IndianRupee,
  LayoutDashboard,
  Loader2,
  RefreshCw,
  Settings,
  Shield,
  ShoppingBag,
  Trash2,
  Users,
  Wallet,
} from 'lucide-react';
import type { DocumentData, QueryDocumentSnapshot } from 'firebase/firestore';
import type {
  AppLanguage,
  AuditHistoryItem,
  CloudDevice,
  CloudOwnerProfile,
  CloudSession,
  CustomerPortalSummary,
  OwnerWorkspaceData,
  RecycleBinItem,
  ThemeMode,
} from '../../types';
import { t } from '../../lib/i18n';
import { todayIsoDate } from '../../lib/format';
import {
  computeDaysAgoIsoDate,
  DEFAULT_AUDIT_WINDOW_DAYS,
  emptyPaginatedSlice,
  emptySyncRecordsWindowMeta,
  evaluateFinancialCompleteness,
  isQuotaExceededError,
  mergePaginatedItems,
  type PaginatedSliceState,
  type SyncRecordsWindowMeta,
} from '../../lib/quotaPolicy';
import { BrandShell, type NavItem } from '../../components/BrandShell';
import type { ToastMessage } from '../../components/UiKit';
import { resolveOverallSyncStatus } from '../../lib/syncHealth';
import {
  clearQueuedSyncItems,
  createOwnerWorkspaceSubscription,
  emptyWorkspaceData,
  exportQueuedSyncItemsJson,
  fetchAuditHistoryPage,
  fetchCustomerPortalSummariesPage,
  fetchDevicesPage,
  fetchRecycleBinPage,
  fetchSessionsPage,
  getQueuedSyncCounts,
  subscribeOfflineSyncQueueChanges,
  unsubscribeAllActiveListeners,
  type OwnerWorkspaceSubscriptionHandle,
  type TenantWriteContext,
} from '../../services/syncService';
import { subscribeOwnerSessionGuard } from '../../services/authService';
import { DashboardPage } from './DashboardPage';
import { CustomersPage } from './CustomersPage';
import { RateChartsPage } from './RateChartsPage';
import { CollectionPage } from './CollectionPage';
import { AdvancesPage } from './AdvancesPage';
import { BillsPage } from './BillsPage';
import { AnimalFeedPage } from './AnimalFeedPage';
import { MilkSalesFinancePage } from './MilkSalesFinancePage';
import { LedgerPage } from './LedgerPage';
import { ReportsPage } from './ReportsPage';
import { OperationsPage } from './OperationsPage';
import { SettingsSecuritySyncPage } from './SettingsSecuritySyncPage';

type DocCursor = QueryDocumentSnapshot<DocumentData>;

interface OwnerPortalProps {
  owner: CloudOwnerProfile;
  currentSessionId?: string;
  lang: AppLanguage;
  onToggleLang: () => void;
  theme: ThemeMode;
  onToggleTheme: () => void;
  helpline: string | null;
  onLogout: () => void;
  onForceSignOut: (reason: string) => void;
  onToast: (toast: Omit<ToastMessage, 'id'>) => void;
}

export function OwnerPortal({
  owner,
  currentSessionId,
  lang,
  onToggleLang,
  theme,
  onToggleTheme,
  helpline,
  onLogout,
  onForceSignOut,
  onToast,
}: OwnerPortalProps) {
  const copy = t(lang);
  const [nav, setNav] = useState<string>('dashboard');
  const [data, setData] = useState<OwnerWorkspaceData>(() => emptyWorkspaceData());
  const [loading, setLoading] = useState(true);
  const [syncError, setSyncError] = useState<string | null>(null);
  const [syncMeta, setSyncMeta] = useState<SyncRecordsWindowMeta>(() => emptySyncRecordsWindowMeta());
  const [syncConnectNonce, setSyncConnectNonce] = useState(0);
  const [loadingMoreSync, setLoadingMoreSync] = useState(false);
  const [loadingAllSync, setLoadingAllSync] = useState(false);
  const [isOnline, setIsOnline] = useState<boolean>(() =>
    typeof navigator === 'undefined' ? true : navigator.onLine !== false
  );
  const [queueCounts, setQueueCounts] = useState(() =>
    getQueuedSyncCounts(owner.tenantDairyId, owner.ownerUid)
  );

  // On-demand, tenant-scoped, paginated caches (not subscribed on initial Dashboard load).
  const [auditSlice, setAuditSlice] = useState<PaginatedSliceState<AuditHistoryItem, DocCursor>>(
    () => emptyPaginatedSlice()
  );
  const [auditWindow, setAuditWindow] = useState<{ startDate: string; endDate: string }>(() => ({
    startDate: computeDaysAgoIsoDate(DEFAULT_AUDIT_WINDOW_DAYS),
    endDate: todayIsoDate(),
  }));
  const [recycleSlice, setRecycleSlice] = useState<PaginatedSliceState<RecycleBinItem, DocCursor>>(
    () => emptyPaginatedSlice()
  );
  const [devicesSlice, setDevicesSlice] = useState<PaginatedSliceState<CloudDevice, DocCursor>>(
    () => emptyPaginatedSlice()
  );
  const [sessionsSlice, setSessionsSlice] = useState<PaginatedSliceState<CloudSession, DocCursor>>(
    () => emptyPaginatedSlice()
  );
  const [portalSlice, setPortalSlice] = useState<
    PaginatedSliceState<CustomerPortalSummary, DocCursor>
  >(() => emptyPaginatedSlice());

  const manualLogoutRef = useRef(false);
  const revokedRef = useRef(false);
  const subHandleRef = useRef<OwnerWorkspaceSubscriptionHandle | null>(null);
  const activeScopeRef = useRef<string>(`${owner.tenantDairyId}:${owner.ownerUid}`);

  // Reset all in-memory caches immediately on tenant/owner switch so zero data leaks across tenants.
  useEffect(() => {
    const nextScope = `${owner.tenantDairyId}:${owner.ownerUid}`;
    if (activeScopeRef.current !== nextScope) {
      activeScopeRef.current = nextScope;
      unsubscribeAllActiveListeners();
      setData(emptyWorkspaceData());
      setSyncMeta(emptySyncRecordsWindowMeta());
      setSyncError(null);
      setAuditSlice(emptyPaginatedSlice());
      setRecycleSlice(emptyPaginatedSlice());
      setDevicesSlice(emptyPaginatedSlice());
      setSessionsSlice(emptyPaginatedSlice());
      setPortalSlice(emptyPaginatedSlice());
    }
  }, [owner.tenantDairyId, owner.ownerUid]);

  useEffect(() => {
    const syncOnline = () => setIsOnline(navigator.onLine !== false);
    window.addEventListener('online', syncOnline);
    window.addEventListener('offline', syncOnline);
    const refreshQueue = () =>
      setQueueCounts(getQueuedSyncCounts(owner.tenantDairyId, owner.ownerUid));
    refreshQueue();
    const unsubQueue = subscribeOfflineSyncQueueChanges(refreshQueue);
    return () => {
      window.removeEventListener('online', syncOnline);
      window.removeEventListener('offline', syncOnline);
      unsubQueue();
    };
  }, [owner.tenantDairyId, owner.ownerUid]);

  const handleManualLogout = useCallback(() => {
    manualLogoutRef.current = true;
    unsubscribeAllActiveListeners();
    onLogout();
  }, [onLogout]);

  const handleExportAndClearAndLogout = useCallback(() => {
    try {
      const json = exportQueuedSyncItemsJson(owner.tenantDairyId, owner.ownerUid);
      const blob = new Blob([json], { type: 'application/json' });
      const url = URL.createObjectURL(blob);
      const a = document.createElement('a');
      a.href = url;
      a.download = `dairysphere-queue-recovery-${owner.ownerCode}-${Date.now()}.json`;
      document.body.appendChild(a);
      a.click();
      document.body.removeChild(a);
      URL.revokeObjectURL(url);
      clearQueuedSyncItems(owner.tenantDairyId, owner.ownerUid);
      manualLogoutRef.current = true;
      unsubscribeAllActiveListeners();
      onLogout();
    } catch (err) {
      onToast({
        kind: 'error',
        text:
          err instanceof Error
            ? `Recovery export failed; queue was kept intact: ${err.message}`
            : 'Recovery export failed; queue was kept intact.',
      });
    }
  }, [owner.tenantDairyId, owner.ownerUid, owner.ownerCode, onLogout, onToast]);

  const handleClearAndLogout = useCallback(() => {
    clearQueuedSyncItems(owner.tenantDairyId, owner.ownerUid);
    manualLogoutRef.current = true;
    unsubscribeAllActiveListeners();
    onLogout();
  }, [owner.tenantDairyId, owner.ownerUid, onLogout]);

  useEffect(() => {
    let disposed = false;
    let unsubGuard: (() => void) | null = null;
    revokedRef.current = false;

    subscribeOwnerSessionGuard(owner, currentSessionId, (reason) => {
      if (disposed || manualLogoutRef.current || revokedRef.current) return;
      revokedRef.current = true;
      unsubscribeAllActiveListeners();
      onForceSignOut(reason);
    })
      .then((fn) => {
        if (disposed) fn();
        else unsubGuard = fn;
      })
      .catch(() => {
        // non-fatal listener setup failure; Firestore rules still enforce access server-side
      });

    return () => {
      disposed = true;
      if (unsubGuard) unsubGuard();
    };
  }, [owner, currentSessionId, onForceSignOut]);

  useEffect(() => {
    let disposed = false;
    let handle: OwnerWorkspaceSubscriptionHandle | null = null;
    setLoading(true);
    setSyncError(null);
    createOwnerWorkspaceSubscription(
      owner.tenantDairyId,
      (nextData, meta) => {
        if (disposed) return;
        setData(nextData);
        setSyncMeta(meta);
        setLoading(false);
        setSyncError(null);
      },
      (errMsg, info) => {
        if (disposed) return;
        setSyncError(errMsg);
        if (info?.quotaExceeded) {
          setSyncMeta((prev) => ({ ...prev, quotaExceeded: true }));
        }
        setLoading(false);
      },
      { ownerUid: owner.ownerUid }
    )
      .then((h) => {
        if (disposed) {
          h.unsubscribe();
        } else {
          handle = h;
          subHandleRef.current = h;
        }
      })
      .catch((err) => {
        if (!disposed) {
          setSyncError(err instanceof Error ? err.message : 'Unable to connect to cloud sync.');
          setLoading(false);
        }
      });
    return () => {
      disposed = true;
      subHandleRef.current = null;
      if (handle) handle.unsubscribe();
    };
  }, [owner.tenantDairyId, owner.ownerUid, syncConnectNonce]);

  const handleLoadMoreSyncRecords = useCallback(async () => {
    const handle = subHandleRef.current;
    if (!handle || loadingMoreSync || loadingAllSync) return;
    setLoadingMoreSync(true);
    try {
      const res = await handle.loadMoreSyncRecords();
      if (res.truncated) {
        onToast({
          kind: 'info',
          text: 'Reached client safety cap for synced records. Totals reflect loaded history only.',
        });
      }
    } catch (err) {
      const msg = err instanceof Error ? err.message : 'Failed to load older records.';
      setSyncError(msg);
      onToast({ kind: 'error', text: msg });
    } finally {
      setLoadingMoreSync(false);
    }
  }, [loadingMoreSync, loadingAllSync, onToast]);

  const handleLoadAllSyncRecords = useCallback(async () => {
    const handle = subHandleRef.current;
    if (!handle || loadingMoreSync || loadingAllSync) return;
    setLoadingAllSync(true);
    try {
      const res = await handle.loadAllRemainingSyncRecords();
      if (res.quotaExceeded) {
        onToast({
          kind: 'error',
          text: 'Spark quota reached while loading older history. Loaded records are kept; auto-retry paused.',
        });
      } else if (res.truncated) {
        onToast({
          kind: 'info',
          text: 'Reached client safety cap. Displayed totals may omit older history.',
        });
      } else {
        onToast({
          kind: 'success',
          text: `Loaded ${res.loaded} older record(s). Financial totals now reflect full history.`,
        });
      }
    } finally {
      setLoadingAllSync(false);
    }
  }, [loadingMoreSync, loadingAllSync, onToast]);

  const handleRetrySyncConnection = useCallback(() => {
    setSyncConnectNonce((n) => n + 1);
  }, []);

  // --- On-demand paginated loaders (cached per tenant session) ---
  const loadAuditHistory = useCallback(
    async (opts?: { append?: boolean; startDate?: string; endDate?: string }) => {
      const append = Boolean(opts?.append);
      const start = opts?.startDate !== undefined ? opts.startDate : auditWindow.startDate;
      const end = opts?.endDate !== undefined ? opts.endDate : auditWindow.endDate;
      if (!append) {
        setAuditWindow({ startDate: start, endDate: end });
      }
      const expectedScope = `${owner.tenantDairyId}:${owner.ownerUid}`;
      setAuditSlice((prev) => ({
        ...prev,
        loading: !append,
        loadingMore: append,
        error: null,
        isQuotaError: false,
      }));
      try {
        const res = await fetchAuditHistoryPage(owner.tenantDairyId, {
          cursor: append ? auditSlice.cursor : null,
          startDate: start || null,
          endDate: end || null,
        });
        if (activeScopeRef.current !== expectedScope) return;
        setAuditSlice((prev) => ({
          items: append
            ? mergePaginatedItems(
                prev.items,
                res.items,
                (a) => a.auditUuid,
                (a, b) =>
                  b.syncedAtMillis - a.syncedAtMillis ||
                  `${b.actionDate} ${b.actionTime}`.localeCompare(`${a.actionDate} ${a.actionTime}`)
              )
            : res.items,
          loaded: true,
          loading: false,
          loadingMore: false,
          hasMore: res.hasMore,
          error: null,
          isQuotaError: false,
          cursor: res.cursor,
          loadedAtMillis: Date.now(),
        }));
      } catch (err) {
        if (activeScopeRef.current !== expectedScope) return;
        const msg = err instanceof Error ? err.message : 'Failed to load audit history.';
        setAuditSlice((prev) => ({
          ...prev,
          loading: false,
          loadingMore: false,
          error: msg,
          isQuotaError: isQuotaExceededError(err),
        }));
      }
    },
    [owner.tenantDairyId, owner.ownerUid, auditWindow.startDate, auditWindow.endDate, auditSlice.cursor]
  );

  const loadRecycleBin = useCallback(
    async (opts?: { append?: boolean }) => {
      const append = Boolean(opts?.append);
      const expectedScope = `${owner.tenantDairyId}:${owner.ownerUid}`;
      setRecycleSlice((prev) => ({
        ...prev,
        loading: !append,
        loadingMore: append,
        error: null,
        isQuotaError: false,
      }));
      try {
        const res = await fetchRecycleBinPage(owner.tenantDairyId, {
          cursor: append ? recycleSlice.cursor : null,
        });
        if (activeScopeRef.current !== expectedScope) return;
        setRecycleSlice((prev) => ({
          items: append
            ? mergePaginatedItems(
                prev.items,
                res.items,
                (r) => r.recycleUuid,
                (a, b) => b.deletedAtMillis - a.deletedAtMillis
              )
            : res.items,
          loaded: true,
          loading: false,
          loadingMore: false,
          hasMore: res.hasMore,
          error: null,
          isQuotaError: false,
          cursor: res.cursor,
          loadedAtMillis: Date.now(),
        }));
      } catch (err) {
        if (activeScopeRef.current !== expectedScope) return;
        const msg = err instanceof Error ? err.message : 'Failed to load recycle bin.';
        setRecycleSlice((prev) => ({
          ...prev,
          loading: false,
          loadingMore: false,
          error: msg,
          isQuotaError: isQuotaExceededError(err),
        }));
      }
    },
    [owner.tenantDairyId, owner.ownerUid, recycleSlice.cursor]
  );

  const loadDevices = useCallback(
    async (opts?: { append?: boolean }) => {
      const append = Boolean(opts?.append);
      const expectedScope = `${owner.tenantDairyId}:${owner.ownerUid}`;
      setDevicesSlice((prev) => ({
        ...prev,
        loading: !append,
        loadingMore: append,
        error: null,
        isQuotaError: false,
      }));
      try {
        const res = await fetchDevicesPage(owner.tenantDairyId, {
          cursor: append ? devicesSlice.cursor : null,
        });
        if (activeScopeRef.current !== expectedScope) return;
        setDevicesSlice((prev) => ({
          items: append
            ? mergePaginatedItems(
                prev.items,
                res.items,
                (d) => d.deviceId,
                (a, b) => b.lastSeenAtMillis - a.lastSeenAtMillis
              )
            : res.items,
          loaded: true,
          loading: false,
          loadingMore: false,
          hasMore: res.hasMore,
          error: null,
          isQuotaError: false,
          cursor: res.cursor,
          loadedAtMillis: Date.now(),
        }));
      } catch (err) {
        if (activeScopeRef.current !== expectedScope) return;
        const msg = err instanceof Error ? err.message : 'Failed to load devices.';
        setDevicesSlice((prev) => ({
          ...prev,
          loading: false,
          loadingMore: false,
          error: msg,
          isQuotaError: isQuotaExceededError(err),
        }));
      }
    },
    [owner.tenantDairyId, owner.ownerUid, devicesSlice.cursor]
  );

  const loadSessions = useCallback(
    async (opts?: { append?: boolean }) => {
      const append = Boolean(opts?.append);
      const expectedScope = `${owner.tenantDairyId}:${owner.ownerUid}`;
      setSessionsSlice((prev) => ({
        ...prev,
        loading: !append,
        loadingMore: append,
        error: null,
        isQuotaError: false,
      }));
      try {
        const res = await fetchSessionsPage(owner.tenantDairyId, {
          cursor: append ? sessionsSlice.cursor : null,
        });
        if (activeScopeRef.current !== expectedScope) return;
        setSessionsSlice((prev) => ({
          items: append
            ? mergePaginatedItems(
                prev.items,
                res.items,
                (s) => s.sessionId,
                (a, b) => b.lastActiveAtMillis - a.lastActiveAtMillis
              )
            : res.items,
          loaded: true,
          loading: false,
          loadingMore: false,
          hasMore: res.hasMore,
          error: null,
          isQuotaError: false,
          cursor: res.cursor,
          loadedAtMillis: Date.now(),
        }));
      } catch (err) {
        if (activeScopeRef.current !== expectedScope) return;
        const msg = err instanceof Error ? err.message : 'Failed to load sessions.';
        setSessionsSlice((prev) => ({
          ...prev,
          loading: false,
          loadingMore: false,
          error: msg,
          isQuotaError: isQuotaExceededError(err),
        }));
      }
    },
    [owner.tenantDairyId, owner.ownerUid, sessionsSlice.cursor]
  );

  const loadCustomerPortalSummaries = useCallback(
    async (opts?: { append?: boolean }) => {
      const append = Boolean(opts?.append);
      const expectedScope = `${owner.tenantDairyId}:${owner.ownerUid}`;
      setPortalSlice((prev) => ({
        ...prev,
        loading: !append,
        loadingMore: append,
        error: null,
        isQuotaError: false,
      }));
      try {
        const res = await fetchCustomerPortalSummariesPage(
          owner.tenantDairyId,
          owner.ownerUid,
          { cursor: append ? portalSlice.cursor : null }
        );
        if (activeScopeRef.current !== expectedScope) return;
        setPortalSlice((prev) => ({
          items: append
            ? mergePaginatedItems(
                prev.items,
                res.items,
                (p) => p.customerUid,
                (a, b) => a.customerCode.localeCompare(b.customerCode)
              )
            : res.items,
          loaded: true,
          loading: false,
          loadingMore: false,
          hasMore: res.hasMore,
          error: null,
          isQuotaError: false,
          cursor: res.cursor,
          loadedAtMillis: Date.now(),
        }));
      } catch (err) {
        if (activeScopeRef.current !== expectedScope) return;
        const msg = err instanceof Error ? err.message : 'Failed to load customer portal links.';
        setPortalSlice((prev) => ({
          ...prev,
          loading: false,
          loadingMore: false,
          error: msg,
          isQuotaError: isQuotaExceededError(err),
        }));
      }
    },
    [owner.tenantDairyId, owner.ownerUid, portalSlice.cursor]
  );

  // Lazy-load auxiliary collections ONLY when the user navigates to the relevant page.
  useEffect(() => {
    if (nav === 'customers' && !portalSlice.loaded && !portalSlice.loading && !portalSlice.error) {
      void loadCustomerPortalSummaries();
    }
    if (nav === 'security') {
      if (!devicesSlice.loaded && !devicesSlice.loading && !devicesSlice.error) {
        void loadDevices();
      }
      if (!sessionsSlice.loaded && !sessionsSlice.loading && !sessionsSlice.error) {
        void loadSessions();
      }
    }
  }, [
    nav,
    portalSlice.loaded,
    portalSlice.loading,
    portalSlice.error,
    devicesSlice.loaded,
    devicesSlice.loading,
    devicesSlice.error,
    sessionsSlice.loaded,
    sessionsSlice.loading,
    sessionsSlice.error,
    loadCustomerPortalSummaries,
    loadDevices,
    loadSessions,
  ]);

  const mergedData: OwnerWorkspaceData = useMemo(
    () => ({
      ...data,
      auditHistory: auditSlice.items,
      recycleBin: recycleSlice.items,
      devices: devicesSlice.items,
      sessions: sessionsSlice.items,
      customerPortalSummaries: portalSlice.items,
    }),
    [data, auditSlice.items, recycleSlice.items, devicesSlice.items, sessionsSlice.items, portalSlice.items]
  );

  const ctx: TenantWriteContext = useMemo(
    () => ({
      tenantDairyId: owner.tenantDairyId,
      ownerUid: owner.ownerUid,
      actorName: `${owner.ownerName} (${owner.ownerCode} Web)`,
    }),
    [owner]
  );

  const completeness = useMemo(
    () =>
      evaluateFinancialCompleteness({
        totalCloudDocs: syncMeta.totalCloudDocs,
        hasMore: syncMeta.hasMore,
        truncated: syncMeta.truncated,
        quotaExceeded: syncMeta.quotaExceeded,
      }),
    [syncMeta]
  );

  const recycleBadge = recycleSlice.loaded
    ? recycleSlice.items.filter((r) => r.status === 'IN_BIN').length
    : undefined;
  const dairyDisplayName = mergedData.dairyProfile?.data.dairyName || owner.dairyName;

  const navItems: NavItem[] = [
    { id: 'dashboard', label: copy.navDashboard, icon: <LayoutDashboard className="h-4 w-4" /> },
    { id: 'collection', label: copy.navCollection, icon: <Droplets className="h-4 w-4" /> },
    { id: 'customers', label: copy.navCustomers, icon: <Users className="h-4 w-4" /> },
    { id: 'rates', label: copy.navRates, icon: <ClipboardList className="h-4 w-4" /> },
    { id: 'bills', label: copy.navBills, icon: <FileSpreadsheet className="h-4 w-4" /> },
    { id: 'advances', label: copy.navAdvances, icon: <Wallet className="h-4 w-4" /> },
    { id: 'feed', label: copy.navFeed, icon: <ShoppingBag className="h-4 w-4" /> },
    { id: 'finance', label: copy.navFinance, icon: <IndianRupee className="h-4 w-4" /> },
    { id: 'ledger', label: copy.navLedger, icon: <BookOpen className="h-4 w-4" /> },
    { id: 'reports', label: copy.navReports, icon: <BarChart3 className="h-4 w-4" /> },
    {
      id: 'operations',
      label: `${copy.navRecycleBin} / Audit`,
      icon: <Trash2 className="h-4 w-4" />,
      badge: recycleBadge,
    },
    { id: 'settings', label: copy.navSettings, icon: <Settings className="h-4 w-4" /> },
    { id: 'security', label: copy.navSecurity, icon: <Shield className="h-4 w-4" /> },
  ];

  return (
    <BrandShell
      lang={lang}
      onToggleLang={onToggleLang}
      theme={theme}
      onToggleTheme={onToggleTheme}
      roleLabel={`${copy.roleOwner} · ${owner.ownerCode}`}
      userName={owner.ownerName}
      userSubtitle={dairyDisplayName}
      navItems={navItems}
      activeNav={nav}
      onSelectNav={setNav}
      onLogout={handleManualLogout}
      logoutQueueInfo={{
        total: queueCounts.total,
        pending: queueCounts.pending,
        failed: queueCounts.failed,
        conflict: queueCounts.conflict,
        hasSensitivePii: queueCounts.hasSensitivePii,
        onExportAndClearAndLogout: handleExportAndClearAndLogout,
        onClearAndLogout: handleClearAndLogout,
      }}
      syncStatus={resolveOverallSyncStatus({
        conflictCount: queueCounts.conflict,
        failedCount: queueCounts.failed,
        pendingCount: queueCounts.pending,
        hasListenerError: Boolean(syncError),
        isOnline,
      })}
      helpline={helpline}
    >
      {syncError && (
        <div className="mb-4 p-3 rounded-xl bg-amber-50 border border-amber-300 text-amber-900 dark:bg-amber-950/40 dark:border-amber-800 dark:text-amber-100 text-xs flex flex-wrap items-center justify-between gap-2">
          <div>
            <strong>Cloud Sync Notice:</strong> {syncError}
          </div>
          <button
            type="button"
            onClick={handleRetrySyncConnection}
            className="inline-flex items-center gap-1 px-2.5 py-1 rounded-lg bg-amber-200/70 dark:bg-amber-900/60 font-semibold hover:bg-amber-200 cursor-pointer"
          >
            <RefreshCw className="h-3 w-3" />
            <span>Retry Sync</span>
          </button>
        </div>
      )}

      {!loading && !completeness.complete && (
        <div className="mb-4 p-3 rounded-xl bg-sky-50 border border-sky-300 text-sky-950 dark:bg-sky-950/40 dark:border-sky-800 dark:text-sky-100 text-xs flex flex-wrap items-center justify-between gap-2">
          <div className="flex items-start gap-2 min-w-0">
            <AlertTriangle className="h-4 w-4 text-sky-600 dark:text-sky-400 shrink-0 mt-0.5" />
            <span>
              <strong>Partial History Window:</strong> {completeness.warning}
            </span>
          </div>
          {syncMeta.hasMore && !syncMeta.truncated && (
            <div className="flex flex-wrap items-center gap-2 shrink-0">
              <button
                type="button"
                disabled={loadingMoreSync || loadingAllSync}
                onClick={handleLoadMoreSyncRecords}
                className="ds-btn-secondary py-1 px-2.5 text-xs"
              >
                {loadingMoreSync && <Loader2 className="h-3 w-3 animate-spin" />}
                <span>Load Older Page</span>
              </button>
              <button
                type="button"
                disabled={loadingMoreSync || loadingAllSync}
                onClick={handleLoadAllSyncRecords}
                className="ds-btn-primary py-1 px-2.5 text-xs"
              >
                {loadingAllSync && <Loader2 className="h-3 w-3 animate-spin" />}
                <span>Load Full History</span>
              </button>
            </div>
          )}
        </div>
      )}

      {loading ? (
        <div className="flex flex-col items-center justify-center py-24 gap-3 text-sm text-muted">
          <Loader2 className="h-6 w-6 animate-spin text-primary" />
          <span>
            {lang === 'mr'
              ? 'तुमचा डेअरी डेटा क्लाउडवरून सिंक होत आहे...'
              : 'Syncing your dairy workspace from Firestore...'}
          </span>
        </div>
      ) : (
        <>
          {nav === 'dashboard' && (
            <DashboardPage
              data={mergedData}
              lang={lang}
              dairyName={dairyDisplayName}
              onNavigate={setNav}
              completeness={completeness}
            />
          )}
          {nav === 'collection' && <CollectionPage data={mergedData} ctx={ctx} lang={lang} onToast={onToast} />}
          {nav === 'customers' && (
            <CustomersPage
              data={mergedData}
              ctx={ctx}
              lang={lang}
              onToast={onToast}
              portalLoading={portalSlice.loading || portalSlice.loadingMore}
              portalHasMore={portalSlice.hasMore}
              portalError={portalSlice.error}
              onRefreshPortalLinks={() => void loadCustomerPortalSummaries({ append: false })}
              onLoadMorePortalLinks={() => void loadCustomerPortalSummaries({ append: true })}
            />
          )}
          {nav === 'rates' && <RateChartsPage data={mergedData} ctx={ctx} lang={lang} onToast={onToast} />}
          {nav === 'advances' && <AdvancesPage data={mergedData} ctx={ctx} lang={lang} onToast={onToast} />}
          {nav === 'bills' && (
            <BillsPage data={mergedData} ctx={ctx} lang={lang} dairyName={dairyDisplayName} onToast={onToast} />
          )}
          {nav === 'feed' && <AnimalFeedPage data={mergedData} ctx={ctx} lang={lang} onToast={onToast} />}
          {nav === 'finance' && <MilkSalesFinancePage data={mergedData} ctx={ctx} lang={lang} onToast={onToast} />}
          {nav === 'ledger' && <LedgerPage data={mergedData} ctx={ctx} lang={lang} onToast={onToast} />}
          {nav === 'reports' && (
            <ReportsPage
              data={mergedData}
              lang={lang}
              dairyName={dairyDisplayName}
              completeness={completeness}
              syncError={syncError}
              onLoadAllHistory={
                syncMeta.hasMore && !syncMeta.truncated ? handleLoadAllSyncRecords : undefined
              }
              loadingHistory={loadingAllSync || loadingMoreSync}
            />
          )}
          {nav === 'operations' && (
            <OperationsPage
              data={mergedData}
              ctx={ctx}
              lang={lang}
              onToast={onToast}
              recycleState={recycleSlice}
              auditState={auditSlice}
              auditWindow={auditWindow}
              onLoadRecycle={(append) => void loadRecycleBin({ append })}
              onLoadAudit={(opts) => void loadAuditHistory(opts)}
              onRecycleItemRestored={(recycleUuid) =>
                setRecycleSlice((prev) => ({
                  ...prev,
                  items: prev.items.map((r) =>
                    r.recycleUuid === recycleUuid
                      ? { ...r, status: 'RESTORED', restoredAtMillis: Date.now() }
                      : r
                  ),
                }))
              }
            />
          )}
          {nav === 'settings' && (
            <SettingsSecuritySyncPage
              mode="settings"
              data={mergedData}
              owner={owner}
              currentSessionId={currentSessionId}
              ctx={ctx}
              lastSyncedAt={syncMeta.lastSyncedAt}
              totalCloudDocs={syncMeta.totalCloudDocs}
              hasMoreSyncDocs={syncMeta.hasMore}
              syncTruncated={syncMeta.truncated}
              hasListenerError={Boolean(syncError)}
              lang={lang}
              onToast={onToast}
            />
          )}
          {nav === 'security' && (
            <SettingsSecuritySyncPage
              mode="security"
              data={mergedData}
              owner={owner}
              currentSessionId={currentSessionId}
              ctx={ctx}
              lastSyncedAt={syncMeta.lastSyncedAt}
              totalCloudDocs={syncMeta.totalCloudDocs}
              hasMoreSyncDocs={syncMeta.hasMore}
              syncTruncated={syncMeta.truncated}
              hasListenerError={Boolean(syncError)}
              devicesState={devicesSlice}
              sessionsState={sessionsSlice}
              onLoadDevices={(append) => void loadDevices({ append })}
              onLoadSessions={(append) => void loadSessions({ append })}
              onSessionRevoked={(sessionId) =>
                setSessionsSlice((prev) => ({
                  ...prev,
                  items: prev.items.map((s) =>
                    s.sessionId === sessionId
                      ? { ...s, isRevoked: true, revokedAtMillis: Date.now() }
                      : s
                  ),
                }))
              }
              lang={lang}
              onToast={onToast}
            />
          )}
        </>
      )}
    </BrandShell>
  );
}

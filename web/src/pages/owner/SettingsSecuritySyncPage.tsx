import React, { useEffect, useState } from 'react';
import {
  AlertTriangle,
  Cloud,
  Loader2,
  MonitorSmartphone,
  RefreshCw,
  Save,
  Shield,
  Trash2,
  Wifi,
  WifiOff,
} from 'lucide-react';
import type {
  AppLanguage,
  CloudDevice,
  CloudOwnerProfile,
  CloudSession,
  DairyProfile,
  OwnerWorkspaceData,
} from '../../types';
import { newUuid } from '../../lib/crypto';
import { formatShortDateTime } from '../../lib/format';
import type { QueuedSyncItem } from '../../lib/offlineSyncQueue';
import type { PaginatedSliceState } from '../../lib/quotaPolicy';
import { resolveOverallSyncStatus } from '../../lib/syncHealth';
import { getFirebaseRuntimeMode, isFirebaseStorageEnabled } from '../../lib/firebase';
import { Badge, ConfirmDialog, type ToastMessage } from '../../components/UiKit';
import { revokeOwnerSession } from '../../services/authService';
import {
  commitSyncPlanAtomic,
  dismissQueuedSyncItem,
  listQueuedSyncItems,
  retryAllQueuedSyncItems,
  retryQueuedSyncItem,
  subscribeOfflineSyncQueueChanges,
  type TenantWriteContext,
} from '../../services/syncService';

interface SettingsSecuritySyncPageProps {
  mode: 'settings' | 'security';
  data: OwnerWorkspaceData;
  owner: CloudOwnerProfile;
  currentSessionId?: string;
  ctx: TenantWriteContext;
  lastSyncedAt: number;
  totalCloudDocs: number;
  hasMoreSyncDocs?: boolean;
  syncTruncated?: boolean;
  hasListenerError?: boolean;
  devicesState?: PaginatedSliceState<CloudDevice>;
  sessionsState?: PaginatedSliceState<CloudSession>;
  onLoadDevices?: (append: boolean) => void;
  onLoadSessions?: (append: boolean) => void;
  onSessionRevoked?: (sessionId: string) => void;
  lang: AppLanguage;
  onToast: (toast: Omit<ToastMessage, 'id'>) => void;
}

export function SettingsSecuritySyncPage({
  mode,
  data,
  owner,
  currentSessionId,
  ctx,
  lastSyncedAt,
  totalCloudDocs,
  hasMoreSyncDocs,
  syncTruncated,
  hasListenerError,
  devicesState,
  sessionsState,
  onLoadDevices,
  onLoadSessions,
  onSessionRevoked,
  lang,
  onToast,
}: SettingsSecuritySyncPageProps) {
  const existingProfile = data.dairyProfile?.data;
  const [profileForm, setProfileForm] = useState({
    dairyName: existingProfile?.dairyName || owner.dairyName,
    ownerName: existingProfile?.ownerName || owner.ownerName,
    mobileNumber: existingProfile?.mobileNumber || owner.mobileNumber,
    village: existingProfile?.village || owner.village,
    taluka: existingProfile?.taluka || owner.taluka,
    district: existingProfile?.district || owner.district,
    state: existingProfile?.state || owner.state,
    address: existingProfile?.address || owner.fullAddress,
  });
  const [saving, setSaving] = useState(false);
  const [queuedItems, setQueuedItems] = useState<QueuedSyncItem[]>(() =>
    listQueuedSyncItems(owner.tenantDairyId, owner.ownerUid)
  );
  const [isOnline, setIsOnline] = useState<boolean>(() =>
    typeof navigator === 'undefined' ? true : navigator.onLine !== false
  );
  const [retryingId, setRetryingId] = useState<string | null>(null);
  const [retryingAll, setRetryingAll] = useState(false);
  const [dismissTarget, setDismissTarget] = useState<QueuedSyncItem | null>(null);
  const [revokeTarget, setRevokeTarget] = useState<CloudSession | null>(null);
  const [revokingSessionId, setRevokingSessionId] = useState<string | null>(null);

  useEffect(() => {
    const refresh = () => setQueuedItems(listQueuedSyncItems(owner.tenantDairyId, owner.ownerUid));
    const syncOnline = () => setIsOnline(navigator.onLine !== false);
    refresh();
    window.addEventListener('online', syncOnline);
    window.addEventListener('offline', syncOnline);
    const unsub = subscribeOfflineSyncQueueChanges(refresh);
    return () => {
      window.removeEventListener('online', syncOnline);
      window.removeEventListener('offline', syncOnline);
      unsub();
    };
  }, [owner.tenantDairyId, owner.ownerUid]);

  const handleSaveProfile = async (e: React.FormEvent) => {
    e.preventDefault();
    setSaving(true);
    try {
      const existing = data.dairyProfile;
      const syncUuid = existing ? existing.meta.syncUuid : newUuid('DPROF');
      const nextVer = existing ? existing.meta.recordVersion + 1 : 1;
      const payload: DairyProfile = {
        dairyId: existing?.data.dairyId || 1,
        dairyName: profileForm.dairyName.trim(),
        dairyCode: owner.dairyCode || owner.ownerCode,
        ownerName: profileForm.ownerName.trim(),
        mobileNumber: profileForm.mobileNumber.trim(),
        address: profileForm.address.trim(),
        village: profileForm.village.trim(),
        taluka: profileForm.taluka.trim(),
        district: profileForm.district.trim(),
        state: profileForm.state.trim(),
        recordVersion: nextVer,
        syncUuid,
        updatedAt: Date.now(),
      };
      const previousSnapshot = existing
        ? {
            dairyName: existing.data.dairyName,
            ownerName: existing.data.ownerName,
            mobileNumber: existing.data.mobileNumber,
            village: existing.data.village,
            taluka: existing.data.taluka,
            district: existing.data.district,
            state: existing.data.state,
            address: existing.data.address,
          }
        : null;
      const nextSnapshot = {
        dairyName: payload.dairyName,
        ownerName: payload.ownerName,
        mobileNumber: payload.mobileNumber,
        village: payload.village,
        taluka: payload.taluka,
        district: payload.district,
        state: payload.state,
        address: payload.address,
      };
      const changedFields = previousSnapshot
        ? (Object.keys(nextSnapshot) as Array<keyof typeof nextSnapshot>).filter(
            (key) => previousSnapshot[key] !== nextSnapshot[key]
          )
        : (Object.keys(nextSnapshot) as Array<keyof typeof nextSnapshot>);
      await commitSyncPlanAtomic(
        ctx,
        [
          {
            entityType: 'DAIRY_PROFILE',
            localRecordId: payload.dairyId,
            syncUuid,
            operationType: existing ? 'UPDATE' : 'CREATE',
            payload: payload as unknown as Record<string, unknown>,
            recordVersion: nextVer,
            deleted: false,
            financialProtected: false,
            existingMeta: existing?.meta,
          },
        ],
        {
          moduleName: 'DAIRY_PROFILE',
          recordId: String(payload.dairyId),
          actionType: existing ? 'UPDATE' : 'CREATE',
          diffSummary: existing
            ? changedFields.length > 0
              ? `Updated dairy profile fields: ${changedFields.join(', ')}`
              : 'Saved dairy profile (no field changes)'
            : `Created dairy profile for ${payload.dairyName || payload.dairyCode}`,
          previousValue: previousSnapshot ? JSON.stringify(previousSnapshot) : null,
          newValue: JSON.stringify(nextSnapshot),
        }
      );
      onToast({ kind: 'success', text: 'Dairy profile saved & synced.' });
    } catch (err) {
      onToast({ kind: 'error', text: err instanceof Error ? err.message : 'Failed to save profile.' });
    } finally {
      setSaving(false);
    }
  };

  const handleConfirmRevoke = async () => {
    if (!revokeTarget) return;
    const sessionId = revokeTarget.sessionId;
    setRevokingSessionId(sessionId);
    try {
      await revokeOwnerSession(owner.tenantDairyId, sessionId, 'Revoked from Owner Web Portal');
      onSessionRevoked?.(sessionId);
      setRevokeTarget(null);
      onToast({ kind: 'success', text: 'Session revoked.' });
    } catch (err) {
      onToast({ kind: 'error', text: err instanceof Error ? err.message : 'Revoke failed.' });
    } finally {
      setRevokingSessionId(null);
    }
  };

  const handleRetryOne = async (queueId: string) => {
    setRetryingId(queueId);
    try {
      const res = await retryQueuedSyncItem(ctx, queueId);
      onToast({
        kind: res.outcome === 'SYNCED' ? 'success' : res.outcome === 'CONFLICT' ? 'error' : 'info',
        text: res.message,
      });
    } finally {
      setRetryingId(null);
    }
  };

  const handleRetryAll = async () => {
    setRetryingAll(true);
    try {
      const summary = await retryAllQueuedSyncItems(ctx);
      onToast({
        kind: summary.quotaExceeded || summary.conflicts > 0 || summary.failed > 0 ? 'error' : 'success',
        text: summary.quotaExceeded
          ? `Retry paused due to Spark quota limit: ${summary.synced} synced, ${summary.pending} pending, ${summary.failed} failed, ${summary.conflicts} conflict(s).`
          : `Retry complete: ${summary.synced} synced, ${summary.pending} pending, ${summary.failed} failed, ${summary.conflicts} conflict(s).`,
      });
    } finally {
      setRetryingAll(false);
    }
  };

  const handleConfirmDismiss = () => {
    if (!dismissTarget) return;
    dismissQueuedSyncItem(owner.tenantDairyId, dismissTarget.queueId, owner.ownerUid);
    setDismissTarget(null);
    onToast({ kind: 'info', text: 'Queued item dismissed after review.' });
  };

  if (mode === 'settings') {
    const pendingCount = queuedItems.filter((i) => i.status === 'PENDING').length;
    const failedCount = queuedItems.filter((i) => i.status === 'FAILED').length;
    const conflictCount = queuedItems.filter((i) => i.status === 'CONFLICT').length;
    const overall = resolveOverallSyncStatus({
      conflictCount,
      failedCount,
      pendingCount,
      hasListenerError: Boolean(hasListenerError),
      isOnline,
    });
    const retryableCount = pendingCount + failedCount;
    return (
      <div className="space-y-5 max-w-3xl">
        <form onSubmit={handleSaveProfile} className="ds-card p-6 space-y-4">
          <div>
            <h2 className="text-lg font-bold">{lang === 'mr' ? 'डेअरी प्रोफाइल' : 'Dairy Profile'}</h2>
            <p className="text-xs text-muted">Changes sync directly to Android via <code className="font-mono">DAIRY_PROFILE</code>.</p>
          </div>
          <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
            <div>
              <label className="block text-xs font-semibold mb-1">Dairy Name</label>
              <input required value={profileForm.dairyName} onChange={(e) => setProfileForm({ ...profileForm, dairyName: e.target.value })} className="ds-input" />
            </div>
            <div>
              <label className="block text-xs font-semibold mb-1">Owner Name</label>
              <input required value={profileForm.ownerName} onChange={(e) => setProfileForm({ ...profileForm, ownerName: e.target.value })} className="ds-input" />
            </div>
            <div>
              <label className="block text-xs font-semibold mb-1">Mobile Number</label>
              <input required value={profileForm.mobileNumber} onChange={(e) => setProfileForm({ ...profileForm, mobileNumber: e.target.value })} className="ds-input font-mono" />
            </div>
            <div>
              <label className="block text-xs font-semibold mb-1">Village</label>
              <input value={profileForm.village} onChange={(e) => setProfileForm({ ...profileForm, village: e.target.value })} className="ds-input" />
            </div>
            <div>
              <label className="block text-xs font-semibold mb-1">Taluka</label>
              <input value={profileForm.taluka} onChange={(e) => setProfileForm({ ...profileForm, taluka: e.target.value })} className="ds-input" />
            </div>
            <div>
              <label className="block text-xs font-semibold mb-1">District</label>
              <input value={profileForm.district} onChange={(e) => setProfileForm({ ...profileForm, district: e.target.value })} className="ds-input" />
            </div>
            <div className="sm:col-span-2">
              <label className="block text-xs font-semibold mb-1">Full Address</label>
              <input value={profileForm.address} onChange={(e) => setProfileForm({ ...profileForm, address: e.target.value })} className="ds-input" />
            </div>
          </div>
          <div className="flex justify-end">
            <button type="submit" disabled={saving} className="ds-btn-primary">
              {saving ? <Loader2 className="h-4 w-4 animate-spin" /> : <Save className="h-4 w-4" />}
              <span>Save Profile</span>
            </button>
          </div>
        </form>

        <div className="ds-card p-6 space-y-3">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <div className="flex items-center gap-2">
              <Cloud className="h-5 w-5 text-primary" />
              <h3 className="text-base font-bold">Cloud Sync Snapshot</h3>
            </div>
            <div className="flex flex-wrap items-center gap-2">
              <Badge tone="info">Env: {getFirebaseRuntimeMode().toUpperCase()}</Badge>
              <Badge tone={isFirebaseStorageEnabled() ? 'success' : 'warning'}>
                {isFirebaseStorageEnabled() ? 'Storage: Enabled' : 'Storage: Disabled (Spark)'}
              </Badge>
            </div>
          </div>
          <p className="text-xs text-muted">
            Tenant Dairy ID: <code className="font-mono">{owner.tenantDairyId}</code> · Last sync event:{' '}
            {formatShortDateTime(lastSyncedAt)} · Loaded synced documents: <strong>{totalCloudDocs}</strong>
            {(hasMoreSyncDocs || syncTruncated) && ' (more older records exist on server)'}
          </p>
          <div className="grid grid-cols-2 sm:grid-cols-4 gap-3 text-xs pt-2">
            <div className="p-3 rounded-xl bg-slate-50 dark:bg-slate-800">Producers: <strong>{data.customers.filter((x) => !x.meta.deleted).length}</strong></div>
            <div className="p-3 rounded-xl bg-slate-50 dark:bg-slate-800">Collections: <strong>{data.collections.filter((x) => !x.meta.deleted).length}</strong></div>
            <div className="p-3 rounded-xl bg-slate-50 dark:bg-slate-800">Rate Charts: <strong>{data.rateCharts.filter((x) => !x.meta.deleted).length}</strong></div>
            <div className="p-3 rounded-xl bg-slate-50 dark:bg-slate-800">Bills / Slips: <strong>{data.salarySlips.filter((x) => !x.meta.deleted).length}</strong></div>
            <div className="p-3 rounded-xl bg-slate-50 dark:bg-slate-800">Advances: <strong>{data.advances.filter((x) => !x.meta.deleted).length}</strong></div>
            <div className="p-3 rounded-xl bg-slate-50 dark:bg-slate-800">Feed Products: <strong>{data.feedProducts.filter((x) => !x.meta.deleted).length}</strong></div>
            <div className="p-3 rounded-xl bg-slate-50 dark:bg-slate-800">Feed Orders: <strong>{data.feedOrders.filter((x) => !x.meta.deleted).length}</strong></div>
            <div className="p-3 rounded-xl bg-slate-50 dark:bg-slate-800">Expenses/Income: <strong>{data.expenses.length + data.incomes.length}</strong></div>
          </div>
          <p className="text-[11px] text-muted pt-1">
            Note: Data saved on an Android device appears here once that Android device is signed in to Cloud Auth and pushes its sync queue.
          </p>
        </div>

        <div className="ds-card p-6 space-y-4">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <div className="flex items-center gap-2">
              <AlertTriangle className="h-5 w-5 text-primary" />
              <h3 className="text-base font-bold">Sync Status &amp; Retry Queue</h3>
            </div>
            <div className="flex flex-wrap items-center gap-2">
              <Badge tone={isOnline ? 'success' : 'warning'}>
                <span className="inline-flex items-center gap-1">
                  {isOnline ? <Wifi className="h-3 w-3" /> : <WifiOff className="h-3 w-3" />}
                  {isOnline ? 'Online' : 'Offline'}
                </span>
              </Badge>
              <Badge
                tone={
                  overall.status === 'SYNCED'
                    ? 'success'
                    : overall.status === 'PENDING'
                      ? 'info'
                      : overall.status === 'CONFLICT'
                        ? 'danger'
                        : 'warning'
                }
              >
                {overall.label}
              </Badge>
            </div>
          </div>

          <div className="grid grid-cols-2 sm:grid-cols-4 gap-3 text-xs">
            <div className="p-3 rounded-xl bg-slate-50 dark:bg-slate-800">
              Pending: <strong>{pendingCount}</strong>
            </div>
            <div className="p-3 rounded-xl bg-slate-50 dark:bg-slate-800">
              Failed: <strong>{failedCount}</strong>
            </div>
            <div className="p-3 rounded-xl bg-slate-50 dark:bg-slate-800">
              Conflicts: <strong>{conflictCount}</strong>
            </div>
            <div className="p-3 rounded-xl bg-slate-50 dark:bg-slate-800">
              Queued Total: <strong>{queuedItems.length}</strong>
            </div>
          </div>

          {retryableCount > 0 && (
            <div className="flex justify-end">
              <button
                type="button"
                disabled={retryingAll || !isOnline}
                onClick={handleRetryAll}
                className="ds-btn-primary py-2 px-3 text-xs"
              >
                {retryingAll ? <Loader2 className="h-3.5 w-3.5 animate-spin" /> : <RefreshCw className="h-3.5 w-3.5" />}
                <span>Retry All Retryable ({retryableCount})</span>
              </button>
            </div>
          )}

          {queuedItems.length === 0 ? (
            <p className="text-xs text-muted">
              No pending, failed, or conflicting sync operations in this browser queue.
            </p>
          ) : (
            <div className="space-y-2.5">
              {queuedItems.map((item) => (
                <div
                  key={item.queueId}
                  className="p-3 rounded-xl border border-slate-200 dark:border-slate-700 space-y-2"
                >
                  <div className="flex flex-wrap items-start justify-between gap-2">
                    <div className="min-w-0">
                      <p className="text-sm font-semibold break-words">{item.summary}</p>
                      <p className="text-[11px] text-muted">
                        Entities: {item.entityTypes.join(', ')} · Attempts: {item.attempts} · Updated:{' '}
                        {formatShortDateTime(item.updatedAtMillis)}
                      </p>
                    </div>
                    <Badge
                      tone={
                        item.status === 'CONFLICT'
                          ? 'danger'
                          : item.status === 'FAILED'
                            ? 'warning'
                            : 'info'
                      }
                    >
                      {item.status}
                    </Badge>
                  </div>
                  <p className="text-xs text-red-700 dark:text-red-300 bg-red-50/70 dark:bg-red-950/30 p-2 rounded-lg break-words">
                    {item.lastError}
                  </p>
                  {item.status === 'CONFLICT' && (
                    <p className="text-[11px] text-muted">
                      Conflict items are never auto-retried or overwritten. Verify the latest server record before dismissing.
                    </p>
                  )}
                  <div className="flex flex-wrap justify-end gap-2">
                    <button
                      type="button"
                      disabled={item.status === 'CONFLICT' || retryingId === item.queueId || !isOnline}
                      onClick={() => handleRetryOne(item.queueId)}
                      className="ds-btn-secondary py-1.5 px-3 text-xs disabled:opacity-50"
                    >
                      {retryingId === item.queueId ? (
                        <Loader2 className="h-3.5 w-3.5 animate-spin" />
                      ) : (
                        <RefreshCw className="h-3.5 w-3.5" />
                      )}
                      <span>Retry</span>
                    </button>
                    <button
                      type="button"
                      onClick={() => setDismissTarget(item)}
                      className="inline-flex items-center gap-1 px-3 py-1.5 rounded-lg border border-red-200 dark:border-red-800 text-red-600 dark:text-red-400 hover:bg-red-50 dark:hover:bg-red-950/40 text-xs font-semibold cursor-pointer"
                    >
                      <Trash2 className="h-3.5 w-3.5" />
                      <span>Dismiss (after review)</span>
                    </button>
                  </div>
                </div>
              ))}
            </div>
          )}
        </div>

        <ConfirmDialog
          open={Boolean(dismissTarget)}
          title="Dismiss Queued Sync Operation?"
          message={
            dismissTarget?.status === 'CONFLICT'
              ? 'This item conflicted with a newer server version. Dismiss only after verifying the server record contains the intended data.'
              : 'Dismissing removes this unsynced operation from the browser retry queue.'
          }
          confirmLabel="Dismiss"
          cancelLabel="Cancel"
          danger
          onCancel={() => setDismissTarget(null)}
          onConfirm={handleConfirmDismiss}
        />
      </div>
    );
  }

  const deviceItems = devicesState ? devicesState.items : data.devices;
  const sessionItems = sessionsState ? sessionsState.items : data.sessions;

  return (
    <div className="space-y-5">
      <div className="ds-card p-5 space-y-3">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div className="flex items-center gap-2">
            <MonitorSmartphone className="h-5 w-5 text-primary" />
            <h2 className="text-base font-bold">
              Registered Devices ({deviceItems.length}
              {devicesState?.hasMore ? '+' : ''})
            </h2>
          </div>
          {onLoadDevices && (
            <button
              type="button"
              disabled={devicesState?.loading || devicesState?.loadingMore}
              onClick={() => onLoadDevices(false)}
              className="ds-btn-secondary py-1.5 px-3 text-xs"
            >
              {devicesState?.loading ? (
                <Loader2 className="h-3.5 w-3.5 animate-spin" />
              ) : (
                <RefreshCw className="h-3.5 w-3.5" />
              )}
              <span>Refresh</span>
            </button>
          )}
        </div>
        {devicesState?.error && (
          <div className="p-2.5 rounded-lg bg-amber-50 border border-amber-300 text-amber-900 dark:bg-amber-950/40 dark:border-amber-800 dark:text-amber-100 text-xs">
            {devicesState.error}
          </div>
        )}
        {devicesState?.loading && deviceItems.length === 0 ? (
          <div className="flex items-center gap-2 py-6 justify-center text-xs text-muted">
            <Loader2 className="h-4 w-4 animate-spin" /> Loading registered devices...
          </div>
        ) : deviceItems.length === 0 ? (
          <p className="text-xs text-muted">No devices loaded yet.</p>
        ) : (
          <div className="space-y-2">
            {deviceItems.map((d) => (
              <div key={d.deviceId} className="p-3 rounded-xl border border-slate-200 dark:border-slate-700 flex flex-wrap items-center justify-between gap-2">
                <div>
                  <p className="text-sm font-semibold">{d.deviceName}</p>
                  <p className="text-xs text-muted">{d.deviceModel} · {d.osVersion} · Logins: {d.loginCount}</p>
                </div>
                <p className="text-xs text-muted">Last seen: {formatShortDateTime(d.lastSeenAtMillis)}</p>
              </div>
            ))}
          </div>
        )}
        {devicesState?.hasMore && onLoadDevices && (
          <div className="pt-2 flex justify-end">
            <button
              type="button"
              disabled={devicesState.loadingMore}
              onClick={() => onLoadDevices(true)}
              className="ds-btn-secondary py-1.5 px-3 text-xs"
            >
              {devicesState.loadingMore && <Loader2 className="h-3 w-3 animate-spin" />}
              <span>Load More Devices</span>
            </button>
          </div>
        )}
      </div>

      <div className="ds-card p-5 space-y-3">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div className="flex items-center gap-2">
            <Shield className="h-5 w-5 text-primary" />
            <h2 className="text-base font-bold">
              Active &amp; Historical Sessions ({sessionItems.length}
              {sessionsState?.hasMore ? '+' : ''})
            </h2>
          </div>
          {onLoadSessions && (
            <button
              type="button"
              disabled={sessionsState?.loading || sessionsState?.loadingMore}
              onClick={() => onLoadSessions(false)}
              className="ds-btn-secondary py-1.5 px-3 text-xs"
            >
              {sessionsState?.loading ? (
                <Loader2 className="h-3.5 w-3.5 animate-spin" />
              ) : (
                <RefreshCw className="h-3.5 w-3.5" />
              )}
              <span>Refresh</span>
            </button>
          )}
        </div>
        {sessionsState?.error && (
          <div className="p-2.5 rounded-lg bg-amber-50 border border-amber-300 text-amber-900 dark:bg-amber-950/40 dark:border-amber-800 dark:text-amber-100 text-xs">
            {sessionsState.error}
          </div>
        )}
        {sessionsState?.loading && sessionItems.length === 0 ? (
          <div className="flex items-center gap-2 py-6 justify-center text-xs text-muted">
            <Loader2 className="h-4 w-4 animate-spin" /> Loading sessions...
          </div>
        ) : sessionItems.length === 0 ? (
          <p className="text-xs text-muted">No sessions loaded yet.</p>
        ) : (
          <div className="space-y-2">
            {sessionItems.map((s) => (
              <div key={s.sessionId} className="p-3 rounded-xl border border-slate-200 dark:border-slate-700 flex flex-wrap items-center justify-between gap-2">
                <div className="min-w-0">
                  <p className="text-sm font-semibold">
                    {s.deviceName} {s.sessionId === currentSessionId && <Badge tone="info">This Browser</Badge>}
                  </p>
                  <p className="text-xs font-mono text-muted truncate">{s.sessionId}</p>
                  <p className="text-xs text-muted">Last active: {formatShortDateTime(s.lastActiveAtMillis)}</p>
                </div>
                <div className="flex items-center gap-2">
                  <Badge tone={s.isRevoked ? 'danger' : 'success'}>{s.isRevoked ? 'REVOKED' : 'ACTIVE'}</Badge>
                  {!s.isRevoked && (
                    <button
                      type="button"
                      disabled={revokingSessionId === s.sessionId}
                      onClick={() => setRevokeTarget(s)}
                      className="px-2.5 py-1.5 rounded-lg text-xs font-semibold bg-red-600 text-white hover:bg-red-700 disabled:opacity-50 cursor-pointer"
                    >
                      {revokingSessionId === s.sessionId ? 'Revoking...' : 'Revoke'}
                    </button>
                  )}
                </div>
              </div>
            ))}
          </div>
        )}
        {sessionsState?.hasMore && onLoadSessions && (
          <div className="pt-2 flex justify-end">
            <button
              type="button"
              disabled={sessionsState.loadingMore}
              onClick={() => onLoadSessions(true)}
              className="ds-btn-secondary py-1.5 px-3 text-xs"
            >
              {sessionsState.loadingMore && <Loader2 className="h-3 w-3 animate-spin" />}
              <span>Load More Sessions</span>
            </button>
          </div>
        )}
      </div>

      <ConfirmDialog
        open={Boolean(revokeTarget)}
        title="Revoke Active Session?"
        message={
          revokeTarget?.sessionId === currentSessionId
            ? `Revoking "${revokeTarget?.deviceName || 'this browser'}" will sign out this current browser session immediately.`
            : `Revoke access for "${revokeTarget?.deviceName || 'device'}"? That device will need to sign in again.`
        }
        confirmLabel="Revoke Session"
        cancelLabel="Cancel"
        danger
        onCancel={() => setRevokeTarget(null)}
        onConfirm={handleConfirmRevoke}
      />
    </div>
  );
}

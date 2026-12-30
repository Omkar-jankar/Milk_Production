import React, { useCallback, useEffect, useMemo, useState } from 'react';
import {
  Ban,
  CheckCircle2,
  KeyRound,
  LayoutDashboard,
  Loader2,
  MonitorSmartphone,
  Phone,
  Plus,
  RefreshCw,
  Search,
  ShieldCheck,
  Store,
  Trash2,
  Users,
} from 'lucide-react';
import type {
  AccountStatus,
  AdminIdentity,
  AppLanguage,
  CloudDevice,
  CloudOwnerProfile,
  CloudSession,
  ThemeMode,
} from '../types';
import { BrandShell, type NavItem } from '../components/BrandShell';
import { Badge, EmptyState, Modal, StatCard, type ToastMessage } from '../components/UiKit';
import { formatShortDateTime } from '../lib/format';
import { OwnerRegistrationPartialFailureError } from '../lib/authPolicy';
import type { DocumentData, QueryDocumentSnapshot } from 'firebase/firestore';
import { mergePaginatedItems } from '../lib/quotaPolicy';
import {
  deleteHelplineByAdmin,
  listOwnersByAdminPage,
  listTenantDevicesAndSessionsPage,
  recordAdminPasswordResetNotice,
  registerOwnerByAdmin,
  revokeOwnerSession,
  saveHelplineByAdmin,
  updateOwnerStatusByAdmin,
} from '../services/authService';

interface AdminPortalProps {
  admin: AdminIdentity;
  lang: AppLanguage;
  onToggleLang: () => void;
  theme: ThemeMode;
  onToggleTheme: () => void;
  helpline: string | null;
  onHelplineUpdated: (next: string | null) => void;
  onLogout: () => void;
  onToast: (toast: Omit<ToastMessage, 'id'>) => void;
}

const EMPTY_OWNER_FORM = {
  ownerCode: '',
  ownerName: '',
  mobileNumber: '',
  dairyName: '',
  dairyContactNumber: '',
  village: '',
  taluka: '',
  district: '',
  state: 'Maharashtra',
  fullAddress: '',
  email: '',
  planType: 'FREE',
  validTill: '',
  initialPassword: '',
};

export function AdminPortal({
  admin,
  lang,
  onToggleLang,
  theme,
  onToggleTheme,
  helpline,
  onHelplineUpdated,
  onLogout,
  onToast,
}: AdminPortalProps) {
  const [nav, setNav] = useState<'overview' | 'owners' | 'helpline'>('overview');
  const [owners, setOwners] = useState<CloudOwnerProfile[]>([]);
  const [ownersHasMore, setOwnersHasMore] = useState(false);
  const [ownersCursor, setOwnersCursor] = useState<QueryDocumentSnapshot<DocumentData> | null>(null);
  const [loadingMoreOwners, setLoadingMoreOwners] = useState(false);
  const [loading, setLoading] = useState(true);
  const [search, setSearch] = useState('');
  const [statusFilter, setStatusFilter] = useState<'ALL' | AccountStatus>('ALL');
  const [createOpen, setCreateOpen] = useState(false);
  const [creating, setCreating] = useState(false);
  const [createError, setCreateError] = useState<string | null>(null);
  const [form, setForm] = useState(EMPTY_OWNER_FORM);

  const [sessionOwner, setSessionOwner] = useState<CloudOwnerProfile | null>(null);
  const [devices, setDevices] = useState<CloudDevice[]>([]);
  const [devicesHasMore, setDevicesHasMore] = useState(false);
  const [devicesCursor, setDevicesCursor] = useState<QueryDocumentSnapshot<DocumentData> | null>(null);
  const [loadingMoreDevices, setLoadingMoreDevices] = useState(false);
  const [sessions, setSessions] = useState<CloudSession[]>([]);
  const [sessionsHasMore, setSessionsHasMore] = useState(false);
  const [sessionsCursor, setSessionsCursor] = useState<QueryDocumentSnapshot<DocumentData> | null>(null);
  const [loadingMoreSessions, setLoadingMoreSessions] = useState(false);
  const [loadingSessions, setLoadingSessions] = useState(false);

  const [helplineInput, setHelplineInput] = useState(helpline || '');
  const [savingHelpline, setSavingHelpline] = useState(false);

  const loadOwners = useCallback(async () => {
    setLoading(true);
    try {
      const res = await listOwnersByAdminPage();
      setOwners(res.items);
      setOwnersHasMore(res.hasMore);
      setOwnersCursor(res.cursor);
    } catch (err) {
      onToast({
        kind: 'error',
        text: err instanceof Error ? err.message : 'Failed to load owners directory.',
      });
    } finally {
      setLoading(false);
    }
  }, [onToast]);

  const loadMoreOwners = useCallback(async () => {
    if (!ownersHasMore || !ownersCursor || loadingMoreOwners) return;
    setLoadingMoreOwners(true);
    try {
      const res = await listOwnersByAdminPage({ cursor: ownersCursor });
      setOwners((prev) =>
        mergePaginatedItems(
          prev,
          res.items,
          (o) => o.ownerUid,
          (a, b) => b.registrationDate.localeCompare(a.registrationDate)
        )
      );
      setOwnersHasMore(res.hasMore);
      setOwnersCursor(res.cursor);
    } catch (err) {
      onToast({
        kind: 'error',
        text: err instanceof Error ? err.message : 'Failed to load more owners.',
      });
    } finally {
      setLoadingMoreOwners(false);
    }
  }, [ownersHasMore, ownersCursor, loadingMoreOwners, onToast]);

  useEffect(() => {
    void loadOwners();
  }, [loadOwners]);

  useEffect(() => {
    setHelplineInput(helpline || '');
  }, [helpline]);

  const counts = useMemo(() => {
    const active = owners.filter((o) => o.status === 'ACTIVE').length;
    const suspended = owners.filter((o) => o.status === 'SUSPENDED').length;
    const inactive = owners.filter((o) => o.status === 'INACTIVE').length;
    return { total: owners.length, active, suspended, inactive };
  }, [owners]);

  const filteredOwners = useMemo(() => {
    const q = search.trim().toLowerCase();
    return owners.filter((o) => {
      if (statusFilter !== 'ALL' && o.status !== statusFilter) return false;
      if (!q) return true;
      return (
        o.ownerName.toLowerCase().includes(q) ||
        o.ownerCode.toLowerCase().includes(q) ||
        o.dairyName.toLowerCase().includes(q) ||
        o.mobileNumber.includes(q) ||
        o.village.toLowerCase().includes(q)
      );
    });
  }, [owners, search, statusFilter]);

  const openSessionsModal = async (owner: CloudOwnerProfile) => {
    setSessionOwner(owner);
    setDevices([]);
    setSessions([]);
    setDevicesHasMore(false);
    setSessionsHasMore(false);
    setDevicesCursor(null);
    setSessionsCursor(null);
    setLoadingSessions(true);
    try {
      const res = await listTenantDevicesAndSessionsPage(owner.tenantDairyId);
      setDevices(res.devices);
      setDevicesHasMore(res.devicesHasMore);
      setDevicesCursor(res.devicesCursor);
      setSessions(res.sessions);
      setSessionsHasMore(res.sessionsHasMore);
      setSessionsCursor(res.sessionsCursor);
    } catch (err) {
      onToast({
        kind: 'error',
        text: err instanceof Error ? err.message : 'Failed to load devices and sessions.',
      });
    } finally {
      setLoadingSessions(false);
    }
  };

  const handleLoadMoreDevices = async () => {
    if (!sessionOwner || !devicesHasMore || !devicesCursor || loadingMoreDevices) return;
    setLoadingMoreDevices(true);
    try {
      const res = await listTenantDevicesAndSessionsPage(sessionOwner.tenantDairyId, {
        devicesCursor,
        loadDevices: true,
        loadSessions: false,
      });
      setDevices((prev) =>
        mergePaginatedItems(
          prev,
          res.devices,
          (d) => d.deviceId,
          (a, b) => b.lastSeenAtMillis - a.lastSeenAtMillis
        )
      );
      setDevicesHasMore(res.devicesHasMore);
      setDevicesCursor(res.devicesCursor);
    } catch (err) {
      onToast({
        kind: 'error',
        text: err instanceof Error ? err.message : 'Failed to load more devices.',
      });
    } finally {
      setLoadingMoreDevices(false);
    }
  };

  const handleLoadMoreSessions = async () => {
    if (!sessionOwner || !sessionsHasMore || !sessionsCursor || loadingMoreSessions) return;
    setLoadingMoreSessions(true);
    try {
      const res = await listTenantDevicesAndSessionsPage(sessionOwner.tenantDairyId, {
        sessionsCursor,
        loadDevices: false,
        loadSessions: true,
      });
      setSessions((prev) =>
        mergePaginatedItems(
          prev,
          res.sessions,
          (s) => s.sessionId,
          (a, b) => b.lastActiveAtMillis - a.lastActiveAtMillis
        )
      );
      setSessionsHasMore(res.sessionsHasMore);
      setSessionsCursor(res.sessionsCursor);
    } catch (err) {
      onToast({
        kind: 'error',
        text: err instanceof Error ? err.message : 'Failed to load more sessions.',
      });
    } finally {
      setLoadingMoreSessions(false);
    }
  };

  const handleRevokeSession = async (session: CloudSession) => {
    try {
      await revokeOwnerSession(session.tenantDairyId, session.sessionId, `Revoked by ${admin.adminCode}`);
      setSessions((prev) =>
        prev.map((s) =>
          s.sessionId === session.sessionId ? { ...s, isRevoked: true, revokedAtMillis: Date.now() } : s
        )
      );
      onToast({ kind: 'success', text: 'Session revoked.' });
    } catch (err) {
      onToast({ kind: 'error', text: err instanceof Error ? err.message : 'Failed to revoke session.' });
    }
  };

  const handleCreateOwner = async (e: React.FormEvent) => {
    e.preventDefault();
    setCreating(true);
    setCreateError(null);
    try {
      const created = await registerOwnerByAdmin(form);
      setOwners((prev) => [created, ...prev]);
      setCreateOpen(false);
      setForm(EMPTY_OWNER_FORM);
      onToast({
        kind: 'success',
        text: `Owner ${created.ownerCode} (${created.dairyName}) created successfully.`,
      });
    } catch (err) {
      const msg = err instanceof Error ? err.message : 'Could not register owner.';
      setCreateError(msg);
      onToast({
        kind: 'error',
        text:
          err instanceof OwnerRegistrationPartialFailureError
            ? `Partial failure: Auth UID ${err.authUid} created, Firestore provisioning failed. Remove it manually in Firebase Console.`
            : msg,
      });
    } finally {
      setCreating(false);
    }
  };

  const handleStatusChange = async (owner: CloudOwnerProfile, nextStatus: AccountStatus) => {
    try {
      const updated = await updateOwnerStatusByAdmin(owner, nextStatus, `Updated by ${admin.adminCode} (Web)`);
      setOwners((prev) => prev.map((o) => (o.ownerUid === owner.ownerUid ? updated : o)));
      onToast({
        kind: 'success',
        text: `${updated.ownerCode} set to ${updated.status} (sessionVersion v${updated.sessionVersion}).`,
      });
    } catch (err) {
      onToast({ kind: 'error', text: err instanceof Error ? err.message : 'Status update failed.' });
    }
  };

  const handleResetNotice = async (owner: CloudOwnerProfile) => {
    try {
      const updated = await recordAdminPasswordResetNotice(owner);
      setOwners((prev) => prev.map((o) => (o.ownerUid === owner.ownerUid ? updated : o)));
      onToast({
        kind: 'info',
        text: `Password reset logged for ${updated.ownerCode}. Active Owner sessions invalidated (sessionVersion v${updated.sessionVersion}). Reset the password in Firebase Console Authentication (Spark Free Plan has no Admin SDK).`,
      });
    } catch (err) {
      onToast({ kind: 'error', text: err instanceof Error ? err.message : 'Reset notice failed.' });
    }
  };

  const handleSaveHelpline = async (e: React.FormEvent) => {
    e.preventDefault();
    setSavingHelpline(true);
    try {
      const clean = helplineInput.replace(/\D/g, '');
      await saveHelplineByAdmin(admin, clean);
      onHelplineUpdated(clean);
      onToast({ kind: 'success', text: 'Support helpline updated.' });
    } catch (err) {
      onToast({ kind: 'error', text: err instanceof Error ? err.message : 'Could not save helpline.' });
    } finally {
      setSavingHelpline(false);
    }
  };

  const handleDeleteHelpline = async () => {
    setSavingHelpline(true);
    try {
      await deleteHelplineByAdmin();
      onHelplineUpdated(null);
      setHelplineInput('');
      onToast({ kind: 'success', text: 'Helpline number removed.' });
    } catch (err) {
      onToast({ kind: 'error', text: err instanceof Error ? err.message : 'Failed to delete helpline.' });
    } finally {
      setSavingHelpline(false);
    }
  };

  const navItems: NavItem[] = [
    { id: 'overview', label: lang === 'mr' ? 'अॅडमिन डॅशबोर्ड' : 'Admin Dashboard', icon: <LayoutDashboard className="h-4 w-4" /> },
    { id: 'owners', label: lang === 'mr' ? 'डेअरी मालक' : 'Dairy Owners', icon: <Users className="h-4 w-4" />, badge: counts.total },
    { id: 'helpline', label: lang === 'mr' ? 'हेल्पलाईन सेटिंग्ज' : 'Helpline Config', icon: <Phone className="h-4 w-4" /> },
  ];

  return (
    <BrandShell
      lang={lang}
      onToggleLang={onToggleLang}
      theme={theme}
      onToggleTheme={onToggleTheme}
      roleLabel={`Global Admin (${admin.adminCode})`}
      userName={admin.adminName}
      userSubtitle={admin.email}
      navItems={navItems}
      activeNav={nav}
      onSelectNav={(id) => setNav(id as typeof nav)}
      onLogout={onLogout}
      syncStatus={{ label: 'Admin Cloud Connected', ok: true }}
      helpline={helpline}
    >
      {nav === 'overview' && (
        <div className="space-y-6">
          <div className="flex flex-wrap items-center justify-between gap-3">
            <div>
              <h1 className="text-xl sm:text-2xl font-bold text-slate-900 dark:text-white">
                {lang === 'mr' ? 'ग्लोबल अॅडमिन नियंत्रण केंद्र' : 'Global Admin Control Center'}
              </h1>
              <p className="text-sm text-muted">
                {lang === 'mr'
                  ? 'डेअरी मालक खाती, सक्रिय सत्रे आणि सपोर्ट हेल्पलाईन व्यवस्थापन.'
                  : 'Manage registered dairy owners, tenant access status, sessions, and support helpline.'}
              </p>
            </div>
            <div className="flex items-center gap-2">
              <button type="button" onClick={loadOwners} className="ds-btn-secondary">
                <RefreshCw className="h-4 w-4" />
                <span>Refresh</span>
              </button>
              <button type="button" onClick={() => setCreateOpen(true)} className="ds-btn-primary">
                <Plus className="h-4 w-4" />
                <span>{lang === 'mr' ? 'नवीन मालक जोडा' : 'Register Owner'}</span>
              </button>
            </div>
          </div>

          {ownersHasMore && (
            <div className="p-3 rounded-xl bg-sky-50 border border-sky-200 text-sky-900 dark:bg-sky-950/40 dark:border-sky-800 dark:text-sky-100 text-xs flex flex-wrap items-center justify-between gap-2">
              <span>
                Showing first {counts.total} registered owner(s). KPI counts below reflect loaded owners only.
              </span>
              <button
                type="button"
                disabled={loadingMoreOwners}
                onClick={loadMoreOwners}
                className="ds-btn-secondary py-1 px-2.5 text-xs"
              >
                {loadingMoreOwners && <Loader2 className="h-3 w-3 animate-spin" />}
                <span>Load More Owners</span>
              </button>
            </div>
          )}

          <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-4">
            <StatCard
              label={ownersHasMore ? 'Loaded Owners' : 'Total Owners'}
              value={`${counts.total}${ownersHasMore ? '+' : ''}`}
              icon={<Store className="h-5 w-5" />}
              accent="primary"
              onClick={() => setNav('owners')}
            />
            <StatCard
              label={ownersHasMore ? 'Active (Loaded)' : 'Active Dairies'}
              value={String(counts.active)}
              icon={<CheckCircle2 className="h-5 w-5" />}
              accent="success"
            />
            <StatCard
              label={ownersHasMore ? 'Suspended (Loaded)' : 'Suspended'}
              value={String(counts.suspended)}
              icon={<Ban className="h-5 w-5" />}
              accent="danger"
            />
            <StatCard
              label={ownersHasMore ? 'Inactive (Loaded)' : 'Inactive'}
              value={String(counts.inactive)}
              icon={<ShieldCheck className="h-5 w-5" />}
              accent="warning"
            />
          </div>

          <div className="ds-card p-5">
            <h2 className="text-base font-bold mb-3">Recent Registered Dairies</h2>
            {loading ? (
              <div className="flex items-center gap-2 text-sm text-muted py-6 justify-center">
                <Loader2 className="h-4 w-4 animate-spin" /> Loading owners...
              </div>
            ) : owners.length === 0 ? (
              <EmptyState
                title="No dairy owners registered yet"
                description="Register a dairy owner to grant access to both Android and Web portals."
                icon={<Users className="h-8 w-8" />}
              />
            ) : (
              <div className="overflow-x-auto">
                <table className="w-full text-sm">
                  <thead>
                    <tr className="text-left text-xs uppercase text-muted border-b border-slate-200 dark:border-slate-700">
                      <th className="py-2.5 pr-3">Code</th>
                      <th className="py-2.5 pr-3">Owner</th>
                      <th className="py-2.5 pr-3">Dairy</th>
                      <th className="py-2.5 pr-3">Mobile</th>
                      <th className="py-2.5 pr-3">Status</th>
                      <th className="py-2.5 text-right">Registered</th>
                    </tr>
                  </thead>
                  <tbody className="divide-y divide-slate-100 dark:divide-slate-800">
                    {owners.slice(0, 6).map((o) => (
                      <tr key={o.ownerUid}>
                        <td className="py-3 pr-3 font-mono font-semibold text-xs">{o.ownerCode}</td>
                        <td className="py-3 pr-3 font-medium">{o.ownerName}</td>
                        <td className="py-3 pr-3">{o.dairyName}</td>
                        <td className="py-3 pr-3 font-mono text-xs">{o.mobileNumber}</td>
                        <td className="py-3 pr-3">
                          <Badge tone={o.status === 'ACTIVE' ? 'success' : o.status === 'SUSPENDED' ? 'danger' : 'warning'}>
                            {o.status}
                          </Badge>
                        </td>
                        <td className="py-3 text-right text-xs text-muted">{o.registrationDate}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}
          </div>
        </div>
      )}

      {nav === 'owners' && (
        <div className="space-y-4">
          <div className="flex flex-wrap items-center justify-between gap-3">
            <div className="flex flex-wrap items-center gap-2 flex-1 min-w-0">
              <div className="relative flex-1 min-w-[200px] max-w-md">
                <Search className="h-4 w-4 text-slate-400 absolute left-3 top-1/2 -translate-y-1/2" />
                <input
                  type="text"
                  value={search}
                  onChange={(e) => setSearch(e.target.value)}
                  placeholder="Search owner code, name, dairy, mobile..."
                  className="ds-input pl-9"
                />
              </div>
              <select
                value={statusFilter}
                onChange={(e) => setStatusFilter(e.target.value as typeof statusFilter)}
                className="ds-input w-auto"
              >
                <option value="ALL">All Statuses</option>
                <option value="ACTIVE">Active</option>
                <option value="SUSPENDED">Suspended</option>
                <option value="INACTIVE">Inactive</option>
              </select>
            </div>
            <button type="button" onClick={() => setCreateOpen(true)} className="ds-btn-primary">
              <Plus className="h-4 w-4" />
              <span>Register Owner</span>
            </button>
          </div>

          <div className="ds-card overflow-hidden">
            {loading ? (
              <div className="flex items-center justify-center gap-2 py-12 text-sm text-muted">
                <Loader2 className="h-4 w-4 animate-spin" /> Loading...
              </div>
            ) : filteredOwners.length === 0 ? (
              <div className="p-6">
                <EmptyState title="No matching owners found" icon={<Users className="h-8 w-8" />} />
              </div>
            ) : (
              <div className="overflow-x-auto">
                <table className="w-full text-sm">
                  <thead>
                    <tr className="text-left text-xs uppercase text-muted bg-slate-50 dark:bg-slate-800/60 border-b border-slate-200 dark:border-slate-700">
                      <th className="py-3 px-4">Owner / Dairy</th>
                      <th className="py-3 px-3">Mobile / Village</th>
                      <th className="py-3 px-3">Plan</th>
                      <th className="py-3 px-3">Status</th>
                      <th className="py-3 px-4 text-right">Actions</th>
                    </tr>
                  </thead>
                  <tbody className="divide-y divide-slate-100 dark:divide-slate-800">
                    {filteredOwners.map((o) => (
                      <tr key={o.ownerUid}>
                        <td className="py-3 px-4">
                          <p className="font-semibold text-slate-900 dark:text-white">{o.ownerName}</p>
                          <p className="text-xs text-muted">
                            <span className="font-mono">{o.ownerCode}</span> · {o.dairyName}
                          </p>
                        </td>
                        <td className="py-3 px-3">
                          <p className="font-mono text-xs">{o.mobileNumber}</p>
                          <p className="text-xs text-muted">{o.village}, {o.district}</p>
                        </td>
                        <td className="py-3 px-3">
                          <p className="text-xs font-semibold">{o.planType}</p>
                          <p className="text-[11px] text-muted">{o.paymentStatus}</p>
                        </td>
                        <td className="py-3 px-3">
                          <Badge tone={o.status === 'ACTIVE' ? 'success' : o.status === 'SUSPENDED' ? 'danger' : 'warning'}>
                            {o.status}
                          </Badge>
                        </td>
                        <td className="py-3 px-4">
                          <div className="flex items-center justify-end gap-1.5 flex-wrap">
                            <button
                              type="button"
                              onClick={() => openSessionsModal(o)}
                              className="ds-btn-secondary py-1.5 px-2.5 text-xs"
                              title="Devices & Sessions"
                            >
                              <MonitorSmartphone className="h-3.5 w-3.5" />
                              <span>Sessions</span>
                            </button>
                            <button
                              type="button"
                              onClick={() => handleResetNotice(o)}
                              className="ds-btn-secondary py-1.5 px-2.5 text-xs"
                              title="Log password reset notice"
                            >
                              <KeyRound className="h-3.5 w-3.5" />
                            </button>
                            {o.status !== 'ACTIVE' ? (
                              <button
                                type="button"
                                onClick={() => handleStatusChange(o, 'ACTIVE')}
                                className="px-2.5 py-1.5 rounded-lg text-xs font-semibold bg-emerald-600 text-white hover:bg-emerald-700 cursor-pointer"
                              >
                                Activate
                              </button>
                            ) : (
                              <button
                                type="button"
                                onClick={() => handleStatusChange(o, 'SUSPENDED')}
                                className="px-2.5 py-1.5 rounded-lg text-xs font-semibold bg-red-600 text-white hover:bg-red-700 cursor-pointer"
                              >
                                Suspend
                              </button>
                            )}
                          </div>
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}
            {ownersHasMore && (
              <div className="p-3 border-t border-slate-200 dark:border-slate-700 flex items-center justify-between gap-2 text-xs text-muted">
                <span>Loaded {owners.length} owner(s). More records available.</span>
                <button
                  type="button"
                  disabled={loadingMoreOwners}
                  onClick={loadMoreOwners}
                  className="ds-btn-secondary py-1.5 px-3 text-xs"
                >
                  {loadingMoreOwners && <Loader2 className="h-3 w-3 animate-spin" />}
                  <span>Load More Owners</span>
                </button>
              </div>
            )}
          </div>
        </div>
      )}

      {nav === 'helpline' && (
        <div className="max-w-lg ds-card p-6 space-y-4">
          <h2 className="text-lg font-bold">Support Helpline Configuration</h2>
          <p className="text-xs text-muted">
            Updates <code className="font-mono">/app_config/helpline</code> used by both Android and Web apps.
          </p>
          <form onSubmit={handleSaveHelpline} className="space-y-4">
            <div>
              <label className="block text-xs font-semibold mb-1.5">10-Digit Helpline Number</label>
              <input
                type="tel"
                required
                pattern="^[6-9][0-9]{9}$"
                value={helplineInput}
                onChange={(e) => setHelplineInput(e.target.value.replace(/\D/g, '').slice(0, 10))}
                placeholder="9XXXXXXXXX"
                className="ds-input font-mono"
              />
            </div>
            <div className="flex items-center gap-2">
              <button type="submit" disabled={savingHelpline} className="ds-btn-primary">
                {savingHelpline && <Loader2 className="h-4 w-4 animate-spin" />}
                <span>Save Helpline</span>
              </button>
              {helpline && (
                <button
                  type="button"
                  disabled={savingHelpline}
                  onClick={handleDeleteHelpline}
                  className="ds-btn-secondary text-red-600 dark:text-red-400"
                >
                  <Trash2 className="h-4 w-4" />
                  <span>Remove</span>
                </button>
              )}
            </div>
          </form>
        </div>
      )}

      <Modal
        open={createOpen}
        title="Register New Dairy Owner"
        onClose={() => {
          setCreateOpen(false);
          setCreateError(null);
        }}
        wide
      >
        <form onSubmit={handleCreateOwner} className="space-y-4">
          {createError && (
            <div className="p-3 rounded-xl bg-red-50 border border-red-300 text-red-900 dark:bg-red-950/50 dark:border-red-800 dark:text-red-100 text-xs leading-relaxed">
              <strong>Registration Error:</strong> {createError}
            </div>
          )}
          <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
            <div>
              <label className="block text-xs font-semibold mb-1">Owner Code *</label>
              <input
                required
                value={form.ownerCode}
                onChange={(e) => setForm({ ...form, ownerCode: e.target.value.toUpperCase() })}
                placeholder="e.g. OWN-005"
                className="ds-input font-mono"
              />
            </div>
            <div>
              <label className="block text-xs font-semibold mb-1">Owner Full Name *</label>
              <input
                required
                value={form.ownerName}
                onChange={(e) => setForm({ ...form, ownerName: e.target.value })}
                className="ds-input"
              />
            </div>
            <div>
              <label className="block text-xs font-semibold mb-1">Mobile Number (10 digits) *</label>
              <input
                required
                value={form.mobileNumber}
                onChange={(e) => setForm({ ...form, mobileNumber: e.target.value.replace(/\D/g, '').slice(0, 10) })}
                className="ds-input font-mono"
              />
            </div>
            <div>
              <label className="block text-xs font-semibold mb-1">Dairy Name *</label>
              <input
                required
                value={form.dairyName}
                onChange={(e) => setForm({ ...form, dairyName: e.target.value })}
                className="ds-input"
              />
            </div>
            <div>
              <label className="block text-xs font-semibold mb-1">Dairy Contact Number</label>
              <input
                value={form.dairyContactNumber}
                onChange={(e) => setForm({ ...form, dairyContactNumber: e.target.value.replace(/\D/g, '').slice(0, 10) })}
                className="ds-input font-mono"
              />
            </div>
            <div>
              <label className="block text-xs font-semibold mb-1">Initial Password (min 8 chars) *</label>
              <input
                required
                type="password"
                minLength={8}
                value={form.initialPassword}
                onChange={(e) => setForm({ ...form, initialPassword: e.target.value })}
                className="ds-input"
              />
            </div>
            <div>
              <label className="block text-xs font-semibold mb-1">Village</label>
              <input value={form.village} onChange={(e) => setForm({ ...form, village: e.target.value })} className="ds-input" />
            </div>
            <div>
              <label className="block text-xs font-semibold mb-1">Taluka</label>
              <input value={form.taluka} onChange={(e) => setForm({ ...form, taluka: e.target.value })} className="ds-input" />
            </div>
            <div>
              <label className="block text-xs font-semibold mb-1">District</label>
              <input value={form.district} onChange={(e) => setForm({ ...form, district: e.target.value })} className="ds-input" />
            </div>
            <div>
              <label className="block text-xs font-semibold mb-1">State</label>
              <input value={form.state} onChange={(e) => setForm({ ...form, state: e.target.value })} className="ds-input" />
            </div>
            <div className="sm:col-span-2">
              <label className="block text-xs font-semibold mb-1">Full Address</label>
              <input value={form.fullAddress} onChange={(e) => setForm({ ...form, fullAddress: e.target.value })} className="ds-input" />
            </div>
            <div>
              <label className="block text-xs font-semibold mb-1">Plan Type</label>
              <select value={form.planType} onChange={(e) => setForm({ ...form, planType: e.target.value })} className="ds-input">
                <option value="FREE">FREE</option>
                <option value="STANDARD">STANDARD</option>
                <option value="PREMIUM">PREMIUM</option>
              </select>
            </div>
            <div>
              <label className="block text-xs font-semibold mb-1">Valid Till (optional)</label>
              <input type="date" value={form.validTill} onChange={(e) => setForm({ ...form, validTill: e.target.value })} className="ds-input" />
            </div>
          </div>
          <p className="text-xs text-muted">
            Provisioning uses a secondary Firebase app instance so your Admin session remains signed in.
          </p>
          <div className="flex justify-end gap-2 pt-2">
            <button
              type="button"
              onClick={() => {
                setCreateOpen(false);
                setCreateError(null);
              }}
              className="ds-btn-secondary"
            >
              Cancel
            </button>
            <button type="submit" disabled={creating} className="ds-btn-primary">
              {creating && <Loader2 className="h-4 w-4 animate-spin" />}
              <span>Create Owner Account</span>
            </button>
          </div>
        </form>
      </Modal>

      <Modal
        open={Boolean(sessionOwner)}
        title={`Devices & Sessions — ${sessionOwner?.ownerCode || ''}`}
        onClose={() => setSessionOwner(null)}
        wide
      >
        {loadingSessions ? (
          <div className="flex items-center justify-center py-8 gap-2 text-sm text-muted">
            <Loader2 className="h-4 w-4 animate-spin" /> Loading devices & sessions...
          </div>
        ) : (
          <div className="space-y-5">
            <div>
              <h4 className="text-xs uppercase font-bold text-muted mb-2">Devices ({devices.length})</h4>
              {devices.length === 0 ? (
                <p className="text-xs text-muted">No devices recorded yet.</p>
              ) : (
                <div className="space-y-2">
                  {devices.map((d) => (
                    <div key={d.deviceId} className="p-3 rounded-xl border border-slate-200 dark:border-slate-700 flex items-center justify-between gap-3">
                      <div>
                        <p className="text-sm font-semibold">{d.deviceName}</p>
                        <p className="text-xs text-muted">{d.deviceModel} · {d.osVersion} · Logins: {d.loginCount}</p>
                      </div>
                      <p className="text-xs text-muted">{formatShortDateTime(d.lastSeenAtMillis)}</p>
                    </div>
                  ))}
                  {devicesHasMore && (
                    <div className="pt-1 flex justify-end">
                      <button
                        type="button"
                        disabled={loadingMoreDevices}
                        onClick={handleLoadMoreDevices}
                        className="ds-btn-secondary py-1 px-2.5 text-xs"
                      >
                        {loadingMoreDevices && <Loader2 className="h-3 w-3 animate-spin" />}
                        <span>Load More Devices</span>
                      </button>
                    </div>
                  )}
                </div>
              )}
            </div>
            <div>
              <h4 className="text-xs uppercase font-bold text-muted mb-2">
                Sessions ({sessions.length}{sessionsHasMore ? '+' : ''})
              </h4>
              {sessions.length === 0 ? (
                <p className="text-xs text-muted">No sessions recorded yet.</p>
              ) : (
                <div className="space-y-2">
                  {sessions.map((s) => (
                    <div key={s.sessionId} className="p-3 rounded-xl border border-slate-200 dark:border-slate-700 flex items-center justify-between gap-3">
                      <div className="min-w-0">
                        <p className="text-sm font-semibold truncate">{s.deviceName}</p>
                        <p className="text-xs text-muted font-mono truncate">{s.sessionId}</p>
                        <p className="text-xs text-muted">Active: {formatShortDateTime(s.lastActiveAtMillis)}</p>
                      </div>
                      <div className="shrink-0 flex items-center gap-2">
                        <Badge tone={s.isRevoked ? 'danger' : 'success'}>
                          {s.isRevoked ? 'REVOKED' : 'ACTIVE'}
                        </Badge>
                        {!s.isRevoked && (
                          <button
                            type="button"
                            onClick={() => handleRevokeSession(s)}
                            className="px-2.5 py-1.5 rounded-lg text-xs font-semibold bg-red-600 text-white hover:bg-red-700 cursor-pointer"
                          >
                            Revoke
                          </button>
                        )}
                      </div>
                    </div>
                  ))}
                  {sessionsHasMore && (
                    <div className="pt-1 flex justify-end">
                      <button
                        type="button"
                        disabled={loadingMoreSessions}
                        onClick={handleLoadMoreSessions}
                        className="ds-btn-secondary py-1 px-2.5 text-xs"
                      >
                        {loadingMoreSessions && <Loader2 className="h-3 w-3 animate-spin" />}
                        <span>Load More Sessions</span>
                      </button>
                    </div>
                  )}
                </div>
              )}
            </div>
          </div>
        )}
      </Modal>
    </BrandShell>
  );
}

import React, { useMemo, useState } from 'react';
import { Link2, Loader2, Pencil, Plus, RefreshCw, Search, ShieldOff, Trash2, Users } from 'lucide-react';
import type {
  AppLanguage,
  Customer,
  CustomerPortalLinkStatus,
  MilkType,
  OwnerWorkspaceData,
  SyncedItem,
} from '../../types';
import { t } from '../../lib/i18n';
import { newUuid } from '../../lib/crypto';
import { resolveCustomerPortalLinkStatus } from '../../lib/customerPortalPolicy';
import { formatShortDateTime, todayIsoDate } from '../../lib/format';
import { generateCollisionSafeCode, generateCollisionSafeNumericId } from '../../lib/idGenerator';
import { formatDeletionReasonWithSyncUuid } from '../../lib/recycleBinEngine';
import { Badge, ConfirmDialog, EmptyState, Modal, type ToastMessage } from '../../components/UiKit';
import {
  linkCustomerPortalAccount,
  refreshCustomerPortalSummary,
  suspendCustomerPortalAccess,
} from '../../services/authService';
import {
  type TenantWriteContext,
  commitSyncPlanAtomic,
} from '../../services/syncService';

interface CustomersPageProps {
  data: OwnerWorkspaceData;
  ctx: TenantWriteContext;
  lang: AppLanguage;
  onToast: (toast: Omit<ToastMessage, 'id'>) => void;
  portalLoading?: boolean;
  portalHasMore?: boolean;
  portalError?: string | null;
  onRefreshPortalLinks?: () => void;
  onLoadMorePortalLinks?: () => void;
}

const EMPTY_FORM = {
  customerCode: '',
  customerName: '',
  mobileNumber: '',
  village: '',
  fullAddress: '',
  milkType: 'COW' as MilkType,
  accountStartDate: todayIsoDate(),
  status: 'ACTIVE' as 'ACTIVE' | 'INACTIVE',
  remarks: '',
};

export function CustomersPage({
  data,
  ctx,
  lang,
  onToast,
  portalLoading,
  portalHasMore,
  portalError,
  onRefreshPortalLinks,
  onLoadMorePortalLinks,
}: CustomersPageProps) {
  const copy = t(lang);
  const [search, setSearch] = useState('');
  const [milkFilter, setMilkFilter] = useState<'ALL' | MilkType>('ALL');
  const [statusFilter, setStatusFilter] = useState<'ALL' | 'ACTIVE' | 'INACTIVE'>('ALL');
  const [modalOpen, setModalOpen] = useState(false);
  const [editing, setEditing] = useState<SyncedItem<Customer> | null>(null);
  const [form, setForm] = useState(EMPTY_FORM);
  const [saving, setSaving] = useState(false);
  const [deleteTarget, setDeleteTarget] = useState<SyncedItem<Customer> | null>(null);
  const [portalTarget, setPortalTarget] = useState<SyncedItem<Customer> | null>(null);
  const [portalUidInput, setPortalUidInput] = useState('');
  const [portalEmailInput, setPortalEmailInput] = useState('');
  const [portalVerifiedCheck, setPortalVerifiedCheck] = useState(false);
  const [portalReason, setPortalReason] = useState('');
  const [portalBusy, setPortalBusy] = useState(false);
  const [suspendConfirmOpen, setSuspendConfirmOpen] = useState(false);

  const activeCustomers = useMemo(
    () => data.customers.filter((c) => !c.meta.deleted && !c.data.isDeleted),
    [data.customers]
  );

  const filtered = useMemo(() => {
    const q = search.trim().toLowerCase();
    return activeCustomers.filter((item) => {
      const c = item.data;
      if (milkFilter !== 'ALL' && c.milkType !== milkFilter) return false;
      if (statusFilter !== 'ALL' && c.status !== statusFilter) return false;
      if (!q) return true;
      return (
        c.customerName.toLowerCase().includes(q) ||
        c.customerCode.toLowerCase().includes(q) ||
        c.mobileNumber.includes(q) ||
        c.village.toLowerCase().includes(q)
      );
    });
  }, [activeCustomers, search, milkFilter, statusFilter]);

  const openCreate = () => {
    setEditing(null);
    setForm({
      ...EMPTY_FORM,
      customerCode: generateCollisionSafeCode('C'),
      accountStartDate: todayIsoDate(),
    });
    setModalOpen(true);
  };

  const openEdit = (item: SyncedItem<Customer>) => {
    const c = item.data;
    setEditing(item);
    setForm({
      customerCode: c.customerCode,
      customerName: c.customerName,
      mobileNumber: c.mobileNumber,
      village: c.village,
      fullAddress: c.fullAddress || '',
      milkType: c.milkType,
      accountStartDate: c.accountStartDate || todayIsoDate(),
      status: c.status,
      remarks: c.remarks || '',
    });
    setModalOpen(true);
  };

  const handleSave = async (e: React.FormEvent) => {
    e.preventDefault();
    const mobileDigits = form.mobileNumber.replace(/\D/g, '');
    if (mobileDigits.length < 10) {
      onToast({ kind: 'error', text: 'Enter a valid 10-digit mobile number.' });
      return;
    }
    const normalizedMobile = mobileDigits.slice(-10);
    const duplicate = activeCustomers.find(
      (x) =>
        x.meta.syncUuid !== editing?.meta.syncUuid &&
        (x.data.customerCode.toUpperCase() === form.customerCode.trim().toUpperCase() ||
          x.data.normalizedMobileNumber === normalizedMobile)
    );
    if (duplicate) {
      onToast({
        kind: 'error',
        text: `Duplicate customer code or mobile number (matches ${duplicate.data.customerName}).`,
      });
      return;
    }

    setSaving(true);
    try {
      const now = Date.now();
      const customerId = editing
        ? editing.data.customerId
        : generateCollisionSafeNumericId(now);
      const syncUuid = editing ? editing.meta.syncUuid : newUuid('CUST');
      const nextVersion = editing ? editing.meta.recordVersion + 1 : 1;

      const payload: Customer = {
        customerId,
        customerCode: form.customerCode.trim().toUpperCase(),
        customerName: form.customerName.trim(),
        mobileNumber: normalizedMobile,
        normalizedMobileNumber: normalizedMobile,
        village: form.village.trim(),
        fullAddress: form.fullAddress.trim() || null,
        milkType: form.milkType,
        accountStartDate: form.accountStartDate,
        status: form.status,
        remarks: form.remarks.trim() || null,
        webPortal: editing?.data.webPortal ?? null,
        isDeleted: false,
        recordVersion: nextVersion,
        syncUuid,
        updatedAt: now,
      };

      await commitSyncPlanAtomic(
        ctx,
        [
          {
            entityType: 'CUSTOMER',
            localRecordId: customerId,
            syncUuid,
            operationType: editing ? 'UPDATE' : 'CREATE',
            payload: payload as unknown as Record<string, unknown>,
            recordVersion: nextVersion,
            deleted: false,
            financialProtected: false,
            existingMeta: editing?.meta,
          },
        ],
        {
          moduleName: 'CUSTOMER',
          recordId: String(customerId),
          actionType: editing ? 'UPDATE' : 'CREATE',
          diffSummary: `${payload.customerCode} · ${payload.customerName} (${payload.milkType})`,
        }
      );

      setModalOpen(false);
      onToast({ kind: 'success', text: editing ? 'Producer updated.' : 'Producer added & synced.' });
    } catch (err) {
      onToast({ kind: 'error', text: err instanceof Error ? err.message : 'Failed to save producer.' });
    } finally {
      setSaving(false);
    }
  };

  const handleConfirmDelete = async () => {
    if (!deleteTarget) return;
    const item = deleteTarget;
    setDeleteTarget(null);
    try {
      const nextVersion = item.meta.recordVersion + 1;
      const updated: Customer = {
        ...item.data,
        isDeleted: true,
        deletedAt: Date.now(),
        deletedBy: ctx.actorName,
        deletionReason: 'Deleted from Web Portal',
        recordVersion: nextVersion,
        updatedAt: Date.now(),
      };
      await commitSyncPlanAtomic(
        ctx,
        [
          {
            entityType: 'CUSTOMER',
            localRecordId: item.data.customerId,
            syncUuid: item.meta.syncUuid,
            operationType: 'SOFT_DELETE',
            payload: updated as unknown as Record<string, unknown>,
            recordVersion: nextVersion,
            deleted: true,
            existingMeta: item.meta,
          },
        ],
        {
          moduleName: 'CUSTOMER',
          recordId: String(item.data.customerId),
          actionType: 'SOFT_DELETE',
          diffSummary: `Moved ${item.data.customerName} (${item.meta.syncUuid}) to Recycle Bin`,
        },
        {
          creates: [
            {
              recycleUuid: newUuid('BIN'),
              category: 'CUSTOMER',
              entityType: 'CUSTOMER',
              originalRecordId: item.data.customerId,
              displayTitle: `${item.data.customerCode} — ${item.data.customerName}`,
              displaySubtitle: `${item.data.mobileNumber} · ${item.data.village}`,
              deletionReason: formatDeletionReasonWithSyncUuid(
                'Deleted from Web Portal',
                item.meta.syncUuid
              ),
            },
          ],
        }
      );
      onToast({ kind: 'success', text: 'Producer moved to Recycle Bin.' });
    } catch (err) {
      onToast({ kind: 'error', text: err instanceof Error ? err.message : 'Delete failed.' });
    }
  };

  const openPortalModal = (item: SyncedItem<Customer>) => {
    const info = resolveCustomerPortalLinkStatus(item, data.customerPortalSummaries);
    setPortalTarget(item);
    setPortalUidInput(info.summary?.customerUid || info.meta?.linkedUid || '');
    setPortalEmailInput(info.meta?.invitedEmail || '');
    setPortalVerifiedCheck(false);
    setPortalReason('');
  };

  const handleLinkPortal = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!portalTarget) return;
    setPortalBusy(true);
    try {
      await linkCustomerPortalAccount({
        ctx,
        data,
        customer: portalTarget,
        targetCustomerUid: portalUidInput,
        verifiedEmail: portalEmailInput || undefined,
        explicitVerificationConfirmed: portalVerifiedCheck,
      });
      onRefreshPortalLinks?.();
      onToast({ kind: 'success', text: `Web Portal linked for ${portalTarget.data.customerCode}.` });
      setPortalTarget(null);
    } catch (err) {
      onToast({ kind: 'error', text: err instanceof Error ? err.message : 'Failed to link Customer Web Portal.' });
    } finally {
      setPortalBusy(false);
    }
  };

  const handleRefreshPortal = async () => {
    if (!portalTarget) return;
    const info = resolveCustomerPortalLinkStatus(portalTarget, data.customerPortalSummaries);
    if (!info.summary) return;
    setPortalBusy(true);
    try {
      await refreshCustomerPortalSummary({
        ctx,
        data,
        customer: portalTarget,
        customerUid: info.summary.customerUid,
      });
      onRefreshPortalLinks?.();
      onToast({ kind: 'success', text: `Summary refreshed for ${portalTarget.data.customerCode}.` });
    } catch (err) {
      onToast({ kind: 'error', text: err instanceof Error ? err.message : 'Summary refresh failed.' });
    } finally {
      setPortalBusy(false);
    }
  };

  const handleSuspendPortal = async () => {
    if (!portalTarget) return;
    const info = resolveCustomerPortalLinkStatus(portalTarget, data.customerPortalSummaries);
    setSuspendConfirmOpen(false);
    setPortalBusy(true);
    try {
      await suspendCustomerPortalAccess({
        ctx,
        customer: portalTarget,
        customerUid: info.summary?.customerUid || info.meta?.linkedUid || null,
        reason: portalReason || 'Revoked by Owner from Web Portal',
      });
      onRefreshPortalLinks?.();
      onToast({ kind: 'success', text: `Web Portal access revoked for ${portalTarget.data.customerCode}.` });
      setPortalTarget(null);
    } catch (err) {
      onToast({ kind: 'error', text: err instanceof Error ? err.message : 'Failed to revoke portal access.' });
    } finally {
      setPortalBusy(false);
    }
  };

  const portalTone = (status: CustomerPortalLinkStatus) =>
    status === 'ACTIVE' ? 'success' : status === 'INVITED' ? 'info' : status === 'SUSPENDED' ? 'danger' : 'neutral';

  const activePortalInfo = portalTarget
    ? resolveCustomerPortalLinkStatus(portalTarget, data.customerPortalSummaries)
    : null;

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="flex flex-wrap items-center gap-2 flex-1 min-w-0">
          <div className="relative flex-1 min-w-[200px] max-w-md">
            <Search className="h-4 w-4 text-slate-400 absolute left-3 top-1/2 -translate-y-1/2" />
            <input
              type="text"
              value={search}
              onChange={(e) => setSearch(e.target.value)}
              placeholder={copy.search}
              className="ds-input pl-9"
            />
          </div>
          <select
            value={milkFilter}
            onChange={(e) => setMilkFilter(e.target.value as typeof milkFilter)}
            className="ds-input w-auto"
          >
            <option value="ALL">{lang === 'mr' ? 'सर्व दूध प्रकार' : 'All Milk Types'}</option>
            <option value="COW">{copy.cowMilk}</option>
            <option value="BUFFALO">{copy.buffaloMilk}</option>
            <option value="BOTH">{lang === 'mr' ? 'दोन्ही' : 'Both'}</option>
          </select>
          <select
            value={statusFilter}
            onChange={(e) => setStatusFilter(e.target.value as typeof statusFilter)}
            className="ds-input w-auto"
          >
            <option value="ALL">{lang === 'mr' ? 'सर्व स्थिती' : 'All Statuses'}</option>
            <option value="ACTIVE">{lang === 'mr' ? 'सक्रिय' : 'ACTIVE'}</option>
            <option value="INACTIVE">{lang === 'mr' ? 'निष्क्रिय' : 'INACTIVE'}</option>
          </select>
        </div>
        <div className="flex items-center gap-2">
          {onRefreshPortalLinks && (
            <button
              type="button"
              disabled={portalLoading}
              onClick={onRefreshPortalLinks}
              className="ds-btn-secondary py-2 px-3 text-xs"
              title="Refresh on-demand Customer Portal link statuses"
            >
              {portalLoading ? (
                <Loader2 className="h-3.5 w-3.5 animate-spin" />
              ) : (
                <RefreshCw className="h-3.5 w-3.5" />
              )}
              <span>Portal Links</span>
            </button>
          )}
          <button type="button" onClick={openCreate} className="ds-btn-primary">
            <Plus className="h-4 w-4" />
            <span>{lang === 'mr' ? 'नवीन उत्पादक' : 'Add Producer'}</span>
          </button>
        </div>
      </div>

      {portalError && (
        <div className="p-3 rounded-xl bg-amber-50 border border-amber-300 text-amber-900 dark:bg-amber-950/40 dark:border-amber-800 dark:text-amber-100 text-xs">
          <strong>Customer Portal Links Notice:</strong> {portalError}
        </div>
      )}

      {portalHasMore && onLoadMorePortalLinks && (
        <div className="p-2.5 rounded-xl bg-sky-50 border border-sky-200 text-sky-900 dark:bg-sky-950/40 dark:border-sky-800 dark:text-sky-100 text-xs flex flex-wrap items-center justify-between gap-2">
          <span>
            Showing first {data.customerPortalSummaries.length} linked portal summaries. Load more to view remaining link statuses.
          </span>
          <button
            type="button"
            disabled={portalLoading}
            onClick={onLoadMorePortalLinks}
            className="ds-btn-secondary py-1 px-2.5 text-xs"
          >
            {portalLoading && <Loader2 className="h-3 w-3 animate-spin" />}
            <span>Load More Links</span>
          </button>
        </div>
      )}

      <div className="ds-card overflow-hidden">
        {filtered.length === 0 ? (
          <div className="p-6">
            <EmptyState
              title={copy.noData}
              description="Add your first producer or sync from the Android app."
              icon={<Users className="h-8 w-8" />}
            />
          </div>
        ) : (
          <div className="overflow-x-auto">
            <table className="w-full text-sm">
              <thead>
                <tr className="text-left text-xs uppercase text-muted bg-slate-50 dark:bg-slate-800/60 border-b border-slate-200 dark:border-slate-700">
                  <th className="py-3 px-4">Code</th>
                  <th className="py-3 px-3">Producer Name</th>
                  <th className="py-3 px-3">Mobile</th>
                  <th className="py-3 px-3">Village</th>
                  <th className="py-3 px-3">Milk Type</th>
                  <th className="py-3 px-3">Status</th>
                  <th className="py-3 px-3">Web Portal</th>
                  <th className="py-3 px-4 text-right">Actions</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100 dark:divide-slate-800">
                {filtered.map((item) => {
                  const c = item.data;
                  const portalInfo = resolveCustomerPortalLinkStatus(item, data.customerPortalSummaries);
                  return (
                    <tr key={item.meta.recordKey}>
                      <td className="py-3 px-4 font-mono text-xs font-semibold">{c.customerCode}</td>
                      <td className="py-3 px-3 font-medium">{c.customerName}</td>
                      <td className="py-3 px-3 font-mono text-xs">{c.mobileNumber}</td>
                      <td className="py-3 px-3 text-xs text-muted">{c.village || '—'}</td>
                      <td className="py-3 px-3">
                        <Badge tone={c.milkType === 'BUFFALO' ? 'buffalo' : c.milkType === 'BOTH' ? 'info' : 'cow'}>
                          {c.milkType}
                        </Badge>
                      </td>
                      <td className="py-3 px-3">
                        <Badge tone={c.status === 'ACTIVE' ? 'success' : 'warning'}>{c.status}</Badge>
                      </td>
                      <td className="py-3 px-3">
                        <Badge tone={portalTone(portalInfo.status)}>{portalInfo.status}</Badge>
                      </td>
                      <td className="py-3 px-4">
                        <div className="flex items-center justify-end gap-1">
                          <button
                            type="button"
                            onClick={() => openPortalModal(item)}
                            className="inline-flex items-center gap-1 px-2.5 py-1.5 rounded-lg border border-slate-200 dark:border-slate-700 hover:bg-slate-100 dark:hover:bg-slate-800 text-xs font-semibold text-primary-dark dark:text-primary-light cursor-pointer"
                            aria-label="Manage Customer Web Portal"
                          >
                            <Link2 className="h-3.5 w-3.5" />
                            <span>Portal</span>
                          </button>
                          <button
                            type="button"
                            onClick={() => openEdit(item)}
                            className="p-2 rounded-lg hover:bg-slate-100 dark:hover:bg-slate-800 text-slate-600 dark:text-slate-300 cursor-pointer"
                            aria-label="Edit producer"
                          >
                            <Pencil className="h-4 w-4" />
                          </button>
                          <button
                            type="button"
                            onClick={() => setDeleteTarget(item)}
                            className="p-2 rounded-lg hover:bg-red-50 dark:hover:bg-red-950/40 text-red-600 dark:text-red-400 cursor-pointer"
                            aria-label="Delete producer"
                          >
                            <Trash2 className="h-4 w-4" />
                          </button>
                        </div>
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
        )}
      </div>

      <Modal
        open={modalOpen}
        title={editing ? 'Edit Producer' : 'Add New Producer'}
        onClose={() => setModalOpen(false)}
      >
        <form onSubmit={handleSave} className="space-y-3.5">
          <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
            <div>
              <label className="block text-xs font-semibold mb-1">Customer Code *</label>
              <input
                required
                value={form.customerCode}
                onChange={(e) => setForm({ ...form, customerCode: e.target.value.toUpperCase() })}
                className="ds-input font-mono"
              />
            </div>
            <div>
              <label className="block text-xs font-semibold mb-1">Milk Type *</label>
              <select
                value={form.milkType}
                onChange={(e) => setForm({ ...form, milkType: e.target.value as MilkType })}
                className="ds-input"
              >
                <option value="COW">COW</option>
                <option value="BUFFALO">BUFFALO</option>
                <option value="BOTH">BOTH</option>
              </select>
            </div>
            <div className="sm:col-span-2">
              <label className="block text-xs font-semibold mb-1">Full Name *</label>
              <input
                required
                value={form.customerName}
                onChange={(e) => setForm({ ...form, customerName: e.target.value })}
                className="ds-input"
              />
            </div>
            <div>
              <label className="block text-xs font-semibold mb-1">Mobile Number *</label>
              <input
                required
                value={form.mobileNumber}
                onChange={(e) => setForm({ ...form, mobileNumber: e.target.value.replace(/\D/g, '').slice(0, 10) })}
                className="ds-input font-mono"
              />
            </div>
            <div>
              <label className="block text-xs font-semibold mb-1">Village</label>
              <input value={form.village} onChange={(e) => setForm({ ...form, village: e.target.value })} className="ds-input" />
            </div>
            <div>
              <label className="block text-xs font-semibold mb-1">Account Start Date</label>
              <input
                type="date"
                value={form.accountStartDate}
                onChange={(e) => setForm({ ...form, accountStartDate: e.target.value })}
                className="ds-input"
              />
            </div>
            <div>
              <label className="block text-xs font-semibold mb-1">Status</label>
              <select
                value={form.status}
                onChange={(e) => setForm({ ...form, status: e.target.value as 'ACTIVE' | 'INACTIVE' })}
                className="ds-input"
              >
                <option value="ACTIVE">ACTIVE</option>
                <option value="INACTIVE">INACTIVE</option>
              </select>
            </div>
            <div className="sm:col-span-2">
              <label className="block text-xs font-semibold mb-1">Address / Remarks</label>
              <input value={form.fullAddress} onChange={(e) => setForm({ ...form, fullAddress: e.target.value })} className="ds-input" />
            </div>
          </div>
          <div className="flex justify-end gap-2 pt-2">
            <button type="button" onClick={() => setModalOpen(false)} className="ds-btn-secondary">{copy.cancel}</button>
            <button type="submit" disabled={saving} className="ds-btn-primary">
              {saving && <Loader2 className="h-4 w-4 animate-spin" />}
              <span>{copy.save}</span>
            </button>
          </div>
        </form>
      </Modal>

      <Modal
        open={Boolean(portalTarget)}
        title={portalTarget ? `Web Portal — ${portalTarget.data.customerCode}` : 'Web Portal'}
        onClose={() => setPortalTarget(null)}
      >
        {portalTarget && activePortalInfo && (
          <div className="space-y-4">
            <div className="flex flex-wrap items-center justify-between gap-2 p-3 rounded-xl bg-slate-50 dark:bg-slate-800/70">
              <div className="min-w-0">
                <p className="text-sm font-bold truncate">{portalTarget.data.customerName}</p>
                <p className="text-xs text-muted font-mono">
                  {portalTarget.data.customerCode} · Dairy: {ctx.tenantDairyId}
                </p>
              </div>
              <Badge tone={portalTone(activePortalInfo.status)}>{activePortalInfo.status}</Badge>
            </div>

            <div className="p-3 rounded-xl border border-blue-200 bg-blue-50 dark:bg-blue-950/40 dark:border-blue-800 text-blue-900 dark:text-blue-100 text-xs space-y-1">
              <p className="font-semibold">Android Room-only logins remain unchanged.</p>
              <p>
                No public Customer registration exists. To link a Customer to the Web Portal,
                first create/verify their Firebase Email/Password user in Firebase Authentication,
                then enter their verified Auth UID below. Full invite tokens and detailed Customer
                record read views require the proposed Firestore rules update.
              </p>
            </div>

            {activePortalInfo.summary && (
              <div className="p-3 rounded-xl border border-emerald-200 bg-emerald-50/70 dark:bg-emerald-950/30 dark:border-emerald-800 text-xs space-y-1.5">
                <p className="font-semibold text-emerald-900 dark:text-emerald-200">
                  Active Cloud Summary Linked
                </p>
                <p className="font-mono break-all">UID: {activePortalInfo.summary.customerUid}</p>
                <p className="text-muted">
                  Updated: {formatShortDateTime(activePortalInfo.summary.updatedAtMillis)}
                </p>
                <div className="flex flex-wrap gap-2 pt-1">
                  <button
                    type="button"
                    disabled={portalBusy}
                    onClick={handleRefreshPortal}
                    className="ds-btn-secondary py-1.5 px-3 text-xs"
                  >
                    <RefreshCw className="h-3.5 w-3.5" />
                    <span>Refresh Summary</span>
                  </button>
                  <button
                    type="button"
                    disabled={portalBusy}
                    onClick={() => setSuspendConfirmOpen(true)}
                    className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg bg-red-600 text-white hover:bg-red-700 text-xs font-semibold cursor-pointer disabled:opacity-60"
                  >
                    <ShieldOff className="h-3.5 w-3.5" />
                    <span>Suspend / Revoke</span>
                  </button>
                </div>
              </div>
            )}

            <form onSubmit={handleLinkPortal} className="space-y-3">
              <div>
                <label className="block text-xs font-semibold mb-1">
                  Verified Firebase Auth UID *
                </label>
                <input
                  required
                  value={portalUidInput}
                  onChange={(e) => setPortalUidInput(e.target.value)}
                  placeholder="Paste verified Customer Firebase Auth UID"
                  className="ds-input font-mono"
                />
              </div>
              <div>
                <label className="block text-xs font-semibold mb-1">
                  Verified Email (optional reference)
                </label>
                <input
                  type="email"
                  value={portalEmailInput}
                  onChange={(e) => setPortalEmailInput(e.target.value)}
                  placeholder="customer@example.com"
                  className="ds-input"
                />
              </div>
              {activePortalInfo.status === 'ACTIVE' && (
                <div>
                  <label className="block text-xs font-semibold mb-1">
                    Suspension Reason (if revoking)
                  </label>
                  <input
                    value={portalReason}
                    onChange={(e) => setPortalReason(e.target.value)}
                    placeholder="Optional audit note"
                    className="ds-input"
                  />
                </div>
              )}
              <label className="flex items-start gap-2.5 text-xs text-slate-700 dark:text-slate-300 cursor-pointer">
                <input
                  type="checkbox"
                  checked={portalVerifiedCheck}
                  onChange={(e) => setPortalVerifiedCheck(e.target.checked)}
                  className="mt-0.5"
                />
                <span>
                  I verified this Firebase Auth UID belongs to{' '}
                  <strong>{portalTarget.data.customerName}</strong> ({portalTarget.data.customerCode})
                  and am not linking silently by mobile number alone.
                </span>
              </label>
              <div className="flex justify-end gap-2 pt-2">
                <button type="button" onClick={() => setPortalTarget(null)} className="ds-btn-secondary">
                  {copy.cancel}
                </button>
                <button
                  type="submit"
                  disabled={portalBusy || !portalVerifiedCheck || portalTarget.data.status !== 'ACTIVE'}
                  className="ds-btn-primary"
                >
                  {portalBusy && <Loader2 className="h-4 w-4 animate-spin" />}
                  <Link2 className="h-4 w-4" />
                  <span>{activePortalInfo.status === 'ACTIVE' ? 'Update Link' : 'Link Portal Access'}</span>
                </button>
              </div>
            </form>
          </div>
        )}
      </Modal>

      <ConfirmDialog
        open={Boolean(deleteTarget)}
        title="Move Producer to Recycle Bin?"
        message={`"${deleteTarget?.data.customerName || ''}" will be soft-deleted and can be restored from the Recycle Bin.`}
        confirmLabel={copy.delete}
        cancelLabel={copy.cancel}
        danger
        onCancel={() => setDeleteTarget(null)}
        onConfirm={handleConfirmDelete}
      />

      <ConfirmDialog
        open={suspendConfirmOpen}
        title="Revoke Customer Web Portal Access?"
        message={`This immediately deletes the cloud portal document for ${portalTarget?.data.customerCode || ''} and signs out active Web sessions. Their Android Room login is not affected.`}
        confirmLabel="Revoke Access"
        cancelLabel={copy.cancel}
        danger
        onCancel={() => setSuspendConfirmOpen(false)}
        onConfirm={handleSuspendPortal}
      />
    </div>
  );
}

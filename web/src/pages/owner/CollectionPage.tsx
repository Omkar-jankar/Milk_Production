import React, { useMemo, useState } from 'react';
import {
  AlertTriangle,
  CheckCircle2,
  Droplets,
  Loader2,
  Pencil,
  Search,
  Trash2,
  UserCheck,
  UserX,
} from 'lucide-react';
import type {
  AppLanguage,
  CollectionSession,
  MilkCollection,
  OwnerWorkspaceData,
  SyncedItem,
} from '../../types';
import { t } from '../../lib/i18n';
import { resolveMilkRate } from '../../lib/rateEngine';
import { newUuid } from '../../lib/crypto';
import { formatInr, formatLiters, formatMoney, todayIsoDate } from '../../lib/format';
import { generateCollisionSafeNumericId } from '../../lib/idGenerator';
import { validateMilkCollectionInput } from '../../lib/collectionValidation';
import { formatDeletionReasonWithSyncUuid } from '../../lib/recycleBinEngine';
import { Badge, ConfirmDialog, EmptyState, StatCard, type ToastMessage } from '../../components/UiKit';
import {
  type TenantWriteContext,
  commitSyncPlanAtomic,
} from '../../services/syncService';

interface CollectionPageProps {
  data: OwnerWorkspaceData;
  ctx: TenantWriteContext;
  lang: AppLanguage;
  onToast: (toast: Omit<ToastMessage, 'id'>) => void;
}

export function CollectionPage({ data, ctx, lang, onToast }: CollectionPageProps) {
  const copy = t(lang);
  const [date, setDate] = useState(todayIsoDate());
  const [session, setSession] = useState<CollectionSession>('MORNING');
  const [tab, setTab] = useState<'entries' | 'attendance'>('entries');

  const [customerUuid, setCustomerUuid] = useState('');
  const [milkType, setMilkType] = useState<'COW' | 'BUFFALO'>('COW');
  const [liters, setLiters] = useState('');
  const [fat, setFat] = useState('');
  const [snf, setSnf] = useState('');
  const [editing, setEditing] = useState<SyncedItem<MilkCollection> | null>(null);
  const [saving, setSaving] = useState(false);
  const [selectedIds, setSelectedIds] = useState<Set<string>>(new Set());
  const [bulkDeleteOpen, setBulkDeleteOpen] = useState(false);
  const [deleteTarget, setDeleteTarget] = useState<SyncedItem<MilkCollection> | null>(null);
  const [entrySearch, setEntrySearch] = useState('');
  const [entryMilkFilter, setEntryMilkFilter] = useState<'ALL' | 'COW' | 'BUFFALO'>('ALL');

  const activeCustomers = useMemo(
    () =>
      data.customers.filter(
        (c) => !c.meta.deleted && !c.data.isDeleted && c.data.status === 'ACTIVE'
      ),
    [data.customers]
  );

  const selectedCustomer = useMemo(
    () => activeCustomers.find((c) => c.meta.syncUuid === customerUuid) || null,
    [activeCustomers, customerUuid]
  );

  const liveRate = useMemo(() => {
    const l = Number(liters);
    const f = Number(fat);
    const s = Number(snf);
    if (!l || !f || !s || l <= 0 || f <= 0 || s <= 0) return null;
    return resolveMilkRate(data.rateCharts, data.rateEntries, {
      collectionDate: date,
      milkType,
      liters: l,
      fat: f,
      snf: s,
    });
  }, [data.rateCharts, data.rateEntries, date, milkType, liters, fat, snf]);

  const hasInputs = Number(liters) > 0 && Number(fat) > 0 && Number(snf) > 0;
  const validation = useMemo(
    () =>
      validateMilkCollectionInput({
        customer: selectedCustomer,
        collectionDate: date,
        todayDate: todayIsoDate(),
        session,
        milkType,
        liters: Number(liters),
        fat: Number(fat),
        snf: Number(snf),
        appSettings: data.appSettings?.data || null,
        existingCollections: data.collections,
        allCustomers: data.customers,
        editingSyncUuid: editing?.meta.syncUuid || null,
        hasResolvedRate: Boolean(liveRate),
      }),
    [selectedCustomer, date, session, milkType, liters, fat, snf, data.appSettings, data.collections, data.customers, editing, liveRate]
  );

  const daySessionCols = useMemo(
    () =>
      data.collections.filter(
        (c) =>
          !c.meta.deleted &&
          !c.data.isDeleted &&
          !c.data.isReversed &&
          c.data.collectionDate === date &&
          c.data.session === session
      ),
    [data.collections, date, session]
  );

  const visibleCols = useMemo(() => {
    const q = entrySearch.trim().toLowerCase();
    return daySessionCols.filter((item) => {
      const c = item.data;
      if (entryMilkFilter !== 'ALL' && c.milkType !== entryMilkFilter) return false;
      if (!q) return true;
      return (
        c.customerNameSnapshot.toLowerCase().includes(q) ||
        c.customerCodeSnapshot.toLowerCase().includes(q)
      );
    });
  }, [daySessionCols, entrySearch, entryMilkFilter]);

  const attendance = useMemo(() => {
    const presentSet = new Set(daySessionCols.map((c) => c.data.customerSyncUuid || String(c.data.customerId)));
    const present = activeCustomers.filter(
      (c) => presentSet.has(c.meta.syncUuid) || presentSet.has(String(c.data.customerId))
    );
    const absent = activeCustomers.filter(
      (c) => !presentSet.has(c.meta.syncUuid) && !presentSet.has(String(c.data.customerId))
    );
    return { present, absent };
  }, [activeCustomers, daySessionCols]);

  const resetForm = () => {
    setEditing(null);
    setLiters('');
    setFat('');
    setSnf('');
  };

  const handleSelectCustomer = (uuid: string) => {
    setCustomerUuid(uuid);
    const c = activeCustomers.find((x) => x.meta.syncUuid === uuid);
    if (c && c.data.milkType !== 'BOTH') {
      setMilkType(c.data.milkType);
    }
  };

  const handleEdit = (item: SyncedItem<MilkCollection>) => {
    setEditing(item);
    setDate(item.data.collectionDate);
    setSession(item.data.session);
    setCustomerUuid(item.data.customerSyncUuid);
    setMilkType(item.data.milkType);
    setLiters(String(item.data.liters));
    setFat(String(item.data.fat));
    setSnf(String(item.data.snf));
    setTab('entries');
  };

  const handleSave = async (e: React.FormEvent) => {
    e.preventDefault();
    if (saving) return;
    if (!validation.valid || !selectedCustomer || !liveRate) {
      onToast({ kind: 'error', text: validation.message || copy.rateUnavailableAlert });
      return;
    }
    setSaving(true);
    try {
      const now = Date.now();
      const collectionId = editing
        ? editing.data.collectionId
        : generateCollisionSafeNumericId(now);
      const syncUuid = editing ? editing.meta.syncUuid : newUuid('MC');
      const nextVersion = editing ? editing.meta.recordVersion + 1 : 1;

      const payload: MilkCollection = {
        collectionId,
        customerId: selectedCustomer.data.customerId,
        customerSyncUuid: selectedCustomer.meta.syncUuid,
        customerCodeSnapshot: selectedCustomer.data.customerCode,
        customerNameSnapshot: selectedCustomer.data.customerName,
        mobileNumberSnapshot: selectedCustomer.data.mobileNumber,
        collectionDate: date,
        session,
        milkType,
        liters: Number(liters),
        fat: Number(fat),
        snf: Number(snf),
        ratePerLiter: formatMoney(liveRate.ratePerLiter),
        totalAmount: formatMoney(liveRate.totalAmount),
        rateStatus: 'CALCULATED',
        rateSourceId: liveRate.rateEntryId,
        calculationVersion: 1,
        isDeleted: false,
        isReversed: false,
        recordVersion: nextVersion,
        syncUuid,
        modifiedAt: now,
      };

      await commitSyncPlanAtomic(
        ctx,
        [
          {
            entityType: 'MILK_COLLECTION',
            localRecordId: collectionId,
            syncUuid,
            operationType: editing ? 'UPDATE' : 'CREATE',
            payload: payload as unknown as Record<string, unknown>,
            recordVersion: nextVersion,
            financialProtected: true,
            existingMeta: editing?.meta,
          },
        ],
        {
          moduleName: 'MILK_COLLECTION',
          recordId: String(collectionId),
          actionType: editing ? 'UPDATE' : 'CREATE',
          diffSummary: `${selectedCustomer.data.customerCode} · ${date} ${session} ${milkType} · ${payload.liters}L (F:${payload.fat}/S:${payload.snf}) @ ₹${payload.ratePerLiter}`,
        }
      );

      resetForm();
      onToast({ kind: 'success', text: editing ? 'Collection updated.' : 'Milk collection saved & synced.' });
    } catch (err) {
      onToast({ kind: 'error', text: err instanceof Error ? err.message : 'Save failed.' });
    } finally {
      setSaving(false);
    }
  };

  const softDeleteItems = async (items: SyncedItem<MilkCollection>[]) => {
    if (items.length === 0) return;
    const now = Date.now();
    await commitSyncPlanAtomic(
      ctx,
      items.map((item) => {
        const nextVersion = item.meta.recordVersion + 1;
        return {
          entityType: 'MILK_COLLECTION' as const,
          localRecordId: item.data.collectionId,
          syncUuid: item.meta.syncUuid,
          operationType: 'SOFT_DELETE' as const,
          payload: {
            ...item.data,
            isDeleted: true,
            recordVersion: nextVersion,
            modifiedAt: now,
          },
          recordVersion: nextVersion,
          deleted: true,
          financialProtected: true,
          existingMeta: item.meta,
        };
      }),
      {
        moduleName: 'MILK_COLLECTION',
        recordId: items.length === 1 ? String(items[0].data.collectionId) : `BULK_${items.length}`,
        actionType: 'SOFT_DELETE',
        diffSummary: `Moved ${items.length} collection record(s) to Recycle Bin`,
      },
      {
        creates: items.map((item) => ({
          recycleUuid: newUuid('BIN'),
          category: 'MILK_COLLECTION' as const,
          entityType: 'MILK_COLLECTION',
          originalRecordId: item.data.collectionId,
          displayTitle: `${item.data.customerNameSnapshot} — ${formatLiters(item.data.liters)}`,
          displaySubtitle: `${item.data.collectionDate} · ${item.data.session} · ${item.data.milkType} · ${formatInr(item.data.totalAmount)}`,
          deletionReason: formatDeletionReasonWithSyncUuid(
            'Deleted from Web Portal',
            item.meta.syncUuid
          ),
        })),
      }
    );
  };

  const handleConfirmSingleDelete = async () => {
    if (!deleteTarget) return;
    const item = deleteTarget;
    setDeleteTarget(null);
    try {
      await softDeleteItems([item]);
      setSelectedIds((prev) => {
        if (!prev.has(item.meta.syncUuid)) return prev;
        const next = new Set(prev);
        next.delete(item.meta.syncUuid);
        return next;
      });
      onToast({ kind: 'success', text: lang === 'mr' ? 'नोंद रीसायकल बिनमध्ये हलवली.' : 'Entry moved to Recycle Bin.' });
    } catch (err) {
      onToast({ kind: 'error', text: err instanceof Error ? err.message : 'Delete failed.' });
    }
  };

  const handleBulkDelete = async () => {
    const targets = daySessionCols.filter((c) => selectedIds.has(c.meta.syncUuid));
    setBulkDeleteOpen(false);
    if (targets.length === 0) return;
    try {
      await softDeleteItems(targets);
      setSelectedIds(new Set());
      onToast({ kind: 'success', text: `${targets.length} record(s) moved to Recycle Bin.` });
    } catch (err) {
      onToast({ kind: 'error', text: err instanceof Error ? err.message : 'Bulk delete failed.' });
    }
  };

  return (
    <div className="space-y-5">
      {/* Entry form */}
      <form onSubmit={handleSave} className="ds-card p-5 space-y-4">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <h2 className="text-base font-bold">
            {editing
              ? lang === 'mr'
                ? 'दूध संकलन संपादित करा'
                : 'Edit Milk Collection'
              : lang === 'mr'
                ? 'नवीन दूध संकलन नोंदवा'
                : 'Record Milk Collection'}
          </h2>
          {editing && (
            <button type="button" onClick={resetForm} className="text-xs font-semibold text-primary underline cursor-pointer">
              Cancel edit
            </button>
          )}
        </div>

        <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-6 gap-3">
          <div>
            <label className="block text-xs font-semibold mb-1">Date</label>
            <input type="date" required value={date} onChange={(e) => setDate(e.target.value)} className="ds-input" />
          </div>
          <div>
            <label className="block text-xs font-semibold mb-1">Session</label>
            <select value={session} onChange={(e) => setSession(e.target.value as CollectionSession)} className="ds-input">
              <option value="MORNING">{copy.morning}</option>
              <option value="EVENING">{copy.evening}</option>
            </select>
          </div>
          <div className="lg:col-span-2">
            <label className="block text-xs font-semibold mb-1">Producer *</label>
            <select required value={customerUuid} onChange={(e) => handleSelectCustomer(e.target.value)} className="ds-input">
              <option value="">Select producer...</option>
              {activeCustomers.map((c) => (
                <option key={c.meta.syncUuid} value={c.meta.syncUuid}>
                  {c.data.customerCode} — {c.data.customerName} ({c.data.milkType})
                </option>
              ))}
            </select>
          </div>
          <div>
            <label className="block text-xs font-semibold mb-1">Milk Type</label>
            <select value={milkType} onChange={(e) => setMilkType(e.target.value as 'COW' | 'BUFFALO')} className="ds-input">
              <option value="COW">{copy.cowMilk}</option>
              <option value="BUFFALO">{copy.buffaloMilk}</option>
            </select>
          </div>
          <div>
            <label className="block text-xs font-semibold mb-1">Liters *</label>
            <input type="number" step="0.01" min="0.01" required value={liters} onChange={(e) => setLiters(e.target.value)} className="ds-input" />
          </div>
          <div>
            <label className="block text-xs font-semibold mb-1">FAT % *</label>
            <input type="number" step="0.1" min="0.1" required value={fat} onChange={(e) => setFat(e.target.value)} className="ds-input" />
          </div>
          <div>
            <label className="block text-xs font-semibold mb-1">SNF % *</label>
            <input type="number" step="0.1" min="0.1" required value={snf} onChange={(e) => setSnf(e.target.value)} className="ds-input" />
          </div>
          <div className="sm:col-span-2 lg:col-span-4 flex flex-col justify-end">
            {hasInputs && selectedCustomer && !validation.valid ? (
              <div className="p-2.5 rounded-xl bg-red-50 border border-red-200 dark:bg-red-950/50 dark:border-red-800 text-red-800 dark:text-red-200 text-xs font-semibold flex items-center gap-2">
                <AlertTriangle className="h-4 w-4 shrink-0" />
                <span>
                  {validation.code === 'RATE_UNAVAILABLE'
                    ? copy.rateUnavailableAlert
                    : validation.message}
                </span>
              </div>
            ) : hasInputs && !liveRate ? (
              <div className="p-2.5 rounded-xl bg-red-50 border border-red-200 dark:bg-red-950/50 dark:border-red-800 text-red-800 dark:text-red-200 text-xs font-semibold flex items-center gap-2">
                <AlertTriangle className="h-4 w-4 shrink-0" />
                <span>{copy.rateUnavailableAlert}</span>
              </div>
            ) : liveRate ? (
              <div className="p-2.5 rounded-xl bg-emerald-50 border border-emerald-200 dark:bg-emerald-950/50 dark:border-emerald-800 text-emerald-900 dark:text-emerald-100 text-xs font-semibold flex flex-wrap items-center justify-between gap-2">
                <span className="flex items-center gap-1.5">
                  <CheckCircle2 className="h-4 w-4 shrink-0" />
                  Chart: {liveRate.chartName} · ₹{formatMoney(liveRate.ratePerLiter)}/L
                </span>
                <span className="text-sm font-extrabold">Total: {formatInr(liveRate.totalAmount)}</span>
              </div>
            ) : (
              <div className="p-2.5 rounded-xl bg-slate-50 dark:bg-slate-800 text-xs text-muted">
                Enter liters, FAT, and SNF to validate against active settings and rate charts.
              </div>
            )}
          </div>
        </div>

        <div className="flex justify-end">
          <button type="submit" disabled={saving || !validation.valid} className="ds-btn-primary">
            {saving && <Loader2 className="h-4 w-4 animate-spin" />}
            <Droplets className="h-4 w-4" />
            <span>{editing ? 'Update Collection' : copy.save}</span>
          </button>
        </div>
      </form>

      {/* Tabs: entries vs attendance */}
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="inline-flex p-1 rounded-xl bg-slate-200/70 dark:bg-slate-800">
          <button
            type="button"
            onClick={() => setTab('entries')}
            className={`px-4 py-1.5 rounded-lg text-xs font-semibold cursor-pointer ${tab === 'entries' ? 'bg-surface shadow-sm' : 'text-muted'}`}
          >
            Entries ({daySessionCols.length})
          </button>
          <button
            type="button"
            onClick={() => setTab('attendance')}
            className={`px-4 py-1.5 rounded-lg text-xs font-semibold cursor-pointer ${tab === 'attendance' ? 'bg-surface shadow-sm' : 'text-muted'}`}
          >
            Present / Absent ({attendance.present.length}/{attendance.absent.length})
          </button>
        </div>
        {tab === 'entries' && selectedIds.size > 0 && (
          <button
            type="button"
            onClick={() => setBulkDeleteOpen(true)}
            className="inline-flex items-center gap-1.5 px-3 py-2 rounded-lg text-xs font-semibold bg-red-600 text-white hover:bg-red-700 cursor-pointer"
          >
            <Trash2 className="h-3.5 w-3.5" />
            <span>Delete Selected ({selectedIds.size})</span>
          </button>
        )}
      </div>

      {tab === 'entries' ? (
        <div className="space-y-3">
          {daySessionCols.length > 0 && (
            <div className="flex flex-wrap items-center gap-2">
              <div className="relative flex-1 min-w-[200px] max-w-sm">
                <Search className="h-4 w-4 text-slate-400 absolute left-3 top-1/2 -translate-y-1/2" />
                <input
                  type="text"
                  value={entrySearch}
                  onChange={(e) => setEntrySearch(e.target.value)}
                  placeholder={lang === 'mr' ? 'उत्पादक कोड किंवा नाव शोधा...' : 'Search producer code or name...'}
                  className="ds-input pl-9"
                />
              </div>
              <select
                value={entryMilkFilter}
                onChange={(e) => setEntryMilkFilter(e.target.value as typeof entryMilkFilter)}
                className="ds-input w-auto"
              >
                <option value="ALL">{lang === 'mr' ? 'सर्व दूध प्रकार' : 'All Milk Types'}</option>
                <option value="COW">{copy.cowMilk}</option>
                <option value="BUFFALO">{copy.buffaloMilk}</option>
              </select>
            </div>
          )}

          <div className="ds-card overflow-x-auto">
            {visibleCols.length === 0 ? (
              <div className="p-6">
                <EmptyState
                  title={
                    daySessionCols.length === 0
                      ? `No entries for ${date} (${session})`
                      : lang === 'mr'
                        ? 'फिल्टरशी जुळणाऱ्या नोंदी नाहीत'
                        : 'No entries match current filter'
                  }
                  icon={<Droplets className="h-8 w-8" />}
                />
              </div>
            ) : (
              <table className="w-full text-sm">
                <thead>
                  <tr className="text-left text-xs uppercase text-muted bg-slate-50 dark:bg-slate-800/60 border-b border-slate-200 dark:border-slate-700">
                    <th className="py-3 px-4 w-8">
                      <input
                        type="checkbox"
                        aria-label="Select all"
                        checked={visibleCols.length > 0 && visibleCols.every((c) => selectedIds.has(c.meta.syncUuid))}
                        onChange={(e) =>
                          setSelectedIds(e.target.checked ? new Set(visibleCols.map((c) => c.meta.syncUuid)) : new Set())
                        }
                      />
                    </th>
                    <th className="py-3 px-3">Producer</th>
                    <th className="py-3 px-3">Milk</th>
                    <th className="py-3 px-3">Liters</th>
                    <th className="py-3 px-3">FAT / SNF</th>
                    <th className="py-3 px-3">Rate</th>
                    <th className="py-3 px-3">Amount</th>
                    <th className="py-3 px-4 text-right">Actions</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-slate-100 dark:divide-slate-800">
                  {visibleCols.map((item) => {
                    const c = item.data;
                    const checked = selectedIds.has(item.meta.syncUuid);
                    return (
                      <tr key={item.meta.recordKey}>
                        <td className="py-3 px-4">
                          <input
                            type="checkbox"
                            checked={checked}
                            onChange={(e) => {
                              const next = new Set(selectedIds);
                              if (e.target.checked) next.add(item.meta.syncUuid);
                              else next.delete(item.meta.syncUuid);
                              setSelectedIds(next);
                            }}
                          />
                        </td>
                        <td className="py-3 px-3">
                          <p className="font-semibold">{c.customerNameSnapshot}</p>
                          <p className="text-xs text-muted font-mono">{c.customerCodeSnapshot}</p>
                        </td>
                        <td className="py-3 px-3">
                          <Badge tone={c.milkType === 'BUFFALO' ? 'buffalo' : 'cow'}>{c.milkType}</Badge>
                        </td>
                        <td className="py-3 px-3 font-semibold">{c.liters.toFixed(2)} L</td>
                        <td className="py-3 px-3 font-mono text-xs">{c.fat} / {c.snf}</td>
                        <td className="py-3 px-3 text-xs">₹{c.ratePerLiter}</td>
                        <td className="py-3 px-3 font-bold text-primary-dark dark:text-primary-light">{formatInr(c.totalAmount)}</td>
                        <td className="py-3 px-4">
                          <div className="flex justify-end gap-1">
                            <button type="button" onClick={() => handleEdit(item)} className="p-1.5 rounded-lg hover:bg-slate-100 dark:hover:bg-slate-800 cursor-pointer" aria-label="Edit">
                              <Pencil className="h-4 w-4" />
                            </button>
                            <button
                              type="button"
                              onClick={() => setDeleteTarget(item)}
                              className="p-1.5 rounded-lg text-red-600 hover:bg-red-50 dark:hover:bg-red-950/40 cursor-pointer"
                              aria-label="Delete"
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
            )}
          </div>
        </div>
      ) : (
        <div className="space-y-4">
          <div className="grid grid-cols-1 sm:grid-cols-2 gap-4">
            <StatCard label="Present Producers" value={String(attendance.present.length)} icon={<UserCheck className="h-5 w-5" />} accent="success" />
            <StatCard label="Absent Producers" value={String(attendance.absent.length)} icon={<UserX className="h-5 w-5" />} accent="warning" />
          </div>
          <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
            <div className="ds-card p-4">
              <h3 className="text-sm font-bold text-emerald-700 dark:text-emerald-300 mb-3">Present ({date} · {session})</h3>
              <div className="flex flex-wrap gap-2">
                {attendance.present.map((c) => (
                  <Badge key={c.meta.syncUuid} tone="success">{c.data.customerCode} · {c.data.customerName}</Badge>
                ))}
                {attendance.present.length === 0 && <p className="text-xs text-muted">None yet.</p>}
              </div>
            </div>
            <div className="ds-card p-4">
              <h3 className="text-sm font-bold text-amber-800 dark:text-amber-300 mb-3">Absent ({date} · {session})</h3>
              <div className="flex flex-wrap gap-2">
                {attendance.absent.map((c) => (
                  <Badge key={c.meta.syncUuid} tone="warning">{c.data.customerCode} · {c.data.customerName}</Badge>
                ))}
                {attendance.absent.length === 0 && <p className="text-xs text-muted">All active producers poured milk!</p>}
              </div>
            </div>
          </div>
        </div>
      )}

      <ConfirmDialog
        open={Boolean(deleteTarget)}
        title={lang === 'mr' ? 'दूध संकलन नोंद हटवायची?' : 'Move Collection to Recycle Bin?'}
        message={
          deleteTarget
            ? lang === 'mr'
              ? `"${deleteTarget.data.customerNameSnapshot}" ची ${formatLiters(deleteTarget.data.liters)} (${deleteTarget.data.collectionDate}) ही नोंद रीसायकल बिनमध्ये हलवली जाईल.`
              : `Move "${deleteTarget.data.customerNameSnapshot}" (${formatLiters(deleteTarget.data.liters)} on ${deleteTarget.data.collectionDate}) to the Recycle Bin?`
            : ''
        }
        confirmLabel={lang === 'mr' ? 'रीसायकल बिनमध्ये हलवा' : 'Move to Recycle Bin'}
        cancelLabel={copy.cancel}
        danger
        onCancel={() => setDeleteTarget(null)}
        onConfirm={handleConfirmSingleDelete}
      />

      <ConfirmDialog
        open={bulkDeleteOpen}
        title="Bulk Delete Collections?"
        message={`Move ${selectedIds.size} selected milk collection record(s) to the Recycle Bin?`}
        confirmLabel="Move to Recycle Bin"
        danger
        onCancel={() => setBulkDeleteOpen(false)}
        onConfirm={handleBulkDelete}
      />
    </div>
  );
}

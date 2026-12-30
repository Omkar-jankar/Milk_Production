import React, { useMemo, useRef, useState } from 'react';
import { Loader2, Pencil, Plus, Search, Wallet } from 'lucide-react';
import type {
  AdvanceDeductionMode,
  AppLanguage,
  AppSettingsPayload,
  CustomerAdvance,
  OwnerWorkspaceData,
  SyncedItem,
} from '../../types';
import { t } from '../../lib/i18n';
import { newUuid } from '../../lib/crypto';
import { formatInr, formatMoney, parseMoney, todayIsoDate } from '../../lib/format';
import { fromPaise, toPaise } from '../../lib/billEngine';
import {
  buildAdjustAdvancePlan,
  buildCreateAdvancePlan,
  buildEditAdvancePlan,
} from '../../lib/advanceEngine';
import { Badge, EmptyState, Modal, StatCard, type ToastMessage } from '../../components/UiKit';
import {
  type TenantWriteContext,
  commitSyncPlanAtomic,
} from '../../services/syncService';

interface AdvancesPageProps {
  data: OwnerWorkspaceData;
  ctx: TenantWriteContext;
  lang: AppLanguage;
  onToast: (toast: Omit<ToastMessage, 'id'>) => void;
}

export function AdvancesPage({ data, ctx, lang, onToast }: AdvancesPageProps) {
  const copy = t(lang);
  const [issueOpen, setIssueOpen] = useState(false);
  const [editTarget, setEditTarget] = useState<SyncedItem<CustomerAdvance> | null>(null);
  const [adjustTarget, setAdjustTarget] = useState<SyncedItem<CustomerAdvance> | null>(null);
  const [saving, setSaving] = useState(false);
  const [search, setSearch] = useState('');
  const [statusFilter, setStatusFilter] = useState<'ALL' | 'OPEN' | 'PARTIAL' | 'CLOSED' | 'CANCELLED'>('ALL');
  const submittingRef = useRef(false);
  const draftAdvanceUuidRef = useRef('');
  const draftAdjUuidRef = useRef('');

  const [form, setForm] = useState({
    customerUuid: '',
    advanceDate: todayIsoDate(),
    amount: '',
    purpose: 'Advance',
    paymentMode: 'CASH',
    referenceNumber: '',
    remarks: '',
  });
  const [editForm, setEditForm] = useState({
    advanceDate: todayIsoDate(),
    originalAmount: '',
    purpose: 'Advance',
    paymentMode: 'CASH',
    referenceNumber: '',
    remarks: '',
  });
  const [adjustAmount, setAdjustAmount] = useState('');
  const [adjustKind, setAdjustKind] = useState<'BILL_ADJUSTMENT' | 'CASH_RETURN'>('BILL_ADJUSTMENT');
  const [adjustPaymentMode, setAdjustPaymentMode] = useState('CASH');
  const [adjustReferenceNumber, setAdjustReferenceNumber] = useState('');
  const [adjustRemarks, setAdjustRemarks] = useState('');

  const activeCustomers = useMemo(
    () => data.customers.filter((c) => !c.meta.deleted && !c.data.isDeleted),
    [data.customers]
  );

  const advances = useMemo(
    () => data.advances.filter((a) => !a.meta.deleted),
    [data.advances]
  );

  const filteredAdvances = useMemo(() => {
    const q = search.trim().toLowerCase();
    return advances.filter((a) => {
      const st = String(a.data.status || '').toUpperCase();
      if (statusFilter === 'OPEN' && st !== 'OPEN' && st !== 'ACTIVE') return false;
      if (statusFilter === 'PARTIAL' && !st.includes('PARTIAL')) return false;
      if (statusFilter === 'CLOSED' && st !== 'CLOSED' && st !== 'FULLY_ADJUSTED') return false;
      if (statusFilter === 'CANCELLED' && st !== 'CANCELLED' && st !== 'REVERSED') return false;
      if (!q) return true;
      return (
        String(a.data.customerCodeSnapshot || '').toLowerCase().includes(q) ||
        String(a.data.purpose || '').toLowerCase().includes(q) ||
        String(a.data.paymentMode || '').toLowerCase().includes(q) ||
        String(a.data.referenceNumber || '').toLowerCase().includes(q)
      );
    });
  }, [advances, search, statusFilter]);

  const currentMode: AdvanceDeductionMode =
    data.appSettings?.data.advanceDeductionMode || 'AUTO_DEDUCTION';
  const fixedAmount = data.appSettings?.data.fixedAdvanceDeductionAmount || '0.00';

  const totals = useMemo(() => {
    const activeSet = advances.filter(
      (a) => a.data.status !== 'CANCELLED' && a.data.status !== 'REVERSED'
    );
    const issuedPaise = activeSet.reduce((s, a) => s + Math.max(0, toPaise(a.data.originalAmount)), 0);
    const remainingPaise = activeSet
      .filter((a) => a.data.status !== 'CLOSED' && a.data.status !== 'FULLY_ADJUSTED')
      .reduce((s, a) => s + Math.max(0, toPaise(a.data.remainingAmount)), 0);
    return {
      issued: fromPaise(issuedPaise),
      remaining: fromPaise(remainingPaise),
      adjusted: fromPaise(Math.max(0, issuedPaise - remainingPaise)),
    };
  }, [advances]);

  const handleSaveDeductionMode = async (mode: AdvanceDeductionMode, fixedVal: string) => {
    try {
      const existing = data.appSettings;
      const nextVersion = existing ? existing.meta.recordVersion + 1 : 1;
      const syncUuid = existing ? existing.meta.syncUuid : newUuid('SET');
      const payload: AppSettingsPayload = existing
        ? {
            ...existing.data,
            advanceDeductionMode: mode,
            fixedAdvanceDeductionAmount: formatMoney(fixedVal),
            recordVersion: nextVersion,
            updatedAt: Date.now(),
          }
        : {
            settingId: 1,
            selectedLanguage: lang,
            themeMode: 'light',
            autoLockEnabled: false,
            autoLockTimeoutMinutes: 5,
            allowFutureCollectionDate: false,
            minFatLimit: 2.0,
            maxFatLimit: 12.0,
            minSnfLimit: 7.0,
            maxSnfLimit: 11.0,
            variationAlertsEnabled: true,
            variationLookbackCount: 7,
            variationMinSamples: 3,
            qtyVariationPercent: 25,
            fatVariationTolerance: 0.8,
            snfVariationTolerance: 0.5,
            advanceDeductionMode: mode,
            fixedAdvanceDeductionAmount: formatMoney(fixedVal),
            recordVersion: 1,
            syncUuid,
            updatedAt: Date.now(),
          };
      await commitSyncPlanAtomic(
        ctx,
        [
          {
            entityType: 'APP_SETTINGS',
            localRecordId: payload.settingId,
            syncUuid,
            operationType: existing ? 'UPDATE' : 'CREATE',
            payload: payload as unknown as Record<string, unknown>,
            recordVersion: nextVersion,
            existingMeta: existing?.meta,
          },
        ],
        {
          moduleName: 'APP_SETTINGS',
          recordId: String(payload.settingId),
          actionType: 'UPDATE_ADVANCE_MODE',
          diffSummary: `Advance deduction mode set to ${mode} (Fixed: ${formatInr(fixedVal)})`,
        }
      );
      onToast({ kind: 'success', text: `Advance deduction mode updated to ${mode}.` });
    } catch (err) {
      onToast({ kind: 'error', text: err instanceof Error ? err.message : 'Mode update failed.' });
    }
  };

  const openIssueModal = () => {
    draftAdvanceUuidRef.current = newUuid('ADV');
    setIssueOpen(true);
  };

  const openEditModal = (item: SyncedItem<CustomerAdvance>) => {
    setEditTarget(item);
    setEditForm({
      advanceDate: item.data.advanceDate,
      originalAmount: item.data.originalAmount,
      purpose: item.data.purpose || 'Advance',
      paymentMode: item.data.paymentMode || 'CASH',
      referenceNumber: item.data.referenceNumber || '',
      remarks: item.data.remarks || '',
    });
  };

  const openAdjustModal = (item: SyncedItem<CustomerAdvance>) => {
    draftAdjUuidRef.current = newUuid('ADJ');
    setAdjustTarget(item);
    setAdjustAmount(item.data.remainingAmount);
    setAdjustKind('BILL_ADJUSTMENT');
    setAdjustPaymentMode('CASH');
    setAdjustReferenceNumber('');
    setAdjustRemarks('');
  };

  const handleIssueAdvance = async (e: React.FormEvent) => {
    e.preventDefault();
    if (submittingRef.current) return;
    const customer = activeCustomers.find((c) => c.meta.syncUuid === form.customerUuid);
    const amount = parseMoney(form.amount);
    if (!customer || amount <= 0) {
      onToast({ kind: 'error', text: 'Select a producer and enter a positive advance amount.' });
      return;
    }
    submittingRef.current = true;
    setSaving(true);
    try {
      const plan = buildCreateAdvancePlan({
        data,
        customer,
        advanceDate: form.advanceDate,
        amount,
        purpose: form.purpose,
        paymentMode: form.paymentMode,
        referenceNumber: form.referenceNumber,
        remarks: form.remarks,
        advanceSyncUuid: draftAdvanceUuidRef.current || undefined,
        uuidFactory: newUuid,
      });
      await commitSyncPlanAtomic(ctx, plan.writes, plan.audit);
      setIssueOpen(false);
      draftAdvanceUuidRef.current = '';
      setForm({
        customerUuid: '',
        advanceDate: todayIsoDate(),
        amount: '',
        purpose: 'Advance',
        paymentMode: 'CASH',
        referenceNumber: '',
        remarks: '',
      });
      onToast({ kind: 'success', text: 'Advance issued atomically & ledger posted.' });
    } catch (err) {
      onToast({ kind: 'error', text: err instanceof Error ? err.message : 'Failed to issue advance.' });
    } finally {
      submittingRef.current = false;
      setSaving(false);
    }
  };

  const handleEditAdvance = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!editTarget || submittingRef.current) return;
    const originalAmount = parseMoney(editForm.originalAmount);
    if (originalAmount <= 0) {
      onToast({ kind: 'error', text: 'Enter a positive advance amount.' });
      return;
    }
    submittingRef.current = true;
    setSaving(true);
    try {
      const plan = buildEditAdvancePlan({
        data,
        existing: editTarget,
        advanceDate: editForm.advanceDate,
        originalAmount,
        purpose: editForm.purpose,
        paymentMode: editForm.paymentMode,
        referenceNumber: editForm.referenceNumber,
        remarks: editForm.remarks,
        uuidFactory: newUuid,
      });
      await commitSyncPlanAtomic(ctx, plan.writes, plan.audit);
      setEditTarget(null);
      onToast({ kind: 'success', text: 'Advance updated atomically & ledger adjusted.' });
    } catch (err) {
      onToast({ kind: 'error', text: err instanceof Error ? err.message : 'Failed to update advance.' });
    } finally {
      submittingRef.current = false;
      setSaving(false);
    }
  };

  const handleAdjust = async (e: React.FormEvent) => {
    if (!adjustTarget || submittingRef.current) return;
    e.preventDefault();
    const amount = parseMoney(adjustAmount);
    const remaining = parseMoney(adjustTarget.data.remainingAmount);
    if (amount <= 0 || amount > remaining) {
      onToast({ kind: 'error', text: `Enter an amount between ₹0.01 and ${formatInr(remaining)}.` });
      return;
    }
    submittingRef.current = true;
    setSaving(true);
    try {
      const plan = buildAdjustAdvancePlan({
        data,
        existing: adjustTarget,
        adjustmentDate: todayIsoDate(),
        amount,
        adjustmentKind: adjustKind,
        paymentMode: adjustKind === 'CASH_RETURN' ? adjustPaymentMode : null,
        referenceNumber: adjustReferenceNumber,
        remarks: adjustRemarks,
        adjustmentSyncUuid: draftAdjUuidRef.current || undefined,
        uuidFactory: newUuid,
      });
      await commitSyncPlanAtomic(ctx, plan.writes, plan.audit);
      setAdjustTarget(null);
      draftAdjUuidRef.current = '';
      setAdjustAmount('');
      setAdjustReferenceNumber('');
      setAdjustRemarks('');
      onToast({
        kind: 'success',
        text:
          adjustKind === 'CASH_RETURN'
            ? 'Advance repayment recorded atomically.'
            : 'Advance adjustment recorded atomically.',
      });
    } catch (err) {
      onToast({ kind: 'error', text: err instanceof Error ? err.message : 'Adjustment failed.' });
    } finally {
      submittingRef.current = false;
      setSaving(false);
    }
  };

  return (
    <div className="space-y-5">
      <div className="grid grid-cols-1 sm:grid-cols-3 gap-4">
        <StatCard label="Total Issued" value={formatInr(totals.issued)} icon={<Wallet className="h-5 w-5" />} accent="primary" />
        <StatCard label="Recovered / Adjusted" value={formatInr(totals.adjusted)} icon={<Wallet className="h-5 w-5" />} accent="success" />
        <StatCard label="Remaining Outstanding" value={formatInr(totals.remaining)} icon={<Wallet className="h-5 w-5" />} accent="warning" />
      </div>

      {/* Advance deduction mode card */}
      <div className="ds-card p-5 space-y-3">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div>
            <h3 className="text-sm font-bold">Advance Deduction Mode (10-Day Bills)</h3>
            <p className="text-xs text-muted">Synced across Android and Web via APP_SETTINGS.</p>
          </div>
          <button type="button" onClick={openIssueModal} className="ds-btn-primary py-2 text-xs">
            <Plus className="h-4 w-4" />
            <span>Issue Advance</span>
          </button>
        </div>
        <div className="grid grid-cols-1 sm:grid-cols-3 gap-2.5">
          {(['AUTO_DEDUCTION', 'MANUAL_ADJUSTMENT', 'FIXED_AMOUNT'] as AdvanceDeductionMode[]).map((mode) => (
            <button
              key={mode}
              type="button"
              onClick={() => handleSaveDeductionMode(mode, fixedAmount)}
              className={`p-3 rounded-xl border text-left transition cursor-pointer ${
                currentMode === mode
                  ? 'border-primary bg-primary-soft text-primary-dark dark:text-primary-light'
                  : 'border-slate-200 dark:border-slate-700 hover:border-primary/40'
              }`}
            >
              <p className="text-xs font-bold">{mode.replace(/_/g, ' ')}</p>
              <p className="text-[11px] opacity-80 mt-0.5">
                {mode === 'AUTO_DEDUCTION'
                  ? 'Automatically deducts pending balance in bills.'
                  : mode === 'MANUAL_ADJUSTMENT'
                    ? 'Owner chooses deduction amount manually.'
                    : `Default fixed deduction: ${formatInr(fixedAmount)}.`}
              </p>
            </button>
          ))}
        </div>
      </div>

      {/* Filter bar */}
      <div className="flex flex-wrap items-center gap-2">
        <div className="relative flex-1 min-w-[200px] max-w-sm">
          <Search className="h-4 w-4 text-slate-400 absolute left-3 top-1/2 -translate-y-1/2" />
          <input
            type="text"
            value={search}
            onChange={(e) => setSearch(e.target.value)}
            placeholder={lang === 'mr' ? 'उत्पादक कोड, कारण किंवा संदर्भ शोधा...' : 'Search producer code, purpose, or ref...'}
            className="ds-input pl-9"
          />
        </div>
        <select
          value={statusFilter}
          onChange={(e) => setStatusFilter(e.target.value as typeof statusFilter)}
          className="ds-input w-auto"
        >
          <option value="ALL">{lang === 'mr' ? 'सर्व स्थिती' : 'All Statuses'}</option>
          <option value="OPEN">{lang === 'mr' ? 'सुरू (OPEN)' : 'OPEN / ACTIVE'}</option>
          <option value="PARTIAL">{lang === 'mr' ? 'अंशतः वसूल' : 'PARTIAL'}</option>
          <option value="CLOSED">{lang === 'mr' ? 'बंद / पूर्ण वसूल' : 'CLOSED / ADJUSTED'}</option>
          <option value="CANCELLED">{lang === 'mr' ? 'रद्द / रिव्हर्स' : 'CANCELLED / REVERSED'}</option>
        </select>
      </div>

      {/* Advances table */}
      <div className="ds-card overflow-x-auto">
        {filteredAdvances.length === 0 ? (
          <div className="p-6">
            <EmptyState
              title={
                advances.length === 0
                  ? 'No advances recorded'
                  : lang === 'mr'
                    ? 'फिल्टरशी जुळणारी उचल नाही'
                    : 'No advances match current filter'
              }
              icon={<Wallet className="h-8 w-8" />}
            />
          </div>
        ) : (
          <table className="w-full text-sm">
            <thead>
              <tr className="text-left text-xs uppercase text-muted bg-slate-50 dark:bg-slate-800/60 border-b border-slate-200 dark:border-slate-700">
                <th className="py-3 px-4">Date</th>
                <th className="py-3 px-3">Producer</th>
                <th className="py-3 px-3">Purpose / Mode</th>
                <th className="py-3 px-3">Original</th>
                <th className="py-3 px-3">Remaining</th>
                <th className="py-3 px-3">Status</th>
                <th className="py-3 px-4 text-right">Action</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100 dark:divide-slate-800">
              {filteredAdvances.map((a) => (
                <tr key={a.meta.recordKey}>
                  <td className="py-3 px-4 text-xs">{a.data.advanceDate}</td>
                  <td className="py-3 px-3 font-mono text-xs font-semibold">{a.data.customerCodeSnapshot}</td>
                  <td className="py-3 px-3 text-xs">{a.data.purpose} · {a.data.paymentMode}</td>
                  <td className="py-3 px-3">{formatInr(a.data.originalAmount)}</td>
                  <td className="py-3 px-3 font-bold text-amber-700 dark:text-amber-300">{formatInr(a.data.remainingAmount)}</td>
                  <td className="py-3 px-3">
                    <Badge
                      tone={
                        a.data.status === 'CLOSED' || a.data.status === 'FULLY_ADJUSTED'
                          ? 'success'
                          : a.data.status === 'CANCELLED' || a.data.status === 'REVERSED'
                            ? 'danger'
                            : 'warning'
                      }
                    >
                      {a.data.status}
                    </Badge>
                  </td>
                  <td className="py-3 px-4 text-right">
                    <div className="inline-flex items-center gap-1.5">
                      {a.data.status !== 'CANCELLED' && a.data.status !== 'REVERSED' && (
                        <button
                          type="button"
                          onClick={() => openEditModal(a)}
                          className="ds-btn-secondary py-1.5 px-2 text-xs"
                          title="Edit advance"
                        >
                          <Pencil className="h-3.5 w-3.5" />
                        </button>
                      )}
                      {toPaise(a.data.remainingAmount) > 0 &&
                        a.data.status !== 'CANCELLED' &&
                        a.data.status !== 'REVERSED' && (
                          <button
                            type="button"
                            onClick={() => openAdjustModal(a)}
                            className="ds-btn-secondary py-1.5 px-2.5 text-xs"
                          >
                            Adjust / Repay
                          </button>
                        )}
                    </div>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
      </div>

      <Modal open={issueOpen} title="Issue Producer Advance" onClose={() => setIssueOpen(false)}>
        <form onSubmit={handleIssueAdvance} className="space-y-3">
          <div>
            <label className="block text-xs font-semibold mb-1">Producer *</label>
            <select required value={form.customerUuid} onChange={(e) => setForm({ ...form, customerUuid: e.target.value })} className="ds-input">
              <option value="">Select producer...</option>
              {activeCustomers.map((c) => (
                <option key={c.meta.syncUuid} value={c.meta.syncUuid}>
                  {c.data.customerCode} — {c.data.customerName}
                </option>
              ))}
            </select>
          </div>
          <div className="grid grid-cols-2 gap-3">
            <div>
              <label className="block text-xs font-semibold mb-1">Date</label>
              <input type="date" required value={form.advanceDate} onChange={(e) => setForm({ ...form, advanceDate: e.target.value })} className="ds-input" />
            </div>
            <div>
              <label className="block text-xs font-semibold mb-1">Amount (₹) *</label>
              <input type="number" step="0.01" min="1" required value={form.amount} onChange={(e) => setForm({ ...form, amount: e.target.value })} className="ds-input" />
            </div>
          </div>
          <div className="grid grid-cols-2 gap-3">
            <div>
              <label className="block text-xs font-semibold mb-1">Payment Mode</label>
              <select value={form.paymentMode} onChange={(e) => setForm({ ...form, paymentMode: e.target.value })} className="ds-input">
                <option value="CASH">CASH</option>
                <option value="UPI">UPI</option>
                <option value="BANK">BANK</option>
              </select>
            </div>
            <div>
              <label className="block text-xs font-semibold mb-1">Purpose</label>
              <input value={form.purpose} onChange={(e) => setForm({ ...form, purpose: e.target.value })} className="ds-input" />
            </div>
          </div>
          <input placeholder="Reference # (optional)" value={form.referenceNumber} onChange={(e) => setForm({ ...form, referenceNumber: e.target.value })} className="ds-input" />
          <input placeholder="Remarks (optional)" value={form.remarks} onChange={(e) => setForm({ ...form, remarks: e.target.value })} className="ds-input" />
          <div className="flex justify-end gap-2 pt-2">
            <button type="button" onClick={() => setIssueOpen(false)} className="ds-btn-secondary">{copy.cancel}</button>
            <button type="submit" disabled={saving} className="ds-btn-primary">
              {saving && <Loader2 className="h-4 w-4 animate-spin" />}
              <span>Issue Advance</span>
            </button>
          </div>
        </form>
      </Modal>

      <Modal open={Boolean(editTarget)} title={`Edit Advance (${editTarget?.data.customerCodeSnapshot || ''})`} onClose={() => setEditTarget(null)}>
        <form onSubmit={handleEditAdvance} className="space-y-3">
          <div className="grid grid-cols-2 gap-3">
            <div>
              <label className="block text-xs font-semibold mb-1">Date</label>
              <input type="date" required value={editForm.advanceDate} onChange={(e) => setEditForm({ ...editForm, advanceDate: e.target.value })} className="ds-input" />
            </div>
            <div>
              <label className="block text-xs font-semibold mb-1">Original Amount (₹) *</label>
              <input type="number" step="0.01" min="0.01" required value={editForm.originalAmount} onChange={(e) => setEditForm({ ...editForm, originalAmount: e.target.value })} className="ds-input" />
            </div>
          </div>
          <div className="grid grid-cols-2 gap-3">
            <div>
              <label className="block text-xs font-semibold mb-1">Payment Mode</label>
              <select value={editForm.paymentMode} onChange={(e) => setEditForm({ ...editForm, paymentMode: e.target.value })} className="ds-input">
                <option value="CASH">CASH</option>
                <option value="UPI">UPI</option>
                <option value="BANK">BANK</option>
              </select>
            </div>
            <div>
              <label className="block text-xs font-semibold mb-1">Purpose</label>
              <input value={editForm.purpose} onChange={(e) => setEditForm({ ...editForm, purpose: e.target.value })} className="ds-input" />
            </div>
          </div>
          <input placeholder="Reference # (optional)" value={editForm.referenceNumber} onChange={(e) => setEditForm({ ...editForm, referenceNumber: e.target.value })} className="ds-input" />
          <input placeholder="Remarks (optional)" value={editForm.remarks} onChange={(e) => setEditForm({ ...editForm, remarks: e.target.value })} className="ds-input" />
          <div className="flex justify-end gap-2 pt-2">
            <button type="button" onClick={() => setEditTarget(null)} className="ds-btn-secondary">{copy.cancel}</button>
            <button type="submit" disabled={saving} className="ds-btn-primary">
              {saving && <Loader2 className="h-4 w-4 animate-spin" />}
              <span>Save Changes</span>
            </button>
          </div>
        </form>
      </Modal>

      <Modal open={Boolean(adjustTarget)} title={`Adjust / Repay Advance (${adjustTarget?.data.customerCodeSnapshot || ''})`} onClose={() => setAdjustTarget(null)}>
        <form onSubmit={handleAdjust} className="space-y-3">
          <p className="text-xs text-muted">
            Current remaining balance: <strong>{formatInr(adjustTarget?.data.remainingAmount)}</strong>
          </p>
          <div className="grid grid-cols-2 gap-3">
            <div>
              <label className="block text-xs font-semibold mb-1">Operation Type</label>
              <select
                value={adjustKind}
                onChange={(e) => setAdjustKind(e.target.value as 'BILL_ADJUSTMENT' | 'CASH_RETURN')}
                className="ds-input"
              >
                <option value="BILL_ADJUSTMENT">Manual Adjustment</option>
                <option value="CASH_RETURN">Cash / UPI Repayment</option>
              </select>
            </div>
            {adjustKind === 'CASH_RETURN' && (
              <div>
                <label className="block text-xs font-semibold mb-1">Payment Mode</label>
                <select value={adjustPaymentMode} onChange={(e) => setAdjustPaymentMode(e.target.value)} className="ds-input">
                  <option value="CASH">CASH</option>
                  <option value="UPI">UPI</option>
                  <option value="BANK">BANK</option>
                </select>
              </div>
            )}
          </div>
          <input type="number" step="0.01" min="0.01" required value={adjustAmount} onChange={(e) => setAdjustAmount(e.target.value)} className="ds-input" placeholder="Amount (₹)" />
          <input value={adjustReferenceNumber} onChange={(e) => setAdjustReferenceNumber(e.target.value)} className="ds-input" placeholder="Reference / UTR # (optional)" />
          <input value={adjustRemarks} onChange={(e) => setAdjustRemarks(e.target.value)} className="ds-input" placeholder="Remarks" />
          <div className="flex justify-end gap-2 pt-2">
            <button type="button" onClick={() => setAdjustTarget(null)} className="ds-btn-secondary">{copy.cancel}</button>
            <button type="submit" disabled={saving} className="ds-btn-primary">
              {saving && <Loader2 className="h-4 w-4 animate-spin" />}
              <span>{adjustKind === 'CASH_RETURN' ? 'Record Repayment' : 'Record Adjustment'}</span>
            </button>
          </div>
        </form>
      </Modal>
    </div>
  );
}

import React, { useMemo, useRef, useState } from 'react';
import { BookOpen, Loader2, Plus, RotateCcw, Search } from 'lucide-react';
import type { AppLanguage, LedgerTransaction, OwnerWorkspaceData, SyncedItem } from '../../types';
import { newUuid } from '../../lib/crypto';
import { formatInr, todayIsoDate } from '../../lib/format';
import { toPaise } from '../../lib/billEngine';
import {
  buildCreateLedgerEntryPlan,
  buildReverseLedgerEntryPlan,
  computeLedgerTotalsPaise,
} from '../../lib/financeIntegrityEngine';
import { Badge, ConfirmDialog, EmptyState, Modal, type ToastMessage } from '../../components/UiKit';
import {
  type TenantWriteContext,
  commitSyncPlanAtomic,
} from '../../services/syncService';

interface LedgerPageProps {
  data: OwnerWorkspaceData;
  ctx: TenantWriteContext;
  lang: AppLanguage;
  onToast: (toast: Omit<ToastMessage, 'id'>) => void;
}

const initialForm = () => ({
  customerUuid: '',
  transactionDate: todayIsoDate(),
  paymentType: 'REGULAR',
  paymentMode: 'CASH',
  direction: 'DEBIT' as 'DEBIT' | 'CREDIT',
  amount: '',
  description: '',
  referenceNumber: '',
});

export function LedgerPage({ data, ctx, lang, onToast }: LedgerPageProps) {
  const [filterCustomerUuid, setFilterCustomerUuid] = useState('');
  const [search, setSearch] = useState('');
  const [statusFilter, setStatusFilter] = useState<'ALL' | 'ACTIVE' | 'REVERSED'>('ALL');
  const [modeFilter, setModeFilter] = useState<'ALL' | 'CASH' | 'UPI' | 'BANK'>('ALL');
  const [reverseTarget, setReverseTarget] = useState<SyncedItem<LedgerTransaction> | null>(null);
  const [modalOpen, setModalOpen] = useState(false);
  const [saving, setSaving] = useState(false);
  const savingRef = useRef(false);
  const submissionUuidRef = useRef<string | null>(null);
  const [form, setForm] = useState(initialForm);

  const activeCustomers = useMemo(
    () => data.customers.filter((c) => !c.meta.deleted && !c.data.isDeleted),
    [data.customers]
  );

  const producerTxns = useMemo(() => {
    return data.ledgerTransactions
      .filter((t) => !t.meta.deleted)
      .filter((t) => !filterCustomerUuid || t.data.customerSyncUuid === filterCustomerUuid);
  }, [data.ledgerTransactions, filterCustomerUuid]);

  const txns = useMemo(() => {
    const q = search.trim().toLowerCase();
    return producerTxns.filter((t) => {
      const isReversed = String(t.data.status || '').toUpperCase() === 'REVERSED';
      if (statusFilter === 'ACTIVE' && isReversed) return false;
      if (statusFilter === 'REVERSED' && !isReversed) return false;
      if (modeFilter !== 'ALL' && String(t.data.paymentMode || '').toUpperCase() !== modeFilter) return false;
      if (!q) return true;
      return (
        String(t.data.customerCodeSnapshot || '').toLowerCase().includes(q) ||
        String(t.data.transactionType || '').toLowerCase().includes(q) ||
        String(t.data.description || '').toLowerCase().includes(q) ||
        String(t.data.referenceNumber || '').toLowerCase().includes(q)
      );
    });
  }, [producerTxns, search, statusFilter, modeFilter]);

  const balance = useMemo(() => computeLedgerTotalsPaise(producerTxns), [producerTxns]);

  const openModal = () => {
    submissionUuidRef.current = newUuid('LED');
    setModalOpen(true);
  };

  const closeModal = () => {
    setModalOpen(false);
    submissionUuidRef.current = null;
  };

  const handleSavePayment = async (e: React.FormEvent) => {
    e.preventDefault();
    if (savingRef.current) return;
    const customer = activeCustomers.find((c) => c.meta.syncUuid === form.customerUuid);
    if (!customer) {
      onToast({ kind: 'error', text: 'Select producer and enter positive amount.' });
      return;
    }
    savingRef.current = true;
    setSaving(true);
    try {
      const syncUuid = submissionUuidRef.current || newUuid('LED');
      submissionUuidRef.current = syncUuid;
      const plan = buildCreateLedgerEntryPlan({
        customer,
        allCustomers: data.customers,
        existingTransactions: data.ledgerTransactions,
        transactionDate: form.transactionDate,
        paymentType: form.paymentType,
        paymentMode: form.paymentMode,
        direction: form.direction,
        amountRaw: form.amount,
        description: form.description,
        referenceNumber: form.referenceNumber,
        syncUuid,
      });
      await commitSyncPlanAtomic(ctx, plan.writes, plan.audit);
      submissionUuidRef.current = null;
      setModalOpen(false);
      setForm(initialForm());
      onToast({ kind: 'success', text: 'Ledger entry & audit saved atomically.' });
    } catch (err) {
      onToast({ kind: 'error', text: err instanceof Error ? err.message : 'Save failed.' });
    } finally {
      savingRef.current = false;
      setSaving(false);
    }
  };

  const handleReverse = async (item: SyncedItem<LedgerTransaction>) => {
    if (savingRef.current) return;
    savingRef.current = true;
    setSaving(true);
    try {
      const plan = buildReverseLedgerEntryPlan(item);
      await commitSyncPlanAtomic(ctx, plan.writes, plan.audit);
      onToast({ kind: 'success', text: 'Transaction marked as REVERSED atomically.' });
    } catch (err) {
      onToast({ kind: 'error', text: err instanceof Error ? err.message : 'Reversal failed.' });
    } finally {
      savingRef.current = false;
      setSaving(false);
    }
  };

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="flex flex-wrap items-center gap-2 flex-1 min-w-0">
          <div className="relative flex-1 min-w-[180px] max-w-xs">
            <Search className="h-4 w-4 text-slate-400 absolute left-3 top-1/2 -translate-y-1/2" />
            <input
              type="text"
              value={search}
              onChange={(e) => setSearch(e.target.value)}
              placeholder={lang === 'mr' ? 'कोड, वर्णन, संदर्भ शोधा...' : 'Search code, description, ref...'}
              className="ds-input pl-9"
            />
          </div>
          <select value={filterCustomerUuid} onChange={(e) => setFilterCustomerUuid(e.target.value)} className="ds-input w-auto max-w-xs">
            <option value="">{lang === 'mr' ? 'सर्व उत्पादक' : 'All Producers'}</option>
            {activeCustomers.map((c) => (
              <option key={c.meta.syncUuid} value={c.meta.syncUuid}>{c.data.customerCode} — {c.data.customerName}</option>
            ))}
          </select>
          <select value={statusFilter} onChange={(e) => setStatusFilter(e.target.value as typeof statusFilter)} className="ds-input w-auto">
            <option value="ALL">{lang === 'mr' ? 'सर्व स्थिती' : 'All Statuses'}</option>
            <option value="ACTIVE">{lang === 'mr' ? 'सक्रिय' : 'ACTIVE'}</option>
            <option value="REVERSED">{lang === 'mr' ? 'रद्द (REVERSED)' : 'REVERSED'}</option>
          </select>
          <select value={modeFilter} onChange={(e) => setModeFilter(e.target.value as typeof modeFilter)} className="ds-input w-auto">
            <option value="ALL">{lang === 'mr' ? 'सर्व पेमेंट मोड' : 'All Modes'}</option>
            <option value="CASH">CASH</option>
            <option value="UPI">UPI</option>
            <option value="BANK">BANK</option>
          </select>
        </div>
        <div className="flex items-center gap-3 flex-wrap">
          <span className="text-xs font-semibold text-muted">
            Credit: <strong className="text-emerald-700 dark:text-emerald-300">{formatInr(balance.totalCredit)}</strong> ·
            Debit: <strong className="text-red-600 dark:text-red-400">{formatInr(balance.totalDebit)}</strong> ·
            Net: <strong>{formatInr(balance.net)}</strong>
          </span>
          <button type="button" onClick={openModal} className="ds-btn-primary py-2 text-xs">
            <Plus className="h-4 w-4" />
            <span>{lang === 'mr' ? 'पेमेंट / नोंद जोडा' : 'Record Payment'}</span>
          </button>
        </div>
      </div>

      <div className="ds-card overflow-x-auto">
        {txns.length === 0 ? (
          <div className="p-6"><EmptyState title="No ledger transactions yet" icon={<BookOpen className="h-8 w-8" />} /></div>
        ) : (
          <table className="w-full text-sm">
            <thead>
              <tr className="text-left text-xs uppercase text-muted bg-slate-50 dark:bg-slate-800/60 border-b border-slate-200 dark:border-slate-700">
                <th className="py-3 px-4">Date</th>
                <th className="py-3 px-3">Producer</th>
                <th className="py-3 px-3">Type / Description</th>
                <th className="py-3 px-3">Credit</th>
                <th className="py-3 px-3">Debit</th>
                <th className="py-3 px-3">Status</th>
                <th className="py-3 px-4 text-right">Action</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100 dark:divide-slate-800">
              {txns.map((t) => (
                <tr key={t.meta.recordKey} className={t.data.status === 'REVERSED' ? 'opacity-60' : ''}>
                  <td className="py-3 px-4 text-xs">{t.data.transactionDate}</td>
                  <td className="py-3 px-3 font-mono text-xs font-semibold">{t.data.customerCodeSnapshot}</td>
                  <td className="py-3 px-3">
                    <p className="text-xs font-semibold">{t.data.transactionType}</p>
                    <p className="text-xs text-muted">{t.data.description}</p>
                  </td>
                  <td className="py-3 px-3 text-emerald-700 dark:text-emerald-300 font-semibold">{toPaise(t.data.creditAmount) > 0 ? formatInr(t.data.creditAmount) : '—'}</td>
                  <td className="py-3 px-3 text-red-600 dark:text-red-400 font-semibold">{toPaise(t.data.debitAmount) > 0 ? formatInr(t.data.debitAmount) : '—'}</td>
                  <td className="py-3 px-3"><Badge tone={t.data.status === 'REVERSED' ? 'danger' : 'success'}>{t.data.status}</Badge></td>
                  <td className="py-3 px-4 text-right">
                    {t.data.status !== 'REVERSED' && (
                      <button
                        type="button"
                        disabled={saving}
                        onClick={() => setReverseTarget(t)}
                        className="ds-btn-secondary py-1 px-2 text-xs"
                        title={lang === 'mr' ? 'नोंद रद्द (रिव्हर्स) करा' : 'Reverse transaction'}
                        aria-label="Reverse transaction"
                      >
                        <RotateCcw className="h-3.5 w-3.5" />
                      </button>
                    )}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
      </div>

      <Modal open={modalOpen} title="Record Ledger Payment / Entry" onClose={closeModal}>
        <form onSubmit={handleSavePayment} className="space-y-3">
          <select required value={form.customerUuid} onChange={(e) => setForm({ ...form, customerUuid: e.target.value })} className="ds-input">
            <option value="">Select producer...</option>
            {activeCustomers.map((c) => <option key={c.meta.syncUuid} value={c.meta.syncUuid}>{c.data.customerCode} — {c.data.customerName}</option>)}
          </select>
          <div className="grid grid-cols-2 gap-3">
            <input type="date" required value={form.transactionDate} onChange={(e) => setForm({ ...form, transactionDate: e.target.value })} className="ds-input" />
            <select value={form.direction} onChange={(e) => setForm({ ...form, direction: e.target.value as 'DEBIT' | 'CREDIT' })} className="ds-input">
              <option value="DEBIT">Debit (Payment Paid)</option>
              <option value="CREDIT">Credit (Payable Added)</option>
            </select>
            <input type="number" step="0.01" min="0.01" required placeholder="Amount (₹)" value={form.amount} onChange={(e) => setForm({ ...form, amount: e.target.value })} className="ds-input" />
            <select value={form.paymentMode} onChange={(e) => setForm({ ...form, paymentMode: e.target.value })} className="ds-input">
              <option value="CASH">CASH</option><option value="UPI">UPI</option><option value="BANK">BANK</option>
            </select>
          </div>
          <select value={form.paymentType} onChange={(e) => setForm({ ...form, paymentType: e.target.value })} className="ds-input">
            <option value="REGULAR">Regular Payment</option>
            <option value="ADVANCE">Advance</option>
            <option value="SETTLEMENT">Final Settlement</option>
          </select>
          <input placeholder="Reference Number (optional, prevents duplicates)" value={form.referenceNumber} onChange={(e) => setForm({ ...form, referenceNumber: e.target.value })} className="ds-input" />
          <input placeholder="Description / Remarks" value={form.description} onChange={(e) => setForm({ ...form, description: e.target.value })} className="ds-input" />
          <div className="flex justify-end gap-2 pt-2">
            <button type="button" onClick={closeModal} className="ds-btn-secondary">Cancel</button>
            <button type="submit" disabled={saving} className="ds-btn-primary">{saving && <Loader2 className="h-4 w-4 animate-spin" />} Save</button>
          </div>
        </form>
      </Modal>
      <ConfirmDialog
        open={Boolean(reverseTarget)}
        title={lang === 'mr' ? 'खातेवही नोंद रिव्हर्स करायची?' : 'Reverse Ledger Transaction?'}
        message={
          reverseTarget
            ? lang === 'mr'
              ? `${reverseTarget.data.customerCodeSnapshot} (${reverseTarget.data.transactionDate}) ची ही नोंद REVERSED म्हणून चिन्हांकित केली जाईल. ऐतिहासिक नोंद जतन राहील.`
              : `Mark ${reverseTarget.data.customerCodeSnapshot} (${reverseTarget.data.transactionDate}) as REVERSED? The historical record will be preserved for audit.`
            : ''
        }
        confirmLabel={lang === 'mr' ? 'रिव्हर्स करा' : 'Reverse Entry'}
        cancelLabel={lang === 'mr' ? 'रद्द करा' : 'Cancel'}
        danger
        onCancel={() => setReverseTarget(null)}
        onConfirm={() => {
          const item = reverseTarget;
          setReverseTarget(null);
          if (item) void handleReverse(item);
        }}
      />
    </div>
  );
}

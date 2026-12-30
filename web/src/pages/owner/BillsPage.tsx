import { useMemo, useState } from 'react';
import { FileSpreadsheet, Loader2, Printer, Save, Search } from 'lucide-react';
import type {
  AppLanguage,
  OwnerWorkspaceData,
  SalarySlip,
} from '../../types';
import { t } from '../../lib/i18n';
import { newUuid } from '../../lib/crypto';
import {
  currentTenDayRange,
  formatInr,
  formatLiters,
  formatMoney,
} from '../../lib/format';
import {
  buildTenDayBillPlan,
  computeBillPreview,
  fromPaise,
  toPaise,
} from '../../lib/billEngine';
import { Badge, EmptyState, Modal, type ToastMessage } from '../../components/UiKit';
import {
  type TenantWriteContext,
  commitSyncPlanAtomic,
} from '../../services/syncService';

interface BillsPageProps {
  data: OwnerWorkspaceData;
  ctx: TenantWriteContext;
  lang: AppLanguage;
  dairyName: string;
  onToast: (toast: Omit<ToastMessage, 'id'>) => void;
}

export function BillsPage({ data, ctx, lang, dairyName, onToast }: BillsPageProps) {
  const copy = t(lang);
  const initialRange = currentTenDayRange();
  const [startDate, setStartDate] = useState(initialRange.start);
  const [endDate, setEndDate] = useState(initialRange.end);
  const [customerUuid, setCustomerUuid] = useState('');
  const [advDeductionInput, setAdvDeductionInput] = useState('');
  const [feedDeductionInput, setFeedDeductionInput] = useState('');
  const [saving, setSaving] = useState(false);
  const [printSlip, setPrintSlip] = useState<SalarySlip | null>(null);
  const [slipSearch, setSlipSearch] = useState('');

  const activeCustomers = useMemo(
    () => data.customers.filter((c) => !c.meta.deleted && !c.data.isDeleted),
    [data.customers]
  );

  const selectedCustomer = useMemo(
    () => activeCustomers.find((c) => c.meta.syncUuid === customerUuid) || null,
    [activeCustomers, customerUuid]
  );

  const allSlips = useMemo(
    () => data.salarySlips.filter((s) => !s.meta.deleted),
    [data.salarySlips]
  );

  const filteredSlips = useMemo(() => {
    const q = slipSearch.trim().toLowerCase();
    if (!q) return allSlips;
    return allSlips.filter((s) =>
      String(s.data.slipNumber || '').toLowerCase().includes(q) ||
      String(s.data.customerCodeSnapshot || '').toLowerCase().includes(q) ||
      String(s.data.periodStartDate || '').toLowerCase().includes(q) ||
      String(s.data.periodEndDate || '').toLowerCase().includes(q)
    );
  }, [allSlips, slipSearch]);

  const calc = useMemo(() => {
    if (!selectedCustomer) return null;
    return computeBillPreview(data, selectedCustomer, startDate, endDate);
  }, [data, selectedCustomer, startDate, endDate]);

  const effectiveAdvPaise =
    advDeductionInput === ''
      ? Math.min(calc?.pendingAdvancePaise || 0, calc?.milkAmountPaise || 0)
      : Math.max(0, toPaise(advDeductionInput));
  const effectiveFeedPaise =
    feedDeductionInput === ''
      ? Math.min(
          calc?.pendingFeedPaise || 0,
          Math.max(0, (calc?.milkAmountPaise || 0) - effectiveAdvPaise)
        )
      : Math.max(0, toPaise(feedDeductionInput));
  const effectiveAdvDed = fromPaise(effectiveAdvPaise);
  const effectiveFeedDed = fromPaise(effectiveFeedPaise);
  const netPayable = fromPaise(
    Math.max(0, (calc?.milkAmountPaise || 0) - effectiveAdvPaise - effectiveFeedPaise)
  );

  const hasUnlinkedPriorDeductions = Boolean(
    calc?.existingSlip &&
      ((toPaise(calc.existingSlip.data.advancesAdjustedText) > 0 &&
        calc.existingAdvanceTxCount === 0) ||
        (toPaise(calc.existingSlip.data.deductionsText) > 0 &&
          calc.existingFeedTxCount === 0))
  );

  const handleSaveBill = async () => {
    if (!selectedCustomer || !calc || saving) return;
    setSaving(true);
    try {
      const plan = buildTenDayBillPlan({
        data,
        customer: selectedCustomer,
        startDate,
        endDate,
        advanceDeduction: effectiveAdvDed,
        feedDeduction: effectiveFeedDed,
        isManuallyEdited: advDeductionInput !== '' || feedDeductionInput !== '',
        actorName: ctx.actorName,
        idFactory: newUuid,
      });

      await commitSyncPlanAtomic(ctx, plan.writes, plan.audit);

      setPrintSlip(plan.salarySlip);
      setAdvDeductionInput('');
      setFeedDeductionInput('');
      onToast({
        kind: 'success',
        text: plan.summary.isRegeneration
          ? '10-day bill updated atomically with advance, feed, and ledger reconciliation.'
          : '10-day bill saved atomically with advance, feed, and ledger updates.',
      });
    } catch (err) {
      onToast({ kind: 'error', text: err instanceof Error ? err.message : 'Failed to save bill.' });
    } finally {
      setSaving(false);
    }
  };

  return (
    <div className="space-y-5">
      <div className="ds-card p-5 space-y-4">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div>
            <h2 className="text-base font-bold">10-Day Bill Generator</h2>
            <p className="text-xs text-muted">
              Calculates live from synced collections & syncs via existing <code className="font-mono">SALARY_SLIP</code> + <code className="font-mono">RECEIPT</code> schema.
            </p>
          </div>
          {calc?.existingSlip && <Badge tone="info">Existing slip found — update mode</Badge>}
        </div>

        <div className="grid grid-cols-1 sm:grid-cols-3 gap-3">
          <div>
            <label className="block text-xs font-semibold mb-1">Period Start</label>
            <input type="date" value={startDate} onChange={(e) => setStartDate(e.target.value)} className="ds-input" />
          </div>
          <div>
            <label className="block text-xs font-semibold mb-1">Period End</label>
            <input type="date" value={endDate} onChange={(e) => setEndDate(e.target.value)} className="ds-input" />
          </div>
          <div>
            <label className="block text-xs font-semibold mb-1">Producer *</label>
            <select
              value={customerUuid}
              onChange={(e) => {
                setCustomerUuid(e.target.value);
                setAdvDeductionInput('');
                setFeedDeductionInput('');
              }}
              className="ds-input"
            >
              <option value="">Select producer...</option>
              {activeCustomers.map((c) => (
                <option key={c.meta.syncUuid} value={c.meta.syncUuid}>
                  {c.data.customerCode} — {c.data.customerName}
                </option>
              ))}
            </select>
          </div>
        </div>

        {calc && (
          <div className="p-4 rounded-xl bg-slate-50 dark:bg-slate-800/70 space-y-4">
            <div className="grid grid-cols-2 sm:grid-cols-4 gap-3 text-sm">
              <div>
                <p className="text-xs text-muted">Entries</p>
                <p className="font-bold">{calc.entries}</p>
              </div>
              <div>
                <p className="text-xs text-muted">Total Liters</p>
                <p className="font-bold">{formatLiters(calc.totalLiters)}</p>
              </div>
              <div>
                <p className="text-xs text-muted">Avg FAT / SNF</p>
                <p className="font-bold">{calc.avgFat.toFixed(2)} / {calc.avgSnf.toFixed(2)}</p>
              </div>
              <div>
                <p className="text-xs text-muted">Gross Milk Amount</p>
                <p className="font-bold text-primary-dark dark:text-primary-light">{formatInr(calc.milkAmount)}</p>
              </div>
            </div>

            <div className="grid grid-cols-1 sm:grid-cols-2 gap-3 pt-2 border-t border-slate-200 dark:border-slate-700">
              <div>
                <label className="block text-xs font-semibold mb-1">
                  Advance Deduction (Available: {formatInr(calc.pendingAdvance)})
                </label>
                <input
                  type="number"
                  step="0.01"
                  min="0"
                  placeholder={formatMoney(effectiveAdvDed)}
                  value={advDeductionInput}
                  onChange={(e) => setAdvDeductionInput(e.target.value)}
                  className="ds-input"
                />
                {calc.reversibleAdvancePaise > 0 && (
                  <p className="mt-1 text-[11px] text-muted">
                    Includes {formatInr(fromPaise(calc.reversibleAdvancePaise))} from existing bill (reversed before re-applying).
                  </p>
                )}
              </div>
              <div>
                <label className="block text-xs font-semibold mb-1">
                  Feed Deduction (Available: {formatInr(calc.pendingFeed)})
                </label>
                <input
                  type="number"
                  step="0.01"
                  min="0"
                  placeholder={formatMoney(effectiveFeedDed)}
                  value={feedDeductionInput}
                  onChange={(e) => setFeedDeductionInput(e.target.value)}
                  className="ds-input"
                />
                {calc.reversibleFeedPaise > 0 && (
                  <p className="mt-1 text-[11px] text-muted">
                    Includes {formatInr(fromPaise(calc.reversibleFeedPaise))} from existing bill (reversed before re-applying).
                  </p>
                )}
              </div>
            </div>

            {hasUnlinkedPriorDeductions && (
              <p className="text-xs text-amber-700 dark:text-amber-300 bg-amber-50 dark:bg-amber-950/40 rounded-lg px-3 py-2">
                This older bill had no linked deduction ledger entries. Available balances above reflect actual open advance and feed orders so nothing is double-counted.
              </p>
            )}

            <div className="flex flex-wrap items-center justify-between gap-3 pt-2 border-t border-slate-200 dark:border-slate-700">
              <div>
                <p className="text-xs text-muted">Net Payable Amount</p>
                <p className="text-2xl font-extrabold text-primary-dark dark:text-primary-light">{formatInr(netPayable)}</p>
              </div>
              <button type="button" disabled={saving || calc.entries === 0} onClick={handleSaveBill} className="ds-btn-primary">
                {saving ? <Loader2 className="h-4 w-4 animate-spin" /> : <Save className="h-4 w-4" />}
                <span>{calc.existingSlip ? 'Update Bill & Print' : 'Generate Bill & Print'}</span>
              </button>
            </div>
          </div>
        )}
      </div>

      {/* Historical bills table */}
      <div className="ds-card overflow-x-auto">
        <div className="px-5 py-3.5 border-b border-slate-200 dark:border-slate-700 flex flex-wrap items-center justify-between gap-2">
          <h3 className="text-sm font-bold">Saved Slips & Historical Bills ({allSlips.length})</h3>
          {allSlips.length > 0 && (
            <div className="relative min-w-[200px] max-w-xs w-full sm:w-auto">
              <Search className="h-4 w-4 text-slate-400 absolute left-3 top-1/2 -translate-y-1/2" />
              <input
                type="text"
                value={slipSearch}
                onChange={(e) => setSlipSearch(e.target.value)}
                placeholder={lang === 'mr' ? 'स्लिप #, कोड, तारीख शोधा...' : 'Search slip #, code, period...'}
                className="ds-input pl-9 py-1.5 text-xs"
              />
            </div>
          )}
        </div>
        {filteredSlips.length === 0 ? (
          <div className="p-6">
            <EmptyState
              title={allSlips.length === 0 ? 'No generated bills yet' : 'No bills match search'}
              icon={<FileSpreadsheet className="h-8 w-8" />}
            />
          </div>
        ) : (
          <table className="w-full text-sm">
            <thead>
              <tr className="text-left text-xs uppercase text-muted bg-slate-50 dark:bg-slate-800/60 border-b border-slate-200 dark:border-slate-700">
                <th className="py-3 px-4">Slip #</th>
                <th className="py-3 px-3">Producer</th>
                <th className="py-3 px-3">Period</th>
                <th className="py-3 px-3">Liters</th>
                <th className="py-3 px-3">Milk Amt</th>
                <th className="py-3 px-3">Deductions</th>
                <th className="py-3 px-3">Net Payable</th>
                <th className="py-3 px-4 text-right">Print</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100 dark:divide-slate-800">
              {filteredSlips.map((s) => (
                  <tr key={s.meta.recordKey}>
                    <td className="py-3 px-4 font-mono text-xs">{s.data.slipNumber}</td>
                    <td className="py-3 px-3 font-mono text-xs font-semibold">{s.data.customerCodeSnapshot}</td>
                    <td className="py-3 px-3 text-xs">{s.data.periodStartDate} → {s.data.periodEndDate}</td>
                    <td className="py-3 px-3">{s.data.totalLiters.toFixed(2)} L</td>
                    <td className="py-3 px-3">{formatInr(s.data.milkAmountText)}</td>
                    <td className="py-3 px-3 text-xs text-red-600">
                      -{formatInr(fromPaise(toPaise(s.data.advancesAdjustedText) + toPaise(s.data.deductionsText)))}
                    </td>
                    <td className="py-3 px-3 font-bold text-primary-dark dark:text-primary-light">{formatInr(s.data.netPayableText)}</td>
                    <td className="py-3 px-4 text-right">
                      <button type="button" onClick={() => setPrintSlip(s.data)} className="ds-btn-secondary py-1.5 px-2.5 text-xs">
                        <Printer className="h-3.5 w-3.5" />
                      </button>
                    </td>
                  </tr>
                ))}
            </tbody>
          </table>
        )}
      </div>

      <Modal open={Boolean(printSlip)} title="Printable 10-Day Milk Bill" onClose={() => setPrintSlip(null)}>
        {printSlip && (
          <div className="space-y-4">
            <div className="p-4 rounded-xl border border-slate-300 dark:border-slate-700 space-y-2 text-sm">
              <div className="text-center border-b border-dashed pb-2">
                <p className="font-extrabold text-base">{dairyName}</p>
                <p className="text-xs text-muted">{printSlip.slipNumber}</p>
              </div>
              <div className="flex justify-between"><span>Producer Code</span><span className="font-mono font-bold">{printSlip.customerCodeSnapshot}</span></div>
              <div className="flex justify-between"><span>Period</span><span>{printSlip.periodStartDate} → {printSlip.periodEndDate}</span></div>
              <div className="flex justify-between"><span>Milk Entries</span><span>{printSlip.totalEntries}</span></div>
              <div className="flex justify-between"><span>Total Liters</span><span>{printSlip.totalLiters.toFixed(2)} L</span></div>
              <div className="flex justify-between"><span>Avg FAT / SNF</span><span>{printSlip.avgFat} / {printSlip.avgSnf}</span></div>
              <div className="flex justify-between border-t pt-2"><span>Gross Milk Amount</span><span className="font-semibold">{formatInr(printSlip.milkAmountText)}</span></div>
              <div className="flex justify-between text-red-600"><span>Advance Deduction</span><span>-{formatInr(printSlip.advancesAdjustedText)}</span></div>
              <div className="flex justify-between text-red-600"><span>Feed Deduction</span><span>-{formatInr(printSlip.deductionsText)}</span></div>
              <div className="flex justify-between border-t pt-2 text-base font-extrabold"><span>Net Payable</span><span>{formatInr(printSlip.netPayableText)}</span></div>
            </div>
            <div className="flex justify-end gap-2 no-print">
              <button type="button" onClick={() => setPrintSlip(null)} className="ds-btn-secondary">{copy.cancel}</button>
              <button type="button" onClick={() => window.print()} className="ds-btn-primary">
                <Printer className="h-4 w-4" />
                <span>{copy.print}</span>
              </button>
            </div>
          </div>
        )}
      </Modal>
    </div>
  );
}

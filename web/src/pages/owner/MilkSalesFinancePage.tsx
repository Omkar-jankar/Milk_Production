import React, { useMemo, useRef, useState } from 'react';
import { Info, Loader2, Pencil, Plus, RotateCcw, Search, TrendingDown, TrendingUp } from 'lucide-react';
import type { AppLanguage, DairyExpense, DairyIncome, OwnerWorkspaceData, SyncedItem } from '../../types';
import { t } from '../../lib/i18n';
import { newUuid } from '../../lib/crypto';
import { formatInr, todayIsoDate } from '../../lib/format';
import {
  buildCreateExpensePlan,
  buildCreateIncomePlan,
  buildReverseIncomePlan,
  buildUpdateExpensePlan,
  buildUpdateIncomePlan,
  computeMilkSalesFinanceTotalsPaise,
} from '../../lib/financeIntegrityEngine';
import { Badge, ConfirmDialog, EmptyState, Modal, StatCard, type ToastMessage } from '../../components/UiKit';
import {
  type TenantWriteContext,
  commitSyncPlanAtomic,
} from '../../services/syncService';

interface MilkSalesFinancePageProps {
  data: OwnerWorkspaceData;
  ctx: TenantWriteContext;
  lang: AppLanguage;
  onToast: (toast: Omit<ToastMessage, 'id'>) => void;
}

const initialIncomeForm = () => ({
  incomeTitle: '',
  incomeCategory: 'MILK_SALES',
  amount: '',
  incomeDate: todayIsoDate(),
  paymentMode: 'CASH',
  receivedFrom: '',
  description: '',
});

const initialExpenseForm = () => ({
  title: '',
  category: 'SALARY',
  amount: '',
  expenseDate: todayIsoDate(),
  paymentMode: 'CASH',
  paidTo: '',
  remarks: '',
  paymentStatus: 'PAID' as 'PAID' | 'PENDING',
});

export function MilkSalesFinancePage({ data, ctx, lang, onToast }: MilkSalesFinancePageProps) {
  const copy = t(lang);
  const mr = lang === 'mr';

  const [tab, setTab] = useState<'income' | 'expense'>('income');
  const [search, setSearch] = useState('');
  const [categoryFilter, setCategoryFilter] = useState('ALL');
  const [modeFilter, setModeFilter] = useState('ALL');
  const [statusFilter, setStatusFilter] = useState('ALL');

  const [incomeModal, setIncomeModal] = useState(false);
  const [editingIncome, setEditingIncome] = useState<SyncedItem<DairyIncome> | null>(null);
  const [reverseIncomeTarget, setReverseIncomeTarget] = useState<SyncedItem<DairyIncome> | null>(null);
  const [reverseReason, setReverseReason] = useState('');

  const [expenseModal, setExpenseModal] = useState(false);
  const [editingExpense, setEditingExpense] = useState<SyncedItem<DairyExpense> | null>(null);

  const [saving, setSaving] = useState(false);
  const savingRef = useRef(false);
  const incomeUuidRef = useRef<string | null>(null);
  const expenseUuidRef = useRef<string | null>(null);

  const [incForm, setIncForm] = useState(initialIncomeForm);
  const [expForm, setExpForm] = useState(initialExpenseForm);

  const incomes = useMemo(
    () => data.incomes.filter((i) => !i.meta.deleted && !i.data.isDeleted),
    [data.incomes]
  );
  const expenses = useMemo(
    () => data.expenses.filter((e) => !e.meta.deleted && !e.data.isDeleted),
    [data.expenses]
  );

  const filteredIncomes = useMemo(() => {
    const q = search.trim().toLowerCase();
    return incomes.filter((i) => {
      const isRev = String(i.data.transactionStatus || '').toUpperCase() === 'REVERSED';
      if (categoryFilter !== 'ALL' && i.data.incomeCategory !== categoryFilter) return false;
      if (modeFilter !== 'ALL' && i.data.paymentMode !== modeFilter) return false;
      if (statusFilter === 'ACTIVE' && isRev) return false;
      if (statusFilter === 'REVERSED' && !isRev) return false;
      if (!q) return true;
      return (
        i.data.incomeTitle.toLowerCase().includes(q) ||
        i.data.incomeNumber.toLowerCase().includes(q) ||
        (i.data.receivedFrom || '').toLowerCase().includes(q)
      );
    });
  }, [incomes, search, categoryFilter, modeFilter, statusFilter]);

  const filteredExpenses = useMemo(() => {
    const q = search.trim().toLowerCase();
    return expenses.filter((e) => {
      if (categoryFilter !== 'ALL' && e.data.category !== categoryFilter) return false;
      if (modeFilter !== 'ALL' && e.data.paymentMode !== modeFilter) return false;
      if (statusFilter !== 'ALL' && e.data.paymentStatus !== statusFilter) return false;
      if (!q) return true;
      return (
        e.data.title.toLowerCase().includes(q) ||
        e.data.expenseNumber.toLowerCase().includes(q) ||
        (e.data.paidTo || '').toLowerCase().includes(q)
      );
    });
  }, [expenses, search, categoryFilter, modeFilter, statusFilter]);

  const totals = useMemo(
    () => computeMilkSalesFinanceTotalsPaise(data.incomes, data.expenses, data.collections),
    [data.incomes, data.expenses, data.collections]
  );

  const switchTab = (next: 'income' | 'expense') => {
    setTab(next);
    setCategoryFilter('ALL');
    setStatusFilter('ALL');
  };

  const openIncomeModal = () => {
    setEditingIncome(null);
    setIncForm(initialIncomeForm());
    incomeUuidRef.current = newUuid('INC');
    setIncomeModal(true);
  };

  const openEditIncome = (item: SyncedItem<DairyIncome>) => {
    setEditingIncome(item);
    incomeUuidRef.current = null;
    setIncForm({
      incomeTitle: item.data.incomeTitle,
      incomeCategory: item.data.incomeCategory,
      amount: String(item.data.amount),
      incomeDate: item.data.incomeDate,
      paymentMode: item.data.paymentMode,
      receivedFrom: item.data.receivedFrom || '',
      description: item.data.description || '',
    });
    setIncomeModal(true);
  };

  const closeIncomeModal = () => {
    setIncomeModal(false);
    setEditingIncome(null);
    incomeUuidRef.current = null;
  };

  const openExpenseModal = () => {
    setEditingExpense(null);
    setExpForm(initialExpenseForm());
    expenseUuidRef.current = newUuid('EXP');
    setExpenseModal(true);
  };

  const openEditExpense = (item: SyncedItem<DairyExpense>) => {
    setEditingExpense(item);
    expenseUuidRef.current = null;
    setExpForm({
      title: item.data.title,
      category: item.data.category,
      amount: String(item.data.amount),
      expenseDate: item.data.expenseDate,
      paymentMode: item.data.paymentMode,
      paidTo: item.data.paidTo || '',
      remarks: item.data.remarks || '',
      paymentStatus: item.data.paymentStatus === 'PENDING' ? 'PENDING' : 'PAID',
    });
    setExpenseModal(true);
  };

  const closeExpenseModal = () => {
    setExpenseModal(false);
    setEditingExpense(null);
    expenseUuidRef.current = null;
  };

  const handleSaveIncome = async (e: React.FormEvent) => {
    e.preventDefault();
    if (savingRef.current) return;
    savingRef.current = true;
    setSaving(true);
    try {
      if (editingIncome) {
        const plan = buildUpdateIncomePlan({
          existing: editingIncome,
          allIncomes: data.incomes,
          incomeTitle: incForm.incomeTitle,
          incomeCategory: incForm.incomeCategory,
          amountRaw: incForm.amount,
          incomeDate: incForm.incomeDate,
          paymentMode: incForm.paymentMode,
          receivedFrom: incForm.receivedFrom,
          description: incForm.description,
          actorName: ctx.actorName,
        });
        await commitSyncPlanAtomic(ctx, plan.writes, plan.audit);
        closeIncomeModal();
        onToast({
          kind: 'success',
          text: mr ? 'उत्पन्न नोंद आणि ऑडिट अद्ययावत झाले.' : 'Income / Milk Sale & audit updated atomically.',
        });
      } else {
        const syncUuid = incomeUuidRef.current || newUuid('INC');
        incomeUuidRef.current = syncUuid;
        const plan = buildCreateIncomePlan({
          existingIncomes: data.incomes,
          incomeTitle: incForm.incomeTitle,
          incomeCategory: incForm.incomeCategory,
          amountRaw: incForm.amount,
          incomeDate: incForm.incomeDate,
          paymentMode: incForm.paymentMode,
          receivedFrom: incForm.receivedFrom,
          description: incForm.description,
          actorName: ctx.actorName,
          syncUuid,
        });
        await commitSyncPlanAtomic(ctx, plan.writes, plan.audit);
        closeIncomeModal();
        setIncForm(initialIncomeForm());
        onToast({
          kind: 'success',
          text: mr ? 'उत्पन्न नोंद आणि ऑडिट जतन झाले.' : 'Income / Milk Sale & audit saved atomically.',
        });
      }
    } catch (err) {
      onToast({ kind: 'error', text: err instanceof Error ? err.message : mr ? 'जतन अयशस्वी.' : 'Save failed.' });
    } finally {
      savingRef.current = false;
      setSaving(false);
    }
  };

  const handleConfirmReverseIncome = async () => {
    if (!reverseIncomeTarget || savingRef.current) return;
    const target = reverseIncomeTarget;
    const reason = reverseReason;
    setReverseIncomeTarget(null);
    setReverseReason('');
    savingRef.current = true;
    setSaving(true);
    try {
      const plan = buildReverseIncomePlan(target, ctx.actorName, reason || undefined);
      await commitSyncPlanAtomic(ctx, plan.writes, plan.audit);
      onToast({
        kind: 'success',
        text: mr
          ? 'उत्पन्न नोंद REVERSED म्हणून चिन्हांकित केली आणि ऑडिट इतिहास जतन ठेवला.'
          : 'Income marked as REVERSED atomically & preserved in audit history.',
      });
    } catch (err) {
      onToast({ kind: 'error', text: err instanceof Error ? err.message : mr ? 'रिव्हर्सल अयशस्वी.' : 'Reversal failed.' });
    } finally {
      savingRef.current = false;
      setSaving(false);
    }
  };

  const handleSaveExpense = async (e: React.FormEvent) => {
    e.preventDefault();
    if (savingRef.current) return;
    savingRef.current = true;
    setSaving(true);
    try {
      if (editingExpense) {
        const plan = buildUpdateExpensePlan({
          existing: editingExpense,
          allExpenses: data.expenses,
          title: expForm.title,
          category: expForm.category,
          amountRaw: expForm.amount,
          expenseDate: expForm.expenseDate,
          paymentMode: expForm.paymentMode,
          paidTo: expForm.paidTo,
          remarks: expForm.remarks,
          paymentStatus: expForm.paymentStatus,
          actorName: ctx.actorName,
        });
        await commitSyncPlanAtomic(ctx, plan.writes, plan.audit);
        closeExpenseModal();
        onToast({
          kind: 'success',
          text: mr ? 'खर्च नोंद आणि ऑडिट अद्ययावत झाले.' : 'Expense & audit updated atomically.',
        });
      } else {
        const syncUuid = expenseUuidRef.current || newUuid('EXP');
        expenseUuidRef.current = syncUuid;
        const plan = buildCreateExpensePlan({
          existingExpenses: data.expenses,
          title: expForm.title,
          category: expForm.category,
          amountRaw: expForm.amount,
          expenseDate: expForm.expenseDate,
          paymentMode: expForm.paymentMode,
          paidTo: expForm.paidTo,
          remarks: expForm.remarks,
          actorName: ctx.actorName,
          syncUuid,
        });
        await commitSyncPlanAtomic(ctx, plan.writes, plan.audit);
        closeExpenseModal();
        setExpForm(initialExpenseForm());
        onToast({
          kind: 'success',
          text: mr ? 'खर्च नोंद आणि ऑडिट जतन झाले.' : 'Expense & audit saved atomically.',
        });
      }
    } catch (err) {
      onToast({ kind: 'error', text: err instanceof Error ? err.message : mr ? 'जतन अयशस्वी.' : 'Save failed.' });
    } finally {
      savingRef.current = false;
      setSaving(false);
    }
  };

  return (
    <div className="space-y-5">
      <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-4">
        <StatCard label={mr ? 'दूध विक्री उत्पन्न' : 'Milk Sales Income'} value={formatInr(totals.totalMilkSalesFormatted)} icon={<TrendingUp className="h-5 w-5" />} accent="cow" />
        <StatCard label={mr ? 'एकूण डेअरी उत्पन्न' : 'Total Dairy Income'} value={formatInr(totals.totalIncomeFormatted)} icon={<TrendingUp className="h-5 w-5" />} accent="success" />
        <StatCard label={mr ? 'खर्च + दूध खरेदी' : 'Expenses + Milk Cost'} value={formatInr(totals.totalExpensePlusMilkCostFormatted)} subtitle={`${mr ? 'खर्च' : 'OpEx'}: ${formatInr(totals.totalExpenseFormatted)}`} icon={<TrendingDown className="h-5 w-5" />} accent="danger" />
        <StatCard label={mr ? 'निव्वळ नफा / तोटा' : 'Net Operating P&L'} value={formatInr(totals.netFormatted)} subtitle={mr ? 'पशुखाद्य वगळून' : 'Excl. Animal Feed sales/purchases'} icon={totals.netPaise >= 0 ? <TrendingUp className="h-5 w-5" /> : <TrendingDown className="h-5 w-5" />} accent={totals.netPaise >= 0 ? 'success' : 'danger'} />
      </div>

      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="inline-flex p-1 rounded-xl bg-slate-200/70 dark:bg-slate-800">
          <button type="button" onClick={() => switchTab('income')} className={`px-4 py-1.5 rounded-lg text-xs font-semibold cursor-pointer ${tab === 'income' ? 'bg-surface shadow-sm' : 'text-muted'}`}>
            {mr ? `दूध विक्री व उत्पन्न (${incomes.length})` : `Milk Sales & Income (${incomes.length})`}
          </button>
          <button type="button" onClick={() => switchTab('expense')} className={`px-4 py-1.5 rounded-lg text-xs font-semibold cursor-pointer ${tab === 'expense' ? 'bg-surface shadow-sm' : 'text-muted'}`}>
            {mr ? `डेअरी खर्च व पगार (${expenses.length})` : `Expenses & Salary (${expenses.length})`}
          </button>
        </div>
        <div className="flex gap-2 flex-wrap">
          <button type="button" onClick={openIncomeModal} className="ds-btn-primary py-2 text-xs">
            <Plus className="h-4 w-4" />
            <span>{mr ? 'दूध विक्री / उत्पन्न' : 'Milk Sale / Income'}</span>
          </button>
          <button type="button" onClick={openExpenseModal} className="ds-btn-secondary py-2 text-xs">
            <Plus className="h-4 w-4" />
            <span>{mr ? 'खर्च / पगार' : 'Expense / Salary'}</span>
          </button>
        </div>
      </div>

      <div className="flex flex-wrap items-center gap-2">
        <div className="relative flex-1 min-w-[200px] max-w-sm">
          <Search className="h-4 w-4 text-slate-400 absolute left-3 top-1/2 -translate-y-1/2" />
          <input
            type="text"
            value={search}
            onChange={(e) => setSearch(e.target.value)}
            placeholder={copy.search}
            className="ds-input pl-9"
          />
        </div>
        <select value={categoryFilter} onChange={(e) => setCategoryFilter(e.target.value)} aria-label={mr ? 'प्रकार फिल्टर' : 'Filter by category'} className="ds-input w-auto">
          <option value="ALL">{mr ? 'सर्व प्रकार' : 'All Categories'}</option>
          {tab === 'income' ? (
            <>
              <option value="MILK_SALES">MILK_SALES</option>
              <option value="BY_PRODUCT">BY_PRODUCT</option>
              <option value="OTHER">OTHER</option>
            </>
          ) : (
            <>
              <option value="SALARY">SALARY</option>
              <option value="ELECTRICITY">ELECTRICITY</option>
              <option value="TRANSPORT">TRANSPORT</option>
              <option value="MAINTENANCE">MAINTENANCE</option>
              <option value="RENT">RENT</option>
              <option value="OTHER">OTHER</option>
            </>
          )}
        </select>
        <select value={modeFilter} onChange={(e) => setModeFilter(e.target.value)} aria-label={mr ? 'पेमेंट पद्धत फिल्टर' : 'Filter by payment mode'} className="ds-input w-auto">
          <option value="ALL">{mr ? 'सर्व पद्धती' : 'All Modes'}</option>
          <option value="CASH">CASH</option>
          <option value="UPI">UPI</option>
          <option value="BANK">BANK</option>
        </select>
        <select value={statusFilter} onChange={(e) => setStatusFilter(e.target.value)} aria-label={mr ? 'स्थिती फिल्टर' : 'Filter by status'} className="ds-input w-auto">
          <option value="ALL">{mr ? 'सर्व स्थिती' : 'All Statuses'}</option>
          {tab === 'income' ? (
            <>
              <option value="ACTIVE">{mr ? 'सक्रिय' : 'Active'}</option>
              <option value="REVERSED">{mr ? 'रिव्हर्स' : 'Reversed'}</option>
            </>
          ) : (
            <>
              <option value="PAID">{mr ? 'भरले' : 'PAID'}</option>
              <option value="PENDING">{mr ? 'बाकी' : 'PENDING'}</option>
            </>
          )}
        </select>
      </div>

      {tab === 'expense' && (
        <div className="p-2.5 px-3 rounded-xl bg-slate-100 dark:bg-slate-800/80 border border-slate-200 dark:border-slate-700 text-xs text-muted flex items-start gap-2">
          <Info className="h-4 w-4 shrink-0 mt-0.5" />
          <span>
            {mr
              ? 'ऐतिहासिक आर्थिक नोंदी कधीही कायमस्वरूपी हटवल्या जात नाहीत. Android मधील ExpensePaymentStatus फक्त PAID/PENDING स्वीकारत असल्याने खर्च रिव्हर्स करणे सध्या बंद ठेवले आहे.'
              : 'Historical financial records are never hard-deleted. Expense reversal is disabled for Android compatibility because ExpensePaymentStatus supports PAID/PENDING only.'}
          </span>
        </div>
      )}

      <div className="ds-card overflow-x-auto">
        {tab === 'income' ? (
          filteredIncomes.length === 0 ? (
            <div className="p-6"><EmptyState title={mr ? 'कोणतीही उत्पन्न नोंद आढळली नाही' : 'No income or milk sales found'} /></div>
          ) : (
            <table className="w-full text-sm">
              <thead>
                <tr className="text-left text-xs uppercase text-muted bg-slate-50 dark:bg-slate-800/60 border-b border-slate-200 dark:border-slate-700">
                  <th className="py-3 px-4">{mr ? 'दिनांक' : 'Date'}</th>
                  <th className="py-3 px-3">{mr ? 'शीर्षक' : 'Title'}</th>
                  <th className="py-3 px-3">{mr ? 'प्रकार' : 'Category'}</th>
                  <th className="py-3 px-3">{mr ? 'कडून' : 'From'}</th>
                  <th className="py-3 px-3">{mr ? 'पद्धत' : 'Mode'}</th>
                  <th className="py-3 px-3">{mr ? 'स्थिती' : 'Status'}</th>
                  <th className="py-3 px-3 text-right">{mr ? 'रक्कम' : 'Amount'}</th>
                  <th className="py-3 px-4 text-right">{mr ? 'कृती' : 'Actions'}</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100 dark:divide-slate-800">
                {filteredIncomes.map((i) => {
                  const isReversed = String(i.data.transactionStatus || '').toUpperCase() === 'REVERSED';
                  return (
                    <tr key={i.meta.recordKey} className={isReversed ? 'opacity-60' : ''}>
                      <td className="py-3 px-4 text-xs whitespace-nowrap">{i.data.incomeDate}</td>
                      <td className="py-3 px-3">
                        <p className="font-semibold">{i.data.incomeTitle}</p>
                        <p className="text-[11px] font-mono text-muted">{i.data.incomeNumber}</p>
                      </td>
                      <td className="py-3 px-3"><Badge tone={i.data.incomeCategory === 'MILK_SALES' ? 'cow' : 'info'}>{i.data.incomeCategory}</Badge></td>
                      <td className="py-3 px-3 text-xs text-muted">{i.data.receivedFrom || '—'}</td>
                      <td className="py-3 px-3 text-xs">{i.data.paymentMode}</td>
                      <td className="py-3 px-3"><Badge tone={isReversed ? 'danger' : 'success'}>{isReversed ? 'REVERSED' : i.data.transactionStatus}</Badge></td>
                      <td className={`py-3 px-3 text-right font-bold ${isReversed ? 'line-through text-muted' : 'text-emerald-700 dark:text-emerald-300'}`}>{formatInr(i.data.amount)}</td>
                      <td className="py-3 px-4 text-right">
                        {!isReversed && (
                          <div className="inline-flex items-center gap-1">
                            <button
                              type="button"
                              disabled={saving}
                              onClick={() => openEditIncome(i)}
                              className="p-1.5 rounded-lg text-slate-600 dark:text-slate-300 hover:bg-slate-100 dark:hover:bg-slate-800 cursor-pointer"
                              aria-label={mr ? 'उत्पन्न संपादित करा' : 'Edit income'}
                            >
                              <Pencil className="h-4 w-4" />
                            </button>
                            <button
                              type="button"
                              disabled={saving}
                              onClick={() => {
                                setReverseReason('');
                                setReverseIncomeTarget(i);
                              }}
                              className="p-1.5 rounded-lg text-red-600 hover:bg-red-50 dark:hover:bg-red-950/40 cursor-pointer"
                              aria-label={mr ? 'उत्पन्न रिव्हर्स करा' : 'Reverse income'}
                            >
                              <RotateCcw className="h-4 w-4" />
                            </button>
                          </div>
                        )}
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          )
        ) : filteredExpenses.length === 0 ? (
          <div className="p-6"><EmptyState title={mr ? 'कोणतीही खर्च नोंद आढळली नाही' : 'No expenses found'} /></div>
        ) : (
          <table className="w-full text-sm">
            <thead>
              <tr className="text-left text-xs uppercase text-muted bg-slate-50 dark:bg-slate-800/60 border-b border-slate-200 dark:border-slate-700">
                <th className="py-3 px-4">{mr ? 'दिनांक' : 'Date'}</th>
                <th className="py-3 px-3">{mr ? 'शीर्षक' : 'Title'}</th>
                <th className="py-3 px-3">{mr ? 'प्रकार' : 'Category'}</th>
                <th className="py-3 px-3">{mr ? 'दिल्याचे नाव' : 'Paid To'}</th>
                <th className="py-3 px-3">{mr ? 'पद्धत' : 'Mode'}</th>
                <th className="py-3 px-3">{mr ? 'स्थिती' : 'Status'}</th>
                <th className="py-3 px-3 text-right">{mr ? 'रक्कम' : 'Amount'}</th>
                <th className="py-3 px-4 text-right">{mr ? 'कृती' : 'Action'}</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100 dark:divide-slate-800">
              {filteredExpenses.map((e) => (
                <tr key={e.meta.recordKey}>
                  <td className="py-3 px-4 text-xs whitespace-nowrap">{e.data.expenseDate}</td>
                  <td className="py-3 px-3">
                    <p className="font-semibold">{e.data.title}</p>
                    <p className="text-[11px] font-mono text-muted">{e.data.expenseNumber}</p>
                  </td>
                  <td className="py-3 px-3"><Badge tone="warning">{e.data.category}</Badge></td>
                  <td className="py-3 px-3 text-xs text-muted">{e.data.paidTo || '—'}</td>
                  <td className="py-3 px-3 text-xs">{e.data.paymentMode}</td>
                  <td className="py-3 px-3">
                    <Badge tone={e.data.paymentStatus === 'PENDING' ? 'warning' : 'success'}>
                      {e.data.paymentStatus}
                    </Badge>
                  </td>
                  <td className="py-3 px-3 text-right font-bold text-red-600 dark:text-red-400">{formatInr(e.data.amount)}</td>
                  <td className="py-3 px-4 text-right">
                    <button
                      type="button"
                      disabled={saving}
                      onClick={() => openEditExpense(e)}
                      className="p-1.5 rounded-lg text-slate-600 dark:text-slate-300 hover:bg-slate-100 dark:hover:bg-slate-800 cursor-pointer"
                      aria-label={mr ? 'खर्च संपादित करा' : 'Edit expense'}
                    >
                      <Pencil className="h-4 w-4" />
                    </button>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
      </div>

      <Modal
        open={incomeModal}
        title={
          editingIncome
            ? mr ? 'दूध विक्री / उत्पन्न संपादित करा' : 'Edit Milk Sale / Dairy Income'
            : mr ? 'नवीन दूध विक्री / उत्पन्न जोडा' : 'Add Milk Sale / Dairy Income'
        }
        onClose={closeIncomeModal}
      >
        <form onSubmit={handleSaveIncome} className="space-y-3">
          <input required placeholder={mr ? 'शीर्षक (उदा. संध्याकाळ दूध विक्री) *' : 'Title (e.g. Evening Bulk Milk Sale) *'} value={incForm.incomeTitle} onChange={(e) => setIncForm({ ...incForm, incomeTitle: e.target.value })} className="ds-input" />
          <div className="grid grid-cols-2 gap-3">
            <select value={incForm.incomeCategory} onChange={(e) => setIncForm({ ...incForm, incomeCategory: e.target.value })} className="ds-input">
              <option value="MILK_SALES">MILK SALES</option>
              <option value="BY_PRODUCT">BY-PRODUCT</option>
              <option value="OTHER">OTHER</option>
            </select>
            <input type="number" step="0.01" min="0.01" required placeholder={mr ? 'रक्कम (₹)' : 'Amount (₹)'} value={incForm.amount} onChange={(e) => setIncForm({ ...incForm, amount: e.target.value })} className="ds-input" />
            <input type="date" required value={incForm.incomeDate} onChange={(e) => setIncForm({ ...incForm, incomeDate: e.target.value })} className="ds-input" />
            <select value={incForm.paymentMode} onChange={(e) => setIncForm({ ...incForm, paymentMode: e.target.value })} className="ds-input">
              <option value="CASH">CASH</option><option value="UPI">UPI</option><option value="BANK">BANK</option>
            </select>
          </div>
          <input placeholder={mr ? 'कोणाकडून मिळाले (खरेदीदार / डेअरी)' : 'Received From (Buyer / Dairy)'} value={incForm.receivedFrom} onChange={(e) => setIncForm({ ...incForm, receivedFrom: e.target.value })} className="ds-input" />
          <input placeholder={mr ? 'तपशील / टीप (ऐच्छिक)' : 'Description (optional)'} value={incForm.description} onChange={(e) => setIncForm({ ...incForm, description: e.target.value })} className="ds-input" />
          <div className="flex justify-end gap-2 pt-2">
            <button type="button" onClick={closeIncomeModal} className="ds-btn-secondary">{copy.cancel}</button>
            <button type="submit" disabled={saving} className="ds-btn-primary">{saving && <Loader2 className="h-4 w-4 animate-spin" />} {copy.save}</button>
          </div>
        </form>
      </Modal>

      <Modal
        open={expenseModal}
        title={
          editingExpense
            ? mr ? 'डेअरी खर्च / पगार संपादित करा' : 'Edit Dairy Expense / Staff Salary'
            : mr ? 'नवीन डेअरी खर्च / पगार जोडा' : 'Add Dairy Expense / Staff Salary'
        }
        onClose={closeExpenseModal}
      >
        <form onSubmit={handleSaveExpense} className="space-y-3">
          <input required placeholder={mr ? 'शीर्षक (उदा. वीज बिल / पगार) *' : 'Title (e.g. Operator Salary / Electricity) *'} value={expForm.title} onChange={(e) => setExpForm({ ...expForm, title: e.target.value })} className="ds-input" />
          <div className="grid grid-cols-2 gap-3">
            <select value={expForm.category} onChange={(e) => setExpForm({ ...expForm, category: e.target.value })} className="ds-input">
              <option value="SALARY">SALARY</option>
              <option value="ELECTRICITY">ELECTRICITY</option>
              <option value="TRANSPORT">TRANSPORT</option>
              <option value="MAINTENANCE">MAINTENANCE</option>
              <option value="RENT">RENT</option>
              <option value="OTHER">OTHER</option>
            </select>
            <input type="number" step="0.01" min="0.01" required placeholder={mr ? 'रक्कम (₹)' : 'Amount (₹)'} value={expForm.amount} onChange={(e) => setExpForm({ ...expForm, amount: e.target.value })} className="ds-input" />
            <input type="date" required value={expForm.expenseDate} onChange={(e) => setExpForm({ ...expForm, expenseDate: e.target.value })} className="ds-input" />
            <select value={expForm.paymentMode} onChange={(e) => setExpForm({ ...expForm, paymentMode: e.target.value })} className="ds-input">
              <option value="CASH">CASH</option><option value="UPI">UPI</option><option value="BANK">BANK</option>
            </select>
          </div>
          {editingExpense && (
            <select value={expForm.paymentStatus} onChange={(e) => setExpForm({ ...expForm, paymentStatus: e.target.value as 'PAID' | 'PENDING' })} className="ds-input">
              <option value="PAID">{mr ? 'भरले (PAID)' : 'PAID'}</option>
              <option value="PENDING">{mr ? 'बाकी (PENDING)' : 'PENDING'}</option>
            </select>
          )}
          <input placeholder={mr ? 'कोणाला दिले' : 'Paid To'} value={expForm.paidTo} onChange={(e) => setExpForm({ ...expForm, paidTo: e.target.value })} className="ds-input" />
          <input placeholder={mr ? 'टीप (ऐच्छिक)' : 'Remarks (optional)'} value={expForm.remarks} onChange={(e) => setExpForm({ ...expForm, remarks: e.target.value })} className="ds-input" />
          <div className="flex justify-end gap-2 pt-2">
            <button type="button" onClick={closeExpenseModal} className="ds-btn-secondary">{copy.cancel}</button>
            <button type="submit" disabled={saving} className="ds-btn-primary">{saving && <Loader2 className="h-4 w-4 animate-spin" />} {copy.save}</button>
          </div>
        </form>
      </Modal>

      <ConfirmDialog
        open={Boolean(reverseIncomeTarget)}
        title={mr ? 'उत्पन्न नोंद रिव्हर्स करायची का?' : 'Reverse Income Entry?'}
        message={
          reverseIncomeTarget
            ? mr
              ? `"${reverseIncomeTarget.data.incomeTitle}" (${formatInr(reverseIncomeTarget.data.amount)}) REVERSED म्हणून चिन्हांकित केले जाईल व ऑडिट इतिहासात जतन राहील. ही नोंद एकूण उत्पन्नातून वगळली जाईल.`
              : `"${reverseIncomeTarget.data.incomeTitle}" (${formatInr(reverseIncomeTarget.data.amount)}) will be marked REVERSED, preserved in audit history, and excluded from income totals.`
            : ''
        }
        confirmLabel={mr ? 'रिव्हर्स करा' : 'Reverse Income'}
        cancelLabel={copy.cancel}
        danger
        onCancel={() => setReverseIncomeTarget(null)}
        onConfirm={handleConfirmReverseIncome}
      />
    </div>
  );
}

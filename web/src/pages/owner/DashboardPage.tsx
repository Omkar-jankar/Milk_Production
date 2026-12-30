import { useMemo } from 'react';
import {
  BarChart3,
  BookOpen,
  ClipboardList,
  Droplets,
  FileSpreadsheet,
  History,
  IndianRupee,
  Receipt,
  Settings,
  Shield,
  ShoppingBag,
  Trash2,
  TrendingDown,
  TrendingUp,
  Users,
  Wallet,
} from 'lucide-react';
import type { AppLanguage, OwnerWorkspaceData } from '../../types';
import { t } from '../../lib/i18n';
import { todayIsoDate } from '../../lib/format';
import { formatMilliLiters } from '../../lib/billEngine';
import {
  computeDashboardMetricsPaise,
  formatCompletenessStatusText,
  formatInrFromPaise,
} from '../../lib/reportEngine';
import type { FinancialCompletenessStatus } from '../../lib/quotaPolicy';
import { StatCard } from '../../components/UiKit';

interface DashboardPageProps {
  data: OwnerWorkspaceData;
  lang: AppLanguage;
  dairyName: string;
  onNavigate: (pageId: string) => void;
  completeness?: FinancialCompletenessStatus;
}

export function DashboardPage({
  data,
  lang,
  dairyName,
  onNavigate,
  completeness,
}: DashboardPageProps) {
  const copy = t(lang);
  const today = todayIsoDate();

  const metrics = useMemo(
    () => computeDashboardMetricsPaise(data, today),
    [data, today]
  );

  const moduleCards = [
    { id: 'collection', label: copy.navCollection, icon: <Droplets className="h-5 w-5" />, color: 'bg-emerald-50 text-emerald-700 dark:bg-emerald-950/60 dark:text-emerald-300' },
    { id: 'customers', label: copy.navCustomers, icon: <Users className="h-5 w-5" />, color: 'bg-blue-50 text-blue-700 dark:bg-blue-950/60 dark:text-blue-300' },
    { id: 'rates', label: copy.navRates, icon: <ClipboardList className="h-5 w-5" />, color: 'bg-indigo-50 text-indigo-700 dark:bg-indigo-950/60 dark:text-indigo-300' },
    { id: 'bills', label: copy.navBills, icon: <FileSpreadsheet className="h-5 w-5" />, color: 'bg-teal-50 text-teal-700 dark:bg-teal-950/60 dark:text-teal-300' },
    { id: 'advances', label: copy.navAdvances, icon: <Wallet className="h-5 w-5" />, color: 'bg-amber-50 text-amber-800 dark:bg-amber-950/60 dark:text-amber-300' },
    { id: 'feed', label: copy.navFeed, icon: <ShoppingBag className="h-5 w-5" />, color: 'bg-orange-50 text-orange-700 dark:bg-orange-950/60 dark:text-orange-300' },
    { id: 'finance', label: `${copy.navMilkSales} & ${copy.navFinance}`, icon: <IndianRupee className="h-5 w-5" />, color: 'bg-rose-50 text-rose-700 dark:bg-rose-950/60 dark:text-rose-300' },
    { id: 'ledger', label: copy.navLedger, icon: <BookOpen className="h-5 w-5" />, color: 'bg-cyan-50 text-cyan-700 dark:bg-cyan-950/60 dark:text-cyan-300' },
    { id: 'reports', label: copy.navReports, icon: <BarChart3 className="h-5 w-5" />, color: 'bg-purple-50 text-purple-700 dark:bg-purple-950/60 dark:text-purple-300' },
    { id: 'operations', label: `${copy.navRecycleBin} / ${copy.navAudit}`, icon: <Trash2 className="h-5 w-5" />, color: 'bg-slate-100 text-slate-700 dark:bg-slate-800 dark:text-slate-300' },
    { id: 'settings', label: copy.navSettings, icon: <Settings className="h-5 w-5" />, color: 'bg-slate-100 text-slate-700 dark:bg-slate-800 dark:text-slate-300' },
    { id: 'security', label: copy.navSecurity, icon: <Shield className="h-5 w-5" />, color: 'bg-slate-100 text-slate-700 dark:bg-slate-800 dark:text-slate-300' },
  ];

  return (
    <div className="space-y-6">
      {/* Header summary strip */}
      <div className="rounded-2xl p-5 sm:p-6 text-white bg-gradient-to-r from-primary-dark via-primary to-emerald-600 shadow-lg flex flex-col sm:flex-row sm:items-center sm:justify-between gap-4">
        <div>
          <p className="text-xs font-semibold uppercase tracking-wider text-emerald-100">
            {today} · {copy.today}
          </p>
          <h1 className="mt-1 text-2xl sm:text-3xl font-extrabold">{dairyName}</h1>
          <p className="mt-1 text-sm text-emerald-50">
            {formatMilliLiters(metrics.totalTodayLitersMilli)} L · {formatInrFromPaise(metrics.todayAmountPaise)} · {metrics.todayCount}{' '}
            {lang === 'mr' ? 'नोंदी' : 'entries'}
          </p>
        </div>
        <div className="flex flex-wrap gap-2">
          <button
            type="button"
            onClick={() => onNavigate('collection')}
            className="inline-flex items-center gap-2 px-4 py-2.5 rounded-xl bg-white text-primary-dark font-bold text-sm hover:bg-emerald-50 transition cursor-pointer"
          >
            <Droplets className="h-4 w-4" />
            <span>{lang === 'mr' ? 'दूध संकलन नोंदवा' : 'Add Collection'}</span>
          </button>
          <button
            type="button"
            onClick={() => onNavigate('bills')}
            className="inline-flex items-center gap-2 px-4 py-2.5 rounded-xl bg-white/15 border border-white/25 text-white font-semibold text-sm hover:bg-white/25 transition cursor-pointer"
          >
            <Receipt className="h-4 w-4" />
            <span>{copy.navBills}</span>
          </button>
        </div>
      </div>

      {/* Today's KPI cards */}
      <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-4">
        <StatCard
          label={copy.cowMilk}
          value={`${formatMilliLiters(metrics.cowTodayLitersMilli)} L`}
          subtitle={`${formatInrFromPaise(metrics.cowTodayAmountPaise)} · ${lang === 'mr' ? 'आजचे संकलन' : 'Today'}`}
          icon={<Droplets className="h-5 w-5" />}
          accent="cow"
          onClick={() => onNavigate('collection')}
        />
        <StatCard
          label={copy.buffaloMilk}
          value={`${formatMilliLiters(metrics.buffaloTodayLitersMilli)} L`}
          subtitle={`${formatInrFromPaise(metrics.buffaloTodayAmountPaise)} · ${lang === 'mr' ? 'आजचे संकलन' : 'Today'}`}
          icon={<Droplets className="h-5 w-5" />}
          accent="buffalo"
          onClick={() => onNavigate('collection')}
        />
        <StatCard
          label={`${copy.morning} / ${copy.evening}`}
          value={`${formatMilliLiters(metrics.morningTodayLitersMilli)} / ${formatMilliLiters(metrics.eveningTodayLitersMilli)} L`}
          subtitle={lang === 'mr' ? 'सत्रनिहाय विभागणी' : 'Session split'}
          icon={<History className="h-5 w-5" />}
          accent="primary"
        />
        <StatCard
          label={copy.totalProducers}
          value={String(metrics.activeProducers)}
          subtitle={lang === 'mr' ? 'सक्रिय दूध उत्पादक' : 'Active producers'}
          icon={<Users className="h-5 w-5" />}
          accent="neutral"
          onClick={() => onNavigate('customers')}
        />
      </div>

      {/* CHANGE 1 (matching Android ordering): MAIN MODULES SECTION ABOVE FINANCIAL SUMMARY & P&L */}
      <section className="space-y-3">
        <h2 className="text-base sm:text-lg font-bold text-slate-900 dark:text-white">
          {copy.mainModules}
        </h2>
        <div className="grid grid-cols-2 sm:grid-cols-3 lg:grid-cols-4 gap-3 sm:gap-4">
          {moduleCards.map((card) => (
            <button
              key={card.id}
              type="button"
              onClick={() => onNavigate(card.id)}
              className="ds-card p-4 flex flex-col items-start gap-3 text-left hover:border-primary/60 hover:shadow-md transition cursor-pointer"
            >
              <div className={`h-10 w-10 rounded-xl flex items-center justify-center ${card.color}`}>
                {card.icon}
              </div>
              <span className="text-sm font-semibold text-slate-900 dark:text-white leading-snug">
                {card.label}
              </span>
            </button>
          ))}
        </div>
      </section>

      {/* Financial Summary & P&L section BELOW Main Modules */}
      <section className="space-y-3">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <h2 className="text-base sm:text-lg font-bold text-slate-900 dark:text-white">
            {copy.financialSummary}
          </h2>
          {completeness && (
            <span
              className={`text-[11px] font-semibold px-2.5 py-1 rounded-full ${
                completeness.complete
                  ? 'bg-emerald-100 text-emerald-900 dark:bg-emerald-950/60 dark:text-emerald-200'
                  : 'bg-amber-100 text-amber-900 dark:bg-amber-950/60 dark:text-amber-200'
              }`}
            >
              {formatCompletenessStatusText(completeness)}
            </span>
          )}
        </div>
        <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-4">
          <StatCard
            label={lang === 'mr' ? 'एकूण उत्पन्न (दूध विक्री + खाद्य)' : 'Total Revenue (Sales + Feed)'}
            value={formatInrFromPaise(metrics.totalRevenuePaise)}
            subtitle={`Income: ${formatInrFromPaise(metrics.totalIncomePaise)} · Feed: ${formatInrFromPaise(metrics.feedSalesPaise)}`}
            icon={<TrendingUp className="h-5 w-5" />}
            accent="success"
          />
          <StatCard
            label={lang === 'mr' ? 'दूध संकलन, खर्च व खाद्य खरेदी' : 'Milk Payout + Expenses + Feed'}
            value={formatInrFromPaise(metrics.totalCostPaise)}
            subtitle={`Cow: ${formatInrFromPaise(metrics.cowMilkCostPaise)} · Buf: ${formatInrFromPaise(metrics.buffaloMilkCostPaise)}`}
            icon={<TrendingDown className="h-5 w-5" />}
            accent="danger"
          />
          <StatCard
            label={lang === 'mr' ? 'निव्वळ नफा / तोटा (P&L)' : 'Net Dairy P&L (Incl. Feed)'}
            value={formatInrFromPaise(metrics.netPnLPaise)}
            subtitle={`Op. P&L (excl. feed): ${formatInrFromPaise(metrics.operatingPnLPaise)}`}
            icon={metrics.netPnLPaise >= 0 ? <TrendingUp className="h-5 w-5" /> : <TrendingDown className="h-5 w-5" />}
            accent={metrics.netPnLPaise >= 0 ? 'success' : 'danger'}
          />
          <StatCard
            label={lang === 'mr' ? 'प्रलंबित अॅडव्हान्स / खाद्य बाकी' : 'Advances & Feed Due'}
            value={formatInrFromPaise(metrics.advanceOutstandingPaise + metrics.feedCustomerDuePaise)}
            subtitle={`Adv: ${formatInrFromPaise(metrics.advanceOutstandingPaise)} · Feed: ${formatInrFromPaise(metrics.feedCustomerDuePaise)}`}
            icon={<Wallet className="h-5 w-5" />}
            accent="warning"
          />
        </div>
      </section>
    </div>
  );
}

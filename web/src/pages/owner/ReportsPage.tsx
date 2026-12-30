import { useMemo, useState } from 'react';
import {
  AlertTriangle,
  CheckCircle2,
  Download,
  Loader2,
  Printer,
} from 'lucide-react';
import type { AppLanguage, OwnerWorkspaceData } from '../../types';
import { t } from '../../lib/i18n';
import { downloadUtf8CsvText, monthDateRange, todayIsoDate } from '../../lib/format';
import {
  buildReportCsvContent,
  computeReport,
  formatCompletenessStatusText,
  REPORT_TITLES,
  type ReportType,
} from '../../lib/reportEngine';
import type { FinancialCompletenessStatus } from '../../lib/quotaPolicy';
import { StatCard } from '../../components/UiKit';

interface ReportsPageProps {
  data: OwnerWorkspaceData;
  lang: AppLanguage;
  dairyName?: string;
  completeness?: FinancialCompletenessStatus;
  onLoadAllHistory?: () => void;
  loadingHistory?: boolean;
  syncError?: string | null;
}

const REPORT_DISPLAY_PAGE_SIZE = 100;

export function ReportsPage({
  data,
  lang,
  dairyName = 'DairySphere',
  completeness,
  onLoadAllHistory,
  loadingHistory,
  syncError,
}: ReportsPageProps) {
  const copy = t(lang);
  const now = new Date();
  const initialMonth = monthDateRange(now.getFullYear(), now.getMonth() + 1);
  const [reportType, setReportType] = useState<ReportType>('MONTHLY');
  const [startDate, setStartDate] = useState(initialMonth.start);
  const [endDate, setEndDate] = useState(initialMonth.end);
  const [visibleLimit, setVisibleLimit] = useState(REPORT_DISPLAY_PAGE_SIZE);

  const report = useMemo(
    () => computeReport(data, { reportType, startDate, endDate }),
    [data, reportType, startDate, endDate]
  );

  const completenessText = formatCompletenessStatusText(completeness);

  const handleExportCsv = () => {
    if (report.dateError) return;
    const csv = buildReportCsvContent(report, {
      dairyName,
      generatedAtIso: new Date().toISOString(),
      completeness,
    });
    downloadUtf8CsvText(
      `dairysphere_${reportType.toLowerCase()}_${startDate || 'all'}_${endDate || todayIsoDate()}.csv`,
      csv
    );
  };

  const visibleRows = useMemo(
    () => report.rows.slice(0, visibleLimit),
    [report.rows, visibleLimit]
  );
  const hasMoreRows = report.rows.length > visibleLimit;

  return (
    <div className="space-y-5">
      {/* Print / PDF metadata header */}
      <div className="hidden print:block border-b border-slate-300 pb-3 mb-4 text-xs text-slate-800 space-y-1">
        <h1 className="text-lg font-extrabold">{dairyName} — {report.title}</h1>
        <p>Date Range: {report.startDate || 'ALL'} to {report.endDate || 'ALL'} · Generated: {todayIsoDate()}</p>
        <p className="font-semibold">Data Completeness: {completenessText}</p>
      </div>

      {/* Sync Error State */}
      {syncError && (
        <div className="p-3 rounded-xl bg-red-50 border border-red-300 text-red-900 dark:bg-red-950/40 dark:border-red-800 dark:text-red-100 text-xs flex items-start gap-2 no-print">
          <AlertTriangle className="h-4 w-4 shrink-0 mt-0.5" />
          <span>
            <strong>Sync Error:</strong> {syncError} Displayed figures reflect last loaded data only.
          </span>
        </div>
      )}

      {/* Completeness Status Banner (Partial vs Safety Cap vs Complete) */}
      {completeness && !completeness.complete ? (
        <div className="p-3 rounded-xl bg-amber-50 border border-amber-300 text-amber-900 dark:bg-amber-950/40 dark:border-amber-800 dark:text-amber-100 text-xs flex flex-wrap items-center justify-between gap-2 no-print">
          <div className="flex items-start gap-2 min-w-0">
            <AlertTriangle className="h-4 w-4 shrink-0 mt-0.5" />
            <span>
              <strong>{completeness.truncated ? 'Incomplete History (Safety Cap Reached):' : 'Partial Report Warning:'}</strong>{' '}
              {completeness.warning} Exported CSV/PDF is labeled as partial/incomplete.
            </span>
          </div>
          {onLoadAllHistory && !completeness.truncated && (
            <button
              type="button"
              disabled={loadingHistory}
              onClick={onLoadAllHistory}
              className="ds-btn-primary py-1 px-2.5 text-xs shrink-0"
            >
              {loadingHistory && <Loader2 className="h-3 w-3 animate-spin" />}
              <span>Load Full History</span>
            </button>
          )}
        </div>
      ) : completeness ? (
        <div className="p-2.5 px-3 rounded-xl bg-emerald-50 border border-emerald-200 text-emerald-900 dark:bg-emerald-950/40 dark:border-emerald-800 dark:text-emerald-100 text-xs flex items-center gap-2 no-print">
          <CheckCircle2 className="h-4 w-4 shrink-0" />
          <span>
            <strong>Loaded History Complete:</strong> {completeness.loadedCount} synced record(s) loaded. Totals match Dashboard, Ledger, and Bills for the selected date range.
          </span>
        </div>
      ) : null}

      {/* Controls */}
      <div className="ds-card p-5 flex flex-wrap items-end justify-between gap-3 no-print">
        <div className="flex flex-wrap items-end gap-3">
          <div>
            <label className="block text-xs font-semibold mb-1">Report Type</label>
            <select
              value={reportType}
              onChange={(e) => {
                setReportType(e.target.value as ReportType);
                setVisibleLimit(REPORT_DISPLAY_PAGE_SIZE);
              }}
              className="ds-input"
            >
              <option value="DAILY">{REPORT_TITLES.DAILY}</option>
              <option value="MONTHLY">{REPORT_TITLES.MONTHLY}</option>
              <option value="YEARLY">{REPORT_TITLES.YEARLY}</option>
              <option value="MILK_TYPE">{REPORT_TITLES.MILK_TYPE}</option>
              <option value="SESSION">{REPORT_TITLES.SESSION}</option>
              <option value="CUSTOMER">{REPORT_TITLES.CUSTOMER}</option>
              <option value="FAT_SNF">{REPORT_TITLES.FAT_SNF}</option>
              <option value="BILLS">{REPORT_TITLES.BILLS}</option>
              <option value="PAYMENTS_DEDUCTIONS">{REPORT_TITLES.PAYMENTS_DEDUCTIONS}</option>
              <option value="ADVANCES">{REPORT_TITLES.ADVANCES}</option>
              <option value="FEED_OUTSTANDING">{REPORT_TITLES.FEED_OUTSTANDING}</option>
              <option value="FEED">{REPORT_TITLES.FEED}</option>
              <option value="FINANCE">{REPORT_TITLES.FINANCE}</option>
              <option value="PNL">{REPORT_TITLES.PNL}</option>
            </select>
          </div>
          <div>
            <label className="block text-xs font-semibold mb-1">From</label>
            <input
              type="date"
              value={startDate}
              onChange={(e) => {
                setStartDate(e.target.value);
                setVisibleLimit(REPORT_DISPLAY_PAGE_SIZE);
              }}
              className="ds-input"
            />
          </div>
          <div>
            <label className="block text-xs font-semibold mb-1">To</label>
            <input
              type="date"
              value={endDate}
              onChange={(e) => {
                setEndDate(e.target.value);
                setVisibleLimit(REPORT_DISPLAY_PAGE_SIZE);
              }}
              className="ds-input"
            />
          </div>
        </div>
        <div className="flex gap-2">
          <button
            type="button"
            disabled={Boolean(report.dateError)}
            onClick={handleExportCsv}
            className="ds-btn-primary py-2 text-xs"
          >
            <Download className="h-4 w-4" />
            <span>{copy.exportCsv}</span>
          </button>
          <button
            type="button"
            disabled={Boolean(report.dateError)}
            onClick={() => window.print()}
            className="ds-btn-secondary py-2 text-xs"
          >
            <Printer className="h-4 w-4" />
            <span>{copy.print}</span>
          </button>
        </div>
      </div>

      {/* Invalid Date Window Error */}
      {report.dateError ? (
        <div className="ds-card p-6 text-center text-sm text-red-700 dark:text-red-300 font-semibold">
          {report.dateError}
        </div>
      ) : (
        <>
          {/* Context-accurate KPI Summary Cards */}
          <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-4">
            {report.cards.map((card) => (
              <StatCard
                key={card.label}
                label={card.label}
                value={card.value}
                subtitle={card.subtitle}
                icon={<Download className="h-4 w-4" />}
                accent={card.accent}
              />
            ))}
          </div>

          {/* Data Table */}
          <div className="ds-card overflow-x-auto">
            {loadingHistory && (
              <div className="px-4 py-2 border-b border-slate-200 dark:border-slate-700 bg-sky-50/70 dark:bg-sky-950/30 text-xs text-sky-900 dark:text-sky-200 flex items-center gap-2 no-print">
                <Loader2 className="h-3.5 w-3.5 animate-spin" />
                <span>Loading older historical records…</span>
              </div>
            )}
            <table className="w-full text-sm">
              <thead>
                <tr className="text-left text-xs uppercase text-muted bg-slate-50 dark:bg-slate-800/60 border-b border-slate-200 dark:border-slate-700">
                  {report.headers.map((h) => (
                    <th key={h} className="py-3 px-4 whitespace-nowrap">{h}</th>
                  ))}
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100 dark:divide-slate-800">
                {report.rows.length === 0 ? (
                  <tr>
                    <td colSpan={Math.max(1, report.headers.length)} className="py-10 text-center text-sm text-muted">
                      {lang === 'mr'
                        ? 'निवडलेल्या कालावधीसाठी डेटा उपलब्ध नाही.'
                        : 'No loaded records match the selected date range and report filter.'}
                    </td>
                  </tr>
                ) : (
                  visibleRows.map((row, idx) => (
                    <tr key={idx}>
                      {row.map((cell, ci) => (
                        <td key={ci} className="py-2.5 px-4 whitespace-nowrap">{String(cell)}</td>
                      ))}
                    </tr>
                  ))
                )}
              </tbody>
            </table>
            {hasMoreRows && (
              <div className="p-3 border-t border-slate-200 dark:border-slate-700 flex flex-wrap items-center justify-between gap-2 text-xs text-muted no-print">
                <span>
                  Showing {visibleRows.length} of {report.rows.length} rows (summary cards and CSV export include all {report.rows.length} matching loaded rows).
                </span>
                <button
                  type="button"
                  onClick={() => setVisibleLimit((prev) => prev + REPORT_DISPLAY_PAGE_SIZE)}
                  className="ds-btn-secondary py-1 px-3 text-xs"
                >
                  Show More Rows
                </button>
              </div>
            )}
          </div>
        </>
      )}
    </div>
  );
}

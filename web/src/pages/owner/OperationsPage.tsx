import { useEffect, useState } from 'react';
import { History, Loader2, RefreshCw, RotateCcw, Trash2 } from 'lucide-react';
import type {
  AppLanguage,
  AuditHistoryItem,
  OwnerWorkspaceData,
  RecycleBinItem,
} from '../../types';
import { formatShortDateTime } from '../../lib/format';
import type { PaginatedSliceState } from '../../lib/quotaPolicy';
import {
  buildRecycleBinRestorePlan,
  isRestorableEntityType,
  stripSyncUuidMarker,
} from '../../lib/recycleBinEngine';
import { Badge, EmptyState, type ToastMessage } from '../../components/UiKit';
import {
  type TenantWriteContext,
  commitSyncPlanAtomic,
} from '../../services/syncService';

interface OperationsPageProps {
  data: OwnerWorkspaceData;
  ctx: TenantWriteContext;
  lang: AppLanguage;
  onToast: (toast: Omit<ToastMessage, 'id'>) => void;
  recycleState?: PaginatedSliceState<RecycleBinItem>;
  auditState?: PaginatedSliceState<AuditHistoryItem>;
  auditWindow?: { startDate: string; endDate: string };
  onLoadRecycle?: (append: boolean) => void;
  onLoadAudit?: (opts?: { append?: boolean; startDate?: string; endDate?: string }) => void;
  onRecycleItemRestored?: (recycleUuid: string) => void;
}

export function OperationsPage({
  data,
  ctx,
  lang,
  onToast,
  recycleState,
  auditState,
  auditWindow,
  onLoadRecycle,
  onLoadAudit,
  onRecycleItemRestored,
}: OperationsPageProps) {
  const [tab, setTab] = useState<'recycle' | 'audit'>('recycle');
  const [restoringId, setRestoringId] = useState<string | null>(null);
  const [startInput, setStartInput] = useState(auditWindow?.startDate || '');
  const [endInput, setEndInput] = useState(auditWindow?.endDate || '');

  useEffect(() => {
    if (auditWindow) {
      setStartInput(auditWindow.startDate);
      setEndInput(auditWindow.endDate);
    }
  }, [auditWindow?.startDate, auditWindow?.endDate]);

  // On-demand fetch: load only when active tab has not been fetched yet in this session.
  useEffect(() => {
    if (tab === 'recycle' && onLoadRecycle && recycleState && !recycleState.loaded && !recycleState.loading && !recycleState.error) {
      onLoadRecycle(false);
    }
    if (tab === 'audit' && onLoadAudit && auditState && !auditState.loaded && !auditState.loading && !auditState.error) {
      onLoadAudit({ append: false });
    }
  }, [
    tab,
    onLoadRecycle,
    onLoadAudit,
    recycleState?.loaded,
    recycleState?.loading,
    recycleState?.error,
    auditState?.loaded,
    auditState?.loading,
    auditState?.error,
  ]);

  const recycleItems = recycleState ? recycleState.items : data.recycleBin;
  const auditItems = auditState ? auditState.items : data.auditHistory;
  const inBin = recycleItems.filter((r) => r.status === 'IN_BIN');

  const handleRestore = async (item: RecycleBinItem) => {
    setRestoringId(item.recycleUuid);
    try {
      const plan = buildRecycleBinRestorePlan(data, item);
      await commitSyncPlanAtomic(ctx, plan.writes, plan.audit, {
        updates: plan.recycleUpdates,
      });
      onRecycleItemRestored?.(item.recycleUuid);
      onToast({ kind: 'success', text: `Restored "${item.displayTitle}".` });
    } catch (err) {
      onToast({ kind: 'error', text: err instanceof Error ? err.message : 'Restore failed.' });
    } finally {
      setRestoringId(null);
    }
  };

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="inline-flex p-1 rounded-xl bg-slate-200/70 dark:bg-slate-800">
          <button
            type="button"
            onClick={() => setTab('recycle')}
            className={`px-4 py-1.5 rounded-lg text-xs font-semibold cursor-pointer flex items-center gap-1.5 ${tab === 'recycle' ? 'bg-surface shadow-sm' : 'text-muted'}`}
          >
            <Trash2 className="h-3.5 w-3.5" />
            <span>
              {lang === 'mr' ? 'रिसायकल बिन' : 'Recycle Bin'} ({inBin.length}
              {recycleState?.hasMore ? '+' : ''})
            </span>
          </button>
          <button
            type="button"
            onClick={() => setTab('audit')}
            className={`px-4 py-1.5 rounded-lg text-xs font-semibold cursor-pointer flex items-center gap-1.5 ${tab === 'audit' ? 'bg-surface shadow-sm' : 'text-muted'}`}
          >
            <History className="h-3.5 w-3.5" />
            <span>
              {lang === 'mr' ? 'ऑडिट इतिहास' : 'Audit History'} ({auditItems.length}
              {auditState?.hasMore ? '+' : ''})
            </span>
          </button>
        </div>

        {tab === 'recycle' && onLoadRecycle && (
          <button
            type="button"
            disabled={recycleState?.loading || recycleState?.loadingMore}
            onClick={() => onLoadRecycle(false)}
            className="ds-btn-secondary py-1.5 px-3 text-xs"
          >
            {recycleState?.loading ? (
              <Loader2 className="h-3.5 w-3.5 animate-spin" />
            ) : (
              <RefreshCw className="h-3.5 w-3.5" />
            )}
            <span>Refresh Recycle Bin</span>
          </button>
        )}
      </div>

      {tab === 'recycle' ? (
        <div className="space-y-3">
          {recycleState?.error && (
            <div className="p-3 rounded-xl bg-amber-50 border border-amber-300 text-amber-900 dark:bg-amber-950/40 dark:border-amber-800 dark:text-amber-100 text-xs">
              <strong>Recycle Bin Load Notice:</strong> {recycleState.error}
            </div>
          )}
          <div className="ds-card overflow-x-auto">
            {recycleState?.loading && recycleItems.length === 0 ? (
              <div className="flex items-center justify-center py-12 gap-2 text-sm text-muted">
                <Loader2 className="h-4 w-4 animate-spin" /> Loading recycle bin page...
              </div>
            ) : recycleItems.length === 0 ? (
              <div className="p-6">
                <EmptyState title="Recycle Bin is empty" icon={<Trash2 className="h-8 w-8" />} />
              </div>
            ) : (
              <table className="w-full text-sm">
                <thead>
                  <tr className="text-left text-xs uppercase text-muted bg-slate-50 dark:bg-slate-800/60 border-b border-slate-200 dark:border-slate-700">
                    <th className="py-3 px-4">Item</th>
                    <th className="py-3 px-3">Type</th>
                    <th className="py-3 px-3">Deleted At</th>
                    <th className="py-3 px-3">Status</th>
                    <th className="py-3 px-4 text-right">Action</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-slate-100 dark:divide-slate-800">
                  {recycleItems.map((r) => (
                    <tr key={r.recycleUuid}>
                      <td className="py-3 px-4">
                        <p className="font-semibold">{r.displayTitle}</p>
                        <p className="text-xs text-muted">{r.displaySubtitle}</p>
                        {stripSyncUuidMarker(r.deletionReason) && (
                          <p className="text-[11px] text-muted mt-0.5">
                            Reason: {stripSyncUuidMarker(r.deletionReason)}
                          </p>
                        )}
                      </td>
                      <td className="py-3 px-3"><Badge tone="neutral">{r.entityType}</Badge></td>
                      <td className="py-3 px-3 text-xs text-muted">{formatShortDateTime(r.deletedAtMillis)}</td>
                      <td className="py-3 px-3">
                        <Badge tone={r.status === 'IN_BIN' ? 'warning' : r.status === 'RESTORED' ? 'success' : 'danger'}>
                          {r.status}
                        </Badge>
                      </td>
                      <td className="py-3 px-4 text-right">
                        {r.status === 'IN_BIN' &&
                          (isRestorableEntityType(r.entityType) ? (
                            <button
                              type="button"
                              disabled={restoringId === r.recycleUuid}
                              onClick={() => handleRestore(r)}
                              className="ds-btn-secondary py-1.5 px-3 text-xs"
                            >
                              <RotateCcw className="h-3.5 w-3.5" />
                              <span>Restore</span>
                            </button>
                          ) : (
                            <span className="text-[11px] text-muted">Restore unsupported</span>
                          ))}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            )}
            {recycleState?.hasMore && onLoadRecycle && (
              <div className="p-3 border-t border-slate-200 dark:border-slate-700 flex items-center justify-between gap-2 text-xs text-muted">
                <span>Loaded {recycleItems.length} item(s). More archived entries exist.</span>
                <button
                  type="button"
                  disabled={recycleState.loadingMore}
                  onClick={() => onLoadRecycle(true)}
                  className="ds-btn-secondary py-1.5 px-3 text-xs"
                >
                  {recycleState.loadingMore && <Loader2 className="h-3 w-3 animate-spin" />}
                  <span>Load More</span>
                </button>
              </div>
            )}
          </div>
        </div>
      ) : (
        <div className="space-y-3">
          {onLoadAudit && (
            <div className="ds-card p-3 flex flex-wrap items-end gap-2">
              <div>
                <label className="block text-[11px] font-semibold mb-1">From Date</label>
                <input
                  type="date"
                  value={startInput}
                  onChange={(e) => setStartInput(e.target.value)}
                  className="ds-input py-1.5 text-xs"
                />
              </div>
              <div>
                <label className="block text-[11px] font-semibold mb-1">To Date</label>
                <input
                  type="date"
                  value={endInput}
                  onChange={(e) => setEndInput(e.target.value)}
                  className="ds-input py-1.5 text-xs"
                />
              </div>
              <button
                type="button"
                disabled={auditState?.loading || auditState?.loadingMore}
                onClick={() => onLoadAudit({ append: false, startDate: startInput, endDate: endInput })}
                className="ds-btn-primary py-1.5 px-3 text-xs"
              >
                {auditState?.loading && <Loader2 className="h-3 w-3 animate-spin" />}
                <span>Apply Window</span>
              </button>
              <button
                type="button"
                disabled={auditState?.loading || auditState?.loadingMore}
                onClick={() => {
                  setStartInput('');
                  setEndInput('');
                  onLoadAudit({ append: false, startDate: '', endDate: '' });
                }}
                className="ds-btn-secondary py-1.5 px-3 text-xs"
              >
                Latest (All Dates)
              </button>
              <span className="text-[11px] text-muted ml-auto">
                Paginated on-demand query (50 rows/page) to conserve Spark reads.
              </span>
            </div>
          )}

          {auditState?.error && (
            <div className="p-3 rounded-xl bg-amber-50 border border-amber-300 text-amber-900 dark:bg-amber-950/40 dark:border-amber-800 dark:text-amber-100 text-xs">
              <strong>Audit History Load Notice:</strong> {auditState.error}
            </div>
          )}

          <div className="ds-card overflow-x-auto">
            {auditState?.loading && auditItems.length === 0 ? (
              <div className="flex items-center justify-center py-12 gap-2 text-sm text-muted">
                <Loader2 className="h-4 w-4 animate-spin" /> Loading audit history page...
              </div>
            ) : auditItems.length === 0 ? (
              <div className="p-6">
                <EmptyState title="No audit history entries found for this window" icon={<History className="h-8 w-8" />} />
              </div>
            ) : (
              <table className="w-full text-sm">
                <thead>
                  <tr className="text-left text-xs uppercase text-muted bg-slate-50 dark:bg-slate-800/60 border-b border-slate-200 dark:border-slate-700">
                    <th className="py-3 px-4">Date / Time</th>
                    <th className="py-3 px-3">Module</th>
                    <th className="py-3 px-3">Action</th>
                    <th className="py-3 px-3">Actor</th>
                    <th className="py-3 px-4">Summary</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-slate-100 dark:divide-slate-800">
                  {auditItems.map((a) => (
                    <tr key={a.auditUuid}>
                      <td className="py-2.5 px-4 text-xs whitespace-nowrap">{a.actionDate} {a.actionTime}</td>
                      <td className="py-2.5 px-3"><Badge tone="info">{a.moduleName}</Badge></td>
                      <td className="py-2.5 px-3 font-mono text-xs">{a.actionType}</td>
                      <td className="py-2.5 px-3 text-xs">{a.performedBy}</td>
                      <td className="py-2.5 px-4 text-xs text-muted">{a.diffSummary || a.reasonRemark || '—'}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            )}
            {auditState?.hasMore && onLoadAudit && (
              <div className="p-3 border-t border-slate-200 dark:border-slate-700 flex items-center justify-between gap-2 text-xs text-muted">
                <span>Loaded {auditItems.length} audit entry(ies). Older entries available.</span>
                <button
                  type="button"
                  disabled={auditState.loadingMore}
                  onClick={() => onLoadAudit({ append: true })}
                  className="ds-btn-secondary py-1.5 px-3 text-xs"
                >
                  {auditState.loadingMore && <Loader2 className="h-3 w-3 animate-spin" />}
                  <span>Load More</span>
                </button>
              </div>
            )}
          </div>
        </div>
      )}
    </div>
  );
}

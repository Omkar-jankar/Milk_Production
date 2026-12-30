import React, { useMemo, useRef, useState } from 'react';
import { ClipboardList, Loader2, Pencil, Percent, Plus, Search, Trash2 } from 'lucide-react';
import type { AppLanguage, OwnerWorkspaceData, RateChart, RateEntry, SyncedItem } from '../../types';
import { t } from '../../lib/i18n';
import { newUuid } from '../../lib/crypto';
import { todayIsoDate } from '../../lib/format';
import {
  buildBulkRateAdjustmentPlan,
  buildCreateRateEntryPlan,
  buildDeleteRateEntryPlan,
  buildToggleRateChartStatusPlan,
  buildUpdateRateChartPlan,
  buildUpdateRateEntryPlan,
} from '../../lib/financeIntegrityEngine';
import { computeNextChartVersion } from '../../lib/rateChartVersion';
import { Badge, ConfirmDialog, EmptyState, Modal, type ToastMessage } from '../../components/UiKit';
import {
  type TenantWriteContext,
  commitSyncPlanAtomic,
  createRateChartAtomic,
} from '../../services/syncService';

interface RateChartsPageProps {
  data: OwnerWorkspaceData;
  ctx: TenantWriteContext;
  lang: AppLanguage;
  onToast: (toast: Omit<ToastMessage, 'id'>) => void;
}

export function RateChartsPage({ data, ctx, lang, onToast }: RateChartsPageProps) {
  const copy = t(lang);
  const mr = lang === 'mr';

  const [selectedChartId, setSelectedChartId] = useState<string>('');
  const [chartSearch, setChartSearch] = useState('');
  const [milkFilter, setMilkFilter] = useState<'ALL' | 'COW' | 'BUFFALO'>('ALL');
  const [statusFilter, setStatusFilter] = useState<'ALL' | 'ACTIVE' | 'INACTIVE'>('ALL');

  const [chartModal, setChartModal] = useState(false);
  const [editingChart, setEditingChart] = useState<SyncedItem<RateChart> | null>(null);
  const [entryModal, setEntryModal] = useState(false);
  const [editingEntry, setEditingEntry] = useState<SyncedItem<RateEntry> | null>(null);
  const [deleteTarget, setDeleteTarget] = useState<SyncedItem<RateEntry> | null>(null);
  const [adjustModal, setAdjustModal] = useState(false);
  const [adjustChartUuids, setAdjustChartUuids] = useState<string[]>([]);
  const [saving, setSaving] = useState(false);
  const savingRef = useRef(false);
  const entryUuidRef = useRef<string | null>(null);

  const [chartForm, setChartForm] = useState({
    chartName: '',
    milkType: 'COW' as 'COW' | 'BUFFALO',
    effectiveFrom: todayIsoDate(),
    effectiveTo: '',
    remarks: '',
    status: 'ACTIVE' as 'ACTIVE' | 'INACTIVE',
  });

  const [entryForm, setEntryForm] = useState({
    entryMode: 'RANGE' as 'EXACT' | 'RANGE',
    fatValue: '',
    snfValue: '',
    fatMin: '',
    fatMax: '',
    snfMin: '',
    snfMax: '',
    ratePerLiter: '',
    status: 'ACTIVE' as 'ACTIVE' | 'INACTIVE',
    remarks: '',
  });

  const [adjustForm, setAdjustForm] = useState({
    mode: 'FLAT' as 'FLAT' | 'PERCENT',
    delta: '',
  });

  const charts = useMemo(
    () => data.rateCharts.filter((c) => !c.meta.deleted && !c.data.isDeleted),
    [data.rateCharts]
  );

  const filteredCharts = useMemo(() => {
    const q = chartSearch.trim().toLowerCase();
    return charts.filter((c) => {
      if (milkFilter !== 'ALL' && c.data.milkType !== milkFilter) return false;
      if (statusFilter !== 'ALL' && c.data.status !== statusFilter) return false;
      if (!q) return true;
      return (
        c.data.chartName.toLowerCase().includes(q) ||
        c.data.effectiveFrom.includes(q) ||
        `v${c.data.chartVersion}`.includes(q)
      );
    });
  }, [charts, chartSearch, milkFilter, statusFilter]);

  const selectedChart = useMemo(
    () =>
      filteredCharts.find((c) => c.meta.syncUuid === selectedChartId) ||
      filteredCharts[0] ||
      charts.find((c) => c.meta.syncUuid === selectedChartId) ||
      charts[0] ||
      null,
    [filteredCharts, charts, selectedChartId]
  );

  const chartEntries = useMemo(() => {
    if (!selectedChart) return [];
    return data.rateEntries
      .filter((e) => !e.meta.deleted)
      .filter(
        (e) =>
          (e.data.rateChartSyncUuid && e.data.rateChartSyncUuid === selectedChart.meta.syncUuid) ||
          e.data.rateChartId === selectedChart.data.rateChartId
      )
      .sort((a, b) => (a.data.fatMin ?? a.data.fatValue ?? 0) - (b.data.fatMin ?? b.data.fatValue ?? 0));
  }, [data.rateEntries, selectedChart]);

  const previewNextVersion = useMemo(
    () => computeNextChartVersion(data.rateCharts, chartForm.milkType),
    [data.rateCharts, chartForm.milkType]
  );

  const openCreateChart = () => {
    setEditingChart(null);
    setChartForm({
      chartName: '',
      milkType: 'COW',
      effectiveFrom: todayIsoDate(),
      effectiveTo: '',
      remarks: '',
      status: 'ACTIVE',
    });
    setChartModal(true);
  };

  const openEditChart = (item: SyncedItem<RateChart>) => {
    setEditingChart(item);
    setChartForm({
      chartName: item.data.chartName,
      milkType: item.data.milkType,
      effectiveFrom: item.data.effectiveFrom,
      effectiveTo: item.data.effectiveTo || '',
      remarks: item.data.remarks || '',
      status: item.data.status,
    });
    setChartModal(true);
  };

  const closeChartModal = () => {
    setChartModal(false);
    setEditingChart(null);
  };

  const handleSaveChart = async (e: React.FormEvent) => {
    e.preventDefault();
    if (savingRef.current) return;
    if (!chartForm.chartName.trim()) {
      onToast({ kind: 'error', text: mr ? 'दरपत्रकाचे नाव आवश्यक आहे.' : 'Chart name is required.' });
      return;
    }
    if (chartForm.effectiveTo && chartForm.effectiveTo < chartForm.effectiveFrom) {
      onToast({
        kind: 'error',
        text: mr
          ? 'अंतिम तारीख ही लागू तारखेपेक्षा आधीची असू शकत नाही.'
          : 'Effective To date cannot be earlier than Effective From.',
      });
      return;
    }
    savingRef.current = true;
    setSaving(true);
    try {
      if (editingChart) {
        const plan = buildUpdateRateChartPlan({
          existing: editingChart,
          chartName: chartForm.chartName,
          effectiveFrom: chartForm.effectiveFrom,
          effectiveTo: chartForm.effectiveTo || null,
          remarks: chartForm.remarks || null,
          status: chartForm.status,
        });
        await commitSyncPlanAtomic(ctx, plan.writes, plan.audit);
        setSelectedChartId(editingChart.meta.syncUuid);
        closeChartModal();
        onToast({
          kind: 'success',
          text: mr
            ? 'दरपत्रक आणि ऑडिट नोंद सुरक्षितपणे अद्ययावत झाली.'
            : `Rate chart "${plan.updatedChart.chartName}" updated & audited.`,
        });
      } else {
        const created = await createRateChartAtomic(ctx, {
          localCharts: data.rateCharts,
          chartName: chartForm.chartName,
          milkType: chartForm.milkType,
          effectiveFrom: chartForm.effectiveFrom,
          effectiveTo: chartForm.effectiveTo || null,
          remarks: chartForm.remarks || null,
        });
        setSelectedChartId(created.syncUuid);
        closeChartModal();
        onToast({
          kind: 'success',
          text: mr
            ? `नवीन दरपत्रक तयार झाले (${created.milkType} v${created.chartVersion}).`
            : `Rate chart created (${created.milkType} v${created.chartVersion}).`,
        });
      }
    } catch (err) {
      onToast({
        kind: 'error',
        text: err instanceof Error ? err.message : mr ? 'दरपत्रक जतन करता आले नाही.' : 'Failed to save chart.',
      });
    } finally {
      savingRef.current = false;
      setSaving(false);
    }
  };

  const handleToggleChartStatus = async (item: SyncedItem<RateChart>) => {
    if (savingRef.current) return;
    savingRef.current = true;
    setSaving(true);
    try {
      const plan = buildToggleRateChartStatusPlan(item);
      await commitSyncPlanAtomic(ctx, plan.writes, plan.audit);
      onToast({
        kind: 'success',
        text: mr
          ? `दरपत्रक स्थिती ${plan.updatedChart.status} झाली आणि ऑडिट नोंदवली गेली.`
          : `Chart set to ${plan.updatedChart.status} & audited.`,
      });
    } catch (err) {
      onToast({ kind: 'error', text: err instanceof Error ? err.message : mr ? 'स्थिती बदलता आली नाही.' : 'Status update failed.' });
    } finally {
      savingRef.current = false;
      setSaving(false);
    }
  };

  const openEntryModal = () => {
    setEditingEntry(null);
    entryUuidRef.current = newUuid('RE');
    setEntryForm({
      entryMode: 'RANGE',
      fatValue: '',
      snfValue: '',
      fatMin: '',
      fatMax: '',
      snfMin: '',
      snfMax: '',
      ratePerLiter: '',
      status: 'ACTIVE',
      remarks: '',
    });
    setEntryModal(true);
  };

  const openEditEntryModal = (entry: SyncedItem<RateEntry>) => {
    setEditingEntry(entry);
    entryUuidRef.current = null;
    setEntryForm({
      entryMode: entry.data.entryMode,
      fatValue: entry.data.fatValue != null ? String(entry.data.fatValue) : '',
      snfValue: entry.data.snfValue != null ? String(entry.data.snfValue) : '',
      fatMin: entry.data.fatMin != null ? String(entry.data.fatMin) : '',
      fatMax: entry.data.fatMax != null ? String(entry.data.fatMax) : '',
      snfMin: entry.data.snfMin != null ? String(entry.data.snfMin) : '',
      snfMax: entry.data.snfMax != null ? String(entry.data.snfMax) : '',
      ratePerLiter: String(entry.data.ratePerLiter),
      status: entry.data.status === 'INACTIVE' ? 'INACTIVE' : 'ACTIVE',
      remarks: entry.data.remarks || '',
    });
    setEntryModal(true);
  };

  const closeEntryModal = () => {
    setEntryModal(false);
    setEditingEntry(null);
    entryUuidRef.current = null;
  };

  const handleSaveEntry = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!selectedChart || savingRef.current) return;
    savingRef.current = true;
    setSaving(true);
    try {
      if (editingEntry) {
        const plan = buildUpdateRateEntryPlan({
          chart: selectedChart,
          existing: editingEntry,
          allEntries: data.rateEntries,
          entryMode: entryForm.entryMode,
          fatValue: entryForm.entryMode === 'EXACT' ? Number(entryForm.fatValue) : null,
          snfValue: entryForm.entryMode === 'EXACT' ? Number(entryForm.snfValue) : null,
          fatMin: entryForm.entryMode === 'RANGE' ? Number(entryForm.fatMin) : null,
          fatMax: entryForm.entryMode === 'RANGE' ? Number(entryForm.fatMax) : null,
          snfMin: entryForm.entryMode === 'RANGE' ? Number(entryForm.snfMin) : null,
          snfMax: entryForm.entryMode === 'RANGE' ? Number(entryForm.snfMax) : null,
          ratePerLiterRaw: entryForm.ratePerLiter,
          status: entryForm.status,
          remarks: entryForm.remarks || null,
        });
        await commitSyncPlanAtomic(ctx, plan.writes, plan.audit);
        closeEntryModal();
        onToast({
          kind: 'success',
          text: mr ? 'दर नियम आणि ऑडिट नोंद अद्ययावत झाली.' : 'Rate entry & audit updated atomically.',
        });
      } else {
        const syncUuid = entryUuidRef.current || newUuid('RE');
        entryUuidRef.current = syncUuid;
        const plan = buildCreateRateEntryPlan({
          chart: selectedChart,
          existingEntries: data.rateEntries,
          entryMode: entryForm.entryMode,
          fatValue: entryForm.entryMode === 'EXACT' ? Number(entryForm.fatValue) : null,
          snfValue: entryForm.entryMode === 'EXACT' ? Number(entryForm.snfValue) : null,
          fatMin: entryForm.entryMode === 'RANGE' ? Number(entryForm.fatMin) : null,
          fatMax: entryForm.entryMode === 'RANGE' ? Number(entryForm.fatMax) : null,
          snfMin: entryForm.entryMode === 'RANGE' ? Number(entryForm.snfMin) : null,
          snfMax: entryForm.entryMode === 'RANGE' ? Number(entryForm.snfMax) : null,
          ratePerLiterRaw: entryForm.ratePerLiter,
          syncUuid,
        });
        await commitSyncPlanAtomic(ctx, plan.writes, plan.audit);
        closeEntryModal();
        onToast({
          kind: 'success',
          text: mr ? 'दर नियम आणि ऑडिट नोंद जतन झाली.' : 'Rate entry & audit saved atomically.',
        });
      }
    } catch (err) {
      onToast({
        kind: 'error',
        text: err instanceof Error ? err.message : mr ? 'दर नियम जतन करता आला नाही.' : 'Failed to save rate entry.',
      });
    } finally {
      savingRef.current = false;
      setSaving(false);
    }
  };

  const handleConfirmDeleteEntry = async () => {
    if (!deleteTarget || savingRef.current) return;
    const target = deleteTarget;
    setDeleteTarget(null);
    savingRef.current = true;
    setSaving(true);
    try {
      const plan = buildDeleteRateEntryPlan(target, selectedChart?.data.chartName);
      await commitSyncPlanAtomic(ctx, plan.writes, plan.audit);
      onToast({
        kind: 'success',
        text: mr ? 'दर नियम काढून ऑडिट नोंद जतन केली.' : 'Rate entry removed & audited atomically.',
      });
    } catch (err) {
      onToast({ kind: 'error', text: err instanceof Error ? err.message : mr ? 'काढणे अयशस्वी.' : 'Remove failed.' });
    } finally {
      savingRef.current = false;
      setSaving(false);
    }
  };

  const openAdjustModal = () => {
    setAdjustChartUuids(selectedChart ? [selectedChart.meta.syncUuid] : []);
    setAdjustModal(true);
  };

  const toggleAdjustChart = (syncUuid: string) => {
    setAdjustChartUuids((prev) =>
      prev.includes(syncUuid) ? prev.filter((id) => id !== syncUuid) : [...prev, syncUuid]
    );
  };

  const handleBulkAdjust = async (e: React.FormEvent) => {
    e.preventDefault();
    if (savingRef.current) return;
    const delta = Number(adjustForm.delta);
    if (!Number.isFinite(delta) || delta === 0) {
      onToast({ kind: 'error', text: mr ? 'शून्याव्यतिरिक्त अचूक मूल्य प्रविष्ट करा.' : 'Enter a non-zero adjustment value.' });
      return;
    }
    const targetCharts = charts.filter((c) => adjustChartUuids.includes(c.meta.syncUuid));
    if (targetCharts.length === 0) {
      onToast({ kind: 'error', text: mr ? 'किमान एक सक्रिय दरपत्रक निवडा.' : 'Select at least one active rate chart to adjust.' });
      return;
    }
    savingRef.current = true;
    setSaving(true);
    try {
      const plan = buildBulkRateAdjustmentPlan({
        selectedCharts: targetCharts,
        allEntries: data.rateEntries,
        mode: adjustForm.mode,
        delta,
      });
      await commitSyncPlanAtomic(ctx, plan.writes, plan.audit);
      setAdjustModal(false);
      setAdjustForm({ mode: 'FLAT', delta: '' });
      onToast({
        kind: 'success',
        text: mr
          ? `${plan.chartNames.length} दरपत्रकांमधील ${plan.updatedCount} दर नोंदी एकत्रित अद्ययावत झाल्या.`
          : `Atomically updated ${plan.updatedCount} rate entries across ${plan.chartNames.length} chart(s).`,
      });
    } catch (err) {
      onToast({ kind: 'error', text: err instanceof Error ? err.message : mr ? 'एकत्रित दर बदल अयशस्वी.' : 'Bulk adjustment failed.' });
    } finally {
      savingRef.current = false;
      setSaving(false);
    }
  };

  return (
    <div className="space-y-5">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <p className="text-sm text-muted">
          {mr
            ? 'दरपत्रक नसल्यास किंवा तारीख जुळत नसल्यास दूध संकलन नोंद जतन होणार नाही.'
            : 'Milk collections strictly validate against active charts and effective date windows.'}
        </p>
        <button type="button" onClick={openCreateChart} className="ds-btn-primary">
          <Plus className="h-4 w-4" />
          <span>{mr ? 'नवीन दरपत्रक' : 'New Rate Chart'}</span>
        </button>
      </div>

      {charts.length > 0 && (
        <div className="flex flex-wrap items-center gap-2">
          <div className="relative flex-1 min-w-[200px] max-w-sm">
            <Search className="h-4 w-4 text-slate-400 absolute left-3 top-1/2 -translate-y-1/2" />
            <input
              type="text"
              value={chartSearch}
              onChange={(e) => setChartSearch(e.target.value)}
              placeholder={mr ? 'दरपत्रक शोधा...' : 'Search rate charts...'}
              className="ds-input pl-9"
            />
          </div>
          <select
            value={milkFilter}
            onChange={(e) => setMilkFilter(e.target.value as 'ALL' | 'COW' | 'BUFFALO')}
            aria-label={mr ? 'दूध प्रकार फिल्टर' : 'Filter by milk type'}
            className="ds-input w-auto"
          >
            <option value="ALL">{mr ? 'सर्व दूध प्रकार' : 'All Milk Types'}</option>
            <option value="COW">{copy.cowMilk}</option>
            <option value="BUFFALO">{copy.buffaloMilk}</option>
          </select>
          <select
            value={statusFilter}
            onChange={(e) => setStatusFilter(e.target.value as 'ALL' | 'ACTIVE' | 'INACTIVE')}
            aria-label={mr ? 'स्थिती फिल्टर' : 'Filter by status'}
            className="ds-input w-auto"
          >
            <option value="ALL">{mr ? 'सर्व स्थिती' : 'All Statuses'}</option>
            <option value="ACTIVE">{mr ? 'सक्रिय' : 'Active'}</option>
            <option value="INACTIVE">{mr ? 'निष्क्रिय' : 'Inactive'}</option>
          </select>
        </div>
      )}

      {charts.length === 0 ? (
        <div className="ds-card p-6">
          <EmptyState
            title={mr ? 'अद्याप कोणतेही दरपत्रक तयार नाही' : 'No rate charts configured'}
            description={
              mr
                ? 'दूध संकलन नोंदण्यापूर्वी गाय किंवा म्हैस दरपत्रक तयार करा.'
                : 'Create a Cow or Buffalo rate chart with FAT/SNF entries before recording milk collections.'
            }
            icon={<ClipboardList className="h-8 w-8" />}
          />
        </div>
      ) : (
        <div className="grid grid-cols-1 lg:grid-cols-12 gap-5">
          {/* Charts list */}
          <div className="lg:col-span-4 space-y-2.5">
            {filteredCharts.length === 0 ? (
              <div className="ds-card p-4 text-xs text-muted text-center">
                {mr ? 'फिल्टरशी जुळणारे दरपत्रक आढळले नाही.' : 'No rate charts match the current filters.'}
              </div>
            ) : (
              filteredCharts.map((c) => {
                const active = selectedChart?.meta.syncUuid === c.meta.syncUuid;
                return (
                  <button
                    key={c.meta.recordKey}
                    type="button"
                    onClick={() => setSelectedChartId(c.meta.syncUuid)}
                    className={`w-full ds-card p-4 text-left transition cursor-pointer ${
                      active ? 'ring-2 ring-primary border-primary' : 'hover:border-primary/50'
                    }`}
                  >
                    <div className="flex items-center justify-between gap-2">
                      <p className="font-bold text-sm truncate">{c.data.chartName}</p>
                      <Badge tone={c.data.milkType === 'BUFFALO' ? 'buffalo' : 'cow'}>{c.data.milkType}</Badge>
                    </div>
                    <p className="mt-1 text-xs text-muted">
                      {c.data.effectiveFrom} → {c.data.effectiveTo || (mr ? 'सुरू' : 'Ongoing')}
                    </p>
                    <div className="mt-2 flex items-center justify-between">
                      <Badge tone={c.data.status === 'ACTIVE' ? 'success' : 'warning'}>{c.data.status}</Badge>
                      <span className="text-[11px] text-muted">v{c.data.chartVersion}</span>
                    </div>
                  </button>
                );
              })
            )}
          </div>

          {/* Selected chart entries */}
          <div className="lg:col-span-8 ds-card p-5 space-y-4">
            {selectedChart && (
              <>
                <div className="flex flex-wrap items-center justify-between gap-2 pb-3 border-b border-slate-200 dark:border-slate-700">
                  <div>
                    <h3 className="text-base font-bold">{selectedChart.data.chartName}</h3>
                    <p className="text-xs text-muted">
                      {selectedChart.data.milkType} · v{selectedChart.data.chartVersion} ·{' '}
                      {mr ? 'लागू तारीख' : 'Effective'} {selectedChart.data.effectiveFrom}
                      {selectedChart.data.effectiveTo ? ` → ${selectedChart.data.effectiveTo}` : ''}
                    </p>
                    {selectedChart.data.remarks && (
                      <p className="text-xs text-muted mt-0.5">{selectedChart.data.remarks}</p>
                    )}
                  </div>
                  <div className="flex flex-wrap gap-2">
                    <button
                      type="button"
                      onClick={() => openEditChart(selectedChart)}
                      className="ds-btn-secondary py-1.5 px-3 text-xs"
                    >
                      <Pencil className="h-3.5 w-3.5" />
                      <span>{copy.edit}</span>
                    </button>
                    <button
                      type="button"
                      disabled={saving}
                      onClick={() => handleToggleChartStatus(selectedChart)}
                      className="ds-btn-secondary py-1.5 px-3 text-xs"
                    >
                      {selectedChart.data.status === 'ACTIVE'
                        ? mr ? 'निष्क्रिय करा' : 'Deactivate'
                        : mr ? 'सक्रिय करा' : 'Activate'}
                    </button>
                    <button type="button" onClick={openAdjustModal} className="ds-btn-secondary py-1.5 px-3 text-xs">
                      <Percent className="h-3.5 w-3.5" />
                      <span>{mr ? 'दर बदल' : 'Adjust'}</span>
                    </button>
                    <button type="button" onClick={openEntryModal} className="ds-btn-primary py-1.5 px-3 text-xs">
                      <Plus className="h-3.5 w-3.5" />
                      <span>{mr ? 'नियम जोडा' : 'Add Rule'}</span>
                    </button>
                  </div>
                </div>

                {chartEntries.length === 0 ? (
                  <EmptyState
                    title={mr ? 'अद्याप FAT/SNF दर नोंदी नाहीत' : 'No FAT/SNF rate entries yet'}
                    description={mr ? 'अचूक किंवा रेंज दर नियम जोडा.' : 'Add an Exact or Range rate rule.'}
                  />
                ) : (
                  <div className="overflow-x-auto">
                    <table className="w-full text-sm">
                      <thead>
                        <tr className="text-left text-xs uppercase text-muted border-b border-slate-200 dark:border-slate-700">
                          <th className="py-2 pr-3">{mr ? 'प्रकार' : 'Mode'}</th>
                          <th className="py-2 pr-3">FAT %</th>
                          <th className="py-2 pr-3">SNF %</th>
                          <th className="py-2 pr-3">{mr ? 'दर / लिटर' : 'Rate / Liter'}</th>
                          <th className="py-2 pr-3">{mr ? 'स्थिती' : 'Status'}</th>
                          <th className="py-2 text-right">{mr ? 'कृती' : 'Action'}</th>
                        </tr>
                      </thead>
                      <tbody className="divide-y divide-slate-100 dark:divide-slate-800">
                        {chartEntries.map((entry) => (
                          <tr key={entry.meta.recordKey} className={entry.data.status === 'INACTIVE' ? 'opacity-65' : ''}>
                            <td className="py-2.5 pr-3">
                              <Badge tone="neutral">{entry.data.entryMode}</Badge>
                            </td>
                            <td className="py-2.5 pr-3 font-mono text-xs">
                              {entry.data.entryMode === 'EXACT'
                                ? entry.data.fatValue
                                : `${entry.data.fatMin} – ${entry.data.fatMax}`}
                            </td>
                            <td className="py-2.5 pr-3 font-mono text-xs">
                              {entry.data.entryMode === 'EXACT'
                                ? entry.data.snfValue
                                : `${entry.data.snfMin} – ${entry.data.snfMax}`}
                            </td>
                            <td className="py-2.5 pr-3 font-bold text-primary-dark dark:text-primary-light">
                              ₹{entry.data.ratePerLiter}
                            </td>
                            <td className="py-2.5 pr-3">
                              <Badge tone={entry.data.status === 'ACTIVE' ? 'success' : 'warning'}>
                                {entry.data.status}
                              </Badge>
                            </td>
                            <td className="py-2.5 text-right">
                              <div className="inline-flex items-center gap-1">
                                <button
                                  type="button"
                                  disabled={saving}
                                  onClick={() => openEditEntryModal(entry)}
                                  className="p-1.5 rounded-lg text-slate-600 dark:text-slate-300 hover:bg-slate-100 dark:hover:bg-slate-800 cursor-pointer"
                                  aria-label={mr ? 'दर नियम संपादित करा' : 'Edit rate entry'}
                                >
                                  <Pencil className="h-4 w-4" />
                                </button>
                                <button
                                  type="button"
                                  disabled={saving}
                                  onClick={() => setDeleteTarget(entry)}
                                  className="p-1.5 rounded-lg text-red-600 hover:bg-red-50 dark:hover:bg-red-950/40 cursor-pointer"
                                  aria-label={mr ? 'दर नियम काढा' : 'Remove entry'}
                                >
                                  <Trash2 className="h-4 w-4" />
                                </button>
                              </div>
                            </td>
                          </tr>
                        ))}
                      </tbody>
                    </table>
                  </div>
                )}
              </>
            )}
          </div>
        </div>
      )}

      <Modal
        open={chartModal}
        title={
          editingChart
            ? mr ? 'दरपत्रक संपादित करा' : 'Edit Rate Chart'
            : mr ? 'नवीन दरपत्रक तयार करा' : 'Create Rate Chart'
        }
        onClose={closeChartModal}
      >
        <form onSubmit={handleSaveChart} className="space-y-3">
          <div>
            <label className="block text-xs font-semibold mb-1">{mr ? 'दरपत्रकाचे नाव *' : 'Chart Name *'}</label>
            <input
              required
              value={chartForm.chartName}
              onChange={(e) => setChartForm({ ...chartForm, chartName: e.target.value })}
              className="ds-input"
            />
          </div>
          <div>
            <label className="block text-xs font-semibold mb-1">{mr ? 'दूध प्रकार *' : 'Milk Type *'}</label>
            <select
              disabled={Boolean(editingChart)}
              value={chartForm.milkType}
              onChange={(e) => setChartForm({ ...chartForm, milkType: e.target.value as 'COW' | 'BUFFALO' })}
              className="ds-input disabled:opacity-60"
            >
              <option value="COW">{copy.cowMilk} (COW)</option>
              <option value="BUFFALO">{copy.buffaloMilk} (BUFFALO)</option>
            </select>
            <p className="mt-1 text-[11px] text-muted">
              {editingChart
                ? mr
                  ? `गाय/म्हैस विभागणी अबाधित ठेवण्यासाठी आवृत्ती (${editingChart.data.milkType} v${editingChart.data.chartVersion}) लॉक केलेली आहे.`
                  : `Milk type is locked to preserve Cow/Buffalo separation (${editingChart.data.milkType} v${editingChart.data.chartVersion}).`
                : mr
                  ? `पुढील आवृत्ती क्रमांक: ${chartForm.milkType} v${previewNextVersion}`
                  : `Next collision-safe version: ${chartForm.milkType} v${previewNextVersion}`}
            </p>
          </div>
          <div className="grid grid-cols-2 gap-3">
            <div>
              <label className="block text-xs font-semibold mb-1">{mr ? 'लागू तारीख *' : 'Effective From *'}</label>
              <input
                required
                type="date"
                value={chartForm.effectiveFrom}
                onChange={(e) => setChartForm({ ...chartForm, effectiveFrom: e.target.value })}
                className="ds-input"
              />
            </div>
            <div>
              <label className="block text-xs font-semibold mb-1">{mr ? 'अंतिम तारीख (ऐच्छिक)' : 'Effective To (optional)'}</label>
              <input
                type="date"
                value={chartForm.effectiveTo}
                onChange={(e) => setChartForm({ ...chartForm, effectiveTo: e.target.value })}
                className="ds-input"
              />
            </div>
          </div>
          {editingChart && (
            <div>
              <label className="block text-xs font-semibold mb-1">{mr ? 'स्थिती' : 'Status'}</label>
              <select
                value={chartForm.status}
                onChange={(e) => setChartForm({ ...chartForm, status: e.target.value as 'ACTIVE' | 'INACTIVE' })}
                className="ds-input"
              >
                <option value="ACTIVE">{mr ? 'सक्रिय' : 'ACTIVE'}</option>
                <option value="INACTIVE">{mr ? 'निष्क्रिय' : 'INACTIVE'}</option>
              </select>
            </div>
          )}
          <div>
            <label className="block text-xs font-semibold mb-1">{mr ? 'टीप (ऐच्छिक)' : 'Remarks (optional)'}</label>
            <input
              value={chartForm.remarks}
              onChange={(e) => setChartForm({ ...chartForm, remarks: e.target.value })}
              className="ds-input"
            />
          </div>
          <div className="flex justify-end gap-2 pt-2">
            <button type="button" onClick={closeChartModal} className="ds-btn-secondary">{copy.cancel}</button>
            <button type="submit" disabled={saving} className="ds-btn-primary">
              {saving && <Loader2 className="h-4 w-4 animate-spin" />}
              <span>{copy.save}</span>
            </button>
          </div>
        </form>
      </Modal>

      <Modal
        open={entryModal}
        title={
          editingEntry
            ? mr ? 'FAT/SNF दर नियम संपादित करा' : 'Edit FAT/SNF Rate Entry'
            : mr ? 'नवीन FAT/SNF दर नियम जोडा' : 'Add FAT/SNF Rate Entry'
        }
        onClose={closeEntryModal}
      >
        <form onSubmit={handleSaveEntry} className="space-y-3">
          <div>
            <label className="block text-xs font-semibold mb-1">{mr ? 'नियम प्रकार' : 'Entry Mode'}</label>
            <select
              value={entryForm.entryMode}
              onChange={(e) => setEntryForm({ ...entryForm, entryMode: e.target.value as 'EXACT' | 'RANGE' })}
              className="ds-input"
            >
              <option value="RANGE">{mr ? 'रेंज (किमान–कमाल)' : 'RANGE (Min–Max)'}</option>
              <option value="EXACT">{mr ? 'अचूक (EXACT)' : 'EXACT'}</option>
            </select>
          </div>
          {entryForm.entryMode === 'EXACT' ? (
            <div className="grid grid-cols-2 gap-3">
              <div>
                <label className="block text-xs font-semibold mb-1">FAT *</label>
                <input required type="number" step="0.1" min="0.1" value={entryForm.fatValue} onChange={(e) => setEntryForm({ ...entryForm, fatValue: e.target.value })} className="ds-input" />
              </div>
              <div>
                <label className="block text-xs font-semibold mb-1">SNF *</label>
                <input required type="number" step="0.1" min="0.1" value={entryForm.snfValue} onChange={(e) => setEntryForm({ ...entryForm, snfValue: e.target.value })} className="ds-input" />
              </div>
            </div>
          ) : (
            <div className="grid grid-cols-2 gap-3">
              <div>
                <label className="block text-xs font-semibold mb-1">FAT Min *</label>
                <input required type="number" step="0.1" min="0.1" value={entryForm.fatMin} onChange={(e) => setEntryForm({ ...entryForm, fatMin: e.target.value })} className="ds-input" />
              </div>
              <div>
                <label className="block text-xs font-semibold mb-1">FAT Max *</label>
                <input required type="number" step="0.1" min="0.1" value={entryForm.fatMax} onChange={(e) => setEntryForm({ ...entryForm, fatMax: e.target.value })} className="ds-input" />
              </div>
              <div>
                <label className="block text-xs font-semibold mb-1">SNF Min *</label>
                <input required type="number" step="0.1" min="0.1" value={entryForm.snfMin} onChange={(e) => setEntryForm({ ...entryForm, snfMin: e.target.value })} className="ds-input" />
              </div>
              <div>
                <label className="block text-xs font-semibold mb-1">SNF Max *</label>
                <input required type="number" step="0.1" min="0.1" value={entryForm.snfMax} onChange={(e) => setEntryForm({ ...entryForm, snfMax: e.target.value })} className="ds-input" />
              </div>
            </div>
          )}
          <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
            <div>
              <label className="block text-xs font-semibold mb-1">{mr ? 'दर प्रति लिटर (₹) *' : 'Rate per Liter (₹) *'}</label>
              <input required type="number" step="0.01" min="0.01" value={entryForm.ratePerLiter} onChange={(e) => setEntryForm({ ...entryForm, ratePerLiter: e.target.value })} className="ds-input" />
            </div>
            {editingEntry && (
              <div>
                <label className="block text-xs font-semibold mb-1">{mr ? 'स्थिती' : 'Status'}</label>
                <select
                  value={entryForm.status}
                  onChange={(e) => setEntryForm({ ...entryForm, status: e.target.value as 'ACTIVE' | 'INACTIVE' })}
                  className="ds-input"
                >
                  <option value="ACTIVE">{mr ? 'सक्रिय' : 'ACTIVE'}</option>
                  <option value="INACTIVE">{mr ? 'निष्क्रिय' : 'INACTIVE'}</option>
                </select>
              </div>
            )}
          </div>
          {editingEntry && (
            <div>
              <label className="block text-xs font-semibold mb-1">{mr ? 'टीप (ऐच्छिक)' : 'Remarks (optional)'}</label>
              <input value={entryForm.remarks} onChange={(e) => setEntryForm({ ...entryForm, remarks: e.target.value })} className="ds-input" />
            </div>
          )}
          <div className="flex justify-end gap-2 pt-2">
            <button type="button" onClick={closeEntryModal} className="ds-btn-secondary">{copy.cancel}</button>
            <button type="submit" disabled={saving} className="ds-btn-primary">
              {saving && <Loader2 className="h-4 w-4 animate-spin" />}
              <span>{copy.save}</span>
            </button>
          </div>
        </form>
      </Modal>

      <Modal open={adjustModal} title={mr ? 'एकत्रित दर बदल (सुरक्षित)' : 'Bulk Adjust Rates (Atomic)'} onClose={() => setAdjustModal(false)}>
        <form onSubmit={handleBulkAdjust} className="space-y-3">
          <div className="space-y-1.5">
            <label className="block text-xs font-semibold">{mr ? 'एकत्रित बदलण्यासाठी दरपत्रके निवडा' : 'Select Rate Charts to Adjust Together'}</label>
            <div className="max-h-40 overflow-y-auto border border-slate-200 dark:border-slate-700 rounded-lg divide-y divide-slate-100 dark:divide-slate-800">
              {charts.map((c) => {
                const checked = adjustChartUuids.includes(c.meta.syncUuid);
                return (
                  <label key={c.meta.syncUuid} className="flex items-center gap-2 px-3 py-2 text-xs cursor-pointer hover:bg-slate-50 dark:hover:bg-slate-800/60">
                    <input
                      type="checkbox"
                      checked={checked}
                      onChange={() => toggleAdjustChart(c.meta.syncUuid)}
                      className="rounded border-slate-300"
                    />
                    <span className="font-semibold truncate flex-1">{c.data.chartName}</span>
                    <span className="text-muted">{c.data.milkType} v{c.data.chartVersion}</span>
                  </label>
                );
              })}
            </div>
            <p className="text-[11px] text-muted">
              {mr
                ? 'सर्व निवडलेली दरपत्रके एकाच व्यवहारात अद्ययावत होतात — कोणतीही त्रुटी असल्यास काहीही बदलणार नाही.'
                : 'All selected charts update in one atomic transaction — if any entry is invalid or modified elsewhere, no charts are changed.'}
            </p>
          </div>
          <select value={adjustForm.mode} onChange={(e) => setAdjustForm({ ...adjustForm, mode: e.target.value as 'FLAT' | 'PERCENT' })} className="ds-input">
            <option value="FLAT">{mr ? 'रुपये प्रति लिटर (उदा. +1.50 किंवा -1.00)' : 'Flat ₹ per liter (e.g. +1.50 or -1.00)'}</option>
            <option value="PERCENT">{mr ? 'टक्केवारी % (उदा. +5 किंवा -2)' : 'Percentage % (e.g. +5 or -2)'}</option>
          </select>
          <input required type="number" step="0.01" placeholder={mr ? 'बदल मूल्य' : 'Delta value'} value={adjustForm.delta} onChange={(e) => setAdjustForm({ ...adjustForm, delta: e.target.value })} className="ds-input" />
          <div className="flex justify-end gap-2 pt-2">
            <button type="button" onClick={() => setAdjustModal(false)} className="ds-btn-secondary">{copy.cancel}</button>
            <button type="submit" disabled={saving} className="ds-btn-primary">
              {saving && <Loader2 className="h-4 w-4 animate-spin" />}
              <span>{mr ? 'बदल लागू करा' : 'Apply Adjustment'}</span>
            </button>
          </div>
        </form>
      </Modal>

      <ConfirmDialog
        open={Boolean(deleteTarget)}
        title={mr ? 'दर नियम काढायचा का?' : 'Remove Rate Rule?'}
        message={
          deleteTarget
            ? mr
              ? `हा दर नियम (₹${deleteTarget.data.ratePerLiter}/L) निष्क्रिय होऊन ऑडिट इतिहासात जतन राहील.`
              : `This rate rule (₹${deleteTarget.data.ratePerLiter}/L) will be soft-deleted and preserved in audit history.`
            : ''
        }
        confirmLabel={copy.delete}
        cancelLabel={copy.cancel}
        danger
        onCancel={() => setDeleteTarget(null)}
        onConfirm={handleConfirmDeleteEntry}
      />
    </div>
  );
}

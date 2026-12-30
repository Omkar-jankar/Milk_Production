import type { RateChart, RateEntry, SyncedItem } from '../types';
import { computeMilkAmountPaise, fromPaise, toPaise } from './billEngine.ts';

export interface ResolvedRate {
  rateChartId: number;
  rateEntryId: number;
  chartName: string;
  ratePerLiter: number;
  totalAmount: number;
}

const EPSILON = 0.0001;

/**
 * Strict milk rate resolver matching DairySphere Android business logic:
 * - Only ACTIVE, non-deleted rate charts for the same milkType whose effective window covers collectionDate.
 * - Prefers EXACT match, then RANGE match, choosing highest chartVersion / effectiveFrom.
 * - Returns null when NO matching rate exists (collection MUST be blocked).
 */
export function resolveMilkRate(
  charts: SyncedItem<RateChart>[],
  entries: SyncedItem<RateEntry>[],
  params: {
    collectionDate: string;
    milkType: 'COW' | 'BUFFALO';
    liters: number;
    fat: number;
    snf: number;
  }
): ResolvedRate | null {
  const { collectionDate, milkType, liters, fat, snf } = params;
  if (!collectionDate || liters <= 0 || fat <= 0 || snf <= 0) return null;

  const eligibleCharts = charts
    .filter((c) => !c.meta.deleted && !c.data.isDeleted)
    .map((c) => c.data)
    .filter((c) => {
      if (c.status !== 'ACTIVE' || c.milkType !== milkType) return false;
      if (c.effectiveFrom > collectionDate) return false;
      if (c.effectiveTo && c.effectiveTo < collectionDate) return false;
      return true;
    })
    .sort((a, b) => {
      if (b.effectiveFrom !== a.effectiveFrom) return b.effectiveFrom.localeCompare(a.effectiveFrom);
      return (b.chartVersion || 1) - (a.chartVersion || 1);
    });

  if (eligibleCharts.length === 0) return null;

  const activeEntries = entries
    .filter((e) => !e.meta.deleted)
    .map((e) => e.data)
    .filter((e) => e.status === 'ACTIVE' && e.milkType === milkType);

  for (const chart of eligibleCharts) {
    const chartEntries = activeEntries.filter(
      (e) =>
        (e.rateChartSyncUuid && chart.syncUuid && e.rateChartSyncUuid === chart.syncUuid) ||
        e.rateChartId === chart.rateChartId
    );
    const exactMatch = chartEntries.find(
      (e) =>
        e.entryMode === 'EXACT' &&
        e.fatValue != null &&
        e.snfValue != null &&
        Math.abs(e.fatValue - fat) < EPSILON &&
        Math.abs(e.snfValue - snf) < EPSILON
    );
    if (exactMatch) {
      const ratePaise = toPaise(exactMatch.ratePerLiter);
      if (ratePaise > 0) {
        return {
          rateChartId: chart.rateChartId,
          rateEntryId: exactMatch.rateEntryId,
          chartName: chart.chartName,
          ratePerLiter: fromPaise(ratePaise),
          totalAmount: fromPaise(computeMilkAmountPaise(liters, exactMatch.ratePerLiter)),
        };
      }
    }

    const rangeMatch = chartEntries.find(
      (e) =>
        e.entryMode === 'RANGE' &&
        e.fatMin != null &&
        e.fatMax != null &&
        e.snfMin != null &&
        e.snfMax != null &&
        fat + EPSILON >= e.fatMin &&
        fat - EPSILON <= e.fatMax &&
        snf + EPSILON >= e.snfMin &&
        snf - EPSILON <= e.snfMax
    );
    if (rangeMatch) {
      const ratePaise = toPaise(rangeMatch.ratePerLiter);
      if (ratePaise > 0) {
        return {
          rateChartId: chart.rateChartId,
          rateEntryId: rangeMatch.rateEntryId,
          chartName: chart.chartName,
          ratePerLiter: fromPaise(ratePaise),
          totalAmount: fromPaise(computeMilkAmountPaise(liters, rangeMatch.ratePerLiter)),
        };
      }
    }
  }

  return null;
}

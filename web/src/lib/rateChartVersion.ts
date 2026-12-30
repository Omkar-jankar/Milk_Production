import type { RateChart, SyncedItem } from '../types';

export type RateChartMilkType = 'COW' | 'BUFFALO';

function normalizeMilkType(raw: string | null | undefined): string {
  return String(raw ?? '').trim().toUpperCase();
}

/**
 * Computes the next collision-safe chartVersion for the given milkType.
 *
 * Matches Android RateRepositoryImpl: `maxVersionForMilkType + 1`.
 * Crucially considers ALL known charts for that milkType — active, inactive,
 * and soft-deleted — because Android's TenantRecordApplier falls back to
 * `syncDao.getRateChartByVersion(milkType, chartVersion)` when syncing new charts.
 */
export function computeNextChartVersion(
  charts: ReadonlyArray<SyncedItem<RateChart>>,
  milkType: RateChartMilkType
): number {
  const target = normalizeMilkType(milkType);
  let maxVersion = 0;
  for (const item of charts) {
    if (normalizeMilkType(item.data.milkType) !== target) continue;
    const raw = Number(item.data.chartVersion);
    if (Number.isFinite(raw) && raw > 0) {
      const floored = Math.floor(raw);
      if (floored > maxVersion) {
        maxVersion = floored;
      }
    }
  }
  return maxVersion + 1;
}

/**
 * Returns true if any chart (active, inactive, or soft-deleted) for the same
 * milkType already occupies the given chartVersion.
 */
export function hasChartVersionCollision(
  charts: ReadonlyArray<SyncedItem<RateChart>>,
  milkType: RateChartMilkType,
  candidateVersion: number
): boolean {
  const target = normalizeMilkType(milkType);
  const version = Math.floor(candidateVersion);
  return charts.some(
    (item) =>
      normalizeMilkType(item.data.milkType) === target &&
      Math.floor(Number(item.data.chartVersion)) === version
  );
}

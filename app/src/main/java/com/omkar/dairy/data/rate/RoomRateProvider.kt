package com.omkar.dairy.data.rate

import com.omkar.dairy.data.entity.RateChartEntity
import com.omkar.dairy.data.entity.RateEntryEntity
import com.omkar.dairy.data.local.OmkarDairyDatabase
import com.omkar.dairy.domain.model.MilkType
import com.omkar.dairy.domain.model.RateChart
import com.omkar.dairy.domain.model.RateChartStatus
import com.omkar.dairy.domain.model.RateEntry
import com.omkar.dairy.domain.model.RateEntryMode
import com.omkar.dairy.domain.model.RateEntryStatus
import com.omkar.dairy.domain.rate.RateLookupRequest
import com.omkar.dairy.domain.rate.RateLookupResult
import com.omkar.dairy.domain.rate.RatePendingReason
import com.omkar.dairy.domain.rate.RateProvider
import com.omkar.dairy.domain.usecase.RateValidation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.math.BigDecimal

internal fun RateChartEntity.toDomain() = RateChart(
    rateChartId = rateChartId,
    chartName = chartName,
    milkType = MilkType.fromCode(milkType),
    effectiveFrom = effectiveFrom,
    effectiveTo = effectiveTo,
    chartVersion = chartVersion,
    status = RateChartStatus.fromCode(status),
    isLockedUsed = isLockedUsed,
    parentChartId = parentChartId,
    remarks = remarks,
    createdBy = createdBy,
    updatedBy = updatedBy,
    createdAt = createdAt,
    updatedAt = updatedAt
)

internal fun RateEntryEntity.toDomain() = RateEntry(
    rateEntryId = rateEntryId,
    rateChartId = rateChartId,
    milkType = MilkType.fromCode(milkType),
    entryMode = RateEntryMode.fromCode(entryMode),
    fatValue = fatValue?.let { runCatching { BigDecimal(it) }.getOrNull() },
    snfValue = snfValue?.let { runCatching { BigDecimal(it) }.getOrNull() },
    fatMin = fatMin?.let { runCatching { BigDecimal(it) }.getOrNull() },
    fatMax = fatMax?.let { runCatching { BigDecimal(it) }.getOrNull() },
    snfMin = snfMin?.let { runCatching { BigDecimal(it) }.getOrNull() },
    snfMax = snfMax?.let { runCatching { BigDecimal(it) }.getOrNull() },
    ratePerLiter = BigDecimal(ratePerLiter),
    effectiveFrom = effectiveFrom,
    remarks = remarks,
    status = RateEntryStatus.fromCode(status),
    createdBy = createdBy,
    updatedBy = updatedBy,
    createdAt = createdAt,
    updatedAt = updatedAt
)

/**
 * Offline Room-backed implementation of [RateProvider] connecting Phase 4 Rate Charts
 * directly into Phase 3 Milk Collection rate resolution.
 */
class RoomRateProvider(
    private val database: OmkarDairyDatabase
) : RateProvider {

    private val rateChartDao = database.rateChartDao()
    private val rateEntryDao = database.rateEntryDao()

    override suspend fun lookupRate(request: RateLookupRequest): RateLookupResult =
        withContext(Dispatchers.IO) {
            if (request.milkType != MilkType.COW && request.milkType != MilkType.BUFFALO) {
                return@withContext RateLookupResult.Pending(RatePendingReason.NO_ACTIVE_CHART_FOR_DATE)
            }
            val activeCharts = rateChartDao.getActiveChartsForDate(
                milkType = request.milkType.name,
                collectionDate = request.collectionDate.trim()
            ).map { it.toDomain() }

            if (activeCharts.isEmpty()) {
                return@withContext RateLookupResult.Pending(RatePendingReason.NO_ACTIVE_CHART_FOR_DATE)
            }

            val entriesByChartId = activeCharts.associate { chart ->
                chart.rateChartId to rateEntryDao.getActiveEntriesByChartId(chart.rateChartId).map { it.toDomain() }
            }

            RateValidation.resolveRate(
                milkType = request.milkType,
                collectionDate = request.collectionDate.trim(),
                fat = request.fat,
                snf = request.snf,
                activeChartsForDate = activeCharts,
                entriesByChartId = entriesByChartId
            )
        }
}

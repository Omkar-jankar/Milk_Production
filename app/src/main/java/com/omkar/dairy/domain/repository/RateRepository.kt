package com.omkar.dairy.domain.repository

import com.omkar.dairy.domain.model.MilkCollection
import com.omkar.dairy.domain.model.MilkType
import com.omkar.dairy.domain.model.PendingCollectionEvaluation
import com.omkar.dairy.domain.model.RateAdjustmentDirection
import com.omkar.dairy.domain.model.RateAdjustmentType
import com.omkar.dairy.domain.model.RateAuditLog
import com.omkar.dairy.domain.model.RateChart
import com.omkar.dairy.domain.model.RateChartSummary
import com.omkar.dairy.domain.model.RateEntry
import com.omkar.dairy.domain.model.RateEntryMode
import com.omkar.dairy.domain.model.RateEntryStatus
import com.omkar.dairy.domain.model.RateResult
import com.omkar.dairy.domain.model.RecalculationPreviewItem
import com.omkar.dairy.domain.rate.RateLookupResult
import kotlinx.coroutines.flow.Flow
import java.math.BigDecimal

interface RateRepository {
    fun observeChartSummaries(): Flow<List<RateChartSummary>>
    fun observeChartSummariesByMilkType(milkType: MilkType): Flow<List<RateChartSummary>>
    fun observeChartById(rateChartId: Long): Flow<RateChart?>
    fun observeEntriesForChart(rateChartId: Long): Flow<List<RateEntry>>
    fun observeRecentAudits(milkType: MilkType? = null, limit: Int = 100): Flow<List<RateAuditLog>>
    fun observeAuditsForChart(rateChartId: Long, limit: Int = 100): Flow<List<RateAuditLog>>
    fun observePendingCollectionsCount(): Flow<Int>
    fun observePendingEvaluations(): Flow<List<PendingCollectionEvaluation>>

    suspend fun getChartById(rateChartId: Long): RateChart?
    suspend fun getEntryById(rateEntryId: Long): RateEntry?

    suspend fun createRateChart(
        chartName: String,
        milkType: MilkType,
        effectiveFrom: String,
        effectiveTo: String?,
        remarks: String?
    ): RateResult<RateChart>

    suspend fun updateDraftChartDetails(
        rateChartId: Long,
        chartName: String,
        effectiveFrom: String,
        effectiveTo: String?,
        remarks: String?
    ): RateResult<RateChart>

    suspend fun createNewChartVersion(
        sourceChartId: Long,
        newEffectiveFrom: String,
        newChartName: String?,
        remarks: String?
    ): RateResult<RateChart>

    suspend fun activateRateChart(rateChartId: Long): RateResult<RateChart>
    suspend fun deactivateRateChart(rateChartId: Long): RateResult<RateChart>

    suspend fun addRateEntry(
        rateChartId: Long,
        entryMode: RateEntryMode,
        fatRaw: String,
        snfRaw: String,
        fatMinRaw: String,
        fatMaxRaw: String,
        snfMinRaw: String,
        snfMaxRaw: String,
        rateRaw: String,
        effectiveFrom: String,
        remarks: String?,
        status: RateEntryStatus
    ): RateResult<RateEntry>

    suspend fun updateRateEntry(
        rateEntryId: Long,
        entryMode: RateEntryMode,
        fatRaw: String,
        snfRaw: String,
        fatMinRaw: String,
        fatMaxRaw: String,
        snfMinRaw: String,
        snfMaxRaw: String,
        rateRaw: String,
        effectiveFrom: String,
        remarks: String?,
        status: RateEntryStatus
    ): RateResult<RateEntry>

    suspend fun upsertMatrixCell(
        rateChartId: Long,
        fat: BigDecimal,
        snf: BigDecimal,
        ratePerLiter: BigDecimal
    ): RateResult<RateEntry>

    suspend fun generateRateMatrix(
        rateChartId: Long,
        fatStart: BigDecimal,
        fatEnd: BigDecimal,
        snfStart: BigDecimal,
        snfEnd: BigDecimal,
        baseRate: BigDecimal,
        fatStepInc: BigDecimal,
        snfStepInc: BigDecimal
    ): RateResult<Int>

    suspend fun previewLookup(
        milkType: MilkType,
        collectionDate: String,
        fat: Double,
        snf: Double
    ): RateLookupResult

    suspend fun buildRecalculationPreview(
        collectionIds: List<Long>
    ): RateResult<List<RecalculationPreviewItem>>

    suspend fun recalculatePendingCollections(
        collectionIds: List<Long>
    ): RateResult<List<MilkCollection>>

    suspend fun softDeleteUnusedChart(
        rateChartId: Long,
        reason: String
    ): RateResult<Unit>

    suspend fun adjustRateChartRates(
        sourceChartId: Long,
        direction: RateAdjustmentDirection,
        adjustmentType: RateAdjustmentType,
        adjustmentValue: BigDecimal,
        effectiveFrom: String,
        newChartName: String? = null,
        remarks: String? = null,
        activateImmediately: Boolean = true
    ): RateResult<RateChart>
}

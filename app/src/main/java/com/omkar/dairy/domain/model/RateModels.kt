package com.omkar.dairy.domain.model

import com.omkar.dairy.domain.rate.RateLookupResult
import java.math.BigDecimal

enum class RateChartStatus {
    DRAFT,
    ACTIVE,
    INACTIVE,
    ARCHIVED;

    companion object {
        fun fromCode(code: String?): RateChartStatus {
            return entries.firstOrNull { it.name == code } ?: DRAFT
        }
    }
}

enum class RateEntryMode {
    EXACT,
    SLAB;

    companion object {
        fun fromCode(code: String?): RateEntryMode {
            return entries.firstOrNull { it.name == code } ?: EXACT
        }
    }
}

enum class RateEntryStatus {
    ACTIVE,
    INACTIVE;

    companion object {
        fun fromCode(code: String?): RateEntryStatus {
            return entries.firstOrNull { it.name == code } ?: ACTIVE
        }
    }
}

data class RateChart(
    val rateChartId: Long,
    val chartName: String,
    val milkType: MilkType, // COW or BUFFALO
    val effectiveFrom: String,
    val effectiveTo: String?,
    val chartVersion: Int,
    val status: RateChartStatus,
    val isLockedUsed: Boolean,
    val parentChartId: Long?,
    val remarks: String?,
    val createdBy: String,
    val updatedBy: String,
    val createdAt: Long,
    val updatedAt: Long
) {
    val canEditEntriesInPlace: Boolean
        get() = !isLockedUsed && status != RateChartStatus.ARCHIVED && status != RateChartStatus.ACTIVE
}

data class RateEntry(
    val rateEntryId: Long,
    val rateChartId: Long,
    val milkType: MilkType, // COW or BUFFALO
    val entryMode: RateEntryMode,
    val fatValue: BigDecimal?,
    val snfValue: BigDecimal?,
    val fatMin: BigDecimal?,
    val fatMax: BigDecimal?,
    val snfMin: BigDecimal?,
    val snfMax: BigDecimal?,
    val ratePerLiter: BigDecimal,
    val effectiveFrom: String,
    val remarks: String?,
    val status: RateEntryStatus,
    val createdBy: String,
    val updatedBy: String,
    val createdAt: Long,
    val updatedAt: Long
)

data class RateChartSummary(
    val chart: RateChart,
    val totalEntries: Int,
    val activeEntries: Int
)

data class RateAuditLog(
    val auditId: Long,
    val rateChartId: Long?,
    val rateEntryId: Long?,
    val collectionId: Long?,
    val milkType: MilkType?,
    val action: String,
    val actorName: String,
    val oldValue: String?,
    val newValue: String?,
    val remarks: String?,
    val createdAt: Long
)

data class PendingCollectionEvaluation(
    val collection: MilkCollection,
    val liveLookup: RateLookupResult,
    val previewTotalAmount: BigDecimal?
) {
    val isRecalculable: Boolean
        get() = liveLookup is RateLookupResult.Calculated
}

data class RecalculationPreviewItem(
    val collection: MilkCollection,
    val calculatedRate: RateLookupResult.Calculated,
    val newTotalAmount: BigDecimal
)

enum class RateError {
    CHART_NAME_REQUIRED,
    INVALID_MILK_TYPE,
    INVALID_EFFECTIVE_FROM,
    INVALID_EFFECTIVE_TO,
    EFFECTIVE_TO_BEFORE_FROM,
    OVERLAPPING_ACTIVE_CHART,
    CHART_NOT_FOUND,
    CHART_LOCKED_REQUIRES_NEW_VERSION,
    CHART_HAS_NO_ACTIVE_ENTRIES,
    CHART_HAS_AMBIGUOUS_ENTRIES,
    ENTRY_NOT_FOUND,
    INVALID_FAT,
    NEGATIVE_FAT,
    INVALID_FAT_RANGE,
    INVALID_SNF,
    NEGATIVE_SNF,
    INVALID_SNF_RANGE,
    INVALID_RATE,
    NEGATIVE_OR_ZERO_RATE,
    DUPLICATE_RATE_ENTRY,
    OVERLAPPING_RATE_RANGE,
    NOTHING_SELECTED_FOR_RECALCULATION,
    AMBIGUOUS_RATE_FOR_PENDING,
    CANNOT_DELETE_USED_OR_ACTIVE_CHART,
    REASON_REQUIRED,
    UNAUTHORIZED_ACCESS,
    SESSION_EXPIRED,
    DATABASE_ERROR
}

enum class RateAdjustmentType {
    FIXED_AMOUNT,
    PERCENTAGE
}

enum class RateAdjustmentDirection {
    INCREASE,
    DECREASE
}

sealed interface RateResult<out T> {
    data class Success<T>(val data: T) : RateResult<T>
    data class Failure(val error: RateError) : RateResult<Nothing>
}

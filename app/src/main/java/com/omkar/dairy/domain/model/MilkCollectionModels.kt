package com.omkar.dairy.domain.model

import com.omkar.dairy.domain.rate.RatePendingReason
import java.math.BigDecimal

enum class CollectionSession {
    MORNING,
    EVENING;

    companion object {
        fun fromCode(code: String?): CollectionSession {
            return entries.firstOrNull { it.name == code } ?: MORNING
        }
    }
}

enum class RateStatus {
    PENDING,
    CALCULATED;

    companion object {
        fun fromCode(code: String?): RateStatus {
            return entries.firstOrNull { it.name == code } ?: PENDING
        }
    }
}

enum class CollectionSessionFilter {
    ALL,
    MORNING,
    EVENING
}

enum class CollectionMilkTypeFilter {
    ALL,
    COW,
    BUFFALO
}

enum class CollectionRateStatusFilter {
    ALL,
    PENDING,
    CALCULATED
}

data class MilkCollection(
    val collectionId: Long,
    val customerId: Long,
    val customerCodeSnapshot: String,
    val customerNameSnapshot: String,
    val mobileNumberSnapshot: String,
    val collectionDate: String, // ISO yyyy-MM-dd
    val session: CollectionSession,
    val milkType: MilkType, // COW or BUFFALO
    val liters: Double,
    val fat: Double,
    val snf: Double,
    val ratePerLiter: BigDecimal?,
    val totalAmount: BigDecimal?,
    val rateStatus: RateStatus,
    val rateSourceId: String?,
    val calculationVersion: String?,
    val pendingReason: RatePendingReason? = null,
    val createdAt: Long,
    val modifiedAt: Long,
    val isDeleted: Boolean = false,
    val isReversed: Boolean = false,
    val reversedReason: String? = null,
    val reversedAt: Long? = null,
    val correctedFromId: Long? = null
)

data class CollectionSummary(
    val totalEntries: Int = 0,
    val totalLiters: Double = 0.0,
    val cowLiters: Double = 0.0,
    val cowEntries: Int = 0,
    val buffaloLiters: Double = 0.0,
    val buffaloEntries: Int = 0,
    val morningLiters: Double = 0.0,
    val morningEntries: Int = 0,
    val eveningLiters: Double = 0.0,
    val eveningEntries: Int = 0,
    val calculatedCount: Int = 0,
    val pendingRateCount: Int = 0,
    val confirmedTotalAmount: BigDecimal = BigDecimal.ZERO.setScale(2)
)

data class CollectionFilterQuery(
    val startDate: String = "",
    val endDate: String = "",
    val sessionFilter: CollectionSessionFilter = CollectionSessionFilter.ALL,
    val milkTypeFilter: CollectionMilkTypeFilter = CollectionMilkTypeFilter.ALL,
    val rateStatusFilter: CollectionRateStatusFilter = CollectionRateStatusFilter.ALL,
    val customerIdFilter: Long = 0L,
    val searchQuery: String = "",
    val limit: Int = 30
)

data class CollectionValidationConfig(
    val allowFutureCollectionDate: Boolean = false,
    val minFatLimit: Double? = null,
    val maxFatLimit: Double? = null,
    val minSnfLimit: Double? = null,
    val maxSnfLimit: Double? = null
)

enum class CollectionError {
    CUSTOMER_REQUIRED,
    CUSTOMER_INACTIVE,
    INVALID_DATE,
    FUTURE_DATE_NOT_ALLOWED,
    MILK_TYPE_NOT_ALLOWED,
    INVALID_LITERS,
    INVALID_FAT,
    FAT_OUT_OF_RANGE,
    INVALID_SNF,
    SNF_OUT_OF_RANGE,
    RATE_NOT_AVAILABLE,
    DUPLICATE_ENTRY,
    RECORD_NOT_FOUND,
    CANNOT_DELETE_CONFIRMED_COLLECTION,
    ALREADY_REVERSED,
    REASON_REQUIRED,
    UNAUTHORIZED_ACCESS,
    DATABASE_ERROR
}

sealed interface CollectionResult<out T> {
    data class Success<T>(val data: T) : CollectionResult<T>
    data class Failure(val error: CollectionError) : CollectionResult<Nothing>
}

enum class AttendanceFilter {
    ALL,
    PRESENT,
    ABSENT,
    MORNING_ABSENT,
    EVENING_ABSENT,
    COW,
    BUFFALO
}

data class CustomerAttendanceRow(
    val customerId: Long,
    val customerCode: String,
    val customerName: String,
    val mobileNumber: String,
    val milkType: MilkType,
    val dateIso: String,
    val morningPresent: Boolean,
    val morningLiters: Double,
    val eveningPresent: Boolean,
    val eveningLiters: Double
) {
    val isPresent: Boolean get() = morningPresent || eveningPresent
    val totalLiters: Double get() = morningLiters + eveningLiters
}

data class CustomerAttendanceSummary(
    val dateIso: String,
    val totalActiveCustomers: Int = 0,
    val presentCustomers: Int = 0,
    val absentCustomers: Int = 0,
    val morningPresentCount: Int = 0,
    val morningAbsentCount: Int = 0,
    val eveningPresentCount: Int = 0,
    val eveningAbsentCount: Int = 0,
    val cowActiveCount: Int = 0,
    val cowPresentCount: Int = 0,
    val cowAbsentCount: Int = 0,
    val cowLiters: Double = 0.0,
    val buffaloActiveCount: Int = 0,
    val buffaloPresentCount: Int = 0,
    val buffaloAbsentCount: Int = 0,
    val buffaloLiters: Double = 0.0,
    val rows: List<CustomerAttendanceRow> = emptyList()
)

data class AttendanceDateReportRow(
    val dateIso: String,
    val totalActiveCustomers: Int,
    val presentCount: Int,
    val absentCount: Int,
    val morningPresentCount: Int,
    val eveningPresentCount: Int,
    val cowLiters: Double,
    val buffaloLiters: Double
)

data class AttendanceReportData(
    val startDate: String,
    val endDate: String,
    val dailyRows: List<AttendanceDateReportRow> = emptyList(),
    val totalDays: Int = 0,
    val totalPresentInstances: Int = 0,
    val totalAbsentInstances: Int = 0
)

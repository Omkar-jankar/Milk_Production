package com.omkar.dairy.domain.model

import java.math.BigDecimal

enum class ReceiptType {
    MILK_COLLECTION,
    PAYMENT,
    ADVANCE,
    CUSTOMER_LEDGER_STATEMENT,
    MONTHLY_STATEMENT,
    ANIMAL_FEED_SALE,
    ANIMAL_FEED_PAYMENT;

    companion object {
        fun fromCode(code: String?): ReceiptType {
            return entries.firstOrNull { it.name == code } ?: MILK_COLLECTION
        }
    }
}

enum class ReceiptStatus {
    GENERATED,
    SAVED,
    SHARED,
    REGENERATED;

    companion object {
        fun fromCode(code: String?): ReceiptStatus {
            return entries.firstOrNull { it.name == code } ?: GENERATED
        }
    }
}

enum class ShareChannel {
    WHATSAPP,
    SMS,
    CHOOSER
}

data class ReceiptRecord(
    val receiptId: Long,
    val receiptNumber: String,
    val receiptType: ReceiptType,
    val customerId: Long,
    val customerCode: String = "",
    val customerName: String = "",
    val customerMobile: String = "",
    val sourceTransactionId: Long?,
    val periodStartDate: String?,
    val periodEndDate: String?,
    val amount: BigDecimal?,
    val rateStatusSnapshot: RateStatus?,
    val generatedAt: Long,
    val fileName: String,
    val fileUri: String?,
    val status: ReceiptStatus
)

data class MonthlyCustomerStatementData(
    val dairyProfile: DairyProfile?,
    val customer: Customer,
    val month: Int,
    val year: Int,
    val startDate: String,
    val endDate: String,
    val morningCowCount: Int,
    val morningCowLiters: Double,
    val morningCowConfirmedAmount: BigDecimal,
    val eveningCowCount: Int,
    val eveningCowLiters: Double,
    val eveningCowConfirmedAmount: BigDecimal,
    val morningBuffaloCount: Int,
    val morningBuffaloLiters: Double,
    val morningBuffaloConfirmedAmount: BigDecimal,
    val eveningBuffaloCount: Int,
    val eveningBuffaloLiters: Double,
    val eveningBuffaloConfirmedAmount: BigDecimal,
    val totalCowLiters: Double,
    val totalBuffaloLiters: Double,
    val totalMilkLiters: Double,
    val totalConfirmedMilkAmount: BigDecimal,
    val pendingRateCount: Int,
    val pendingRateLiters: Double,
    val pendingRateAmount: BigDecimal,
    val totalPaymentsInMonth: BigDecimal,
    val totalAdvanceGivenInMonth: BigDecimal,
    val totalAdvanceAdjustedInMonth: BigDecimal,
    val totalAdvanceReturnedInMonth: BigDecimal,
    val openingPayableBalance: BigDecimal,
    val closingOutstandingPayable: BigDecimal,
    val remainingAdvanceBalance: BigDecimal,
    val collections: List<MilkCollection>,
    val transactions: List<LedgerTransactionWithBalance>,
    val generatedAtMillis: Long
)

enum class TenDayCycle {
    CYCLE_1_TO_10,
    CYCLE_11_TO_20,
    CYCLE_21_TO_END,
    FULL_MONTH
}

data class TenDaySessionMetrics(
    val liters: Double,
    val avgFat: Double,
    val avgSnf: Double,
    val ratePerLiter: BigDecimal?,
    val amount: BigDecimal,
    val hasPendingRate: Boolean
)

data class TenDayDailyMilkRow(
    val dateIso: String,
    val dayLabel: String,
    val milkType: MilkType,
    val morning: TenDaySessionMetrics?,
    val evening: TenDaySessionMetrics?
)

data class TenDayTotals(
    val morningLiters: Double,
    val morningAvgFat: Double,
    val morningAvgSnf: Double,
    val morningAvgRate: BigDecimal?,
    val morningAmount: BigDecimal,
    val eveningLiters: Double,
    val eveningAvgFat: Double,
    val eveningAvgSnf: Double,
    val eveningAvgRate: BigDecimal?,
    val eveningAmount: BigDecimal,
    val combinedLiters: Double,
    val combinedAvgFat: Double,
    val combinedAvgSnf: Double,
    val combinedAvgRate: BigDecimal?,
    val combinedAmount: BigDecimal,
    val entriesCount: Int = 0
)

enum class TenDayDeductionKind {
    PAYMENTS_OTHER,
    FEED,
    ADVANCE
}

data class TenDayDeductionRow(
    val kind: TenDayDeductionKind,
    val previousBalance: BigDecimal,
    val deducted: BigDecimal,
    val remainingBalance: BigDecimal,
    val currentAdditions: BigDecimal
)

data class TenDayBillRecord(
    val billId: Long = 0L,
    val ownerId: Long = 1L,
    val dairyId: Long = 1L,
    val customerId: Long,
    val billNumber: String,
    val periodStartDate: String,
    val periodEndDate: String,
    val billVersion: Int = 1,
    val status: String = "FINALIZED", // FINALIZED or SUPERSEDED
    val advanceDeductionMode: AdvanceDeductionMode = AdvanceDeductionMode.AUTO_DEDUCTION,
    val milkAmount: BigDecimal,
    val openingAdvanceBalance: BigDecimal,
    val previousAdvanceDeductions: BigDecimal,
    val defaultAdvanceDeduction: BigDecimal,
    val appliedAdvanceDeduction: BigDecimal,
    val remainingAdvanceBalance: BigDecimal,
    val defaultFeedDeduction: BigDecimal,
    val appliedFeedDeduction: BigDecimal,
    val otherAdjustments: BigDecimal, // manualCredits - payments - manualDebits
    val finalPayable: BigDecimal,
    val isEdited: Boolean = false,
    val editReason: String? = null,
    val linkedAdvanceAdjId: Long? = null,
    val linkedAdvanceTxId: Long? = null,
    val linkedFeedAdjTxId: Long? = null,
    val createdBy: String = "",
    val modifiedBy: String = "",
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L
)

data class TenDayBillPreview(
    val customerId: Long,
    val startDate: String,
    val endDate: String,
    val milkAmount: BigDecimal,
    val openingAdvanceBalance: BigDecimal,
    val previousAdvanceDeductions: BigDecimal,
    val remainingAdvanceBeforeBill: BigDecimal,
    val configuredMode: AdvanceDeductionMode,
    val configuredFixedAdvance: BigDecimal,
    val defaultAdvanceDeduction: BigDecimal,
    val defaultFeedDeduction: BigDecimal,
    val maxAllowedFeedDeduction: BigDecimal,
    val cashPaidFeedExcluded: BigDecimal,
    val otherAdjustments: BigDecimal, // manualCredits - payments - manualDebits
    val defaultFinalPayable: BigDecimal,
    val existingLatestBill: TenDayBillRecord? = null
)

data class TenDayMilkSlipData(
    val billNumber: String,
    val dairyProfile: DairyProfile?,
    val customer: Customer,
    val startDate: String,
    val endDate: String,
    val dailyRows: List<TenDayDailyMilkRow>,
    val totals: TenDayTotals,
    val pendingRateCount: Int,
    val feedTransactions: List<LedgerTransaction>,
    val deductionRows: List<TenDayDeductionRow>,
    val openingPayableBalance: BigDecimal,
    val periodMilkAmount: BigDecimal,
    val totalDeductions: BigDecimal,
    val periodNetPayable: BigDecimal,
    val closingOutstandingPayable: BigDecimal,
    val remainingAdvanceBalance: BigDecimal,
    val generatedAtMillis: Long,
    val cowDailyRows: List<TenDayDailyMilkRow> = emptyList(),
    val cowTotals: TenDayTotals? = null,
    val buffaloDailyRows: List<TenDayDailyMilkRow> = emptyList(),
    val buffaloTotals: TenDayTotals? = null,
    val finalizedBill: TenDayBillRecord? = null,
    val billPreview: TenDayBillPreview? = null
)

data class CustomerSalarySlip(
    val salarySlipId: Long = 0L,
    val ownerId: Long = 1L,
    val dairyId: Long = 1L,
    val customerId: Long,
    val customerCode: String,
    val customerName: String,
    val slipNumber: String,
    val milkType: MilkType,
    val periodStartDate: String,
    val periodEndDate: String,
    val totalEntries: Int,
    val totalLiters: Double,
    val avgFat: Double,
    val avgSnf: Double,
    val ratePerLiter: BigDecimal,
    val milkAmount: BigDecimal,
    val openingBalance: BigDecimal,
    val deductions: BigDecimal,
    val advancesAdjusted: BigDecimal,
    val netPayable: BigDecimal,
    val closingDue: BigDecimal,
    val remarks: String? = null,
    val isManuallyEdited: Boolean = false,
    val modifiedBy: String? = null,
    val modifiedAt: Long? = null,
    val recordVersion: Int = 1,
    val syncStatus: String = "PENDING",
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L
)

data class ShareMessageDraft(
    val channel: ShareChannel,
    val customerId: Long,
    val customerName: String,
    val recipientMobile: String,
    val title: String,
    val marathiMessage: String,
    val englishMessage: String,
    val marathiSmsShort: String,
    val englishSmsShort: String,
    val sourceReceiptId: Long? = null,
    val pdfFileUri: String? = null,
    val sourceDescription: String = ""
)

enum class ReceiptError {
    CUSTOMER_NOT_FOUND,
    COLLECTION_NOT_FOUND,
    PAYMENT_NOT_FOUND,
    ADVANCE_NOT_FOUND,
    RECEIPT_NOT_FOUND,
    FILE_NOT_AVAILABLE,
    PDF_GENERATION_FAILED,
    FILE_SAVE_FAILED,
    INVALID_MONTH_YEAR,
    INVALID_SALARY_SLIP_DATA,
    UNAUTHORIZED_ACCESS,
    SESSION_EXPIRED,
    INSUFFICIENT_ADVANCE_BALANCE,
    INSUFFICIENT_FEED_BALANCE,
    EDIT_REASON_REQUIRED,
    INVALID_DEDUCTION_MODE,
    DATABASE_ERROR
}

sealed interface ReceiptResult<out T> {
    data class Success<T>(val data: T) : ReceiptResult<T>
    data class Failure(val error: ReceiptError) : ReceiptResult<Nothing>
}

enum class CloudSlipSyncStatus {
    SYNCED,
    PENDING_UPLOAD,
    AUTH_REQUIRED,
    FAILED;

    companion object {
        fun fromCode(code: String?): CloudSlipSyncStatus {
            return entries.firstOrNull { it.name == code } ?: PENDING_UPLOAD
        }
    }
}

enum class CloudSlipType {
    TEN_DAY_SLIP,
    COW_SALARY_SLIP,
    BUFFALO_SALARY_SLIP,
    MILK_COLLECTION,
    MONTHLY_STATEMENT,
    CUSTOMER_LEDGER_STATEMENT,
    PAYMENT,
    ADVANCE,
    ANIMAL_FEED_SALE,
    ANIMAL_FEED_PAYMENT;

    companion object {
        fun fromCode(code: String?): CloudSlipType {
            return entries.firstOrNull { it.name == code } ?: MILK_COLLECTION
        }
    }
}

data class CustomerCloudSlipMetadata(
    val slipId: String,
    val dairyId: Long,
    val dairyCode: String,
    val ownerId: Long,
    val ownerUid: String = "",
    val customerId: Long,
    val customerCode: String,
    val customerName: String,
    val customerUid: String? = null,
    val receiptId: Long? = null,
    val receiptNumber: String = "",
    val slipType: CloudSlipType,
    val milkTypeCode: String = "BOTH",
    val sessionCode: String = "ALL",
    val collectionDate: String? = null,
    val periodStartDate: String? = null,
    val periodEndDate: String? = null,
    val localFilePath: String? = null,
    val storagePath: String = "",
    val fileName: String,
    val checksumSha256: String,
    val fileSizeBytes: Long,
    val recordVersion: Int = 1,
    val syncStatus: CloudSlipSyncStatus = CloudSlipSyncStatus.PENDING_UPLOAD,
    val lastError: String? = null,
    val createdAtMillis: Long,
    val updatedAtMillis: Long
)

data class CloudSlipSaveOutcome(
    val metadata: CustomerCloudSlipMetadata,
    val receipt: ReceiptRecord? = null,
    val uploadedToCloudNow: Boolean = false
)


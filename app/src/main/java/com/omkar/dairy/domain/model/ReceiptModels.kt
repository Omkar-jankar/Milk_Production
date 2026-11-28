package com.omkar.dairy.domain.model

import java.math.BigDecimal

enum class ReceiptType {
    MILK_COLLECTION,
    PAYMENT,
    ADVANCE,
    CUSTOMER_LEDGER_STATEMENT,
    MONTHLY_STATEMENT;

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
    DATABASE_ERROR
}

sealed interface ReceiptResult<out T> {
    data class Success<T>(val data: T) : ReceiptResult<T>
    data class Failure(val error: ReceiptError) : ReceiptResult<Nothing>
}

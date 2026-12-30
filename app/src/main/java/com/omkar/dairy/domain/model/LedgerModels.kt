package com.omkar.dairy.domain.model

import java.math.BigDecimal

enum class LedgerTransactionType {
    MILK_EARNING,
    PAYMENT,
    ADVANCE_GIVEN,
    ADVANCE_ADJUSTMENT,
    ADVANCE_REPAYMENT,
    MANUAL_CREDIT_ADJUSTMENT,
    MANUAL_DEBIT_ADJUSTMENT,
    OPENING_BALANCE,
    ANIMAL_FEED_DUES,
    ANIMAL_FEED_ADJUSTMENT,
    REVERSAL;

    companion object {
        fun fromCode(code: String?): LedgerTransactionType {
            return entries.firstOrNull { it.name == code } ?: MANUAL_CREDIT_ADJUSTMENT
        }
    }
}

enum class LedgerTransactionStatus {
    POSTED,
    REVERSED,
    CORRECTED;

    companion object {
        fun fromCode(code: String?): LedgerTransactionStatus {
            return entries.firstOrNull { it.name == code } ?: POSTED
        }
    }
}

enum class LedgerSourceType {
    MILK_COLLECTION,
    PAYMENT,
    ADVANCE,
    ADVANCE_ADJUSTMENT,
    MANUAL_ADJUSTMENT,
    REVERSAL,
    ANIMAL_FEED,
    ANIMAL_FEED_ADJUSTMENT;

    companion object {
        fun fromCode(code: String?): LedgerSourceType? {
            if (code.isNullOrBlank()) return null
            return entries.firstOrNull { it.name == code }
        }
    }
}

enum class PaymentType {
    REGULAR_PAYMENT,
    BILL_SETTLEMENT,
    ADVANCE_RETURN;

    companion object {
        fun fromCode(code: String?): PaymentType {
            return entries.firstOrNull { it.name == code } ?: REGULAR_PAYMENT
        }
    }
}

enum class PaymentMode {
    CASH,
    PHONEPE,
    GOOGLE_PAY,
    PAYTM,
    UPI,
    BANK_TRANSFER,
    CHEQUE,
    OTHER;

    companion object {
        fun fromCode(code: String?): PaymentMode {
            return entries.firstOrNull { it.name == code } ?: CASH
        }
    }
}

enum class AdvanceStatus {
    ACTIVE,
    PARTIALLY_ADJUSTED,
    FULLY_ADJUSTED,
    CLOSED;

    companion object {
        fun fromCode(code: String?): AdvanceStatus {
            return entries.firstOrNull { it.name == code } ?: ACTIVE
        }
    }
}

enum class AdvanceAdjustmentKind {
    BILL_ADJUSTMENT,
    CASH_RETURN,
    REVERSED;

    companion object {
        fun fromCode(code: String?): AdvanceAdjustmentKind {
            return entries.firstOrNull { it.name == code } ?: BILL_ADJUSTMENT
        }
    }
}

enum class ManualAdjustmentType {
    CREDIT_PAYABLE,
    DEBIT_PAYABLE,
    OPENING_BALANCE
}

enum class LedgerDateFilter {
    ALL,
    TODAY,
    THIS_WEEK,
    THIS_MONTH,
    PREVIOUS_MONTH,
    CUSTOM
}

enum class LedgerBalanceFilter {
    ALL,
    OUTSTANDING_ONLY,
    ADVANCE_ONLY
}

enum class LedgerCustomerStatusFilter {
    ALL,
    ACTIVE,
    INACTIVE
}

data class LedgerTransaction(
    val transactionId: Long,
    val customerId: Long,
    val transactionDate: String,
    val transactionType: LedgerTransactionType,
    val creditAmount: BigDecimal,
    val debitAmount: BigDecimal,
    val description: String,
    val sourceType: LedgerSourceType?,
    val sourceId: Long?,
    val referenceNumber: String?,
    val paymentMode: PaymentMode?,
    val paymentType: PaymentType?,
    val status: LedgerTransactionStatus,
    val reversedTransactionId: Long?,
    val remarks: String?,
    val createdAt: Long,
    val updatedAt: Long
)

data class LedgerTransactionWithBalance(
    val transaction: LedgerTransaction,
    val runningPayableBalance: BigDecimal,
    val runningAdvanceBalance: BigDecimal
)

data class CustomerFinancialSummary(
    val customer: Customer,
    val openingBalance: BigDecimal,
    val totalMilkAmount: BigDecimal,
    val pendingMilkAmount: BigDecimal,
    val pendingMilkCount: Int,
    val pendingMilkLiters: Double = 0.0,
    val totalPayments: BigDecimal,
    val totalAdvanceGiven: BigDecimal,
    val totalAdvanceAdjusted: BigDecimal,
    val totalAdvanceReturned: BigDecimal,
    val remainingAdvanceBalance: BigDecimal,
    val totalManualCredits: BigDecimal,
    val totalManualDebits: BigDecimal,
    val totalAnimalFeedDues: BigDecimal,
    val outstandingPayableBalance: BigDecimal,
    val netPayableAfterAdvance: BigDecimal
)

data class CustomerLedgerSummaryRow(
    val customer: Customer,
    val totalMilkBill: BigDecimal,
    val pendingAmount: BigDecimal,
    val pendingCount: Int,
    val pendingLiters: Double = 0.0,
    val totalPayments: BigDecimal,
    val outstandingBalance: BigDecimal,
    val advanceBalance: BigDecimal,
    val lastTransactionDate: String?
)

data class CustomerAdvance(
    val advanceId: Long,
    val customerId: Long,
    val customerName: String = "",
    val customerCode: String = "",
    val advanceDate: String,
    val originalAmount: BigDecimal,
    val remainingAmount: BigDecimal,
    val purpose: String?,
    val paymentMode: PaymentMode,
    val referenceNumber: String?,
    val status: AdvanceStatus,
    val remarks: String?,
    val createdAt: Long,
    val updatedAt: Long
)

data class AdvanceAdjustment(
    val adjustmentId: Long,
    val advanceId: Long,
    val customerId: Long,
    val adjustmentDate: String,
    val adjustmentAmount: BigDecimal,
    val adjustmentKind: AdvanceAdjustmentKind,
    val targetTransactionId: Long?,
    val remarks: String?,
    val createdAt: Long,
    val isReversed: Boolean = false
)

data class LedgerAuditLog(
    val auditId: Long,
    val customerId: Long,
    val transactionId: Long?,
    val advanceId: Long?,
    val action: String,
    val actorName: String,
    val oldValue: String?,
    val newValue: String?,
    val remarks: String?,
    val createdAt: Long
)

data class MonthlyDairyFinancialSummary(
    val startDate: String,
    val endDate: String,
    val totalMilkBill: BigDecimal,
    val totalPendingMilkAmount: BigDecimal,
    val totalPendingCount: Int,
    val totalPayments: BigDecimal,
    val totalAdvanceGiven: BigDecimal,
    val totalAdvanceAdjusted: BigDecimal,
    val totalOutstandingPayable: BigDecimal,
    val totalRemainingAdvance: BigDecimal,
    val customerSummaries: List<CustomerLedgerSummaryRow>
)

/**
 * Phase 6 PDF Receipt / Statement export integration contract.
 * Phase 5 prepares all real financial data without inventing mock records.
 */
data class CustomerStatementData(
    val dairyProfile: DairyProfile?,
    val summary: CustomerFinancialSummary,
    val startDate: String?,
    val endDate: String?,
    val openingBalanceForPeriod: BigDecimal,
    val periodMilkAmount: BigDecimal,
    val periodPayments: BigDecimal,
    val periodAdvanceGiven: BigDecimal,
    val periodAdvanceAdjusted: BigDecimal,
    val periodAdjustmentsNet: BigDecimal,
    val closingPayableBalance: BigDecimal,
    val transactions: List<LedgerTransactionWithBalance>,
    val generatedAtMillis: Long
)

interface CustomerStatementExporter {
    fun isExportAvailable(): Boolean = false
}

enum class LedgerError {
    CUSTOMER_REQUIRED,
    CUSTOMER_NOT_FOUND,
    INVALID_AMOUNT,
    AMOUNT_MUST_BE_POSITIVE,
    INVALID_DATE,
    FUTURE_DATE_NOT_ALLOWED,
    INVALID_DATE_RANGE,
    PAYMENT_MODE_REQUIRED,
    DUPLICATE_PAYMENT_SUBMISSION,
    OVERPAYMENT_CONFIRMATION_REQUIRED,
    NO_ACTIVE_ADVANCE_FOR_RETURN,
    RETURN_EXCEEDS_REMAINING_ADVANCE,
    ADVANCE_NOT_FOUND,
    ADVANCE_ALREADY_CLOSED,
    ADJUSTMENT_EXCEEDS_REMAINING_ADVANCE,
    ADJUSTMENT_EXCEEDS_PAYABLE_CONFIRMATION,
    REASON_REQUIRED,
    TRANSACTION_NOT_FOUND,
    TRANSACTION_ALREADY_REVERSED,
    CANNOT_REVERSE_COLLECTION_DIRECTLY,
    ADVANCE_HAS_ADJUSTMENTS_CANNOT_REVERSE,
    UNAUTHORIZED_ACCESS,
    DATABASE_ERROR
}

sealed interface LedgerResult<out T> {
    data class Success<T>(val data: T) : LedgerResult<T>
    data class Failure(val error: LedgerError) : LedgerResult<Nothing>
}

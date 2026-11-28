package com.omkar.dairy.domain.repository

import com.omkar.dairy.domain.model.AdvanceAdjustment
import com.omkar.dairy.domain.model.CustomerAdvance
import com.omkar.dairy.domain.model.CustomerFinancialSummary
import com.omkar.dairy.domain.model.CustomerLedgerSummaryRow
import com.omkar.dairy.domain.model.CustomerStatementData
import com.omkar.dairy.domain.model.LedgerAuditLog
import com.omkar.dairy.domain.model.LedgerResult
import com.omkar.dairy.domain.model.LedgerTransaction
import com.omkar.dairy.domain.model.LedgerTransactionWithBalance
import com.omkar.dairy.domain.model.ManualAdjustmentType
import com.omkar.dairy.domain.model.MonthlyDairyFinancialSummary
import com.omkar.dairy.domain.model.PaymentMode
import com.omkar.dairy.domain.model.PaymentType
import kotlinx.coroutines.flow.Flow
import java.math.BigDecimal

interface CustomerLedgerRepository {
    fun observeCustomerLedgerSummaries(
        startDate: String? = null,
        endDate: String? = null
    ): Flow<List<CustomerLedgerSummaryRow>>

    fun observeCustomerFinancialSummary(customerId: Long): Flow<CustomerFinancialSummary?>

    fun observeCustomerTransactionsWithBalance(customerId: Long): Flow<List<LedgerTransactionWithBalance>>

    fun observeMonthlySummary(startDate: String, endDate: String): Flow<MonthlyDairyFinancialSummary>

    fun observeCustomerAudits(customerId: Long, limit: Int = 100): Flow<List<LedgerAuditLog>>

    fun observeRecentAudits(limit: Int = 100): Flow<List<LedgerAuditLog>>

    suspend fun getCustomerStatementData(
        customerId: Long,
        startDate: String? = null,
        endDate: String? = null
    ): CustomerStatementData?

    suspend fun recordManualAdjustment(
        customerId: Long,
        adjustmentDate: String,
        adjustmentType: ManualAdjustmentType,
        amount: BigDecimal,
        reason: String,
        remarks: String?
    ): LedgerResult<LedgerTransaction>

    suspend fun reverseTransaction(
        transactionId: Long,
        reason: String
    ): LedgerResult<LedgerTransaction>

    suspend fun correctManualOrPaymentTransaction(
        originalTransactionId: Long,
        newDate: String,
        newAmount: BigDecimal,
        newReasonOrRemarks: String
    ): LedgerResult<LedgerTransaction>
}

interface PaymentRepository {
    fun observeRecentPayments(limit: Int = 200): Flow<List<LedgerTransaction>>

    fun observePaymentsForCustomer(customerId: Long): Flow<List<LedgerTransaction>>

    suspend fun recordPayment(
        customerId: Long,
        paymentDate: String,
        amount: BigDecimal,
        paymentType: PaymentType,
        paymentMode: PaymentMode,
        referenceNumber: String?,
        remarks: String?,
        confirmOverpayment: Boolean = false
    ): LedgerResult<LedgerTransaction>
}

interface AdvanceRepository {
    fun observeAllAdvances(): Flow<List<CustomerAdvance>>

    fun observeAdvancesForCustomer(customerId: Long): Flow<List<CustomerAdvance>>

    fun observeAdjustmentsForCustomer(customerId: Long): Flow<List<AdvanceAdjustment>>

    fun observeAdjustmentsForAdvance(advanceId: Long): Flow<List<AdvanceAdjustment>>

    suspend fun giveAdvance(
        customerId: Long,
        advanceDate: String,
        amount: BigDecimal,
        paymentMode: PaymentMode,
        purpose: String?,
        referenceNumber: String?,
        remarks: String?
    ): LedgerResult<CustomerAdvance>

    suspend fun adjustAdvance(
        advanceId: Long,
        adjustmentDate: String,
        amount: BigDecimal,
        remarks: String?,
        confirmOverPayable: Boolean = false
    ): LedgerResult<AdvanceAdjustment>

    suspend fun closeAdvance(
        advanceId: Long,
        remarks: String?
    ): LedgerResult<CustomerAdvance>
}

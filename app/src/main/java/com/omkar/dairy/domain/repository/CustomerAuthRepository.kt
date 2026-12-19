package com.omkar.dairy.domain.repository

import com.omkar.dairy.domain.model.AdvanceAdjustment
import com.omkar.dairy.domain.model.CustomerAdvance
import com.omkar.dairy.domain.model.CustomerAuditLogItem
import com.omkar.dairy.domain.model.CustomerAuthAccount
import com.omkar.dairy.domain.model.CustomerCloudSlipMetadata
import com.omkar.dairy.domain.model.CustomerFinancialSummary
import com.omkar.dairy.domain.model.CustomerOtpChallengeDispatch
import com.omkar.dairy.domain.model.CustomerPortalProfile
import com.omkar.dairy.domain.model.CustomerRegistrationRequest
import com.omkar.dairy.domain.model.CustomerSalarySlip
import com.omkar.dairy.domain.model.CustomerWithAuthAccount
import com.omkar.dairy.domain.model.DomainResult
import com.omkar.dairy.domain.model.FeedCustomerLedgerDetail
import com.omkar.dairy.domain.model.LedgerTransaction
import com.omkar.dairy.domain.model.LedgerTransactionWithBalance
import com.omkar.dairy.domain.model.MilkCollection
import com.omkar.dairy.domain.model.MonthlyCustomerStatementData
import com.omkar.dairy.domain.model.ReceiptRecord
import com.omkar.dairy.domain.model.TenDayMilkSlipData
import kotlinx.coroutines.flow.Flow
import java.io.File

interface CustomerAuthRepository {
    // --- Owner-only Customer Account Management ---
    suspend fun registerCustomerWithLogin(
        request: CustomerRegistrationRequest
    ): DomainResult<CustomerWithAuthAccount>

    suspend fun enableLoginForExistingCustomer(
        customerId: Long,
        password: String
    ): DomainResult<CustomerAuthAccount>

    suspend fun resetCustomerPasswordByOwner(
        customerId: Long,
        newPassword: String
    ): DomainResult<Unit>

    fun observeCustomerAuthAccount(customerId: Long): Flow<CustomerAuthAccount?>

    fun observeCustomerAuthAuditLogs(
        customerId: Long,
        limit: Int = 50
    ): Flow<List<CustomerAuditLogItem>>

    // --- Customer Authentication & OTP Forgot Password ---
    suspend fun loginCustomer(
        mobileNumber: String,
        password: String
    ): DomainResult<CustomerAuthAccount>

    suspend fun logoutCustomer(lockedByInactivity: Boolean = false)

    suspend fun requestCustomerOtp(
        mobileNumber: String
    ): DomainResult<CustomerOtpChallengeDispatch>

    suspend fun verifyCustomerOtp(
        mobileNumber: String,
        otpCode: String
    ): DomainResult<Unit>

    suspend fun completeCustomerOtpReset(
        mobileNumber: String,
        otpCode: String,
        newPassword: String
    ): DomainResult<Unit>

    // --- Strictly Read-Only Customer Portal APIs (scoped to active SessionRole.CUSTOMER) ---
    fun observeMyPortalProfile(): Flow<CustomerPortalProfile?>

    fun observeMyMilkCollections(): Flow<List<MilkCollection>>

    fun observeMyPayments(): Flow<List<LedgerTransaction>>

    fun observeMyLedgerTransactions(): Flow<List<LedgerTransactionWithBalance>>

    fun observeMyFinancialSummary(): Flow<CustomerFinancialSummary?>

    fun observeMyAdvances(): Flow<List<CustomerAdvance>>

    fun observeMyAdvanceAdjustments(): Flow<List<AdvanceAdjustment>>

    fun observeMyReceipts(): Flow<List<ReceiptRecord>>

    fun observeMySalarySlips(): Flow<List<CustomerSalarySlip>>

    fun observeMyFeedLedgerDetail(): Flow<FeedCustomerLedgerDetail?>

    suspend fun getMyMonthlyStatement(
        month: Int,
        year: Int
    ): DomainResult<MonthlyCustomerStatementData>

    suspend fun getMyTenDaySlip(
        startDate: String,
        endDate: String
    ): DomainResult<TenDayMilkSlipData>

    fun observeMyCloudSlips(): Flow<List<CustomerCloudSlipMetadata>>

    suspend fun downloadMyCloudSlipPdf(slipId: String): DomainResult<File>

    suspend fun refreshMyCloudSlips(): DomainResult<Int>
}

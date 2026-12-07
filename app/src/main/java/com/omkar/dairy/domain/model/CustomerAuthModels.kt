package com.omkar.dairy.domain.model

data class CustomerRegistrationRequest(
    val customerName: String,
    val mobileNumber: String,
    val fullAddress: String,
    val village: String,
    val milkType: MilkType,
    val password: String,
    val status: CustomerStatus = CustomerStatus.ACTIVE,
    val accountStartDate: String,
    val remarks: String? = null
)

data class CustomerAuthAccount(
    val mappingId: Long,
    val customerId: Long,
    val customerCode: String,
    val ownerId: Long,
    val dairyId: Long,
    val dairyName: String,
    val normalizedMobileNumber: String,
    val accountStatus: CustomerStatus,
    val loginEnabled: Boolean,
    val lastLoginAt: Long?,
    val sessionVersion: Long,
    val createdAt: Long,
    val updatedAt: Long
)

data class CustomerWithAuthAccount(
    val customer: Customer,
    val authAccount: CustomerAuthAccount?,
    val dairyName: String?
)

data class CustomerOtpChallengeDispatch(
    val customerId: Long,
    val maskedMobile: String,
    val expiresAtMillis: Long,
    val resendCount: Int,
    val remainingAttempts: Int,
    /**
     * Transient dispatch code emitted to the local verification notice channel
     * when external SMS gateway is unconfigured; never stored in plaintext.
     */
    val localChannelOtpCode: String
)

data class CustomerAuditLogItem(
    val auditId: Long,
    val customerId: Long,
    val customerCode: String,
    val ownerId: Long,
    val dairyId: Long,
    val actorRole: String,
    val actorId: Long,
    val action: String,
    val details: String,
    val createdAt: Long
)

data class CustomerPortalProfile(
    val customer: Customer,
    val dairyProfile: DairyProfile?,
    val authAccount: CustomerAuthAccount?
)

data class CustomerPortalOverview(
    val customer: Customer,
    val dairyProfile: DairyProfile?,
    val authAccount: CustomerAuthAccount?,
    val financialSummary: CustomerFinancialSummary,
    val collections: List<MilkCollection>,
    val payments: List<LedgerTransaction>,
    val ledgerTransactions: List<LedgerTransactionWithBalance>,
    val advances: List<CustomerAdvance>,
    val adjustments: List<AdvanceAdjustment>,
    val receipts: List<ReceiptRecord>
)

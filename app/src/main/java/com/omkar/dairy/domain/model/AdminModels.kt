package com.omkar.dairy.domain.model

enum class SessionRole {
    NONE,
    ADMIN,
    OWNER,
    CUSTOMER;

    companion object {
        fun fromName(name: String?): SessionRole =
            entries.firstOrNull { it.name == name } ?: NONE
    }
}

enum class AccountStatus {
    ACTIVE,
    INACTIVE,
    SUSPENDED;

    companion object {
        fun fromName(name: String?): AccountStatus =
            entries.firstOrNull { it.name == name } ?: ACTIVE
    }
}

enum class SubscriptionPlanType {
    MONTHLY,
    YEARLY,
    LIFETIME;

    companion object {
        fun fromName(name: String?): SubscriptionPlanType =
            entries.firstOrNull { it.name == name } ?: MONTHLY
    }
}

enum class SubscriptionPaymentStatus {
    PAID,
    PENDING,
    NOT_APPLICABLE;

    companion object {
        fun fromName(name: String?): SubscriptionPaymentStatus =
            entries.firstOrNull { it.name == name } ?: PENDING
    }
}

data class AdminAccount(
    val adminId: Long,
    val adminCode: String,
    val adminName: String,
    val mobileNumber: String,
    val email: String?,
    val lastLoginAt: Long?,
    val createdAt: Long,
    val updatedAt: Long
)

data class OwnerSubscription(
    val subscriptionId: Long,
    val ownerId: Long,
    val planType: SubscriptionPlanType,
    val validFrom: String,
    val validTill: String?,
    val paymentStatus: SubscriptionPaymentStatus,
    val createdAt: Long,
    val updatedAt: Long
)

data class OwnerFullRecord(
    val owner: OwnerAccount,
    val dairyProfile: DairyProfile?,
    val subscription: OwnerSubscription?,
    val linkedCustomerCount: Int,
    val linkedCollectionCount: Int,
    val linkedLedgerTransactionCount: Int
)

data class OwnerRegistrationRequest(
    val ownerName: String,
    val mobileNumber: String,
    val alternateMobile: String?,
    val email: String?,
    val fullAddress: String,
    val village: String,
    val taluka: String,
    val district: String,
    val state: String,
    val dairyName: String,
    val dairyCode: String?,
    val dairyContactNumber: String,
    val password: String,
    val initialStatus: AccountStatus,
    val planType: SubscriptionPlanType,
    val validFrom: String,
    val validTill: String?,
    val paymentStatus: SubscriptionPaymentStatus
)

data class OwnerUpdateRequest(
    val ownerId: Long,
    val ownerName: String,
    val mobileNumber: String,
    val alternateMobile: String?,
    val email: String?,
    val fullAddress: String,
    val village: String,
    val taluka: String,
    val district: String,
    val state: String,
    val dairyName: String,
    val dairyCode: String?,
    val dairyContactNumber: String,
    val accountStatus: AccountStatus,
    val planType: SubscriptionPlanType,
    val validFrom: String,
    val validTill: String?,
    val paymentStatus: SubscriptionPaymentStatus
)

data class AdminOverviewStats(
    val totalOwners: Int = 0,
    val activeOwners: Int = 0,
    val inactiveOwners: Int = 0,
    val suspendedOwners: Int = 0,
    val totalDairies: Int = 0,
    val totalCustomersAcrossDairies: Int = 0,
    val totalCollectionsAcrossDairies: Int = 0
)

data class AdminAuditLogItem(
    val auditId: Long,
    val action: String,
    val targetOwnerId: Long?,
    val targetOwnerCode: String?,
    val details: String,
    val performedByAdmin: String,
    val createdAt: Long
)

data class OtpChallengeDispatch(
    val ownerId: Long,
    val maskedMobile: String,
    val expiresAtMillis: Long,
    val resendCount: Int,
    val remainingAttempts: Int,
    /**
     * Transient dispatch code emitted to the secure local notification/verification channel
     * when operating offline without an external SMS gateway; never persisted in plain text.
     */
    val localChannelOtpCode: String
)

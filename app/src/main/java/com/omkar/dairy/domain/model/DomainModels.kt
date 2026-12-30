package com.omkar.dairy.domain.model

enum class AppLanguage(val code: String) {
    MARATHI("mr"),
    ENGLISH("en");

    companion object {
        fun fromCode(code: String?): AppLanguage {
            return entries.firstOrNull { it.code == code } ?: MARATHI
        }
    }
}

enum class ThemeMode {
    LIGHT,
    DARK,
    SYSTEM;

    companion object {
        fun fromName(name: String?): ThemeMode {
            return entries.firstOrNull { it.name == name } ?: LIGHT
        }
    }
}

data class OwnerAccount(
    val ownerId: Long,
    val ownerName: String,
    val mobileNumber: String,
    val email: String?,
    val createdAt: Long,
    val updatedAt: Long,
    val ownerCode: String = "OWN-00001",
    val tenantDairyId: String = "DRY-00001",
    val alternateMobile: String? = null,
    val fullAddress: String? = null,
    val village: String = "",
    val taluka: String = "",
    val district: String = "",
    val state: String = "Maharashtra",
    val registrationDate: String = "",
    val accountStatus: AccountStatus = AccountStatus.ACTIVE
)

data class DairyProfile(
    val dairyId: Long,
    val ownerId: Long,
    val dairyName: String,
    val dairyCode: String?,
    val ownerName: String,
    val mobileNumber: String,
    val address: String,
    val village: String,
    val taluka: String,
    val district: String,
    val state: String,
    val logoPath: String?,
    val createdAt: Long,
    val updatedAt: Long,
    val tenantDairyCode: String = "DRY-00001",
    val contactNumber: String = mobileNumber
)

enum class AdvanceDeductionMode {
    AUTO_DEDUCTION,
    NO_DEDUCTION,
    FIXED_DEDUCTION;

    companion object {
        fun fromCode(code: String?): AdvanceDeductionMode {
            return entries.firstOrNull { it.name == code } ?: AUTO_DEDUCTION
        }
    }
}

data class AppSettings(
    val language: AppLanguage = AppLanguage.MARATHI,
    val themeMode: ThemeMode = ThemeMode.LIGHT,
    val autoLockEnabled: Boolean = true,
    val autoLockTimeoutMinutes: Int = 5,
    val lastLocalBackupAt: Long? = null,
    val lastCloudBackupAt: Long? = null,
    val cloudBackupStatus: String? = null,
    val allowFutureCollectionDate: Boolean = false,
    val minFatLimit: Double? = null,
    val maxFatLimit: Double? = null,
    val minSnfLimit: Double? = null,
    val maxSnfLimit: Double? = null,
    val variationAlertsEnabled: Boolean = true,
    val variationLookbackCount: Int = 10,
    val variationMinSamples: Int = 3,
    val qtyVariationPercent: Double = 25.0,
    val fatVariationTolerance: Double = 0.5,
    val snfVariationTolerance: Double = 0.5,
    val advanceDeductionMode: AdvanceDeductionMode = AdvanceDeductionMode.AUTO_DEDUCTION,
    val fixedAdvanceDeductionAmount: String = "0.00"
)

data class DashboardCollectionSummary(
    val cowMilkLiters: Double = 0.0,
    val buffaloMilkLiters: Double = 0.0,
    val morningLiters: Double = 0.0,
    val eveningLiters: Double = 0.0,
    val totalProducers: Int = 0
)

data class ActivityLogItem(
    val activityId: Long,
    val action: String,
    val description: String,
    val createdAt: Long,
    val previousValue: String? = null,
    val newValue: String? = null
)

sealed interface AuthSessionDecision {
    data object NeedsRegistration : AuthSessionDecision
    data class NeedsLogin(val lockedByInactivity: Boolean) : AuthSessionDecision
    data object NeedsDairyProfileSetup : AuthSessionDecision
    data object Authenticated : AuthSessionDecision
    data object AdminAuthenticated : AuthSessionDecision
    data object CustomerAuthenticated : AuthSessionDecision
}

sealed interface UnifiedLoginOutcome {
    data object AdminDashboard : UnifiedLoginOutcome
    data object OwnerDashboard : UnifiedLoginOutcome
    data object OwnerDairySetup : UnifiedLoginOutcome
    data object CustomerDashboard : UnifiedLoginOutcome
}

enum class AuthError {
    DUPLICATE_OWNER,
    DUPLICATE_ADMIN,
    ADMIN_NOT_INITIALIZED,
    UNAUTHORIZED_ADMIN_ACCESS,
    UNAUTHORIZED_ACCESS,
    FORBIDDEN_SELF_REGISTRATION,
    INVALID_CREDENTIALS,
    ACCOUNT_LOCKED,
    ACCOUNT_INACTIVE,
    ACCOUNT_SUSPENDED,
    DUPLICATE_MOBILE,
    DUPLICATE_GLOBAL_MOBILE,
    RECOVERY_FAILED,
    WRONG_CURRENT_PASSWORD,
    OWNER_NOT_FOUND,
    CUSTOMER_NOT_FOUND,
    CUSTOMER_LOGIN_DISABLED,
    OTP_EXPIRED,
    OTP_INVALID,
    OTP_RETRY_LIMIT_EXCEEDED,
    OTP_RESEND_LIMIT_EXCEEDED,
    OTP_NOT_VERIFIED,
    CANNOT_DELETE_HAS_DEPENDENCIES,
    INVALID_ADDRESS,
    INVALID_INPUT,
    ADMIN_SETUP_ALREADY_LOCKED,
    USER_ID_ALREADY_EXISTS,
    WEAK_PASSWORD,
    PASSWORD_MISMATCH,
    RATE_LIMITED,
    DATABASE_ERROR
}

sealed interface DomainResult<out T> {
    data class Success<T>(val data: T) : DomainResult<T>
    data class Failure(val error: AuthError) : DomainResult<Nothing>
}

data class RegistrationSuccessPayload(
    val owner: OwnerAccount,
    val oneTimeRecoveryKey: String
)

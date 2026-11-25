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
    val updatedAt: Long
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
    val updatedAt: Long
)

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
    val maxSnfLimit: Double? = null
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
}

enum class AuthError {
    DUPLICATE_OWNER,
    INVALID_CREDENTIALS,
    RECOVERY_FAILED,
    WRONG_CURRENT_PASSWORD,
    OWNER_NOT_FOUND,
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

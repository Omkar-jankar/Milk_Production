package com.omkar.dairy.domain.model

enum class SecurityError {
    UNAUTHORIZED,
    RATE_LIMITED,
    SESSION_NOT_FOUND,
    DATABASE_ERROR
}

sealed interface SecurityResult<out T> {
    data class Success<T>(val data: T) : SecurityResult<T>
    data class Failure(val error: SecurityError, val message: String? = null) : SecurityResult<Nothing>
}

data class SecuritySessionItem(
    val sessionId: String,
    val actorRole: SessionRole,
    val actorId: Long,
    val ownerId: Long?,
    val dairyId: Long?,
    val actorLabel: String,
    val deviceId: String,
    val deviceName: String,
    val sessionVersion: Long,
    val createdAtMillis: Long,
    val lastActiveAtMillis: Long,
    val expiresAtMillis: Long,
    val isCurrentDevice: Boolean,
    val isRevoked: Boolean,
    val revokedAtMillis: Long?,
    val revokedReason: String?,
    val suspiciousFlag: Boolean,
    val suspiciousReason: String?
)

data class RegisteredDeviceItem(
    val deviceId: String,
    val actorRole: SessionRole,
    val actorId: Long,
    val ownerId: Long?,
    val dairyId: Long?,
    val deviceName: String,
    val deviceModel: String,
    val osVersion: String,
    val isTrusted: Boolean,
    val firstSeenAtMillis: Long,
    val lastSeenAtMillis: Long,
    val loginCount: Int
)

data class SecurityOverviewStats(
    val activeSessionCount: Int = 0,
    val lockedAccountCount: Int = 0,
    val failedLoginsLast24Hours: Int = 0,
    val otpRequestsLast24Hours: Int = 0,
    val suspiciousAlertsCount: Int = 0,
    val registeredDevicesCount: Int = 0,
    val securityAuditsCount: Int = 0
)

data class SecurityDashboardData(
    val viewerRole: SessionRole = SessionRole.NONE,
    val scopedDairyId: Long? = null,
    val currentSessionId: String? = null,
    val lastLoginAtMillis: Long? = null,
    val lastLoginDeviceName: String? = null,
    val stats: SecurityOverviewStats = SecurityOverviewStats(),
    val activeSessions: List<SecuritySessionItem> = emptyList(),
    val registeredDevices: List<RegisteredDeviceItem> = emptyList(),
    val securityEvents: List<AuditHistoryRecord> = emptyList(),
    val backupPassphraseConfigured: Boolean = false,
    val encryptedCloudSyncSignedIn: Boolean = false
)

enum class RestoreOutcomeStatus {
    SUCCESS,
    FAILED,
    REJECTED_TAMPERED,
    CANCELLED;

    companion object {
        fun fromCode(code: String?): RestoreOutcomeStatus {
            return entries.firstOrNull { it.name == code } ?: FAILED
        }
    }
}

data class RestoreHistoryItem(
    val restoreId: Long,
    val backupId: String?,
    val sourceLocation: BackupLocation,
    val fileName: String,
    val formatVersion: Int,
    val schemaVersion: Int,
    val status: RestoreOutcomeStatus,
    val restoredRecordCount: Int,
    val summaryText: String,
    val errorDetails: String?,
    val performedBy: String,
    val restoredAtMillis: Long
)

package com.omkar.dairy.domain.model

enum class BackupLocation {
    LOCAL,
    GOOGLE_DRIVE,
    FIREBASE;

    companion object {
        fun fromName(name: String?): BackupLocation =
            entries.firstOrNull { it.name == name } ?: LOCAL
    }
}

enum class BackupType {
    MANUAL,
    AUTOMATIC,
    PRE_RESTORE_SAFETY;

    companion object {
        fun fromName(name: String?): BackupType =
            entries.firstOrNull { it.name == name } ?: MANUAL
    }
}

enum class BackupStatus {
    PENDING,
    IN_PROGRESS,
    SUCCESSFUL,
    FAILED;

    companion object {
        fun fromName(name: String?): BackupStatus =
            entries.firstOrNull { it.name == name } ?: PENDING
    }
}

enum class BackupFrequency(val intervalDays: Int) {
    DAILY(1),
    WEEKLY(7),
    EVERY_10_DAYS(10),
    MONTHLY(30),
    YEARLY(365),
    MANUAL_ONLY(0);

    companion object {
        fun fromName(name: String?): BackupFrequency =
            entries.firstOrNull { it.name == name } ?: MANUAL_ONLY
    }
}

data class BackupRecord(
    val backupId: String,
    val createdAtMillis: Long,
    val backupDate: String,
    val backupTime: String,
    val location: BackupLocation,
    val backupType: BackupType,
    val fileName: String,
    val localUriOrPath: String?,
    val remoteFileId: String?,
    val fileSizeBytes: Long,
    val formatVersion: Int,
    val schemaVersion: Int,
    val sha256Checksum: String,
    val status: BackupStatus,
    val errorDetails: String?,
    val recordCountSummary: String,
    val updatedAtMillis: Long
)

data class BackupSettingsState(
    val autoBackupEnabled: Boolean = false,
    val frequency: BackupFrequency = BackupFrequency.MANUAL_ONLY,
    val googleDriveEnabled: Boolean = false,
    val googleDriveConnectedEmail: String? = null,
    val firebaseEnabled: Boolean = false,
    val firebaseUserUid: String? = null,
    val firebaseUserEmail: String? = null,
    val wifiOnly: Boolean = true,
    val backupReminderEnabled: Boolean = true,
    val nextScheduledBackupAt: Long? = null,
    val pendingCloudSync: Boolean = false,
    val passphraseConfigured: Boolean = false,
    val passphraseHint: String? = null,
    val lastSuccessfulBackupAt: Long? = null,
    val lastBackupLocation: BackupLocation? = null,
    val lastBackupSizeBytes: Long? = null,
    val lastBackupStatus: BackupStatus? = null
)

enum class BackupScopeMode {
    OWNER_TENANT,
    ADMIN_FULL;

    companion object {
        fun fromName(name: String?): BackupScopeMode? =
            entries.firstOrNull { it.name == name }
    }
}

data class TenantBackupScope(
    val mode: BackupScopeMode,
    val ownerId: Long? = null,
    val dairyId: Long? = null,
    val adminId: Long? = null
) {
    val scopeKey: String
        get() = when (mode) {
            BackupScopeMode.OWNER_TENANT -> "O${ownerId ?: 0L}_D${dairyId ?: 0L}"
            BackupScopeMode.ADMIN_FULL -> "A${adminId ?: 0L}"
        }

    val folderName: String
        get() = when (mode) {
            BackupScopeMode.OWNER_TENANT -> "DairySphereBackups_O${ownerId ?: 0L}_D${dairyId ?: 0L}"
            BackupScopeMode.ADMIN_FULL -> "DairySphereBackups_ADMIN_${adminId ?: 0L}"
        }

    val localDirName: String
        get() = when (mode) {
            BackupScopeMode.OWNER_TENANT -> "owner_${ownerId ?: 0L}_dairy_${dairyId ?: 0L}"
            BackupScopeMode.ADMIN_FULL -> "admin_${adminId ?: 0L}"
        }

    val filePrefix: String
        get() = when (mode) {
            BackupScopeMode.OWNER_TENANT -> "ds_o${ownerId ?: 0L}_d${dairyId ?: 0L}_"
            BackupScopeMode.ADMIN_FULL -> "ds_a${adminId ?: 0L}_"
        }

    fun isValid(): Boolean = when (mode) {
        BackupScopeMode.OWNER_TENANT -> (ownerId ?: 0L) > 0L && (dairyId ?: 0L) > 0L
        BackupScopeMode.ADMIN_FULL -> (adminId ?: 0L) > 0L
    }
}

data class BackupHeaderPreview(
    val backupId: String,
    val createdAtMillis: Long,
    val location: BackupLocation,
    val fileName: String,
    val fileSizeBytes: Long,
    val formatVersion: Int,
    val schemaVersion: Int,
    val plaintextSha256: String,
    val recordCountSummary: String,
    val isCompatible: Boolean,
    val isAlreadyRestored: Boolean,
    val backupScope: String = "LEGACY_FULL",
    val ownerId: Long? = null,
    val dairyId: Long? = null
)

data class RemoteBackupItem(
    val remoteId: String,
    val backupId: String,
    val location: BackupLocation,
    val fileName: String,
    val fileSizeBytes: Long,
    val createdAtMillis: Long,
    val sha256Checksum: String?,
    val formatVersion: Int?,
    val schemaVersion: Int?,
    val recordCountSummary: String?,
    val backupScope: String? = null,
    val ownerId: Long? = null,
    val dairyId: Long? = null,
    val tenantScope: String? = null
)

data class RestoreExecutionSummary(
    val backupId: String,
    val safetyBackupId: String?,
    val totalRecordsRestored: Int,
    val restoredAtMillis: Long
)

enum class BackupError {
    PASSPHRASE_NOT_SET,
    PASSPHRASE_TOO_SHORT,
    WRONG_PASSPHRASE,
    CORRUPTED_FILE,
    CHECKSUM_MISMATCH,
    UNSUPPORTED_VERSION,
    DUPLICATE_RESTORE,
    INTEGRITY_FAILED,
    AUTH_REQUIRED,
    AUTH_EXPIRED,
    ACCESS_DENIED,
    NETWORK_UNAVAILABLE,
    CLOUD_NOT_CONFIGURED,
    FILE_TOO_LARGE,
    IO_ERROR
}

sealed interface BackupResult<out T> {
    data class Success<T>(val data: T) : BackupResult<T>
    data class Error(val error: BackupError, val detail: String? = null) : BackupResult<Nothing>
}

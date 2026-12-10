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
    val isAlreadyRestored: Boolean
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
    val recordCountSummary: String?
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
    NETWORK_UNAVAILABLE,
    CLOUD_NOT_CONFIGURED,
    FILE_TOO_LARGE,
    IO_ERROR
}

sealed interface BackupResult<out T> {
    data class Success<T>(val data: T) : BackupResult<T>
    data class Error(val error: BackupError, val detail: String? = null) : BackupResult<Nothing>
}

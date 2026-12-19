package com.omkar.dairy.domain.repository

import android.app.Activity
import android.content.Intent
import android.net.Uri
import com.omkar.dairy.data.backup.DriveAuthResolution
import com.omkar.dairy.domain.model.BackupFrequency
import com.omkar.dairy.domain.model.BackupHeaderPreview
import com.omkar.dairy.domain.model.BackupLocation
import com.omkar.dairy.domain.model.BackupRecord
import com.omkar.dairy.domain.model.BackupResult
import com.omkar.dairy.domain.model.BackupSettingsState
import com.omkar.dairy.domain.model.BackupType
import com.omkar.dairy.domain.model.RemoteBackupItem
import com.omkar.dairy.domain.model.RestoreExecutionSummary
import com.omkar.dairy.domain.model.RestoreHistoryItem
import kotlinx.coroutines.flow.Flow

interface BackupRepository {
    fun observeBackupHistory(): Flow<List<BackupRecord>>
    fun observeBackupSettings(): Flow<BackupSettingsState>
    fun observeLatestSuccessfulBackup(): Flow<BackupRecord?>
    fun observePendingBackups(): Flow<List<BackupRecord>>
    fun observeRestoreHistory(): Flow<List<RestoreHistoryItem>>

    suspend fun getRecoveryPassphrase(): String?
    suspend fun saveRecoveryPassphrase(passphrase: String, hint: String?): BackupResult<Unit>

    suspend fun createLocalBackup(
        backupType: BackupType = BackupType.MANUAL,
        safUri: Uri? = null,
        passphraseOverride: String? = null,
        onProgress: (Float) -> Unit = {}
    ): BackupResult<BackupRecord>

    suspend fun backupToGoogleDrive(
        accessToken: String,
        backupType: BackupType = BackupType.MANUAL,
        onProgress: (Float) -> Unit = {}
    ): BackupResult<BackupRecord>

    suspend fun backupToFirebase(
        backupType: BackupType = BackupType.MANUAL,
        onProgress: (Float) -> Unit = {}
    ): BackupResult<BackupRecord>

    suspend fun backupNow(
        driveAccessToken: String? = null,
        onProgress: (Float) -> Unit = {}
    ): BackupResult<List<BackupRecord>>

    suspend fun authorizeGoogleDrive(): DriveAuthResolution
    suspend fun completeGoogleDriveConsent(resultIntent: Intent?): BackupResult<String>
    suspend fun disconnectGoogleDrive()

    suspend fun connectFirebaseAccount(activity: Activity): BackupResult<String>
    suspend fun disconnectFirebaseAccount()

    suspend fun listGoogleDriveBackups(accessToken: String): BackupResult<List<RemoteBackupItem>>
    suspend fun downloadGoogleDriveBackup(
        accessToken: String,
        remoteFileId: String,
        onProgress: (Float) -> Unit = {}
    ): BackupResult<ByteArray>

    suspend fun listFirebaseBackups(): BackupResult<List<RemoteBackupItem>>
    suspend fun downloadFirebaseBackup(
        storagePath: String,
        onProgress: (Float) -> Unit = {}
    ): BackupResult<ByteArray>

    suspend fun readLocalBackupBytes(pathOrUriString: String): BackupResult<ByteArray>
    suspend fun readSafBackupBytes(uri: Uri): BackupResult<Pair<String, ByteArray>>

    suspend fun inspectBackupBytes(
        rawBytes: ByteArray,
        location: BackupLocation,
        fileName: String
    ): BackupResult<BackupHeaderPreview>

    suspend fun restoreFromBackupBytes(
        rawBytes: ByteArray,
        sourceLocation: BackupLocation,
        sourceFileName: String,
        passphrase: String,
        allowDuplicateRestore: Boolean = false,
        onProgress: (Float) -> Unit = {}
    ): BackupResult<RestoreExecutionSummary>

    suspend fun retryBackupUpload(
        backupId: String,
        driveAccessToken: String? = null,
        onProgress: (Float) -> Unit = {}
    ): BackupResult<BackupRecord>

    suspend fun retryEligiblePendingCloudBackups(
        driveAccessToken: String? = null
    ): BackupResult<Int>

    suspend fun getValidStoredDriveToken(): String?
    suspend fun clearStoredDriveToken()

    suspend fun updateBackupSettings(
        autoBackupEnabled: Boolean,
        frequency: BackupFrequency,
        googleDriveEnabled: Boolean,
        firebaseEnabled: Boolean,
        wifiOnly: Boolean,
        backupReminderEnabled: Boolean
    ): BackupSettingsState
}

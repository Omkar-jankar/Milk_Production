package com.omkar.dairy.data.repository

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.room.withTransaction
import com.omkar.dairy.data.audit.AuditRecorder
import com.omkar.dairy.data.backup.BackupEncryptionService
import com.omkar.dairy.data.backup.BackupPreferences
import com.omkar.dairy.data.backup.BackupScheduler
import com.omkar.dairy.data.backup.BackupSnapshotSerializer
import com.omkar.dairy.data.backup.DriveAuthResolution
import com.omkar.dairy.data.backup.FirebaseBackupService
import com.omkar.dairy.data.backup.GoogleDriveBackupService
import com.omkar.dairy.data.backup.LocalBackupService
import com.omkar.dairy.data.entity.ApplicationActivityEntity
import com.omkar.dairy.data.entity.BackupRecordEntity
import com.omkar.dairy.data.entity.RestoreHistoryEntity
import com.omkar.dairy.data.local.OmkarDairyDatabase
import com.omkar.dairy.data.local.SessionPreferences
import com.omkar.dairy.data.sync.SyncQueueEnqueuer
import com.omkar.dairy.data.sync.SyncScheduler
import com.omkar.dairy.domain.model.AuditActionType
import com.omkar.dairy.domain.model.AuditModule
import com.omkar.dairy.domain.model.BackupError
import com.omkar.dairy.domain.model.BackupFrequency
import com.omkar.dairy.domain.model.BackupHeaderPreview
import com.omkar.dairy.domain.model.BackupLocation
import com.omkar.dairy.domain.model.BackupRecord
import com.omkar.dairy.domain.model.BackupResult
import com.omkar.dairy.domain.model.BackupSettingsState
import com.omkar.dairy.domain.model.BackupStatus
import com.omkar.dairy.domain.model.BackupType
import com.omkar.dairy.domain.model.RemoteBackupItem
import com.omkar.dairy.domain.model.RestoreExecutionSummary
import com.omkar.dairy.domain.model.RestoreHistoryItem
import com.omkar.dairy.domain.model.RestoreOutcomeStatus
import com.omkar.dairy.domain.repository.BackupRepository
import com.omkar.dairy.utils.ConnectivityMonitor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

class BackupRepositoryImpl(
    private val context: Context,
    private val database: OmkarDairyDatabase,
    private val backupPreferences: BackupPreferences,
    private val localBackupService: LocalBackupService,
    private val googleDriveBackupService: GoogleDriveBackupService,
    private val firebaseBackupService: FirebaseBackupService,
    private val connectivityMonitor: ConnectivityMonitor,
    private val sessionPreferences: SessionPreferences? = null
) : BackupRepository {

    private val backupDao = database.backupDao()
    private val securityDao = database.phase15SecurityDao()

    override fun observeBackupHistory(): Flow<List<BackupRecord>> =
        backupDao.observeAllBackups().map { list -> list.map { it.toDomain() } }

    override fun observeBackupSettings(): Flow<BackupSettingsState> =
        backupPreferences.settingsFlow

    override fun observeLatestSuccessfulBackup(): Flow<BackupRecord?> =
        backupDao.observeLatestSuccessfulBackup().map { it?.toDomain() }

    override fun observePendingBackups(): Flow<List<BackupRecord>> =
        backupDao.observePendingBackups().map { list -> list.map { it.toDomain() } }

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observeRestoreHistory(): Flow<List<RestoreHistoryItem>> {
        val sp = sessionPreferences
        if (sp == null) {
            return securityDao.observeRestoreHistory(50).map { list -> list.map { it.toDomain() } }
        }
        return sp.sessionStateFlow.flatMapLatest { session ->
            val scopeDairy = if (session.role == com.omkar.dairy.domain.model.SessionRole.ADMIN) {
                null
            } else {
                session.activeDairyId
            }
            securityDao.observeRestoreHistoryForScope(scopeDairy, 50).map { list ->
                list.map { it.toDomain() }
            }
        }
    }

    override suspend fun getRecoveryPassphrase(): String? =
        backupPreferences.getRecoveryPassphrase()

    override suspend fun saveRecoveryPassphrase(passphrase: String, hint: String?): BackupResult<Unit> {
        if (passphrase.length < BackupEncryptionService.MIN_PASSPHRASE_LENGTH) {
            return BackupResult.Error(BackupError.PASSPHRASE_TOO_SHORT)
        }
        backupPreferences.saveRecoveryPassphrase(passphrase, hint)
        return BackupResult.Success(Unit)
    }

    override suspend fun createLocalBackup(
        backupType: BackupType,
        safUri: Uri?,
        passphraseOverride: String?,
        onProgress: (Float) -> Unit
    ): BackupResult<BackupRecord> = withContext(Dispatchers.IO) {
        val passphrase = passphraseOverride ?: backupPreferences.getRecoveryPassphrase()
        if (passphrase.isNullOrBlank()) {
            return@withContext BackupResult.Error(BackupError.PASSPHRASE_NOT_SET)
        }

        val now = System.currentTimeMillis()
        val backupId = buildBackupId(now)
        val prefix = if (backupType == BackupType.PRE_RESTORE_SAFETY) "omkar_safety_" else "omkar_backup_"
        val fileName = "${prefix}${backupId}.omkarbak"
        val (dateStr, timeStr) = formatDateAndTime(now)

        onProgress(0.15f)
        val snapshot = BackupSnapshotSerializer.exportSnapshot(database, now)
        onProgress(0.45f)

        val encrypted = BackupEncryptionService.encryptBackup(
            plaintextJson = snapshot.jsonString,
            passphrase = passphrase,
            backupId = backupId,
            createdAtMillis = now,
            schemaVersion = snapshot.schemaVersion,
            recordCountSummary = snapshot.recordCountSummary
        )
        val (encryptedBytes, sha256) = when (encrypted) {
            is BackupResult.Success -> encrypted.data
            is BackupResult.Error -> return@withContext encrypted
        }
        onProgress(0.75f)

        val internalResult = localBackupService.writeInternalBackup(fileName, encryptedBytes)
        val internalPath = (internalResult as? BackupResult.Success)?.data?.absolutePath

        var finalError: String? = (internalResult as? BackupResult.Error)?.detail
        var finalUriOrPath: String? = internalPath

        if (safUri != null) {
            when (val safRes = localBackupService.exportToSafUri(safUri, encryptedBytes)) {
                is BackupResult.Success -> finalUriOrPath = safUri.toString()
                is BackupResult.Error -> finalError = safRes.detail ?: safRes.error.name
            }
        }

        val succeeded = internalResult is BackupResult.Success && (safUri == null || finalError == null)
        val status = if (succeeded) BackupStatus.SUCCESSFUL else BackupStatus.FAILED

        val entity = BackupRecordEntity(
            backupId = backupId,
            createdAtMillis = now,
            backupDate = dateStr,
            backupTime = timeStr,
            location = BackupLocation.LOCAL.name,
            backupType = backupType.name,
            fileName = fileName,
            localUriOrPath = finalUriOrPath,
            remoteFileId = null,
            fileSizeBytes = encryptedBytes.size.toLong(),
            formatVersion = BackupEncryptionService.CURRENT_FORMAT_VERSION,
            schemaVersion = snapshot.schemaVersion,
            sha256Checksum = sha256,
            status = status.name,
            errorDetails = finalError,
            recordCountSummary = snapshot.recordCountSummary,
            updatedAtMillis = System.currentTimeMillis()
        )
        backupDao.upsertBackup(entity)

        if (succeeded) {
            updateAppSettingsBackupTimestamps(
                localAt = now,
                cloudAt = null,
                cloudStatus = null
            )
            backupPreferences.recordBackupOutcome(
                timestampMillis = now,
                location = BackupLocation.LOCAL,
                sizeBytes = encryptedBytes.size.toLong(),
                status = BackupStatus.SUCCESSFUL,
                pendingCloudSync = backupPreferences.getSettings().pendingCloudSync
            )
            logActivity(
                action = if (backupType == BackupType.PRE_RESTORE_SAFETY) "SAFETY_BACKUP" else "LOCAL_BACKUP",
                description = "Encrypted local backup created ($fileName, ${encryptedBytes.size} B)"
            )
            recordPhase9BackupAudit(
                action = AuditActionType.BACKUP_CREATED,
                recordId = backupId,
                recordTitle = "$fileName (LOCAL)",
                newValue = AuditRecorder.snapshotJson(
                    mapOf(
                        "backupId" to backupId,
                        "location" to BackupLocation.LOCAL.name,
                        "backupType" to backupType.name,
                        "fileName" to fileName,
                        "fileSizeBytes" to encryptedBytes.size.toLong(),
                        "recordCountSummary" to snapshot.recordCountSummary
                    )
                ),
                diffSummary = "Local ${backupType.name} backup created ($fileName)",
                now = now
            )
            onProgress(1f)
            BackupResult.Success(entity.toDomain())
        } else {
            BackupResult.Error(BackupError.IO_ERROR, finalError)
        }
    }

    override suspend fun backupToGoogleDrive(
        accessToken: String,
        backupType: BackupType,
        onProgress: (Float) -> Unit
    ): BackupResult<BackupRecord> = withContext(Dispatchers.IO) {
        val passphrase = backupPreferences.getRecoveryPassphrase()
            ?: return@withContext BackupResult.Error(BackupError.PASSPHRASE_NOT_SET)

        val now = System.currentTimeMillis()
        val backupId = buildBackupId(now)
        val fileName = "omkar_drive_${backupId}.omkarbak"
        val (dateStr, timeStr) = formatDateAndTime(now)

        onProgress(0.08f)
        val snapshot = BackupSnapshotSerializer.exportSnapshot(database, now)
        val encrypted = BackupEncryptionService.encryptBackup(
            plaintextJson = snapshot.jsonString,
            passphrase = passphrase,
            backupId = backupId,
            createdAtMillis = now,
            schemaVersion = snapshot.schemaVersion,
            recordCountSummary = snapshot.recordCountSummary
        )
        val (encryptedBytes, sha256) = when (encrypted) {
            is BackupResult.Success -> encrypted.data
            is BackupResult.Error -> return@withContext encrypted
        }

        // Write local encrypted mirror first for offline safety
        val localMirror = localBackupService.writeInternalBackup(fileName, encryptedBytes)
        val localPath = (localMirror as? BackupResult.Success)?.data?.absolutePath

        val inProgress = BackupRecordEntity(
            backupId = backupId,
            createdAtMillis = now,
            backupDate = dateStr,
            backupTime = timeStr,
            location = BackupLocation.GOOGLE_DRIVE.name,
            backupType = backupType.name,
            fileName = fileName,
            localUriOrPath = localPath,
            remoteFileId = null,
            fileSizeBytes = encryptedBytes.size.toLong(),
            formatVersion = BackupEncryptionService.CURRENT_FORMAT_VERSION,
            schemaVersion = snapshot.schemaVersion,
            sha256Checksum = sha256,
            status = BackupStatus.IN_PROGRESS.name,
            errorDetails = null,
            recordCountSummary = snapshot.recordCountSummary,
            updatedAtMillis = now
        )
        backupDao.upsertBackup(inProgress)

        if (!connectivityMonitor.isCurrentlyOnline()) {
            val pendingEntity = inProgress.copy(
                status = BackupStatus.PENDING.name,
                errorDetails = "Offline: queued for Google Drive upload",
                updatedAtMillis = System.currentTimeMillis()
            )
            backupDao.upsertBackup(pendingEntity)
            backupPreferences.setPendingCloudSync(true)
            return@withContext BackupResult.Error(BackupError.NETWORK_UNAVAILABLE, pendingEntity.errorDetails)
        }

        val uploadRes = googleDriveBackupService.uploadEncryptedBackup(
            accessToken = accessToken,
            fileName = fileName,
            backupId = backupId,
            sha256Checksum = sha256,
            formatVersion = BackupEncryptionService.CURRENT_FORMAT_VERSION,
            schemaVersion = snapshot.schemaVersion,
            recordCountSummary = snapshot.recordCountSummary,
            createdAtMillis = now,
            encryptedBytes = encryptedBytes,
            onProgress = { p -> onProgress(0.15f + 0.85f * p) }
        )

        when (uploadRes) {
            is BackupResult.Success -> {
                val successEntity = inProgress.copy(
                    remoteFileId = uploadRes.data,
                    status = BackupStatus.SUCCESSFUL.name,
                    errorDetails = null,
                    updatedAtMillis = System.currentTimeMillis()
                )
                backupDao.upsertBackup(successEntity)
                updateAppSettingsBackupTimestamps(
                    localAt = now,
                    cloudAt = now,
                    cloudStatus = "Google Drive: Successful"
                )
                backupPreferences.recordBackupOutcome(
                    timestampMillis = now,
                    location = BackupLocation.GOOGLE_DRIVE,
                    sizeBytes = encryptedBytes.size.toLong(),
                    status = BackupStatus.SUCCESSFUL,
                    pendingCloudSync = false
                )
                logActivity("GOOGLE_DRIVE_BACKUP", "Encrypted backup uploaded to Google Drive ($fileName)")
                recordPhase9BackupAudit(
                    action = AuditActionType.BACKUP_CREATED,
                    recordId = backupId,
                    recordTitle = "$fileName (GOOGLE_DRIVE)",
                    newValue = AuditRecorder.snapshotJson(
                        mapOf(
                            "backupId" to backupId,
                            "location" to BackupLocation.GOOGLE_DRIVE.name,
                            "backupType" to backupType.name,
                            "fileName" to fileName,
                            "fileSizeBytes" to encryptedBytes.size.toLong(),
                            "recordCountSummary" to snapshot.recordCountSummary
                        )
                    ),
                    diffSummary = "Google Drive backup uploaded ($fileName)",
                    now = now
                )
                BackupResult.Success(successEntity.toDomain())
            }
            is BackupResult.Error -> {
                val failedStatus = if (uploadRes.error == BackupError.NETWORK_UNAVAILABLE) {
                    BackupStatus.PENDING
                } else {
                    BackupStatus.FAILED
                }
                val failedEntity = inProgress.copy(
                    status = failedStatus.name,
                    errorDetails = uploadRes.detail ?: uploadRes.error.name,
                    updatedAtMillis = System.currentTimeMillis()
                )
                backupDao.upsertBackup(failedEntity)
                backupPreferences.recordBackupOutcome(
                    timestampMillis = null,
                    location = BackupLocation.GOOGLE_DRIVE,
                    sizeBytes = encryptedBytes.size.toLong(),
                    status = failedStatus,
                    pendingCloudSync = failedStatus == BackupStatus.PENDING
                )
                uploadRes
            }
        }
    }

    override suspend fun backupToFirebase(
        backupType: BackupType,
        onProgress: (Float) -> Unit
    ): BackupResult<BackupRecord> = withContext(Dispatchers.IO) {
        val passphrase = backupPreferences.getRecoveryPassphrase()
            ?: return@withContext BackupResult.Error(BackupError.PASSPHRASE_NOT_SET)

        val now = System.currentTimeMillis()
        val backupId = buildBackupId(now)
        val fileName = "omkar_firebase_${backupId}.omkarbak"
        val (dateStr, timeStr) = formatDateAndTime(now)

        onProgress(0.08f)
        val snapshot = BackupSnapshotSerializer.exportSnapshot(database, now)
        val encrypted = BackupEncryptionService.encryptBackup(
            plaintextJson = snapshot.jsonString,
            passphrase = passphrase,
            backupId = backupId,
            createdAtMillis = now,
            schemaVersion = snapshot.schemaVersion,
            recordCountSummary = snapshot.recordCountSummary
        )
        val (encryptedBytes, sha256) = when (encrypted) {
            is BackupResult.Success -> encrypted.data
            is BackupResult.Error -> return@withContext encrypted
        }

        val localMirror = localBackupService.writeInternalBackup(fileName, encryptedBytes)
        val localPath = (localMirror as? BackupResult.Success)?.data?.absolutePath

        val inProgress = BackupRecordEntity(
            backupId = backupId,
            createdAtMillis = now,
            backupDate = dateStr,
            backupTime = timeStr,
            location = BackupLocation.FIREBASE.name,
            backupType = backupType.name,
            fileName = fileName,
            localUriOrPath = localPath,
            remoteFileId = null,
            fileSizeBytes = encryptedBytes.size.toLong(),
            formatVersion = BackupEncryptionService.CURRENT_FORMAT_VERSION,
            schemaVersion = snapshot.schemaVersion,
            sha256Checksum = sha256,
            status = BackupStatus.IN_PROGRESS.name,
            errorDetails = null,
            recordCountSummary = snapshot.recordCountSummary,
            updatedAtMillis = now
        )
        backupDao.upsertBackup(inProgress)

        if (!connectivityMonitor.isCurrentlyOnline()) {
            val pendingEntity = inProgress.copy(
                status = BackupStatus.PENDING.name,
                errorDetails = "Offline: queued for Firebase Cloud Storage",
                updatedAtMillis = System.currentTimeMillis()
            )
            backupDao.upsertBackup(pendingEntity)
            backupPreferences.setPendingCloudSync(true)
            return@withContext BackupResult.Error(BackupError.NETWORK_UNAVAILABLE, pendingEntity.errorDetails)
        }

        val uploadRes = firebaseBackupService.uploadEncryptedBackup(
            backupId = backupId,
            fileName = fileName,
            backupType = backupType,
            sha256Checksum = sha256,
            formatVersion = BackupEncryptionService.CURRENT_FORMAT_VERSION,
            schemaVersion = snapshot.schemaVersion,
            recordCountSummary = snapshot.recordCountSummary,
            createdAtMillis = now,
            encryptedBytes = encryptedBytes,
            onProgress = { p -> onProgress(0.15f + 0.85f * p) }
        )

        when (uploadRes) {
            is BackupResult.Success -> {
                val successEntity = inProgress.copy(
                    remoteFileId = uploadRes.data,
                    status = BackupStatus.SUCCESSFUL.name,
                    errorDetails = null,
                    updatedAtMillis = System.currentTimeMillis()
                )
                backupDao.upsertBackup(successEntity)
                updateAppSettingsBackupTimestamps(
                    localAt = now,
                    cloudAt = now,
                    cloudStatus = "Firebase: Successful"
                )
                backupPreferences.recordBackupOutcome(
                    timestampMillis = now,
                    location = BackupLocation.FIREBASE,
                    sizeBytes = encryptedBytes.size.toLong(),
                    status = BackupStatus.SUCCESSFUL,
                    pendingCloudSync = false
                )
                logActivity("FIREBASE_BACKUP", "Encrypted backup uploaded to Firebase ($fileName)")
                recordPhase9BackupAudit(
                    action = AuditActionType.BACKUP_CREATED,
                    recordId = backupId,
                    recordTitle = "$fileName (FIREBASE)",
                    newValue = AuditRecorder.snapshotJson(
                        mapOf(
                            "backupId" to backupId,
                            "location" to BackupLocation.FIREBASE.name,
                            "backupType" to backupType.name,
                            "fileName" to fileName,
                            "fileSizeBytes" to encryptedBytes.size.toLong(),
                            "recordCountSummary" to snapshot.recordCountSummary
                        )
                    ),
                    diffSummary = "Firebase backup uploaded ($fileName)",
                    now = now
                )
                BackupResult.Success(successEntity.toDomain())
            }
            is BackupResult.Error -> {
                val nextStatus = if (uploadRes.error == BackupError.NETWORK_UNAVAILABLE) {
                    BackupStatus.PENDING
                } else {
                    BackupStatus.FAILED
                }
                val failedEntity = inProgress.copy(
                    status = nextStatus.name,
                    errorDetails = uploadRes.detail ?: uploadRes.error.name,
                    updatedAtMillis = System.currentTimeMillis()
                )
                backupDao.upsertBackup(failedEntity)
                backupPreferences.recordBackupOutcome(
                    timestampMillis = null,
                    location = BackupLocation.FIREBASE,
                    sizeBytes = encryptedBytes.size.toLong(),
                    status = nextStatus,
                    pendingCloudSync = nextStatus == BackupStatus.PENDING
                )
                uploadRes
            }
        }
    }

    override suspend fun backupNow(
        driveAccessToken: String?,
        onProgress: (Float) -> Unit
    ): BackupResult<List<BackupRecord>> {
        val settings = backupPreferences.getSettings()
        val results = mutableListOf<BackupRecord>()

        val localRes = createLocalBackup(BackupType.MANUAL, null) { p -> onProgress(p * 0.4f) }
        when (localRes) {
            is BackupResult.Success -> results.add(localRes.data)
            is BackupResult.Error -> return localRes
        }

        if (settings.firebaseEnabled) {
            when (val fbRes = backupToFirebase(BackupType.MANUAL) { p -> onProgress(0.4f + p * 0.3f) }) {
                is BackupResult.Success -> results.add(fbRes.data)
                is BackupResult.Error -> {
                    if (!settings.googleDriveEnabled) return fbRes
                }
            }
        }

        if (settings.googleDriveEnabled && !driveAccessToken.isNullOrBlank()) {
            when (val gdRes = backupToGoogleDrive(driveAccessToken, BackupType.MANUAL) { p -> onProgress(0.7f + p * 0.3f) }) {
                is BackupResult.Success -> results.add(gdRes.data)
                is BackupResult.Error -> return gdRes
            }
        }

        onProgress(1f)
        return BackupResult.Success(results)
    }

    override suspend fun authorizeGoogleDrive(): DriveAuthResolution =
        googleDriveBackupService.authorizeSilentlyOrPrompt()

    override suspend fun completeGoogleDriveConsent(resultIntent: Intent?): BackupResult<String> {
        val authRes = googleDriveBackupService.extractTokenFromConsentResult(resultIntent)
        val token = authRes?.accessToken
        if (token.isNullOrBlank()) {
            return BackupResult.Error(BackupError.AUTH_REQUIRED, "Google Drive consent cancelled or denied")
        }
        val email = googleDriveBackupService.fetchAccountEmail(token)
        backupPreferences.setGoogleDriveEnabled(true, email)
        return BackupResult.Success(token)
    }

    override suspend fun disconnectGoogleDrive() {
        backupPreferences.setGoogleDriveEnabled(false, null)
    }

    override suspend fun connectFirebaseAccount(activity: Activity): BackupResult<String> {
        return when (val res = firebaseBackupService.signInWithGoogle(activity)) {
            is BackupResult.Success -> {
                val user = res.data
                backupPreferences.setFirebaseEnabled(true, user.uid, user.email)
                firebaseBackupService.syncBackupSettingsMetadata(backupPreferences.getSettings())
                BackupResult.Success(user.email ?: user.uid)
            }
            is BackupResult.Error -> res
        }
    }

    override suspend fun disconnectFirebaseAccount() {
        firebaseBackupService.signOut()
        backupPreferences.setFirebaseEnabled(false, null, null)
    }

    override suspend fun listGoogleDriveBackups(accessToken: String): BackupResult<List<RemoteBackupItem>> =
        googleDriveBackupService.listBackups(accessToken)

    override suspend fun downloadGoogleDriveBackup(
        accessToken: String,
        remoteFileId: String,
        onProgress: (Float) -> Unit
    ): BackupResult<ByteArray> = googleDriveBackupService.downloadBackup(accessToken, remoteFileId, onProgress)

    override suspend fun listFirebaseBackups(): BackupResult<List<RemoteBackupItem>> =
        firebaseBackupService.listBackups()

    override suspend fun downloadFirebaseBackup(
        storagePath: String,
        onProgress: (Float) -> Unit
    ): BackupResult<ByteArray> = firebaseBackupService.downloadBackup(storagePath, onProgress)

    override suspend fun readLocalBackupBytes(pathOrUriString: String): BackupResult<ByteArray> {
        return if (pathOrUriString.startsWith("content://")) {
            when (val res = localBackupService.readFromSafUri(Uri.parse(pathOrUriString))) {
                is BackupResult.Success -> BackupResult.Success(res.data.second)
                is BackupResult.Error -> res
            }
        } else {
            localBackupService.readInternalBackup(pathOrUriString)
        }
    }

    override suspend fun readSafBackupBytes(uri: Uri): BackupResult<Pair<String, ByteArray>> =
        localBackupService.readFromSafUri(uri)

    override suspend fun inspectBackupBytes(
        rawBytes: ByteArray,
        location: BackupLocation,
        fileName: String
    ): BackupResult<BackupHeaderPreview> {
        return when (val inspected = BackupEncryptionService.inspectEnvelope(rawBytes)) {
            is BackupResult.Success -> {
                val hdr = inspected.data
                val alreadyRestored = backupPreferences.isBackupAlreadyRestored(hdr.backupId, hdr.plaintextSha256)
                BackupResult.Success(
                    BackupHeaderPreview(
                        backupId = hdr.backupId,
                        createdAtMillis = hdr.createdAtMillis,
                        location = location,
                        fileName = fileName,
                        fileSizeBytes = rawBytes.size.toLong(),
                        formatVersion = hdr.formatVersion,
                        schemaVersion = hdr.schemaVersion,
                        plaintextSha256 = hdr.plaintextSha256,
                        recordCountSummary = hdr.recordCountSummary,
                        isCompatible = hdr.formatVersion <= BackupEncryptionService.CURRENT_FORMAT_VERSION &&
                            hdr.schemaVersion <= BackupEncryptionService.CURRENT_DB_SCHEMA_VERSION,
                        isAlreadyRestored = alreadyRestored
                    )
                )
            }
            is BackupResult.Error -> inspected
        }
    }

    override suspend fun restoreFromBackupBytes(
        rawBytes: ByteArray,
        sourceLocation: BackupLocation,
        sourceFileName: String,
        passphrase: String,
        allowDuplicateRestore: Boolean,
        onProgress: (Float) -> Unit
    ): BackupResult<RestoreExecutionSummary> = withContext(Dispatchers.IO) {
        val inspectedHeader = (BackupEncryptionService.inspectEnvelope(rawBytes) as? BackupResult.Success)?.data
        onProgress(0.10f)
        // 1. Decrypt and verify SHA-256 checksum before touching live data
        val decrypted = when (val res = BackupEncryptionService.decryptAndVerify(rawBytes, passphrase)) {
            is BackupResult.Success -> res.data
            is BackupResult.Error -> {
                val status = when (res.error) {
                    BackupError.CHECKSUM_MISMATCH,
                    BackupError.CORRUPTED_FILE,
                    BackupError.INTEGRITY_FAILED -> RestoreOutcomeStatus.REJECTED_TAMPERED
                    else -> RestoreOutcomeStatus.FAILED
                }
                recordRestoreHistoryEntry(
                    backupId = inspectedHeader?.backupId,
                    sourceLocation = sourceLocation,
                    fileName = sourceFileName,
                    formatVersion = inspectedHeader?.formatVersion ?: BackupEncryptionService.CURRENT_FORMAT_VERSION,
                    schemaVersion = inspectedHeader?.schemaVersion ?: BackupEncryptionService.CURRENT_DB_SCHEMA_VERSION,
                    status = status,
                    restoredCount = 0,
                    summaryText = "Restore rejected before modifying data (${res.error.name})",
                    errorDetails = res.detail ?: res.error.name
                )
                return@withContext res
            }
        }
        onProgress(0.30f)

        val hdr = decrypted.header
        // 2. Duplicate restoration guard
        if (!allowDuplicateRestore && backupPreferences.isBackupAlreadyRestored(hdr.backupId, hdr.plaintextSha256)) {
            recordRestoreHistoryEntry(
                backupId = hdr.backupId,
                sourceLocation = sourceLocation,
                fileName = sourceFileName,
                formatVersion = hdr.formatVersion,
                schemaVersion = hdr.schemaVersion,
                status = RestoreOutcomeStatus.FAILED,
                restoredCount = 0,
                summaryText = "Duplicate restore skipped (${hdr.backupId})",
                errorDetails = "Backup ${hdr.backupId} was already restored"
            )
            return@withContext BackupResult.Error(
                BackupError.DUPLICATE_RESTORE,
                "Backup ${hdr.backupId} was already restored"
            )
        }

        // 3. Parse snapshot and validate foreign key closure & schema compatibility
        val parsed = when (val parseRes = BackupSnapshotSerializer.parseAndValidateSnapshot(decrypted.plaintextJson)) {
            is BackupResult.Success -> parseRes.data
            is BackupResult.Error -> {
                val status = if (parseRes.error == BackupError.INTEGRITY_FAILED || parseRes.error == BackupError.CORRUPTED_FILE) {
                    RestoreOutcomeStatus.REJECTED_TAMPERED
                } else {
                    RestoreOutcomeStatus.FAILED
                }
                recordRestoreHistoryEntry(
                    backupId = hdr.backupId,
                    sourceLocation = sourceLocation,
                    fileName = sourceFileName,
                    formatVersion = hdr.formatVersion,
                    schemaVersion = hdr.schemaVersion,
                    status = status,
                    restoredCount = 0,
                    summaryText = "Snapshot validation rejected (${parseRes.error.name})",
                    errorDetails = parseRes.detail ?: parseRes.error.name
                )
                return@withContext parseRes
            }
        }
        onProgress(0.45f)

        // 4. Create automatic PRE_RESTORE_SAFETY backup of the current database before mutating
        val currentPassphrase = backupPreferences.getRecoveryPassphrase() ?: passphrase
        val safetyRes = createLocalBackup(
            backupType = BackupType.PRE_RESTORE_SAFETY,
            safUri = null,
            passphraseOverride = currentPassphrase,
            onProgress = {}
        )
        val safetyBackupId = when (safetyRes) {
            is BackupResult.Success -> safetyRes.data.backupId
            is BackupResult.Error -> {
                recordRestoreHistoryEntry(
                    backupId = hdr.backupId,
                    sourceLocation = sourceLocation,
                    fileName = sourceFileName,
                    formatVersion = hdr.formatVersion,
                    schemaVersion = hdr.schemaVersion,
                    status = RestoreOutcomeStatus.FAILED,
                    restoredCount = 0,
                    summaryText = "Pre-restore safety backup failed",
                    errorDetails = safetyRes.detail ?: safetyRes.error.name
                )
                return@withContext BackupResult.Error(
                    BackupError.IO_ERROR,
                    "Could not create pre-restore safety backup: ${safetyRes.detail ?: safetyRes.error.name}"
                )
            }
        }
        onProgress(0.70f)

        // 5. Execute atomic transactional restore (rolls back cleanly if anything fails)
        val restoredCount = when (val restoreRes = BackupSnapshotSerializer.restoreSnapshotAtomically(database, parsed)) {
            is BackupResult.Success -> restoreRes.data
            is BackupResult.Error -> {
                recordRestoreHistoryEntry(
                    backupId = hdr.backupId,
                    sourceLocation = sourceLocation,
                    fileName = sourceFileName,
                    formatVersion = hdr.formatVersion,
                    schemaVersion = hdr.schemaVersion,
                    status = RestoreOutcomeStatus.FAILED,
                    restoredCount = 0,
                    summaryText = "Transactional restore failed (${restoreRes.error.name})",
                    errorDetails = restoreRes.detail ?: restoreRes.error.name
                )
                return@withContext restoreRes
            }
        }
        onProgress(0.90f)

        // 6. Mark signature restored & record activity inside restored DB
        val restoredAt = System.currentTimeMillis()
        backupPreferences.markBackupRestored(hdr.backupId, hdr.plaintextSha256)
        logActivity(
            action = "BACKUP_RESTORED",
            description = "Database restored from ${sourceLocation.name} ($sourceFileName, $restoredCount records)"
        )
        recordPhase9BackupAudit(
            action = AuditActionType.BACKUP_RESTORED,
            recordId = hdr.backupId,
            recordTitle = "$sourceFileName (${sourceLocation.name})",
            newValue = AuditRecorder.snapshotJson(
                mapOf(
                    "backupId" to hdr.backupId,
                    "sourceLocation" to sourceLocation.name,
                    "sourceFileName" to sourceFileName,
                    "safetyBackupId" to safetyBackupId,
                    "totalRecordsRestored" to restoredCount
                )
            ),
            diffSummary = "Restored $restoredCount records from ${sourceLocation.name} ($sourceFileName)",
            now = restoredAt
        )
        recordRestoreHistoryEntry(
            backupId = hdr.backupId,
            sourceLocation = sourceLocation,
            fileName = sourceFileName,
            formatVersion = hdr.formatVersion,
            schemaVersion = hdr.schemaVersion,
            status = RestoreOutcomeStatus.SUCCESS,
            restoredCount = restoredCount,
            summaryText = hdr.recordCountSummary.ifBlank { "$restoredCount records restored" },
            errorDetails = null,
            restoredAtMillis = restoredAt
        )
        onProgress(1f)

        BackupResult.Success(
            RestoreExecutionSummary(
                backupId = hdr.backupId,
                safetyBackupId = safetyBackupId,
                totalRecordsRestored = restoredCount,
                restoredAtMillis = restoredAt
            )
        )
    }

    override suspend fun updateBackupSettings(
        autoBackupEnabled: Boolean,
        frequency: BackupFrequency,
        googleDriveEnabled: Boolean,
        firebaseEnabled: Boolean,
        wifiOnly: Boolean,
        backupReminderEnabled: Boolean
    ): BackupSettingsState {
        val previous = backupPreferences.getSettings()
        val effectiveFreq = if (autoBackupEnabled && frequency == BackupFrequency.MANUAL_ONLY) {
            BackupFrequency.DAILY
        } else {
            frequency
        }
        val nextScheduled = if (autoBackupEnabled && effectiveFreq != BackupFrequency.MANUAL_ONLY) {
            BackupScheduler.computeNextRunMillis(effectiveFreq)
        } else {
            null
        }
        backupPreferences.updateScheduleSettings(autoBackupEnabled, effectiveFreq, nextScheduled)
        backupPreferences.setGoogleDriveEnabled(googleDriveEnabled)
        backupPreferences.setFirebaseEnabled(firebaseEnabled)
        backupPreferences.setWifiOnly(wifiOnly)
        backupPreferences.setBackupReminderEnabled(backupReminderEnabled)

        BackupScheduler.applySchedule(
            context = context,
            autoBackupEnabled = autoBackupEnabled,
            frequency = effectiveFreq,
            wifiOnly = wifiOnly,
            requiresCloudNetwork = googleDriveEnabled || firebaseEnabled
        )

        val updated = backupPreferences.getSettings()
        if (updated.firebaseEnabled && firebaseBackupService.getCurrentUser() != null) {
            firebaseBackupService.syncBackupSettingsMetadata(updated)
        }
        val prevMap = mapOf(
            "autoBackupEnabled" to previous.autoBackupEnabled,
            "frequency" to previous.frequency.name,
            "googleDriveEnabled" to previous.googleDriveEnabled,
            "firebaseEnabled" to previous.firebaseEnabled,
            "wifiOnly" to previous.wifiOnly,
            "backupReminderEnabled" to previous.backupReminderEnabled
        )
        val nextMap = mapOf(
            "autoBackupEnabled" to updated.autoBackupEnabled,
            "frequency" to updated.frequency.name,
            "googleDriveEnabled" to updated.googleDriveEnabled,
            "firebaseEnabled" to updated.firebaseEnabled,
            "wifiOnly" to updated.wifiOnly,
            "backupReminderEnabled" to updated.backupReminderEnabled
        )
        val diffs = AuditRecorder.computeFieldDiffs(prevMap, nextMap)
        if (diffs.isNotEmpty()) {
            recordPhase9BackupAudit(
                action = AuditActionType.IMPORTANT_SETTINGS_UPDATED,
                recordId = "BACKUP_SETTINGS",
                recordTitle = "Backup Schedule & Destinations",
                previousValue = AuditRecorder.snapshotJson(prevMap),
                newValue = AuditRecorder.snapshotJson(nextMap),
                diffSummary = AuditRecorder.formatDiffSummary(diffs, "Backup settings updated"),
                module = AuditModule.SETTINGS,
                now = System.currentTimeMillis()
            )
        }
        return updated
    }

    private suspend fun updateAppSettingsBackupTimestamps(
        localAt: Long?,
        cloudAt: Long?,
        cloudStatus: String?
    ) {
        val current = database.appSettingsDao().getSettings() ?: return
        val now = System.currentTimeMillis()
        database.appSettingsDao().upsertSettings(
            current.copy(
                lastLocalBackupAt = localAt ?: current.lastLocalBackupAt,
                lastCloudBackupAt = cloudAt ?: current.lastCloudBackupAt,
                cloudBackupStatus = cloudStatus ?: current.cloudBackupStatus,
                updatedAt = now
            )
        )
    }

    private suspend fun logActivity(action: String, description: String) {
        runCatching {
            database.applicationActivityDao().insertActivity(
                ApplicationActivityEntity(
                    action = action,
                    description = description,
                    createdAt = System.currentTimeMillis()
                )
            )
        }
    }

    private suspend fun recordPhase9BackupAudit(
        action: AuditActionType,
        recordId: String,
        recordTitle: String,
        previousValue: String? = null,
        newValue: String? = null,
        diffSummary: String,
        module: AuditModule = AuditModule.BACKUP,
        now: Long = System.currentTimeMillis()
    ) {
        runCatching {
            database.withTransaction {
                val auditEntry = AuditRecorder.recordInTransaction(
                    database = database,
                    module = module,
                    action = action,
                    recordId = recordId,
                    recordTitle = recordTitle,
                    previousValue = previousValue,
                    newValue = newValue,
                    diffSummary = diffSummary,
                    createdAtMillis = now
                )
                SyncQueueEnqueuer.enqueueAuditHistory(database, auditEntry, now)
            }
            SyncScheduler.enqueueImmediateSync(context)
        }
    }

    private fun buildBackupId(nowMillis: Long): String {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(nowMillis))
        val suffix = UUID.randomUUID().toString().take(6).uppercase(Locale.US)
        return "BAK_${stamp}_$suffix"
    }

    private fun formatDateAndTime(nowMillis: Long): Pair<String, String> {
        val d = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(nowMillis))
        val t = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(nowMillis))
        return d to t
    }

    private fun BackupRecordEntity.toDomain(): BackupRecord = BackupRecord(
        backupId = backupId,
        createdAtMillis = createdAtMillis,
        backupDate = backupDate,
        backupTime = backupTime,
        location = BackupLocation.fromName(location),
        backupType = BackupType.fromName(backupType),
        fileName = fileName,
        localUriOrPath = localUriOrPath,
        remoteFileId = remoteFileId,
        fileSizeBytes = fileSizeBytes,
        formatVersion = formatVersion,
        schemaVersion = schemaVersion,
        sha256Checksum = sha256Checksum,
        status = BackupStatus.fromName(status),
        errorDetails = errorDetails,
        recordCountSummary = recordCountSummary,
        updatedAtMillis = updatedAtMillis
    )

    private suspend fun recordRestoreHistoryEntry(
        backupId: String?,
        sourceLocation: BackupLocation,
        fileName: String,
        formatVersion: Int,
        schemaVersion: Int,
        status: RestoreOutcomeStatus,
        restoredCount: Int,
        summaryText: String,
        errorDetails: String?,
        restoredAtMillis: Long = System.currentTimeMillis()
    ) {
        runCatching {
            val session = sessionPreferences?.getSession()
            val ownerId = session?.activeOwnerId
            val dairyId = session?.activeDairyId
            val actor = session?.actorDisplayName?.takeIf { it.isNotBlank() }
                ?: database.ownerDao().getPrimaryOwner()?.ownerName
                ?: "Dairy Owner"
            securityDao.insertRestoreHistory(
                RestoreHistoryEntity(
                    backupId = backupId,
                    sourceLocation = sourceLocation.name,
                    fileName = fileName,
                    formatVersion = formatVersion,
                    schemaVersion = schemaVersion,
                    status = status.name,
                    restoredRecordCount = restoredCount,
                    summaryText = summaryText,
                    errorDetails = errorDetails,
                    performedBy = actor,
                    ownerId = ownerId,
                    dairyId = dairyId,
                    restoredAtMillis = restoredAtMillis
                )
            )
        }
    }

    private fun RestoreHistoryEntity.toDomain(): RestoreHistoryItem = RestoreHistoryItem(
        restoreId = restoreId,
        backupId = backupId,
        sourceLocation = BackupLocation.fromName(sourceLocation),
        fileName = fileName,
        formatVersion = formatVersion,
        schemaVersion = schemaVersion,
        status = RestoreOutcomeStatus.fromCode(status),
        restoredRecordCount = restoredRecordCount,
        summaryText = summaryText,
        errorDetails = errorDetails,
        performedBy = performedBy,
        restoredAtMillis = restoredAtMillis
    )
}

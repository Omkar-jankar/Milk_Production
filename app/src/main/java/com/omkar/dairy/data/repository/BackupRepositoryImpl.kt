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
import com.omkar.dairy.data.security.SecurityCoordinator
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
import com.omkar.dairy.domain.model.BackupScopeMode
import com.omkar.dairy.domain.model.BackupSettingsState
import com.omkar.dairy.domain.model.BackupStatus
import com.omkar.dairy.domain.model.BackupType
import com.omkar.dairy.domain.model.RemoteBackupItem
import com.omkar.dairy.domain.model.RestoreExecutionSummary
import com.omkar.dairy.domain.model.RestoreHistoryItem
import com.omkar.dairy.domain.model.RestoreOutcomeStatus
import com.omkar.dairy.domain.model.SessionRole
import com.omkar.dairy.domain.model.TenantBackupScope
import com.omkar.dairy.domain.repository.BackupRepository
import com.omkar.dairy.utils.ConnectivityMonitor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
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

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observeBackupHistory(): Flow<List<BackupRecord>> {
        val sp = sessionPreferences ?: return backupDao.observeAllBackups().map { list -> list.map { it.toDomain() } }
        return sp.sessionStateFlow.flatMapLatest { session ->
            val scope = resolveScopeFromSession(session)
                ?: return@flatMapLatest flowOf(emptyList())
            backupDao.observeBackupsForPrefix(scope.filePrefix).map { list -> list.map { it.toDomain() } }
        }
    }

    override fun observeBackupSettings(): Flow<BackupSettingsState> =
        backupPreferences.settingsFlow

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observeLatestSuccessfulBackup(): Flow<BackupRecord?> {
        val sp = sessionPreferences ?: return backupDao.observeLatestSuccessfulBackup().map { it?.toDomain() }
        return sp.sessionStateFlow.flatMapLatest { session ->
            val scope = resolveScopeFromSession(session) ?: return@flatMapLatest flowOf(null)
            backupDao.observeLatestSuccessfulBackupForPrefix(scope.filePrefix).map { it?.toDomain() }
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observePendingBackups(): Flow<List<BackupRecord>> {
        val sp = sessionPreferences ?: return backupDao.observePendingBackups().map { list -> list.map { it.toDomain() } }
        return sp.sessionStateFlow.flatMapLatest { session ->
            val scope = resolveScopeFromSession(session) ?: return@flatMapLatest flowOf(emptyList())
            backupDao.observePendingBackupsForPrefix(scope.filePrefix).map { list -> list.map { it.toDomain() } }
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observeRestoreHistory(): Flow<List<RestoreHistoryItem>> {
        val sp = sessionPreferences
            ?: return securityDao.observeRestoreHistory(50).map { list -> list.map { it.toDomain() } }
        return sp.sessionStateFlow.flatMapLatest { session ->
            val scopeDairy = when {
                !session.isLoggedIn -> return@flatMapLatest flowOf(emptyList())
                session.role == SessionRole.ADMIN -> null
                session.role == SessionRole.OWNER -> session.dairyId
                else -> return@flatMapLatest flowOf(emptyList())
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
        val scope = resolveAuthorizedScope()
        if (sessionPreferences != null && scope == null) {
            return BackupResult.Error(BackupError.ACCESS_DENIED, "Authorized Owner or Admin session required")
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
        val scope = resolveAuthorizedScope()
        if (sessionPreferences != null && scope == null) {
            return@withContext BackupResult.Error(
                BackupError.ACCESS_DENIED,
                "Authorized Owner or Admin session required for backup"
            )
        }

        val passphrase = passphraseOverride ?: backupPreferences.getRecoveryPassphrase()
        if (passphrase.isNullOrBlank()) {
            return@withContext BackupResult.Error(BackupError.PASSPHRASE_NOT_SET)
        }

        val now = System.currentTimeMillis()
        val backupId = buildBackupId(now)
        val kindPrefix = if (backupType == BackupType.PRE_RESTORE_SAFETY) "omkar_safety_" else "omkar_backup_"
        val fileName = "${scope?.filePrefix.orEmpty()}${kindPrefix}${backupId}.omkarbak"
        val (dateStr, timeStr) = formatDateAndTime(now)

        onProgress(0.15f)
        val snapshot = exportSnapshotForScope(scope, now)
        val exported = when (snapshot) {
            is BackupResult.Success -> snapshot.data
            is BackupResult.Error -> return@withContext snapshot
        }
        onProgress(0.45f)

        val encrypted = BackupEncryptionService.encryptBackup(
            plaintextJson = exported.jsonString,
            passphrase = passphrase,
            backupId = backupId,
            createdAtMillis = now,
            schemaVersion = exported.schemaVersion,
            recordCountSummary = exported.recordCountSummary,
            backupScope = exported.backupScope,
            ownerId = exported.ownerId,
            dairyId = exported.dairyId
        )
        val (encryptedBytes, sha256) = when (encrypted) {
            is BackupResult.Success -> encrypted.data
            is BackupResult.Error -> return@withContext encrypted
        }
        onProgress(0.75f)

        val internalResult = localBackupService.writeInternalBackup(
            fileName = fileName,
            encryptedBytes = encryptedBytes,
            scopeDirName = scope?.localDirName
        )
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
            schemaVersion = exported.schemaVersion,
            sha256Checksum = sha256,
            status = status.name,
            errorDetails = finalError,
            recordCountSummary = exported.recordCountSummary,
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
                        "backupScope" to exported.backupScope,
                        "fileName" to fileName,
                        "fileSizeBytes" to encryptedBytes.size.toLong(),
                        "recordCountSummary" to exported.recordCountSummary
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
        val scope = resolveAuthorizedScope()
        if (sessionPreferences != null && scope == null) {
            return@withContext BackupResult.Error(
                BackupError.ACCESS_DENIED,
                "Authorized Owner or Admin session required for Google Drive backup"
            )
        }
        val passphrase = backupPreferences.getRecoveryPassphrase()
            ?: return@withContext BackupResult.Error(BackupError.PASSPHRASE_NOT_SET)

        val now = System.currentTimeMillis()
        val backupId = buildBackupId(now)
        val fileName = "${scope?.filePrefix.orEmpty()}omkar_drive_${backupId}.omkarbak"
        val (dateStr, timeStr) = formatDateAndTime(now)

        onProgress(0.08f)
        val exported = when (val snapRes = exportSnapshotForScope(scope, now)) {
            is BackupResult.Success -> snapRes.data
            is BackupResult.Error -> return@withContext snapRes
        }
        val encrypted = BackupEncryptionService.encryptBackup(
            plaintextJson = exported.jsonString,
            passphrase = passphrase,
            backupId = backupId,
            createdAtMillis = now,
            schemaVersion = exported.schemaVersion,
            recordCountSummary = exported.recordCountSummary,
            backupScope = exported.backupScope,
            ownerId = exported.ownerId,
            dairyId = exported.dairyId
        )
        val (encryptedBytes, sha256) = when (encrypted) {
            is BackupResult.Success -> encrypted.data
            is BackupResult.Error -> return@withContext encrypted
        }

        // Write local encrypted mirror first for offline safety
        val localMirror = localBackupService.writeInternalBackup(
            fileName = fileName,
            encryptedBytes = encryptedBytes,
            scopeDirName = scope?.localDirName
        )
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
            schemaVersion = exported.schemaVersion,
            sha256Checksum = sha256,
            status = BackupStatus.IN_PROGRESS.name,
            errorDetails = null,
            recordCountSummary = exported.recordCountSummary,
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

        // Duplicate-upload guard: reuse existing remoteFileId if an identical backup is already in Drive
        val existingRemoteId = if (scope != null) {
            val localDup = backupDao.findUploadedDuplicate(
                location = BackupLocation.GOOGLE_DRIVE.name,
                sha256Checksum = sha256,
                filePrefix = scope.filePrefix
            )
            if (localDup?.remoteFileId != null) {
                localDup.remoteFileId
            } else {
                when (val remoteDup = googleDriveBackupService.findExistingBackup(accessToken, scope, backupId, sha256)) {
                    is BackupResult.Success -> remoteDup.data
                    is BackupResult.Error -> {
                        if (remoteDup.error == BackupError.AUTH_EXPIRED) {
                            backupPreferences.clearGoogleDriveToken()
                            return@withContext markDriveUploadFailure(inProgress, encryptedBytes.size.toLong(), remoteDup)
                        }
                        null
                    }
                }
            }
        } else null

        val uploadRes: BackupResult<String> = if (!existingRemoteId.isNullOrBlank()) {
            onProgress(1f)
            BackupResult.Success(existingRemoteId)
        } else {
            googleDriveBackupService.uploadEncryptedBackup(
                accessToken = accessToken,
                fileName = fileName,
                backupId = backupId,
                sha256Checksum = sha256,
                formatVersion = BackupEncryptionService.CURRENT_FORMAT_VERSION,
                schemaVersion = exported.schemaVersion,
                recordCountSummary = exported.recordCountSummary,
                createdAtMillis = now,
                encryptedBytes = encryptedBytes,
                tenantScope = scope,
                onProgress = { p -> onProgress(0.15f + 0.85f * p) }
            )
        }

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
                    pendingCloudSync = hasRemainingPendingCloudBackups(scope)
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
                            "backupScope" to exported.backupScope,
                            "fileName" to fileName,
                            "fileSizeBytes" to encryptedBytes.size.toLong(),
                            "recordCountSummary" to exported.recordCountSummary
                        )
                    ),
                    diffSummary = "Google Drive backup uploaded ($fileName)",
                    now = now
                )
                BackupResult.Success(successEntity.toDomain())
            }
            is BackupResult.Error -> markDriveUploadFailure(inProgress, encryptedBytes.size.toLong(), uploadRes)
        }
    }

    private suspend fun markDriveUploadFailure(
        record: BackupRecordEntity,
        sizeBytes: Long,
        error: BackupResult.Error
    ): BackupResult.Error {
        if (error.error == BackupError.AUTH_EXPIRED) {
            backupPreferences.clearGoogleDriveToken()
        }
        val failedStatus = if (error.error == BackupError.NETWORK_UNAVAILABLE) {
            BackupStatus.PENDING
        } else {
            BackupStatus.FAILED
        }
        val failedEntity = record.copy(
            status = failedStatus.name,
            errorDetails = error.detail ?: error.error.name,
            updatedAtMillis = System.currentTimeMillis()
        )
        backupDao.upsertBackup(failedEntity)
        backupPreferences.recordBackupOutcome(
            timestampMillis = null,
            location = BackupLocation.GOOGLE_DRIVE,
            sizeBytes = sizeBytes,
            status = failedStatus,
            pendingCloudSync = true
        )
        return error
    }

    override suspend fun backupToFirebase(
        backupType: BackupType,
        onProgress: (Float) -> Unit
    ): BackupResult<BackupRecord> = withContext(Dispatchers.IO) {
        val scope = resolveAuthorizedScope()
        if (sessionPreferences != null && scope == null) {
            return@withContext BackupResult.Error(
                BackupError.ACCESS_DENIED,
                "Authorized Owner or Admin session required for Firebase backup"
            )
        }
        val passphrase = backupPreferences.getRecoveryPassphrase()
            ?: return@withContext BackupResult.Error(BackupError.PASSPHRASE_NOT_SET)

        val now = System.currentTimeMillis()
        val backupId = buildBackupId(now)
        val fileName = "${scope?.filePrefix.orEmpty()}omkar_firebase_${backupId}.omkarbak"
        val (dateStr, timeStr) = formatDateAndTime(now)

        onProgress(0.08f)
        val exported = when (val snapRes = exportSnapshotForScope(scope, now)) {
            is BackupResult.Success -> snapRes.data
            is BackupResult.Error -> return@withContext snapRes
        }
        val encrypted = BackupEncryptionService.encryptBackup(
            plaintextJson = exported.jsonString,
            passphrase = passphrase,
            backupId = backupId,
            createdAtMillis = now,
            schemaVersion = exported.schemaVersion,
            recordCountSummary = exported.recordCountSummary,
            backupScope = exported.backupScope,
            ownerId = exported.ownerId,
            dairyId = exported.dairyId
        )
        val (encryptedBytes, sha256) = when (encrypted) {
            is BackupResult.Success -> encrypted.data
            is BackupResult.Error -> return@withContext encrypted
        }

        val localMirror = localBackupService.writeInternalBackup(
            fileName = fileName,
            encryptedBytes = encryptedBytes,
            scopeDirName = scope?.localDirName
        )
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
            schemaVersion = exported.schemaVersion,
            sha256Checksum = sha256,
            status = BackupStatus.IN_PROGRESS.name,
            errorDetails = null,
            recordCountSummary = exported.recordCountSummary,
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
            schemaVersion = exported.schemaVersion,
            recordCountSummary = exported.recordCountSummary,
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
                    pendingCloudSync = hasRemainingPendingCloudBackups(scope)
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
                            "backupScope" to exported.backupScope,
                            "fileName" to fileName,
                            "fileSizeBytes" to encryptedBytes.size.toLong(),
                            "recordCountSummary" to exported.recordCountSummary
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

        if (settings.googleDriveEnabled) {
            if (driveAccessToken.isNullOrBlank()) {
                return BackupResult.Error(
                    BackupError.AUTH_REQUIRED,
                    "Google Drive backup is enabled but authorization is required. Please reconnect Google Drive."
                )
            }
            when (val gdRes = backupToGoogleDrive(driveAccessToken, BackupType.MANUAL) { p -> onProgress(0.7f + p * 0.3f) }) {
                is BackupResult.Success -> results.add(gdRes.data)
                is BackupResult.Error -> return gdRes
            }
        }

        onProgress(1f)
        return BackupResult.Success(results)
    }

    override suspend fun authorizeGoogleDrive(): DriveAuthResolution {
        val res = googleDriveBackupService.authorizeSilentlyOrPrompt()
        if (res is DriveAuthResolution.Authorized) {
            backupPreferences.saveGoogleDriveToken(res.accessToken)
            if (!res.accountEmail.isNullOrBlank()) {
                val current = backupPreferences.getSettings()
                backupPreferences.setGoogleDriveEnabled(current.googleDriveEnabled, res.accountEmail)
            }
        }
        return res
    }

    override suspend fun completeGoogleDriveConsent(resultIntent: Intent?): BackupResult<String> {
        val token = googleDriveBackupService.extractAccessTokenFromIntent(resultIntent)
        if (token.isNullOrBlank()) {
            return BackupResult.Error(BackupError.AUTH_REQUIRED, "Google Drive consent cancelled or denied")
        }
        val email = googleDriveBackupService.fetchAccountEmail(token)
        backupPreferences.saveGoogleDriveToken(token)
        backupPreferences.setGoogleDriveEnabled(true, email)
        return BackupResult.Success(token)
    }

    override suspend fun disconnectGoogleDrive() {
        val token = backupPreferences.getAnyGoogleDriveTokenForRevoke()
        googleDriveBackupService.revokeAccess(token)
        backupPreferences.clearGoogleDriveToken()
        backupPreferences.setGoogleDriveEnabled(false, null)
    }

    override suspend fun getValidStoredDriveToken(): String? =
        backupPreferences.getValidGoogleDriveToken()?.accessToken

    override suspend fun clearStoredDriveToken() {
        backupPreferences.clearGoogleDriveToken()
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

    override suspend fun listGoogleDriveBackups(accessToken: String): BackupResult<List<RemoteBackupItem>> {
        val scope = resolveAuthorizedScope()
        if (sessionPreferences != null && scope == null) {
            return BackupResult.Error(BackupError.ACCESS_DENIED, "Authorized Owner or Admin session required")
        }
        val res = googleDriveBackupService.listBackups(accessToken, scope)
        if (res is BackupResult.Error && res.error == BackupError.AUTH_EXPIRED) {
            backupPreferences.clearGoogleDriveToken()
        }
        return res
    }

    override suspend fun downloadGoogleDriveBackup(
        accessToken: String,
        remoteFileId: String,
        onProgress: (Float) -> Unit
    ): BackupResult<ByteArray> {
        val res = googleDriveBackupService.downloadBackup(accessToken, remoteFileId, onProgress)
        if (res is BackupResult.Error && res.error == BackupError.AUTH_EXPIRED) {
            backupPreferences.clearGoogleDriveToken()
        }
        return res
    }

    override suspend fun listFirebaseBackups(): BackupResult<List<RemoteBackupItem>> =
        firebaseBackupService.listBackups()

    override suspend fun downloadFirebaseBackup(
        storagePath: String,
        onProgress: (Float) -> Unit
    ): BackupResult<ByteArray> = firebaseBackupService.downloadBackup(storagePath, onProgress)

    override suspend fun readLocalBackupBytes(pathOrUriString: String): BackupResult<ByteArray> {
        val scope = resolveAuthorizedScope()
        return if (pathOrUriString.startsWith("content://")) {
            when (val res = localBackupService.readFromSafUri(Uri.parse(pathOrUriString))) {
                is BackupResult.Success -> BackupResult.Success(res.data.second)
                is BackupResult.Error -> res
            }
        } else {
            localBackupService.readInternalBackup(pathOrUriString, scope?.localDirName)
        }
    }

    override suspend fun readSafBackupBytes(uri: Uri): BackupResult<Pair<String, ByteArray>> =
        localBackupService.readFromSafUri(uri)

    override suspend fun inspectBackupBytes(
        rawBytes: ByteArray,
        location: BackupLocation,
        fileName: String
    ): BackupResult<BackupHeaderPreview> {
        val callerScope = resolveAuthorizedScope()
        if (sessionPreferences != null && callerScope == null) {
            return BackupResult.Error(
                BackupError.ACCESS_DENIED,
                "Authorized Owner or Admin session required to inspect backup"
            )
        }
        return when (val inspected = BackupEncryptionService.inspectEnvelope(rawBytes)) {
            is BackupResult.Success -> {
                val hdr = inspected.data
                if (callerScope?.mode == BackupScopeMode.OWNER_TENANT &&
                    (hdr.backupScope != BackupScopeMode.OWNER_TENANT.name ||
                        hdr.ownerId != callerScope.ownerId ||
                        hdr.dairyId != callerScope.dairyId)
                ) {
                    return BackupResult.Error(
                        BackupError.ACCESS_DENIED,
                        "Cross-tenant or non-owner backup rejected for ownerId=${callerScope.ownerId}/dairyId=${callerScope.dairyId}"
                    )
                }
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
                        isAlreadyRestored = alreadyRestored,
                        backupScope = hdr.backupScope,
                        ownerId = hdr.ownerId,
                        dairyId = hdr.dairyId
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
        val callerScope = resolveAuthorizedScope()
        if (sessionPreferences != null && callerScope == null) {
            recordRestoreHistoryEntry(
                backupId = null,
                sourceLocation = sourceLocation,
                fileName = sourceFileName,
                formatVersion = BackupEncryptionService.CURRENT_FORMAT_VERSION,
                schemaVersion = BackupEncryptionService.CURRENT_DB_SCHEMA_VERSION,
                status = RestoreOutcomeStatus.FAILED,
                restoredCount = 0,
                summaryText = "Restore denied: unauthorized session",
                errorDetails = "Authorized Owner or Admin session required"
            )
            return@withContext BackupResult.Error(
                BackupError.ACCESS_DENIED,
                "Authorized Owner or Admin session required to restore"
            )
        }

        val inspectedHeader = (BackupEncryptionService.inspectEnvelope(rawBytes) as? BackupResult.Success)?.data
        onProgress(0.10f)

        // Pre-check header scope for Owner accounts BEFORE touching live data
        if (callerScope?.mode == BackupScopeMode.OWNER_TENANT && inspectedHeader != null) {
            if (inspectedHeader.backupScope != BackupScopeMode.OWNER_TENANT.name ||
                inspectedHeader.ownerId != callerScope.ownerId ||
                inspectedHeader.dairyId != callerScope.dairyId
            ) {
                val detail = "Cross-tenant or non-owner backup rejected for ownerId=${callerScope.ownerId}/dairyId=${callerScope.dairyId}"
                recordRestoreHistoryEntry(
                    backupId = inspectedHeader.backupId,
                    sourceLocation = sourceLocation,
                    fileName = sourceFileName,
                    formatVersion = inspectedHeader.formatVersion,
                    schemaVersion = inspectedHeader.schemaVersion,
                    status = RestoreOutcomeStatus.REJECTED_TAMPERED,
                    restoredCount = 0,
                    summaryText = "Cross-tenant restore blocked",
                    errorDetails = detail
                )
                return@withContext BackupResult.Error(BackupError.ACCESS_DENIED, detail)
            }
        }

        // 1. Decrypt and verify SHA-256 checksum & GCM AAD (binds scope/ownerId/dairyId for v3)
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

        // 3. Parse snapshot and validate foreign key closure, schema compatibility, & trusted caller ownership
        val isOwnerCaller = callerScope?.mode == BackupScopeMode.OWNER_TENANT
        val parsed = when (
            val parseRes = BackupSnapshotSerializer.parseAndValidateSnapshot(
                jsonString = decrypted.plaintextJson,
                expectedOwnerId = if (isOwnerCaller) callerScope?.ownerId else null,
                expectedDairyId = if (isOwnerCaller) callerScope?.dairyId else null,
                requireOwnerTenantScope = isOwnerCaller
            )
        ) {
            is BackupResult.Success -> parseRes.data
            is BackupResult.Error -> {
                val status = if (parseRes.error == BackupError.INTEGRITY_FAILED ||
                    parseRes.error == BackupError.CORRUPTED_FILE ||
                    parseRes.error == BackupError.ACCESS_DENIED
                ) {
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

        // Ensure header metadata agrees with encrypted payload metadata
        if (hdr.formatVersion >= 3 && (
                parsed.backupScope != hdr.backupScope ||
                    parsed.ownerId != hdr.ownerId ||
                    parsed.dairyId != hdr.dairyId
                )
        ) {
            val detail = "Envelope metadata mismatch with encrypted snapshot payload"
            recordRestoreHistoryEntry(
                backupId = hdr.backupId,
                sourceLocation = sourceLocation,
                fileName = sourceFileName,
                formatVersion = hdr.formatVersion,
                schemaVersion = hdr.schemaVersion,
                status = RestoreOutcomeStatus.REJECTED_TAMPERED,
                restoredCount = 0,
                summaryText = "Tampered tenant metadata rejected",
                errorDetails = detail
            )
            return@withContext BackupResult.Error(BackupError.ACCESS_DENIED, detail)
        }
        onProgress(0.45f)

        // 4. Create automatic PRE_RESTORE_SAFETY backup before mutating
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

        // 5. Execute atomic transactional restore (tenant-scoped for Owner or Owner snapshots)
        val restoreRes = when {
            callerScope?.mode == BackupScopeMode.OWNER_TENANT -> {
                BackupSnapshotSerializer.restoreOwnerSnapshotAtomically(
                    database = database,
                    snapshot = parsed,
                    expectedOwnerId = callerScope.ownerId!!,
                    expectedDairyId = callerScope.dairyId!!
                )
            }
            parsed.backupScope == BackupScopeMode.OWNER_TENANT.name -> {
                val oid = parsed.ownerId ?: return@withContext BackupResult.Error(BackupError.ACCESS_DENIED, "Missing ownerId")
                val did = parsed.dairyId ?: return@withContext BackupResult.Error(BackupError.ACCESS_DENIED, "Missing dairyId")
                BackupSnapshotSerializer.restoreOwnerSnapshotAtomically(
                    database = database,
                    snapshot = parsed,
                    expectedOwnerId = oid,
                    expectedDairyId = did
                )
            }
            else -> {
                // Only explicitly authorized Admin (or legacy unit tests with sessionPreferences == null)
                BackupSnapshotSerializer.restoreSnapshotAtomically(database, parsed)
            }
        }

        val restoredCount = when (restoreRes) {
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

        // 6. Mark signature restored & record activity + audit trail
        val restoredAt = System.currentTimeMillis()
        backupPreferences.markBackupRestored(hdr.backupId, hdr.plaintextSha256)
        logActivity(
            action = "BACKUP_RESTORED",
            description = "Database restored from ${sourceLocation.name} ($sourceFileName, $restoredCount records, scope=${parsed.backupScope})"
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
                    "backupScope" to parsed.backupScope,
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

    override suspend fun retryBackupUpload(
        backupId: String,
        driveAccessToken: String?,
        onProgress: (Float) -> Unit
    ): BackupResult<BackupRecord> = withContext(Dispatchers.IO) {
        val scope = resolveAuthorizedScope()
        if (sessionPreferences != null && scope == null) {
            return@withContext BackupResult.Error(
                BackupError.ACCESS_DENIED,
                "Authorized Owner or Admin session required"
            )
        }
        val record = backupDao.getBackupById(backupId)
            ?: return@withContext BackupResult.Error(BackupError.IO_ERROR, "Backup record not found")

        // Verify caller owns this backup record
        if (scope != null && !record.fileName.startsWith(scope.filePrefix)) {
            return@withContext BackupResult.Error(
                BackupError.ACCESS_DENIED,
                "Cannot retry backup belonging to another tenant"
            )
        }

        // Idempotency: already uploaded
        if (record.status == BackupStatus.SUCCESSFUL.name && !record.remoteFileId.isNullOrBlank()) {
            onProgress(1f)
            return@withContext BackupResult.Success(record.toDomain())
        }

        val location = BackupLocation.fromName(record.location)
        if (location == BackupLocation.LOCAL) {
            return@withContext BackupResult.Error(BackupError.IO_ERROR, "Local backups do not require cloud retry")
        }

        val localPath = record.localUriOrPath
        if (localPath.isNullOrBlank()) {
            return@withContext BackupResult.Error(BackupError.IO_ERROR, "Encrypted local copy unavailable for retry")
        }

        if (!connectivityMonitor.isCurrentlyOnline()) {
            return@withContext BackupResult.Error(BackupError.NETWORK_UNAVAILABLE, "Offline: retry when connected")
        }

        val bytesRes = localBackupService.readInternalBackup(localPath, scope?.localDirName)
        val encryptedBytes = when (bytesRes) {
            is BackupResult.Success -> bytesRes.data
            is BackupResult.Error -> return@withContext bytesRes
        }

        val inspected = BackupEncryptionService.inspectEnvelope(encryptedBytes)
        val hdr = when (inspected) {
            is BackupResult.Success -> inspected.data
            is BackupResult.Error -> return@withContext inspected
        }
        if (record.sha256Checksum.isNotBlank() &&
            !hdr.plaintextSha256.equals(record.sha256Checksum, ignoreCase = true)
        ) {
            return@withContext BackupResult.Error(BackupError.CHECKSUM_MISMATCH, "Local archive checksum mismatch")
        }

        when (location) {
            BackupLocation.GOOGLE_DRIVE -> {
                val token = driveAccessToken ?: backupPreferences.getValidGoogleDriveToken()?.accessToken
                if (token.isNullOrBlank()) {
                    return@withContext BackupResult.Error(BackupError.AUTH_REQUIRED, "Google Drive authorization required")
                }

                // Duplicate-upload guard before retrying upload
                val existingRemoteId = if (scope != null) {
                    val localDup = backupDao.findUploadedDuplicate(
                        location = BackupLocation.GOOGLE_DRIVE.name,
                        sha256Checksum = hdr.plaintextSha256,
                        filePrefix = scope.filePrefix
                    )
                    if (localDup?.remoteFileId != null) {
                        localDup.remoteFileId
                    } else {
                        when (val found = googleDriveBackupService.findExistingBackup(token, scope, record.backupId, hdr.plaintextSha256)) {
                            is BackupResult.Success -> found.data
                            is BackupResult.Error -> {
                                if (found.error == BackupError.AUTH_EXPIRED) {
                                    backupPreferences.clearGoogleDriveToken()
                                    return@withContext markDriveUploadFailure(record, encryptedBytes.size.toLong(), found)
                                }
                                null
                            }
                        }
                    }
                } else null

                val uploadRes = if (!existingRemoteId.isNullOrBlank()) {
                    onProgress(1f)
                    BackupResult.Success(existingRemoteId)
                } else {
                    googleDriveBackupService.uploadEncryptedBackup(
                        accessToken = token,
                        fileName = record.fileName,
                        backupId = record.backupId,
                        sha256Checksum = hdr.plaintextSha256,
                        formatVersion = hdr.formatVersion,
                        schemaVersion = hdr.schemaVersion,
                        recordCountSummary = record.recordCountSummary,
                        createdAtMillis = record.createdAtMillis,
                        encryptedBytes = encryptedBytes,
                        tenantScope = scope,
                        onProgress = onProgress
                    )
                }

                when (uploadRes) {
                    is BackupResult.Success -> {
                        val updated = record.copy(
                            remoteFileId = uploadRes.data,
                            status = BackupStatus.SUCCESSFUL.name,
                            errorDetails = null,
                            updatedAtMillis = System.currentTimeMillis()
                        )
                        backupDao.upsertBackup(updated)
                        backupPreferences.recordBackupOutcome(
                            timestampMillis = updated.updatedAtMillis,
                            location = BackupLocation.GOOGLE_DRIVE,
                            sizeBytes = updated.fileSizeBytes,
                            status = BackupStatus.SUCCESSFUL,
                            pendingCloudSync = hasRemainingPendingCloudBackups(scope)
                        )
                        BackupResult.Success(updated.toDomain())
                    }
                    is BackupResult.Error -> markDriveUploadFailure(record, encryptedBytes.size.toLong(), uploadRes)
                }
            }
            BackupLocation.FIREBASE -> {
                val uploadRes = firebaseBackupService.uploadEncryptedBackup(
                    backupId = record.backupId,
                    fileName = record.fileName,
                    backupType = BackupType.fromName(record.backupType),
                    sha256Checksum = hdr.plaintextSha256,
                    formatVersion = hdr.formatVersion,
                    schemaVersion = hdr.schemaVersion,
                    recordCountSummary = record.recordCountSummary,
                    createdAtMillis = record.createdAtMillis,
                    encryptedBytes = encryptedBytes,
                    onProgress = onProgress
                )
                when (uploadRes) {
                    is BackupResult.Success -> {
                        val updated = record.copy(
                            remoteFileId = uploadRes.data,
                            status = BackupStatus.SUCCESSFUL.name,
                            errorDetails = null,
                            updatedAtMillis = System.currentTimeMillis()
                        )
                        backupDao.upsertBackup(updated)
                        backupPreferences.recordBackupOutcome(
                            timestampMillis = updated.updatedAtMillis,
                            location = BackupLocation.FIREBASE,
                            sizeBytes = updated.fileSizeBytes,
                            status = BackupStatus.SUCCESSFUL,
                            pendingCloudSync = hasRemainingPendingCloudBackups(scope)
                        )
                        BackupResult.Success(updated.toDomain())
                    }
                    is BackupResult.Error -> {
                        val nextStatus = if (uploadRes.error == BackupError.NETWORK_UNAVAILABLE) {
                            BackupStatus.PENDING
                        } else {
                            BackupStatus.FAILED
                        }
                        backupDao.upsertBackup(
                            record.copy(
                                status = nextStatus.name,
                                errorDetails = uploadRes.detail ?: uploadRes.error.name,
                                updatedAtMillis = System.currentTimeMillis()
                            )
                        )
                        uploadRes
                    }
                }
            }
            BackupLocation.LOCAL -> BackupResult.Error(BackupError.IO_ERROR, "Not a cloud backup")
        }
    }

    override suspend fun retryEligiblePendingCloudBackups(
        driveAccessToken: String?
    ): BackupResult<Int> = withContext(Dispatchers.IO) {
        val scope = resolveAuthorizedScope()
        if (sessionPreferences != null && scope == null) {
            return@withContext BackupResult.Error(BackupError.ACCESS_DENIED, "Authorized session required")
        }
        if (!connectivityMonitor.isCurrentlyOnline()) {
            return@withContext BackupResult.Error(BackupError.NETWORK_UNAVAILABLE, "Offline")
        }
        val pending = if (scope != null) {
            backupDao.getPendingCloudBackupsForPrefix(scope.filePrefix)
        } else {
            backupDao.getPendingCloudBackups()
        }
        if (pending.isEmpty()) {
            backupPreferences.setPendingCloudSync(false)
            return@withContext BackupResult.Success(0)
        }
        var succeeded = 0
        var lastError: BackupResult.Error? = null
        for (item in pending) {
            if (item.localUriOrPath.isNullOrBlank()) continue
            val res = retryBackupUpload(item.backupId, driveAccessToken)
            when (res) {
                is BackupResult.Success -> succeeded++
                is BackupResult.Error -> lastError = res
            }
        }
        backupPreferences.setPendingCloudSync(hasRemainingPendingCloudBackups(scope))
        if (succeeded == 0 && lastError != null) lastError else BackupResult.Success(succeeded)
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

    private suspend fun resolveAuthorizedScope(): TenantBackupScope? {
        val sp = sessionPreferences ?: return null
        val session = sp.getSessionState()
        if (session.role == SessionRole.OWNER) {
            val check = SecurityCoordinator.validateCurrentOwnerSession(
                database = database,
                sessionPreferences = sp,
                featureName = "backup_operation",
                recordAuditOnFailure = true
            )
            if (check !is SecurityCoordinator.LocalSessionValidationResult.Valid) {
                return null
            }
        }
        return resolveScopeFromSession(session)
    }

    private fun resolveScopeFromSession(
        session: com.omkar.dairy.data.local.SessionState
    ): TenantBackupScope? {
        if (!session.isLoggedIn) return null
        return when (session.role) {
            SessionRole.OWNER -> {
                val oid = session.ownerId
                val did = session.dairyId
                if (oid != null && oid > 0L && did != null && did > 0L) {
                    TenantBackupScope(
                        mode = BackupScopeMode.OWNER_TENANT,
                        ownerId = oid,
                        dairyId = did
                    )
                } else null
            }
            SessionRole.ADMIN -> {
                val aid = session.adminId
                if (aid != null && aid > 0L) {
                    TenantBackupScope(
                        mode = BackupScopeMode.ADMIN_FULL,
                        adminId = aid
                    )
                } else null
            }
            SessionRole.CUSTOMER, SessionRole.NONE -> null
        }
    }

    private fun exportSnapshotForScope(
        scope: TenantBackupScope?,
        now: Long
    ): BackupResult<com.omkar.dairy.data.backup.ExportedDatabaseSnapshot> {
        return when (scope?.mode) {
            BackupScopeMode.OWNER_TENANT -> {
                BackupSnapshotSerializer.exportOwnerSnapshot(
                    database = database,
                    ownerId = scope.ownerId!!,
                    dairyId = scope.dairyId!!,
                    exportedAtMillis = now
                )
            }
            BackupScopeMode.ADMIN_FULL, null -> {
                BackupResult.Success(BackupSnapshotSerializer.exportSnapshot(database, now))
            }
        }
    }

    private suspend fun hasRemainingPendingCloudBackups(scope: TenantBackupScope?): Boolean {
        val list = if (scope != null) {
            backupDao.getPendingCloudBackupsForPrefix(scope.filePrefix)
        } else {
            backupDao.getPendingCloudBackups()
        }
        return list.isNotEmpty()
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
            val session = sessionPreferences?.getSessionState()
            val ownerId = session?.ownerId
            val dairyId = session?.dairyId
            val actor = session?.role?.name?.takeIf { session.isLoggedIn }
                ?: database.ownerDao().getOwner()?.ownerName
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

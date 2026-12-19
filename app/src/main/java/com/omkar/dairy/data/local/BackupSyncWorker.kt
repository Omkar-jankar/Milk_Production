package com.omkar.dairy.data.local

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkManager
import androidx.work.WorkerParameters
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
import com.omkar.dairy.domain.model.BackupError
import com.omkar.dairy.domain.model.BackupFrequency
import com.omkar.dairy.domain.model.BackupLocation
import com.omkar.dairy.domain.model.BackupResult
import com.omkar.dairy.domain.model.BackupScopeMode
import com.omkar.dairy.domain.model.BackupStatus
import com.omkar.dairy.domain.model.BackupType
import com.omkar.dairy.domain.model.SessionRole
import com.omkar.dairy.domain.model.TenantBackupScope
import com.omkar.dairy.utils.ConnectivityMonitor
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * WorkManager worker executing scheduled encrypted backups (Local, Firebase Cloud Storage, Google Drive)
 * strictly scoped to the authorized Owner/Dairy or Admin tenant.
 *
 * Key reliability & security properties:
 * - No duplicate 24-hour maintenance schedule competes with the user's selected frequency.
 * - Fails explicitly with `Result.failure()` if the recovery passphrase is not configured.
 * - Retries eligible PENDING/FAILED Google Drive uploads when online and authorized, with duplicate-upload protection.
 * - Never exports another Owner's data or Admin tables for an Owner backup.
 */
class BackupSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val db = OmkarDairyDatabase.getInstance(applicationContext)
        val crypto = KeystoreCryptoManager()
        val sessionPrefs = SessionPreferences(applicationContext, crypto)
        val prefs = BackupPreferences(applicationContext, crypto, sessionPrefs)
        val settings = prefs.getSettings()
        val now = System.currentTimeMillis()

        // Resolve tenant scope from active session (or last active scope)
        val session = sessionPrefs.getSessionState()
        val scope = resolveScopeFromSession(session) ?: run {
            val fallbackKey = prefs.currentScopeKey()
            parseScopeFromKey(fallbackKey)
        }

        if (!settings.autoBackupEnabled || settings.frequency == BackupFrequency.MANUAL_ONLY) {
            return Result.success()
        }

        val passphrase = prefs.getRecoveryPassphrase()
        if (passphrase.isNullOrBlank()) {
            recordFailedScheduleRun(
                db = db,
                prefs = prefs,
                scope = scope,
                location = BackupLocation.LOCAL,
                now = now,
                reason = "Recovery passphrase not set. Open Backup Settings to configure encryption passphrase before automatic backups can run."
            )
            return Result.failure()
        }

        if (scope == null || !scope.isValid()) {
            recordFailedScheduleRun(
                db = db,
                prefs = prefs,
                scope = null,
                location = BackupLocation.LOCAL,
                now = now,
                reason = "No authorized Owner or Admin account available for scheduled backup. Sign in to resume."
            )
            return Result.failure()
        }

        // Guard against premature re-execution duplicating backups ahead of selected frequency
        val intervalMs = settings.frequency.intervalDays.toLong() * DAY_MS
        val lastSuccessAt = settings.lastSuccessfulBackupAt
        val shouldCreateNewSnapshot = lastSuccessAt == null || (now - lastSuccessAt) >= (intervalMs - PREMATURE_WINDOW_TOLERANCE_MS)

        val isOnline = ConnectivityMonitor(applicationContext).isCurrentlyOnline()
        val driveService = GoogleDriveBackupService(applicationContext)
        var needsRetry = false

        // 1. Retry any eligible PENDING/FAILED Google Drive backups first when online
        if (settings.googleDriveEnabled && isOnline) {
            val pendingDrive = db.backupDao().getPendingCloudBackupsForPrefix(scope.filePrefix)
                .filter { it.location == BackupLocation.GOOGLE_DRIVE.name && !it.localUriOrPath.isNullOrBlank() }
            if (pendingDrive.isNotEmpty()) {
                val token = resolveDriveToken(prefs, driveService)
                if (token != null) {
                    val localService = LocalBackupService(applicationContext)
                    for (rec in pendingDrive) {
                        val bytes = (localService.readInternalBackup(rec.localUriOrPath!!, scope.localDirName) as? BackupResult.Success)?.data
                            ?: continue
                        val dupId = (driveService.findExistingBackup(token, scope, rec.backupId, rec.sha256Checksum) as? BackupResult.Success)?.data
                        val uploadRes = if (!dupId.isNullOrBlank()) {
                            BackupResult.Success(dupId)
                        } else {
                            driveService.uploadEncryptedBackup(
                                accessToken = token,
                                fileName = rec.fileName,
                                backupId = rec.backupId,
                                sha256Checksum = rec.sha256Checksum,
                                formatVersion = rec.formatVersion,
                                schemaVersion = rec.schemaVersion,
                                recordCountSummary = rec.recordCountSummary,
                                createdAtMillis = rec.createdAtMillis,
                                encryptedBytes = bytes,
                                tenantScope = scope,
                                onProgress = {}
                            )
                        }
                        when (uploadRes) {
                            is BackupResult.Success -> {
                                db.backupDao().upsertBackup(
                                    rec.copy(
                                        remoteFileId = uploadRes.data,
                                        status = BackupStatus.SUCCESSFUL.name,
                                        errorDetails = null,
                                        updatedAtMillis = System.currentTimeMillis()
                                    )
                                )
                            }
                            is BackupResult.Error -> {
                                if (uploadRes.error == BackupError.AUTH_EXPIRED) prefs.clearGoogleDriveToken()
                                if (uploadRes.error == BackupError.NETWORK_UNAVAILABLE) needsRetry = true
                                db.backupDao().upsertBackup(
                                    rec.copy(
                                        status = if (uploadRes.error == BackupError.NETWORK_UNAVAILABLE) {
                                            BackupStatus.PENDING.name
                                        } else {
                                            BackupStatus.FAILED.name
                                        },
                                        errorDetails = uploadRes.detail ?: uploadRes.error.name,
                                        updatedAtMillis = System.currentTimeMillis()
                                    )
                                )
                            }
                        }
                    }
                } else {
                    needsRetry = false
                }
            }
        }

        if (!shouldCreateNewSnapshot) {
            val remainingPending = db.backupDao().getPendingCloudBackupsForPrefix(scope.filePrefix).isNotEmpty()
            prefs.setPendingCloudSync(remainingPending)
            return if (needsRetry && runAttemptCount < MAX_RETRY_ATTEMPTS) Result.retry() else Result.success()
        }

        // 2. Export & encrypt strictly tenant-scoped snapshot offline-first
        val exported = when (scope.mode) {
            BackupScopeMode.OWNER_TENANT -> {
                when (val res = BackupSnapshotSerializer.exportOwnerSnapshot(db, scope.ownerId!!, scope.dairyId!!, now)) {
                    is BackupResult.Success -> res.data
                    is BackupResult.Error -> {
                        recordFailedScheduleRun(db, prefs, scope, BackupLocation.LOCAL, now, res.detail ?: res.error.name)
                        return Result.failure()
                    }
                }
            }
            BackupScopeMode.ADMIN_FULL -> BackupSnapshotSerializer.exportSnapshot(db, now)
        }

        val backupId = buildBackupId(now)
        val fileName = "${scope.filePrefix}omkar_auto_${backupId}.omkarbak"
        val encryptedResult = BackupEncryptionService.encryptBackup(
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
        val (encryptedBytes, sha256) = when (encryptedResult) {
            is BackupResult.Success -> encryptedResult.data
            is BackupResult.Error -> {
                recordFailedScheduleRun(db, prefs, scope, BackupLocation.LOCAL, now, encryptedResult.detail ?: encryptedResult.error.name)
                return Result.failure()
            }
        }

        val localService = LocalBackupService(applicationContext)
        val localFileRes = localService.writeInternalBackup(fileName, encryptedBytes, scope.localDirName)
        val localPath = (localFileRes as? BackupResult.Success)?.data?.absolutePath

        val (dateStr, timeStr) = formatDateAndTime(now)
        val localRecord = BackupRecordEntity(
            backupId = backupId,
            createdAtMillis = now,
            backupDate = dateStr,
            backupTime = timeStr,
            location = BackupLocation.LOCAL.name,
            backupType = BackupType.AUTOMATIC.name,
            fileName = fileName,
            localUriOrPath = localPath,
            remoteFileId = null,
            fileSizeBytes = encryptedBytes.size.toLong(),
            formatVersion = BackupEncryptionService.CURRENT_FORMAT_VERSION,
            schemaVersion = exported.schemaVersion,
            sha256Checksum = sha256,
            status = if (localFileRes is BackupResult.Success) BackupStatus.SUCCESSFUL.name else BackupStatus.FAILED.name,
            errorDetails = (localFileRes as? BackupResult.Error)?.detail,
            recordCountSummary = exported.recordCountSummary,
            updatedAtMillis = now
        )
        db.backupDao().upsertBackup(localRecord)

        if (localFileRes is BackupResult.Success) {
            prefs.recordBackupOutcome(
                timestampMillis = now,
                location = BackupLocation.LOCAL,
                sizeBytes = encryptedBytes.size.toLong(),
                status = BackupStatus.SUCCESSFUL,
                pendingCloudSync = settings.firebaseEnabled || settings.googleDriveEnabled
            )
        }

        // 3. Sync to Firebase Cloud Storage if enabled
        if (settings.firebaseEnabled) {
            val fbBackupId = "${backupId}_FB"
            val fbService = FirebaseBackupService(applicationContext)
            if (!isOnline) {
                db.backupDao().upsertBackup(
                    localRecord.copy(
                        backupId = fbBackupId,
                        location = BackupLocation.FIREBASE.name,
                        status = BackupStatus.PENDING.name,
                        errorDetails = "Waiting for internet connection",
                        updatedAtMillis = now
                    )
                )
                needsRetry = true
            } else {
                val res = fbService.uploadEncryptedBackup(
                    backupId = fbBackupId,
                    fileName = fileName,
                    backupType = BackupType.AUTOMATIC,
                    sha256Checksum = sha256,
                    formatVersion = BackupEncryptionService.CURRENT_FORMAT_VERSION,
                    schemaVersion = exported.schemaVersion,
                    recordCountSummary = exported.recordCountSummary,
                    createdAtMillis = now,
                    encryptedBytes = encryptedBytes,
                    onProgress = {}
                )
                when (res) {
                    is BackupResult.Success -> {
                        db.backupDao().upsertBackup(
                            localRecord.copy(
                                backupId = fbBackupId,
                                location = BackupLocation.FIREBASE.name,
                                remoteFileId = res.data,
                                status = BackupStatus.SUCCESSFUL.name,
                                errorDetails = null,
                                updatedAtMillis = System.currentTimeMillis()
                            )
                        )
                        updateAppCloudStatus(db, prefs, BackupLocation.FIREBASE, encryptedBytes.size.toLong(), BackupStatus.SUCCESSFUL, false)
                    }
                    is BackupResult.Error -> {
                        val isTransient = res.error == BackupError.NETWORK_UNAVAILABLE && runAttemptCount < MAX_RETRY_ATTEMPTS
                        db.backupDao().upsertBackup(
                            localRecord.copy(
                                backupId = fbBackupId,
                                location = BackupLocation.FIREBASE.name,
                                status = if (isTransient) BackupStatus.PENDING.name else BackupStatus.FAILED.name,
                                errorDetails = res.detail ?: res.error.name,
                                updatedAtMillis = System.currentTimeMillis()
                            )
                        )
                        if (isTransient) needsRetry = true
                    }
                }
            }
        }

        // 4. Sync to Google Drive if enabled
        if (settings.googleDriveEnabled) {
            val driveBackupId = "${backupId}_GD"
            if (!isOnline) {
                db.backupDao().upsertBackup(
                    localRecord.copy(
                        backupId = driveBackupId,
                        location = BackupLocation.GOOGLE_DRIVE.name,
                        status = BackupStatus.PENDING.name,
                        errorDetails = "Waiting for internet connection",
                        updatedAtMillis = now
                    )
                )
                needsRetry = true
            } else {
                val token = resolveDriveToken(prefs, driveService)
                if (token.isNullOrBlank()) {
                    db.backupDao().upsertBackup(
                        localRecord.copy(
                            backupId = driveBackupId,
                            location = BackupLocation.GOOGLE_DRIVE.name,
                            status = BackupStatus.FAILED.name,
                            errorDetails = "Google Drive authorization required in app. Open Backup Settings to reconnect.",
                            updatedAtMillis = System.currentTimeMillis()
                        )
                    )
                    prefs.recordBackupOutcome(
                        timestampMillis = null,
                        location = BackupLocation.GOOGLE_DRIVE,
                        sizeBytes = encryptedBytes.size.toLong(),
                        status = BackupStatus.FAILED,
                        pendingCloudSync = true
                    )
                } else {
                    val dupId = (driveService.findExistingBackup(token, scope, driveBackupId, sha256) as? BackupResult.Success)?.data
                    val res = if (!dupId.isNullOrBlank()) {
                        BackupResult.Success(dupId)
                    } else {
                        driveService.uploadEncryptedBackup(
                            accessToken = token,
                            fileName = fileName,
                            backupId = driveBackupId,
                            sha256Checksum = sha256,
                            formatVersion = BackupEncryptionService.CURRENT_FORMAT_VERSION,
                            schemaVersion = exported.schemaVersion,
                            recordCountSummary = exported.recordCountSummary,
                            createdAtMillis = now,
                            encryptedBytes = encryptedBytes,
                            tenantScope = scope,
                            onProgress = {}
                        )
                    }
                    when (res) {
                        is BackupResult.Success -> {
                            db.backupDao().upsertBackup(
                                localRecord.copy(
                                    backupId = driveBackupId,
                                    location = BackupLocation.GOOGLE_DRIVE.name,
                                    remoteFileId = res.data,
                                    status = BackupStatus.SUCCESSFUL.name,
                                    errorDetails = null,
                                    updatedAtMillis = System.currentTimeMillis()
                                )
                            )
                            updateAppCloudStatus(db, prefs, BackupLocation.GOOGLE_DRIVE, encryptedBytes.size.toLong(), BackupStatus.SUCCESSFUL, false)
                        }
                        is BackupResult.Error -> {
                            if (res.error == BackupError.AUTH_EXPIRED) prefs.clearGoogleDriveToken()
                            val isTransient = res.error == BackupError.NETWORK_UNAVAILABLE && runAttemptCount < MAX_RETRY_ATTEMPTS
                            db.backupDao().upsertBackup(
                                localRecord.copy(
                                    backupId = driveBackupId,
                                    location = BackupLocation.GOOGLE_DRIVE.name,
                                    status = if (isTransient) BackupStatus.PENDING.name else BackupStatus.FAILED.name,
                                    errorDetails = res.detail ?: res.error.name,
                                    updatedAtMillis = System.currentTimeMillis()
                                )
                            )
                            if (isTransient) needsRetry = true
                        }
                    }
                }
            }
        }

        val nextRun = BackupScheduler.computeNextRunMillis(settings.frequency, now)
        prefs.updateScheduleSettings(
            autoBackupEnabled = settings.autoBackupEnabled,
            frequency = settings.frequency,
            nextScheduledAtMillis = nextRun
        )
        val remainingPending = db.backupDao().getPendingCloudBackupsForPrefix(scope.filePrefix).isNotEmpty()
        prefs.setPendingCloudSync(remainingPending || needsRetry)

        db.applicationActivityDao().insertActivity(
            ApplicationActivityEntity(
                action = "AUTO_BACKUP",
                description = "Scheduled backup executed (${exported.totalRecords} records, scope=${scope.scopeKey})",
                createdAt = System.currentTimeMillis()
            )
        )

        return if (needsRetry && runAttemptCount < MAX_RETRY_ATTEMPTS) Result.retry() else Result.success()
    }

    private suspend fun resolveDriveToken(
        prefs: BackupPreferences,
        driveService: GoogleDriveBackupService
    ): String? {
        prefs.getValidGoogleDriveToken()?.accessToken?.let { return it }
        return when (val authRes = driveService.authorizeSilentlyOrPrompt()) {
            is DriveAuthResolution.Authorized -> {
                prefs.saveGoogleDriveToken(authRes.accessToken)
                if (!authRes.accountEmail.isNullOrBlank()) {
                    prefs.setGoogleDriveEnabled(true, authRes.accountEmail)
                }
                authRes.accessToken
            }
            is DriveAuthResolution.NeedsUserConsent,
            is DriveAuthResolution.Error -> null
        }
    }

    private fun resolveScopeFromSession(session: SessionState): TenantBackupScope? {
        if (!session.isLoggedIn) return null
        return when (session.role) {
            SessionRole.OWNER -> {
                val oid = session.ownerId ?: return null
                val did = session.dairyId ?: return null
                TenantBackupScope(BackupScopeMode.OWNER_TENANT, ownerId = oid, dairyId = did)
            }
            SessionRole.ADMIN -> {
                val aid = session.adminId ?: return null
                TenantBackupScope(BackupScopeMode.ADMIN_FULL, adminId = aid)
            }
            SessionRole.CUSTOMER, SessionRole.NONE -> null
        }
    }

    private fun parseScopeFromKey(key: String): TenantBackupScope? {
        val ownerMatch = Regex("^owner_(\\d+)_dairy_(\\d+)$").matchEntire(key)
        if (ownerMatch != null) {
            val oid = ownerMatch.groupValues[1].toLongOrNull() ?: return null
            val did = ownerMatch.groupValues[2].toLongOrNull() ?: return null
            return TenantBackupScope(BackupScopeMode.OWNER_TENANT, ownerId = oid, dairyId = did)
        }
        val adminMatch = Regex("^admin_(\\d+)$").matchEntire(key)
        if (adminMatch != null) {
            val aid = adminMatch.groupValues[1].toLongOrNull() ?: return null
            return TenantBackupScope(BackupScopeMode.ADMIN_FULL, adminId = aid)
        }
        return null
    }

    private suspend fun updateAppCloudStatus(
        db: OmkarDairyDatabase,
        prefs: BackupPreferences,
        location: BackupLocation,
        sizeBytes: Long,
        status: BackupStatus,
        pending: Boolean
    ) {
        val now = System.currentTimeMillis()
        db.appSettingsDao().getSettings()?.let { current ->
            db.appSettingsDao().upsertSettings(
                current.copy(
                    lastCloudBackupAt = now,
                    cloudBackupStatus = "${location.name}: ${status.name}",
                    updatedAt = now
                )
            )
        }
        prefs.recordBackupOutcome(now, location, sizeBytes, status, pending)
    }

    private suspend fun recordFailedScheduleRun(
        db: OmkarDairyDatabase,
        prefs: BackupPreferences,
        scope: TenantBackupScope?,
        location: BackupLocation,
        now: Long,
        reason: String
    ) {
        val (dateStr, timeStr) = formatDateAndTime(now)
        val id = buildBackupId(now)
        db.backupDao().upsertBackup(
            BackupRecordEntity(
                backupId = id,
                createdAtMillis = now,
                backupDate = dateStr,
                backupTime = timeStr,
                location = location.name,
                backupType = BackupType.AUTOMATIC.name,
                fileName = "${scope?.filePrefix.orEmpty()}auto_failed_$id.omkarbak",
                localUriOrPath = null,
                remoteFileId = null,
                fileSizeBytes = 0L,
                formatVersion = BackupEncryptionService.CURRENT_FORMAT_VERSION,
                schemaVersion = BackupEncryptionService.CURRENT_DB_SCHEMA_VERSION,
                sha256Checksum = "",
                status = BackupStatus.FAILED.name,
                errorDetails = reason,
                recordCountSummary = "",
                updatedAtMillis = now
            )
        )
        prefs.recordBackupOutcome(null, location, null, BackupStatus.FAILED, false)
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

    companion object {
        const val UNIQUE_WORK_NAME = BackupScheduler.LEGACY_MAINTENANCE_WORK_NAME
        private const val MAX_RETRY_ATTEMPTS = 4
        private const val DAY_MS = 24L * 60L * 60L * 1000L
        private const val PREMATURE_WINDOW_TOLERANCE_MS = 60L * 60L * 1000L // 1 hr flex window

        /**
         * Kept for backward compatibility: cancels the legacy duplicate 24h worker so
         * BackupScheduler remains the sole periodic backup scheduler.
         */
        fun schedulePeriodicMaintenance(context: Context) {
            WorkManager.getInstance(context.applicationContext)
                .cancelUniqueWork(UNIQUE_WORK_NAME)
        }
    }
}

package com.omkar.dairy.data.local

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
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
import com.omkar.dairy.domain.model.BackupStatus
import com.omkar.dairy.domain.model.BackupType
import com.omkar.dairy.utils.ConnectivityMonitor
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * WorkManager worker performing:
 * 1) Local database checkpoint maintenance (Phase 1 compatibility)
 * 2) Automated scheduled encrypted backups (Local, Firebase Cloud Storage, Google Drive)
 *    with offline-first safety and bounded transient retries.
 */
class BackupSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val db = OmkarDairyDatabase.getInstance(applicationContext)
        val crypto = KeystoreCryptoManager()
        val prefs = BackupPreferences(applicationContext, crypto)
        val settings = prefs.getSettings()
        val now = System.currentTimeMillis()

        // Always update local maintenance heartbeat if DB already has app settings
        db.appSettingsDao().getSettings()?.let { appSettings ->
            db.appSettingsDao().upsertSettings(
                appSettings.copy(
                    lastLocalBackupAt = now,
                    updatedAt = now
                )
            )
        }

        if (!settings.autoBackupEnabled || settings.frequency == BackupFrequency.MANUAL_ONLY) {
            return Result.success()
        }

        val passphrase = prefs.getRecoveryPassphrase()
        if (passphrase.isNullOrBlank()) {
            recordFailedScheduleRun(
                db = db,
                prefs = prefs,
                location = BackupLocation.LOCAL,
                now = now,
                reason = "Recovery passphrase not configured for automatic backup"
            )
            return Result.success()
        }

        // 1. Export & encrypt complete snapshot offline-first
        val backupId = buildBackupId(now)
        val fileName = "omkar_auto_${backupId}.omkarbak"
        val snapshot = BackupSnapshotSerializer.exportSnapshot(db, now)
        val encryptedResult = BackupEncryptionService.encryptBackup(
            plaintextJson = snapshot.jsonString,
            passphrase = passphrase,
            backupId = backupId,
            createdAtMillis = now,
            schemaVersion = snapshot.schemaVersion,
            recordCountSummary = snapshot.recordCountSummary
        )
        val (encryptedBytes, sha256) = when (encryptedResult) {
            is BackupResult.Success -> encryptedResult.data
            is BackupResult.Error -> {
                recordFailedScheduleRun(db, prefs, BackupLocation.LOCAL, now, encryptedResult.detail ?: encryptedResult.error.name)
                return Result.failure()
            }
        }

        val localService = LocalBackupService(applicationContext)
        val localFileRes = localService.writeInternalBackup(fileName, encryptedBytes)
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
            schemaVersion = snapshot.schemaVersion,
            sha256Checksum = sha256,
            status = if (localFileRes is BackupResult.Success) BackupStatus.SUCCESSFUL.name else BackupStatus.FAILED.name,
            errorDetails = (localFileRes as? BackupResult.Error)?.detail,
            recordCountSummary = snapshot.recordCountSummary,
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

        val isOnline = ConnectivityMonitor(applicationContext).isCurrentlyOnline()
        var needsRetry = false

        // 2. Sync to Firebase Cloud Storage if enabled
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
                    schemaVersion = snapshot.schemaVersion,
                    recordCountSummary = snapshot.recordCountSummary,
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

        // 3. Sync to Google Drive if enabled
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
                val driveService = GoogleDriveBackupService(applicationContext)
                when (val authRes = driveService.authorizeSilentlyOrPrompt()) {
                    is DriveAuthResolution.Authorized -> {
                        val res = driveService.uploadEncryptedBackup(
                            accessToken = authRes.accessToken,
                            fileName = fileName,
                            backupId = driveBackupId,
                            sha256Checksum = sha256,
                            formatVersion = BackupEncryptionService.CURRENT_FORMAT_VERSION,
                            schemaVersion = snapshot.schemaVersion,
                            recordCountSummary = snapshot.recordCountSummary,
                            createdAtMillis = now,
                            encryptedBytes = encryptedBytes,
                            onProgress = {}
                        )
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
                    is DriveAuthResolution.NeedsUserConsent,
                    is DriveAuthResolution.Error -> {
                        db.backupDao().upsertBackup(
                            localRecord.copy(
                                backupId = driveBackupId,
                                location = BackupLocation.GOOGLE_DRIVE.name,
                                status = BackupStatus.FAILED.name,
                                errorDetails = "Google Drive authorization required in app",
                                updatedAtMillis = System.currentTimeMillis()
                            )
                        )
                    }
                }
            }
        }

        // Update next scheduled timestamp
        val nextRun = BackupScheduler.computeNextRunMillis(settings.frequency, now)
        prefs.updateScheduleSettings(
            autoBackupEnabled = settings.autoBackupEnabled,
            frequency = settings.frequency,
            nextScheduledAtMillis = nextRun
        )
        prefs.setPendingCloudSync(needsRetry)

        db.applicationActivityDao().insertActivity(
            ApplicationActivityEntity(
                action = "AUTO_BACKUP",
                description = "Scheduled backup executed (${snapshot.totalRecords} records)",
                createdAt = System.currentTimeMillis()
            )
        )

        return if (needsRetry && runAttemptCount < MAX_RETRY_ATTEMPTS) Result.retry() else Result.success()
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
                fileName = "auto_failed_$id.omkarbak",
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
        private const val UNIQUE_WORK_NAME = "omkar_dairy_local_maintenance"
        private const val MAX_RETRY_ATTEMPTS = 4

        fun schedulePeriodicMaintenance(context: Context) {
            val request = PeriodicWorkRequestBuilder<BackupSyncWorker>(24, TimeUnit.HOURS)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                UNIQUE_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }
    }
}

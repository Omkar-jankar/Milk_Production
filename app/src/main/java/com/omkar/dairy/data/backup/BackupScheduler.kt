package com.omkar.dairy.data.backup

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.omkar.dairy.data.local.BackupSyncWorker
import com.omkar.dairy.domain.model.BackupFrequency
import java.util.concurrent.TimeUnit

/**
 * Configures non-duplicating WorkManager periodic backup schedules with battery and network constraints.
 */
object BackupScheduler {
    const val AUTO_BACKUP_WORK_NAME = "omkar_dairy_auto_backup"
    private const val DAY_MS = 24L * 60L * 60L * 1000L

    fun computeNextRunMillis(
        frequency: BackupFrequency,
        fromMillis: Long = System.currentTimeMillis()
    ): Long? {
        if (frequency == BackupFrequency.MANUAL_ONLY || frequency.intervalDays <= 0) {
            return null
        }
        return fromMillis + frequency.intervalDays.toLong() * DAY_MS
    }

    fun applySchedule(
        context: Context,
        autoBackupEnabled: Boolean,
        frequency: BackupFrequency,
        wifiOnly: Boolean,
        requiresCloudNetwork: Boolean
    ) {
        val workManager = WorkManager.getInstance(context.applicationContext)
        if (!autoBackupEnabled || frequency == BackupFrequency.MANUAL_ONLY || frequency.intervalDays <= 0) {
            workManager.cancelUniqueWork(AUTO_BACKUP_WORK_NAME)
            return
        }

        val networkType = when {
            !requiresCloudNetwork -> NetworkType.NOT_REQUIRED
            wifiOnly -> NetworkType.UNMETERED
            else -> NetworkType.CONNECTED
        }

        val constraints = Constraints.Builder()
            .setRequiredNetworkType(networkType)
            .setRequiresBatteryNotLow(true)
            .build()

        val request = PeriodicWorkRequestBuilder<BackupSyncWorker>(
            frequency.intervalDays.toLong(),
            TimeUnit.DAYS
        )
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
            .build()

        workManager.enqueueUniquePeriodicWork(
            AUTO_BACKUP_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
    }
}

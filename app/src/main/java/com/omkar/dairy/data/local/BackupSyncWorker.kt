package com.omkar.dairy.data.local

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.omkar.dairy.data.entity.ApplicationActivityEntity
import java.util.concurrent.TimeUnit

/**
 * WorkManager worker scaffold prepared for future scheduled local/cloud backup operations.
 * In Phase 1, records local maintenance heartbeat without claiming cloud backup completion.
 */
class BackupSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val db = OmkarDairyDatabase.getInstance(applicationContext)
        val settings = db.appSettingsDao().getSettings() ?: return Result.success()
        val now = System.currentTimeMillis()
        db.appSettingsDao().upsertSettings(
            settings.copy(
                lastLocalBackupAt = now,
                updatedAt = now
            )
        )
        db.applicationActivityDao().insertActivity(
            ApplicationActivityEntity(
                action = "LOCAL_MAINTENANCE",
                description = "Local database checkpoint verified",
                createdAt = now
            )
        )
        return Result.success()
    }

    companion object {
        private const val UNIQUE_WORK_NAME = "omkar_dairy_local_maintenance"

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

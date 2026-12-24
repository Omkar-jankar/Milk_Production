package com.omkar.dairy.data.sync

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.omkar.dairy.data.local.KeystoreCryptoManager
import com.omkar.dairy.data.local.OmkarDairyDatabase
import com.omkar.dairy.data.local.SessionPreferences
import com.omkar.dairy.data.owner.FirebaseOwnerCloudAuthGateway
import com.omkar.dairy.data.owner.PendingSessionRevocationStore
import com.omkar.dairy.domain.model.SyncRunResult
import com.omkar.dairy.utils.ConnectivityMonitor

/**
 * Phase 9 + Phase 17: Background WorkManager worker for automatic offline-first bidirectional cloud sync.
 */
class CloudSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val db = OmkarDairyDatabase.getInstance(applicationContext)
        val syncPrefs = SyncPreferences(applicationContext)
        val settings = syncPrefs.getState()
        if (!settings.autoSyncEnabled) {
            return Result.success()
        }

        val service = FirestoreSyncService(
            context = applicationContext,
            database = db,
            syncPreferences = syncPrefs,
            connectivityMonitor = ConnectivityMonitor(applicationContext),
            sessionPreferences = SessionPreferences(applicationContext, KeystoreCryptoManager()),
            ownerCloudAuthGateway = FirebaseOwnerCloudAuthGateway(applicationContext),
            pendingRevocationStore = PendingSessionRevocationStore(applicationContext)
        )
        return when (val outcome = service.syncPendingQueue(includeFailed = true)) {
            is SyncRunResult.Completed -> {
                if (outcome.failedCount > 0 && runAttemptCount < MAX_RETRY_ATTEMPTS) {
                    Result.retry()
                } else {
                    Result.success()
                }
            }
            is SyncRunResult.AuthRequired -> Result.success()
            is SyncRunResult.Failed -> if (runAttemptCount < MAX_RETRY_ATTEMPTS) Result.retry() else Result.failure()
        }
    }

    companion object {
        private const val MAX_RETRY_ATTEMPTS = 5
    }
}

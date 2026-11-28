package com.omkar.dairy

import android.app.Application
import android.util.Log
import androidx.work.Configuration
import com.omkar.dairy.data.local.BackupSyncWorker
import com.omkar.dairy.data.sync.SyncScheduler
import com.omkar.dairy.di.AppContainer

class OmkarDairyApplication : Application(), Configuration.Provider {
    lateinit var container: AppContainer
        private set

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setMinimumLoggingLevel(Log.INFO)
            .build()

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        runCatching {
            BackupSyncWorker.schedulePeriodicMaintenance(this)
        }
        runCatching {
            SyncScheduler.schedulePeriodicSync(this)
        }
    }
}

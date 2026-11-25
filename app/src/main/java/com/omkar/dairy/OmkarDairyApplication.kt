package com.omkar.dairy

import android.app.Application
import com.omkar.dairy.data.local.BackupSyncWorker
import com.omkar.dairy.di.AppContainer

class OmkarDairyApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        BackupSyncWorker.schedulePeriodicMaintenance(this)
    }
}

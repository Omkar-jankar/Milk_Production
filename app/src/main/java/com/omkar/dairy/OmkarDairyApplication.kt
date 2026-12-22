package com.omkar.dairy

import android.app.Application
import android.util.Log
import androidx.work.Configuration
import com.example.BuildConfig
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.omkar.dairy.data.local.BackupSyncWorker
import com.omkar.dairy.data.sync.SyncScheduler
import com.omkar.dairy.di.AppContainer

class OmkarDairyApplication : Application(), Configuration.Provider {
    lateinit var container: AppContainer
        private set

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setMinimumLoggingLevel(if (BuildConfig.DEBUG) Log.INFO else Log.ERROR)
            .build()

    override fun onCreate() {
        super.onCreate()
        // Evaluate fresh-install welcome status BEFORE AppContainer/Room/DataStore create local files.
        com.omkar.dairy.data.local.FreshInstallWelcomeManager.evaluateOnAppStart(this)
        initializeFirebaseAndAppCheck()
        container = AppContainer(this)
        runCatching {
            com.omkar.dairy.data.backup.BackupScheduler.cancelLegacyDuplicateWork(this)
        }
        runCatching {
            SyncScheduler.schedulePeriodicSync(this)
        }
    }

    private fun initializeFirebaseAndAppCheck() {
        runCatching {
            if (FirebaseApp.getApps(this).isEmpty()) {
                FirebaseApp.initializeApp(this)
            }
            if (BuildConfig.DEBUG) {
                val debugClazz = runCatching {
                    Class.forName("com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory")
                }.getOrNull()
                if (debugClazz != null) {
                    val getInstance = debugClazz.getMethod("getInstance")
                    val factory = getInstance.invoke(null) as? com.google.firebase.appcheck.AppCheckProviderFactory
                    if (factory != null) {
                        FirebaseAppCheck.getInstance().installAppCheckProviderFactory(factory)
                    }
                }
            } else {
                // Use PlayIntegrity provider if bundled on runtime classpath; avoid failing cold boot offline.
                val playIntegrityClazz = runCatching {
                    Class.forName("com.google.firebase.appcheck.playintegrity.PlayIntegrityAppCheckProviderFactory")
                }.getOrNull()
                if (playIntegrityClazz != null) {
                    val getInstance = playIntegrityClazz.getMethod("getInstance")
                    val factory = getInstance.invoke(null) as? com.google.firebase.appcheck.AppCheckProviderFactory
                    if (factory != null) {
                        FirebaseAppCheck.getInstance().installAppCheckProviderFactory(factory)
                    }
                }
            }
        }.onFailure { err ->
            Log.w("OmkarAppCheck", "Firebase AppCheck init skipped in current environment: ${err.javaClass.simpleName}")
        }
    }
}

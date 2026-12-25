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
        val firebaseInitialized = try {
            val existing = FirebaseApp.getApps(this)
            if (existing.isEmpty()) {
                val app = FirebaseApp.initializeApp(this)
                if (app == null) {
                    val hasGoogleAppId = runCatching {
                        val resId = resources.getIdentifier("google_app_id", "string", packageName)
                        resId != 0 && getString(resId).isNotBlank()
                    }.getOrDefault(false)
                    if (BuildConfig.DEBUG) {
                        com.omkar.dairy.debug.DebugAuthDiagnostics.recordInitDiagnostic(
                            component = "FIREBASE_APP",
                            status = "NULL_RETURN",
                            errorCode = if (hasGoogleAppId) "INIT_RETURNED_NULL" else "NO_GOOGLE_APP_ID"
                        )
                    }
                    Log.w("OmkarAppCheck", "FirebaseApp.initializeApp returned null (hasGoogleAppId=$hasGoogleAppId)")
                    false
                } else {
                    if (BuildConfig.DEBUG) {
                        com.omkar.dairy.debug.DebugAuthDiagnostics.recordInitDiagnostic(
                            component = "FIREBASE_APP",
                            status = "INITIALIZED"
                        )
                    }
                    true
                }
            } else {
                if (BuildConfig.DEBUG) {
                    com.omkar.dairy.debug.DebugAuthDiagnostics.recordInitDiagnostic(
                        component = "FIREBASE_APP",
                        status = "ALREADY_INITIALIZED"
                    )
                }
                true
            }
        } catch (err: Throwable) {
            if (BuildConfig.DEBUG) {
                com.omkar.dairy.debug.DebugAuthDiagnostics.recordInitDiagnostic(
                    component = "FIREBASE_APP",
                    status = "INIT_FAILED",
                    errorCode = "FIREBASE_APP_ERROR",
                    exceptionClass = err.javaClass.simpleName
                )
            }
            Log.w("OmkarAppCheck", "FirebaseApp init failed: ${err.javaClass.simpleName}")
            false
        }

        if (!firebaseInitialized) {
            if (BuildConfig.DEBUG) {
                com.omkar.dairy.debug.DebugAuthDiagnostics.recordInitDiagnostic(
                    component = "APP_CHECK",
                    status = "SKIPPED",
                    errorCode = "FIREBASE_APP_NOT_READY"
                )
                com.omkar.dairy.debug.DebugAuthDiagnostics.recordInitDiagnostic(
                    component = "FIREBASE_AUTH",
                    status = "SKIPPED",
                    errorCode = "FIREBASE_APP_NOT_READY"
                )
            }
            return
        }

        try {
            if (BuildConfig.DEBUG) {
                val debugClazz = Class.forName("com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory")
                val getInstance = debugClazz.getMethod("getInstance")
                val factory = getInstance.invoke(null) as? com.google.firebase.appcheck.AppCheckProviderFactory
                if (factory != null) {
                    FirebaseAppCheck.getInstance().installAppCheckProviderFactory(factory)
                    com.omkar.dairy.debug.DebugAuthDiagnostics.recordInitDiagnostic(
                        component = "APP_CHECK",
                        status = "DEBUG_PROVIDER_INSTALLED"
                    )
                } else {
                    com.omkar.dairy.debug.DebugAuthDiagnostics.recordInitDiagnostic(
                        component = "APP_CHECK",
                        status = "FACTORY_NULL",
                        errorCode = "APP_CHECK_FACTORY_NULL"
                    )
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
        } catch (err: Throwable) {
            if (BuildConfig.DEBUG) {
                com.omkar.dairy.debug.DebugAuthDiagnostics.recordInitDiagnostic(
                    component = "APP_CHECK",
                    status = "INIT_FAILED",
                    errorCode = "APP_CHECK_ERROR",
                    exceptionClass = err.javaClass.simpleName
                )
            }
            Log.w("OmkarAppCheck", "Firebase AppCheck init skipped in current environment: ${err.javaClass.simpleName}")
        }

        if (BuildConfig.DEBUG) {
            try {
                com.google.firebase.auth.FirebaseAuth.getInstance()
                com.omkar.dairy.debug.DebugAuthDiagnostics.recordInitDiagnostic(
                    component = "FIREBASE_AUTH",
                    status = "OK"
                )
            } catch (err: Throwable) {
                com.omkar.dairy.debug.DebugAuthDiagnostics.recordInitDiagnostic(
                    component = "FIREBASE_AUTH",
                    status = "AUTH_UNAVAILABLE",
                    errorCode = "AUTH_GET_INSTANCE_FAILED",
                    exceptionClass = err.javaClass.simpleName
                )
                Log.w("OmkarAppCheck", "FirebaseAuth probe failed: ${err.javaClass.simpleName}")
            }
        }
    }
}

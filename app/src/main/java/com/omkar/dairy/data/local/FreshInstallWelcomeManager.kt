package com.omkar.dairy.data.local

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import com.omkar.dairy.data.receipt.WhatsAppShareHelper
import java.io.File

/**
 * Reliable fresh-installation detector and contact action helper for the one-time
 * Marathi Developer Contact Welcome Card.
 *
 * Guarantees:
 * - Uses its own isolated SharedPreferences file (`dairysphere_welcome_prefs`);
 *   never modifies or resets existing login sessions, user preferences, or Room data.
 * - Shows the welcome card on a genuinely fresh installation and keeps showing it
 *   across app close, process kill, restart, or failed login attempts until the user
 *   completes their first successful authenticated login (Admin, Owner, or Customer).
 * - App updates, pre-existing Room DB / DataStore artifacts, legacy completed flags,
 *   and active existing sessions are immediately marked `has_completed_first_login = true`
 *   so existing users never see the welcome card again.
 * - Once `has_completed_first_login = true` is persisted (via synchronous commit),
 *   the welcome card never appears again — including after logout, restart, or process death.
 */
object FreshInstallWelcomeManager {
    const val PREFS_NAME = "dairysphere_welcome_prefs"
    internal const val KEY_HAS_COMPLETED_FIRST_LOGIN = "has_completed_first_login"
    internal const val KEY_WELCOME_COMPLETED = "welcome_completed"
    private const val KEY_FRESH_WELCOME_PENDING = "fresh_welcome_pending"
    private const val KEY_RECORDED_FIRST_INSTALL_TIME = "recorded_first_install_time"

    const val DEVELOPER_NAME = "Omkar Jindas Jankar"
    const val MOBILE_PRIMARY = "8623010275"
    const val MOBILE_SECONDARY = "7620858973"
    const val DEVELOPER_ADDRESS_MARATHI = "मु. पो. पळसावडे, ता. माण, जि. सातारा."

    private val EXISTING_DATASTORE_FILES = listOf(
        "omkar_dairy_session.preferences_pb",
        "omkar_dairy_backup_prefs.preferences_pb",
        "omkar_dairy_sync_prefs.preferences_pb"
    )

    @Volatile
    private var snapshotShouldShow: Boolean? = null

    internal data class WelcomeEvaluationResult(
        val shouldShow: Boolean,
        val markCompleted: Boolean,
        val markPendingFresh: Boolean
    )

    /**
     * Pure evaluator for unit-testing all fresh-install, pending-reopen (including after
     * tapping Continue without completing login), first-login-completed, existing-user,
     * and app-update scenarios deterministically.
     */
    internal fun evaluateWelcomeDecision(
        hasCompletedFirstLogin: Boolean,
        freshWelcomePending: Boolean,
        recordedFirstInstallTime: Long,
        currentFirstInstallTime: Long,
        currentLastUpdateTime: Long,
        hasExistingAppArtifacts: Boolean
    ): WelcomeEvaluationResult {
        if (hasCompletedFirstLogin) {
            return WelcomeEvaluationResult(
                shouldShow = false,
                markCompleted = false,
                markPendingFresh = false
            )
        }

        // If this exact fresh installation was already identified on launch 1 and the user
        // closed/killed the app before completing their first successful login, keep showing
        // the Welcome / Contact screen on subsequent launches.
        if (freshWelcomePending &&
            recordedFirstInstallTime > 0L &&
            recordedFirstInstallTime == currentFirstInstallTime &&
            currentLastUpdateTime <= currentFirstInstallTime
        ) {
            return WelcomeEvaluationResult(
                shouldShow = true,
                markCompleted = false,
                markPendingFresh = false
            )
        }

        // App update detected: existing installation upgraded to a newer APK.
        val isAppUpdate = currentFirstInstallTime > 0L && currentLastUpdateTime > currentFirstInstallTime
        if (isAppUpdate || hasExistingAppArtifacts) {
            return WelcomeEvaluationResult(
                shouldShow = false,
                markCompleted = true,
                markPendingFresh = false
            )
        }

        // Genuinely fresh installation.
        return WelcomeEvaluationResult(
            shouldShow = true,
            markCompleted = false,
            markPendingFresh = true
        )
    }

    internal fun readInstallTimestamps(context: Context): Pair<Long, Long> {
        return runCatching {
            val pm = context.packageManager
            val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(context.packageName, 0)
            }
            pkgInfo.firstInstallTime to pkgInfo.lastUpdateTime
        }.getOrDefault(0L to 0L)
    }

    internal fun hasExistingAppArtifacts(context: Context): Boolean {
        val dbExists = runCatching {
            context.getDatabasePath(OmkarDairyDatabase.DATABASE_NAME).exists()
        }.getOrDefault(false)
        if (dbExists) return true

        val dataStoreDir = runCatching {
            File(context.applicationInfo.dataDir, "files/datastore")
        }.getOrNull()
        val legacyDataStoreDir = runCatching {
            File(context.applicationInfo.dataDir, "datastore")
        }.getOrNull()

        return listOfNotNull(dataStoreDir, legacyDataStoreDir).any { dir ->
            EXISTING_DATASTORE_FILES.any { fileName -> File(dir, fileName).exists() }
        }
    }

    /**
     * Evaluates fresh-install status synchronously on cold start before Room/DataStore
     * initialization creates database or preference files.
     */
    fun evaluateOnAppStart(context: Context): Boolean {
        val appContext = context.applicationContext ?: context
        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val persistedFirstLogin = prefs.getBoolean(KEY_HAS_COMPLETED_FIRST_LOGIN, false)
        val legacyCompleted = prefs.getBoolean(KEY_WELCOME_COMPLETED, false)
        val completed = persistedFirstLogin || legacyCompleted
        if (legacyCompleted && !persistedFirstLogin) {
            prefs.edit()
                .putBoolean(KEY_HAS_COMPLETED_FIRST_LOGIN, true)
                .putBoolean(KEY_FRESH_WELCOME_PENDING, false)
                .commit()
        }

        val pending = prefs.getBoolean(KEY_FRESH_WELCOME_PENDING, false)
        val recordedFirstInstall = prefs.getLong(KEY_RECORDED_FIRST_INSTALL_TIME, 0L)
        val (firstInstallTime, lastUpdateTime) = readInstallTimestamps(appContext)
        val hasArtifacts = if (!completed && !pending) hasExistingAppArtifacts(appContext) else false

        val decision = evaluateWelcomeDecision(
            hasCompletedFirstLogin = completed,
            freshWelcomePending = pending,
            recordedFirstInstallTime = recordedFirstInstall,
            currentFirstInstallTime = firstInstallTime,
            currentLastUpdateTime = lastUpdateTime,
            hasExistingAppArtifacts = hasArtifacts
        )

        if (decision.markCompleted) {
            prefs.edit()
                .putBoolean(KEY_HAS_COMPLETED_FIRST_LOGIN, true)
                .putBoolean(KEY_WELCOME_COMPLETED, true)
                .putBoolean(KEY_FRESH_WELCOME_PENDING, false)
                .putLong(KEY_RECORDED_FIRST_INSTALL_TIME, firstInstallTime)
                .commit()
        } else if (decision.markPendingFresh) {
            prefs.edit()
                .putBoolean(KEY_FRESH_WELCOME_PENDING, true)
                .putLong(KEY_RECORDED_FIRST_INSTALL_TIME, firstInstallTime)
                .commit()
        }

        snapshotShouldShow = decision.shouldShow
        return decision.shouldShow
    }

    fun shouldShowWelcome(context: Context): Boolean {
        return snapshotShouldShow ?: evaluateOnAppStart(context)
    }

    fun hasCompletedFirstLogin(context: Context): Boolean {
        val appContext = context.applicationContext ?: context
        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_HAS_COMPLETED_FIRST_LOGIN, false) ||
            prefs.getBoolean(KEY_WELCOME_COMPLETED, false)
    }

    /**
     * Permanently records that the user has completed their first successful authenticated login
     * (Admin, Owner, or Customer). Uses synchronous commit so process death immediately after
     * login cannot lose this flag. Never cleared on logout.
     */
    fun markFirstLoginCompleted(context: Context) {
        val appContext = context.applicationContext ?: context
        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (prefs.getBoolean(KEY_HAS_COMPLETED_FIRST_LOGIN, false)) {
            snapshotShouldShow = false
            return
        }
        val (firstInstallTime, _) = readInstallTimestamps(appContext)
        prefs.edit()
            .putBoolean(KEY_HAS_COMPLETED_FIRST_LOGIN, true)
            .putBoolean(KEY_WELCOME_COMPLETED, true)
            .putBoolean(KEY_FRESH_WELCOME_PENDING, false)
            .putLong(KEY_RECORDED_FIRST_INSTALL_TIME, firstInstallTime)
            .commit()
        snapshotShouldShow = false
    }

    internal fun resetSnapshotForTests() {
        snapshotShouldShow = null
    }

    /**
     * Builds an ACTION_DIAL intent that opens Android Dialer with the given number pre-filled.
     * Never places a call automatically and requires zero runtime permissions.
     */
    internal fun buildDialerIntent(phoneNumber: String): Intent {
        val cleanNumber = phoneNumber.filter { it.isDigit() }
        return Intent(Intent.ACTION_DIAL, Uri.parse("tel:$cleanNumber")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun openDialer(context: Context, phoneNumber: String): Boolean {
        return runCatching {
            context.startActivity(buildDialerIntent(phoneNumber))
            true
        }.getOrDefault(false)
    }

    /**
     * Builds a direct WhatsApp chat intent targeting the installed WhatsApp/WhatsApp Business package.
     * Never sends a message automatically and requires zero unnecessary permissions.
     */
    internal fun buildWhatsAppChatIntent(phoneNumber: String, whatsappPackage: String): Intent {
        val waPhone = WhatsAppShareHelper.normalizeWhatsAppPhone(phoneNumber)
            ?: "91${phoneNumber.filter { it.isDigit() }}"
        return Intent(
            Intent.ACTION_VIEW,
            Uri.parse("https://api.whatsapp.com/send?phone=$waPhone")
        ).apply {
            setPackage(whatsappPackage)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun openWhatsAppChat(context: Context, phoneNumber: String): Boolean {
        val whatsappPkg = WhatsAppShareHelper.findInstalledWhatsAppPackage(context) ?: return false
        return runCatching {
            context.startActivity(buildWhatsAppChatIntent(phoneNumber, whatsappPkg))
            true
        }.getOrDefault(false)
    }
}

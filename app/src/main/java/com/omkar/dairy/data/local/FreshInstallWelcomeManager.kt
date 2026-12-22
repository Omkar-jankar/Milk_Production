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
 * - Shows the welcome card ONLY on a genuinely fresh installation:
 *   1. `welcome_completed` is false
 *   2. `lastUpdateTime <= firstInstallTime` (never updated from an older version)
 *   3. No pre-existing Room DB (`omkar_dairy.db`) or DataStore session/prefs files
 *      exist before the fresh welcome flag is latched.
 * - App updates and existing users are immediately marked completed and never see the card.
 * - Once the user taps Continue, `welcome_completed = true` is persisted permanently.
 */
object FreshInstallWelcomeManager {
    const val PREFS_NAME = "dairysphere_welcome_prefs"
    private const val KEY_WELCOME_COMPLETED = "welcome_completed"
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
     * Pure evaluator for unit-testing all fresh-install, pending-reopen, Continue-dismissed,
     * existing-user, and app-update scenarios deterministically.
     */
    internal fun evaluateWelcomeDecision(
        welcomeCompleted: Boolean,
        freshWelcomePending: Boolean,
        recordedFirstInstallTime: Long,
        currentFirstInstallTime: Long,
        currentLastUpdateTime: Long,
        hasExistingAppArtifacts: Boolean
    ): WelcomeEvaluationResult {
        if (welcomeCompleted) {
            return WelcomeEvaluationResult(
                shouldShow = false,
                markCompleted = false,
                markPendingFresh = false
            )
        }

        // If this exact fresh installation was already identified on launch 1 and the user
        // closed the app before tapping Continue, keep showing until they tap Continue.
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
        val completed = prefs.getBoolean(KEY_WELCOME_COMPLETED, false)
        val pending = prefs.getBoolean(KEY_FRESH_WELCOME_PENDING, false)
        val recordedFirstInstall = prefs.getLong(KEY_RECORDED_FIRST_INSTALL_TIME, 0L)
        val (firstInstallTime, lastUpdateTime) = readInstallTimestamps(appContext)
        val hasArtifacts = if (!completed && !pending) hasExistingAppArtifacts(appContext) else false

        val decision = evaluateWelcomeDecision(
            welcomeCompleted = completed,
            freshWelcomePending = pending,
            recordedFirstInstallTime = recordedFirstInstall,
            currentFirstInstallTime = firstInstallTime,
            currentLastUpdateTime = lastUpdateTime,
            hasExistingAppArtifacts = hasArtifacts
        )

        if (decision.markCompleted) {
            prefs.edit()
                .putBoolean(KEY_WELCOME_COMPLETED, true)
                .putBoolean(KEY_FRESH_WELCOME_PENDING, false)
                .putLong(KEY_RECORDED_FIRST_INSTALL_TIME, firstInstallTime)
                .apply()
        } else if (decision.markPendingFresh) {
            prefs.edit()
                .putBoolean(KEY_FRESH_WELCOME_PENDING, true)
                .putLong(KEY_RECORDED_FIRST_INSTALL_TIME, firstInstallTime)
                .apply()
        }

        snapshotShouldShow = decision.shouldShow
        return decision.shouldShow
    }

    fun shouldShowWelcome(context: Context): Boolean {
        return snapshotShouldShow ?: evaluateOnAppStart(context)
    }

    fun markWelcomeCompleted(context: Context) {
        val appContext = context.applicationContext ?: context
        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val (firstInstallTime, _) = readInstallTimestamps(appContext)
        prefs.edit()
            .putBoolean(KEY_WELCOME_COMPLETED, true)
            .putBoolean(KEY_FRESH_WELCOME_PENDING, false)
            .putLong(KEY_RECORDED_FIRST_INSTALL_TIME, firstInstallTime)
            .apply()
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

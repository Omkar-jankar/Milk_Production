package com.omkar.dairy.debug

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.BuildConfig
import com.google.firebase.FirebaseApp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class DebugAuthDiagnosticSnapshot(
    val stage: String,
    val errorCode: String,
    val exceptionClass: String,
    val status: String,
    val timestampMillis: Long,
    val sequence: Long = 0L
)

data class DebugFirebaseInitSummary(
    val firebaseAppsCount: Int,
    val googleAppIdPresent: Boolean,
    val persistenceKeyAvailable: Boolean,
    val debugStoreFileCount: Int
)

/**
 * TEMPORARY DEBUG-ONLY diagnostic holder and local App Check debug secret reader.
 *
 * Security invariants:
 * - Lives strictly under `app/src/debug/` (release source set has an empty no-op stub).
 * - Never generates or writes a replacement App Check debug token.
 * - Never transmits, uploads, logs, or persists any token or error to disk/Room/Firestore/Analytics.
 * - Strips email-like, JWT-like, and long-numeric substrings from diagnostic metadata.
 */
object DebugAuthDiagnostics {
    const val APP_CHECK_STORE_PREFIX = "com.google.firebase.appcheck.debug.store."
    const val APP_CHECK_SECRET_KEY = "com.google.firebase.appcheck.debug.DEBUG_SECRET"

    private val EMAIL_LIKE = Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}")
    private val JWT_LIKE = Regex("eyJ[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+\\.?[A-Za-z0-9_-]*")
    private val LONG_NUMBER = Regex("\\d{8,}")
    private val SAFE_LABEL = Regex("[^A-Za-z0-9_.:/-]")

    private val _sequenceCounter = java.util.concurrent.atomic.AtomicLong(0L)

    private val _lastDiagnostic = MutableStateFlow<DebugAuthDiagnosticSnapshot?>(null)
    val lastDiagnostic: StateFlow<DebugAuthDiagnosticSnapshot?> = _lastDiagnostic.asStateFlow()

    private val _initDiagnostics = MutableStateFlow<Map<String, DebugAuthDiagnosticSnapshot>>(emptyMap())
    val initDiagnostics: StateFlow<Map<String, DebugAuthDiagnosticSnapshot>> = _initDiagnostics.asStateFlow()

    fun recordStage(
        stage: String,
        errorCode: String? = null,
        exceptionClass: String? = null,
        status: String? = null
    ) {
        if (!BuildConfig.DEBUG) return
        val now = System.currentTimeMillis()
        val seq = _sequenceCounter.incrementAndGet()
        _lastDiagnostic.value = DebugAuthDiagnosticSnapshot(
            stage = sanitizeValue(stage, fallback = "UNKNOWN", maxLen = 48),
            errorCode = sanitizeValue(errorCode, fallback = "NONE", maxLen = 64),
            exceptionClass = sanitizeValue(exceptionClass, fallback = "NONE", maxLen = 64),
            status = sanitizeValue(status, fallback = "UNKNOWN", maxLen = 64),
            timestampMillis = now,
            sequence = seq
        )
    }

    fun recordInitDiagnostic(
        component: String,
        status: String,
        errorCode: String? = null,
        exceptionClass: String? = null
    ) {
        if (!BuildConfig.DEBUG) return
        val key = sanitizeValue(component, fallback = "UNKNOWN", maxLen = 32)
        val snap = DebugAuthDiagnosticSnapshot(
            stage = key,
            errorCode = sanitizeValue(errorCode, fallback = "NONE", maxLen = 64),
            exceptionClass = sanitizeValue(exceptionClass, fallback = "NONE", maxLen = 64),
            status = sanitizeValue(status, fallback = "UNKNOWN", maxLen = 64),
            timestampMillis = System.currentTimeMillis(),
            sequence = _sequenceCounter.incrementAndGet()
        )
        _initDiagnostics.value = _initDiagnostics.value + (key to snap)
    }

    fun clearLastDiagnostic() {
        _lastDiagnostic.value = null
    }

    internal fun clearAllForTests() {
        _lastDiagnostic.value = null
        _initDiagnostics.value = emptyMap()
        _sequenceCounter.set(0L)
    }

    /**
     * Reads non-sensitive Firebase initialization facts strictly read-only.
     * Never initializes FirebaseApp, generates tokens, or exposes keys/filenames.
     */
    fun readFirebaseInitSummary(context: Context): DebugFirebaseInitSummary {
        val appsCount = runCatching { FirebaseApp.getApps(context).size }.getOrDefault(-1)
        val googleAppIdPresent = runCatching {
            val resId = context.resources.getIdentifier("google_app_id", "string", context.packageName)
            resId != 0 && context.getString(resId).isNotBlank()
        }.getOrDefault(false)
        val persistenceKeyAvailable = runCatching {
            FirebaseApp.getApps(context).firstOrNull()?.persistenceKey?.isNotBlank() == true
        }.getOrDefault(false)
        val storeFileCount = runCatching {
            val prefsDir = context.applicationInfo?.dataDir?.let { java.io.File(it, "shared_prefs") }
            if (prefsDir != null && prefsDir.exists() && prefsDir.isDirectory) {
                prefsDir.listFiles { _, name ->
                    name.startsWith(APP_CHECK_STORE_PREFIX) && name.endsWith(".xml")
                }?.size ?: 0
            } else {
                0
            }
        }.getOrDefault(-1)
        return DebugFirebaseInitSummary(
            firebaseAppsCount = appsCount,
            googleAppIdPresent = googleAppIdPresent,
            persistenceKeyAvailable = persistenceKeyAvailable,
            debugStoreFileCount = storeFileCount
        )
    }

    /**
     * Reads the existing Firebase App Check debug secret directly from the SDK's local
     * SharedPreferences without modifying it, initializing FirebaseApp, or generating a replacement.
     */
    fun readAppCheckDebugSecret(
        context: Context,
        persistenceKeyOverride: String? = null
    ): String? {
        if (!BuildConfig.DEBUG) return null
        val persistenceKey = persistenceKeyOverride?.takeIf { it.isNotBlank() }
            ?: runCatching {
                FirebaseApp.getApps(context).firstOrNull()?.persistenceKey
            }.getOrNull()
            ?: return null

        val prefsName = "$APP_CHECK_STORE_PREFIX$persistenceKey"
        return runCatching {
            val prefs = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
            prefs.getString(APP_CHECK_SECRET_KEY, null)?.takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    /**
     * Fallback lookup scanning only local app shared_prefs files prefixed with
     * `com.google.firebase.appcheck.debug.store.` if FirebaseApp.persistenceKey differs or is unavailable.
     * Strictly read-only; never creates or modifies preferences.
     */
    fun readAppCheckDebugSecretOrFallback(context: Context): String? {
        readAppCheckDebugSecret(context)?.let { return it }
        val prefsDir = context.applicationInfo?.dataDir?.let { java.io.File(it, "shared_prefs") }
            ?: return null
        if (!prefsDir.exists() || !prefsDir.isDirectory) return null
        val files = prefsDir.listFiles { _, name ->
            name.startsWith(APP_CHECK_STORE_PREFIX) && name.endsWith(".xml")
        } ?: return null
        for (file in files) {
            val prefsName = file.name.removeSuffix(".xml")
            val secret = runCatching {
                context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
                    .getString(APP_CHECK_SECRET_KEY, null)
                    ?.takeIf { it.isNotBlank() }
            }.getOrNull()
            if (secret != null) return secret
        }
        return null
    }

    fun maskSecret(secret: String?): String {
        if (secret.isNullOrBlank()) return "Not generated yet"
        val trimmed = secret.trim()
        if (trimmed.length <= 6) return "••••••"
        val tail = trimmed.takeLast(4)
        return "••••••••-••••-••••-••••-••••••••$tail"
    }

    fun sanitizeValue(raw: String?, fallback: String, maxLen: Int): String {
        val cleaned = raw?.trim().orEmpty()
        if (cleaned.isEmpty()) return fallback
        if (EMAIL_LIKE.containsMatchIn(cleaned) || JWT_LIKE.containsMatchIn(cleaned)) {
            return "REDACTED"
        }
        val redactedNums = LONG_NUMBER.replace(cleaned, "REDACTED")
        val normalized = SAFE_LABEL.replace(redactedNums, "_").take(maxLen)
        return normalized.ifBlank { fallback }
    }

    internal fun copySecretSensitive(context: Context, secret: String): Boolean {
        return runCatching {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                ?: return false
            val clip = ClipData.newPlainText("App Check Debug Secret", secret)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                clip.description.extras = PersistableBundle().apply {
                    putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
                }
            }
            clipboard.setPrimaryClip(clip)
            true
        }.getOrDefault(false)
    }
}

@Composable
fun DebugAuthDiagnosticsTrigger(
    modifier: Modifier = Modifier
) {
    if (!BuildConfig.DEBUG) return

    var showDialog by remember { mutableStateOf(false) }

    OutlinedButton(
        onClick = { showDialog = true },
        shape = RoundedCornerShape(12.dp),
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .testTag("debug_auth_diagnostics_button")
    ) {
        Icon(
            imageVector = Icons.Rounded.BugReport,
            contentDescription = "Open debug authentication diagnostics",
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = "Debug Diagnostics (DEV ONLY)",
            style = MaterialTheme.typography.labelLarge
        )
    }

    if (showDialog) {
        DebugAuthDiagnosticsDialog(onDismiss = { showDialog = false })
    }
}

@Composable
internal fun DebugAuthDiagnosticsDialog(
    onDismiss: () -> Unit,
    persistenceKeyOverride: String? = null
) {
    if (!BuildConfig.DEBUG) return

    val context = LocalContext.current
    val lastDiag by DebugAuthDiagnostics.lastDiagnostic.collectAsStateWithLifecycle()
    val initDiags by DebugAuthDiagnostics.initDiagnostics.collectAsStateWithLifecycle()
    var refreshTick by remember { mutableStateOf(0) }
    var secretVisible by remember { mutableStateOf(false) }
    var copiedNotice by remember { mutableStateOf(false) }

    val initSummary = remember(refreshTick) {
        DebugAuthDiagnostics.readFirebaseInitSummary(context)
    }

    val debugSecret = remember(refreshTick, persistenceKeyOverride) {
        if (persistenceKeyOverride != null) {
            DebugAuthDiagnostics.readAppCheckDebugSecret(context, persistenceKeyOverride)
        } else {
            DebugAuthDiagnostics.readAppCheckDebugSecretOrFallback(context)
        }
    }

    val timeFormatter = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("debug_auth_diagnostics_dialog"),
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.BugReport,
                    contentDescription = "Debug diagnostics icon",
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Debug Auth Diagnostics",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WarningAmber,
                            contentDescription = "Security warning",
                            tint = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = "DEBUG BUILD ONLY: Do not share this App Check secret. It stays strictly on this device and is never logged or uploaded.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                }

                Card(
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Firebase App Check Debug Secret",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = if (debugSecret != null) {
                                "Status: Existing SDK secret found locally"
                            } else {
                                "Status: No local SDK secret found yet. Try one online action or relaunch, then tap Refresh."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = if (secretVisible && debugSecret != null) {
                                debugSecret
                            } else {
                                DebugAuthDiagnostics.maskSecret(debugSecret)
                            },
                            style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                            modifier = Modifier.testTag("debug_token_value")
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { secretVisible = !secretVisible },
                                enabled = debugSecret != null,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("debug_token_toggle_visibility")
                            ) {
                                Icon(
                                    imageVector = if (secretVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                    contentDescription = if (secretVisible) "Hide secret" else "Show secret",
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(if (secretVisible) "Hide" else "Show")
                            }
                            OutlinedButton(
                                onClick = {
                                    if (debugSecret != null) {
                                        copiedNotice = DebugAuthDiagnostics.copySecretSensitive(context, debugSecret)
                                    }
                                },
                                enabled = debugSecret != null,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("debug_token_copy_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ContentCopy,
                                    contentDescription = "Copy debug secret",
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(if (copiedNotice) "Copied" else "Copy")
                            }
                        }
                        TextButton(
                            onClick = {
                                copiedNotice = false
                                refreshTick++
                            },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("debug_token_refresh_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Refresh local secret",
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Refresh Local Read")
                        }
                    }
                }

                HorizontalDivider()

                Card(
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "Firebase Initialization Status",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                        DiagnosticRow("FirebaseApp Count", initSummary.firebaseAppsCount.toString(), "debug_init_apps_count")
                        DiagnosticRow("google_app_id Present", if (initSummary.googleAppIdPresent) "YES" else "NO", "debug_init_app_id_present")
                        DiagnosticRow("persistenceKey Available", if (initSummary.persistenceKeyAvailable) "YES" else "NO", "debug_init_persistence_key")
                        DiagnosticRow("AppCheck Store Files", initSummary.debugStoreFileCount.toString(), "debug_init_store_files")
                        for (component in listOf("FIREBASE_APP", "APP_CHECK", "FIREBASE_AUTH", "FIRESTORE")) {
                            val entry = initDiags[component]
                            if (entry != null) {
                                DiagnosticRow(
                                    label = component,
                                    value = "${entry.status} | code=${entry.errorCode} | ex=${entry.exceptionClass}",
                                    valueTestTag = "debug_init_${component.lowercase(Locale.US)}"
                                )
                            }
                        }
                    }
                }

                HorizontalDivider()

                Card(
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "Last Admin Login Diagnostic",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                        val snap = lastDiag
                        if (snap == null) {
                            Text(
                                text = "No Admin login attempt recorded in this session yet.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.testTag("debug_stage_empty")
                            )
                        } else {
                            DiagnosticRow("Event #", "#${snap.sequence}", "debug_sequence_value")
                            DiagnosticRow("Stage", snap.stage, "debug_stage_value")
                            DiagnosticRow("Error Code", snap.errorCode, "debug_error_code_value")
                            DiagnosticRow("Exception", snap.exceptionClass, "debug_exception_value")
                            DiagnosticRow("Status", snap.status, "debug_status_value")
                            DiagnosticRow("Time", timeFormatter.format(Date(snap.timestampMillis)), "debug_time_value")
                            Spacer(modifier = Modifier.height(4.dp))
                            TextButton(
                                onClick = { DebugAuthDiagnostics.clearLastDiagnostic() },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("debug_clear_stage_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = "Clear last diagnostic",
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Clear")
                            }
                        }
                    }
                }

                Text(
                    text = "This panel excludes passwords, emails, UIDs, ID tokens, and refresh tokens. Release builds omit all diagnostic code.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("debug_auth_diagnostics_close")
            ) {
                Text("Close")
            }
        }
    )
}

@Composable
private fun DiagnosticRow(label: String, value: String, valueTestTag: String) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
            fontWeight = FontWeight.Medium,
            modifier = Modifier.testTag(valueTestTag)
        )
    }
}

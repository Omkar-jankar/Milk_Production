package com.omkar.dairy.data.admin

import com.example.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Fixed allowlist of Admin login diagnostic stages.
 * Never add fields that could hold passwords, tokens, emails, mobile numbers, UIDs, or PII.
 */
enum class AdminLoginStage {
    INPUT_VALIDATION,
    AUTH_INIT,
    FIRESTORE_INIT,
    FIREBASE_SIGN_IN,
    UID_CHECK,
    CLAIMS_CHECK,
    FIRESTORE_ADMIN_DOC,
    POST_AUTH_VERIFY,
    ROOM_SYNC,
    VERIFIED
}

enum class AdminDiagnosticStatus {
    PASS,
    FAIL,
    NOT_REACHED
}

data class AdminStageDiagnostic(
    val stage: AdminLoginStage,
    val status: AdminDiagnosticStatus = AdminDiagnosticStatus.NOT_REACHED,
    val errorCode: String? = null,
    val exceptionClass: String? = null,
    val flags: Map<String, Boolean> = emptyMap()
)

data class AdminLoginDiagnosticReport(
    val attemptTimestampMillis: Long,
    val stages: List<AdminStageDiagnostic>
) {
    fun stage(stage: AdminLoginStage): AdminStageDiagnostic {
        return stages.firstOrNull { it.stage == stage } ?: AdminStageDiagnostic(stage)
    }

    /**
     * Produces a safe, PII-free plain-text report suitable for sharing via clipboard.
     * Contains only stage names, PASS/FAIL/NOT_REACHED statuses, sanitized error codes,
     * simple exception class names, and boolean verification flags.
     */
    fun formatPlainTextReport(): String = buildString {
        appendLine("DairySphere Admin Login Diagnostic Report (DEBUG ONLY)")
        appendLine("AttemptTimestampMs: $attemptTimestampMillis")
        stages.forEach { entry ->
            append("- ${entry.stage.name}: ${entry.status.name}")
            entry.errorCode?.let { append(" | code=$it") }
            entry.exceptionClass?.let { append(" | exception=$it") }
            if (entry.flags.isNotEmpty()) {
                val flagsText = entry.flags.entries.joinToString(", ") { (k, v) -> "$k=$v" }
                append(" | $flagsText")
            }
            appendLine()
        }
    }.trimEnd()
}

/**
 * Temporary, strictly in-memory, `BuildConfig.DEBUG`-only tracker for the LAST Admin login attempt.
 * - No-op in release builds (`!BuildConfig.DEBUG`).
 * - Never persisted to Room, DataStore, files, or sent over network.
 * - Never stores passwords, tokens, emails, mobile numbers, UIDs, customer/dairy data, or API keys.
 */
object AdminLoginDiagnosticTracker {
    private val SAFE_TOKEN_REGEX = Regex("^[A-Za-z0-9_.-]{1,64}$")

    private val _report = MutableStateFlow<AdminLoginDiagnosticReport?>(null)
    val report: StateFlow<AdminLoginDiagnosticReport?> = _report.asStateFlow()

    @Volatile
    internal var debugEnabledOverrideForTests: Boolean? = null

    private fun isEnabled(): Boolean = debugEnabledOverrideForTests ?: BuildConfig.DEBUG

    private fun sanitizeToken(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val trimmed = raw.trim()
        return if (SAFE_TOKEN_REGEX.matches(trimmed)) trimmed else "REDACTED"
    }

    fun beginAttempt(timestampMillis: Long = System.currentTimeMillis()) {
        if (!isEnabled()) return
        val initialStages = AdminLoginStage.entries.map { AdminStageDiagnostic(it) }
        _report.value = AdminLoginDiagnosticReport(
            attemptTimestampMillis = timestampMillis,
            stages = initialStages
        )
    }

    fun recordStage(
        stage: AdminLoginStage,
        status: AdminDiagnosticStatus,
        errorCode: String? = null,
        exceptionClass: String? = null,
        flags: Map<String, Boolean> = emptyMap()
    ) {
        if (!isEnabled()) return
        val current = _report.value ?: AdminLoginDiagnosticReport(
            attemptTimestampMillis = System.currentTimeMillis(),
            stages = AdminLoginStage.entries.map { AdminStageDiagnostic(it) }
        )
        val safeFlags = flags.filterKeys { SAFE_TOKEN_REGEX.matches(it) }
        val updatedEntry = AdminStageDiagnostic(
            stage = stage,
            status = status,
            errorCode = sanitizeToken(errorCode),
            exceptionClass = sanitizeToken(exceptionClass),
            flags = safeFlags
        )
        _report.value = current.copy(
            stages = current.stages.map { existing ->
                if (existing.stage == stage) updatedEntry else existing
            }
        )
    }

    fun clear() {
        _report.value = null
    }
}

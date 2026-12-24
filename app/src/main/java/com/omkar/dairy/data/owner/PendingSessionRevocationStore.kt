package com.omkar.dairy.data.owner

import android.content.Context
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject

private val Context.pendingRevocationsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "omkar_dairy_pending_revocations"
)

/**
 * Persisted cloud session revocation retry entry.
 * Security invariant: stores strictly identifiers and retry metadata — NEVER passwords,
 * auth tokens, emails, or sensitive credentials.
 */
data class PendingSessionRevocation(
    val tenantDairyId: String,
    val ownerUid: String,
    val sessionId: String,
    val reason: String,
    val createdAtMillis: Long,
    val attemptCount: Int = 0,
    val nextRetryAtMillis: Long = 0L,
    val lastDiagnosticCode: String? = null
)

data class RevocationRetrySummary(
    val revokedCount: Int = 0,
    val alreadyRevokedCount: Int = 0,
    val stillPendingCount: Int = 0,
    val droppedPermanentCount: Int = 0,
    val lastDiagnosticCode: String? = null,
    val failedEntries: List<Pair<String, String>> = emptyList(),
    val droppedEntries: List<Pair<String, String>> = emptyList()
)

class PendingSessionRevocationStore(
    private val context: Context,
    dataStoreOverride: DataStore<Preferences>? = null
) {
    companion object {
        private const val TAG = "RevocationRetryQueue"
        const val BASE_BACKOFF_MILLIS: Long = 30_000L
        const val MAX_BACKOFF_MILLIS: Long = 60L * 60L * 1000L
        const val MAX_RETRY_ATTEMPTS: Int = 8
        private const val MAX_QUEUE_ENTRIES: Int = 50

        fun computeBackoffMillis(attemptCount: Int): Long {
            val safeShift = (attemptCount - 1).coerceIn(0, 10)
            val delay = BASE_BACKOFF_MILLIS * (1L shl safeShift)
            return delay.coerceAtMost(MAX_BACKOFF_MILLIS)
        }
    }

    private val store: DataStore<Preferences> by lazy {
        dataStoreOverride ?: context.pendingRevocationsDataStore
    }

    private object Keys {
        val PENDING_JSON = stringPreferencesKey("pending_revocations_json")
        val LAST_DIAGNOSTIC = stringPreferencesKey("last_revocation_diagnostic")
    }

    suspend fun enqueue(
        tenantDairyId: String,
        ownerUid: String,
        sessionId: String,
        reason: String,
        diagnosticCode: String? = null,
        nowMillis: Long = System.currentTimeMillis()
    ) {
        if (tenantDairyId.isBlank() || ownerUid.isBlank() || sessionId.isBlank()) return
        val safeReason = reason.trim().take(160).ifBlank { "Owner signed out" }
        val safeCode = diagnosticCode?.trim()?.take(64)
        store.edit { prefs ->
            val current = decodeList(prefs[Keys.PENDING_JSON]).toMutableList()
            val existingIdx = current.indexOfFirst {
                it.tenantDairyId == tenantDairyId && it.sessionId == sessionId
            }
            if (existingIdx >= 0) {
                val existing = current[existingIdx]
                current[existingIdx] = existing.copy(
                    ownerUid = ownerUid,
                    reason = safeReason,
                    lastDiagnosticCode = safeCode ?: existing.lastDiagnosticCode
                )
            } else {
                current.add(
                    PendingSessionRevocation(
                        tenantDairyId = tenantDairyId,
                        ownerUid = ownerUid,
                        sessionId = sessionId,
                        reason = safeReason,
                        createdAtMillis = nowMillis,
                        attemptCount = 0,
                        nextRetryAtMillis = nowMillis,
                        lastDiagnosticCode = safeCode
                    )
                )
            }
            val bounded = if (current.size > MAX_QUEUE_ENTRIES) {
                current.takeLast(MAX_QUEUE_ENTRIES)
            } else {
                current
            }
            prefs[Keys.PENDING_JSON] = encodeList(bounded)
            prefs[Keys.LAST_DIAGNOSTIC] = "PENDING_COUNT=${bounded.size}${safeCode?.let { ",CODE=$it" }.orEmpty()}"
        }
    }

    suspend fun getAllPending(): List<PendingSessionRevocation> {
        return decodeList(store.data.first()[Keys.PENDING_JSON])
    }

    suspend fun getDuePending(
        tenantDairyId: String,
        ownerUid: String,
        nowMillis: Long = System.currentTimeMillis()
    ): List<PendingSessionRevocation> {
        return getAllPending().filter {
            it.tenantDairyId == tenantDairyId &&
                it.ownerUid == ownerUid &&
                it.attemptCount < MAX_RETRY_ATTEMPTS &&
                it.nextRetryAtMillis <= nowMillis
        }
    }

    suspend fun getLastDiagnosticSummary(): String? = store.data.first()[Keys.LAST_DIAGNOSTIC]

    suspend fun remove(tenantDairyId: String, sessionId: String) {
        store.edit { prefs ->
            val filtered = decodeList(prefs[Keys.PENDING_JSON]).filterNot {
                it.tenantDairyId == tenantDairyId && it.sessionId == sessionId
            }
            prefs[Keys.PENDING_JSON] = encodeList(filtered)
            if (filtered.isEmpty()) {
                prefs[Keys.LAST_DIAGNOSTIC] = "PENDING_COUNT=0"
            } else {
                prefs[Keys.LAST_DIAGNOSTIC] = "PENDING_COUNT=${filtered.size}"
            }
        }
    }

    suspend fun recordRetryFailure(
        tenantDairyId: String,
        sessionId: String,
        diagnosticCode: String,
        nowMillis: Long = System.currentTimeMillis()
    ): Boolean {
        val safeCode = diagnosticCode.trim().take(64).ifBlank { "RETRY_FAILED" }
        var keptInQueue = false
        store.edit { prefs ->
            val current = decodeList(prefs[Keys.PENDING_JSON]).toMutableList()
            val idx = current.indexOfFirst {
                it.tenantDairyId == tenantDairyId && it.sessionId == sessionId
            }
            if (idx >= 0) {
                val existing = current[idx]
                val nextAttempts = existing.attemptCount + 1
                if (nextAttempts >= MAX_RETRY_ATTEMPTS) {
                    current.removeAt(idx)
                    prefs[Keys.LAST_DIAGNOSTIC] = "DROPPED_MAX_RETRIES=$safeCode"
                    keptInQueue = false
                } else {
                    val backoff = computeBackoffMillis(nextAttempts)
                    current[idx] = existing.copy(
                        attemptCount = nextAttempts,
                        nextRetryAtMillis = nowMillis + backoff,
                        lastDiagnosticCode = safeCode
                    )
                    prefs[Keys.LAST_DIAGNOSTIC] = "RETRY_SCHEDULED=$safeCode,ATTEMPT=$nextAttempts"
                    keptInQueue = true
                }
                prefs[Keys.PENDING_JSON] = encodeList(current)
            }
        }
        return keptInQueue
    }

    suspend fun recordPermanentDrop(
        tenantDairyId: String,
        sessionId: String,
        diagnosticCode: String
    ) {
        val safeCode = diagnosticCode.trim().take(64).ifBlank { "PERMANENT_ERROR" }
        store.edit { prefs ->
            val filtered = decodeList(prefs[Keys.PENDING_JSON]).filterNot {
                it.tenantDairyId == tenantDairyId && it.sessionId == sessionId
            }
            prefs[Keys.PENDING_JSON] = encodeList(filtered)
            prefs[Keys.LAST_DIAGNOSTIC] = "DROPPED_PERMANENT=$safeCode"
        }
    }

    /**
     * Processes all due pending revocations scoped strictly to [tenantDairyId] and [ownerUid].
     * - Revoked / AlreadyRevoked -> removed idempotently.
     * - Permanent non-retryable error (e.g. PERMISSION_DENIED, VALIDATION_ERROR) -> dropped (no infinite loop).
     * - Temporary network/transient error -> kept pending with exponential backoff.
     */
    suspend fun processDueRevocations(
        gateway: OwnerCloudAuthGateway,
        tenantDairyId: String,
        ownerUid: String,
        nowMillis: Long = System.currentTimeMillis()
    ): RevocationRetrySummary {
        if (!gateway.isConfigured() || tenantDairyId.isBlank() || ownerUid.isBlank()) {
            return RevocationRetrySummary()
        }
        val due = getDuePending(tenantDairyId, ownerUid, nowMillis)
        if (due.isEmpty()) return RevocationRetrySummary()

        var revoked = 0
        var alreadyRevoked = 0
        var stillPending = 0
        var dropped = 0
        var lastCode: String? = null
        val failedEntries = mutableListOf<Pair<String, String>>()
        val droppedEntries = mutableListOf<Pair<String, String>>()

        for (item in due) {
            when (
                val outcome = gateway.revokeDeviceSessionClassified(
                    tenantDairyId = item.tenantDairyId,
                    ownerUid = item.ownerUid,
                    sessionId = item.sessionId,
                    reason = item.reason
                )
            ) {
                CloudRevocationOutcome.Revoked -> {
                    remove(item.tenantDairyId, item.sessionId)
                    revoked++
                }
                CloudRevocationOutcome.AlreadyRevoked -> {
                    remove(item.tenantDairyId, item.sessionId)
                    alreadyRevoked++
                }
                is CloudRevocationOutcome.Failed -> {
                    lastCode = outcome.diagnosticCode
                    if (outcome.retryable) {
                        val kept = recordRetryFailure(
                            tenantDairyId = item.tenantDairyId,
                            sessionId = item.sessionId,
                            diagnosticCode = outcome.diagnosticCode,
                            nowMillis = nowMillis
                        )
                        if (kept) {
                            stillPending++
                            failedEntries.add(item.sessionId to outcome.diagnosticCode)
                        } else {
                            dropped++
                            droppedEntries.add(item.sessionId to outcome.diagnosticCode)
                        }
                    } else {
                        Log.w(TAG, "Dropping non-retryable session revocation (${outcome.diagnosticCode})")
                        recordPermanentDrop(
                            tenantDairyId = item.tenantDairyId,
                            sessionId = item.sessionId,
                            diagnosticCode = outcome.diagnosticCode
                        )
                        dropped++
                        droppedEntries.add(item.sessionId to outcome.diagnosticCode)
                    }
                }
            }
        }
        return RevocationRetrySummary(
            revokedCount = revoked,
            alreadyRevokedCount = alreadyRevoked,
            stillPendingCount = stillPending,
            droppedPermanentCount = dropped,
            lastDiagnosticCode = lastCode,
            failedEntries = failedEntries,
            droppedEntries = droppedEntries
        )
    }

    private fun encodeList(items: List<PendingSessionRevocation>): String {
        val array = JSONArray()
        items.forEach { item ->
            array.put(
                JSONObject().apply {
                    put("tenantDairyId", item.tenantDairyId)
                    put("ownerUid", item.ownerUid)
                    put("sessionId", item.sessionId)
                    put("reason", item.reason)
                    put("createdAtMillis", item.createdAtMillis)
                    put("attemptCount", item.attemptCount)
                    put("nextRetryAtMillis", item.nextRetryAtMillis)
                    if (!item.lastDiagnosticCode.isNullOrBlank()) {
                        put("lastDiagnosticCode", item.lastDiagnosticCode)
                    }
                }
            )
        }
        return array.toString()
    }

    private fun decodeList(raw: String?): List<PendingSessionRevocation> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val tenant = obj.optString("tenantDairyId").trim()
                    val uid = obj.optString("ownerUid").trim()
                    val sid = obj.optString("sessionId").trim()
                    if (tenant.isBlank() || uid.isBlank() || sid.isBlank()) continue
                    add(
                        PendingSessionRevocation(
                            tenantDairyId = tenant,
                            ownerUid = uid,
                            sessionId = sid,
                            reason = obj.optString("reason").ifBlank { "Owner signed out" },
                            createdAtMillis = obj.optLong("createdAtMillis", 0L),
                            attemptCount = obj.optInt("attemptCount", 0).coerceAtLeast(0),
                            nextRetryAtMillis = obj.optLong("nextRetryAtMillis", 0L),
                            lastDiagnosticCode = obj.optString("lastDiagnosticCode").takeIf { it.isNotBlank() }
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }
}

package com.omkar.dairy.data.audit

import com.omkar.dairy.data.entity.AuditHistoryEntity
import com.omkar.dairy.data.entity.OwnerEntity
import com.omkar.dairy.data.local.OmkarDairyDatabase
import com.omkar.dairy.domain.model.AuditActionType
import com.omkar.dairy.domain.model.AuditModule
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

data class FieldDiff(
    val field: String,
    val oldValue: String?,
    val newValue: String?
)

/**
 * Phase 9: Centralized, immutable Audit History recorder.
 * - Resolves performer strictly from registered OwnerEntity (no fake employees).
 * - Redacts sensitive fields (`password`, `pin`, `hash`, `recoveryKey`, `passphrase`, `token`, `secret`).
 * - Produces clean JSON snapshots + field-level diff summaries.
 * - Intended to be called inside active Room database transactions alongside domain mutations.
 */
object AuditRecorder {

    private val SENSITIVE_KEY_TOKENS = listOf(
        "password", "pin", "hash", "recoverykey", "recovery_key",
        "passphrase", "token", "secret", "credential"
    )

    suspend fun resolveActorName(database: OmkarDairyDatabase): String {
        val owner: OwnerEntity? = database.ownerDao().getOwner()
        return owner?.ownerName?.takeIf { it.isNotBlank() } ?: "Dairy Owner"
    }

    fun isSensitiveKey(key: String): Boolean {
        val lower = key.lowercase(Locale.US)
        return SENSITIVE_KEY_TOKENS.any { token -> lower.contains(token) }
    }

    fun sanitizeValue(key: String, value: Any?): String? {
        if (value == null) return null
        if (isSensitiveKey(key)) return "[REDACTED]"
        val str = value.toString().trim()
        return if (str.isEmpty()) null else str
    }

    fun sanitizeJsonObject(raw: JSONObject): JSONObject {
        val clean = JSONObject()
        val keys = raw.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            if (isSensitiveKey(key)) {
                clean.put(key, "[REDACTED]")
            } else {
                val value = raw.opt(key)
                when (value) {
                    is JSONObject -> clean.put(key, sanitizeJsonObject(value))
                    is JSONArray -> {
                        val arr = JSONArray()
                        for (i in 0 until value.length()) {
                            val elem = value.opt(i)
                            if (elem is JSONObject) {
                                arr.put(sanitizeJsonObject(elem))
                            } else {
                                arr.put(elem)
                            }
                        }
                        clean.put(key, arr)
                    }
                    else -> clean.put(key, value)
                }
            }
        }
        return clean
    }

    fun snapshotJson(fields: Map<String, Any?>): String {
        val json = JSONObject()
        for ((k, v) in fields) {
            if (isSensitiveKey(k)) {
                json.put(k, "[REDACTED]")
            } else if (v != null) {
                json.put(k, v)
            }
        }
        return json.toString()
    }

    fun computeFieldDiffs(
        before: Map<String, Any?>,
        after: Map<String, Any?>
    ): List<FieldDiff> {
        val allKeys = LinkedHashSet<String>().apply {
            addAll(before.keys)
            addAll(after.keys)
        }
        val diffs = mutableListOf<FieldDiff>()
        for (key in allKeys) {
            val oldVal = sanitizeValue(key, before[key])
            val newVal = sanitizeValue(key, after[key])
            if (oldVal != newVal) {
                diffs.add(FieldDiff(field = key, oldValue = oldVal, newValue = newVal))
            }
        }
        return diffs
    }

    fun formatDiffSummary(diffs: List<FieldDiff>, fallback: String = ""): String {
        if (diffs.isEmpty()) return fallback
        return diffs.joinToString(separator = "\n") { diff ->
            val oldDisplay = diff.oldValue ?: "-"
            val newDisplay = diff.newValue ?: "-"
            "${diff.field}: $oldDisplay -> $newDisplay"
        }
    }

    suspend fun recordInTransaction(
        database: OmkarDairyDatabase,
        module: AuditModule,
        action: AuditActionType,
        recordId: String,
        recordTitle: String?,
        previousValue: String? = null,
        newValue: String? = null,
        diffSummary: String? = null,
        reasonOrRemark: String? = null,
        customerId: Long? = null,
        customerCodeSnapshot: String? = null,
        performedByOverride: String? = null,
        createdAtMillis: Long = System.currentTimeMillis()
    ): AuditHistoryEntity {
        val actor = performedByOverride?.takeIf { it.isNotBlank() } ?: resolveActorName(database)
        val dateStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(createdAtMillis))
        val timeStr = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(createdAtMillis))
        val auditUuid = "AUD_${createdAtMillis}_${UUID.randomUUID().toString().replace("-", "").take(10)}"

        val sanitizedPrev = sanitizeTextPayload(previousValue)
        val sanitizedNew = sanitizeTextPayload(newValue)
        val sanitizedDiff = sanitizeTextPayload(diffSummary)
        val sanitizedReason = reasonOrRemark?.trim()?.takeIf { it.isNotEmpty() }?.take(500)

        val entity = AuditHistoryEntity(
            auditUuid = auditUuid,
            moduleName = module.name,
            recordId = recordId,
            recordTitle = recordTitle?.take(160),
            actionType = action.name,
            actionDate = dateStr,
            actionTime = timeStr,
            performedBy = actor,
            previousValue = sanitizedPrev,
            newValue = sanitizedNew,
            diffSummary = sanitizedDiff,
            reasonOrRemark = sanitizedReason,
            customerId = customerId,
            customerCodeSnapshot = customerCodeSnapshot,
            syncStatus = "PENDING",
            createdAt = createdAtMillis
        )
        val id = database.auditHistoryDao().insert(entity)
        return entity.copy(auditId = id)
    }

    private fun sanitizeTextPayload(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val trimmed = raw.trim()
        if (trimmed.startsWith("{") && trimmed.endsWith("}")) {
            val parsed = runCatching { sanitizeJsonObject(JSONObject(trimmed)).toString() }.getOrNull()
            if (parsed != null) return parsed.take(16000)
        }
        return trimmed.take(16000)
    }
}

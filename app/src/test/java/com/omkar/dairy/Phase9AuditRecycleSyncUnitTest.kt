package com.omkar.dairy

import com.omkar.dairy.data.audit.AuditRecorder
import com.omkar.dairy.data.sync.SyncQueueEnqueuer
import com.omkar.dairy.domain.model.AuditActionType
import com.omkar.dairy.domain.model.AuditModule
import com.omkar.dairy.domain.model.RecycleBinCategory
import com.omkar.dairy.domain.model.RecycleBinStatus
import com.omkar.dairy.domain.model.SyncEntityType
import com.omkar.dairy.domain.model.SyncRecordStatus
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase9AuditRecycleSyncUnitTest {

    @Test
    fun audit_recorder_identifies_and_redacts_all_sensitive_fields_recursively() {
        assertTrue(AuditRecorder.isSensitiveKey("password"))
        assertTrue(AuditRecorder.isSensitiveKey("passwordHash"))
        assertTrue(AuditRecorder.isSensitiveKey("ownerPin"))
        assertTrue(AuditRecorder.isSensitiveKey("recoveryKeyHash"))
        assertTrue(AuditRecorder.isSensitiveKey("recovery_key"))
        assertTrue(AuditRecorder.isSensitiveKey("backupPassphrase"))
        assertTrue(AuditRecorder.isSensitiveKey("oauthToken"))
        assertTrue(AuditRecorder.isSensitiveKey("apiSecret"))
        assertFalse(AuditRecorder.isSensitiveKey("customerName"))
        assertFalse(AuditRecorder.isSensitiveKey("mobileNumber"))

        assertEquals("[REDACTED]", AuditRecorder.sanitizeValue("passwordHash", "abc123"))
        assertEquals("Suresh", AuditRecorder.sanitizeValue("customerName", " Suresh "))
        assertNull(AuditRecorder.sanitizeValue("remarks", "   "))

        val nested = JSONObject()
            .put("customerName", "Ramesh")
            .put("password", "SuperSecret#1")
            .put("nestedAuth", JSONObject().put("recoveryKey", "REC-999").put("village", "Ashta"))
            .put("accounts", JSONArray().put(JSONObject().put("token", "tok_xyz").put("label", "drive")))

        val sanitized = AuditRecorder.sanitizeJsonObject(nested)
        val raw = sanitized.toString()
        assertFalse(raw.contains("SuperSecret#1"))
        assertFalse(raw.contains("REC-999"))
        assertFalse(raw.contains("tok_xyz"))
        assertEquals("Ramesh", sanitized.getString("customerName"))
        assertEquals("[REDACTED]", sanitized.getString("password"))
        assertEquals("[REDACTED]", sanitized.getJSONObject("nestedAuth").getString("recoveryKey"))
        assertEquals("Ashta", sanitized.getJSONObject("nestedAuth").getString("village"))
        assertEquals("[REDACTED]", sanitized.getJSONArray("accounts").getJSONObject(0).getString("token"))
        assertEquals("drive", sanitized.getJSONArray("accounts").getJSONObject(0).getString("label"))
    }

    @Test
    fun audit_recorder_computes_clean_field_diffs_without_exposing_secrets() {
        val before = mapOf(
            "customerName" to "Ramesh",
            "village" to "Islampur",
            "passwordHash" to "old_hash",
            "status" to "ACTIVE"
        )
        val after = mapOf(
            "customerName" to "Ramesh Patil",
            "village" to "Islampur",
            "passwordHash" to "new_hash",
            "status" to "INACTIVE"
        )

        val diffs = AuditRecorder.computeFieldDiffs(before, after)
        assertEquals(2, diffs.size)
        assertEquals("customerName", diffs[0].field)
        assertEquals("Ramesh", diffs[0].oldValue)
        assertEquals("Ramesh Patil", diffs[0].newValue)
        assertEquals("status", diffs[1].field)

        val formatted = AuditRecorder.formatDiffSummary(diffs)
        assertTrue(formatted.contains("customerName: Ramesh -> Ramesh Patil"))
        assertTrue(formatted.contains("status: ACTIVE -> INACTIVE"))
        assertFalse(formatted.contains("old_hash"))
        assertFalse(formatted.contains("new_hash"))
    }

    @Test
    fun sync_checksum_is_deterministic_sha256_and_uuids_are_unique() {
        val payload = """{"customerId":1,"customerName":"Omkar","liters":12.5}"""
        val h1 = SyncQueueEnqueuer.sha256Hex(payload)
        val h2 = SyncQueueEnqueuer.sha256Hex(payload)
        val h3 = SyncQueueEnqueuer.sha256Hex("""{"customerId":1,"customerName":"Omkar","liters":13.0}""")

        assertEquals(64, h1.length)
        assertEquals(h1, h2)
        assertFalse(h1 == h3)

        val uuid1 = SyncQueueEnqueuer.newSyncUuid("CUST")
        val uuid2 = SyncQueueEnqueuer.newSyncUuid("CUST")
        assertTrue(uuid1.startsWith("CUST_"))
        assertFalse(uuid1 == uuid2)
    }

    @Test
    fun phase9_enum_codecs_fallback_safely_for_unknown_codes() {
        assertEquals(AuditModule.MILK_COLLECTION, AuditModule.fromCode("MILK_COLLECTION"))
        assertEquals(AuditModule.SETTINGS, AuditModule.fromCode("UNKNOWN_MOD"))

        assertEquals(AuditActionType.PAYMENT_CREATED, AuditActionType.fromCode("PAYMENT_CREATED"))
        assertEquals(AuditActionType.IMPORTANT_SETTINGS_UPDATED, AuditActionType.fromCode("UNKNOWN_ACT"))

        assertEquals(RecycleBinCategory.CUSTOMER, RecycleBinCategory.fromCode("CUSTOMER"))
        assertEquals(RecycleBinCategory.NON_FINANCIAL, RecycleBinCategory.fromCode("UNKNOWN_CAT"))

        assertEquals(RecycleBinStatus.RESTORED, RecycleBinStatus.fromCode("RESTORED"))
        assertEquals(RecycleBinStatus.IN_BIN, RecycleBinStatus.fromCode("UNKNOWN_STAT"))

        assertEquals(SyncRecordStatus.CONFLICT, SyncRecordStatus.fromCode("CONFLICT"))
        assertEquals(SyncRecordStatus.PENDING, SyncRecordStatus.fromCode("UNKNOWN_SYNC"))

        assertEquals(SyncEntityType.LEDGER_TRANSACTION, SyncEntityType.fromCode("LEDGER_TRANSACTION"))
        assertEquals(SyncEntityType.CUSTOMER, SyncEntityType.fromCode("UNKNOWN_ENTITY"))
    }
}

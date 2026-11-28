package com.omkar.dairy

import android.app.Application
import com.omkar.dairy.data.backup.BackupEncryptionService
import com.omkar.dairy.data.backup.BackupScheduler
import com.omkar.dairy.data.backup.BackupSnapshotSerializer
import com.omkar.dairy.domain.model.BackupError
import com.omkar.dairy.domain.model.BackupFrequency
import com.omkar.dairy.domain.model.BackupResult
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class BackupPhase8UnitTest {

    private fun buildValidSnapshotJson(): String {
        val tables = JSONObject()
        BackupSnapshotSerializer.BACKUP_TABLES_PARENT_FIRST.forEach { table ->
            tables.put(table, JSONArray())
        }
        tables.getJSONArray("owners").put(
            JSONObject()
                .put("ownerId", 1L)
                .put("ownerName", "Omkar Patil")
                .put("mobileNumber", "9876543210")
                .put("passwordHash", "hash")
                .put("passwordSalt", "salt")
                .put("recoveryKey", "REC-1234")
                .put("createdAt", 1_700_000_000_000L)
        )
        tables.getJSONArray("customers").put(
            JSONObject()
                .put("customerId", 10L)
                .put("customerCode", "C001")
                .put("fullName", "Ramesh Shinde")
                .put("mobileNumber", "9988776655")
                .put("milkType", "COW")
                .put("status", "ACTIVE")
                .put("createdAt", 1_700_000_000_000L)
        )
        tables.getJSONArray("rate_charts").put(
            JSONObject()
                .put("rateChartId", 5L)
                .put("milkType", "COW")
                .put("chartName", "Cow Chart v1")
                .put("isActive", true)
                .put("createdAt", 1_700_000_000_000L)
        )
        tables.getJSONArray("rate_entries").put(
            JSONObject()
                .put("rateEntryId", 50L)
                .put("rateChartId", 5L)
                .put("fat", 4.0)
                .put("snf", 8.5)
                .put("ratePerLiter", 36.5)
        )
        tables.getJSONArray("milk_collections").put(
            JSONObject()
                .put("collectionId", 100L)
                .put("customerId", 10L)
                .put("collectionDate", "2026-03-01")
                .put("session", "MORNING")
                .put("milkType", "COW")
                .put("quantityLiters", 10.0)
                .put("fat", 4.0)
                .put("snf", 8.5)
                .put("ratePerLiter", 36.5)
                .put("totalAmount", 365.0)
                .put("rateChartIdUsed", 5L)
                .put("createdAt", 1_700_000_100_000L)
        )

        return JSONObject()
            .put("snapshotFormatVersion", BackupEncryptionService.CURRENT_FORMAT_VERSION)
            .put("schemaVersion", BackupEncryptionService.CURRENT_DB_SCHEMA_VERSION)
            .put("exportedAtMillis", 1_700_000_200_000L)
            .put("totalRecords", 5)
            .put("recordCountSummary", "owners=1, customers=1, milk_collections=1")
            .put("tables", tables)
            .toString()
    }

    @Test
    fun encrypt_and_decrypt_roundtrip_reinstall_recovery_succeeds_with_passphrase_only() {
        val plaintext = buildValidSnapshotJson()
        val encRes = BackupEncryptionService.encryptBackup(
            plaintextJson = plaintext,
            passphrase = "OmkarDairy#2026",
            backupId = "BK_20260301_001",
            createdAtMillis = 1_700_000_200_000L,
            schemaVersion = BackupEncryptionService.CURRENT_DB_SCHEMA_VERSION,
            recordCountSummary = "5 records"
        )
        assertTrue(encRes is BackupResult.Success)
        val (encryptedBytes, sha256) = (encRes as BackupResult.Success).data
        assertEquals(64, sha256.length)

        // Ensure ciphertext does not leak plaintext customer or table data
        val rawText = String(encryptedBytes, Charsets.UTF_8)
        assertTrue(!rawText.contains("Ramesh Shinde"))
        assertTrue(!rawText.contains("milk_collections"))

        // Simulate fresh reinstall / new device: inspect header + decrypt with passphrase alone
        val headerRes = BackupEncryptionService.inspectEnvelope(encryptedBytes)
        assertTrue(headerRes is BackupResult.Success)
        val header = (headerRes as BackupResult.Success).data
        assertEquals("BK_20260301_001", header.backupId)
        assertEquals(sha256, header.plaintextSha256)

        val decRes = BackupEncryptionService.decryptAndVerify(encryptedBytes, "OmkarDairy#2026")
        assertTrue(decRes is BackupResult.Success)
        val decrypted = (decRes as BackupResult.Success).data
        assertEquals(plaintext, decrypted.plaintextJson)
    }

    @Test
    fun wrong_passphrase_is_rejected() {
        val encRes = BackupEncryptionService.encryptBackup(
            plaintextJson = buildValidSnapshotJson(),
            passphrase = "CorrectPassword",
            backupId = "BK_1",
            createdAtMillis = 1_700_000_200_000L,
            schemaVersion = BackupEncryptionService.CURRENT_DB_SCHEMA_VERSION,
            recordCountSummary = "5"
        ) as BackupResult.Success

        val decRes = BackupEncryptionService.decryptAndVerify(encRes.data.first, "WrongPassword")
        assertTrue(decRes is BackupResult.Error)
        assertEquals(BackupError.WRONG_PASSPHRASE, (decRes as BackupResult.Error).error)
    }

    @Test
    fun short_passphrase_rejected() {
        val encRes = BackupEncryptionService.encryptBackup(
            plaintextJson = buildValidSnapshotJson(),
            passphrase = "123",
            backupId = "BK_2",
            createdAtMillis = 1_700_000_200_000L,
            schemaVersion = BackupEncryptionService.CURRENT_DB_SCHEMA_VERSION,
            recordCountSummary = "5"
        )
        assertTrue(encRes is BackupResult.Error)
        assertEquals(BackupError.PASSPHRASE_TOO_SHORT, (encRes as BackupResult.Error).error)
    }

    @Test
    fun tampered_or_corrupted_file_is_detected() {
        val corrupted = "not-a-valid-backup-file".toByteArray()
        val inspectRes = BackupEncryptionService.inspectEnvelope(corrupted)
        assertEquals(BackupError.CORRUPTED_FILE, (inspectRes as BackupResult.Error).error)

        val valid = BackupEncryptionService.encryptBackup(
            plaintextJson = buildValidSnapshotJson(),
            passphrase = "StrongPassword123",
            backupId = "BK_3",
            createdAtMillis = 1_700_000_200_000L,
            schemaVersion = BackupEncryptionService.CURRENT_DB_SCHEMA_VERSION,
            recordCountSummary = "5"
        ) as BackupResult.Success

        // Mutate plaintextSha256 in envelope header without breaking JSON -> triggers checksum/AEAD check
        val envelopeJson = JSONObject(String(valid.data.first, Charsets.UTF_8))
        envelopeJson.put("plaintextSha256", "0".repeat(64))
        val tamperedRes = BackupEncryptionService.decryptAndVerify(
            envelopeJson.toString().toByteArray(Charsets.UTF_8),
            "StrongPassword123"
        )
        assertTrue(tamperedRes is BackupResult.Error)
        assertEquals(BackupError.CHECKSUM_MISMATCH, (tamperedRes as BackupResult.Error).error)
    }

    @Test
    fun unsupported_schema_or_format_version_rejected() {
        val valid = BackupEncryptionService.encryptBackup(
            plaintextJson = buildValidSnapshotJson(),
            passphrase = "StrongPassword123",
            backupId = "BK_4",
            createdAtMillis = 1_700_000_200_000L,
            schemaVersion = BackupEncryptionService.CURRENT_DB_SCHEMA_VERSION,
            recordCountSummary = "5"
        ) as BackupResult.Success

        val envelopeJson = JSONObject(String(valid.data.first, Charsets.UTF_8))
        envelopeJson.put("schemaVersion", 99)
        val res = BackupEncryptionService.inspectEnvelope(
            envelopeJson.toString().toByteArray(Charsets.UTF_8)
        )
        assertTrue(res is BackupResult.Error)
        assertEquals(BackupError.UNSUPPORTED_VERSION, (res as BackupResult.Error).error)
    }

    @Test
    fun referential_integrity_detects_orphan_records_and_duplicate_pks() {
        // 1. Orphan milk collection referencing missing customerId
        val orphanRoot = JSONObject(buildValidSnapshotJson())
        orphanRoot.getJSONObject("tables").getJSONArray("milk_collections").getJSONObject(0)
            .put("customerId", 9999L)
        val orphanRes = BackupSnapshotSerializer.parseAndValidateSnapshot(orphanRoot.toString())
        assertTrue(orphanRes is BackupResult.Error)
        assertEquals(BackupError.INTEGRITY_FAILED, (orphanRes as BackupResult.Error).error)

        // 2. Duplicate primary key in customers
        val dupRoot = JSONObject(buildValidSnapshotJson())
        val customersArr = dupRoot.getJSONObject("tables").getJSONArray("customers")
        customersArr.put(JSONObject(customersArr.getJSONObject(0).toString()))
        val dupRes = BackupSnapshotSerializer.parseAndValidateSnapshot(dupRoot.toString())
        assertTrue(dupRes is BackupResult.Error)
        assertEquals(BackupError.INTEGRITY_FAILED, (dupRes as BackupResult.Error).error)
    }

    @Test
    fun scheduler_computes_accurate_next_run_for_all_frequencies() {
        val base = 1_700_000_000_000L
        val dayMs = 24L * 60L * 60L * 1000L
        assertEquals(base + dayMs, BackupScheduler.computeNextRunMillis(BackupFrequency.DAILY, base))
        assertEquals(base + 10L * dayMs, BackupScheduler.computeNextRunMillis(BackupFrequency.EVERY_10_DAYS, base))
        assertEquals(base + 30L * dayMs, BackupScheduler.computeNextRunMillis(BackupFrequency.MONTHLY, base))
        assertEquals(base + 365L * dayMs, BackupScheduler.computeNextRunMillis(BackupFrequency.YEARLY, base))
        assertNull(BackupScheduler.computeNextRunMillis(BackupFrequency.MANUAL_ONLY, base))
    }
}

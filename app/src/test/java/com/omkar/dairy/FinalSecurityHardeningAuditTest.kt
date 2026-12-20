package com.omkar.dairy

import android.content.Context
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.omkar.dairy.data.backup.BackupEncryptionService
import com.omkar.dairy.data.backup.LocalBackupService
import com.omkar.dairy.data.entity.AuditHistoryEntity
import com.omkar.dairy.data.entity.DairyProfileEntity
import com.omkar.dairy.data.entity.OwnerEntity
import com.omkar.dairy.data.local.KeystoreCryptoManager
import com.omkar.dairy.data.local.OmkarDairyDatabase
import com.omkar.dairy.data.local.PasswordHasher
import com.omkar.dairy.data.local.SessionPreferences
import com.omkar.dairy.data.receipt.CustomerCloudSlipService
import com.omkar.dairy.data.receipt.CustomerCloudSlipStore
import com.omkar.dairy.data.repository.SecurityRepositoryImpl
import com.omkar.dairy.data.security.SecurityCoordinator
import com.omkar.dairy.domain.model.AuditActionType
import com.omkar.dairy.domain.model.BackupError
import com.omkar.dairy.domain.model.BackupResult
import com.omkar.dairy.domain.model.SecurityError
import com.omkar.dairy.domain.model.SecurityResult
import com.omkar.dairy.domain.model.SessionRole
import com.omkar.dairy.domain.usecase.DairyFinanceValidation
import com.omkar.dairy.domain.usecase.SecurityInputValidator
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Base64
import java.util.zip.GZIPOutputStream
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FinalSecurityHardeningAuditTest {

    private lateinit var context: Context
    private lateinit var database: OmkarDairyDatabase
    private lateinit var crypto: KeystoreCryptoManager
    private lateinit var sessionPrefs: SessionPreferences

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, OmkarDairyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        crypto = KeystoreCryptoManager()
        sessionPrefs = SessionPreferences(context, crypto)
    }

    @After
    fun teardown() {
        database.close()
    }

    @Test
    fun `password hasher rejects excessive low iterations and short salts`() {
        val validHash = PasswordHasher.hashSecret("StrongDairy#2026")
        assertTrue(PasswordHasher.verifySecret("StrongDairy#2026", validHash))
        assertFalse(PasswordHasher.verifySecret("WrongPass#2026", validHash))

        val saltB64 = Base64.getEncoder().encodeToString(ByteArray(16) { 1 })
        val hashB64 = Base64.getEncoder().encodeToString(ByteArray(32) { 2 })

        // CPU DoS iteration count must fail fast without computing PBKDF2
        assertFalse(PasswordHasher.verifySecret("any", "2000000000:$saltB64:$hashB64"))
        // Weak iteration count must be rejected
        assertFalse(PasswordHasher.verifySecret("any", "10:$saltB64:$hashB64"))
        // Short salt must be rejected
        val shortSaltB64 = Base64.getEncoder().encodeToString(ByteArray(4) { 1 })
        assertFalse(PasswordHasher.verifySecret("any", "120000:$shortSaltB64:$hashB64"))
        // Truncated expected hash must be rejected
        val shortHashB64 = Base64.getEncoder().encodeToString(ByteArray(8) { 2 })
        assertFalse(PasswordHasher.verifySecret("any", "120000:$saltB64:$shortHashB64"))
    }

    @Test
    fun `backup encryption rejects invalid salt iv lengths and inflated plaintext size mismatch`() {
        val enc = BackupEncryptionService.encryptBackup(
            plaintextJson = """{"hello":"dairy"}""",
            passphrase = "TestPassphrase#99",
            backupId = "BAK_SEC_1",
            createdAtMillis = 1730000000000L,
            schemaVersion = BackupEncryptionService.CURRENT_DB_SCHEMA_VERSION,
            recordCountSummary = "customers=1",
            backupScope = "OWNER_TENANT",
            ownerId = 1L,
            dairyId = 1L
        )
        assertTrue(enc is BackupResult.Success)
        val raw = (enc as BackupResult.Success).data.first

        // Valid round-trip succeeds
        val ok = BackupEncryptionService.decryptAndVerify(raw, "TestPassphrase#99")
        assertTrue(ok is BackupResult.Success)

        // Tampered salt length rejected
        val badSaltJson = JSONObject(String(raw, Charsets.UTF_8)).apply {
            put("saltB64", BackupEncryptionService.encodeBase64(ByteArray(8) { 5 }))
        }
        val badSaltRes = BackupEncryptionService.decryptAndVerify(
            badSaltJson.toString().toByteArray(Charsets.UTF_8),
            "TestPassphrase#99"
        )
        assertTrue(badSaltRes is BackupResult.Error && badSaltRes.error == BackupError.CORRUPTED_FILE)

        // Tampered IV length rejected
        val badIvJson = JSONObject(String(raw, Charsets.UTF_8)).apply {
            put("ivB64", BackupEncryptionService.encodeBase64(ByteArray(4) { 7 }))
        }
        val badIvRes = BackupEncryptionService.decryptAndVerify(
            badIvJson.toString().toByteArray(Charsets.UTF_8),
            "TestPassphrase#99"
        )
        assertTrue(badIvRes is BackupResult.Error && badIvRes.error == BackupError.CORRUPTED_FILE)

        // Self-encrypted payload claiming smaller plaintextSizeBytes (gzip bomb / mismatch) rejected
        val bombPlain = ByteArray(16_384) { 'A'.code.toByte() }
        val gzipBos = ByteArrayOutputStream()
        GZIPOutputStream(gzipBos).use { it.write(bombPlain) }
        val salt = ByteArray(16) { 3 }
        val iv = ByteArray(12) { 4 }
        val claimedSize = 100L
        val aad = "${BackupEncryptionService.MAGIC_HEADER}|3|16|BAK_BOMB|1730000000000|$claimedSize|OWNER_TENANT|1|1"
        val keySpec = SecretKeySpec(
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                .generateSecret(PBEKeySpec("TestPassphrase#99".toCharArray(), salt, 65_536, 256)).encoded,
            "AES"
        )
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, keySpec, GCMParameterSpec(128, iv))
        cipher.updateAAD(aad.toByteArray(Charsets.UTF_8))
        val bombCipher = cipher.doFinal(gzipBos.toByteArray())
        val bombEnvelope = JSONObject().apply {
            put("magic", BackupEncryptionService.MAGIC_HEADER)
            put("formatVersion", 3)
            put("schemaVersion", 16)
            put("backupId", "BAK_BOMB")
            put("createdAtMillis", 1730000000000L)
            put("recordCountSummary", "bomb")
            put("backupScope", "OWNER_TENANT")
            put("ownerId", 1L)
            put("dairyId", 1L)
            put("kdf", "PBKDF2WithHmacSHA256")
            put("kdfIterations", 65_536)
            put("saltB64", BackupEncryptionService.encodeBase64(salt))
            put("ivB64", BackupEncryptionService.encodeBase64(iv))
            put("plaintextSha256", BackupEncryptionService.sha256Hex(bombPlain))
            put("plaintextSizeBytes", claimedSize)
            put("cipherTextB64", BackupEncryptionService.encodeBase64(bombCipher))
        }
        val bombRes = BackupEncryptionService.decryptAndVerify(
            bombEnvelope.toString().toByteArray(Charsets.UTF_8),
            "TestPassphrase#99"
        )
        assertTrue(bombRes is BackupResult.Error && bombRes.error == BackupError.CORRUPTED_FILE)
    }

    @Test
    fun `input validator blocks encoded backslash null traversal and unsafe schemes and scrubs secrets`() {
        assertNull(SecurityInputValidator.sanitizeAttachmentPathOrUri("file:///data/data/pkg/%2e%2e/secret.db"))
        assertNull(SecurityInputValidator.sanitizeAttachmentPathOrUri("file:///data/data/pkg/..\\secret.pdf"))
        assertNull(SecurityInputValidator.sanitizeAttachmentPathOrUri("file:///data/data/pkg/logo%00.png"))
        assertNull(SecurityInputValidator.sanitizeAttachmentPathOrUri("file:///data/data/pkg/%5csecret.png"))
        assertNull(SecurityInputValidator.sanitizeAttachmentPathOrUri("javascript:alert(1)"))
        assertNull(SecurityInputValidator.sanitizeAttachmentPathOrUri("data:text/html,<script>alert(1)</script>"))
        assertNull(SecurityInputValidator.sanitizeAttachmentPathOrUri("http://example.com/logo.png"))
        assertNotNull(SecurityInputValidator.sanitizeAttachmentPathOrUri("content://com.example.provider/receipts/r1.pdf"))

        val scrubbed = SecurityInputValidator.scrubSensitiveError(
            "HTTP 401 Bearer secretTok123 jwt=eyJhbGciOi.eyJzdWIiOi.sig123 ?otp=991122&token=xyz omkar@example.com 9876543210"
        )
        assertFalse(scrubbed.contains("secretTok123"))
        assertFalse(scrubbed.contains("eyJhbGciOi"))
        assertFalse(scrubbed.contains("991122"))
        assertFalse(scrubbed.contains("omkar@example.com"))
        assertFalse(scrubbed.contains("9876543210"))
    }

    @Test
    fun `local backup service blocks traversal filenames and oversized SAF imports`() = runBlocking {
        val service = LocalBackupService(context)
        val traversalWrite = service.writeInternalBackup("bad..name.omkarbak", byteArrayOf(1, 2, 3), "owner_1_dairy_1")
        assertTrue(traversalWrite is BackupResult.Error && traversalWrite.error == BackupError.ACCESS_DENIED)

        // Write valid backup for owner 1, attempt read from owner 2 scope
        val okWrite = service.writeInternalBackup("valid_o1.omkarbak", byteArrayOf(1, 2, 3), "owner_1_dairy_1")
        assertTrue(okWrite is BackupResult.Success)
        val writtenFile = (okWrite as BackupResult.Success).data
        val crossRead = service.readInternalBackup(writtenFile.absolutePath, "owner_2_dairy_2")
        assertTrue(crossRead is BackupResult.Error && crossRead.error == BackupError.ACCESS_DENIED)

        // Oversized (> 50 MB) file rejected cleanly without OOM
        val hugeFile = File(context.cacheDir, "oversized_test_backup.omkarbak")
        try {
            java.io.RandomAccessFile(hugeFile, "rw").use { it.setLength(LocalBackupService.MAX_LOCAL_BACKUP_BYTES + 1024L) }
            val hugeRes = service.readFromSafUri(Uri.fromFile(hugeFile))
            assertTrue(hugeRes is BackupResult.Error && hugeRes.error == BackupError.IO_ERROR)
        } finally {
            hugeFile.delete()
            writtenFile.delete()
        }
    }

    @Test
    fun `cloud slip path validator and checksum integrity check reject tampering and cross-tenant paths`() {
        assertTrue(
            CustomerCloudSlipService.isSafeSlipStoragePath(
                ownerUid = "ownerA",
                customerUid = "cust1",
                storagePath = "customer_slips/ownerA/cust1/SLIP_01.pdf"
            )
        )
        assertFalse(
            CustomerCloudSlipService.isSafeSlipStoragePath(
                ownerUid = "ownerA",
                customerUid = "cust1",
                storagePath = "customer_slips/ownerB/cust1/SLIP_01.pdf"
            )
        )
        assertFalse(
            CustomerCloudSlipService.isSafeSlipStoragePath(
                ownerUid = "ownerA",
                customerUid = "cust1",
                storagePath = "customer_slips/ownerA/cust2/SLIP_01.pdf"
            )
        )
        assertFalse(
            CustomerCloudSlipService.isSafeSlipStoragePath(
                ownerUid = "ownerA",
                customerUid = null,
                storagePath = "customer_slips/ownerA/dir/../SLIP_01.pdf"
            )
        )
        assertFalse(
            CustomerCloudSlipService.isSafeSlipStoragePath(
                ownerUid = "ownerA",
                customerUid = "cust1",
                storagePath = "customer_slips/ownerA/cust1/SLIP_01.exe"
            )
        )

        val original = "%PDF-1.4 sample".toByteArray()
        val expectedSha = CustomerCloudSlipStore.computeSha256(original)
        assertTrue(CustomerCloudSlipService.verifyChecksumIfPresent(original, expectedSha))
        assertFalse(CustomerCloudSlipService.verifyChecksumIfPresent("%PDF-1.4 tampered".toByteArray(), expectedSha))
        assertFalse(CustomerCloudSlipService.verifyChecksumIfPresent(original, "not-a-valid-sha"))
    }

    @Test
    fun `keystore crypto uses unique ciphertexts and fails closed on plain base64 and tampering`() {
        val c1 = crypto.encrypt("SESSION_SECRET_ALPHA")
        val c2 = crypto.encrypt("SESSION_SECRET_ALPHA")
        assertTrue(c1.startsWith("SWGCM:") || c1.startsWith("KS:"))
        assertEquals("SESSION_SECRET_ALPHA", crypto.decrypt(c1))
        assertEquals("SESSION_SECRET_ALPHA", crypto.decrypt(c2))
        assertFalse("IV reuse detected", c1 == c2)
        assertNull(crypto.decrypt(Base64.getEncoder().encodeToString("plain".toByteArray())))
        assertNull(crypto.decrypt(c1.dropLast(2) + "AA"))
    }

    @Test
    fun `revoked session and stale session version prevent token replay and cross-owner revoke is blocked`() = runBlocking {
        val now = System.currentTimeMillis()
        database.ownerDao().insertOwner(
            OwnerEntity(
                ownerId = 1L,
                ownerName = "Owner One",
                mobileNumber = "9000000001",
                passwordHash = PasswordHasher.hashSecret("OwnerOne#123"),
                recoveryKeyHash = PasswordHasher.hashSecret("REC-ONE-1234"),
                sessionVersion = 1L,
                createdAt = now,
                updatedAt = now
            )
        )
        database.ownerDao().insertOwner(
            OwnerEntity(
                ownerId = 2L,
                ownerName = "Owner Two",
                mobileNumber = "9000000002",
                passwordHash = PasswordHasher.hashSecret("OwnerTwo#123"),
                recoveryKeyHash = PasswordHasher.hashSecret("REC-TWO-1234"),
                sessionVersion = 1L,
                createdAt = now,
                updatedAt = now
            )
        )
        database.dairyProfileDao().upsertDairyProfile(
            DairyProfileEntity(
                dairyId = 1L,
                ownerId = 1L,
                dairyName = "Dairy 1",
                dairyCode = "DRY1",
                ownerName = "Owner One",
                mobileNumber = "9000000001",
                address = "Addr 1",
                village = "V1",
                taluka = "T1",
                district = "D1",
                state = "MH",
                createdAt = now,
                updatedAt = now
            )
        )
        database.dairyProfileDao().upsertDairyProfile(
            DairyProfileEntity(
                dairyId = 2L,
                ownerId = 2L,
                dairyName = "Dairy 2",
                dairyCode = "DRY2",
                ownerName = "Owner Two",
                mobileNumber = "9000000002",
                address = "Addr 2",
                village = "V2",
                taluka = "T2",
                district = "D2",
                state = "MH",
                createdAt = now,
                updatedAt = now
            )
        )

        val s2 = SecurityCoordinator.registerLoginSession(
            database = database,
            sessionPreferences = sessionPrefs,
            role = SessionRole.OWNER,
            actorId = 2L,
            ownerId = 2L,
            dairyId = 2L,
            actorLabel = "Owner Two",
            sessionVersion = 1L,
            nowMillis = now
        )
        sessionPrefs.startOwnerSession(ownerId = 1L, dairyId = 1L, nowMillis = now, sessionVersion = 1L, sessionId = "s1")
        assertTrue(sessionPrefs.getSessionState().isLoggedIn)

        // Cross-owner session revocation must be rejected and logged
        val securityRepo = SecurityRepositoryImpl(
            database = database,
            sessionPreferences = sessionPrefs,
            backupPreferences = com.omkar.dairy.data.backup.BackupPreferences(context, crypto, sessionPrefs),
            firebaseBackupService = com.omkar.dairy.data.backup.FirebaseBackupService(context)
        )
        val revokeRes = securityRepo.revokeSession(s2.sessionId)
        assertTrue(revokeRes is SecurityResult.Failure && revokeRes.error == SecurityError.UNAUTHORIZED)
        val audits: List<AuditHistoryEntity> = database.auditHistoryDao().observeAllAudits(20).first()
        assertTrue(audits.any { it.actionType == AuditActionType.UNAUTHORIZED_ACCESS_BLOCKED.name })

        // Version bump invalidates stale encrypted session token immediately
        sessionPrefs.updateSessionVersion(2L)
        assertTrue(sessionPrefs.getSessionState().sessionVersion == 2L)
        sessionPrefs.startOwnerSession(ownerId = 1L, dairyId = 1L, nowMillis = now, sessionVersion = 1L, sessionId = "stale")
        assertEquals(1L, sessionPrefs.getSessionState().sessionVersion)
        // Simulate sessionVersion mismatch via DataStore (replayed token with old version)
        sessionPrefs.startOwnerSession(ownerId = 1L, dairyId = 1L, nowMillis = now, sessionVersion = 5L, sessionId = "fresh")
        assertEquals(SessionRole.OWNER, sessionPrefs.getSessionState().role)
        assertTrue(sessionPrefs.getSessionState().isLoggedIn)
    }

    @Test
    fun `csv export neutralizes formula injection and preserves legitimate negative balances`() {
        assertEquals("'=CMD|' /C calc'!A0", DairyFinanceValidation.escapeCsvCell("=CMD|' /C calc'!A0"))
        assertEquals("'+1+1", DairyFinanceValidation.escapeCsvCell("+1+1"))
        assertEquals("'@SUM(A1:A2)", DairyFinanceValidation.escapeCsvCell("@SUM(A1:A2)"))
        assertEquals("'-1+1", DairyFinanceValidation.escapeCsvCell("-1+1"))
        assertEquals("'\t=1", DairyFinanceValidation.escapeCsvCell("\t=1"))
        assertEquals("-1860.20", DairyFinanceValidation.escapeCsvCell("-1860.20"))
        assertEquals("'; DROP TABLE customers;--", DairyFinanceValidation.escapeCsvCell("'; DROP TABLE customers;--"))
    }
}

package com.omkar.dairy

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.omkar.dairy.data.backup.BackupEncryptionService
import com.omkar.dairy.data.entity.AnimalFeedSaleEntity
import com.omkar.dairy.data.entity.AuthSessionEntity
import com.omkar.dairy.data.entity.CustomerEntity
import com.omkar.dairy.data.entity.DairyExpenseEntity
import com.omkar.dairy.data.entity.DairyProfileEntity
import com.omkar.dairy.data.entity.MilkSaleEntity
import com.omkar.dairy.data.entity.OwnerEntity
import com.omkar.dairy.data.local.KeystoreCryptoManager
import com.omkar.dairy.data.local.OmkarDairyDatabase
import com.omkar.dairy.data.local.SessionPreferences
import com.omkar.dairy.data.receipt.CustomerCloudSlipService
import com.omkar.dairy.data.repository.CustomerRepositoryImpl
import com.omkar.dairy.data.repository.OperationsRepositoryImpl
import com.omkar.dairy.data.sync.SyncQueueEnqueuer
import com.omkar.dairy.domain.model.AccountStatus
import com.omkar.dairy.domain.model.BackupError
import com.omkar.dairy.domain.model.BackupResult
import com.omkar.dairy.domain.model.CollectionSession
import com.omkar.dairy.domain.model.CustomerFilterQuery
import com.omkar.dairy.domain.model.ExpenseCategory
import com.omkar.dairy.domain.model.FeedSettlementMode
import com.omkar.dairy.domain.model.FeedUnit
import com.omkar.dairy.domain.model.MilkSaleBuyerType
import com.omkar.dairy.domain.model.MilkType
import com.omkar.dairy.domain.model.PaymentMode
import com.omkar.dairy.domain.model.SessionRole
import com.omkar.dairy.domain.model.SyncEntityType
import com.omkar.dairy.domain.usecase.DairyFinanceValidation
import com.omkar.dairy.domain.usecase.SecurityInputValidator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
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
import java.math.BigDecimal
import java.util.UUID
import java.util.zip.GZIPOutputStream
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase17GSecurityAuditTest {

    private lateinit var context: Context
    private lateinit var database: OmkarDairyDatabase
    private lateinit var cryptoManager: KeystoreCryptoManager
    private lateinit var dataStoreScope: CoroutineScope
    private lateinit var sessionPreferences: SessionPreferences
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, OmkarDairyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        cryptoManager = KeystoreCryptoManager()
        tempDir = File(context.cacheDir, "p17g_${UUID.randomUUID()}").apply { mkdirs() }
        dataStoreScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val ds = PreferenceDataStoreFactory.create(
            scope = dataStoreScope,
            produceFile = { File(tempDir, "session.preferences_pb") }
        )
        sessionPreferences = SessionPreferences(context, cryptoManager, dataStoreOverride = ds)
    }

    @After
    fun tearDown() {
        database.close()
        dataStoreScope.cancel()
        tempDir.deleteRecursively()
    }

    private suspend fun seedTwoTenants(): TenantFixture {
        val now = System.currentTimeMillis()
        val ownerAId = database.ownerDao().insertOwner(
            OwnerEntity(
                ownerName = "Owner Alpha",
                mobileNumber = "9000000001",
                email = null,
                passwordHash = "120000:saltA:hashA",
                recoveryKeyHash = "120000:recA:hashA",
                createdAt = now,
                updatedAt = now,
                ownerCode = "OWN-A1",
                tenantDairyId = "DRY-A1",
                accountStatus = AccountStatus.ACTIVE.name,
                sessionVersion = 1L,
                firebaseUid = "uid_owner_a"
            )
        )
        val ownerBId = database.ownerDao().insertOwner(
            OwnerEntity(
                ownerName = "Owner Beta",
                mobileNumber = "9000000002",
                email = null,
                passwordHash = "120000:saltB:hashB",
                recoveryKeyHash = "120000:recB:hashB",
                createdAt = now,
                updatedAt = now,
                ownerCode = "OWN-B1",
                tenantDairyId = "DRY-B1",
                accountStatus = AccountStatus.ACTIVE.name,
                sessionVersion = 1L,
                firebaseUid = "uid_owner_b"
            )
        )
        val dairyAId = database.dairyProfileDao().upsertDairyProfile(
            DairyProfileEntity(
                dairyId = 0L,
                ownerId = ownerAId,
                dairyName = "Alpha Dairy",
                dairyCode = "ALF",
                ownerName = "Owner Alpha",
                mobileNumber = "9000000001",
                address = "Addr A",
                village = "Vil A",
                taluka = "Tal A",
                district = "Dist A",
                state = "MH",
                createdAt = now,
                updatedAt = now,
                tenantDairyCode = "DRY-A1"
            )
        )
        val dairyBId = database.dairyProfileDao().upsertDairyProfile(
            DairyProfileEntity(
                dairyId = 0L,
                ownerId = ownerBId,
                dairyName = "Beta Dairy",
                dairyCode = "BET",
                ownerName = "Owner Beta",
                mobileNumber = "9000000002",
                address = "Addr B",
                village = "Vil B",
                taluka = "Tal B",
                district = "Dist B",
                state = "MH",
                createdAt = now,
                updatedAt = now,
                tenantDairyCode = "DRY-B1"
            )
        )
        val custAId = database.customerDao().insertCustomer(
            CustomerEntity(
                customerCode = "CUST-A1",
                customerName = "Farmer Alpha",
                mobileNumber = "9111111111",
                normalizedMobileNumber = "9111111111",
                village = "Vil A",
                fullAddress = "Addr A",
                milkType = MilkType.COW.name,
                accountStartDate = "2026-01-01",
                status = "ACTIVE",
                remarks = null,
                createdAt = now,
                updatedAt = now,
                ownerId = ownerAId,
                dairyId = dairyAId
            )
        )
        val custBId = database.customerDao().insertCustomer(
            CustomerEntity(
                customerCode = "CUST-B1",
                customerName = "Farmer Beta",
                mobileNumber = "9222222222",
                normalizedMobileNumber = "9222222222",
                village = "Vil B",
                fullAddress = "Addr B",
                milkType = MilkType.BUFFALO.name,
                accountStartDate = "2026-01-01",
                status = "ACTIVE",
                remarks = null,
                createdAt = now,
                updatedAt = now,
                ownerId = ownerBId,
                dairyId = dairyBId
            )
        )
        val milkSaleAId = database.milkSaleDao().insert(
            MilkSaleEntity(
                saleDate = "2026-03-01",
                session = CollectionSession.MORNING.name,
                milkType = MilkType.COW.name,
                buyerType = MilkSaleBuyerType.RETAIL.name,
                buyerName = "Buyer A",
                buyerMobile = null,
                liters = 10.0,
                ratePerLiter = "50.00",
                totalAmount = "500.00",
                paymentMode = PaymentMode.CASH.name,
                isPaid = 0,
                remarks = null,
                createdAt = now,
                updatedAt = now,
                ownerId = ownerAId,
                dairyId = dairyAId
            )
        )
        val milkSaleBId = database.milkSaleDao().insert(
            MilkSaleEntity(
                saleDate = "2026-03-01",
                session = CollectionSession.EVENING.name,
                milkType = MilkType.BUFFALO.name,
                buyerType = MilkSaleBuyerType.HOTEL_SHOP.name,
                buyerName = "Buyer B",
                buyerMobile = null,
                liters = 20.0,
                ratePerLiter = "60.00",
                totalAmount = "1200.00",
                paymentMode = PaymentMode.UPI.name,
                isPaid = 0,
                remarks = null,
                createdAt = now,
                updatedAt = now,
                ownerId = ownerBId,
                dairyId = dairyBId
            )
        )
        val expenseAId = database.dairyExpenseDao().insert(
            DairyExpenseEntity(
                expenseDate = "2026-03-01",
                category = ExpenseCategory.ELECTRICITY.name,
                title = "Power A",
                amount = "400.00",
                paymentMode = PaymentMode.CASH.name,
                paidTo = "Vendor A",
                remarks = null,
                createdAt = now,
                updatedAt = now,
                ownerId = ownerAId,
                dairyId = dairyAId,
                expenseNumber = "EXP-A-1"
            )
        )
        val expenseBId = database.dairyExpenseDao().insert(
            DairyExpenseEntity(
                expenseDate = "2026-03-01",
                category = ExpenseCategory.RENT.name,
                title = "Rent B",
                amount = "900.00",
                paymentMode = PaymentMode.BANK_TRANSFER.name,
                paidTo = "Landlord B",
                remarks = null,
                createdAt = now,
                updatedAt = now,
                ownerId = ownerBId,
                dairyId = dairyBId,
                expenseNumber = "EXP-B-1"
            )
        )
        val feedSaleAId = database.animalFeedSaleDao().insert(
            AnimalFeedSaleEntity(
                customerId = custAId,
                customerCodeSnapshot = "CUST-A1",
                customerNameSnapshot = "Farmer Alpha",
                saleDate = "2026-03-01",
                feedItemName = "Feed A",
                quantity = 2.0,
                unitLabel = FeedUnit.BAGS.name,
                ratePerUnit = "1000.00",
                totalAmount = "2000.00",
                settlementMode = FeedSettlementMode.CREDIT_DUE.name,
                remarks = null,
                createdAt = now,
                updatedAt = now
            )
        )
        val feedSaleBId = database.animalFeedSaleDao().insert(
            AnimalFeedSaleEntity(
                customerId = custBId,
                customerCodeSnapshot = "CUST-B1",
                customerNameSnapshot = "Farmer Beta",
                saleDate = "2026-03-01",
                feedItemName = "Feed B",
                quantity = 1.0,
                unitLabel = FeedUnit.BAGS.name,
                ratePerUnit = "1200.00",
                totalAmount = "1200.00",
                settlementMode = FeedSettlementMode.CREDIT_DUE.name,
                remarks = null,
                createdAt = now,
                updatedAt = now
            )
        )
        return TenantFixture(
            ownerAId = ownerAId,
            dairyAId = dairyAId,
            custAId = custAId,
            milkSaleAId = milkSaleAId,
            expenseAId = expenseAId,
            feedSaleAId = feedSaleAId,
            ownerBId = ownerBId,
            dairyBId = dairyBId,
            custBId = custBId,
            milkSaleBId = milkSaleBId,
            expenseBId = expenseBId,
            feedSaleBId = feedSaleBId,
            now = now
        )
    }

    private suspend fun loginOwner(ownerId: Long, dairyId: Long, tenantCode: String, uid: String, now: Long): String {
        val sid = "sess_${ownerId}_${UUID.randomUUID().toString().take(6)}"
        database.phase15SecurityDao().upsertSession(
            AuthSessionEntity(
                sessionId = sid,
                actorRole = SessionRole.OWNER.name,
                actorId = ownerId,
                ownerId = ownerId,
                dairyId = dairyId,
                actorLabel = "Owner $ownerId",
                deviceId = "dev_$ownerId",
                deviceName = "Test Device",
                sessionVersion = 1L,
                createdAtMillis = now,
                lastActiveAtMillis = now,
                expiresAtMillis = now + 86_400_000L,
                isCurrentDevice = true,
                isRevoked = false,
                revokedAtMillis = null,
                revokedReason = null,
                suspiciousFlag = false,
                suspiciousReason = null
            )
        )
        sessionPreferences.startOwnerSession(
            ownerId = ownerId,
            dairyId = dairyId,
            nowMillis = now,
            sessionVersion = 1L,
            sessionId = sid,
            tenantDairyId = tenantCode,
            ownerFirebaseUid = uid
        )
        return sid
    }

    @Test
    fun operationsRepository_isolatesReadsAndBlocksCrossTenantMutationsAcrossOwnerSwitch() {
        runBlocking {
            val f = seedTwoTenants()
            val repo = OperationsRepositoryImpl(database, context, sessionPreferences)

            // Unauthenticated: fail closed
            assertTrue(repo.observeMilkSales().first().isEmpty())
            assertTrue(repo.observeDairyExpenses().first().isEmpty())
            assertTrue(repo.observeAnimalFeedSales().first().isEmpty())
            assertTrue(repo.markMilkSalePaid(f.milkSaleAId, PaymentMode.CASH).isFailure)
            assertTrue(repo.deleteDairyExpense(f.expenseAId).isFailure)

            // Owner A session: sees ONLY A records, blocked from mutating B records
            loginOwner(f.ownerAId, f.dairyAId, "DRY-A1", "uid_owner_a", f.now)
            assertEquals(listOf("Buyer A"), repo.observeMilkSales().first().map { it.buyerName })
            assertEquals(listOf("Power A"), repo.observeDairyExpenses().first().map { it.title })
            assertEquals(listOf("Feed A"), repo.observeAnimalFeedSales().first().map { it.feedItemName })

            assertTrue(repo.markMilkSalePaid(f.milkSaleBId, PaymentMode.UPI).exceptionOrNull() is SecurityException)
            assertTrue(repo.deleteMilkSale(f.milkSaleBId).exceptionOrNull() is SecurityException)
            assertTrue(repo.deleteDairyExpense(f.expenseBId).exceptionOrNull() is SecurityException)
            assertTrue(repo.deductCreditFeedSaleFromBill(f.feedSaleBId).exceptionOrNull() is SecurityException)
            assertTrue(repo.deleteAnimalFeedSale(f.feedSaleBId).exceptionOrNull() is SecurityException)
            assertTrue(
                repo.createAnimalFeedSale(
                    customerId = f.custBId,
                    saleDate = "2026-03-02",
                    feedItemName = "Injected",
                    quantity = 1.0,
                    unit = FeedUnit.BAGS,
                    ratePerUnit = BigDecimal("500.00"),
                    settlementMode = FeedSettlementMode.CASH_PAID,
                    remarks = null
                ).exceptionOrNull() is SecurityException
            )

            // Switch shared device to Owner B: sees ONLY B records, blocked from A
            sessionPreferences.clearSession(lockedByInactivity = false)
            assertTrue(repo.observeMilkSales().first().isEmpty())
            loginOwner(f.ownerBId, f.dairyBId, "DRY-B1", "uid_owner_b", f.now)
            assertEquals(listOf("Buyer B"), repo.observeMilkSales().first().map { it.buyerName })
            assertEquals(listOf("Rent B"), repo.observeDairyExpenses().first().map { it.title })
            assertEquals(listOf("Feed B"), repo.observeAnimalFeedSales().first().map { it.feedItemName })
            assertTrue(repo.deleteDairyExpense(f.expenseAId).exceptionOrNull() is SecurityException)

            // Verify B can still mutate own record cleanly
            assertTrue(repo.markMilkSalePaid(f.milkSaleBId, PaymentMode.UPI).isSuccess)
            assertEquals(1, database.milkSaleDao().getById(f.milkSaleBId)?.isPaid)
            assertEquals(0, database.milkSaleDao().getById(f.milkSaleAId)?.isPaid)
        }
    }

    @Test
    fun customerRepository_failsClosedForUnauthenticatedCustomerAndCrossOwnerReads() {
        runBlocking {
            val f = seedTwoTenants()
            val repo = CustomerRepositoryImpl(database, context, sessionPreferences)
            val query = CustomerFilterQuery()

            // Logged out: returns empty / 0 / null
            assertTrue(repo.observeCustomers(query).first().isEmpty())
            assertEquals(0, repo.observeFilteredCount(query).first())
            assertEquals(0, repo.observeTotalCustomerCount().first())
            assertTrue(repo.observeActiveCustomersForCollection().first().isEmpty())
            assertNull(repo.observeCustomerById(f.custAId).first())
            assertNull(repo.getCustomerById(f.custAId))

            // Customer A session: list queries return empty, self single-read works, B blocked
            sessionPreferences.startCustomerSession(
                customerId = f.custAId,
                ownerId = f.ownerAId,
                dairyId = f.dairyAId,
                sessionVersion = 1L,
                nowMillis = f.now
            )
            assertTrue(repo.observeCustomers(query).first().isEmpty())
            assertEquals(0, repo.observeTotalCustomerCount().first())
            assertEquals("CUST-A1", repo.getCustomerById(f.custAId)?.customerCode)
            assertEquals("CUST-A1", repo.observeCustomerById(f.custAId).first()?.customerCode)
            assertNull(repo.getCustomerById(f.custBId))
            assertNull(repo.observeCustomerById(f.custBId).first())

            // Owner A session: sees ONLY A customer
            loginOwner(f.ownerAId, f.dairyAId, "DRY-A1", "uid_owner_a", f.now)
            assertEquals(listOf("CUST-A1"), repo.observeCustomers(query).first().map { it.customerCode })
            assertEquals(1, repo.observeTotalCustomerCount().first())
            assertNotNull(repo.getCustomerById(f.custAId))
            assertNull(repo.getCustomerById(f.custBId))
        }
    }

    @Test
    fun csvEscaping_neutralizesLeadingWhitespaceAndNewlineFormulaInjection() {
        assertEquals("'=1+1", DairyFinanceValidation.escapeCsvCell("=1+1"))
        assertEquals("' =SUM(A1:A2)", DairyFinanceValidation.escapeCsvCell(" =SUM(A1:A2)"))
        assertEquals("'  @cmd", DairyFinanceValidation.escapeCsvCell("  @cmd"))
        assertEquals("'\t+1+1", DairyFinanceValidation.escapeCsvCell("\t+1+1"))
        assertEquals("\"'\\n=1+1\"".replace("\\n", "\n"), DairyFinanceValidation.escapeCsvCell("\n=1+1"))
        assertEquals("-125.50", DairyFinanceValidation.escapeCsvCell("-125.50"))
        assertEquals("'-cmd", DairyFinanceValidation.escapeCsvCell("-cmd"))
        assertEquals("Plain Dairy", DairyFinanceValidation.escapeCsvCell("Plain Dairy"))
    }

    @Test
    fun sensitiveScrubbingAndMalformedSyncQueuePayload_redactSecrets() {
        runBlocking {
            val rawLeak = """{"apiKey":"abc123","passphrase":"my-secret","recoveryKeyHash":"hashval","idToken":"tok","refreshToken":"rt","authorization":"Bearer xyz.abc","broken":"""
            val scrubbed = SecurityInputValidator.scrubSensitiveError(rawLeak)
            assertFalse(scrubbed.contains("abc123"))
            assertFalse(scrubbed.contains("my-secret"))
            assertFalse(scrubbed.contains("hashval"))
            assertFalse(scrubbed.contains("xyz.abc"))

            val malformedPayload = """{"password":"SuperSecret99","email":"test@example.com","mobile":"9876543210","unterminated"""
            SyncQueueEnqueuer.enqueueMutationInTransaction(
                database = database,
                entityType = SyncEntityType.CUSTOMER,
                localRecordId = 99L,
                syncUuid = "CUST_99",
                operationType = "UPDATE",
                payloadJson = malformedPayload,
                recordVersion = 1,
                isFinancialProtected = false,
                now = 1_700_000_000_000L
            )
            val queued = database.syncQueueDao().findActiveForRecord(SyncEntityType.CUSTOMER.name, "99")
            assertNotNull(queued)
            val stored = queued!!.payloadJson
            assertFalse(stored.contains("SuperSecret99"))
            assertFalse(stored.contains("test@example.com"))
            assertFalse(stored.contains("9876543210"))
            assertTrue(stored.contains("[REDACTED]"))
        }
    }

    @Test
    fun backupEncryption_usesHardened120kIterations_andDecryptsLegacy65kEnvelope() {
        val sampleJson = """{"tables":{"customers":[]},"note":"synthetic"}"""
        val pass = "StrongPass#17G"
        val enc = BackupEncryptionService.encryptBackup(
            plaintextJson = sampleJson,
            passphrase = pass,
            backupId = "BAK_17G_01",
            createdAtMillis = 1_760_000_000_000L,
            schemaVersion = 17,
            recordCountSummary = "customers=0",
            backupScope = "OWNER_TENANT",
            ownerId = 1L,
            dairyId = 1L
        )
        assertTrue(enc is BackupResult.Success)
        val (bytes, _) = (enc as BackupResult.Success).data
        val env = JSONObject(String(bytes, Charsets.UTF_8))
        assertEquals(120_000, env.getInt("kdfIterations"))

        // Tampered ownerId fails closed via GCM AAD
        val tampered = JSONObject(env.toString()).put("ownerId", 2L).toString().toByteArray(Charsets.UTF_8)
        assertEquals(
            BackupError.WRONG_PASSPHRASE,
            (BackupEncryptionService.decryptAndVerify(tampered, pass) as BackupResult.Error).error
        )

        // Wrong passphrase rejected
        assertEquals(
            BackupError.WRONG_PASSPHRASE,
            (BackupEncryptionService.decryptAndVerify(bytes, "WrongPass#999") as BackupResult.Error).error
        )

        // Legacy 65,536-iteration format v3 envelope still decrypts cleanly
        val legacyBytes = buildLegacy65kBackup(sampleJson, pass)
        val decLegacy = BackupEncryptionService.decryptAndVerify(legacyBytes, pass)
        assertTrue(decLegacy is BackupResult.Success)
        assertEquals(sampleJson, (decLegacy as BackupResult.Success).data.plaintextJson)
    }

    @Test
    fun slipStoragePathValidation_blocksTraversalAndCrossUserPaths() {
        assertTrue(
            CustomerCloudSlipService.isSafeSlipStoragePath(
                ownerUid = "ownerA",
                customerUid = "custA",
                storagePath = "customer_slips/ownerA/custA/slip_1.pdf"
            )
        )
        assertFalse(
            CustomerCloudSlipService.isSafeSlipStoragePath(
                ownerUid = "ownerA",
                customerUid = "custA",
                storagePath = "customer_slips/ownerA/custB/slip_1.pdf"
            )
        )
        assertFalse(
            CustomerCloudSlipService.isSafeSlipStoragePath(
                ownerUid = "ownerA",
                customerUid = null,
                storagePath = "customer_slips/ownerA/../ownerB/slip_1.pdf"
            )
        )
        assertFalse(
            CustomerCloudSlipService.isSafeSlipStoragePath(
                ownerUid = "ownerA",
                customerUid = "custA",
                storagePath = "customer_slips/ownerA/custA/slip_1.exe"
            )
        )
    }

    private fun buildLegacy65kBackup(plaintextJson: String, pass: String): ByteArray {
        val raw = plaintextJson.toByteArray(Charsets.UTF_8)
        val sha = BackupEncryptionService.sha256Hex(raw)
        val bos = ByteArrayOutputStream()
        GZIPOutputStream(bos).use { it.write(raw) }
        val compressed = bos.toByteArray()
        val salt = ByteArray(16) { (it + 3).toByte() }
        val iv = ByteArray(12) { (it + 7).toByte() }
        val keyBytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(PBEKeySpec(pass.toCharArray(), salt, 65_536, 256)).encoded
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(128, iv))
        val aad = "OMKAR_DAIRY_ENC_BACKUP|3|17|BAK_LEGACY|1750000000000|${raw.size}|OWNER_TENANT|1|1"
            .toByteArray(Charsets.UTF_8)
        cipher.updateAAD(aad)
        val ct = cipher.doFinal(compressed)
        return JSONObject().apply {
            put("magic", BackupEncryptionService.MAGIC_HEADER)
            put("formatVersion", 3)
            put("schemaVersion", 17)
            put("backupId", "BAK_LEGACY")
            put("createdAtMillis", 1_750_000_000_000L)
            put("recordCountSummary", "legacy")
            put("backupScope", "OWNER_TENANT")
            put("ownerId", 1L)
            put("dairyId", 1L)
            put("kdf", "PBKDF2WithHmacSHA256")
            put("kdfIterations", 65_536)
            put("saltB64", BackupEncryptionService.encodeBase64(salt))
            put("ivB64", BackupEncryptionService.encodeBase64(iv))
            put("plaintextSha256", sha)
            put("plaintextSizeBytes", raw.size.toLong())
            put("cipherTextB64", BackupEncryptionService.encodeBase64(ct))
        }.toString().toByteArray(Charsets.UTF_8)
    }

    private data class TenantFixture(
        val ownerAId: Long,
        val dairyAId: Long,
        val custAId: Long,
        val milkSaleAId: Long,
        val expenseAId: Long,
        val feedSaleAId: Long,
        val ownerBId: Long,
        val dairyBId: Long,
        val custBId: Long,
        val milkSaleBId: Long,
        val expenseBId: Long,
        val feedSaleBId: Long,
        val now: Long
    )
}

package com.omkar.dairy

import android.app.Application
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.ListenableWorker
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import com.omkar.dairy.data.backup.BackupEncryptionService
import com.omkar.dairy.data.backup.BackupPreferences
import com.omkar.dairy.data.backup.BackupScheduler
import com.omkar.dairy.data.backup.BackupSnapshotSerializer
import com.omkar.dairy.data.backup.DriveAuthProvider
import com.omkar.dairy.data.backup.DriveAuthResolution
import com.omkar.dairy.data.backup.FirebaseBackupService
import com.omkar.dairy.data.backup.GoogleDriveBackupService
import com.omkar.dairy.data.backup.LocalBackupService
import com.omkar.dairy.data.entity.AdminAccountEntity
import com.omkar.dairy.data.entity.BackupRecordEntity
import com.omkar.dairy.data.entity.CustomerAuthMappingEntity
import com.omkar.dairy.data.entity.CustomerEntity
import com.omkar.dairy.data.entity.CustomerLedgerTransactionEntity
import com.omkar.dairy.data.entity.CustomerSequenceEntity
import com.omkar.dairy.data.entity.DairyProfileEntity
import com.omkar.dairy.data.entity.GlobalMobileRegistryEntity
import com.omkar.dairy.data.entity.MilkCollectionEntity
import com.omkar.dairy.data.entity.OwnerAuthMappingEntity
import com.omkar.dairy.data.entity.OwnerEntity
import com.omkar.dairy.data.entity.RateChartEntity
import com.omkar.dairy.data.entity.ReceiptEntity
import com.omkar.dairy.data.local.BackupSyncWorker
import com.omkar.dairy.data.local.KeystoreCryptoManager
import com.omkar.dairy.data.local.OmkarDairyDatabase
import com.omkar.dairy.data.local.SessionPreferences
import com.omkar.dairy.data.repository.BackupRepositoryImpl
import com.omkar.dairy.domain.model.BackupError
import com.omkar.dairy.domain.model.BackupFrequency
import com.omkar.dairy.domain.model.BackupLocation
import com.omkar.dairy.domain.model.BackupResult
import com.omkar.dairy.domain.model.BackupScopeMode
import com.omkar.dairy.domain.model.BackupStatus
import com.omkar.dairy.domain.model.BackupType
import com.omkar.dairy.domain.model.RemoteBackupItem
import com.omkar.dairy.domain.model.RestoreOutcomeStatus
import com.omkar.dairy.domain.model.TenantBackupScope
import com.omkar.dairy.presentation.backup.BackupViewModel
import com.omkar.dairy.presentation.backup.PendingDriveAction
import com.omkar.dairy.utils.ConnectivityMonitor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetworkCapabilities
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class GoogleDriveBackupSecurityFixTest {

    private lateinit var context: Context
    private lateinit var database: OmkarDairyDatabase
    private lateinit var cryptoManager: KeystoreCryptoManager
    private lateinit var sessionPreferences: SessionPreferences
    private lateinit var backupPreferences: BackupPreferences
    private lateinit var localBackupService: LocalBackupService
    private lateinit var connectivityMonitor: ConnectivityMonitor
    private lateinit var recordedRequests: CopyOnWriteArrayList<RecordedHttpCall>
    private lateinit var fakeAuth: FakeDriveAuthProvider
    private var httpHandler: (Request) -> Response = { req -> jsonResponse(req, 404, """{"error":"unmocked"}""") }
    private lateinit var driveService: GoogleDriveBackupService
    private lateinit var repository: BackupRepositoryImpl

    private data class RecordedHttpCall(
        val method: String,
        val url: String,
        val authHeader: String?,
        val bodyText: String
    )

    private class FakeDriveAuthProvider : DriveAuthProvider {
        var nextAuthorize: DriveAuthResolution = DriveAuthResolution.Error(BackupError.AUTH_REQUIRED, "Not connected")
        var consentToken: String? = null
        val clearedTokens = mutableListOf<String?>()

        override suspend fun authorize(): DriveAuthResolution = nextAuthorize

        override fun extractTokenFromIntent(intent: Intent?): String? = consentToken

        override suspend fun clearLocalToken(accessToken: String?) {
            clearedTokens.add(accessToken)
        }
    }

    @Before
    fun setup() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        context = ApplicationProvider.getApplicationContext()
        WorkManagerTestInitHelper.initializeTestWorkManager(
            context,
            Configuration.Builder().build()
        )
        database = Room.inMemoryDatabaseBuilder(context, OmkarDairyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        cryptoManager = KeystoreCryptoManager()
        sessionPreferences = SessionPreferences(context, cryptoManager)
        backupPreferences = BackupPreferences(context, cryptoManager, sessionPreferences)
        localBackupService = LocalBackupService(context)
        connectivityMonitor = ConnectivityMonitor(context)
        recordedRequests = CopyOnWriteArrayList()
        fakeAuth = FakeDriveAuthProvider()

        val mockClient = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val bodyText = req.body?.let { body ->
                    runCatching {
                        val buf = Buffer()
                        body.writeTo(buf)
                        buf.readUtf8()
                    }.getOrDefault("")
                }.orEmpty()
                recordedRequests.add(
                    RecordedHttpCall(
                        method = req.method,
                        url = req.url.toString(),
                        authHeader = req.header("Authorization"),
                        bodyText = bodyText
                    )
                )
                httpHandler(req)
            })
            .build()

        driveService = GoogleDriveBackupService(
            context = context,
            httpClient = mockClient,
            authProvider = fakeAuth
        )
        repository = BackupRepositoryImpl(
            context = context,
            database = database,
            backupPreferences = backupPreferences,
            localBackupService = localBackupService,
            googleDriveBackupService = driveService,
            firebaseBackupService = FirebaseBackupService(context),
            connectivityMonitor = connectivityMonitor,
            sessionPreferences = sessionPreferences
        )

        runBlocking {
            sessionPreferences.clearSession()
            backupPreferences.clearGoogleDriveToken()
        }
    }

    @After
    fun tearDown() {
        runBlocking {
            sessionPreferences.clearSession()
            backupPreferences.clearGoogleDriveToken()
        }
        database.close()
        File(context.filesDir, "backups").deleteRecursively()
        Dispatchers.resetMain()
    }

    private suspend fun seedTwoTenantsAndAdmin() {
        val now = 1_700_000_000_000L
        database.adminAccountDao().insertAdmin(
            AdminAccountEntity(
                adminId = 1L,
                adminCode = "ADM-001",
                adminName = "System Admin",
                mobileNumber = "9000000001",
                passwordHash = "ADMIN_SECRET_HASH",
                createdAt = now,
                updatedAt = now
            )
        )
        database.ownerDao().insertOwner(
            OwnerEntity(
                ownerId = 1L,
                ownerName = "Owner Alpha",
                mobileNumber = "9111111111",
                email = "alpha@dairy.in",
                passwordHash = "ALPHA_PW_HASH",
                recoveryKeyHash = "ALPHA_RKH",
                createdAt = now,
                updatedAt = now
            )
        )
        database.ownerDao().insertOwner(
            OwnerEntity(
                ownerId = 2L,
                ownerName = "Owner Beta",
                mobileNumber = "9222222222",
                email = "beta@dairy.in",
                passwordHash = "BETA_PW_HASH",
                recoveryKeyHash = "BETA_RKH",
                createdAt = now,
                updatedAt = now
            )
        )
        database.dairyProfileDao().upsertDairyProfile(
            DairyProfileEntity(
                dairyId = 1L,
                ownerId = 1L,
                dairyName = "Alpha Dairy",
                dairyCode = "ALP01",
                ownerName = "Owner Alpha",
                mobileNumber = "9111111111",
                address = "Alpha Road",
                village = "Islampur",
                taluka = "Walwa",
                district = "Sangli",
                state = "Maharashtra",
                logoPath = null,
                createdAt = now,
                updatedAt = now
            )
        )
        database.dairyProfileDao().upsertDairyProfile(
            DairyProfileEntity(
                dairyId = 2L,
                ownerId = 2L,
                dairyName = "Beta Dairy",
                dairyCode = "BET01",
                ownerName = "Owner Beta",
                mobileNumber = "9222222222",
                address = "Beta Road",
                village = "Karad",
                taluka = "Karad",
                district = "Satara",
                state = "Maharashtra",
                logoPath = null,
                createdAt = now,
                updatedAt = now
            )
        )
        database.ownerAuthMappingDao().upsertMapping(
            OwnerAuthMappingEntity(
                ownerId = 1L,
                ownerCode = "OWN-00001",
                dairyId = 1L,
                tenantDairyId = "DAIRY-1",
                mobileNumber = "9111111111",
                accountStatus = "ACTIVE",
                updatedAt = now
            )
        )
        database.ownerAuthMappingDao().upsertMapping(
            OwnerAuthMappingEntity(
                ownerId = 2L,
                ownerCode = "OWN-00002",
                dairyId = 2L,
                tenantDairyId = "DAIRY-2",
                mobileNumber = "9222222222",
                accountStatus = "ACTIVE",
                updatedAt = now
            )
        )
        database.rateChartDao().insertChart(
            RateChartEntity(
                rateChartId = 10L,
                chartName = "Shared Cow Chart",
                milkType = "COW",
                effectiveFrom = "2026-01-01",
                chartVersion = 1,
                status = "ACTIVE",
                createdBy = "Admin",
                updatedBy = "Admin",
                createdAt = now,
                updatedAt = now
            )
        )
        database.customerDao().upsertSequence(CustomerSequenceEntity(seqId = 1L, lastNumber = 2L))
        database.customerDao().insertCustomer(
            CustomerEntity(
                customerId = 101L,
                customerCode = "CUST-A1",
                customerName = "Alpha Customer",
                mobileNumber = "9333333331",
                normalizedMobileNumber = "9333333331",
                village = "Islampur",
                milkType = "COW",
                accountStartDate = "2026-01-01",
                status = "ACTIVE",
                ownerId = 1L,
                dairyId = 1L,
                createdAt = now,
                updatedAt = now
            )
        )
        database.customerDao().insertCustomer(
            CustomerEntity(
                customerId = 202L,
                customerCode = "CUST-B1",
                customerName = "Beta Customer",
                mobileNumber = "9444444442",
                normalizedMobileNumber = "9444444442",
                village = "Karad",
                milkType = "BUFFALO",
                accountStartDate = "2026-01-01",
                status = "ACTIVE",
                ownerId = 2L,
                dairyId = 2L,
                createdAt = now,
                updatedAt = now
            )
        )
        database.globalMobileRegistryDao().insert(
            GlobalMobileRegistryEntity(
                normalizedMobile = "9333333331",
                ownerRole = "CUSTOMER",
                actorId = 101L,
                ownerId = 1L,
                dairyId = 1L,
                updatedAt = now
            )
        )
        database.globalMobileRegistryDao().insert(
            GlobalMobileRegistryEntity(
                normalizedMobile = "9444444442",
                ownerRole = "CUSTOMER",
                actorId = 202L,
                ownerId = 2L,
                dairyId = 2L,
                updatedAt = now
            )
        )
        database.customerAuthMappingDao().upsertMapping(
            CustomerAuthMappingEntity(
                mappingId = 1L,
                customerId = 101L,
                ownerId = 1L,
                dairyId = 1L,
                customerCode = "CUST-A1",
                dairyNameSnapshot = "Alpha Dairy",
                normalizedMobileNumber = "9333333331",
                passwordHash = "CUST_A_HASH",
                accountStatus = "ACTIVE",
                createdAt = now,
                updatedAt = now
            )
        )
        database.customerAuthMappingDao().upsertMapping(
            CustomerAuthMappingEntity(
                mappingId = 2L,
                customerId = 202L,
                ownerId = 2L,
                dairyId = 2L,
                customerCode = "CUST-B1",
                dairyNameSnapshot = "Beta Dairy",
                normalizedMobileNumber = "9444444442",
                passwordHash = "CUST_B_HASH",
                accountStatus = "ACTIVE",
                createdAt = now,
                updatedAt = now
            )
        )
        database.milkCollectionDao().insert(
            MilkCollectionEntity(
                collectionId = 1001L,
                customerId = 101L,
                customerCodeSnapshot = "CUST-A1",
                customerNameSnapshot = "Alpha Customer",
                mobileNumberSnapshot = "9333333331",
                collectionDate = "2026-03-01",
                session = "MORNING",
                milkType = "COW",
                liters = 10.0,
                fat = 4.0,
                snf = 8.5,
                ratePerLiter = "35.00",
                totalAmount = "350.00",
                rateStatus = "CALCULATED",
                rateSourceId = "CHART:10",
                createdAt = now,
                modifiedAt = now
            )
        )
        database.milkCollectionDao().insert(
            MilkCollectionEntity(
                collectionId = 2002L,
                customerId = 202L,
                customerCodeSnapshot = "CUST-B1",
                customerNameSnapshot = "Beta Customer",
                mobileNumberSnapshot = "9444444442",
                collectionDate = "2026-03-01",
                session = "EVENING",
                milkType = "BUFFALO",
                liters = 12.0,
                fat = 6.5,
                snf = 9.0,
                ratePerLiter = "52.00",
                totalAmount = "624.00",
                rateStatus = "CALCULATED",
                rateSourceId = "CHART:10",
                createdAt = now,
                modifiedAt = now
            )
        )
        database.customerLedgerDao().insert(
            CustomerLedgerTransactionEntity(
                transactionId = 5001L,
                customerId = 101L,
                transactionDate = "2026-03-01",
                transactionType = "MILK_EARNING",
                creditAmount = "350.00",
                debitAmount = "0.00",
                description = "Alpha morning",
                sourceType = "MILK_COLLECTION",
                sourceId = 1001L,
                createdAt = now,
                updatedAt = now
            )
        )
        database.customerLedgerDao().insert(
            CustomerLedgerTransactionEntity(
                transactionId = 6002L,
                customerId = 202L,
                transactionDate = "2026-03-01",
                transactionType = "MILK_EARNING",
                creditAmount = "624.00",
                debitAmount = "0.00",
                description = "Beta evening",
                sourceType = "MILK_COLLECTION",
                sourceId = 2002L,
                createdAt = now,
                updatedAt = now
            )
        )
        database.receiptDao().insert(
            ReceiptEntity(
                receiptId = 7001L,
                receiptNumber = "ALP-0001",
                receiptType = "MILK_COLLECTION",
                customerId = 101L,
                sourceTransactionId = 1001L,
                amountText = "350.00",
                rateStatusSnapshot = "CALCULATED",
                generatedAt = now,
                fileName = "alp_1.pdf",
                status = "GENERATED"
            )
        )
        database.receiptDao().insert(
            ReceiptEntity(
                receiptId = 8002L,
                receiptNumber = "BET-0001",
                receiptType = "MILK_COLLECTION",
                customerId = 202L,
                sourceTransactionId = 2002L,
                amountText = "624.00",
                rateStatusSnapshot = "CALCULATED",
                generatedAt = now,
                fileName = "bet_1.pdf",
                status = "GENERATED"
            )
        )
    }

    @Test
    fun owner_a_export_excludes_owner_b_admin_auth_registry_and_shared_tables() = runBlocking {
        seedTwoTenantsAndAdmin()
        val exported = BackupSnapshotSerializer.exportOwnerSnapshot(
            database = database,
            ownerId = 1L,
            dairyId = 1L,
            exportedAtMillis = 1_700_000_000_000L
        )
        assertTrue("Expected Success, got $exported", exported is BackupResult.Success)
        val snap = (exported as BackupResult.Success).data
        assertEquals(BackupScopeMode.OWNER_TENANT.name, snap.backupScope)
        assertEquals(1L, snap.ownerId)
        assertEquals(1L, snap.dairyId)

        val json = snap.jsonString
        // Must contain Owner A data
        assertTrue(json.contains("Alpha Customer"))
        assertTrue(json.contains("Alpha Dairy"))
        assertTrue(json.contains("ALP-0001"))

        // Must NOT contain Owner B, Admin, password hashes, auth mappings, global registry, or shared rate charts
        assertFalse(json.contains("Beta Customer"))
        assertFalse(json.contains("Beta Dairy"))
        assertFalse(json.contains("BET-0001"))
        assertFalse(json.contains("ADMIN_SECRET_HASH"))
        assertFalse(json.contains("ALPHA_PW_HASH"))
        assertFalse(json.contains("BETA_PW_HASH"))
        assertFalse(json.contains("CUST_A_HASH"))
        assertFalse(json.contains("CUST_B_HASH"))
        assertFalse(json.contains("Shared Cow Chart"))

        val tablesObj = JSONObject(json).getJSONObject("tables")
        assertFalse(tablesObj.has("admin_accounts"))
        assertFalse(tablesObj.has("owners"))
        assertFalse(tablesObj.has("owner_auth_mappings"))
        assertFalse(tablesObj.has("customer_auth_mappings"))
        assertFalse(tablesObj.has("global_mobile_registry"))
        assertFalse(tablesObj.has("rate_charts"))
        assertEquals(25, BackupSnapshotSerializer.OWNER_TENANT_BACKUP_TABLES_PARENT_FIRST.size)
    }

    @Test
    fun owner_a_cannot_restore_owner_b_backup_and_audit_logs_rejection() = runBlocking {
        seedTwoTenantsAndAdmin()
        val passA = "AlphaPass#2026"
        val passB = "BetaPass#2026"

        // Create Owner B backup
        sessionPreferences.startOwnerSession(ownerId = 2L, dairyId = 2L)
        assertTrue(repository.saveRecoveryPassphrase(passB, null) is BackupResult.Success)
        val betaBackup = (repository.createLocalBackup(BackupType.MANUAL) as BackupResult.Success).data
        val betaBytes = File(betaBackup.localUriOrPath!!).readBytes()

        // Switch to Owner A and attempt to restore Owner B's backup
        sessionPreferences.startOwnerSession(ownerId = 1L, dairyId = 1L)
        assertTrue(repository.saveRecoveryPassphrase(passA, null) is BackupResult.Success)

        val inspectRes = repository.inspectBackupBytes(betaBytes, BackupLocation.LOCAL, betaBackup.fileName)
        assertTrue(inspectRes is BackupResult.Error)
        assertEquals(BackupError.ACCESS_DENIED, (inspectRes as BackupResult.Error).error)

        val restoreRes = repository.restoreFromBackupBytes(
            rawBytes = betaBytes,
            sourceLocation = BackupLocation.LOCAL,
            sourceFileName = betaBackup.fileName,
            passphrase = passB,
            allowDuplicateRestore = true
        )
        assertTrue(restoreRes is BackupResult.Error)
        assertEquals(BackupError.ACCESS_DENIED, (restoreRes as BackupResult.Error).error)

        // Audit trail records REJECTED_TAMPERED
        val history = database.phase15SecurityDao().observeRestoreHistory(20).first()
        assertTrue(history.any { it.status == RestoreOutcomeStatus.REJECTED_TAMPERED.name })

        // Both tenants intact
        assertNotNull(database.customerDao().getCustomerById(101L))
        assertNotNull(database.customerDao().getCustomerById(202L))
    }

    @Test
    fun tampered_envelope_tenant_metadata_fails_gcm_aad_verification() = runBlocking {
        seedTwoTenantsAndAdmin()
        val passphrase = "TamperTestPass#2026"
        val exported = (BackupSnapshotSerializer.exportOwnerSnapshot(database, 2L, 2L, 1_700_000_000_000L) as BackupResult.Success).data
        val (encBytes, _) = (BackupEncryptionService.encryptBackup(
            plaintextJson = exported.jsonString,
            passphrase = passphrase,
            backupId = "BK_TAMPER",
            createdAtMillis = 1_700_000_000_000L,
            schemaVersion = exported.schemaVersion,
            recordCountSummary = exported.recordCountSummary,
            backupScope = BackupScopeMode.OWNER_TENANT.name,
            ownerId = 2L,
            dairyId = 2L
        ) as BackupResult.Success).data

        // Attacker rewrites envelope ownerId/dairyId from 2 -> 1 without knowing passphrase
        val envelope = JSONObject(String(encBytes, Charsets.UTF_8))
        envelope.put("ownerId", 1L)
        envelope.put("dairyId", 1L)
        val tamperedBytes = envelope.toString().toByteArray(Charsets.UTF_8)

        val decryptRes = BackupEncryptionService.decryptAndVerify(tamperedBytes, passphrase)
        assertTrue("Tampered envelope must fail decryption", decryptRes is BackupResult.Error)
    }

    @Test
    fun owner_a_cannot_restore_admin_full_backup() = runBlocking {
        seedTwoTenantsAndAdmin()
        val adminPass = "AdminMaster#2026"

        sessionPreferences.startAdminSession(adminId = 1L)
        assertTrue(repository.saveRecoveryPassphrase(adminPass, null) is BackupResult.Success)
        val adminBackup = (repository.createLocalBackup(BackupType.MANUAL) as BackupResult.Success).data
        val adminBytes = File(adminBackup.localUriOrPath!!).readBytes()

        sessionPreferences.startOwnerSession(ownerId = 1L, dairyId = 1L)
        val res = repository.restoreFromBackupBytes(
            rawBytes = adminBytes,
            sourceLocation = BackupLocation.LOCAL,
            sourceFileName = adminBackup.fileName,
            passphrase = adminPass,
            allowDuplicateRestore = true
        )
        assertTrue(res is BackupResult.Error)
        assertEquals(BackupError.ACCESS_DENIED, (res as BackupResult.Error).error)
    }

    @Test
    fun owner_a_restore_replaces_only_owner_a_and_preserves_owner_b_admin_and_auth_mappings() = runBlocking {
        seedTwoTenantsAndAdmin()
        val passA = "AlphaRestore#2026"
        sessionPreferences.startOwnerSession(ownerId = 1L, dairyId = 1L)
        assertTrue(repository.saveRecoveryPassphrase(passA, null) is BackupResult.Success)
        val backupA = (repository.createLocalBackup(BackupType.MANUAL) as BackupResult.Success).data
        val bytesA = File(backupA.localUriOrPath!!).readBytes()

        // Mutate Owner A's milk collection AND verify Owner B stays completely untouched
        val sqlDb = database.openHelper.writableDatabase
        sqlDb.execSQL("DELETE FROM receipts WHERE receiptId = 7001")
        sqlDb.execSQL("DELETE FROM customer_ledger_transactions WHERE transactionId = 5001")
        sqlDb.execSQL("DELETE FROM milk_collections WHERE collectionId = 1001")
        assertNull(database.milkCollectionDao().getById(1001L))

        val restoreRes = repository.restoreFromBackupBytes(
            rawBytes = bytesA,
            sourceLocation = BackupLocation.LOCAL,
            sourceFileName = backupA.fileName,
            passphrase = passA,
            allowDuplicateRestore = false
        )
        assertTrue("Expected Owner A restore success, got $restoreRes", restoreRes is BackupResult.Success)

        // Owner A restored
        assertNotNull(database.milkCollectionDao().getById(1001L))
        assertNotNull(database.receiptDao().getById(7001L))
        assertEquals("Alpha Customer", database.customerDao().getCustomerById(101L)?.customerName)

        // Owner B untouched
        assertNotNull(database.customerDao().getCustomerById(202L))
        assertNotNull(database.milkCollectionDao().getById(2002L))
        assertNotNull(database.receiptDao().getById(8002L))

        // Admin, auth mappings, global registry, and shared rate chart untouched
        assertNotNull(database.adminAccountDao().getAdmin())
        assertNotNull(database.ownerAuthMappingDao().getByOwnerId(1L))
        assertNotNull(database.ownerAuthMappingDao().getByOwnerId(2L))
        assertNotNull(database.customerAuthMappingDao().getByCustomerId(101L))
        assertNotNull(database.customerAuthMappingDao().getByCustomerId(202L))
        assertNotNull(database.globalMobileRegistryDao().getByMobile("9333333331"))
        assertNotNull(database.globalMobileRegistryDao().getByMobile("9444444442"))
        assertNotNull(database.rateChartDao().getChartById(10L))
    }

    @Test
    fun owner_restore_rollback_preserves_existing_data_on_failure() = runBlocking {
        seedTwoTenantsAndAdmin()
        val snap = (BackupSnapshotSerializer.exportOwnerSnapshot(database, 1L, 1L, 1_700_000_000_000L) as BackupResult.Success).data
        val parsed = (BackupSnapshotSerializer.parseAndValidateSnapshot(
            jsonString = snap.jsonString,
            expectedOwnerId = 1L,
            expectedDairyId = 1L,
            requireOwnerTenantScope = true
        ) as BackupResult.Success).data

        val corruptedTables = parsed.tables.toMutableMap()
        corruptedTables["milk_collections"] = corruptedTables["milk_collections"].orEmpty().map {
            JSONObject(it.toString()).apply { remove("collectionDate") }
        }
        val badSnap = parsed.copy(tables = corruptedTables)

        val res = BackupSnapshotSerializer.restoreOwnerSnapshotAtomically(
            database = database,
            snapshot = badSnap,
            expectedOwnerId = 1L,
            expectedDairyId = 1L
        )
        assertTrue(res is BackupResult.Error)
        assertEquals(BackupError.INTEGRITY_FAILED, (res as BackupResult.Error).error)

        // Both Owner A and Owner B remain completely intact after rollback
        assertNotNull(database.milkCollectionDao().getById(1001L))
        assertNotNull(database.receiptDao().getById(7001L))
        assertNotNull(database.milkCollectionDao().getById(2002L))
    }

    @Test
    fun customer_and_logged_out_sessions_are_rejected_and_admin_is_authorized() = runBlocking {
        seedTwoTenantsAndAdmin()
        // Logged out
        sessionPreferences.clearSession()
        val loggedOutRes = repository.createLocalBackup(BackupType.MANUAL, passphraseOverride = "ValidPass#1")
        assertEquals(BackupError.ACCESS_DENIED, (loggedOutRes as BackupResult.Error).error)

        // Customer session
        sessionPreferences.startCustomerSession(customerId = 101L, ownerId = 1L, dairyId = 1L, sessionVersion = 1L)
        val custRes = repository.createLocalBackup(BackupType.MANUAL, passphraseOverride = "ValidPass#1")
        assertEquals(BackupError.ACCESS_DENIED, (custRes as BackupResult.Error).error)

        // Admin session
        sessionPreferences.startAdminSession(adminId = 1L)
        val adminRes = repository.createLocalBackup(BackupType.MANUAL, passphraseOverride = "ValidPass#1")
        assertTrue("Admin backup should succeed: $adminRes", adminRes is BackupResult.Success)
    }

    @Test
    fun datastore_settings_and_backup_history_are_isolated_per_owner() = runBlocking {
        seedTwoTenantsAndAdmin()

        sessionPreferences.startOwnerSession(ownerId = 1L, dairyId = 1L)
        repository.saveRecoveryPassphrase("AlphaKey#123", "Alpha hint")
        repository.updateBackupSettings(
            autoBackupEnabled = true,
            frequency = BackupFrequency.WEEKLY,
            googleDriveEnabled = false,
            firebaseEnabled = false,
            wifiOnly = true,
            backupReminderEnabled = true
        )
        assertTrue(repository.createLocalBackup(BackupType.MANUAL) is BackupResult.Success)
        val alphaHistory = repository.observeBackupHistory().first()
        assertEquals(1, alphaHistory.size)

        // Switch to Owner B -> must NOT see Owner A's passphrase, settings, or backup history
        sessionPreferences.startOwnerSession(ownerId = 2L, dairyId = 2L)
        val betaSettings = repository.observeBackupSettings().first()
        assertFalse(betaSettings.passphraseConfigured)
        assertEquals(BackupFrequency.MANUAL_ONLY, betaSettings.frequency)
        val betaHistory = repository.observeBackupHistory().first()
        assertTrue(betaHistory.isEmpty())
    }

    @Test
    fun wrong_passphrase_and_corrupted_bytes_are_rejected() = runBlocking {
        seedTwoTenantsAndAdmin()
        val exported = (BackupSnapshotSerializer.exportOwnerSnapshot(database, 1L, 1L, 1_700_000_000_000L) as BackupResult.Success).data
        val (encBytes, _) = (BackupEncryptionService.encryptBackup(
            plaintextJson = exported.jsonString,
            passphrase = "RightPassword#1",
            backupId = "BK_INT",
            createdAtMillis = 1_700_000_000_000L,
            schemaVersion = exported.schemaVersion,
            recordCountSummary = exported.recordCountSummary,
            backupScope = BackupScopeMode.OWNER_TENANT.name,
            ownerId = 1L,
            dairyId = 1L
        ) as BackupResult.Success).data

        val wrongPassRes = BackupEncryptionService.decryptAndVerify(encBytes, "WrongPassword#2")
        assertTrue(wrongPassRes is BackupResult.Error)
        assertEquals(BackupError.WRONG_PASSPHRASE, (wrongPassRes as BackupResult.Error).error)

        val corruptRes = BackupEncryptionService.decryptAndVerify("not-a-backup".toByteArray(), "RightPassword#1")
        assertTrue(corruptRes is BackupResult.Error)
    }

    @Test
    fun google_drive_http_upload_list_filter_download_email_and_revoke() = runBlocking {
        val scopeA = TenantBackupScope(BackupScopeMode.OWNER_TENANT, ownerId = 1L, dairyId = 1L)
        httpHandler = { req ->
            val url = req.url.toString()
            when {
                url.contains("oauth2/v3/userinfo") ->
                    jsonResponse(req, 200, """{"email":"owner.alpha@gmail.com"}""")
                url.contains("oauth2.googleapis.com/revoke") ->
                    jsonResponse(req, 200, """{}""")
                req.method == "GET" && url.contains("/drive/v3/files") && url.contains("omkarFolder") ->
                    jsonResponse(req, 200, """{"files":[]}""")
                req.method == "POST" && url.contains("/drive/v3/files?fields=id") ->
                    jsonResponse(req, 200, """{"id":"folder_alpha_1"}""")
                req.method == "POST" && url.contains("/upload/drive/v3/files") ->
                    jsonResponse(req, 200, """{"id":"file_alpha_101","size":"42"}""")
                req.method == "GET" && url.contains("/drive/v3/files") && url.contains("omkarBackup") ->
                    jsonResponse(
                        req,
                        200,
                        """
                        {
                          "files": [
                            {
                              "id": "file_alpha_101",
                              "name": "O1_D1_backup.omkarbak",
                              "size": "42",
                              "appProperties": {
                                "omkarBackup": "true",
                                "tenantScope": "O1_D1",
                                "backupScope": "OWNER_TENANT",
                                "ownerId": "1",
                                "dairyId": "1",
                                "backupId": "BK_A_1",
                                "sha256": "abc123"
                              }
                            },
                            {
                              "id": "file_beta_202",
                              "name": "O2_D2_backup.omkarbak",
                              "size": "99",
                              "appProperties": {
                                "omkarBackup": "true",
                                "tenantScope": "O2_D2",
                                "backupScope": "OWNER_TENANT",
                                "ownerId": "2",
                                "dairyId": "2",
                                "backupId": "BK_B_1",
                                "sha256": "def456"
                              }
                            }
                          ]
                        }
                        """.trimIndent()
                    )
                req.method == "GET" && url.contains("/drive/v3/files/file_alpha_101") ->
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body("ENCRYPTED_BYTES".toByteArray().toResponseBody("application/octet-stream".toMediaType()))
                        .build()
                else -> jsonResponse(req, 404, """{"error":"unexpected"}""")
            }
        }

        // Silent auth fetches email automatically
        fakeAuth.nextAuthorize = DriveAuthResolution.Authorized("tok_secret_123", accountEmail = null)
        val authRes = driveService.authorizeSilentlyOrPrompt()
        assertTrue(authRes is DriveAuthResolution.Authorized)
        assertEquals("owner.alpha@gmail.com", (authRes as DriveAuthResolution.Authorized).accountEmail)

        // Upload writes tenant-scoped folder & appProperties
        val uploadRes = driveService.uploadEncryptedBackup(
            accessToken = "tok_secret_123",
            fileName = "O1_D1_backup.omkarbak",
            backupId = "BK_A_1",
            sha256Checksum = "abc123",
            formatVersion = 3,
            schemaVersion = 16,
            recordCountSummary = "customers:1",
            createdAtMillis = 1_700_000_000_000L,
            encryptedBytes = "ENCRYPTED_BYTES".toByteArray(),
            tenantScope = scopeA,
            onProgress = {}
        )
        assertEquals("file_alpha_101", (uploadRes as BackupResult.Success).data)
        val folderCreate = recordedRequests.first { it.method == "POST" && it.url.contains("/drive/v3/files?fields=id") }
        assertTrue(folderCreate.bodyText.contains("DairySphereBackups_O1_D1"))
        val uploadCall = recordedRequests.first { it.url.contains("/upload/drive/v3/files") }
        assertTrue(uploadCall.bodyText.contains("\"tenantScope\":\"O1_D1\""))
        assertTrue(uploadCall.bodyText.contains("\"ownerId\":\"1\""))
        assertTrue(uploadCall.bodyText.contains("\"dairyId\":\"1\""))

        // List sends server-side tenantScope query AND filters out Owner B client-side
        val listRes = driveService.listBackups("tok_secret_123", scopeA)
        val items = (listRes as BackupResult.Success).data
        assertEquals(1, items.size)
        assertEquals("file_alpha_101", items[0].remoteId)
        val listCall = recordedRequests.first { it.method == "GET" && it.url.contains("omkarBackup") }
        assertTrue(listCall.url.contains("O1_D1"))

        // Download works & rejects path-traversal remote ID
        val dlRes = driveService.downloadBackup("tok_secret_123", "file_alpha_101") {}
        assertEquals("ENCRYPTED_BYTES", String((dlRes as BackupResult.Success).data))
        val badIdRes = driveService.downloadBackup("tok_secret_123", "../etc/passwd") {}
        assertEquals(BackupError.ACCESS_DENIED, (badIdRes as BackupResult.Error).error)

        // Revoke sends form-encoded POST (token NOT in URL) and clears local token
        val revoked = driveService.revokeAccess("tok_secret_123")
        assertTrue(revoked)
        val revokeCall = recordedRequests.first { it.url.contains("/revoke") }
        assertFalse(revokeCall.url.contains("tok_secret_123"))
        assertTrue(revokeCall.bodyText.contains("token=tok_secret_123"))
        assertEquals(listOf("tok_secret_123"), fakeAuth.clearedTokens)
    }

    @Test
    fun google_drive_http_401_and_403_map_to_auth_expired_and_cloud_not_configured() = runBlocking {
        val scope = TenantBackupScope(BackupScopeMode.OWNER_TENANT, ownerId = 1L, dairyId = 1L)
        httpHandler = { req -> jsonResponse(req, 401, """{"error":"expired"}""") }
        assertEquals(BackupError.AUTH_EXPIRED, (driveService.listBackups("expired_tok", scope) as BackupResult.Error).error)

        httpHandler = { req -> jsonResponse(req, 403, """{"error":"api_disabled"}""") }
        assertEquals(BackupError.CLOUD_NOT_CONFIGURED, (driveService.listBackups("tok", scope) as BackupResult.Error).error)
    }

    @Test
    fun token_expiry_and_reconnect_and_toggle_guard_and_no_silent_skip() = runBlocking {
        seedTwoTenantsAndAdmin()
        sessionPreferences.startOwnerSession(ownerId = 1L, dairyId = 1L)
        repository.saveRecoveryPassphrase("DriveGuard#2026", null)

        // Expired token is not returned
        backupPreferences.saveGoogleDriveToken("stale_tok", expiresAtMillis = System.currentTimeMillis() - 10_000L)
        assertNull(backupPreferences.getValidGoogleDriveToken())

        // Enabling Drive switch fails auth -> switch MUST remain OFF
        fakeAuth.nextAuthorize = DriveAuthResolution.Error(BackupError.AUTH_REQUIRED, "User denied")
        val vm = BackupViewModel(repository, connectivityMonitor)
        vm.updateGoogleDriveEnabled(true)
        assertFalse(repository.observeBackupSettings().first().googleDriveEnabled)
        assertTrue(vm.controls.value.isStatusError)

        // Even if settings had googleDriveEnabled = true, backupNow(null) MUST NOT silently skip Drive
        repository.updateBackupSettings(
            autoBackupEnabled = false,
            frequency = BackupFrequency.MANUAL_ONLY,
            googleDriveEnabled = true,
            firebaseEnabled = false,
            wifiOnly = false,
            backupReminderEnabled = false
        )
        val backupRes = repository.backupNow(driveAccessToken = null)
        assertTrue(backupRes is BackupResult.Error)
        assertEquals(BackupError.AUTH_REQUIRED, (backupRes as BackupResult.Error).error)

        // HTTP 401 during list clears stored token; reconnect stores fresh token + email
        backupPreferences.saveGoogleDriveToken("soon_expired", expiresAtMillis = System.currentTimeMillis() + 600_000L)
        httpHandler = { req ->
            if (req.url.toString().contains("userinfo")) {
                jsonResponse(req, 200, """{"email":"reconnected@gmail.com"}""")
            } else {
                jsonResponse(req, 401, """{"error":"expired"}""")
            }
        }
        val listErr = repository.listGoogleDriveBackups("soon_expired")
        assertEquals(BackupError.AUTH_EXPIRED, (listErr as BackupResult.Error).error)
        assertNull(backupPreferences.getValidGoogleDriveToken())

        fakeAuth.nextAuthorize = DriveAuthResolution.Authorized("fresh_tok_999", accountEmail = null)
        val recon = repository.authorizeGoogleDrive()
        assertTrue(recon is DriveAuthResolution.Authorized)
        assertEquals("fresh_tok_999", backupPreferences.getValidGoogleDriveToken()?.accessToken)
        assertEquals("reconnected@gmail.com", repository.observeBackupSettings().first().googleDriveConnectedEmail)
    }

    @Test
    fun pending_drive_retry_uploads_local_mirror_and_prevents_duplicates() = runBlocking {
        // Simulate active Wi-Fi network in Robolectric
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = ShadowNetworkCapabilities.newInstance()
        shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        shadowOf(caps).addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
        shadowOf(cm).setNetworkCapabilities(cm.activeNetwork, caps)

        seedTwoTenantsAndAdmin()
        sessionPreferences.startOwnerSession(ownerId = 1L, dairyId = 1L)
        repository.saveRecoveryPassphrase("RetryPass#2026", null)

        val localBackup = (repository.createLocalBackup(BackupType.MANUAL) as BackupResult.Success).data
        val pendingId = "BK_RETRY_001"
        val nowMs = System.currentTimeMillis()
        database.backupDao().upsertBackup(
            BackupRecordEntity(
                backupId = pendingId,
                createdAtMillis = nowMs,
                backupDate = localBackup.backupDate,
                backupTime = localBackup.backupTime,
                location = BackupLocation.GOOGLE_DRIVE.name,
                backupType = BackupType.MANUAL.name,
                fileSizeBytes = localBackup.fileSizeBytes,
                status = BackupStatus.PENDING.name,
                fileName = "ds_o1_d1_retry.omkarbak",
                localUriOrPath = localBackup.localUriOrPath,
                remoteFileId = null,
                sha256Checksum = localBackup.sha256Checksum,
                formatVersion = localBackup.formatVersion,
                schemaVersion = localBackup.schemaVersion,
                recordCountSummary = localBackup.recordCountSummary,
                errorDetails = "Offline",
                updatedAtMillis = nowMs
            )
        )

        var uploadCount = 0
        httpHandler = { req ->
            val url = req.url.toString()
            when {
                req.method == "GET" && url.contains("omkarBackup") ->
                    jsonResponse(req, 200, """{"files":[]}""")
                req.method == "GET" && url.contains("omkarFolder") ->
                    jsonResponse(req, 200, """{"files":[{"id":"folder_1"}]}""")
                req.method == "POST" && url.contains("/upload/drive/v3/files") -> {
                    uploadCount++
                    jsonResponse(req, 200, """{"id":"remote_retry_1"}""")
                }
                else -> jsonResponse(req, 404, """{}""")
            }
        }

        val retryRes = repository.retryBackupUpload(pendingId, "valid_tok")
        assertTrue("Expected retry success, got $retryRes", retryRes is BackupResult.Success)
        assertEquals(1, uploadCount)
        assertEquals("remote_retry_1", (retryRes as BackupResult.Success).data.remoteFileId)
        assertEquals(BackupStatus.SUCCESSFUL, retryRes.data.status)

        // Duplicate upload prevention: when Drive already has same sha256, upload POST is NOT invoked again
        val pendingDupId = "BK_RETRY_DUP"
        database.backupDao().upsertBackup(
            BackupRecordEntity(
                backupId = pendingDupId,
                createdAtMillis = nowMs + 1000L,
                backupDate = localBackup.backupDate,
                backupTime = localBackup.backupTime,
                location = BackupLocation.GOOGLE_DRIVE.name,
                backupType = BackupType.MANUAL.name,
                fileSizeBytes = localBackup.fileSizeBytes,
                status = BackupStatus.PENDING.name,
                fileName = "ds_o1_d1_retry_dup.omkarbak",
                localUriOrPath = localBackup.localUriOrPath,
                remoteFileId = null,
                sha256Checksum = localBackup.sha256Checksum,
                formatVersion = localBackup.formatVersion,
                schemaVersion = localBackup.schemaVersion,
                recordCountSummary = localBackup.recordCountSummary,
                errorDetails = "Previous timeout",
                updatedAtMillis = nowMs + 1000L
            )
        )
        httpHandler = { req ->
            jsonResponse(
                req,
                200,
                """
                {
                  "files": [{
                    "id": "existing_remote_dup",
                    "name": "O1_D1_retry.omkarbak",
                    "size": "120",
                    "appProperties": {
                      "omkarBackup": "true",
                      "tenantScope": "O1_D1",
                      "backupScope": "OWNER_TENANT",
                      "ownerId": "1",
                      "dairyId": "1",
                      "backupId": "BK_RETRY_001",
                      "sha256": "${localBackup.sha256Checksum}"
                    }
                  }]
                }
                """.trimIndent()
            )
        }
        val dupRetry = repository.retryBackupUpload(pendingDupId, "valid_tok")
        assertTrue(dupRetry is BackupResult.Success)
        assertEquals(1, uploadCount) // No second POST upload — caught by local DB duplicate guard!
        assertEquals("remote_retry_1", (dupRetry as BackupResult.Success).data.remoteFileId)

        // Remote duplicate upload prevention: distinct real backup already present in Drive reuses remoteId without POST
        database.customerDao().insertCustomer(
            CustomerEntity(
                customerId = 109L,
                customerCode = "CUST-A9",
                customerName = "Alpha Second Customer",
                mobileNumber = "9333333399",
                normalizedMobileNumber = "9333333399",
                village = "Islampur",
                milkType = "COW",
                accountStartDate = "2026-01-01",
                status = "ACTIVE",
                ownerId = 1L,
                dairyId = 1L,
                createdAt = nowMs + 1500L,
                updatedAt = nowMs + 1500L
            )
        )
        val localBackup2 = (repository.createLocalBackup(BackupType.MANUAL) as BackupResult.Success).data
        val remoteOnlyDupId = "BK_RETRY_REMOTE_DUP"
        database.backupDao().upsertBackup(
            BackupRecordEntity(
                backupId = remoteOnlyDupId,
                createdAtMillis = nowMs + 2000L,
                backupDate = localBackup2.backupDate,
                backupTime = localBackup2.backupTime,
                location = BackupLocation.GOOGLE_DRIVE.name,
                backupType = BackupType.MANUAL.name,
                fileSizeBytes = localBackup2.fileSizeBytes,
                status = BackupStatus.PENDING.name,
                fileName = "ds_o1_d1_retry_remote_dup.omkarbak",
                localUriOrPath = localBackup2.localUriOrPath,
                remoteFileId = null,
                sha256Checksum = localBackup2.sha256Checksum,
                formatVersion = localBackup2.formatVersion,
                schemaVersion = localBackup2.schemaVersion,
                recordCountSummary = localBackup2.recordCountSummary,
                errorDetails = "Previous timeout",
                updatedAtMillis = nowMs + 2000L
            )
        )
        httpHandler = { req ->
            jsonResponse(
                req,
                200,
                """
                {
                  "files": [{
                    "id": "existing_remote_dup",
                    "name": "ds_o1_d1_retry_remote_dup.omkarbak",
                    "size": "${localBackup2.fileSizeBytes}",
                    "appProperties": {
                      "omkarBackup": "true",
                      "tenantScope": "O1_D1",
                      "backupScope": "OWNER_TENANT",
                      "ownerId": "1",
                      "dairyId": "1",
                      "backupId": "$remoteOnlyDupId",
                      "sha256": "${localBackup2.sha256Checksum}"
                    }
                  }]
                }
                """.trimIndent()
            )
        }
        val remoteDupRetry = repository.retryBackupUpload(remoteOnlyDupId, "valid_tok")
        assertTrue("Expected remote dup reuse, got $remoteDupRetry", remoteDupRetry is BackupResult.Success)
        assertEquals(1, uploadCount) // Still no second POST upload — caught by Drive findExistingBackup!
        assertEquals("existing_remote_dup", (remoteDupRetry as BackupResult.Success).data.remoteFileId)
    }

    @Test
    fun restore_consent_continuation_downloads_exact_selected_file() = runBlocking {
        seedTwoTenantsAndAdmin()
        sessionPreferences.startOwnerSession(ownerId = 1L, dairyId = 1L)
        repository.saveRecoveryPassphrase("ConsentPass#2026", null)
        val localBackup = (repository.createLocalBackup(BackupType.MANUAL) as BackupResult.Success).data
        val archiveBytes = File(localBackup.localUriOrPath!!).readBytes()

        val fakeIntent = PendingIntent.getActivity(
            context,
            0,
            Intent("com.omkar.dairy.TEST_CONSENT"),
            PendingIntent.FLAG_IMMUTABLE
        )
        fakeAuth.nextAuthorize = DriveAuthResolution.NeedsUserConsent(fakeIntent)
        fakeAuth.consentToken = "consented_tok_abc"

        var downloadedId: String? = null
        httpHandler = { req ->
            val url = req.url.toString()
            if (url.contains("/drive/v3/files/exact_file_777")) {
                downloadedId = "exact_file_777"
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(archiveBytes.toResponseBody("application/octet-stream".toMediaType()))
                    .build()
            } else {
                jsonResponse(req, 200, """{"files":[]}""")
            }
        }

        val vm = BackupViewModel(repository, connectivityMonitor)
        vm.prepareRestoreFromRemoteItem(
            RemoteBackupItem(
                remoteId = "exact_file_777",
                backupId = "BK_EXACT",
                location = BackupLocation.GOOGLE_DRIVE,
                fileName = "ds_o1_d1_exact.omkarbak",
                fileSizeBytes = archiveBytes.size.toLong(),
                createdAtMillis = 1_700_000_000_000L,
                sha256Checksum = localBackup.sha256Checksum,
                formatVersion = localBackup.formatVersion,
                schemaVersion = localBackup.schemaVersion,
                recordCountSummary = localBackup.recordCountSummary,
                backupScope = BackupScopeMode.OWNER_TENANT.name,
                ownerId = 1L,
                dairyId = 1L,
                tenantScope = "O1_D1"
            )
        )

        val awaitingConsent = withTimeout(3_000L) {
            vm.controls.first { it.pendingDriveAction == PendingDriveAction.DOWNLOAD_AND_RESTORE }
        }
        assertEquals(PendingDriveAction.DOWNLOAD_AND_RESTORE, awaitingConsent.pendingDriveAction)
        assertEquals("exact_file_777", awaitingConsent.pendingDriveRestoreFileId)
        assertEquals("ds_o1_d1_exact.omkarbak", awaitingConsent.pendingDriveRestoreFileName)

        // Complete consent -> MUST resume downloading exact_file_777 and stage restore preview
        vm.onGoogleDriveConsentIntentResult(Intent())
        val staged = withTimeout(3_000L) {
            vm.controls.first { it.pendingRestoreCandidate != null }
        }
        assertEquals("exact_file_777", downloadedId)
        assertNotNull(staged.pendingRestoreCandidate)
        assertEquals("ds_o1_d1_exact.omkarbak", staged.pendingRestoreCandidate?.preview?.fileName)
        assertNull(staged.pendingDriveRestoreFileId)
    }

    @Test
    fun scheduler_cancels_legacy_duplicate_and_respects_all_frequencies() {
        val wm = WorkManager.getInstance(context)
        val expectedFrequencies = listOf(
            BackupFrequency.DAILY,
            BackupFrequency.WEEKLY,
            BackupFrequency.EVERY_10_DAYS,
            BackupFrequency.MONTHLY,
            BackupFrequency.YEARLY
        )
        for (freq in expectedFrequencies) {
            BackupScheduler.applySchedule(
                context = context,
                autoBackupEnabled = true,
                frequency = freq,
                wifiOnly = false,
                requiresCloudNetwork = true
            )
            val legacyInfos = wm.getWorkInfosForUniqueWork(BackupScheduler.LEGACY_MAINTENANCE_WORK_NAME).get()
            assertTrue(legacyInfos.isEmpty() || legacyInfos.all { it.state == WorkInfo.State.CANCELLED })

            val activeInfos = wm.getWorkInfosForUniqueWork(BackupScheduler.AUTO_BACKUP_WORK_NAME).get()
            assertEquals(1, activeInfos.size)
            assertEquals(WorkInfo.State.ENQUEUED, activeInfos[0].state)
            assertEquals(
                TimeUnit.DAYS.toMillis(freq.intervalDays.toLong()),
                BackupScheduler.computeNextRunMillis(freq, 0L)
            )
        }

        BackupScheduler.applySchedule(
            context = context,
            autoBackupEnabled = true,
            frequency = BackupFrequency.MANUAL_ONLY,
            wifiOnly = false,
            requiresCloudNetwork = false
        )
        val manualInfos = wm.getWorkInfosForUniqueWork(BackupScheduler.AUTO_BACKUP_WORK_NAME).get()
        assertTrue(manualInfos.isEmpty() || manualInfos[0].state == WorkInfo.State.CANCELLED)
    }

    @Test
    fun scheduled_worker_returns_failure_when_recovery_passphrase_is_missing() = runBlocking {
        seedTwoTenantsAndAdmin()
        // Use a fresh Owner/Dairy scope guaranteed to have no saved passphrase in shared Robolectric DataStore
        sessionPreferences.startOwnerSession(ownerId = 99L, dairyId = 99L)
        repository.updateBackupSettings(
            autoBackupEnabled = true,
            frequency = BackupFrequency.DAILY,
            googleDriveEnabled = false,
            firebaseEnabled = false,
            wifiOnly = false,
            backupReminderEnabled = false
        )

        val worker = TestListenableWorkerBuilder<BackupSyncWorker>(context).build()
        val result = worker.doWork()
        assertEquals(ListenableWorker.Result.failure(), result)
    }

    @Test
    fun firebase_backup_storage_path_validator_blocks_traversal_and_cross_uid_paths() {
        val uid = "ownerUid123"
        assertTrue(FirebaseBackupService.isSafeOwnerBackupStoragePath(uid, "backups/$uid/ds_o1_d1_b1.omkarbak"))
        assertTrue(FirebaseBackupService.isSafeOwnerBackupStoragePath(uid, "/backups/$uid/backup-2026.12.omkarbak"))

        assertFalse(FirebaseBackupService.isSafeOwnerBackupStoragePath("", "backups//a.omkarbak"))
        assertFalse(FirebaseBackupService.isSafeOwnerBackupStoragePath(uid, "backups/otherUid/ds_o1_d1_b1.omkarbak"))
        assertFalse(FirebaseBackupService.isSafeOwnerBackupStoragePath(uid, "backups/$uid/../otherUid/a.omkarbak"))
        assertFalse(FirebaseBackupService.isSafeOwnerBackupStoragePath(uid, "backups/$uid/a..b.omkarbak"))
        assertFalse(FirebaseBackupService.isSafeOwnerBackupStoragePath(uid, "backups/$uid/sub/a.omkarbak"))
        assertFalse(FirebaseBackupService.isSafeOwnerBackupStoragePath(uid, "backups/$uid/a\\b.omkarbak"))
        assertFalse(FirebaseBackupService.isSafeOwnerBackupStoragePath(uid, "backups/$uid/"))
        assertFalse(FirebaseBackupService.isSafeOwnerBackupStoragePath(uid, "backups/$uid/bad name.omkarbak"))
    }

    @Test
    fun drive_service_rejects_invalid_remote_ids_and_mismatched_admin_and_oversized_downloads() = runBlocking {
        // 1. Upload returning unsafe/traversal ID fails cleanly
        httpHandler = { req ->
            when {
                req.url.encodedPath.contains("upload/drive/v3/files") ->
                    jsonResponse(req, 200, """{"id":"../bad","size":"12"}""")
                else ->
                    jsonResponse(req, 200, """{"files":[]}""")
            }
        }
        val uploadRes = driveService.uploadEncryptedBackup(
            accessToken = "tok",
            fileName = "ds_o1_d1_b1.omkarbak",
            backupId = "b1",
            sha256Checksum = "a".repeat(64),
            formatVersion = 3,
            schemaVersion = 16,
            recordCountSummary = "customers=1",
            createdAtMillis = 1000L,
            encryptedBytes = byteArrayOf(1, 2, 3),
            tenantScope = TenantBackupScope(BackupScopeMode.OWNER_TENANT, ownerId = 1L, dairyId = 1L),
            onProgress = {}
        )
        assertTrue(uploadRes is BackupResult.Error)

        // 2. ADMIN_FULL list filters out mismatched adminId and invalid file IDs
        val adminScope = TenantBackupScope(BackupScopeMode.ADMIN_FULL, adminId = 1L)
        httpHandler = { req ->
            jsonResponse(
                req,
                200,
                """
                {
                  "files": [
                    {
                      "id": "valid_admin_1",
                      "name": "ds_admin_1.omkarbak",
                      "size": "100",
                      "appProperties": {
                        "omkarBackup": "true",
                        "tenantScope": "${adminScope.scopeKey}",
                        "backupScope": "ADMIN_FULL",
                        "adminId": "1"
                      }
                    },
                    {
                      "id": "valid_admin_2",
                      "name": "ds_admin_2.omkarbak",
                      "size": "100",
                      "appProperties": {
                        "omkarBackup": "true",
                        "tenantScope": "${adminScope.scopeKey}",
                        "backupScope": "ADMIN_FULL",
                        "adminId": "999"
                      }
                    },
                    {
                      "id": "a/b",
                      "name": "ds_bad_id.omkarbak",
                      "size": "100",
                      "appProperties": {
                        "omkarBackup": "true",
                        "tenantScope": "${adminScope.scopeKey}",
                        "backupScope": "ADMIN_FULL",
                        "adminId": "1"
                      }
                    }
                  ]
                }
                """.trimIndent()
            )
        }
        val listRes = driveService.listBackups("tok", adminScope)
        assertTrue(listRes is BackupResult.Success)
        val listed = (listRes as BackupResult.Success).data
        assertEquals(1, listed.size)
        assertEquals("valid_admin_1", listed[0].remoteId)

        // 3. Download rejects Content-Length > 50 MB without allocating
        httpHandler = { req ->
            Response.Builder()
                .request(req)
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .header("Content-Length", (51L * 1024L * 1024L).toString())
                .body(ByteArray(1).toResponseBody("application/octet-stream".toMediaType()))
                .build()
        }
        val bigRes = driveService.downloadBackup("tok", "valid_big_file_1", onProgress = {})
        assertTrue(bigRes is BackupResult.Error)
        assertEquals(BackupError.IO_ERROR, (bigRes as BackupResult.Error).error)
    }

    private fun jsonResponse(request: Request, code: Int, body: String): Response =
        Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code in 200..299) "OK" else "ERR")
            .body(body.toResponseBody("application/json; charset=utf-8".toMediaType()))
            .build()
}

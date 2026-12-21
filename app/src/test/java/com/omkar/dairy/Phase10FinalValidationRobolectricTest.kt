package com.omkar.dairy

import android.app.Application
import android.content.Context
import android.content.pm.ApplicationInfo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.testing.WorkManagerTestInitHelper
import com.example.BuildConfig
import com.example.R
import com.omkar.dairy.data.backup.BackupEncryptionService
import com.omkar.dairy.data.backup.BackupPreferences
import com.omkar.dairy.data.backup.FirebaseBackupService
import com.omkar.dairy.data.backup.GoogleDriveBackupService
import com.omkar.dairy.data.backup.LocalBackupService
import com.omkar.dairy.data.entity.AppSettingsEntity
import com.omkar.dairy.data.entity.DairyProfileEntity
import com.omkar.dairy.data.entity.OwnerEntity
import com.omkar.dairy.data.local.KeystoreCryptoManager
import com.omkar.dairy.data.local.OmkarDairyDatabase
import com.omkar.dairy.data.local.PasswordHasher
import com.omkar.dairy.data.local.SessionPreferences
import com.omkar.dairy.data.rate.RoomRateProvider
import com.omkar.dairy.data.repository.AdvanceRepositoryImpl
import com.omkar.dairy.data.repository.BackupRepositoryImpl
import com.omkar.dairy.data.repository.CustomerLedgerRepositoryImpl
import com.omkar.dairy.data.repository.CustomerRepositoryImpl
import com.omkar.dairy.data.repository.DairyProfileRepositoryImpl
import com.omkar.dairy.data.repository.MilkCollectionRepositoryImpl
import com.omkar.dairy.data.repository.OwnerRepositoryImpl
import com.omkar.dairy.data.repository.PaymentRepositoryImpl
import com.omkar.dairy.data.repository.RateRepositoryImpl
import com.omkar.dairy.data.repository.SettingsRepositoryImpl
import com.omkar.dairy.data.sync.FirestoreErrorHandler
import com.omkar.dairy.data.sync.SyncFirestoreOperationType
import com.omkar.dairy.domain.model.AppLanguage
import com.omkar.dairy.domain.model.BackupError
import com.omkar.dairy.domain.model.BackupResult
import com.omkar.dairy.domain.model.BackupType
import com.omkar.dairy.domain.model.CollectionResult
import com.omkar.dairy.domain.model.CollectionSession
import com.omkar.dairy.domain.model.CustomerError
import com.omkar.dairy.domain.model.CustomerResult
import com.omkar.dairy.domain.model.CustomerStatus
import com.omkar.dairy.domain.model.LedgerError
import com.omkar.dairy.domain.model.LedgerResult
import com.omkar.dairy.domain.model.MilkType
import com.omkar.dairy.domain.model.PaymentMode
import com.omkar.dairy.domain.model.PaymentType
import com.omkar.dairy.domain.model.RateEntryMode
import com.omkar.dairy.domain.model.RateEntryStatus
import com.omkar.dairy.domain.model.RateResult
import com.omkar.dairy.domain.model.ThemeMode
import com.omkar.dairy.presentation.components.ProvideAppLocale
import com.omkar.dairy.presentation.settings.SettingsScreen
import com.omkar.dairy.presentation.settings.SettingsViewModel
import com.omkar.dairy.presentation.theme.OmkarDairyTheme
import com.omkar.dairy.utils.ConnectivityMonitor
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.math.BigDecimal

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class, qualifiers = "w411dp-h915dp-xxhdpi")
class Phase10FinalValidationRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var database: OmkarDairyDatabase
    private lateinit var cryptoManager: KeystoreCryptoManager
    private lateinit var sessionPrefs: SessionPreferences
    private lateinit var backupPreferences: BackupPreferences
    private lateinit var localBackupService: LocalBackupService
    private lateinit var ownerRepo: OwnerRepositoryImpl
    private lateinit var dairyProfileRepo: DairyProfileRepositoryImpl
    private lateinit var settingsRepo: SettingsRepositoryImpl
    private lateinit var customerRepo: CustomerRepositoryImpl
    private lateinit var rateRepo: RateRepositoryImpl
    private lateinit var collectionRepo: MilkCollectionRepositoryImpl
    private lateinit var ledgerRepo: CustomerLedgerRepositoryImpl
    private lateinit var paymentRepo: PaymentRepositoryImpl
    private lateinit var advanceRepo: AdvanceRepositoryImpl
    private lateinit var backupRepo: BackupRepositoryImpl

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        WorkManagerTestInitHelper.initializeTestWorkManager(
            context,
            Configuration.Builder().build()
        )
        database = Room.inMemoryDatabaseBuilder(context, OmkarDairyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        cryptoManager = KeystoreCryptoManager()
        sessionPrefs = SessionPreferences(context, cryptoManager)
        backupPreferences = BackupPreferences(context, cryptoManager)
        localBackupService = LocalBackupService(context)
        localBackupService.getInternalBackupDir().listFiles()?.forEach { it.delete() }

        val rateProvider = RoomRateProvider(database)
        ownerRepo = OwnerRepositoryImpl(database, sessionPrefs)
        dairyProfileRepo = DairyProfileRepositoryImpl(context, database)
        settingsRepo = SettingsRepositoryImpl(database, context)
        customerRepo = CustomerRepositoryImpl(database, context)
        rateRepo = RateRepositoryImpl(database, rateProvider, context)
        collectionRepo = MilkCollectionRepositoryImpl(database, rateProvider, context)
        ledgerRepo = CustomerLedgerRepositoryImpl(database)
        paymentRepo = PaymentRepositoryImpl(database)
        advanceRepo = AdvanceRepositoryImpl(database)
        backupRepo = BackupRepositoryImpl(
            context = context,
            database = database,
            backupPreferences = backupPreferences,
            localBackupService = localBackupService,
            googleDriveBackupService = GoogleDriveBackupService(context),
            firebaseBackupService = FirebaseBackupService(context),
            connectivityMonitor = ConnectivityMonitor(context)
        )

        runBlocking {
            val now = 1_700_000_000_000L
            database.ownerDao().insertOwner(
                OwnerEntity(
                    ownerId = 1L,
                    ownerName = "Omkar Jankar",
                    mobileNumber = "9822001122",
                    email = "omkarjankar0102@gmail.com",
                    passwordHash = PasswordHasher.hashSecret("DairyPass#2026"),
                    recoveryKeyHash = PasswordHasher.hashRecoveryKey("ABCD-EFGH-JKLM-NPQR"),
                    createdAt = now,
                    updatedAt = now
                )
            )
            database.dairyProfileDao().upsertDairyProfile(
                DairyProfileEntity(
                    dairyId = 1L,
                    ownerId = 1L,
                    dairyName = "Omkar Dairy",
                    dairyCode = "OMK01",
                    ownerName = "Omkar Jankar",
                    mobileNumber = "9822001122",
                    address = "Main Road",
                    village = "Islampur",
                    taluka = "Walwa",
                    district = "Sangli",
                    state = "Maharashtra",
                    createdAt = now,
                    updatedAt = now
                )
            )
            database.appSettingsDao().upsertSettings(
                AppSettingsEntity(settingId = 1L, createdAt = now, updatedAt = now)
            )
        }
    }

    @After
    fun tearDown() {
        database.close()
        localBackupService.getInternalBackupDir().listFiles()?.forEach { it.delete() }
    }

    @Test
    fun `manifest disables OS autoBackup and branding constants match release config`() {
        val appFlags = context.applicationInfo.flags
        assertEquals(
            "android:allowBackup must be false in AndroidManifest.xml",
            0,
            appFlags and ApplicationInfo.FLAG_ALLOW_BACKUP
        )
        assertEquals("DairySphere Management", context.getString(R.string.app_name))
        assertEquals("1.0", BuildConfig.VERSION_NAME)
        assertEquals(1, BuildConfig.VERSION_CODE)
        assertEquals("com.aistudio.omkardairy.xkmqzp", BuildConfig.APPLICATION_ID)
    }

    @Test
    fun `security controls verify PBKDF2 hashing, redacted Firestore error logs, and encrypted backup failure safety`() = runBlocking {
        // 1. Password & recovery key hashing
        val rawPass = "Omkar@2026"
        val hash1 = PasswordHasher.hashSecret(rawPass)
        val hash2 = PasswordHasher.hashSecret(rawPass)
        assertNotEquals("Salted PBKDF2 hashes must differ", hash1, hash2)
        assertTrue(hash1.startsWith("120000:"))
        assertTrue(PasswordHasher.verifySecret(rawPass, hash1))
        assertFalse(PasswordHasher.verifySecret("WrongPass", hash1))

        val recoveryKey = PasswordHasher.generateRecoveryKey()
        val rkHash = PasswordHasher.hashRecoveryKey(recoveryKey)
        assertTrue(PasswordHasher.verifyRecoveryKey(recoveryKey, rkHash))
        assertFalse(PasswordHasher.verifyRecoveryKey("AAAA-BBBB-CCCC-DDDD", rkHash))

        // 2. FirestoreErrorHandler redacts user PII (no userId/email/providerInfo keys)
        val errorJsonRaw = FirestoreErrorHandler.handleFirestoreError(
            exception = IllegalStateException("PERMISSION_DENIED"),
            operationType = SyncFirestoreOperationType.WRITE,
            path = "users/test/backups/b1",
            auth = null
        )
        val errorJson = JSONObject(errorJsonRaw)
        assertEquals("PERMISSION_DENIED", errorJson.getString("error"))
        assertEquals("write", errorJson.getString("operationType"))
        assertFalse(errorJson.has("userId"))
        assertFalse(errorJson.has("authInfo"))
        assertFalse(errorJson.has("email"))

        // 3. Seed real customer before testing encrypted backup, wrong-passphrase rejection, and corrupt-file rollback
        val cRes = customerRepo.createCustomer(
            customerName = "Ramesh Pawar",
            mobileNumber = "9876543210",
            village = "Ashta",
            fullAddress = null,
            milkType = MilkType.COW,
            accountStartDate = "2026-11-01",
            status = CustomerStatus.ACTIVE,
            remarks = null
        ) as CustomerResult.Success
        val customerId = cRes.data.customerId

        assertTrue(backupRepo.saveRecoveryPassphrase("DairyPass#2026", "Dairy year") is BackupResult.Success)
        val backupRes = backupRepo.createLocalBackup(BackupType.MANUAL)
        assertTrue("Expected backup success, got $backupRes", backupRes is BackupResult.Success)
        val backupRecord = (backupRes as BackupResult.Success).data
        val archiveFile = File(backupRecord.localUriOrPath!!)
        assertTrue(archiveFile.exists())

        // Wrong passphrase must fail safely
        val rawBytes = archiveFile.readBytes()
        val wrongDecrypt = BackupEncryptionService.decryptAndVerify(rawBytes, "WrongPassphrase99")
        assertTrue(wrongDecrypt is BackupResult.Error)
        assertEquals(BackupError.WRONG_PASSPHRASE, (wrongDecrypt as BackupResult.Error).error)

        // Corrupted file restore must fail safely and leave existing customer intact
        val corruptRestore = backupRepo.restoreFromBackupBytes(
            rawBytes = "{invalid-corrupt-envelope".toByteArray(Charsets.UTF_8),
            sourceLocation = com.omkar.dairy.domain.model.BackupLocation.LOCAL,
            sourceFileName = "corrupt_phase10.omkarbak",
            passphrase = "DairyPass#2026",
            allowDuplicateRestore = false
        )
        assertTrue(corruptRestore is BackupResult.Error)
        assertEquals("Ramesh Pawar", customerRepo.observeCustomerById(customerId).first()?.customerName)
    }

    @Test
    fun `financial accuracy preserves historical rate snapshots, prevents duplicate customers and payments, and keeps advance separate`() = runBlocking {
        val c1 = (customerRepo.createCustomer(
            customerName = "Sunita Patil",
            mobileNumber = "9811223344",
            village = "Walwa",
            fullAddress = null,
            milkType = MilkType.BOTH,
            accountStartDate = "2026-11-01",
            status = CustomerStatus.ACTIVE,
            remarks = null
        ) as CustomerResult.Success).data

        // Duplicate customer mobile blocked even with formatting differences
        val dupCustomer = customerRepo.createCustomer(
            customerName = "Duplicate Person",
            mobileNumber = "+91 98112 23344",
            village = "Walwa",
            fullAddress = null,
            milkType = MilkType.COW,
            accountStartDate = "2026-11-01",
            status = CustomerStatus.ACTIVE,
            remarks = null
        )
        assertTrue(dupCustomer is CustomerResult.Failure)
        assertEquals(CustomerError.DUPLICATE_MOBILE, (dupCustomer as CustomerResult.Failure).error)

        // Create Cow Rate Chart v1 = 38.55/L and record Morning Cow collection
        val v1Chart = (rateRepo.createRateChart(
            chartName = "Cow Nov V1",
            milkType = MilkType.COW,
            effectiveFrom = "2026-11-01",
            effectiveTo = null,
            remarks = null
        ) as RateResult.Success).data
        rateRepo.addRateEntry(
            rateChartId = v1Chart.rateChartId,
            entryMode = RateEntryMode.EXACT,
            fatRaw = "4.1",
            snfRaw = "8.5",
            fatMinRaw = "",
            fatMaxRaw = "",
            snfMinRaw = "",
            snfMaxRaw = "",
            rateRaw = "38.55",
            effectiveFrom = "2026-11-01",
            remarks = null,
            status = RateEntryStatus.ACTIVE
        )
        rateRepo.activateRateChart(v1Chart.rateChartId)

        val col1 = (collectionRepo.saveCollection(
            customerId = c1.customerId,
            collectionDate = "2026-11-10",
            session = CollectionSession.MORNING,
            milkType = MilkType.COW,
            liters = 12.5,
            fat = 4.1,
            snf = 8.5
        ) as CollectionResult.Success).data
        // 12.5 * 38.55 = 481.875 -> 481.88 (HALF_UP)
        assertEquals(BigDecimal("38.55"), col1.ratePerLiter)
        assertEquals(BigDecimal("481.88"), col1.totalAmount)

        // Publish Rate Chart v2 = 42.00/L -> historical col1 MUST preserve 38.55 & 481.88
        val v2Chart = (rateRepo.createRateChart(
            chartName = "Cow Nov V2",
            milkType = MilkType.COW,
            effectiveFrom = "2026-11-15",
            effectiveTo = null,
            remarks = null
        ) as RateResult.Success).data
        rateRepo.addRateEntry(
            rateChartId = v2Chart.rateChartId,
            entryMode = RateEntryMode.EXACT,
            fatRaw = "4.1",
            snfRaw = "8.5",
            fatMinRaw = "",
            fatMaxRaw = "",
            snfMinRaw = "",
            snfMaxRaw = "",
            rateRaw = "42.00",
            effectiveFrom = "2026-11-15",
            remarks = null,
            status = RateEntryStatus.ACTIVE
        )
        rateRepo.activateRateChart(v2Chart.rateChartId)

        val col2 = (collectionRepo.saveCollection(
            customerId = c1.customerId,
            collectionDate = "2026-11-16",
            session = CollectionSession.EVENING,
            milkType = MilkType.COW,
            liters = 10.0,
            fat = 4.1,
            snf = 8.5
        ) as CollectionResult.Success).data
        assertEquals(BigDecimal("42.00"), col2.ratePerLiter)
        assertEquals(BigDecimal("420.00"), col2.totalAmount)

        val historicalCol1 = database.milkCollectionDao().getById(col1.collectionId)!!
        assertEquals("38.55", historicalCol1.ratePerLiter)
        assertEquals("481.88", historicalCol1.totalAmount)

        // Total milk credit = 481.88 + 420.00 = 901.88
        var summary = ledgerRepo.observeCustomerFinancialSummary(c1.customerId).first()!!
        assertEquals(BigDecimal("901.88"), summary.totalMilkAmount)
        assertEquals(BigDecimal("901.88"), summary.outstandingPayableBalance)

        // Advance given does not mix into milk payable until adjusted
        val adv = (advanceRepo.giveAdvance(
            customerId = c1.customerId,
            advanceDate = "2026-11-16",
            amount = BigDecimal("500.00"),
            paymentMode = PaymentMode.CASH,
            purpose = "Festival advance",
            referenceNumber = null,
            remarks = null
        ) as LedgerResult.Success).data
        summary = ledgerRepo.observeCustomerFinancialSummary(c1.customerId).first()!!
        assertEquals(BigDecimal("901.88"), summary.outstandingPayableBalance)
        assertEquals(BigDecimal("500.00"), summary.remainingAdvanceBalance)

        // Payment + duplicate submission protection
        val payOk = paymentRepo.recordPayment(
            customerId = c1.customerId,
            paymentDate = "2026-11-17",
            amount = BigDecimal("401.88"),
            paymentType = PaymentType.REGULAR_PAYMENT,
            paymentMode = PaymentMode.PHONEPE,
            referenceNumber = "UTR-PH10",
            remarks = "Half settle",
            confirmOverpayment = false
        )
        assertTrue(payOk is LedgerResult.Success)
        val payDup = paymentRepo.recordPayment(
            customerId = c1.customerId,
            paymentDate = "2026-11-17",
            amount = BigDecimal("401.88"),
            paymentType = PaymentType.REGULAR_PAYMENT,
            paymentMode = PaymentMode.PHONEPE,
            referenceNumber = "UTR-PH10",
            remarks = "Half settle",
            confirmOverpayment = false
        )
        assertEquals(LedgerError.DUPLICATE_PAYMENT_SUBMISSION, (payDup as LedgerResult.Failure).error)

        // Adjust 200.00 from advance -> payable = 901.88 - 401.88 - 200.00 = 300.00; advance = 300.00
        assertTrue(
            advanceRepo.adjustAdvance(
                advanceId = adv.advanceId,
                adjustmentDate = "2026-11-18",
                amount = BigDecimal("200.00"),
                remarks = "Adjust",
                confirmOverPayable = false
            ) is LedgerResult.Success
        )
        summary = ledgerRepo.observeCustomerFinancialSummary(c1.customerId).first()!!
        assertEquals(BigDecimal("300.00"), summary.outstandingPayableBalance)
        assertEquals(BigDecimal("300.00"), summary.remainingAdvanceBalance)
    }

    @Test
    fun `about dialog displays Omkar Dairy version and support contact in english`() {
        val viewModel = SettingsViewModel(ownerRepo, dairyProfileRepo, settingsRepo)
        composeRule.setContent {
            ProvideAppLocale(language = AppLanguage.ENGLISH) {
                OmkarDairyTheme(themeMode = ThemeMode.LIGHT) {
                    SettingsScreen(
                        viewModel = viewModel,
                        onBack = {},
                        onEditDairyProfile = {},
                        onOpenBackup = {},
                        onOpenAuditHistory = {},
                        onOpenRecycleBin = {},
                        onOpenSyncStatus = {},
                        onLoggedOut = {}
                    )
                }
            }
        }

        composeRule.onNodeWithTag("settings_screen").performScrollToNode(hasTestTag("settings_logout_item"))
        composeRule.onNodeWithTag("settings_app_info_item").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("app_info_dialog").assertExists()
        composeRule.onNodeWithText("Version: 1.0 (Build 1)").assertExists()
        composeRule.onNodeWithText("Support Email: omkarjankar0102@gmail.com").assertExists()
    }

    @Test
    fun `about dialog displays Omkar Dairy version and support contact in marathi`() {
        val viewModel = SettingsViewModel(ownerRepo, dairyProfileRepo, settingsRepo)
        composeRule.setContent {
            ProvideAppLocale(language = AppLanguage.MARATHI) {
                OmkarDairyTheme(themeMode = ThemeMode.LIGHT) {
                    SettingsScreen(
                        viewModel = viewModel,
                        onBack = {},
                        onEditDairyProfile = {},
                        onOpenBackup = {},
                        onOpenAuditHistory = {},
                        onOpenRecycleBin = {},
                        onOpenSyncStatus = {},
                        onLoggedOut = {}
                    )
                }
            }
        }

        composeRule.onNodeWithTag("settings_screen").performScrollToNode(hasTestTag("settings_logout_item"))
        composeRule.onNodeWithTag("settings_app_info_item").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("app_info_dialog").assertExists()
        composeRule.onNodeWithText("आवृत्ती: 1.0", substring = true).assertExists()
        composeRule.onNodeWithText("सपोर्ट ईमेल: omkarjankar0102@gmail.com").assertExists()
    }
}

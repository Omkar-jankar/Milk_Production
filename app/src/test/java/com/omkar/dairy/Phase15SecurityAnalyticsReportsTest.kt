package com.omkar.dairy

import android.app.Application
import android.content.Context
import android.util.Base64
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.testing.WorkManagerTestInitHelper
import com.omkar.dairy.data.backup.BackupEncryptionService
import com.omkar.dairy.data.backup.BackupPreferences
import com.omkar.dairy.data.backup.FirebaseBackupService
import com.omkar.dairy.data.backup.GoogleDriveBackupService
import com.omkar.dairy.data.backup.LocalBackupService
import com.omkar.dairy.data.entity.AppSettingsEntity
import com.omkar.dairy.data.local.KeystoreCryptoManager
import com.omkar.dairy.data.local.OmkarDairyDatabase
import com.omkar.dairy.data.local.SessionPreferences
import com.omkar.dairy.data.rate.RoomRateProvider
import com.omkar.dairy.data.receipt.ReportCsvGenerator
import com.omkar.dairy.data.repository.AdminRepositoryImpl
import com.omkar.dairy.data.repository.AnimalFeedRepositoryImpl
import com.omkar.dairy.data.repository.BackupRepositoryImpl
import com.omkar.dairy.data.repository.CustomerAuthRepositoryImpl
import com.omkar.dairy.data.repository.CustomerRepositoryImpl
import com.omkar.dairy.data.repository.DairyFinanceRepositoryImpl
import com.omkar.dairy.data.repository.MilkCollectionRepositoryImpl
import com.omkar.dairy.data.repository.OwnerRepositoryImpl
import com.omkar.dairy.data.repository.ReceiptRepositoryImpl
import com.omkar.dairy.data.repository.ReportRepositoryImpl
import com.omkar.dairy.data.repository.SecurityRepositoryImpl
import com.omkar.dairy.data.repository.SettingsRepositoryImpl
import com.omkar.dairy.data.security.SecurityCoordinator
import com.omkar.dairy.domain.model.AccountStatus
import com.omkar.dairy.domain.model.AppLanguage
import com.omkar.dairy.domain.model.AuditActionType
import com.omkar.dairy.domain.model.AuditModule
import com.omkar.dairy.domain.model.AuthError
import com.omkar.dairy.domain.model.AuthSessionDecision
import com.omkar.dairy.domain.model.BackupError
import com.omkar.dairy.domain.model.BackupLocation
import com.omkar.dairy.domain.model.BackupResult
import com.omkar.dairy.domain.model.BackupType
import com.omkar.dairy.domain.model.CollectionSession
import com.omkar.dairy.domain.model.CustomerRegistrationRequest
import com.omkar.dairy.domain.model.CustomerStatus
import com.omkar.dairy.domain.model.DomainResult
import com.omkar.dairy.domain.model.ExpenseCategory
import com.omkar.dairy.domain.model.ExpenseCreateUpdateInput
import com.omkar.dairy.domain.model.ExpensePaymentStatus
import com.omkar.dairy.domain.model.FeedCategory
import com.omkar.dairy.domain.model.FeedResult
import com.omkar.dairy.domain.model.FeedSaleLineInput
import com.omkar.dairy.domain.model.FeedSettlementMode
import com.omkar.dairy.domain.model.FeedUnit
import com.omkar.dairy.domain.model.FinanceResult
import com.omkar.dairy.domain.model.MilkType
import com.omkar.dairy.domain.model.OwnerRegistrationRequest
import com.omkar.dairy.domain.model.PaymentMode
import com.omkar.dairy.domain.model.ReportCategory
import com.omkar.dairy.domain.model.ReportDateFilterState
import com.omkar.dairy.domain.model.ReportDatePreset
import com.omkar.dairy.domain.model.ReportPdfResult
import com.omkar.dairy.domain.model.RestoreOutcomeStatus
import com.omkar.dairy.domain.model.SecurityError
import com.omkar.dairy.domain.model.SecurityResult
import com.omkar.dairy.domain.model.SessionRole
import com.omkar.dairy.domain.model.SubscriptionPaymentStatus
import com.omkar.dairy.domain.model.SubscriptionPlanType
import com.omkar.dairy.domain.model.ThemeMode
import com.omkar.dairy.domain.usecase.SecurityInputValidator
import com.omkar.dairy.presentation.components.ProvideAppLocale
import com.omkar.dairy.presentation.reports.AnalyticsDashboardScreen
import com.omkar.dairy.presentation.reports.AnalyticsViewModel
import com.omkar.dairy.presentation.reports.FatSnfAnalysisReportScreen
import com.omkar.dairy.presentation.reports.ReportViewModel
import com.omkar.dairy.presentation.security.SecurityDashboardScreen
import com.omkar.dairy.presentation.security.SecurityDashboardViewModel
import com.omkar.dairy.presentation.theme.OmkarDairyTheme
import com.omkar.dairy.utils.ConnectivityMonitor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.math.BigDecimal

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [36],
    application = Application::class,
    qualifiers = "w411dp-h915dp-xxhdpi",
    shadows = [ShadowPdfDocument::class, ShadowPdfDocumentPage::class]
)
class Phase15SecurityAnalyticsReportsTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var context: Context
    private lateinit var database: OmkarDairyDatabase
    private lateinit var cryptoManager: KeystoreCryptoManager
    private lateinit var sessionPreferences: SessionPreferences
    private lateinit var backupPreferences: BackupPreferences
    private lateinit var firebaseBackupService: FirebaseBackupService
    private lateinit var adminRepository: AdminRepositoryImpl
    private lateinit var ownerRepository: OwnerRepositoryImpl
    private lateinit var customerRepository: CustomerRepositoryImpl
    private lateinit var customerAuthRepository: CustomerAuthRepositoryImpl
    private lateinit var receiptRepository: ReceiptRepositoryImpl
    private lateinit var collectionRepository: MilkCollectionRepositoryImpl
    private lateinit var animalFeedRepository: AnimalFeedRepositoryImpl
    private lateinit var financeRepository: DairyFinanceRepositoryImpl
    private lateinit var settingsRepository: SettingsRepositoryImpl
    private lateinit var reportRepository: ReportRepositoryImpl
    private lateinit var securityRepository: SecurityRepositoryImpl
    private lateinit var backupRepository: BackupRepositoryImpl

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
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
        backupPreferences = BackupPreferences(context, cryptoManager)
        firebaseBackupService = FirebaseBackupService(context)
        val localBackupService = LocalBackupService(context)
        localBackupService.getInternalBackupDir().listFiles()?.forEach { it.delete() }

        val rateProvider = RoomRateProvider(database)
        receiptRepository = ReceiptRepositoryImpl(context, database)
        val testAdminVerifier = TestAdminCloudAuthVerifier()
        adminRepository = AdminRepositoryImpl(database, sessionPreferences, context, testAdminVerifier)
        ownerRepository = OwnerRepositoryImpl(database, sessionPreferences, testAdminVerifier)
        customerRepository = CustomerRepositoryImpl(database, context, sessionPreferences)
        customerAuthRepository = CustomerAuthRepositoryImpl(database, sessionPreferences, receiptRepository, context)
        collectionRepository = MilkCollectionRepositoryImpl(database, rateProvider, context)
        animalFeedRepository = AnimalFeedRepositoryImpl(database, sessionPreferences, receiptRepository, context)
        financeRepository = DairyFinanceRepositoryImpl(database, sessionPreferences, context)
        settingsRepository = SettingsRepositoryImpl(database, context)
        reportRepository = ReportRepositoryImpl(context, database, sessionPreferences, financeRepository)
        securityRepository = SecurityRepositoryImpl(database, sessionPreferences, backupPreferences, firebaseBackupService)
        backupRepository = BackupRepositoryImpl(
            context = context,
            database = database,
            backupPreferences = backupPreferences,
            localBackupService = localBackupService,
            googleDriveBackupService = GoogleDriveBackupService(context),
            firebaseBackupService = firebaseBackupService,
            connectivityMonitor = ConnectivityMonitor(context),
            sessionPreferences = sessionPreferences
        )

        runBlocking {
            sessionPreferences.clearSession(lockedByInactivity = false)
            val now = System.currentTimeMillis()
            database.appSettingsDao().upsertSettings(
                AppSettingsEntity(settingId = 1L, createdAt = now, updatedAt = now)
            )
        }
    }

    @After
    fun teardown() {
        runBlocking { sessionPreferences.clearSession(lockedByInactivity = false) }
        database.close()
        File(context.filesDir, "reports").deleteRecursively()
        File(context.filesDir, "receipts").deleteRecursively()
        File(context.filesDir, "backups").deleteRecursively()
        Dispatchers.resetMain()
    }

    private fun sampleOwnerRequest(
        name: String,
        mobile: String,
        dairyName: String,
        password: String = "OwnerPass1"
    ) = OwnerRegistrationRequest(
        ownerName = name,
        mobileNumber = mobile,
        alternateMobile = null,
        email = null,
        fullAddress = "Plot 12, Market Yard",
        village = "Baramati",
        taluka = "Baramati",
        district = "Pune",
        state = "Maharashtra",
        dairyName = dairyName,
        dairyCode = null,
        dairyContactNumber = mobile,
        password = password,
        initialStatus = AccountStatus.ACTIVE,
        planType = SubscriptionPlanType.YEARLY,
        validFrom = "2026-01-01",
        validTill = "2026-12-31",
        paymentStatus = SubscriptionPaymentStatus.PAID
    )

    private fun sampleCustomerRequest(
        name: String,
        mobile: String,
        password: String = "CustPass1"
    ) = CustomerRegistrationRequest(
        customerName = name,
        mobileNumber = mobile,
        fullAddress = "Near Mandir, Baramati",
        village = "Baramati",
        milkType = MilkType.BOTH,
        password = password,
        status = CustomerStatus.ACTIVE,
        accountStartDate = "2026-01-01",
        remarks = null
    )

    private suspend fun setupTwoDairies(): Pair<Long, Long> {
        TestAdminSeeder.seedAndLoginGlobalAdmin(database, sessionPreferences, "Admin", "8623010275", null, "AdminSecret1")
        val o1 = (adminRepository.registerOwner(
            sampleOwnerRequest("Owner One", "9811111111", "Omkar Dairy One")
        ) as DomainResult.Success).data
        val o2 = (adminRepository.registerOwner(
            sampleOwnerRequest("Owner Two", "9822222222", "Sahyadri Dairy Two")
        ) as DomainResult.Success).data
        adminRepository.logoutAdmin()
        return o1.dairyProfile!!.dairyId to o2.dairyProfile!!.dairyId
    }

    @Test
    fun `01_keystore crypto manager fails closed on plain base64 and tampered ciphertexts`() {
        val secret = "OWNER:1:1:1:session-123:1700000000000"
        val encrypted = cryptoManager.encrypt(secret)
        assertTrue(encrypted.startsWith("SWGCM:") || encrypted.startsWith("KS:"))
        assertEquals(secret, cryptoManager.decrypt(encrypted))

        // Unencrypted Base64 or B64: prefix must always fail closed (null)
        val rawB64 = Base64.encodeToString(secret.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        assertNull(cryptoManager.decrypt(rawB64))
        assertNull(cryptoManager.decrypt("B64:$rawB64"))
        assertNull(cryptoManager.decrypt("${encrypted}corrupt"))
    }

    @Test
    fun `02_auth rate limiting 5 attempts triggers 15 min exponential lockout and otp throttling`() = runBlocking<Unit> {
        val (dairyId, _) = setupTwoDairies()
        assertTrue(ownerRepository.login("9811111111", "OwnerPass1") is DomainResult.Success)
        customerAuthRepository.registerCustomerWithLogin(sampleCustomerRequest("Ramesh Shinde", "9711111111"))
        ownerRepository.logout()

        // Owner failed attempts -> lockout at 5th attempt
        repeat(SecurityCoordinator.MAX_FAILED_LOGIN_ATTEMPTS - 1) {
            val res = ownerRepository.login("9811111111", "WrongPass9")
            assertEquals(AuthError.INVALID_CREDENTIALS, (res as DomainResult.Failure).error)
        }
        val lockedRes = ownerRepository.login("9811111111", "WrongPass9")
        assertEquals(AuthError.ACCOUNT_LOCKED, (lockedRes as DomainResult.Failure).error)

        // Even correct password is blocked while locked
        val blockedEvenValid = ownerRepository.login("9811111111", "OwnerPass1")
        assertEquals(AuthError.ACCOUNT_LOCKED, (blockedEvenValid as DomainResult.Failure).error)

        // Exponential escalation level increases on coordinator lockouts (15m -> 30m -> 60m)
        val t0 = 2_000_000_000_000L
        var lastOutcome: SecurityCoordinator.FailureRateOutcome? = null
        repeat(5) {
            lastOutcome = SecurityCoordinator.recordFailedLoginAttempt(
                database = database,
                role = SessionRole.OWNER,
                identifier = "escalation_test",
                dairyId = dairyId,
                actorLabel = "EscalationTest",
                nowMillis = t0
            )
        }
        assertTrue(lastOutcome!!.shouldLock)
        assertEquals(1, lastOutcome!!.escalationLevel)
        assertEquals(t0 + 15 * 60_000L, lastOutcome!!.lockedUntilMillis)

        // After level 1 expires, next lockout escalates to 30m (level 2)
        val tAfterLock1 = lastOutcome!!.lockedUntilMillis!! + 1_000L
        repeat(5) {
            lastOutcome = SecurityCoordinator.recordFailedLoginAttempt(
                database = database,
                role = SessionRole.OWNER,
                identifier = "escalation_test",
                dairyId = dairyId,
                actorLabel = "EscalationTest",
                nowMillis = tAfterLock1
            )
        }
        assertTrue(lastOutcome!!.shouldLock)
        assertEquals(2, lastOutcome!!.escalationLevel)
        assertEquals(tAfterLock1 + 30 * 60_000L, lastOutcome!!.lockedUntilMillis)

        // Customer OTP throttling allows initial + 3 resends (4 total), then rejects 5th
        repeat(4) {
            val otpRes = customerAuthRepository.requestCustomerOtp("9711111111")
            assertTrue("Expected OTP dispatch #${it + 1} to succeed", otpRes is DomainResult.Success)
        }
        val throttled = customerAuthRepository.requestCustomerOtp("9711111111")
        assertEquals(AuthError.OTP_RESEND_LIMIT_EXCEEDED, (throttled as DomainResult.Failure).error)
    }

    @Test
    fun `03_session expiration revocation and suspicious device detection`() = runBlocking<Unit> {
        val (dairy1Id, dairy2Id) = setupTwoDairies()
        assertTrue(ownerRepository.login("9811111111", "OwnerPass1") is DomainResult.Success)
        val owner1SessionId = sessionPreferences.getSessionState().sessionId!!
        val owner1 = database.ownerDao().getOwnerByMobile("9811111111")!!

        // Register a second session from an unrecognized device -> flags SUSPICIOUS_LOGIN_DETECTED
        val secondSession = database.phase15SecurityDao().let {
            SecurityCoordinator.registerLoginSession(
                database = database,
                sessionPreferences = sessionPreferences,
                role = SessionRole.OWNER,
                actorId = owner1.ownerId,
                ownerId = owner1.ownerId,
                dairyId = dairy1Id,
                actorLabel = owner1.ownerName,
                sessionVersion = owner1.sessionVersion,
                deviceIdOverride = "DEV-NEW-UNSEEN-99",
                deviceNameOverride = "Unknown Emulator X"
            )
        }
        assertTrue(secondSession.suspiciousFlag)
        assertTrue(secondSession.suspiciousReason.orEmpty().contains("New unrecognized device"))

        // Dashboard shows active sessions, registered devices, and suspicious event
        val dashboard = securityRepository.observeSecurityDashboard(50).first()
        assertEquals(SessionRole.OWNER, dashboard.viewerRole)
        assertEquals(dairy1Id, dashboard.scopedDairyId)
        assertTrue(dashboard.stats.activeSessionCount >= 2)
        assertTrue(dashboard.stats.suspiciousAlertsCount >= 1)
        assertTrue(dashboard.securityEvents.any { it.actionType == AuditActionType.SUSPICIOUS_LOGIN_DETECTED.name })

        // Cross-tenant protection: Owner 2 cannot revoke Owner 1's session
        ownerRepository.logout()
        assertTrue(ownerRepository.login("9822222222", "OwnerPass1") is DomainResult.Success)
        val crossRevoke = securityRepository.revokeSession(secondSession.sessionId)
        assertEquals(SecurityError.UNAUTHORIZED, (crossRevoke as SecurityResult.Failure).error)

        // Owner 1 revokes all other sessions -> bumps sessionVersion and revokes secondSession
        ownerRepository.logout()
        assertTrue(ownerRepository.login("9811111111", "OwnerPass1") is DomainResult.Success)
        val newCurrentSid = sessionPreferences.getSessionState().sessionId!!
        val revokeOthers = securityRepository.revokeAllOtherSessions()
        assertTrue(revokeOthers is SecurityResult.Success)
        assertTrue(database.phase15SecurityDao().getSessionById(secondSession.sessionId)!!.isRevoked)

        // Expired session (>7 days) is rejected on evaluateStartupRoute
        val curEntity = database.phase15SecurityDao().getSessionById(newCurrentSid)!!
        database.phase15SecurityDao().upsertSession(
            curEntity.copy(expiresAtMillis = System.currentTimeMillis() - 10_000L)
        )
        assertTrue(ownerRepository.evaluateStartupRoute() is AuthSessionDecision.NeedsLogin)
        assertNotEquals(dairy2Id, dairy1Id)
    }

    @Test
    fun `04_three role access guard blocks customers from security and analytics`() = runBlocking<Unit> {
        setupTwoDairies()
        assertTrue(ownerRepository.login("9811111111", "OwnerPass1") is DomainResult.Success)
        customerAuthRepository.registerCustomerWithLogin(sampleCustomerRequest("Kiran Deshmukh", "9722222222"))
        ownerRepository.logout()

        assertTrue(customerAuthRepository.loginCustomer("9722222222", "CustPass1") is DomainResult.Success)

        val analyticsBlocked = reportRepository.observeAnalyticsDashboard(
            ReportDateFilterState(
                preset = ReportDatePreset.THIS_MONTH,
                startDate = "2026-12-01",
                endDate = "2026-12-31",
                selectedMonth = 12,
                selectedYear = 2026
            )
        ).first()
        assertFalse(analyticsBlocked.isAuthorized)

        val roleCheck = securityRepository.assertRoleAuthorized(
            allowedRoles = setOf(SessionRole.ADMIN, SessionRole.OWNER),
            featureName = "TEST_SECURITY_GATE"
        )
        assertFalse(roleCheck)

        val audits = database.auditHistoryDao().observeAllAudits(50).first()
        assertTrue(audits.any { it.actionType == AuditActionType.UNAUTHORIZED_ACCESS_BLOCKED.name })
    }

    @Test
    fun `05_backup v2 encryption rejects wrong passphrase and AAD tampering and records restore history`() = runBlocking<Unit> {
        setupTwoDairies()
        assertTrue(ownerRepository.login("9811111111", "OwnerPass1") is DomainResult.Success)
        customerAuthRepository.registerCustomerWithLogin(sampleCustomerRequest("Backup Customer", "9733333333"))

        assertTrue(backupRepository.saveRecoveryPassphrase("OmkarSafe#2026", "Dairy Pin") is BackupResult.Success)
        val localRes = backupRepository.createLocalBackup(BackupType.MANUAL, null)
        assertTrue(localRes is BackupResult.Success)
        val record = (localRes as BackupResult.Success).data
        val rawBytes = (backupRepository.readLocalBackupBytes(record.localUriOrPath!!) as BackupResult.Success).data

        // 1. Wrong passphrase rejected
        val wrongPass = backupRepository.restoreFromBackupBytes(
            rawBytes = rawBytes,
            sourceLocation = BackupLocation.LOCAL,
            sourceFileName = record.fileName,
            passphrase = "WrongPassword#999",
            allowDuplicateRestore = true
        )
        assertTrue(wrongPass is BackupResult.Error)
        assertEquals(BackupError.WRONG_PASSPHRASE, (wrongPass as BackupResult.Error).error)

        // 2. Envelope header AAD tampering (modifying recordCountSummary or backupId) must fail GCM tag verification
        val tamperedJson = JSONObject(String(rawBytes, Charsets.UTF_8)).apply {
            put("backupId", "${record.backupId}_TAMPERED")
        }
        val tamperedRes = backupRepository.restoreFromBackupBytes(
            rawBytes = tamperedJson.toString().toByteArray(Charsets.UTF_8),
            sourceLocation = BackupLocation.LOCAL,
            sourceFileName = "tampered.omkarbak",
            passphrase = "OmkarSafe#2026",
            allowDuplicateRestore = true
        )
        assertTrue(tamperedRes is BackupResult.Error)

        // 3. Valid restore succeeds, creates pre-restore safety backup, and logs RestoreHistory
        val okRestore = backupRepository.restoreFromBackupBytes(
            rawBytes = rawBytes,
            sourceLocation = BackupLocation.LOCAL,
            sourceFileName = record.fileName,
            passphrase = "OmkarSafe#2026",
            allowDuplicateRestore = true
        )
        assertTrue("Expected restore success, got $okRestore", okRestore is BackupResult.Success)
        val history = backupRepository.observeRestoreHistory().first()
        assertTrue(history.any { it.status == RestoreOutcomeStatus.FAILED || it.status == RestoreOutcomeStatus.REJECTED_TAMPERED })
        assertTrue(history.any { it.status == RestoreOutcomeStatus.SUCCESS })
        val backupRecords = backupRepository.observeBackupHistory().first()
        assertTrue(backupRecords.any { it.backupType == BackupType.PRE_RESTORE_SAFETY })
    }

    @Test
    fun `06_advanced reports analytics salary expenses and csv formula escaping`() = runBlocking<Unit> {
        val (dairy1Id, dairy2Id) = setupTwoDairies()

        // Dairy 1 data
        assertTrue(ownerRepository.login("9811111111", "OwnerPass1") is DomainResult.Success)
        val c1 = (customerAuthRepository.registerCustomerWithLogin(
            sampleCustomerRequest("=SUM(1,2) Patil", "9744444444")
        ) as DomainResult.Success).data.customer

        collectionRepository.saveCollection(
            customerId = c1.customerId,
            collectionDate = "2026-12-05",
            session = CollectionSession.MORNING,
            milkType = MilkType.COW,
            liters = 15.0,
            fat = 4.2,
            snf = 8.6
        )
        collectionRepository.saveCollection(
            customerId = c1.customerId,
            collectionDate = "2026-12-06",
            session = CollectionSession.EVENING,
            milkType = MilkType.BUFFALO,
            liters = 10.0,
            fat = 6.8,
            snf = 9.1
        )
        collectionRepository.saveCollection(
            customerId = c1.customerId,
            collectionDate = "2026-11-10",
            session = CollectionSession.MORNING,
            milkType = MilkType.COW,
            liters = 12.0,
            fat = 4.0,
            snf = 8.4
        )

        val feedProd = (animalFeedRepository.saveProduct(
            productName = "Sugras Gold",
            category = FeedCategory.CATTLE_FEED,
            unit = FeedUnit.BAGS,
            purchasePrice = BigDecimal("1100.00"),
            sellingPrice = BigDecimal("1250.00"),
            openingStock = 5.0,
            lowStockThreshold = 3.0
        ) as FeedResult.Success).data

        // Sell 3 bags -> remaining stock 2.0 <= threshold 3.0 -> low stock alert!
        val orderRes = animalFeedRepository.createSaleOrder(
            customerId = c1.customerId,
            saleDate = "2026-12-06",
            items = listOf(FeedSaleLineInput(feedProd.productId, 3.0, BigDecimal("1250.00"))),
            settlementMode = FeedSettlementMode.CREDIT_DUE,
            paidAtSaleAmount = BigDecimal("1000.00"),
            remarks = "Feed order"
        )
        assertTrue(orderRes is FeedResult.Success<*>)

        // Real salary expense via ExpenseCategory.SALARY
        val salRes = financeRepository.createExpense(
            ExpenseCreateUpdateInput(
                expenseTitle = "Staff Salary Dec",
                category = ExpenseCategory.SALARY,
                amount = BigDecimal("6000.00"),
                expenseDate = "2026-12-06",
                paymentMode = PaymentMode.BANK_TRANSFER,
                paymentStatus = ExpensePaymentStatus.PAID,
                paidTo = "Dairy Assistant"
            )
        )
        assertTrue(salRes is FinanceResult.Success)

        // Dairy 2 data to verify tenant isolation vs Admin cross-dairy visibility
        ownerRepository.logout()
        assertTrue(ownerRepository.login("9822222222", "OwnerPass1") is DomainResult.Success)
        val c2 = (customerAuthRepository.registerCustomerWithLogin(
            sampleCustomerRequest("Sahyadri Member", "9755555555")
        ) as DomainResult.Success).data.customer
        collectionRepository.saveCollection(
            customerId = c2.customerId,
            collectionDate = "2026-12-05",
            session = CollectionSession.MORNING,
            milkType = MilkType.COW,
            liters = 20.0,
            fat = 4.5,
            snf = 8.7
        )
        ownerRepository.logout()

        // Re-login as Owner 1: must see ONLY Dairy 1
        assertTrue(ownerRepository.login("9811111111", "OwnerPass1") is DomainResult.Success)
        val filter = ReportDateFilterState(
            preset = ReportDatePreset.CUSTOM,
            startDate = "2026-12-01",
            endDate = "2026-12-31",
            selectedMonth = 12,
            selectedYear = 2026
        )

        val fatSnf = reportRepository.observeFatSnfAnalysisReport("2026-12-01", "2026-12-31").first()
        assertEquals(2, fatSnf.totalRecords)
        assertEquals(25.0, fatSnf.totalLiters, 0.01)

        val feedStock = reportRepository.observeFeedSalesStockReport("2026-12-01", "2026-12-31").first()
        assertEquals(1, feedStock.lowStockProductsCount)
        assertEquals(BigDecimal("3750.00"), feedStock.totalSalesAmountInRange)

        val feedLedger = reportRepository.observeFeedCustomerLedgerReport("2026-12-01", "2026-12-31").first()
        assertEquals(1, feedLedger.totalCustomersWithFeed)
        assertEquals(BigDecimal("1000.00"), feedLedger.totalDirectPaid)

        val ownerPerf = reportRepository.observeDairyPerformanceReport("2026-12-01", "2026-12-31").first()
        assertFalse(ownerPerf.isCrossDairyAdmin)
        assertEquals(1, ownerPerf.totalDairies)
        assertEquals(dairy1Id, ownerPerf.rows.first().dairyId)

        val periodComp = reportRepository.observePeriodComparisonReport(12, 2026).first()
        assertEquals(25.0, periodComp.currentMonth.totalLiters, 0.01)
        assertEquals(12.0, periodComp.previousMonth.totalLiters, 0.01)
        assertTrue(periodComp.momLitersDeltaPct > 100.0)

        val analytics = reportRepository.observeAnalyticsDashboard(filter).first()
        assertTrue(analytics.isAuthorized)
        assertEquals(BigDecimal("6000.00"), analytics.salaryExpenses)
        assertEquals(1, analytics.lowStockFeedCount)

        // CSV Export includes UTF-8 BOM and formula-injection escaping (`'=SUM(1,2) Patil`)
        val csvRes = reportRepository.generateCsvReport(
            category = ReportCategory.FAT_SNF_ANALYSIS,
            filter = filter,
            dailyStart = "2026-12-01",
            dailyEnd = "2026-12-31",
            language = AppLanguage.MARATHI
        )
        assertTrue(csvRes is com.omkar.dairy.domain.model.ReportCsvResult.Success)
        val csvFile = (csvRes as com.omkar.dairy.domain.model.ReportCsvResult.Success).csv.file
        val rawCsvText = csvFile.readText(Charsets.UTF_8)
        assertTrue(rawCsvText.startsWith("\uFEFF"))
        assertTrue(rawCsvText.contains("'=SUM(1,2) Patil"))

        // Phase 15 PDF exports produce valid PDFs
        listOf(
            ReportCategory.FAT_SNF_ANALYSIS,
            ReportCategory.ANIMAL_FEED_SALES_STOCK,
            ReportCategory.ANIMAL_FEED_CUSTOMER_LEDGER,
            ReportCategory.DAIRY_PERFORMANCE,
            ReportCategory.MONTHLY_YEARLY_COMPARISON
        ).forEach { cat ->
            val pdfRes = reportRepository.generateCategoryReportPdf(
                category = cat,
                filter = filter,
                dailyStart = "2026-12-01",
                dailyEnd = "2026-12-31",
                language = AppLanguage.MARATHI
            )
            assertTrue("Expected valid PDF for $cat, got $pdfRes", pdfRes is ReportPdfResult.Success)
            val f = (pdfRes as ReportPdfResult.Success).pdf.file
            assertTrue(f.exists() && f.length() > 100L)
        }

        // Admin cross-dairy analytics sees BOTH dairies
        ownerRepository.logout()
        assertTrue(adminRepository.loginAdmin("8623010275", "AdminSecret1") is DomainResult.Success)
        val adminPerf = reportRepository.observeDairyPerformanceReport("2026-12-01", "2026-12-31").first()
        assertTrue(adminPerf.isCrossDairyAdmin)
        assertEquals(2, adminPerf.totalDairies)
        assertTrue(adminPerf.rows.any { it.dairyId == dairy2Id })
    }

    @Test
    fun `07_compose ui renders analytics screen for owner`() {
        runBlocking {
            setupTwoDairies()
            assertTrue(ownerRepository.login("9811111111", "OwnerPass1") is DomainResult.Success)
        }

        val analyticsVm = AnalyticsViewModel(reportRepository, settingsRepository, securityRepository)
        composeRule.setContent {
            OmkarDairyTheme(themeMode = ThemeMode.LIGHT, language = AppLanguage.ENGLISH) {
                ProvideAppLocale(language = AppLanguage.ENGLISH) {
                    AnalyticsDashboardScreen(
                        viewModel = analyticsVm,
                        onBack = {},
                        onOpenCategoryPdf = { _, _ -> }
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("analytics_dashboard_screen").assertIsDisplayed()
    }

    @Test
    fun `08_compose ui renders unauthorized panel on security dashboard for customer and fat snf screen for owner`() {
        runBlocking {
            setupTwoDairies()
            assertTrue(ownerRepository.login("9811111111", "OwnerPass1") is DomainResult.Success)
            customerAuthRepository.registerCustomerWithLogin(sampleCustomerRequest("UI Farmer", "9766666666"))
            ownerRepository.logout()
            assertTrue(customerAuthRepository.loginCustomer("9766666666", "CustPass1") is DomainResult.Success)
        }

        val securityVm = SecurityDashboardViewModel(securityRepository, sessionPreferences)
        composeRule.setContent {
            OmkarDairyTheme(themeMode = ThemeMode.LIGHT, language = AppLanguage.MARATHI) {
                ProvideAppLocale(language = AppLanguage.MARATHI) {
                    SecurityDashboardScreen(
                        viewModel = securityVm,
                        languageCode = "mr",
                        onBack = {},
                        onLoggedOutCurrentDevice = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("security_unauthorized_panel").assertIsDisplayed()
        assertEquals("Operation failed", SecurityInputValidator.scrubSensitiveError(null))
        val scrubbed = SecurityInputValidator.scrubSensitiveError("Bearer abc.def.ghi phone 9876543210 email a@b.com")
        assertFalse(scrubbed.contains("9876543210"))
        assertFalse(scrubbed.contains("a@b.com"))
    }
}

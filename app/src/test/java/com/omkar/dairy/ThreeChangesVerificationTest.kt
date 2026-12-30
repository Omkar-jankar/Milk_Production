package com.omkar.dairy

import android.content.Context
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.omkar.dairy.data.admin.AdminCloudIdentity
import com.omkar.dairy.data.admin.AdminCredentialLoginResult
import com.omkar.dairy.data.local.KeystoreCryptoManager
import com.omkar.dairy.data.local.OmkarDairyDatabase
import com.omkar.dairy.data.local.SessionPreferences
import com.omkar.dairy.data.rate.RoomRateProvider
import com.omkar.dairy.data.repository.AdminRepositoryImpl
import com.omkar.dairy.data.repository.CustomerAuthRepositoryImpl
import com.omkar.dairy.data.repository.CustomerRepositoryImpl
import com.omkar.dairy.data.repository.DairyProfileRepositoryImpl
import com.omkar.dairy.data.repository.DashboardRepositoryImpl
import com.omkar.dairy.data.repository.MilkCollectionRepositoryImpl
import com.omkar.dairy.data.repository.OwnerRepositoryImpl
import com.omkar.dairy.data.repository.RateRepositoryImpl
import com.omkar.dairy.data.repository.ReceiptRepositoryImpl
import com.omkar.dairy.data.repository.SettingsRepositoryImpl
import com.omkar.dairy.domain.model.AccountStatus
import com.omkar.dairy.domain.model.AppLanguage
import com.omkar.dairy.domain.model.CollectionError
import com.omkar.dairy.domain.model.CollectionResult
import com.omkar.dairy.domain.model.CollectionSession
import com.omkar.dairy.domain.model.CustomerRegistrationRequest
import com.omkar.dairy.domain.model.CustomerStatus
import com.omkar.dairy.domain.model.DomainResult
import com.omkar.dairy.domain.model.MilkType
import com.omkar.dairy.domain.model.OwnerRegistrationRequest
import com.omkar.dairy.domain.model.RateResult
import com.omkar.dairy.domain.model.SubscriptionPaymentStatus
import com.omkar.dairy.domain.model.SubscriptionPlanType
import com.omkar.dairy.domain.model.ThemeMode
import com.omkar.dairy.domain.model.UnifiedLoginOutcome
import com.omkar.dairy.presentation.admin.AdminLoginScreen
import com.omkar.dairy.presentation.admin.AdminViewModel
import com.omkar.dairy.presentation.auth.AuthViewModel
import com.omkar.dairy.presentation.auth.OwnerLoginScreen
import com.omkar.dairy.presentation.collection.MilkCollectionFormScreen
import com.omkar.dairy.presentation.collection.MilkCollectionViewModel
import com.omkar.dairy.presentation.components.ProvideAppLocale
import com.omkar.dairy.presentation.dashboard.DashboardScreen
import com.omkar.dairy.presentation.dashboard.DashboardViewModel
import com.omkar.dairy.presentation.theme.OmkarDairyTheme
import com.omkar.dairy.utils.ConnectivityMonitor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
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
@Config(sdk = [36])
class ThreeChangesVerificationTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var context: Context
    private lateinit var database: OmkarDairyDatabase
    private lateinit var sessionPreferences: SessionPreferences
    private lateinit var adminRepository: AdminRepositoryImpl
    private lateinit var ownerRepository: OwnerRepositoryImpl
    private lateinit var dairyProfileRepository: DairyProfileRepositoryImpl
    private lateinit var customerRepository: CustomerRepositoryImpl
    private lateinit var customerAuthRepository: CustomerAuthRepositoryImpl
    private lateinit var rateRepository: RateRepositoryImpl
    private lateinit var collectionRepository: MilkCollectionRepositoryImpl
    private lateinit var settingsRepository: SettingsRepositoryImpl
    private lateinit var dashboardRepository: DashboardRepositoryImpl
    private lateinit var receiptRepository: ReceiptRepositoryImpl

    private val trackedViewModels = mutableListOf<androidx.lifecycle.ViewModel>()

    private val exactMarathiAlert = "या नोंदीसाठी दर उपलब्ध नाही. कृपया नोंद तपासा किंवा दरपत्रक बदला."

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, OmkarDairyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        sessionPreferences = SessionPreferences(context, KeystoreCryptoManager())
        val rateProvider = RoomRateProvider(database)
        receiptRepository = ReceiptRepositoryImpl(context, database, sessionPreferences = sessionPreferences)
        val testAdminVerifier = TestAdminCloudAuthVerifier().apply {
            loginCredentialsHandler = { userId, password ->
                if (userId.equals("ADM-001", ignoreCase = true) && password == "AdminSecret1") {
                    AdminCredentialLoginResult.Verified(
                        AdminCloudIdentity(
                            uid = "test_global_admin_uid",
                            email = "admin@example.com",
                            adminName = "Admin",
                            mobileNumber = "8623010275",
                            adminCode = "ADM-001"
                        )
                    )
                } else {
                    AdminCredentialLoginResult.InvalidCredentials
                }
            }
        }
        adminRepository = AdminRepositoryImpl(database, sessionPreferences, context, testAdminVerifier)
        ownerRepository = OwnerRepositoryImpl(database, sessionPreferences, testAdminVerifier)
        dairyProfileRepository = DairyProfileRepositoryImpl(context, database, sessionPreferences)
        customerRepository = CustomerRepositoryImpl(database, context, sessionPreferences)
        customerAuthRepository = CustomerAuthRepositoryImpl(database, sessionPreferences, receiptRepository, context)
        rateRepository = RateRepositoryImpl(database, rateProvider, context, sessionPreferences)
        collectionRepository = MilkCollectionRepositoryImpl(
            database = database,
            rateProvider = rateProvider,
            context = context,
            receiptRepositoryProvider = { receiptRepository },
            sessionPreferences = sessionPreferences
        )
        settingsRepository = SettingsRepositoryImpl(database, context)
        dashboardRepository = DashboardRepositoryImpl(database)
    }

    @After
    fun teardown() {
        trackedViewModels.forEach { it.viewModelScope.cancel() }
        trackedViewModels.clear()
        database.close()
        File(context.filesDir, "receipts").deleteRecursively()
        File(context.filesDir, "reports").deleteRecursively()
        Dispatchers.resetMain()
    }

    private suspend fun setupAdminAndOwner(): Pair<String, String> {
        TestAdminSeeder.seedAndLoginGlobalAdmin(database, sessionPreferences, "Admin", "8623010275", null, "AdminSecret1")
        val owner = (adminRepository.registerOwner(
            OwnerRegistrationRequest(
                ownerName = "Arvind Owner",
                mobileNumber = "9811111111",
                alternateMobile = null,
                email = null,
                fullAddress = "Market Yard",
                village = "Baramati",
                taluka = "Baramati",
                district = "Pune",
                state = "Maharashtra",
                dairyName = "DairySphere Test",
                dairyCode = null,
                dairyContactNumber = "9811111111",
                password = "OwnerPass1",
                initialStatus = AccountStatus.ACTIVE,
                planType = SubscriptionPlanType.YEARLY,
                validFrom = "2024-01-01",
                validTill = "2027-12-31",
                paymentStatus = SubscriptionPaymentStatus.PAID
            )
        ) as DomainResult.Success).data
        adminRepository.logoutAdmin()
        assertTrue(ownerRepository.loginUnified(owner.owner.ownerCode, "OwnerPass1") is DomainResult.Success)
        val cust = (customerAuthRepository.registerCustomerWithLogin(
            CustomerRegistrationRequest(
                customerName = "Ramesh Patil",
                mobileNumber = "9711111111",
                fullAddress = "Baramati Road",
                village = "Baramati",
                milkType = MilkType.BOTH,
                password = "CustPass1",
                status = CustomerStatus.ACTIVE,
                accountStartDate = "2024-01-01",
                remarks = null
            )
        ) as DomainResult.Success).data.customer
        return owner.owner.ownerCode to cust.customerCode
    }

    private suspend fun createActiveChart(
        name: String,
        milkType: MilkType,
        effectiveFrom: String,
        effectiveTo: String? = null,
        fat: BigDecimal,
        snf: BigDecimal,
        rate: BigDecimal
    ): Long {
        val chart = (rateRepository.createRateChart(
            chartName = name,
            milkType = milkType,
            effectiveFrom = effectiveFrom,
            effectiveTo = effectiveTo,
            remarks = "Test chart"
        ) as RateResult.Success).data
        assertTrue(rateRepository.upsertMatrixCell(chart.rateChartId, fat, snf, rate) is RateResult.Success)
        assertTrue(rateRepository.activateRateChart(chart.rateChartId) is RateResult.Success)
        return chart.rateChartId
    }

    private fun countCollections(): Int = runBlocking {
        database.milkCollectionDao().observeAllCollections().first().size
    }

    private fun countLedger(): Int = runBlocking {
        database.customerLedgerDao().observeTransactionsForCustomer(1L).first().size
    }

    private suspend fun firstCustomerId(): Long =
        database.customerDao().observeFilteredCustomers("", "ALL", "ALL", "RECENT_FIRST", 10).first().first().customerId

    private fun countAudit(): Int = runBlocking {
        database.auditHistoryDao().observeAllAudits().first().size
    }

    private fun countSyncQueue(): Int = runBlocking {
        database.syncQueueDao().observePendingCount().first()
    }

    // 1. Main Dashboard section appears before Financial Summary and P&L
    @Test
    fun `change 1 - main dashboard module section appears above financial summary card`() {
        runBlocking { setupAdminAndOwner() }
        val dashboardVm = DashboardViewModel(
            dairyProfileRepository = dairyProfileRepository,
            dashboardRepository = dashboardRepository,
            settingsRepository = settingsRepository,
            connectivityMonitor = ConnectivityMonitor(context)
        ).also { trackedViewModels.add(it) }

        composeRule.setContent {
            OmkarDairyTheme(themeMode = ThemeMode.LIGHT, language = AppLanguage.MARATHI) {
                ProvideAppLocale(language = AppLanguage.MARATHI) {
                    DashboardScreen(
                        viewModel = dashboardVm,
                        onOpenSettings = {},
                        onEditDairyProfile = {},
                        onOpenProducers = {},
                        onOpenCollection = {}
                    )
                }
            }
        }
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("dashboard_screen").fetchSemanticsNodes().isNotEmpty()
        }
        // Scroll to Main Dashboard module section first (LazyColumn composes items lazily)
        composeRule.onNodeWithTag("dashboard_screen").performScrollToNode(hasTestTag("module_collection"))
        composeRule.waitForIdle()
        val moduleColTop = composeRule.onNodeWithTag("module_collection").fetchSemanticsNode().boundsInRoot.top

        // Finance summary card must either be off-screen below module_collection or strictly below it
        val finAfterCol = composeRule.onAllNodesWithTag("dashboard_finance_summary_card").fetchSemanticsNodes()
        if (finAfterCol.isNotEmpty()) {
            assertTrue(
                "Expected module_collection top ($moduleColTop) < finance card top (${finAfterCol.first().boundsInRoot.top})",
                moduleColTop < finAfterCol.first().boundsInRoot.top
            )
        }

        // Scroll to the last module row (module_reports) and verify finance card is strictly below it
        composeRule.onNodeWithTag("dashboard_screen").performScrollToNode(hasTestTag("module_reports"))
        composeRule.waitForIdle()
        val reportsBottom = composeRule.onNodeWithTag("module_reports").fetchSemanticsNode().boundsInRoot.bottom
        val finAfterReports = composeRule.onAllNodesWithTag("dashboard_finance_summary_card").fetchSemanticsNodes()
        if (finAfterReports.isNotEmpty()) {
            assertTrue(
                "Expected module_reports bottom ($reportsBottom) <= finance card top (${finAfterReports.first().boundsInRoot.top})",
                reportsBottom <= finAfterReports.first().boundsInRoot.top + 1f
            )
        }

        // Confirm finance summary card is reachable by scrolling down and is displayed
        composeRule.onNodeWithTag("dashboard_screen").performScrollToNode(hasTestTag("dashboard_finance_summary_card"))
        composeRule.onNodeWithTag("dashboard_finance_summary_card").assertIsDisplayed()
        val finTop = composeRule.onNodeWithTag("dashboard_finance_summary_card").fetchSemanticsNode().boundsInRoot.top
        val modNodesAfterFin = composeRule.onAllNodesWithTag("module_reports").fetchSemanticsNodes()
        if (modNodesAfterFin.isNotEmpty()) {
            assertTrue(
                "Expected module_reports bottom (${modNodesAfterFin.first().boundsInRoot.bottom}) <= finance card top ($finTop)",
                modNodesAfterFin.first().boundsInRoot.bottom <= finTop + 1f
            )
        }
    }

    // 2. Valid milk rate allows collection save
    @Test
    fun `change 2 - valid milk rate allows collection save`() = runBlocking {
        setupAdminAndOwner()
        val customerId = firstCustomerId()
        createActiveChart(
            name = "Cow Active",
            milkType = MilkType.COW,
            effectiveFrom = "2026-01-01",
            fat = BigDecimal("4.0"),
            snf = BigDecimal("8.5"),
            rate = BigDecimal("38.50")
        )

        val result = collectionRepository.saveCollection(
            customerId = customerId,
            collectionDate = "2026-06-15",
            session = CollectionSession.MORNING,
            milkType = MilkType.COW,
            liters = 10.0,
            fat = 4.0,
            snf = 8.5
        )
        assertTrue(result is CollectionResult.Success)
        val saved = (result as CollectionResult.Success).data
        assertEquals(BigDecimal("38.50"), saved.ratePerLiter)
        assertEquals(BigDecimal("385.00"), saved.totalAmount)
    }

    // 3. Missing rate blocks save in UI with exact Marathi alert & no DB/ledger/audit/sync writes
    @Test
    fun `change 2 - missing rate blocks save in UI with exact Marathi alert and zero writes`() {
        val customerCode: String
        runBlocking {
            val pair = setupAdminAndOwner()
            customerCode = pair.second
        }
        val collectionVm = MilkCollectionViewModel(
            collectionRepository = collectionRepository,
            customerRepository = customerRepository,
            settingsRepository = settingsRepository
        ).also { trackedViewModels.add(it) }
        collectionVm.prepareAddForm(initialDateIso = "2026-06-15", initialSession = CollectionSession.MORNING)

        val auditBefore = countAudit()
        val syncBefore = countSyncQueue()

        composeRule.setContent {
            OmkarDairyTheme(themeMode = ThemeMode.LIGHT, language = AppLanguage.MARATHI) {
                ProvideAppLocale(language = AppLanguage.MARATHI) {
                    MilkCollectionFormScreen(
                        viewModel = collectionVm,
                        collectionId = null,
                        initialDateIso = "2026-06-15",
                        initialSession = CollectionSession.MORNING,
                        onBack = {},
                        onSavedSuccess = {},
                        onOpenRateChart = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("collection_customer_selector").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("picker_customer_$customerCode").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("picker_customer_$customerCode").performClick()
        composeRule.onNodeWithTag("collection_liters_input").performScrollTo().performTextInput("5.0")
        composeRule.onNodeWithTag("collection_fat_input").performScrollTo().performTextInput("4.0")
        composeRule.onNodeWithTag("collection_snf_input").performScrollTo().performTextInput("8.5")
        composeRule.waitForIdle()

        // Inline Marathi alert displayed with NO misleading rate or total
        composeRule.onNodeWithTag("collection_rate_unavailable_alert").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText(exactMarathiAlert).assertIsDisplayed()

        // Clicking Save blocks saving and opens alert dialog with exact Marathi alert
        composeRule.onNodeWithTag("collection_save_button").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("collection_rate_chart_missing_dialog").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("collection_rate_chart_missing_dialog").assertIsDisplayed()

        assertEquals(0, countCollections())
        assertEquals(0, countLedger())
        assertEquals(auditBefore, countAudit())
        assertEquals(syncBefore, countSyncQueue())
    }

    // 4. Unsupported Fat/SNF combination blocks save
    @Test
    fun `change 2 - invalid fat snf combination blocks save when unsupported by rate chart`() = runBlocking {
        setupAdminAndOwner()
        val customerId = firstCustomerId()
        createActiveChart(
            name = "Cow Limited Matrix",
            milkType = MilkType.COW,
            effectiveFrom = "2026-01-01",
            fat = BigDecimal("4.0"),
            snf = BigDecimal("8.5"),
            rate = BigDecimal("40.00")
        )

        val res = collectionRepository.saveCollection(
            customerId = customerId,
            collectionDate = "2026-06-15",
            session = CollectionSession.MORNING,
            milkType = MilkType.COW,
            liters = 5.0,
            fat = 9.5, // Unsupported Fat
            snf = 9.9  // Unsupported SNF
        )
        assertEquals(CollectionResult.Failure(CollectionError.RATE_NOT_AVAILABLE), res)
        assertEquals(0, countCollections())
    }

    // 5. Valid low quantity is not rejected arbitrarily
    @Test
    fun `change 2 - valid low quantity is allowed when rate is available`() = runBlocking {
        setupAdminAndOwner()
        val customerId = firstCustomerId()
        createActiveChart(
            name = "Cow Low Qty",
            milkType = MilkType.COW,
            effectiveFrom = "2026-01-01",
            fat = BigDecimal("4.0"),
            snf = BigDecimal("8.5"),
            rate = BigDecimal("40.00")
        )

        val res = collectionRepository.saveCollection(
            customerId = customerId,
            collectionDate = "2026-06-15",
            session = CollectionSession.EVENING,
            milkType = MilkType.COW,
            liters = 0.1,
            fat = 4.0,
            snf = 8.5
        )
        assertTrue(res is CollectionResult.Success)
        val saved = (res as CollectionResult.Success).data
        assertEquals(BigDecimal("40.00"), saved.ratePerLiter)
        assertEquals(BigDecimal("4.00"), saved.totalAmount)
    }

    // 6. Cow and Buffalo rate validation work independently
    @Test
    fun `change 2 - cow and buffalo rate validation work independently`() = runBlocking {
        setupAdminAndOwner()
        val customerId = firstCustomerId()
        createActiveChart(
            name = "Cow Only",
            milkType = MilkType.COW,
            effectiveFrom = "2026-01-01",
            fat = BigDecimal("4.0"),
            snf = BigDecimal("8.5"),
            rate = BigDecimal("36.00")
        )

        val cowRes = collectionRepository.saveCollection(
            customerId = customerId,
            collectionDate = "2026-06-15",
            session = CollectionSession.MORNING,
            milkType = MilkType.COW,
            liters = 4.0,
            fat = 4.0,
            snf = 8.5
        )
        val buffRes = collectionRepository.saveCollection(
            customerId = customerId,
            collectionDate = "2026-06-15",
            session = CollectionSession.MORNING,
            milkType = MilkType.BUFFALO,
            liters = 4.0,
            fat = 6.5,
            snf = 9.0
        )

        assertTrue(cowRes is CollectionResult.Success)
        assertEquals(CollectionResult.Failure(CollectionError.RATE_NOT_AVAILABLE), buffRes)
        assertEquals(1, countCollections())
    }

    // 7. Historical rate chart and collection dates are respected
    @Test
    fun `change 2 - historical rate chart and collection dates are respected`() = runBlocking {
        setupAdminAndOwner()
        val customerId = firstCustomerId()
        createActiveChart(
            name = "Cow Jan 2025",
            milkType = MilkType.COW,
            effectiveFrom = "2025-01-01",
            effectiveTo = "2025-01-31",
            fat = BigDecimal("4.0"),
            snf = BigDecimal("8.5"),
            rate = BigDecimal("34.00")
        )
        createActiveChart(
            name = "Cow Feb 2025",
            milkType = MilkType.COW,
            effectiveFrom = "2025-02-01",
            effectiveTo = null,
            fat = BigDecimal("4.0"),
            snf = BigDecimal("8.5"),
            rate = BigDecimal("40.00")
        )

        // Before any chart effective date -> rejected
        val beforeRes = collectionRepository.saveCollection(
            customerId, "2024-12-31", CollectionSession.MORNING, MilkType.COW, 5.0, 4.0, 8.5
        )
        assertEquals(CollectionResult.Failure(CollectionError.RATE_NOT_AVAILABLE), beforeRes)

        // Jan 2025 uses historical ₹34.00 chart
        val janRes = collectionRepository.saveCollection(
            customerId, "2025-01-15", CollectionSession.MORNING, MilkType.COW, 5.0, 4.0, 8.5
        ) as CollectionResult.Success
        assertEquals(BigDecimal("34.00"), janRes.data.ratePerLiter)
        assertEquals(BigDecimal("170.00"), janRes.data.totalAmount)

        // Feb 2025 uses ₹40.00 chart
        val febRes = collectionRepository.saveCollection(
            customerId, "2025-02-15", CollectionSession.MORNING, MilkType.COW, 5.0, 4.0, 8.5
        ) as CollectionResult.Success
        assertEquals(BigDecimal("40.00"), febRes.data.ratePerLiter)
        assertEquals(BigDecimal("200.00"), febRes.data.totalAmount)
    }

    // 8 & 9. Repository-level bypass blocked for save, update, and correction with zero DB/ledger/audit/sync writes
    @Test
    fun `change 2 - repository blocks save update and correction with zero DB ledger audit or sync writes`() = runBlocking {
        setupAdminAndOwner()
        val customerId = firstCustomerId()

        val auditBeforeSave = countAudit()
        val syncBeforeSave = countSyncQueue()
        val saveBlocked = collectionRepository.saveCollection(
            customerId, "2026-06-15", CollectionSession.MORNING, MilkType.COW, 5.0, 4.0, 8.5
        )
        assertEquals(CollectionResult.Failure(CollectionError.RATE_NOT_AVAILABLE), saveBlocked)
        assertEquals(0, countCollections())
        assertEquals(0, countLedger())
        assertEquals(auditBeforeSave, countAudit())
        assertEquals(syncBeforeSave, countSyncQueue())

        // Now add a valid chart and save one valid collection
        createActiveChart(
            name = "Cow Valid",
            milkType = MilkType.COW,
            effectiveFrom = "2026-01-01",
            fat = BigDecimal("4.0"),
            snf = BigDecimal("8.5"),
            rate = BigDecimal("40.00")
        )
        val saved = (collectionRepository.saveCollection(
            customerId, "2026-06-15", CollectionSession.MORNING, MilkType.COW, 5.0, 4.0, 8.5
        ) as CollectionResult.Success).data

        val auditBeforeUpdate = countAudit()
        val syncBeforeUpdate = countSyncQueue()
        val updateBlocked = collectionRepository.updateCollection(
            collectionId = saved.collectionId,
            customerId = customerId,
            collectionDate = "2026-06-15",
            session = CollectionSession.MORNING,
            milkType = MilkType.COW,
            liters = 8.0,
            fat = 9.9,
            snf = 9.9
        )
        assertEquals(CollectionResult.Failure(CollectionError.RATE_NOT_AVAILABLE), updateBlocked)
        assertEquals(auditBeforeUpdate, countAudit())
        assertEquals(syncBeforeUpdate, countSyncQueue())
        val stillSaved = database.milkCollectionDao().getById(saved.collectionId)!!
        assertEquals(5.0, stillSaved.liters, 0.0001)
        assertEquals("200.00", stillSaved.totalAmount)

        // Correction with unsupported Fat/SNF must also fail without reversing original
        val correctionBlocked = collectionRepository.reverseOrCorrectCollection(
            collectionId = saved.collectionId,
            reason = "Bad fat test",
            correctedLiters = 6.0,
            correctedFat = 9.9,
            correctedSnf = 9.9
        )
        assertEquals(CollectionResult.Failure(CollectionError.RATE_NOT_AVAILABLE), correctionBlocked)
        assertEquals(false, database.milkCollectionDao().getById(saved.collectionId)!!.isReversed)
        assertEquals(1, countCollections())
    }

    // 10. Admin, Owner, and Customer login all continue working without the diagnostics button
    @Test
    fun `change 3 - admin owner and customer login work without diagnostics button`() = runBlocking {
        val (ownerCode, custCode) = setupAdminAndOwner()

        ownerRepository.logout()
        val ownerLogin = ownerRepository.loginUnified(ownerCode, "OwnerPass1")
        assertTrue(
            ownerLogin is DomainResult.Success &&
                (ownerLogin.data == UnifiedLoginOutcome.OwnerDashboard ||
                    ownerLogin.data == UnifiedLoginOutcome.OwnerDairySetup)
        )

        ownerRepository.logout()
        val custLogin = customerAuthRepository.loginCustomer("9711111111", "CustPass1")
        assertTrue(custLogin is DomainResult.Success)

        customerAuthRepository.logoutCustomer()
        val adminLogin = adminRepository.loginAdmin("ADM-001", "AdminSecret1")
        assertTrue(adminLogin is DomainResult.Success)
        assertTrue(custCode.isNotBlank())
    }

    // 11a. Debug Diagnostics button is absent from Owner/Customer unified login screen
    @Test
    fun `change 3 - debug diagnostics button absent from owner login screen`() {
        runBlocking {
            TestAdminSeeder.seedAndLoginGlobalAdmin(database, sessionPreferences, "Admin", "8623010275", null, "AdminSecret1")
            adminRepository.logoutAdmin()
        }
        val authVm = AuthViewModel(
            ownerRepository = ownerRepository,
            dairyProfileRepository = dairyProfileRepository
        ).also { trackedViewModels.add(it) }

        composeRule.setContent {
            OmkarDairyTheme(themeMode = ThemeMode.LIGHT, language = AppLanguage.MARATHI) {
                ProvideAppLocale(language = AppLanguage.MARATHI) {
                    OwnerLoginScreen(
                        viewModel = authVm,
                        lockedByInactivity = false,
                        onLoginToDashboard = {},
                        onLoginToDairySetup = {},
                        onLoginToAdminDashboard = {},
                        onLoginToCustomerDashboard = {},
                        onForgotPassword = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText("Debug Diagnostics (DEV ONLY)", substring = true).assertCountEquals(0)
        composeRule.onAllNodesWithTag("debug_auth_diagnostics_button").assertCountEquals(0)
    }

    // 11b. Debug Diagnostics button is absent from Admin login screen
    @Test
    fun `change 3 - debug diagnostics button absent from admin login screen`() {
        runBlocking {
            TestAdminSeeder.seedAndLoginGlobalAdmin(database, sessionPreferences, "Admin", "8623010275", null, "AdminSecret1")
            adminRepository.logoutAdmin()
        }
        val adminVm = AdminViewModel(adminRepository = adminRepository).also { trackedViewModels.add(it) }
        composeRule.setContent {
            OmkarDairyTheme(themeMode = ThemeMode.LIGHT, language = AppLanguage.MARATHI) {
                ProvideAppLocale(language = AppLanguage.MARATHI) {
                    AdminLoginScreen(
                        viewModel = adminVm,
                        onNavigateBack = {},
                        onAdminAuthenticated = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText("Debug Diagnostics (DEV ONLY)", substring = true).assertCountEquals(0)
        composeRule.onAllNodesWithTag("debug_auth_diagnostics_button").assertCountEquals(0)
    }
}

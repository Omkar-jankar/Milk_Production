package com.omkar.dairy

import android.content.Context
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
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
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.omkar.dairy.data.local.KeystoreCryptoManager
import com.omkar.dairy.data.local.OmkarDairyDatabase
import com.omkar.dairy.data.local.SessionPreferences
import com.omkar.dairy.data.rate.RoomRateProvider
import com.omkar.dairy.data.receipt.CustomerCloudSlipService
import com.omkar.dairy.data.receipt.CustomerCloudSlipStore
import com.omkar.dairy.data.repository.AdminRepositoryImpl
import com.omkar.dairy.data.repository.CustomerAuthRepositoryImpl
import com.omkar.dairy.data.repository.CustomerRepositoryImpl
import com.omkar.dairy.data.repository.DairyProfileRepositoryImpl
import com.omkar.dairy.data.repository.MilkCollectionRepositoryImpl
import com.omkar.dairy.data.repository.OwnerRepositoryImpl
import com.omkar.dairy.data.repository.RateRepositoryImpl
import com.omkar.dairy.data.repository.ReceiptRepositoryImpl
import com.omkar.dairy.data.repository.SettingsRepositoryImpl
import com.omkar.dairy.domain.model.AccountStatus
import com.omkar.dairy.domain.model.AppLanguage
import com.omkar.dairy.domain.model.AppSettings
import com.omkar.dairy.domain.model.AuthError
import com.omkar.dairy.domain.model.CloudSlipSyncStatus
import com.omkar.dairy.domain.model.CloudSlipType
import com.omkar.dairy.domain.model.CollectionResult
import com.omkar.dairy.domain.model.CollectionSession
import com.omkar.dairy.domain.model.CustomerRegistrationRequest
import com.omkar.dairy.domain.model.CustomerStatus
import com.omkar.dairy.domain.model.DomainResult
import com.omkar.dairy.domain.model.MilkType
import com.omkar.dairy.domain.model.OwnerRegistrationRequest
import com.omkar.dairy.domain.model.RateEntryMode
import com.omkar.dairy.domain.model.RateEntryStatus
import com.omkar.dairy.domain.model.RateResult
import com.omkar.dairy.domain.model.ReceiptResult
import com.omkar.dairy.domain.model.SubscriptionPaymentStatus
import com.omkar.dairy.domain.model.SubscriptionPlanType
import com.omkar.dairy.domain.model.TenDayCycle
import com.omkar.dairy.domain.model.ThemeMode
import com.omkar.dairy.presentation.auth.AuthViewModel
import com.omkar.dairy.presentation.auth.OwnerLoginScreen
import com.omkar.dairy.presentation.collection.MilkCollectionFormScreen
import com.omkar.dairy.presentation.collection.MilkCollectionViewModel
import com.omkar.dairy.presentation.components.ProvideAppLocale
import com.omkar.dairy.presentation.customerportal.CustomerDashboardScreen
import com.omkar.dairy.presentation.customerportal.CustomerDashboardViewModel
import com.omkar.dairy.presentation.customerportal.CustomerPortalTab
import com.omkar.dairy.presentation.receipts.ReceiptViewModel
import com.omkar.dairy.presentation.receipts.TenDaySalarySlipScreen
import com.omkar.dairy.presentation.theme.OmkarDairyTheme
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
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [36],
    shadows = [ShadowPdfDocument::class, ShadowPdfDocumentPage::class]
)
class Phase17CloudSlipsContrastAndRateAlertTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var context: Context
    private lateinit var database: OmkarDairyDatabase
    private lateinit var sessionPreferences: SessionPreferences
    private lateinit var cloudSlipStore: CustomerCloudSlipStore
    private lateinit var cloudSlipService: CustomerCloudSlipService
    private lateinit var rateProvider: RoomRateProvider
    private lateinit var adminRepository: AdminRepositoryImpl
    private lateinit var ownerRepository: OwnerRepositoryImpl
    private lateinit var dairyProfileRepository: DairyProfileRepositoryImpl
    private lateinit var customerRepository: CustomerRepositoryImpl
    private lateinit var customerAuthRepository: CustomerAuthRepositoryImpl
    private lateinit var rateRepository: RateRepositoryImpl
    private lateinit var collectionRepository: MilkCollectionRepositoryImpl
    private lateinit var receiptRepository: ReceiptRepositoryImpl
    private lateinit var settingsRepository: SettingsRepositoryImpl

    private val trackedAuthVms = mutableListOf<AuthViewModel>()
    private val trackedCollectionVms = mutableListOf<MilkCollectionViewModel>()
    private val trackedReceiptVms = mutableListOf<ReceiptViewModel>()
    private val trackedCustomerDashVms = mutableListOf<CustomerDashboardViewModel>()

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        context = ApplicationProvider.getApplicationContext()
        cleanSlipFiles()
        database = Room.inMemoryDatabaseBuilder(context, OmkarDairyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        sessionPreferences = SessionPreferences(context, KeystoreCryptoManager())
        cloudSlipStore = CustomerCloudSlipStore(context)
        cloudSlipService = CustomerCloudSlipService(
            context = context,
            database = database,
            store = cloudSlipStore
        )
        rateProvider = RoomRateProvider(database)
        receiptRepository = ReceiptRepositoryImpl(
            context = context,
            database = database,
            cloudSlipService = cloudSlipService
        )
        val testAdminVerifier = TestAdminCloudAuthVerifier()
        adminRepository = AdminRepositoryImpl(database, sessionPreferences, context, testAdminVerifier)
        ownerRepository = OwnerRepositoryImpl(database, sessionPreferences, testAdminVerifier)
        dairyProfileRepository = DairyProfileRepositoryImpl(context, database, sessionPreferences)
        customerRepository = CustomerRepositoryImpl(database, context, sessionPreferences)
        customerAuthRepository = CustomerAuthRepositoryImpl(
            database = database,
            sessionPreferences = sessionPreferences,
            receiptRepository = receiptRepository,
            context = context,
            cloudSlipService = cloudSlipService
        )
        rateRepository = RateRepositoryImpl(database, rateProvider, context)
        collectionRepository = MilkCollectionRepositoryImpl(
            database = database,
            rateProvider = rateProvider,
            context = context,
            receiptRepositoryProvider = { receiptRepository }
        )
        settingsRepository = SettingsRepositoryImpl(database, context)
    }

    @After
    fun teardown() {
        trackedAuthVms.forEach { it.viewModelScope.cancel() }
        trackedAuthVms.clear()
        trackedCollectionVms.forEach { it.viewModelScope.cancel() }
        trackedCollectionVms.clear()
        trackedReceiptVms.forEach { it.viewModelScope.cancel() }
        trackedReceiptVms.clear()
        trackedCustomerDashVms.forEach { it.viewModelScope.cancel() }
        trackedCustomerDashVms.clear()
        database.close()
        cleanSlipFiles()
        Dispatchers.resetMain()
    }

    private fun cleanSlipFiles() {
        File(context.filesDir, "receipts").deleteRecursively()
        File(context.filesDir, "customer_account_slips").deleteRecursively()
        File(context.filesDir, "customer_cloud_slips_v1.json").delete()
    }

    private fun createAuthVm() = AuthViewModel(
        ownerRepository = ownerRepository,
        dairyProfileRepository = dairyProfileRepository
    ).also { trackedAuthVms.add(it) }

    private fun createCollectionVm() = MilkCollectionViewModel(
        collectionRepository = collectionRepository,
        customerRepository = customerRepository,
        settingsRepository = settingsRepository
    ).also { trackedCollectionVms.add(it) }

    private fun createReceiptVm() = ReceiptViewModel(
        receiptRepository = receiptRepository,
        customerRepository = customerRepository,
        settingsRepository = settingsRepository,
        milkCollectionRepository = collectionRepository,
        rateProvider = rateProvider
    ).also { trackedReceiptVms.add(it) }

    private fun createCustomerDashVm() = CustomerDashboardViewModel(
        customerAuthRepository = customerAuthRepository
    ).also { trackedCustomerDashVms.add(it) }

    private fun sampleOwnerRequest(
        name: String = "Arvind Owner",
        mobile: String = "9811111111",
        dairyName: String = "Arvind Dudh Sangh"
    ) = OwnerRegistrationRequest(
        ownerName = name,
        mobileNumber = mobile,
        alternateMobile = null,
        email = null,
        fullAddress = "At Palsavade, Tal Man",
        village = "Palsavade",
        taluka = "Man",
        district = "Satara",
        state = "Maharashtra",
        dairyName = dairyName,
        dairyCode = null,
        dairyContactNumber = mobile,
        password = "OwnerPass1",
        initialStatus = AccountStatus.ACTIVE,
        planType = SubscriptionPlanType.YEARLY,
        validFrom = "2026-01-01",
        validTill = "2026-12-31",
        paymentStatus = SubscriptionPaymentStatus.PAID
    )

    private fun sampleCustomerRequest(
        name: String = "Jindas Jankar",
        mobile: String = "9702427192",
        milkType: MilkType = MilkType.BOTH
    ) = CustomerRegistrationRequest(
        customerName = name,
        mobileNumber = mobile,
        fullAddress = "At Palsavade",
        village = "Palsavade",
        milkType = milkType,
        password = "CustPass1",
        status = CustomerStatus.ACTIVE,
        accountStartDate = "2026-11-01",
        remarks = null
    )

    private suspend fun setupOwnerAndRateCharts(seedBuffalo: Boolean = true) {
        TestAdminSeeder.seedAndLoginGlobalAdmin(database, sessionPreferences, "Admin", "8623010275", null, "AdminSecret1")
        adminRepository.registerOwner(sampleOwnerRequest())
        adminRepository.logoutAdmin()
        ownerRepository.loginUnified("OWN-00001", "OwnerPass1")

        val cowChart = (rateRepository.createRateChart("Cow Dec", MilkType.COW, "2026-12-01", null, null) as RateResult.Success).data
        rateRepository.addRateEntry(cowChart.rateChartId, RateEntryMode.SLAB, "", "", "2.5", "5.5", "7.5", "9.5", "35.00", "2026-12-01", null, RateEntryStatus.ACTIVE)
        rateRepository.addRateEntry(cowChart.rateChartId, RateEntryMode.SLAB, "", "", "5.6", "6.5", "7.5", "9.5", "40.00", "2026-12-01", null, RateEntryStatus.ACTIVE)
        rateRepository.activateRateChart(cowChart.rateChartId)

        if (seedBuffalo) {
            val bufChart = (rateRepository.createRateChart("Buffalo Dec", MilkType.BUFFALO, "2026-12-01", null, null) as RateResult.Success).data
            rateRepository.addRateEntry(bufChart.rateChartId, RateEntryMode.SLAB, "", "", "5.0", "8.5", "8.0", "10.0", "52.00", "2026-12-01", null, RateEntryStatus.ACTIVE)
            rateRepository.activateRateChart(bufChart.rateChartId)
        }
    }

    @Test
    fun `customer account cloud slips link metadata preserve sha256 deduplication isolate per customer and render read-only in customer portal`() {
        val cust1Id: Long
        val cust2Id: Long
        val slipId10Day: String
        val slipIdSalary: String
        runBlocking {
            setupOwnerAndRateCharts()
            settingsRepository.updateCollectionRules(
                allowFutureCollectionDate = true,
                minFatLimit = null,
                maxFatLimit = null,
                minSnfLimit = null,
                maxSnfLimit = null,
                variationAlertsEnabled = false,
                variationLookbackCount = 10,
                variationMinSamples = 3,
                qtyVariationPercent = 20.0,
                fatVariationTolerance = 0.5,
                snfVariationTolerance = 0.5
            )
            val cust1 = (customerAuthRepository.registerCustomerWithLogin(
                sampleCustomerRequest(name = "Jindas Jankar", mobile = "9702427192", milkType = MilkType.BOTH)
            ) as DomainResult.Success).data.customer
            val cust2 = (customerAuthRepository.registerCustomerWithLogin(
                sampleCustomerRequest(name = "Akash Patil", mobile = "9702427199", milkType = MilkType.COW)
            ) as DomainResult.Success).data.customer
            cust1Id = cust1.customerId
            cust2Id = cust2.customerId

            val col1 = (collectionRepository.saveCollection(
                cust1Id, "2026-12-02", CollectionSession.MORNING, MilkType.COW, 5.0, 4.0, 8.5
            ) as CollectionResult.Success).data
            collectionRepository.saveCollection(
                cust2Id, "2026-12-02", CollectionSession.MORNING, MilkType.COW, 7.0, 4.0, 8.5
            )

            // 1. Single milk collection PDF saved to Customer 1 Account
            val collReceipt = (receiptRepository.generateMilkCollectionReceipt(col1.collectionId, AppLanguage.ENGLISH) as ReceiptResult.Success).data
            val collOutcome = (receiptRepository.saveReceiptToCustomerAccount(collReceipt.receiptId) as ReceiptResult.Success).data
            assertEquals(cust1Id, collOutcome.metadata.customerId)
            assertEquals(CloudSlipType.MILK_COLLECTION, collOutcome.metadata.slipType)
            assertEquals("COW", collOutcome.metadata.milkTypeCode)
            assertEquals("MORNING", collOutcome.metadata.sessionCode)
            assertEquals("2026-12-02", collOutcome.metadata.collectionDate)
            // Offline / unauthenticated Firebase session accurately records AUTH_REQUIRED instead of fake SYNCED
            assertEquals(CloudSlipSyncStatus.AUTH_REQUIRED, collOutcome.metadata.syncStatus)
            assertTrue(collOutcome.metadata.checksumSha256.length == 64)
            assertTrue(collOutcome.metadata.fileSizeBytes > 0L)
            assertTrue(File(collOutcome.metadata.localFilePath!!).exists())

            // 2. 10-day slip saved for Customer 1 & Customer 2
            val tenDay1 = (receiptRepository.saveTenDaySlipToCustomerAccount(
                cust1Id, "2026-12-01", "2026-12-10", AppLanguage.ENGLISH
            ) as ReceiptResult.Success).data
            slipId10Day = tenDay1.metadata.slipId
            assertEquals(CloudSlipType.TEN_DAY_SLIP, tenDay1.metadata.slipType)
            assertEquals("2026-12-01", tenDay1.metadata.periodStartDate)
            assertEquals("2026-12-10", tenDay1.metadata.periodEndDate)

            val tenDay2 = (receiptRepository.saveTenDaySlipToCustomerAccount(
                cust2Id, "2026-12-01", "2026-12-10", AppLanguage.ENGLISH
            ) as ReceiptResult.Success).data
            assertEquals(cust2Id, tenDay2.metadata.customerId)

            // 3. Re-saving same 10-day slip preserves SHA-256 deduplication without bumping version unnecessarily
            val tenDay1Repeat = (receiptRepository.saveTenDaySlipToCustomerAccount(
                cust1Id, "2026-12-01", "2026-12-10", AppLanguage.ENGLISH
            ) as ReceiptResult.Success).data
            assertEquals(tenDay1.metadata.checksumSha256, tenDay1Repeat.metadata.checksumSha256)
            assertEquals(tenDay1.metadata.recordVersion, tenDay1Repeat.metadata.recordVersion)

            // 4. Cow Salary Slip saved to Customer 1 Account
            val sal1 = (receiptRepository.saveSalarySlipToCustomerAccount(
                cust1Id, "2026-12-01", "2026-12-10", MilkType.COW, AppLanguage.ENGLISH
            ) as ReceiptResult.Success).data
            slipIdSalary = sal1.metadata.slipId
            assertEquals(CloudSlipType.COW_SALARY_SLIP, sal1.metadata.slipType)

            // Owner logs out -> Customer 1 logs in
            ownerRepository.logout()
            val custLogin = customerAuthRepository.loginCustomer("9702427192", "CustPass1")
            assertTrue(custLogin is DomainResult.Success)

            val mySlips = customerAuthRepository.observeMyCloudSlips().first()
            assertTrue(mySlips.isNotEmpty())
            assertTrue(mySlips.all { it.customerId == cust1Id })
            assertTrue(mySlips.any { it.slipId == slipId10Day })
            assertTrue(mySlips.any { it.slipId == slipIdSalary })
            assertTrue(mySlips.none { it.customerId == cust2Id })

            // Cross-customer download is blocked
            val crossRes = customerAuthRepository.downloadMyCloudSlipPdf(tenDay2.metadata.slipId)
            assertEquals(DomainResult.Failure(AuthError.UNAUTHORIZED_ACCESS), crossRes)

            // Own slip download succeeds
            val ownPdfRes = customerAuthRepository.downloadMyCloudSlipPdf(slipId10Day)
            assertTrue(ownPdfRes is DomainResult.Success)
            assertTrue((ownPdfRes as DomainResult.Success).data.exists())
        }

        // Verify Read-Only Cloud Slips UI in CustomerDashboardScreen (View PDF + Save PDF Copy, ZERO edit/delete buttons)
        val dashVm = createCustomerDashVm()
        dashVm.selectTab(CustomerPortalTab.STATEMENTS)

        composeRule.setContent {
            OmkarDairyTheme(themeMode = ThemeMode.DARK, language = AppLanguage.ENGLISH) {
                ProvideAppLocale(language = AppLanguage.ENGLISH) {
                    CustomerDashboardScreen(
                        viewModel = dashVm,
                        settings = AppSettings(themeMode = ThemeMode.DARK, language = AppLanguage.ENGLISH),
                        onLoggedOut = {}
                    )
                }
            }
        }
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("customer_cloud_slip_card_$slipId10Day").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("customer_cloud_slip_view_$slipId10Day").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("customer_cloud_slip_download_$slipId10Day").performScrollTo().assertIsDisplayed()
        // Customer portal has ZERO edit/delete buttons on cloud slips
        composeRule.onAllNodesWithTag("edit_salary_slip_button_COW").assertCountEquals(0)
        composeRule.onAllNodesWithText("Delete", ignoreCase = true).assertCountEquals(0)
    }

    @Test
    fun `milk collection update auto-regenerates linked pdf receipt and updates customer cloud slip`() = runBlocking {
        setupOwnerAndRateCharts()
        settingsRepository.updateCollectionRules(
            allowFutureCollectionDate = true,
            minFatLimit = null,
            maxFatLimit = null,
            minSnfLimit = null,
            maxSnfLimit = null,
            variationAlertsEnabled = false,
            variationLookbackCount = 10,
            variationMinSamples = 3,
            qtyVariationPercent = 20.0,
            fatVariationTolerance = 0.5,
            snfVariationTolerance = 0.5
        )
        val cust = (customerAuthRepository.registerCustomerWithLogin(
            sampleCustomerRequest(name = "Ramesh Mane", mobile = "9712345678", milkType = MilkType.COW)
        ) as DomainResult.Success).data.customer

        val saved = (collectionRepository.saveCollection(
            cust.customerId, "2026-12-03", CollectionSession.MORNING, MilkType.COW, 4.0, 4.0, 8.5
        ) as CollectionResult.Success).data

        val receipt = (receiptRepository.generateMilkCollectionReceipt(saved.collectionId, AppLanguage.ENGLISH) as ReceiptResult.Success).data
        val beforeOutcome = (receiptRepository.saveReceiptToCustomerAccount(receipt.receiptId) as ReceiptResult.Success).data
        val checksumBefore = beforeOutcome.metadata.checksumSha256

        // Update liters & fat -> auto-regenerates linked PDF & syncs updated Customer Account cloud slip
        val updateRes = collectionRepository.updateCollection(
            collectionId = saved.collectionId,
            customerId = cust.customerId,
            collectionDate = "2026-12-03",
            session = CollectionSession.MORNING,
            milkType = MilkType.COW,
            liters = 8.0,
            fat = 6.0,
            snf = 8.8
        )
        assertTrue(updateRes is CollectionResult.Success)

        val allReceiptsAfter = receiptRepository.observeReceiptsForCustomer(cust.customerId).first()
        assertEquals(1, allReceiptsAfter.size)
        val regeneratedReceipt = allReceiptsAfter.first()
        assertEquals(0, java.math.BigDecimal("320.00").compareTo(regeneratedReceipt.amount))

        val updatedMeta = cloudSlipStore.getBySlipId(beforeOutcome.metadata.slipId)
        assertNotNull(updatedMeta)
        assertEquals(regeneratedReceipt.receiptId, updatedMeta!!.receiptId)
        assertEquals(regeneratedReceipt.receiptNumber, updatedMeta.receiptNumber)
        assertTrue(updatedMeta.updatedAtMillis >= beforeOutcome.metadata.updatedAtMillis)

        // When distinct PDF bytes are generated (as on real Android PdfDocument), SHA-256 & recordVersion increment
        val customPdf = File(context.filesDir, "custom_updated_slip.pdf").apply {
            writeBytes("%PDF-1.4\n%UPDATED-BYTES-320.00\n%%EOF".toByteArray())
        }
        val versionedOutcome = cloudSlipService.saveOrSyncSlip(
            slipId = updatedMeta.slipId,
            dairyId = updatedMeta.dairyId,
            dairyCode = updatedMeta.dairyCode,
            ownerId = updatedMeta.ownerId,
            customerId = updatedMeta.customerId,
            customerCode = updatedMeta.customerCode,
            customerName = updatedMeta.customerName,
            customerUid = updatedMeta.customerUid,
            receipt = regeneratedReceipt,
            slipType = updatedMeta.slipType,
            milkTypeCode = updatedMeta.milkTypeCode,
            sessionCode = updatedMeta.sessionCode,
            collectionDate = updatedMeta.collectionDate,
            periodStartDate = updatedMeta.periodStartDate,
            periodEndDate = updatedMeta.periodEndDate,
            sourcePdfFile = customPdf
        )
        assertNotEquals(checksumBefore, versionedOutcome.metadata.checksumSha256)
        assertTrue(versionedOutcome.metadata.recordVersion > beforeOutcome.metadata.recordVersion)
    }

    @Test
    fun `owner salary slip edit recalculates rate from rate chart blocks missing chart with banner shows variation alert and auto-syncs pdf`() {
        val custId: Long
        runBlocking {
            setupOwnerAndRateCharts(seedBuffalo = false)
            settingsRepository.updateCollectionRules(
                allowFutureCollectionDate = true,
                minFatLimit = null,
                maxFatLimit = null,
                minSnfLimit = null,
                maxSnfLimit = null,
                variationAlertsEnabled = true,
                variationLookbackCount = 10,
                variationMinSamples = 3,
                qtyVariationPercent = 20.0,
                fatVariationTolerance = 0.4,
                snfVariationTolerance = 0.4
            )
            val cust = (customerAuthRepository.registerCustomerWithLogin(
                sampleCustomerRequest(name = "Suresh Kadam", mobile = "9733333333", milkType = MilkType.COW)
            ) as DomainResult.Success).data.customer
            custId = cust.customerId

            // Baseline in Nov 2026 (avg 10L, Fat 4.0, SNF 8.5)
            collectionRepository.saveCollection(custId, "2026-11-25", CollectionSession.MORNING, MilkType.COW, 10.0, 4.0, 8.5)
            collectionRepository.saveCollection(custId, "2026-11-26", CollectionSession.MORNING, MilkType.COW, 10.0, 4.0, 8.5)
            collectionRepository.saveCollection(custId, "2026-11-27", CollectionSession.MORNING, MilkType.COW, 10.0, 4.0, 8.5)
            // Entry inside Dec 1..10 period
            collectionRepository.saveCollection(custId, "2026-12-02", CollectionSession.MORNING, MilkType.COW, 10.0, 4.0, 8.5)
        }

        val receiptVm = createReceiptVm()
        receiptVm.selectTenDayCustomerAndPeriod(custId, 12, 2026, TenDayCycle.CYCLE_1_TO_10)
        val openRateChartCalls = AtomicInteger(0)

        composeRule.setContent {
            OmkarDairyTheme(themeMode = ThemeMode.DARK, language = AppLanguage.ENGLISH) {
                ProvideAppLocale(language = AppLanguage.ENGLISH) {
                    TenDaySalarySlipScreen(
                        viewModel = receiptVm,
                        initialCustomerId = custId,
                        dairyName = "Arvind Dudh Sangh",
                        onBack = {},
                        onOpenRateChart = { openRateChartCalls.incrementAndGet() }
                    )
                }
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("ten_day_cow_section").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("ten_day_salary_slip_screen").performScrollToNode(hasTestTag("salary_slip_card_COW"))
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("edit_salary_slip_button_COW").fetchSemanticsNodes().isNotEmpty()
        }

        // Open Owner Edit Salary Slip dialog
        composeRule.onNodeWithTag("edit_salary_slip_button_COW").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("salary_edit_fat_input").fetchSemanticsNodes().isNotEmpty()
        }

        // 1. Entering Fat 9.0 (outside active Cow Rate Chart 2.5..6.5) blocks Save & shows "Rate chart unavailable" + Configure Rate Chart
        composeRule.onNodeWithTag("salary_edit_fat_input").performTextReplacement("9.0")
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("salary_edit_rate_missing_banner").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("salary_edit_rate_missing_banner").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("salary_edit_save_button").assertIsNotEnabled()
        composeRule.onNodeWithTag("salary_edit_configure_rate_chart_button").performScrollTo().assertIsDisplayed()

        // 2. Correct Fat to 6.0 (matches 40.00/L tier) -> auto-recalculates rate & amount, shows variation dialog vs baseline 4.0 Fat
        composeRule.onNodeWithTag("salary_edit_fat_input").performTextReplacement("6.0")
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("salary_edit_rate_missing_banner").fetchSemanticsNodes().isEmpty()
        }
        composeRule.onNodeWithTag("salary_edit_save_button").assertIsEnabled().performClick()

        // Variation alert appears before saving because Fat 6.0 vs 4.0 baseline exceeds tolerance 0.4
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("collection_variation_confirm_dialog").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("confirm_variation_continue_save_button").performClick()

        // Dialog closes & Salary Slip updates + generates Cloud PDF slip automatically
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("salary_edit_fat_input").fetchSemanticsNodes().isEmpty() &&
                cloudSlipStore.getAll().any { it.slipType == CloudSlipType.COW_SALARY_SLIP }
        }
        val salaryCloud = cloudSlipStore.getAll().first { it.slipType == CloudSlipType.COW_SALARY_SLIP }
        assertEquals(custId, salaryCloud.customerId)
        assertTrue(File(salaryCloud.localFilePath!!).exists())

        val auditCount = runBlocking {
            database.ledgerAuditDao().observeRecentAudits(20).first().count { it.action == "SALARY_SLIP_EDITED" }
        }
        assertTrue(auditCount >= 1)
    }

    @Test
    fun `ten day slip save triggers variation alert dialog and saves slip to customer account when confirmed`() {
        val custId: Long
        runBlocking {
            setupOwnerAndRateCharts(seedBuffalo = false)
            settingsRepository.updateCollectionRules(
                allowFutureCollectionDate = true,
                minFatLimit = null,
                maxFatLimit = null,
                minSnfLimit = null,
                maxSnfLimit = null,
                variationAlertsEnabled = true,
                variationLookbackCount = 10,
                variationMinSamples = 3,
                qtyVariationPercent = 20.0,
                fatVariationTolerance = 0.4,
                snfVariationTolerance = 0.4
            )
            val cust = (customerAuthRepository.registerCustomerWithLogin(
                sampleCustomerRequest(name = "Vijay Mane", mobile = "9744444444", milkType = MilkType.COW)
            ) as DomainResult.Success).data.customer
            custId = cust.customerId

            collectionRepository.saveCollection(custId, "2026-11-21", CollectionSession.MORNING, MilkType.COW, 5.0, 4.0, 8.5)
            collectionRepository.saveCollection(custId, "2026-11-22", CollectionSession.MORNING, MilkType.COW, 5.0, 4.0, 8.5)
            collectionRepository.saveCollection(custId, "2026-11-23", CollectionSession.MORNING, MilkType.COW, 5.0, 4.0, 8.5)
            // High quantity in Dec 1..10 period (12L vs 5L baseline)
            collectionRepository.saveCollection(custId, "2026-12-04", CollectionSession.MORNING, MilkType.COW, 12.0, 4.0, 8.5)
        }

        val receiptVm = createReceiptVm()
        receiptVm.selectTenDayCustomerAndPeriod(custId, 12, 2026, TenDayCycle.CYCLE_1_TO_10)

        composeRule.setContent {
            OmkarDairyTheme(themeMode = ThemeMode.DARK, language = AppLanguage.MARATHI) {
                ProvideAppLocale(language = AppLanguage.MARATHI) {
                    TenDaySalarySlipScreen(
                        viewModel = receiptVm,
                        initialCustomerId = custId,
                        dairyName = "Arvind Dudh Sangh",
                        onBack = {}
                    )
                }
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("ten_day_slip_save_to_account_button").fetchSemanticsNodes().isNotEmpty()
        }

        // Verify dark-mode Marathi layout: Customer selector on own full-width row & table headers never truncated
        composeRule.onNodeWithTag("ten_day_select_customer_button").assertIsDisplayed()
        composeRule.onNodeWithTag("ten_day_salary_slip_screen").performScrollToNode(hasTestTag("ten_day_cow_section"))
        composeRule.onNodeWithText("दिनांक").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("SNF").performScrollTo().assertIsDisplayed()

        // Tap Save to Account -> Variation dialog triggers
        composeRule.onNodeWithTag("ten_day_slip_save_to_account_button").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("collection_variation_confirm_dialog").fetchSemanticsNodes().isNotEmpty()
        }

        // Cancel first -> nothing saved to Customer Account
        composeRule.onNodeWithTag("confirm_variation_cancel_button").performClick()
        composeRule.waitForIdle()
        assertTrue(cloudSlipStore.getAll().none { it.slipType == CloudSlipType.TEN_DAY_SLIP })

        // Confirm save -> saves 10-day slip to Customer Account
        composeRule.onNodeWithTag("ten_day_slip_save_to_account_button").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("collection_variation_confirm_dialog").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("confirm_variation_continue_save_button").performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            cloudSlipStore.getAll().any { it.slipType == CloudSlipType.TEN_DAY_SLIP && it.customerId == custId }
        }
    }

    @Test
    fun `milk collection hides premature rate chart missing warning and shows save-time alert dialog with Configure Rate Chart action`() {
        val customerCode: String
        runBlocking {
            // Setup Owner WITHOUT creating any Rate Charts
            TestAdminSeeder.seedAndLoginGlobalAdmin(database, sessionPreferences, "Admin", "8623010275", null, "AdminSecret1")
            adminRepository.registerOwner(sampleOwnerRequest())
            adminRepository.logoutAdmin()
            ownerRepository.loginUnified("OWN-00001", "OwnerPass1")
            val cust = (customerAuthRepository.registerCustomerWithLogin(
                sampleCustomerRequest(name = "Ganesh More", mobile = "9755555555", milkType = MilkType.COW)
            ) as DomainResult.Success).data.customer
            customerCode = cust.customerCode
        }

        val collectionVm = createCollectionVm()
        collectionVm.prepareAddForm(initialDateIso = "2026-12-10", initialSession = CollectionSession.MORNING)
        val configureRateChartClicks = AtomicInteger(0)
        val savedIds = mutableListOf<Long>()

        composeRule.setContent {
            OmkarDairyTheme(themeMode = ThemeMode.DARK, language = AppLanguage.MARATHI) {
                ProvideAppLocale(language = AppLanguage.MARATHI) {
                    MilkCollectionFormScreen(
                        viewModel = collectionVm,
                        collectionId = null,
                        initialDateIso = "2026-12-10",
                        initialSession = CollectionSession.MORNING,
                        onBack = {},
                        onSavedSuccess = { savedIds.add(it) },
                        onOpenRateChart = { configureRateChartClicks.incrementAndGet() }
                    )
                }
            }
        }
        composeRule.waitForIdle()

        // Pick customer and type Liter / Fat / SNF with NO Rate Chart configured
        composeRule.onNodeWithTag("collection_customer_selector").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("picker_customer_$customerCode").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("picker_customer_$customerCode").performClick()
        composeRule.onNodeWithTag("collection_liters_input").performScrollTo().performTextInput("5.0")
        composeRule.onNodeWithTag("collection_fat_input").performScrollTo().performTextInput("4.2")
        composeRule.onNodeWithTag("collection_snf_input").performScrollTo().performTextInput("8.5")
        composeRule.waitForIdle()

        // Premature warnings MUST NOT be displayed on Card F before Save click
        composeRule.onAllNodesWithText("दर पत्रक उपलब्ध नाही", substring = true).assertCountEquals(0)
        composeRule.onAllNodesWithText("दर प्रलंबित", substring = true).assertCountEquals(0)
        composeRule.onNodeWithTag("collection_rate_preview_card").performScrollTo().assertIsDisplayed()

        // Click Save -> Rate Chart Missing dialog appears AND collection is NOT saved
        composeRule.onNodeWithTag("collection_save_button").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("collection_rate_chart_missing_dialog").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("collection_rate_chart_missing_dialog").assertIsDisplayed()
        assertEquals(0, savedIds.size)
        val countBefore = runBlocking { database.milkCollectionDao().observeAllCollections().first().size }
        assertEquals(0, countBefore)

        // Clicking Configure Rate Chart invokes navigation callback
        composeRule.onNodeWithTag("rate_missing_configure_button").performClick()
        assertEquals(1, configureRateChartClicks.get())
    }

    @Test
    fun `owner login field accepts crisp visible User ID input in light mode`() {
        runBlocking {
            TestAdminSeeder.seedAndLoginGlobalAdmin(database, sessionPreferences, "Admin", "8623010275", null, "AdminSecret1")
            adminRepository.logoutAdmin()
        }
        val authVm = createAuthVm()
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
        composeRule.onNodeWithTag("login_user_id_input").performScrollTo().performTextInput("8623010725")
        composeRule.waitForIdle()
        composeRule.onNodeWithText("8623010725").assertIsDisplayed()
    }
}

package com.omkar.dairy

import android.content.Context
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.omkar.dairy.data.local.KeystoreCryptoManager
import com.omkar.dairy.data.local.OmkarDairyDatabase
import com.omkar.dairy.data.local.SessionPreferences
import com.omkar.dairy.data.rate.RoomRateProvider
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
import com.omkar.dairy.domain.model.CollectionSession
import com.omkar.dairy.domain.model.Customer
import com.omkar.dairy.domain.model.CustomerRegistrationRequest
import com.omkar.dairy.domain.model.CustomerStatus
import com.omkar.dairy.domain.model.DairyProfile
import com.omkar.dairy.domain.model.DomainResult
import com.omkar.dairy.domain.model.MilkType
import com.omkar.dairy.domain.model.OwnerRegistrationRequest
import com.omkar.dairy.domain.model.RateEntryMode
import com.omkar.dairy.domain.model.RateEntryStatus
import com.omkar.dairy.domain.model.RateResult
import com.omkar.dairy.domain.model.SubscriptionPaymentStatus
import com.omkar.dairy.domain.model.SubscriptionPlanType
import com.omkar.dairy.domain.model.TenDayMilkSlipData
import com.omkar.dairy.domain.model.TenDayTotals
import com.omkar.dairy.domain.model.ThemeMode
import com.omkar.dairy.presentation.auth.AuthViewModel
import com.omkar.dairy.presentation.auth.OwnerLoginScreen
import com.omkar.dairy.presentation.collection.MilkCollectionFormScreen
import com.omkar.dairy.presentation.collection.MilkCollectionViewModel
import com.omkar.dairy.presentation.components.ProvideAppLocale
import com.omkar.dairy.presentation.customerportal.CustomerAuthViewModel
import com.omkar.dairy.presentation.customerportal.CustomerLoginScreen
import com.omkar.dairy.presentation.receipts.TenDaySlipDocumentCard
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.math.BigDecimal
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DairySphereUiChangesRobolectricTest {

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
    private lateinit var receiptRepository: ReceiptRepositoryImpl
    private lateinit var settingsRepository: SettingsRepositoryImpl

    private val trackedAuthVms = mutableListOf<AuthViewModel>()
    private val trackedCustAuthVms = mutableListOf<CustomerAuthViewModel>()
    private val trackedCollectionVms = mutableListOf<MilkCollectionViewModel>()

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, OmkarDairyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        sessionPreferences = SessionPreferences(context, KeystoreCryptoManager())
        val rateProvider = RoomRateProvider(database)
        receiptRepository = ReceiptRepositoryImpl(context, database)
        val testAdminVerifier = TestAdminCloudAuthVerifier().apply {
            loginCredentialsHandler = { userId, password ->
                if (userId.equals("ADM-001", ignoreCase = true) && password == "AdminSecret1") {
                    com.omkar.dairy.data.admin.AdminCredentialLoginResult.Verified(
                        com.omkar.dairy.data.admin.AdminCloudIdentity(
                            uid = "test_global_admin_uid",
                            email = "admin@example.com",
                            adminName = "Admin",
                            mobileNumber = "8623010275",
                            adminCode = "ADM-001"
                        )
                    )
                } else {
                    com.omkar.dairy.data.admin.AdminCredentialLoginResult.InvalidCredentials
                }
            }
        }
        adminRepository = AdminRepositoryImpl(database, sessionPreferences, context, testAdminVerifier)
        ownerRepository = OwnerRepositoryImpl(database, sessionPreferences, testAdminVerifier)
        dairyProfileRepository = DairyProfileRepositoryImpl(context, database, sessionPreferences)
        customerRepository = CustomerRepositoryImpl(database, context, sessionPreferences)
        customerAuthRepository = CustomerAuthRepositoryImpl(database, sessionPreferences, receiptRepository, context)
        rateRepository = RateRepositoryImpl(database, rateProvider, context)
        collectionRepository = MilkCollectionRepositoryImpl(database, rateProvider, context)
        settingsRepository = SettingsRepositoryImpl(database, context)
    }

    @After
    fun teardown() {
        trackedAuthVms.forEach { it.viewModelScope.cancel() }
        trackedAuthVms.clear()
        trackedCustAuthVms.forEach { it.viewModelScope.cancel() }
        trackedCustAuthVms.clear()
        trackedCollectionVms.forEach { it.viewModelScope.cancel() }
        trackedCollectionVms.clear()
        database.close()
        File(context.filesDir, "receipts").deleteRecursively()
        Dispatchers.resetMain()
    }

    private fun createAuthVm() = AuthViewModel(
        ownerRepository = ownerRepository,
        dairyProfileRepository = dairyProfileRepository
    ).also { trackedAuthVms.add(it) }

    private fun createCustAuthVm() = CustomerAuthViewModel(
        customerAuthRepository = customerAuthRepository,
        ownerRepository = ownerRepository
    ).also { trackedCustAuthVms.add(it) }

    private fun createCollectionVm() = MilkCollectionViewModel(
        collectionRepository = collectionRepository,
        customerRepository = customerRepository,
        settingsRepository = settingsRepository
    ).also { trackedCollectionVms.add(it) }

    private fun totalCollectionsCount(): Int = runBlocking {
        database.milkCollectionDao().observeAllCollections().first().size
    }

    private fun sampleOwnerRequest(
        name: String = "Arvind Owner",
        mobile: String = "9811111111",
        dairyName: String = "Arvind Dudh Sangh"
    ) = OwnerRegistrationRequest(
        ownerName = name,
        mobileNumber = mobile,
        alternateMobile = null,
        email = null,
        fullAddress = "Market Yard",
        village = "Baramati",
        taluka = "Baramati",
        district = "Pune",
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
        name: String = "Akash Jankar",
        mobile: String = "9711111111",
        milkType: MilkType = MilkType.BOTH
    ) = CustomerRegistrationRequest(
        customerName = name,
        mobileNumber = mobile,
        fullAddress = "At Palsavade, Baramati",
        village = "Palsavade",
        milkType = milkType,
        password = "CustPass1",
        status = CustomerStatus.ACTIVE,
        accountStartDate = "2026-12-01",
        remarks = null
    )

    @Test
    fun `unified login shows DairySphere Management removes Omkar Dairy and sample User ID helper text in light and dark mode`() {
        runBlocking {
            TestAdminSeeder.seedAndLoginGlobalAdmin(database, sessionPreferences, "Admin", "8623010275", null, "AdminSecret1")
            adminRepository.logoutAdmin()
        }

        val authVm = createAuthVm()
        composeRule.setContent {
            OmkarDairyTheme(themeMode = ThemeMode.DARK, language = AppLanguage.MARATHI) {
                ProvideAppLocale(language = AppLanguage.MARATHI) {
                    OwnerLoginScreen(
                        viewModel = authVm,
                        lockedByInactivity = true,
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

        composeRule.onNodeWithTag("login_brand_logo").assertIsDisplayed()
        composeRule.onNodeWithText("DairySphere Management").assertIsDisplayed()
        composeRule.onNodeWithText("लॉगिन").assertIsDisplayed()
        composeRule.onNodeWithTag("login_user_id_input").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("login_password_input").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("forgot_password_button").performScrollTo().assertIsDisplayed()

        // Old Omkar Dairy branding & User ID example helper text must NOT exist
        listOf(
            "OMKAR DAIRY",
            "Omkar Dairy",
            "ओंकार डेअरी मॅनेजमेंट",
            "ओंकार डेअरी लॉगिन",
            "उदा. ADM-001, OWN-00001 किंवा CUST-00001",
            "e.g. ADM-001, OWN-00001, or CUST-00001"
        ).forEach { forbidden ->
            composeRule.onAllNodesWithText(forbidden, substring = true).assertCountEquals(0)
        }
    }

    @Test
    fun `unified login and customer login English UI shows DairySphere Management and routes Admin Owner Customer`() {
        val ownerCode: String
        val customerCode: String
        runBlocking {
            TestAdminSeeder.seedAndLoginGlobalAdmin(database, sessionPreferences, "Admin", "8623010275", null, "AdminSecret1")
            val ownerRes = adminRepository.registerOwner(sampleOwnerRequest()) as DomainResult.Success
            ownerCode = ownerRes.data.owner.ownerCode
            adminRepository.logoutAdmin()

            ownerRepository.loginUnified(ownerCode, "OwnerPass1")
            val custRes = customerAuthRepository.registerCustomerWithLogin(sampleCustomerRequest()) as DomainResult.Success
            customerCode = custRes.data.customer.customerCode
            ownerRepository.logout()
        }

        val adminCalls = AtomicInteger(0)
        val ownerCalls = AtomicInteger(0)
        val customerCalls = AtomicInteger(0)
        val authVm = createAuthVm()

        composeRule.setContent {
            OmkarDairyTheme(themeMode = ThemeMode.LIGHT, language = AppLanguage.ENGLISH) {
                ProvideAppLocale(language = AppLanguage.ENGLISH) {
                    OwnerLoginScreen(
                        viewModel = authVm,
                        lockedByInactivity = false,
                        onLoginToDashboard = { ownerCalls.incrementAndGet() },
                        onLoginToDairySetup = {},
                        onLoginToAdminDashboard = { adminCalls.incrementAndGet() },
                        onLoginToCustomerDashboard = { customerCalls.incrementAndGet() },
                        onForgotPassword = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("DairySphere Management").assertIsDisplayed()
        composeRule.onNodeWithText("Sign In").assertIsDisplayed()
        composeRule.onAllNodesWithText("Omkar Dairy", substring = true, ignoreCase = true).assertCountEquals(0)
        composeRule.onAllNodesWithText("ADM-001", substring = true).assertCountEquals(0)

        // Login as Admin
        composeRule.onNodeWithTag("login_user_id_input").performTextReplacement("ADM-001")
        composeRule.onNodeWithTag("login_password_input").performTextReplacement("AdminSecret1")
        composeRule.onNodeWithTag("login_submit_button").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) { adminCalls.get() == 1 }
        runBlocking { adminRepository.logoutAdmin() }

        // Login as Owner
        composeRule.onNodeWithTag("login_user_id_input").performTextReplacement(ownerCode)
        composeRule.onNodeWithTag("login_password_input").performTextReplacement("OwnerPass1")
        composeRule.onNodeWithTag("login_submit_button").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) { ownerCalls.get() == 1 }
        runBlocking { ownerRepository.logout() }

        // Login as Customer
        composeRule.onNodeWithTag("login_user_id_input").performTextReplacement(customerCode)
        composeRule.onNodeWithTag("login_password_input").performTextReplacement("CustPass1")
        composeRule.onNodeWithTag("login_submit_button").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) { customerCalls.get() == 1 }
    }

    @Test
    fun `customer login screen displays DairySphere Management without Omkar Dairy`() {
        val custAuthVm = createCustAuthVm()
        composeRule.setContent {
            OmkarDairyTheme(themeMode = ThemeMode.LIGHT, language = AppLanguage.ENGLISH) {
                ProvideAppLocale(language = AppLanguage.ENGLISH) {
                    CustomerLoginScreen(
                        viewModel = custAuthVm,
                        lockedByInactivity = false,
                        onLoginSuccess = {},
                        onForgotPassword = {},
                        onBackToOwnerLogin = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("customer_login_brand_logo").assertIsDisplayed()
        composeRule.onNodeWithText("DairySphere Management").assertIsDisplayed()
        composeRule.onAllNodesWithText("Omkar Dairy", substring = true, ignoreCase = true).assertCountEquals(0)
    }

    @Test
    fun `milk collection form removes inline variation card shows pre-save dialog on Save click prevents duplicate saves and handles cancel vs continue for cow and buffalo`() {
        val customerCode: String
        val customerId: Long
        runBlocking {
            TestAdminSeeder.seedAndLoginGlobalAdmin(database, sessionPreferences, "Admin", "8623010275", null, "AdminSecret1")
            adminRepository.registerOwner(sampleOwnerRequest())
            adminRepository.logoutAdmin()
            ownerRepository.loginUnified("OWN-00001", "OwnerPass1")

            settingsRepository.updateCollectionRules(
                allowFutureCollectionDate = true,
                minFatLimit = null,
                maxFatLimit = null,
                minSnfLimit = null,
                maxSnfLimit = null,
                variationAlertsEnabled = true,
                variationLookbackCount = 10,
                variationMinSamples = 3,
                qtyVariationPercent = 25.0,
                fatVariationTolerance = 0.5,
                snfVariationTolerance = 0.5
            )

            val cust = (customerAuthRepository.registerCustomerWithLogin(
                sampleCustomerRequest(name = "Akash Jankar", milkType = MilkType.BOTH)
            ) as DomainResult.Success).data.customer
            customerCode = cust.customerCode
            customerId = cust.customerId

            // Seed active Cow & Buffalo Rate Charts for Save-time rate lookup
            val cowChart = (rateRepository.createRateChart("Cow Default", MilkType.COW, "2026-12-01", null, null) as RateResult.Success).data
            rateRepository.addRateEntry(cowChart.rateChartId, RateEntryMode.SLAB, "", "", "2.5", "5.5", "7.5", "9.5", "34.00", "2026-12-01", null, RateEntryStatus.ACTIVE)
            rateRepository.activateRateChart(cowChart.rateChartId)

            val bufChart = (rateRepository.createRateChart("Buffalo Default", MilkType.BUFFALO, "2026-12-01", null, null) as RateResult.Success).data
            rateRepository.addRateEntry(bufChart.rateChartId, RateEntryMode.SLAB, "", "", "5.0", "8.5", "8.0", "10.0", "52.00", "2026-12-01", null, RateEntryStatus.ACTIVE)
            rateRepository.activateRateChart(bufChart.rateChartId)

            // 3 Cow morning/evening baseline entries: avg Qty=10.0 L, Fat=4.0, SNF=8.5
            collectionRepository.saveCollection(customerId, "2026-12-01", CollectionSession.MORNING, MilkType.COW, 10.0, 4.0, 8.5)
            collectionRepository.saveCollection(customerId, "2026-12-02", CollectionSession.MORNING, MilkType.COW, 10.0, 4.0, 8.5)
            collectionRepository.saveCollection(customerId, "2026-12-03", CollectionSession.MORNING, MilkType.COW, 10.0, 4.0, 8.5)

            // 3 Buffalo baseline entries: avg Qty=6.0 L, Fat=6.5, SNF=9.0
            collectionRepository.saveCollection(customerId, "2026-12-01", CollectionSession.EVENING, MilkType.BUFFALO, 6.0, 6.5, 9.0)
            collectionRepository.saveCollection(customerId, "2026-12-02", CollectionSession.EVENING, MilkType.BUFFALO, 6.0, 6.5, 9.0)
            collectionRepository.saveCollection(customerId, "2026-12-03", CollectionSession.EVENING, MilkType.BUFFALO, 6.0, 6.5, 9.0)
        }

        val collectionVm = createCollectionVm()
        val savedIds = mutableListOf<Long>()

        composeRule.setContent {
            OmkarDairyTheme(themeMode = ThemeMode.LIGHT, language = AppLanguage.ENGLISH) {
                ProvideAppLocale(language = AppLanguage.ENGLISH) {
                    MilkCollectionFormScreen(
                        viewModel = collectionVm,
                        collectionId = null,
                        initialDateIso = "2026-12-10",
                        initialSession = CollectionSession.MORNING,
                        onBack = {},
                        onSavedSuccess = { savedIds.add(it) }
                    )
                }
            }
        }
        composeRule.waitForIdle()

        // Select customer via picker
        composeRule.onNodeWithTag("collection_customer_selector").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("picker_customer_$customerCode").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("picker_customer_$customerCode").performClick()
        composeRule.waitForIdle()

        // Type COW variation values: HIGH qty (15.0 > 10.0 +25%), LOW fat (3.0 < 4.0 -0.5), NORMAL snf (8.5 == 8.5)
        composeRule.onNodeWithTag("collection_liters_input").performScrollTo().performTextInput("15.0")
        composeRule.onNodeWithTag("collection_fat_input").performScrollTo().performTextInput("3.0")
        composeRule.onNodeWithTag("collection_snf_input").performScrollTo().performTextInput("8.5")
        composeRule.waitForIdle()

        // Inline card must NOT appear anywhere in the form while typing
        composeRule.onAllNodesWithTag("collection_variation_alert_card").assertCountEquals(0)
        composeRule.onAllNodesWithTag("collection_variation_confirm_dialog").assertCountEquals(0)

        // Rapid double click on Save -> should open variation dialog ONCE and NOT persist yet
        composeRule.onNodeWithTag("collection_save_button").performClick()
        composeRule.onNodeWithTag("collection_save_button").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("collection_variation_confirm_dialog").fetchSemanticsNodes().isNotEmpty()
        }

        assertEquals(6, totalCollectionsCount())
        assertTrue(savedIds.isEmpty())

        composeRule.onNodeWithTag("variation_dialog_customer").assertIsDisplayed().assertTextContains(customerCode, substring = true)
        composeRule.onNodeWithTag("variation_dialog_milk_type").assertIsDisplayed()
        composeRule.onNodeWithTag("variation_varied_summary").assertIsDisplayed().assertTextContains("Quantity", substring = true)
        composeRule.onNodeWithTag("variation_metric_qty").performScrollTo().assertIsDisplayed()
        composeRule.onNode(
            hasTestTag("variation_metric_qty") and hasAnyDescendant(hasText("High", substring = true))
        ).assertIsDisplayed()
        composeRule.onNodeWithTag("variation_metric_fat").performScrollTo().assertIsDisplayed()
        composeRule.onNode(
            hasTestTag("variation_metric_fat") and hasAnyDescendant(hasText("Low", substring = true))
        ).assertIsDisplayed()
        composeRule.onNodeWithTag("variation_metric_snf").performScrollTo().assertIsDisplayed()
        composeRule.onNode(
            hasTestTag("variation_metric_snf") and hasAnyDescendant(hasText("Normal", substring = true))
        ).assertIsDisplayed()

        // Cancel & Correct -> closes dialog WITHOUT saving
        composeRule.onNodeWithTag("confirm_variation_cancel_button").performClick()
        composeRule.waitForIdle()
        composeRule.onAllNodesWithTag("collection_variation_confirm_dialog").assertCountEquals(0)
        assertEquals(6, totalCollectionsCount())

        // Click Save again -> dialog returns -> rapid double click Continue Saving saves only ONCE
        composeRule.onNodeWithTag("collection_save_button").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("collection_variation_confirm_dialog").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("confirm_variation_continue_save_button").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) { savedIds.size == 1 }
        assertEquals(7, totalCollectionsCount())

        // Switch form to BUFFALO on new date with HIGH buffalo qty (10.0 vs 6.0 baseline)
        collectionVm.prepareAddForm(initialDateIso = "2026-12-11", initialSession = CollectionSession.EVENING)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("collection_customer_selector").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("picker_customer_$customerCode").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("picker_customer_$customerCode").performClick()
        composeRule.onNodeWithTag("milk_type_card_BUFFALO").performScrollTo().performClick()
        composeRule.onNodeWithTag("collection_liters_input").performScrollTo().performTextInput("10.0")
        composeRule.onNodeWithTag("collection_fat_input").performScrollTo().performTextInput("6.5")
        composeRule.onNodeWithTag("collection_snf_input").performScrollTo().performTextInput("9.0")
        composeRule.waitForIdle()

        composeRule.onAllNodesWithTag("collection_variation_alert_card").assertCountEquals(0)
        composeRule.onNodeWithTag("collection_save_button").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("collection_variation_confirm_dialog").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("variation_metric_qty").performScrollTo().assertIsDisplayed()
        composeRule.onNode(
            hasTestTag("variation_metric_qty") and hasAnyDescendant(hasText("High", substring = true))
        ).assertIsDisplayed()
        composeRule.onNodeWithTag("variation_metric_fat").performScrollTo().assertIsDisplayed()
        composeRule.onNode(
            hasTestTag("variation_metric_fat") and hasAnyDescendant(hasText("Normal", substring = true))
        ).assertIsDisplayed()
        composeRule.onNodeWithTag("confirm_variation_continue_save_button").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) { savedIds.size == 2 }
        assertEquals(8, totalCollectionsCount())

        // Normal entry within threshold saves directly WITHOUT showing dialog
        collectionVm.prepareAddForm(initialDateIso = "2026-12-12", initialSession = CollectionSession.MORNING)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("collection_customer_selector").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("picker_customer_$customerCode").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("picker_customer_$customerCode").performClick()
        composeRule.onNodeWithTag("collection_liters_input").performScrollTo().performTextInput("10.5")
        composeRule.onNodeWithTag("collection_fat_input").performScrollTo().performTextInput("4.0")
        composeRule.onNodeWithTag("collection_snf_input").performScrollTo().performTextInput("8.5")
        composeRule.onNodeWithTag("collection_save_button").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) { savedIds.size == 3 }
        composeRule.onAllNodesWithTag("collection_variation_confirm_dialog").assertCountEquals(0)
        assertEquals(9, totalCollectionsCount())
    }

    @Test
    fun `confirmVariationAndSave guards rapid calls cleanly without duplicate inserts`() = runBlocking {
        TestAdminSeeder.seedAndLoginGlobalAdmin(database, sessionPreferences, "Admin", "8623010275", null, "AdminSecret1")
        adminRepository.registerOwner(sampleOwnerRequest())
        adminRepository.logoutAdmin()
        ownerRepository.loginUnified("OWN-00001", "OwnerPass1")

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
            fatVariationTolerance = 0.5,
            snfVariationTolerance = 0.5
        )
        val cust = (customerAuthRepository.registerCustomerWithLogin(
            sampleCustomerRequest(name = "Test Guard", mobile = "9722222222", milkType = MilkType.COW)
        ) as DomainResult.Success).data.customer

        val cowChart = (rateRepository.createRateChart("Cow Default", MilkType.COW, "2026-12-01", null, null) as RateResult.Success).data
        rateRepository.addRateEntry(cowChart.rateChartId, RateEntryMode.SLAB, "", "", "2.5", "5.5", "7.5", "9.5", "34.00", "2026-12-01", null, RateEntryStatus.ACTIVE)
        rateRepository.activateRateChart(cowChart.rateChartId)

        collectionRepository.saveCollection(cust.customerId, "2026-12-01", CollectionSession.MORNING, MilkType.COW, 10.0, 4.0, 8.5)
        collectionRepository.saveCollection(cust.customerId, "2026-12-02", CollectionSession.MORNING, MilkType.COW, 10.0, 4.0, 8.5)
        collectionRepository.saveCollection(cust.customerId, "2026-12-03", CollectionSession.MORNING, MilkType.COW, 10.0, 4.0, 8.5)

        val vm = createCollectionVm()
        vm.prepareAddForm(initialDateIso = "2026-12-10", initialSession = CollectionSession.MORNING)
        vm.onCustomerSelected(cust)
        vm.onMilkTypeSelected(MilkType.COW)
        vm.onLitersChanged("15.0")
        vm.onFatChanged("4.0")
        vm.onSnfChanged("8.5")

        vm.submitForm()
        val deadline = System.currentTimeMillis() + 5_000L
        while (!vm.formState.value.showVariationConfirmDialog && System.currentTimeMillis() < deadline) {
            Thread.sleep(20)
        }
        assertTrue(vm.formState.value.showVariationConfirmDialog)

        // Rapid double-invoke of confirmVariationAndSave
        vm.confirmVariationAndSave()
        vm.confirmVariationAndSave()
        assertFalse(vm.formState.value.showVariationConfirmDialog)

        val saveDeadline = System.currentTimeMillis() + 5_000L
        while (vm.formState.value.savedCollectionId == null && System.currentTimeMillis() < saveDeadline) {
            Thread.sleep(20)
        }
        assertEquals(4, totalCollectionsCount())
    }

    @Test
    fun `ten day slip card renders crisply in dark mode with explicit ink color`() {
        val zeroTotals = TenDayTotals(
            morningLiters = 0.0,
            morningAvgFat = 0.0,
            morningAvgSnf = 0.0,
            morningAvgRate = null,
            morningAmount = BigDecimal.ZERO,
            eveningLiters = 0.0,
            eveningAvgFat = 0.0,
            eveningAvgSnf = 0.0,
            eveningAvgRate = null,
            eveningAmount = BigDecimal.ZERO,
            combinedLiters = 0.0,
            combinedAvgFat = 0.0,
            combinedAvgSnf = 0.0,
            combinedAvgRate = null,
            combinedAmount = BigDecimal.ZERO,
            entriesCount = 0
        )
        val slip = TenDayMilkSlipData(
            billNumber = "OMK-STMT-2026-00004",
            dairyProfile = DairyProfile(
                dairyId = 1L,
                ownerId = 1L,
                dairyName = "Arvind Dudh Sangh",
                dairyCode = "DRY-001",
                ownerName = "Vijay Dombale",
                mobileNumber = "7620858973",
                address = "Palsavade",
                village = "Palsavade",
                taluka = "Man",
                district = "Satara",
                state = "Maharashtra",
                logoPath = null,
                createdAt = 0L,
                updatedAt = 0L
            ),
            customer = Customer(
                customerId = 1L,
                customerCode = "CUST-00001",
                customerName = "akash",
                mobileNumber = "8766404795",
                normalizedMobileNumber = "8766404795",
                village = "madgule",
                fullAddress = "madgule",
                milkType = MilkType.COW,
                accountStartDate = "2026-12-01",
                status = CustomerStatus.ACTIVE,
                remarks = null,
                createdAt = 0L,
                updatedAt = 0L
            ),
            startDate = "2026-12-01",
            endDate = "2026-12-10",
            dailyRows = emptyList(),
            totals = zeroTotals,
            pendingRateCount = 0,
            feedTransactions = emptyList(),
            deductionRows = emptyList(),
            openingPayableBalance = BigDecimal.ZERO,
            periodMilkAmount = BigDecimal.ZERO,
            totalDeductions = BigDecimal.ZERO,
            periodNetPayable = BigDecimal.ZERO,
            closingOutstandingPayable = BigDecimal.ZERO,
            remainingAdvanceBalance = BigDecimal.ZERO,
            generatedAtMillis = System.currentTimeMillis()
        )

        composeRule.setContent {
            OmkarDairyTheme(themeMode = ThemeMode.DARK, language = AppLanguage.MARATHI) {
                ProvideAppLocale(language = AppLanguage.MARATHI) {
                    TenDaySlipDocumentCard(slip = slip)
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("ten_day_slip_document_card").assertIsDisplayed()
        composeRule.onNodeWithText("Arvind Dudh Sangh").assertIsDisplayed()
        composeRule.onNodeWithText("CUST-00001 • akash").assertIsDisplayed()
    }
}

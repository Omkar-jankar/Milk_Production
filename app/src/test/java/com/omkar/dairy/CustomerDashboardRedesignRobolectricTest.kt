package com.omkar.dairy

import android.app.Activity
import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.omkar.dairy.data.entity.MilkCollectionEntity
import com.omkar.dairy.data.entity.RecycleBinEntity
import com.omkar.dairy.data.local.KeystoreCryptoManager
import com.omkar.dairy.data.local.OmkarDairyDatabase
import com.omkar.dairy.data.local.SessionPreferences
import com.omkar.dairy.data.rate.RoomRateProvider
import com.omkar.dairy.data.repository.AdminRepositoryImpl
import com.omkar.dairy.data.repository.CustomerAuthRepositoryImpl
import com.omkar.dairy.data.repository.MilkCollectionRepositoryImpl
import com.omkar.dairy.data.repository.OwnerRepositoryImpl
import com.omkar.dairy.data.repository.ReceiptRepositoryImpl
import com.omkar.dairy.domain.model.AccountStatus
import com.omkar.dairy.domain.model.AppLanguage
import com.omkar.dairy.domain.model.AppSettings
import com.omkar.dairy.domain.model.CollectionResult
import com.omkar.dairy.domain.model.CollectionSession
import com.omkar.dairy.domain.model.ConflictResolutionChoice
import com.omkar.dairy.domain.model.CustomerRegistrationRequest
import com.omkar.dairy.domain.model.CustomerStatus
import com.omkar.dairy.domain.model.DomainResult
import com.omkar.dairy.domain.model.MilkType
import com.omkar.dairy.domain.model.OwnerRegistrationRequest
import com.omkar.dairy.domain.model.SubscriptionPaymentStatus
import com.omkar.dairy.domain.model.SubscriptionPlanType
import com.omkar.dairy.domain.model.SyncQueueItem
import com.omkar.dairy.domain.model.SyncRunResult
import com.omkar.dairy.domain.model.SyncStatusSummary
import com.omkar.dairy.domain.repository.SyncRepository
import com.omkar.dairy.presentation.components.ProvideAppLocale
import com.omkar.dairy.presentation.customerportal.CustomerDashboardScreen
import com.omkar.dairy.presentation.customerportal.CustomerDashboardViewModel
import com.omkar.dairy.presentation.customerportal.CustomerMenuGridSection
import com.omkar.dairy.presentation.customerportal.CustomerPortalTab
import com.omkar.dairy.presentation.theme.OmkarDairyTheme
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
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

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CustomerDashboardRedesignRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var context: Context
    private lateinit var database: OmkarDairyDatabase
    private lateinit var sessionPreferences: SessionPreferences
    private lateinit var adminRepository: AdminRepositoryImpl
    private lateinit var ownerRepository: OwnerRepositoryImpl
    private lateinit var customerAuthRepository: CustomerAuthRepositoryImpl
    private lateinit var collectionRepository: MilkCollectionRepositoryImpl
    private lateinit var receiptRepository: ReceiptRepositoryImpl

    private val todayIso = "2026-12-12"
    private val yesterdayIso = "2026-12-11"
    private val tomorrowIso = "2026-12-13"
    private val createdViewModels = mutableListOf<CustomerDashboardViewModel>()

    private fun createTrackedVm(
        syncRepository: SyncRepository? = null,
        today: String = todayIso
    ): CustomerDashboardViewModel {
        return CustomerDashboardViewModel(
            customerAuthRepository = customerAuthRepository,
            syncRepository = syncRepository,
            todayProvider = { today }
        ).also { createdViewModels.add(it) }
    }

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
        val testAdminVerifier = TestAdminCloudAuthVerifier()
        adminRepository = AdminRepositoryImpl(database, sessionPreferences, context, testAdminVerifier)
        ownerRepository = OwnerRepositoryImpl(database, sessionPreferences, testAdminVerifier)
        customerAuthRepository = CustomerAuthRepositoryImpl(database, sessionPreferences, receiptRepository, context)
        collectionRepository = MilkCollectionRepositoryImpl(database, rateProvider, context)
    }

    @After
    fun teardown() {
        createdViewModels.forEach { it.viewModelScope.cancel() }
        createdViewModels.clear()
        database.close()
        File(context.filesDir, "receipts").deleteRecursively()
        Dispatchers.resetMain()
    }

    private fun sampleOwnerRequest(
        name: String,
        mobile: String,
        dairyName: String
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
        name: String = "Jindas Jankar",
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

    private class FakeSyncRepository(
        private val onSync: suspend () -> Unit = {}
    ) : SyncRepository {
        var triggerCount = 0
        private val summaryFlow = MutableStateFlow(SyncStatusSummary())

        override fun observeSyncSummary(): Flow<SyncStatusSummary> = summaryFlow
        override fun observeSyncQueue(limit: Int): Flow<List<SyncQueueItem>> = MutableStateFlow(emptyList())
        override fun observeConflicts(): Flow<List<SyncQueueItem>> = MutableStateFlow(emptyList())
        override suspend fun connectGoogleAccountForSync(activity: Activity): Result<String> = Result.success("ok")
        override suspend fun disconnectSyncAccount() = Unit
        override suspend fun triggerSyncNow(): SyncRunResult {
            triggerCount++
            onSync()
            summaryFlow.value = summaryFlow.value.copy(lastSuccessfulSyncAt = System.currentTimeMillis())
            return SyncRunResult.Completed(syncedCount = 1, failedCount = 0, conflictCount = 0)
        }
        override suspend fun retryFailedSync(): SyncRunResult = triggerSyncNow()
        override suspend fun setAutoSyncEnabled(enabled: Boolean) = Unit
        override suspend fun resolveConflict(
            queueId: Long,
            choice: ConflictResolutionChoice,
            resolutionReason: String
        ): Result<Unit> = Result.success(Unit)
    }

    @Test
    fun `six menu cards render in english and navigate cleanly with back support`() {
        runBlocking {
            TestAdminSeeder.seedAndLoginGlobalAdmin(database, sessionPreferences, "Admin", "8623010275", null, "AdminSecret1")
            adminRepository.registerOwner(sampleOwnerRequest("Owner One", "9811111111", "Arvind Dairy"))
            adminRepository.logoutAdmin()

            ownerRepository.login("9811111111", "OwnerPass1")
            val c1 = (customerAuthRepository.registerCustomerWithLogin(
                sampleCustomerRequest("Jindas Jankar", "9711111111", MilkType.BOTH)
            ) as DomainResult.Success).data.customer
            collectionRepository.saveCollection(
                c1.customerId, todayIso, CollectionSession.MORNING, MilkType.COW, 6.5, 4.0, 8.5
            )
            ownerRepository.logout()
            customerAuthRepository.loginCustomer("9711111111", "CustPass1")
        }

        val vm = createTrackedVm()

        val settingsEn = AppSettings(language = AppLanguage.ENGLISH)
        composeRule.setContent {
            OmkarDairyTheme(language = settingsEn.language) {
                ProvideAppLocale(language = settingsEn.language) {
                    CustomerDashboardScreen(
                        viewModel = vm,
                        settings = settingsEn,
                        onLoggedOut = {}
                    )
                }
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            !vm.uiState.value.isLoading
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("customer_menu_grid_section").performScrollTo().assertIsDisplayed()
        listOf(
            "Milk Collection",
            "Payment",
            "Self Expense",
            "Self Advance",
            "Statement Slip",
            "Self Info"
        ).forEach { label ->
            composeRule.onNodeWithText(label).performScrollTo().assertIsDisplayed()
        }

        val cardToSection = listOf(
            "customer_menu_card_milk_collection" to "customer_portal_milk_section",
            "customer_menu_card_payment" to "customer_portal_payments_section",
            "customer_menu_card_self_expense" to "customer_portal_self_expense_section",
            "customer_menu_card_self_advance" to "customer_portal_advance_section",
            "customer_menu_card_statement_slip" to "customer_portal_statements_section",
            "customer_menu_card_self_info" to "customer_portal_profile_section"
        )
        cardToSection.forEach { (cardTag, sectionTag) ->
            composeRule.onNodeWithTag(cardTag).performScrollTo().performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag(sectionTag).assertIsDisplayed()
            composeRule.onNodeWithTag("customer_dashboard_back_button").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("customer_cow_summary_card").assertIsDisplayed()
        }
    }

    @Test
    fun `marathi labels selected badge and responsive 2 column mobile vs 3 column wide menu grid layout`() {
        var activeLang by mutableStateOf(AppLanguage.MARATHI)
        var containerWidth by mutableStateOf(360.dp)
        var selectedTab by mutableStateOf(CustomerPortalTab.SELF_EXPENSE)

        composeRule.setContent {
            OmkarDairyTheme(language = activeLang) {
                ProvideAppLocale(language = activeLang) {
                    Box(modifier = Modifier.requiredWidth(containerWidth)) {
                        CustomerMenuGridSection(
                            selectedTab = selectedTab,
                            onSelectTab = { selectedTab = it }
                        )
                    }
                }
            }
        }

        listOf(
            "दूध संकलन",
            "पेमेंट",
            "स्वतःचा खर्च",
            "उचल / Advance",
            "स्टेटमेंट स्लिप",
            "माझी माहिती"
        ).forEach { mrLabel ->
            composeRule.onNodeWithText(mrLabel).assertIsDisplayed()
        }
        composeRule.onNodeWithText("सक्रिय").assertIsDisplayed()

        // Measure 2-column compact phone layout (360.dp)
        val c1Top2Col = composeRule.onNodeWithTag("customer_menu_card_milk_collection")
            .fetchSemanticsNode().boundsInRoot.top
        val c2Top2Col = composeRule.onNodeWithTag("customer_menu_card_payment")
            .fetchSemanticsNode().boundsInRoot.top
        val c3Top2Col = composeRule.onNodeWithTag("customer_menu_card_self_expense")
            .fetchSemanticsNode().boundsInRoot.top
        assertEquals(c1Top2Col, c2Top2Col, 2f)
        assertTrue("3rd card must wrap to row 2 on 360dp phone width", c3Top2Col > c1Top2Col + 40f)

        // Switch dynamically to 720.dp tablet width & English labels -> 3 columns x 2 rows
        composeRule.runOnUiThread {
            activeLang = AppLanguage.ENGLISH
            containerWidth = 720.dp
        }
        composeRule.waitForIdle()

        val c1Top3Col = composeRule.onNodeWithTag("customer_menu_card_milk_collection")
            .fetchSemanticsNode().boundsInRoot.top
        val c2Top3Col = composeRule.onNodeWithTag("customer_menu_card_payment")
            .fetchSemanticsNode().boundsInRoot.top
        val c3Top3Col = composeRule.onNodeWithTag("customer_menu_card_self_expense")
            .fetchSemanticsNode().boundsInRoot.top
        val c4Top3Col = composeRule.onNodeWithTag("customer_menu_card_self_advance")
            .fetchSemanticsNode().boundsInRoot.top
        assertEquals(c1Top3Col, c2Top3Col, 2f)
        assertEquals(c1Top3Col, c3Top3Col, 2f)
        assertTrue("4th card must start row 2 on 720dp tablet width", c4Top3Col > c1Top3Col + 40f)
    }

    @Test
    fun `today dashboard displays accurate cow buffalo totals filters by date and resets to today`() {
        runBlocking {
            TestAdminSeeder.seedAndLoginGlobalAdmin(database, sessionPreferences, "Admin", "8623010275", null, "AdminSecret1")
            adminRepository.registerOwner(sampleOwnerRequest("Owner One", "9811111111", "Omkar Dairy"))
            adminRepository.logoutAdmin()

            ownerRepository.login("9811111111", "OwnerPass1")
            val c1 = (customerAuthRepository.registerCustomerWithLogin(
                sampleCustomerRequest("Jindas Jankar", "9711111111", MilkType.BOTH)
            ) as DomainResult.Success).data.customer

            // Today: Cow Morning 5.0 + Cow Evening 3.0 = 8.0 L; Buffalo Morning 4.5 + Evening 2.5 = 7.0 L; Total = 15.0 L
            assertTrue(collectionRepository.saveCollection(c1.customerId, todayIso, CollectionSession.MORNING, MilkType.COW, 5.0, 4.0, 8.5) is CollectionResult.Success)
            assertTrue(collectionRepository.saveCollection(c1.customerId, todayIso, CollectionSession.EVENING, MilkType.COW, 3.0, 4.1, 8.5) is CollectionResult.Success)
            assertTrue(collectionRepository.saveCollection(c1.customerId, todayIso, CollectionSession.MORNING, MilkType.BUFFALO, 4.5, 6.5, 9.0) is CollectionResult.Success)
            assertTrue(collectionRepository.saveCollection(c1.customerId, todayIso, CollectionSession.EVENING, MilkType.BUFFALO, 2.5, 6.8, 9.1) is CollectionResult.Success)

            // Yesterday: Cow Morning 10.0 L (excluded from Today)
            assertTrue(collectionRepository.saveCollection(c1.customerId, yesterdayIso, CollectionSession.MORNING, MilkType.COW, 10.0, 3.9, 8.4) is CollectionResult.Success)

            // Tomorrow (edge date with today's createdAt timestamp to prove date filter uses collectionDate, not createdAt)
            database.milkCollectionDao().insert(
                MilkCollectionEntity(
                    customerId = c1.customerId,
                    customerCodeSnapshot = c1.customerCode,
                    customerNameSnapshot = c1.customerName,
                    mobileNumberSnapshot = c1.mobileNumber,
                    collectionDate = tomorrowIso,
                    session = CollectionSession.MORNING.name,
                    milkType = MilkType.COW.name,
                    liters = 99.0,
                    fat = 4.0,
                    snf = 8.5,
                    rateStatus = "PENDING",
                    createdAt = System.currentTimeMillis(),
                    modifiedAt = System.currentTimeMillis()
                )
            )
            ownerRepository.logout()
            customerAuthRepository.loginCustomer("9711111111", "CustPass1")
        }

        val vm = createTrackedVm()

        val settingsEn = AppSettings(language = AppLanguage.ENGLISH)
        composeRule.setContent {
            OmkarDairyTheme(language = settingsEn.language) {
                ProvideAppLocale(language = settingsEn.language) {
                    CustomerDashboardScreen(viewModel = vm, settings = settingsEn, onLoggedOut = {})
                }
            }
        }
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            !vm.uiState.value.isLoading
        }
        composeRule.waitForIdle()

        val todayState = vm.uiState.value
        assertEquals(todayIso, todayState.selectedDateIso)
        assertTrue(todayState.dateMilkSummary.isToday)
        assertEquals(5.0, todayState.dateMilkSummary.cowMorningLiters, 0.001)
        assertEquals(3.0, todayState.dateMilkSummary.cowEveningLiters, 0.001)
        assertEquals(8.0, todayState.dateMilkSummary.cowTotalLiters, 0.001)
        assertEquals(4.5, todayState.dateMilkSummary.buffaloMorningLiters, 0.001)
        assertEquals(2.5, todayState.dateMilkSummary.buffaloEveningLiters, 0.001)
        assertEquals(7.0, todayState.dateMilkSummary.buffaloTotalLiters, 0.001)
        assertEquals(15.0, todayState.dateMilkSummary.totalMilkLiters, 0.001)
        assertEquals(2, todayState.dateMilkSummary.cowEntries.size)
        assertEquals(2, todayState.dateMilkSummary.buffaloEntries.size)

        composeRule.onNodeWithTag("customer_cow_summary_card").performScrollTo()
        composeRule.onNode(
            hasTestTag("customer_cow_summary_card") and hasAnyDescendant(hasText("8.00 L"))
        ).assertIsDisplayed()
        composeRule.onNodeWithTag("customer_buffalo_summary_card").performScrollTo()
        composeRule.onNode(
            hasTestTag("customer_buffalo_summary_card") and hasAnyDescendant(hasText("7.00 L"))
        ).assertIsDisplayed()
        composeRule.onNodeWithTag("customer_overall_summary_card").performScrollTo()
        composeRule.onNode(
            hasTestTag("customer_overall_summary_card") and hasAnyDescendant(hasText("15.00 L"))
        ).assertIsDisplayed()

        // Select yesterday -> shows ONLY 10.00 L Cow, 0.00 L Buffalo
        vm.selectDate(yesterdayIso)
        composeRule.waitForIdle()
        val yState = vm.uiState.value
        assertEquals(yesterdayIso, yState.selectedDateIso)
        assertFalse(yState.dateMilkSummary.isToday)
        assertEquals(10.0, yState.dateMilkSummary.cowTotalLiters, 0.001)
        assertEquals(0.0, yState.dateMilkSummary.buffaloTotalLiters, 0.001)
        assertEquals(10.0, yState.dateMilkSummary.totalMilkLiters, 0.001)

        // Tap Today button -> restores Today
        composeRule.onNodeWithTag("customer_today_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(todayIso, vm.uiState.value.selectedDateIso)
        assertEquals(15.0, vm.uiState.value.dateMilkSummary.totalMilkLiters, 0.001)

        // Reopening dashboard resets to Today
        vm.selectDate(yesterdayIso)
        vm.resetToTodayOnOpen()
        composeRule.waitForIdle()
        assertEquals(todayIso, vm.uiState.value.selectedDateIso)
        assertEquals(CustomerPortalTab.OVERVIEW, vm.uiState.value.selectedTab)
    }

    @Test
    fun `empty today dashboard shows exact bilingual messages without misleading totals`() {
        runBlocking {
            TestAdminSeeder.seedAndLoginGlobalAdmin(database, sessionPreferences, "Admin", "8623010275", null, "AdminSecret1")
            adminRepository.registerOwner(sampleOwnerRequest("Owner One", "9811111111", "Omkar Dairy"))
            adminRepository.logoutAdmin()

            ownerRepository.login("9811111111", "OwnerPass1")
            customerAuthRepository.registerCustomerWithLogin(
                sampleCustomerRequest("Jindas Jankar", "9711111111", MilkType.BOTH)
            )
            ownerRepository.logout()
            customerAuthRepository.loginCustomer("9711111111", "CustPass1")
        }

        val emptyDateVm = createTrackedVm(today = "2026-12-20")
        var currentLang by mutableStateOf(AppLanguage.ENGLISH)

        composeRule.setContent {
            OmkarDairyTheme(language = currentLang) {
                ProvideAppLocale(language = currentLang) {
                    CustomerDashboardScreen(
                        viewModel = emptyDateVm,
                        settings = AppSettings(language = currentLang),
                        onLoggedOut = {}
                    )
                }
            }
        }
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            !emptyDateVm.uiState.value.isLoading
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("customer_today_empty_card").performScrollTo()
        composeRule.onNode(
            hasTestTag("customer_today_empty_card") and hasAnyDescendant(hasText("No milk collection recorded today."))
        ).assertIsDisplayed()
        composeRule.onNodeWithTag("customer_overall_summary_card").performScrollTo()
        composeRule.onNode(
            hasTestTag("customer_overall_summary_card") and hasAnyDescendant(hasText("0.00 L"))
        ).assertIsDisplayed()

        // Switch dynamically to Marathi -> verify exact Marathi empty text
        composeRule.runOnUiThread { currentLang = AppLanguage.MARATHI }
        composeRule.waitForIdle()

        composeRule.onNode(
            hasTestTag("customer_today_empty_card") and hasAnyDescendant(hasText("आजची दूध नोंद उपलब्ध नाही."))
        ).assertIsDisplayed()
    }

    @Test
    fun `excludes deleted reversed recycle bin duplicates enforces tenant isolation and preserves selected date on refresh`() = runBlocking {
        TestAdminSeeder.seedAndLoginGlobalAdmin(database, sessionPreferences, "Admin", "8623010275", null, "AdminSecret1")
        adminRepository.registerOwner(sampleOwnerRequest("Owner One", "9811111111", "Dairy One"))
        adminRepository.registerOwner(sampleOwnerRequest("Owner Two", "9822222222", "Dairy Two"))
        adminRepository.logoutAdmin()

        // Dairy 1 customers: A & B
        ownerRepository.login("9811111111", "OwnerPass1")
        val custA = (customerAuthRepository.registerCustomerWithLogin(
            sampleCustomerRequest("Customer A", "9711111111", MilkType.BOTH)
        ) as DomainResult.Success).data.customer
        val custB = (customerAuthRepository.registerCustomerWithLogin(
            sampleCustomerRequest("Customer B", "9722222222", MilkType.BOTH)
        ) as DomainResult.Success).data.customer

        val validCow = (collectionRepository.saveCollection(
            custA.customerId, todayIso, CollectionSession.MORNING, MilkType.COW, 5.0, 4.0, 8.5
        ) as CollectionResult.Success).data
        val softDeletedEntry = (collectionRepository.saveCollection(
            custA.customerId, todayIso, CollectionSession.EVENING, MilkType.COW, 6.0, 4.0, 8.5
        ) as CollectionResult.Success).data
        val reversedEntry = (collectionRepository.saveCollection(
            custA.customerId, todayIso, CollectionSession.MORNING, MilkType.BUFFALO, 4.0, 6.5, 9.0
        ) as CollectionResult.Success).data
        val recycledEntry = (collectionRepository.saveCollection(
            custA.customerId, todayIso, CollectionSession.EVENING, MilkType.BUFFALO, 7.0, 6.8, 9.1
        ) as CollectionResult.Success).data

        // Mark one deleted, one reversed, and one active in Recycle Bin (IN_BIN)
        val softDeletedRow = database.milkCollectionDao().getById(softDeletedEntry.collectionId)!!
        database.milkCollectionDao().update(softDeletedRow.copy(isDeleted = true))

        val reversedRow = database.milkCollectionDao().getById(reversedEntry.collectionId)!!
        database.milkCollectionDao().update(reversedRow.copy(isReversed = true))

        database.recycleBinDao().insert(
            RecycleBinEntity(
                recycleUuid = "rb-test-1",
                category = "MILK_COLLECTION",
                entityTable = "milk_collections",
                originalRecordId = recycledEntry.collectionId,
                recordCodeOrKey = "MC-${recycledEntry.collectionId}",
                displayTitle = "Recycled Milk Entry",
                displaySubtitle = "Should be excluded",
                snapshotJson = "{}",
                deletedAt = System.currentTimeMillis(),
                deletedDate = todayIso,
                deletedTime = "10:00",
                deletedBy = "Owner",
                status = "IN_BIN"
            )
        )

        // Insert a duplicate synced row for validCow (same syncUuid and same date/session/milkType)
        val validRow = database.milkCollectionDao().getById(validCow.collectionId)!!
        database.milkCollectionDao().insert(
            validRow.copy(
                collectionId = 0L,
                liters = 5.0,
                recordVersion = validRow.recordVersion + 1,
                modifiedAt = validRow.modifiedAt + 1_000L
            )
        )

        // Customer B collection in same Dairy 1
        collectionRepository.saveCollection(
            custB.customerId, todayIso, CollectionSession.MORNING, MilkType.COW, 20.0, 4.0, 8.5
        )
        ownerRepository.logout()

        // Dairy 2 customer collection
        ownerRepository.login("9822222222", "OwnerPass1")
        val custD2 = (customerAuthRepository.registerCustomerWithLogin(
            sampleCustomerRequest("Dairy2 Cust", "9733333333", MilkType.COW)
        ) as DomainResult.Success).data.customer
        collectionRepository.saveCollection(
            custD2.customerId, todayIso, CollectionSession.MORNING, MilkType.COW, 30.0, 4.0, 8.5
        )
        ownerRepository.logout()

        // Log in as Customer A -> must see ONLY 1 deduplicated valid entry (5.0 L), excluding deleted/reversed/IN_BIN/Customer B/Dairy 2
        assertTrue(customerAuthRepository.loginCustomer("9711111111", "CustPass1") is DomainResult.Success)
        val filtered = customerAuthRepository.observeMyMilkCollections().first()
        assertEquals(1, filtered.size)
        assertEquals(5.0, filtered.first().liters, 0.001)
        assertEquals(custA.customerId, filtered.first().customerId)

        // Financial summary must also reflect only the deduplicated 5.0 L valid entry
        val summary = customerAuthRepository.observeMyFinancialSummary().first()!!
        assertEquals(validCow.totalAmount ?: BigDecimal.ZERO.setScale(2), summary.totalMilkAmount)

        // Manual / reconnect sync preserves selectedDateIso while pulling newly synced Room records
        val fakeSync = FakeSyncRepository(
            onSync = {
                database.milkCollectionDao().insert(
                    MilkCollectionEntity(
                        customerId = custA.customerId,
                        customerCodeSnapshot = custA.customerCode,
                        customerNameSnapshot = custA.customerName,
                        mobileNumberSnapshot = custA.mobileNumber,
                        collectionDate = yesterdayIso,
                        session = CollectionSession.MORNING.name,
                        milkType = MilkType.COW.name,
                        liters = 3.5,
                        fat = 4.0,
                        snf = 8.5,
                        rateStatus = "PENDING",
                        createdAt = System.currentTimeMillis(),
                        modifiedAt = System.currentTimeMillis()
                    )
                )
            }
        )
        val vm = createTrackedVm(syncRepository = fakeSync)
        vm.selectDate(yesterdayIso)
        vm.triggerManualRefresh()
        val syncedState = vm.uiState.first { state ->
            !state.isLoading && state.collections.any { it.collectionDate == yesterdayIso }
        }
        assertEquals(1, fakeSync.triggerCount)
        assertEquals(yesterdayIso, syncedState.selectedDateIso)
        assertEquals(3.5, syncedState.dateMilkSummary.cowTotalLiters, 0.001)

        // Mismatched tenant session check: tamper session dairyId -> must block access (empty list)
        val currentSession = sessionPreferences.getSessionState()
        sessionPreferences.startCustomerSession(
            customerId = custA.customerId,
            ownerId = currentSession.ownerId!!,
            dairyId = currentSession.dairyId!! + 999L,
            sessionVersion = currentSession.sessionVersion,
            nowMillis = System.currentTimeMillis(),
            sessionId = currentSession.sessionId ?: "tampered"
        )
        assertTrue(customerAuthRepository.observeMyMilkCollections().first().isEmpty())
    }
}

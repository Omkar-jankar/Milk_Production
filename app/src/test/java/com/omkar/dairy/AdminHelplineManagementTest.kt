package com.omkar.dairy

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.omkar.dairy.data.local.HelplinePreferences
import com.omkar.dairy.data.local.KeystoreCryptoManager
import com.omkar.dairy.data.local.OmkarDairyDatabase
import com.omkar.dairy.data.local.SessionPreferences
import com.omkar.dairy.data.repository.AdminRepositoryImpl
import com.omkar.dairy.data.repository.CustomerAuthRepositoryImpl
import com.omkar.dairy.data.repository.HelplineConfigRepositoryImpl
import com.omkar.dairy.data.repository.OwnerRepositoryImpl
import com.omkar.dairy.domain.model.AccountStatus
import com.omkar.dairy.domain.model.AppLanguage
import com.omkar.dairy.domain.model.AuthError
import com.omkar.dairy.domain.model.CustomerPortalProfile
import com.omkar.dairy.domain.model.CustomerRegistrationRequest
import com.omkar.dairy.domain.model.CustomerStatus
import com.omkar.dairy.domain.model.DomainResult
import com.omkar.dairy.domain.model.MilkType
import com.omkar.dairy.domain.model.OwnerRegistrationRequest
import com.omkar.dairy.domain.model.SubscriptionPaymentStatus
import com.omkar.dairy.domain.model.SubscriptionPlanType
import com.omkar.dairy.domain.model.ThemeMode
import com.omkar.dairy.presentation.admin.AdminViewModel
import com.omkar.dairy.presentation.components.ProvideAppLocale
import com.omkar.dairy.presentation.customerportal.CustomerProfileSection
import com.omkar.dairy.presentation.helper.AppHelperScreen
import com.omkar.dairy.presentation.theme.OmkarDairyTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AdminHelplineManagementTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var context: Context
    private lateinit var db: OmkarDairyDatabase
    private lateinit var sessionPrefs: SessionPreferences
    private lateinit var helplinePrefs: HelplinePreferences
    private lateinit var adminRepo: AdminRepositoryImpl
    private lateinit var ownerRepo: OwnerRepositoryImpl
    private lateinit var customerAuthRepo: CustomerAuthRepositoryImpl
    private lateinit var helplineRepo: HelplineConfigRepositoryImpl

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, OmkarDairyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        sessionPrefs = SessionPreferences(context, KeystoreCryptoManager())
        helplinePrefs = HelplinePreferences(context)
        runBlocking {
            sessionPrefs.clearSession()
            helplinePrefs.clearHelpline()
        }
        val testAdminVerifier = TestAdminCloudAuthVerifier()
        adminRepo = AdminRepositoryImpl(db, sessionPrefs, context, testAdminVerifier)
        ownerRepo = OwnerRepositoryImpl(db, sessionPrefs, testAdminVerifier)
        customerAuthRepo = CustomerAuthRepositoryImpl(db, sessionPrefs, context = context)
        helplineRepo = HelplineConfigRepositoryImpl(db, sessionPrefs, helplinePrefs, context, testAdminVerifier)
    }

    @After
    fun tearDown() {
        runBlocking {
            helplinePrefs.clearHelpline()
            sessionPrefs.clearSession()
        }
        db.close()
        Dispatchers.resetMain()
    }

    private suspend fun setupAdminOwnerCustomer(): Triple<String, String, String> {
        val adminMobile = "9000000001"
        val ownerMobile = "9000000002"
        val custMobile = "9000000003"
        val adminRes = TestAdminSeeder.seedAndLoginGlobalAdmin(db, sessionPrefs, "Test Admin", adminMobile, null, "AdminPass1")
        assertTrue(adminRes is DomainResult.Success<*>)
        val regOwner = adminRepo.registerOwner(
            OwnerRegistrationRequest(
                ownerName = "Test Owner",
                mobileNumber = ownerMobile,
                alternateMobile = null,
                email = null,
                fullAddress = "Main Road",
                village = "TestVillage",
                taluka = "TestTaluka",
                district = "Pune",
                state = "Maharashtra",
                dairyName = "Test Dairy",
                dairyCode = "TD01",
                dairyContactNumber = ownerMobile,
                password = "OwnerPass1",
                initialStatus = AccountStatus.ACTIVE,
                planType = SubscriptionPlanType.MONTHLY,
                validFrom = "2026-01-01",
                validTill = "2026-12-31",
                paymentStatus = SubscriptionPaymentStatus.PAID
            )
        )
        assertTrue(regOwner is DomainResult.Success<*>)
        adminRepo.logoutAdmin()
        assertTrue(ownerRepo.loginUnified(ownerMobile, "OwnerPass1") is DomainResult.Success<*>)
        val addCust = customerAuthRepo.registerCustomerWithLogin(
            CustomerRegistrationRequest(
                customerName = "Test Farmer",
                mobileNumber = custMobile,
                fullAddress = "Ward 1",
                village = "TestVillage",
                milkType = MilkType.COW,
                password = "CustPass1",
                status = CustomerStatus.ACTIVE,
                accountStartDate = "2026-01-01",
                remarks = null
            )
        )
        assertTrue(addCust is DomainResult.Success<*>)
        ownerRepo.logout()
        return Triple(adminMobile, ownerMobile, custMobile)
    }

    @Test
    fun helpline_emptyByDefault_andRejectsUnauthorizedWrites() = runBlocking {
        // 1. Unconfigured initially — zero hardcoded default
        assertNull(helplineRepo.getHelpline())
        assertNull(helplineRepo.observeHelpline().first())

        val (adminMobile, ownerMobile, custMobile) = setupAdminOwnerCustomer()

        // 2. Logged-out cannot add
        val anonSave = helplineRepo.saveHelpline("9876543210")
        assertEquals(DomainResult.Failure(AuthError.UNAUTHORIZED_ADMIN_ACCESS), anonSave)
        assertNull(helplineRepo.getHelpline())

        // 3. Global Admin adds normalized number (+91 and formatting stripped)
        assertTrue(adminRepo.loginAdmin(adminMobile, "AdminPass1") is DomainResult.Success<*>)
        val addRes = helplineRepo.saveHelpline("+91 98765-43210")
        assertTrue(addRes is DomainResult.Success<*>)
        assertEquals("9876543210", (addRes as DomainResult.Success).data.number)
        assertEquals("9876543210", helplineRepo.getHelpline()?.number)

        // 4. Verify audit trail recorded HELPLINE_ADDED
        val adminLogsAfterAdd = db.adminAuditLogDao().observeRecentLogs(20).first()
        assertTrue(
            adminLogsAfterAdd.any {
                it.action == HelplineConfigRepositoryImpl.AUDIT_ACTION_ADDED &&
                    it.details.contains("9876543210")
            }
        )

        // 5. Invalid numbers rejected
        assertEquals(
            DomainResult.Failure(AuthError.INVALID_INPUT),
            helplineRepo.saveHelpline("12345")
        )
        assertEquals(
            DomainResult.Failure(AuthError.INVALID_INPUT),
            helplineRepo.saveHelpline("5123456789")
        )
        assertEquals("9876543210", helplineRepo.getHelpline()?.number)

        // 6. Owner has read-only access and is blocked from update/delete
        adminRepo.logoutAdmin()
        assertTrue(ownerRepo.loginUnified(ownerMobile, "OwnerPass1") is DomainResult.Success<*>)
        assertEquals("9876543210", helplineRepo.getHelpline()?.number)
        assertEquals(
            DomainResult.Failure(AuthError.UNAUTHORIZED_ADMIN_ACCESS),
            helplineRepo.saveHelpline("9123456789")
        )
        assertEquals(
            DomainResult.Failure(AuthError.UNAUTHORIZED_ADMIN_ACCESS),
            helplineRepo.deleteHelpline()
        )
        assertEquals("9876543210", helplineRepo.getHelpline()?.number)

        // 7. Customer has read-only access and is blocked from update/delete
        ownerRepo.logout()
        assertTrue(customerAuthRepo.loginCustomer(custMobile, "CustPass1") is DomainResult.Success<*>)
        assertEquals("9876543210", helplineRepo.getHelpline()?.number)
        assertEquals(
            DomainResult.Failure(AuthError.UNAUTHORIZED_ADMIN_ACCESS),
            helplineRepo.saveHelpline("9988776655")
        )
        assertEquals(
            DomainResult.Failure(AuthError.UNAUTHORIZED_ADMIN_ACCESS),
            helplineRepo.deleteHelpline()
        )
        assertEquals("9876543210", helplineRepo.getHelpline()?.number)

        // 8. Admin updates and deletes with audit trail entries
        customerAuthRepo.logoutCustomer()
        assertTrue(adminRepo.loginAdmin(adminMobile, "AdminPass1") is DomainResult.Success<*>)
        val updateRes = helplineRepo.saveHelpline("09123456789")
        assertTrue(updateRes is DomainResult.Success<*>)
        assertEquals("9123456789", helplineRepo.getHelpline()?.number)

        val deleteRes = helplineRepo.deleteHelpline()
        assertTrue(deleteRes is DomainResult.Success<*>)
        assertNull(helplineRepo.getHelpline())

        val logs = db.adminAuditLogDao().observeRecentLogs(20).first()
        assertTrue(
            logs.any {
                it.action == HelplineConfigRepositoryImpl.AUDIT_ACTION_UPDATED &&
                    it.details.contains("9876543210") &&
                    it.details.contains("9123456789")
            }
        )
        assertTrue(
            logs.any {
                it.action == HelplineConfigRepositoryImpl.AUDIT_ACTION_DELETED &&
                    it.details.contains("9123456789")
            }
        )
        val historyLogs = db.auditHistoryDao().observeAllAudits(20).first()
        assertTrue(historyLogs.count { it.recordId == "HELPLINE" } >= 3)
    }

    @Test
    fun adminViewModel_requiresConfirmationBeforeReplaceAndDelete() = runBlocking {
        val (adminMobile, _, _) = setupAdminOwnerCustomer()
        assertTrue(adminRepo.loginAdmin(adminMobile, "AdminPass1") is DomainResult.Success<*>)

        val vm = AdminViewModel(adminRepo, helplineRepo)
        val collectJob = launch(Dispatchers.Unconfined) { vm.helplineConfig.collect {} }
        try {
            // Add first number (no replace confirmation needed when empty)
            vm.openAddHelplineDialog()
            vm.onHelplineInputChange("+91 9876543210")
            vm.submitHelplineInput()
            var retries = 0
            while ((helplineRepo.getHelpline()?.number != "9876543210" ||
                    vm.helplineConfig.value?.number != "9876543210") && retries < 80
            ) {
                testDispatcher.scheduler.advanceUntilIdle()
                Thread.sleep(25)
                retries++
            }
            assertEquals("9876543210", helplineRepo.getHelpline()?.number)
            assertEquals("9876543210", vm.helplineConfig.value?.number)
            assertNull(vm.helplineDialogState.value.pendingReplaceNumber)

            // Replacing an existing number must require confirmation (no immediate mutation)
            vm.openEditHelplineDialog()
            vm.onHelplineInputChange("09123456789")
            vm.submitHelplineInput()
            assertEquals("9123456789", vm.helplineDialogState.value.pendingReplaceNumber)
            assertEquals("9876543210", helplineRepo.getHelpline()?.number)

            vm.confirmReplaceHelpline()
            retries = 0
            while ((helplineRepo.getHelpline()?.number != "9123456789" ||
                    vm.helplineConfig.value?.number != "9123456789") && retries < 80
            ) {
                testDispatcher.scheduler.advanceUntilIdle()
                Thread.sleep(25)
                retries++
            }
            assertEquals("9123456789", helplineRepo.getHelpline()?.number)
            assertEquals("9123456789", vm.helplineConfig.value?.number)

            // Deleting an existing number must require confirmation (no immediate mutation)
            vm.openDeleteHelplineDialog()
            assertTrue(vm.helplineDialogState.value.showDeleteConfirmDialog)
            assertEquals("9123456789", helplineRepo.getHelpline()?.number)

            vm.confirmDeleteHelpline()
            retries = 0
            while ((helplineRepo.getHelpline() != null || vm.helplineConfig.value != null) && retries < 80) {
                testDispatcher.scheduler.advanceUntilIdle()
                Thread.sleep(25)
                retries++
            }
            assertNull(helplineRepo.getHelpline())
            assertNull(vm.helplineConfig.value)

            // Revoked admin session blocks direct save even if VM is invoked
            val sessionId = sessionPrefs.getSessionState().sessionId
            assertNotNull(sessionId)
            db.phase15SecurityDao().revokeSessionById(sessionId!!, System.currentTimeMillis(), "Test revoke")
            assertEquals(
                DomainResult.Failure(AuthError.UNAUTHORIZED_ADMIN_ACCESS),
                helplineRepo.saveHelpline("9988776655")
            )
            assertNull(helplineRepo.getHelpline())
        } finally {
            collectJob.cancel()
        }
    }

    @Test
    fun appHelperScreen_unconfigured_hidesCallAndAdminControls() {
        composeRule.setContent {
            ProvideAppLocale(language = AppLanguage.ENGLISH) {
                OmkarDairyTheme(themeMode = ThemeMode.LIGHT) {
                    AppHelperScreen(
                        onBack = {},
                        onOpenFeature = {},
                        helplineNumber = null
                    )
                }
            }
        }
        composeRule.onNodeWithTag("helper_helpline_not_configured_text").performScrollTo().assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithTag("helper_helpline_call_button").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithTag("helper_helpline_copy_button").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithTag("admin_helpline_add_button").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithTag("admin_helpline_edit_button").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithTag("admin_helpline_delete_button").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun appHelperScreen_configured_showsCallAndCopyOnly_noAdminControls() {
        composeRule.setContent {
            ProvideAppLocale(language = AppLanguage.ENGLISH) {
                OmkarDairyTheme(themeMode = ThemeMode.LIGHT) {
                    AppHelperScreen(
                        onBack = {},
                        onOpenFeature = {},
                        helplineNumber = "9876543210"
                    )
                }
            }
        }
        composeRule.onNodeWithText("9876543210").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("helper_helpline_call_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("helper_helpline_copy_button").performScrollTo().assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithTag("admin_helpline_edit_button").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithTag("admin_helpline_delete_button").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun customerProfileSection_unconfigured_hidesCallAndAdminControls() = runBlocking {
        val (_, _, custMobile) = setupAdminOwnerCustomer()
        assertTrue(customerAuthRepo.loginCustomer(custMobile, "CustPass1") is DomainResult.Success<*>)
        val profile: CustomerPortalProfile? = customerAuthRepo.observeMyPortalProfile().first()
        assertNotNull(profile)

        composeRule.setContent {
            ProvideAppLocale(language = AppLanguage.ENGLISH) {
                OmkarDairyTheme(themeMode = ThemeMode.LIGHT) {
                    Box(modifier = Modifier.verticalScroll(rememberScrollState())) {
                        CustomerProfileSection(
                            profile = profile,
                            langCode = "en",
                            onRequestLogout = {},
                            helplineNumber = null
                        )
                    }
                }
            }
        }
        composeRule.onNodeWithTag("customer_helpline_not_configured_text").performScrollTo().assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithTag("customer_helpline_call_button").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithTag("customer_helpline_copy_button").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithTag("admin_helpline_add_button").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithTag("admin_helpline_edit_button").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithTag("admin_helpline_delete_button").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun customerProfileSection_configured_readOnly_showsNumberAndCall() = runBlocking {
        val (_, _, custMobile) = setupAdminOwnerCustomer()
        assertTrue(customerAuthRepo.loginCustomer(custMobile, "CustPass1") is DomainResult.Success<*>)
        val profile: CustomerPortalProfile? = customerAuthRepo.observeMyPortalProfile().first()
        assertNotNull(profile)

        composeRule.setContent {
            ProvideAppLocale(language = AppLanguage.ENGLISH) {
                OmkarDairyTheme(themeMode = ThemeMode.LIGHT) {
                    Box(modifier = Modifier.verticalScroll(rememberScrollState())) {
                        CustomerProfileSection(
                            profile = profile,
                            langCode = "en",
                            onRequestLogout = {},
                            helplineNumber = "9876543210"
                        )
                    }
                }
            }
        }
        composeRule.onNodeWithText("9876543210").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("customer_helpline_call_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("customer_helpline_copy_button").performScrollTo().assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithTag("admin_helpline_edit_button").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithTag("admin_helpline_delete_button").fetchSemanticsNodes().isEmpty())
    }
}

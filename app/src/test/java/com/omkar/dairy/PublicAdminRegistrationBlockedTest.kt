package com.omkar.dairy

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.R
import com.omkar.dairy.data.local.KeystoreCryptoManager
import com.omkar.dairy.data.local.OmkarDairyDatabase
import com.omkar.dairy.data.local.SessionPreferences
import com.omkar.dairy.data.repository.AdminRepositoryImpl
import com.omkar.dairy.data.repository.CustomerAuthRepositoryImpl
import com.omkar.dairy.data.repository.DairyProfileRepositoryImpl
import com.omkar.dairy.data.repository.OwnerRepositoryImpl
import com.omkar.dairy.domain.model.AccountStatus
import com.omkar.dairy.domain.model.AppLanguage
import com.omkar.dairy.domain.model.AuthError
import com.omkar.dairy.domain.model.CustomerRegistrationRequest
import com.omkar.dairy.domain.model.CustomerStatus
import com.omkar.dairy.domain.model.DomainResult
import com.omkar.dairy.domain.model.MilkType
import com.omkar.dairy.domain.model.OwnerRegistrationRequest
import com.omkar.dairy.domain.model.SubscriptionPaymentStatus
import com.omkar.dairy.domain.model.SubscriptionPlanType
import com.omkar.dairy.domain.model.ThemeMode
import com.omkar.dairy.domain.model.UnifiedLoginOutcome
import com.omkar.dairy.presentation.admin.AdminLoginScreen
import com.omkar.dairy.presentation.admin.AdminSetupScreen
import com.omkar.dairy.presentation.admin.AdminViewModel
import com.omkar.dairy.presentation.auth.AuthViewModel
import com.omkar.dairy.presentation.auth.OwnerLoginScreen
import com.omkar.dairy.presentation.components.ProvideAppLocale
import com.omkar.dairy.presentation.theme.OmkarDairyTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PublicAdminRegistrationBlockedTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var context: Context
    private lateinit var db: OmkarDairyDatabase
    private lateinit var sessionPrefs: SessionPreferences
    private lateinit var testAdminVerifier: TestAdminCloudAuthVerifier
    private lateinit var adminRepo: AdminRepositoryImpl
    private lateinit var ownerRepo: OwnerRepositoryImpl
    private lateinit var dairyRepo: DairyProfileRepositoryImpl
    private lateinit var customerAuthRepo: CustomerAuthRepositoryImpl

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, OmkarDairyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        sessionPrefs = SessionPreferences(context, KeystoreCryptoManager())
        runBlocking { sessionPrefs.clearSession() }
        testAdminVerifier = TestAdminCloudAuthVerifier(initialProvisioned = false)
        adminRepo = AdminRepositoryImpl(db, sessionPrefs, context, testAdminVerifier)
        ownerRepo = OwnerRepositoryImpl(db, sessionPrefs, testAdminVerifier)
        dairyRepo = DairyProfileRepositoryImpl(context, db, sessionPrefs)
        customerAuthRepo = CustomerAuthRepositoryImpl(db, sessionPrefs, context = context)
    }

    @After
    fun tearDown() {
        runBlocking { sessionPrefs.clearSession() }
        db.close()
        Dispatchers.resetMain()
    }

    private fun sampleOwnerRequest(mobile: String = "9811111111") = OwnerRegistrationRequest(
        ownerName = "Test Dairy Owner",
        mobileNumber = mobile,
        alternateMobile = null,
        email = null,
        fullAddress = "Main Road",
        village = "TestVillage",
        taluka = "TestTaluka",
        district = "Pune",
        state = "Maharashtra",
        dairyName = "Test Dairy",
        dairyCode = "TD01",
        dairyContactNumber = mobile,
        password = "OwnerPassword1",
        initialStatus = AccountStatus.ACTIVE,
        planType = SubscriptionPlanType.MONTHLY,
        validFrom = "2026-01-01",
        validTill = "2026-12-31",
        paymentStatus = SubscriptionPaymentStatus.PAID
    )

    @Test
    fun freshInstall_ownerLoginScreen_hidesCreateAdminCompletely() {
        val authVm = AuthViewModel(ownerRepo, dairyRepo)
        composeRule.setContent {
            ProvideAppLocale(language = AppLanguage.ENGLISH) {
                OmkarDairyTheme(themeMode = ThemeMode.LIGHT) {
                    OwnerLoginScreen(
                        viewModel = authVm,
                        lockedByInactivity = false,
                        onLoginToDashboard = {},
                        onLoginToDairySetup = {},
                        onForgotPassword = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("owner_login_screen").assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithTag("login_admin_setup_button").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("First-Time Admin Setup").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("Create Admin").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun freshInstall_adminLoginAndSetupScreens_exposeNoAdminRegistrationControls() {
        val adminVm = AdminViewModel(adminRepo)
        composeRule.setContent {
            ProvideAppLocale(language = AppLanguage.ENGLISH) {
                OmkarDairyTheme(themeMode = ThemeMode.LIGHT) {
                    AdminLoginScreen(
                        viewModel = adminVm,
                        onNavigateBack = {},
                        onAdminAuthenticated = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("admin_login_screen").assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithTag("admin_open_setup_button").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("Run One-Time Protected Admin Setup").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun adminSetupScreen_ifInvokedDirectly_isDisabledWithZeroInputs() {
        val adminVm = AdminViewModel(adminRepo)
        composeRule.setContent {
            ProvideAppLocale(language = AppLanguage.ENGLISH) {
                OmkarDairyTheme(themeMode = ThemeMode.LIGHT) {
                    AdminSetupScreen(
                        viewModel = adminVm,
                        onNavigateBack = {},
                        onSetupComplete = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("admin_setup_disabled_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("admin_setup_disabled_back_button").assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithTag("admin_setup_name_input").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithTag("admin_setup_mobile_input").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithTag("admin_setup_password_input").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithTag("admin_setup_submit_button").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun freshInstall_unknownUser_owner_andCustomer_cannotCreateOrPromoteAdmin() = runBlocking {
        // 1. Fresh install — no admin in Room
        assertFalse(adminRepo.isAdminInitialized())

        // 2. Direct ViewModel setup submission blocked
        val vm = AdminViewModel(adminRepo)
        vm.onSetupNameChange("Attacker")
        vm.onSetupMobileChange("9999999999")
        vm.onSetupPasswordChange("StrongPass1")
        vm.onSetupConfirmPasswordChange("StrongPass1")
        vm.submitAdminSetup()
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(R.string.err_admin_setup_already_locked, vm.setupState.value.formError)
        assertFalse(vm.setupState.value.setupSuccess)
        assertFalse(adminRepo.isAdminInitialized())

        // 3. Direct repository call blocked for unknown/unauthenticated user
        assertEquals(
            DomainResult.Failure(AuthError.FORBIDDEN_SELF_REGISTRATION),
            adminRepo.initializeGlobalAdmin("Attacker", "9999999999", null, "StrongPass1")
        )
        assertFalse(adminRepo.isAdminInitialized())

        // 4. Seed existing provisioned Global Admin (simulating trusted server-side provisioning)
        val seeded = TestAdminSeeder.seedAndLoginGlobalAdmin(db, sessionPrefs, "Global Admin", "9000000001", null, "AdminPass1")
        testAdminVerifier.setProvisioned(true)
        assertTrue(seeded is DomainResult.Success<*>)
        val ownerReg = adminRepo.registerOwner(sampleOwnerRequest("9811111111"))
        assertTrue(ownerReg is DomainResult.Success<*>)
        adminRepo.logoutAdmin()

        // 5. Existing provisioned Admin can still log in via both Admin Login and server-verified Unified Login
        testAdminVerifier.loginCredentialsHandler = { userId, password ->
            if (userId == "9000000001" && password == "AdminPass1") {
                com.omkar.dairy.data.admin.AdminCredentialLoginResult.Verified(
                    com.omkar.dairy.data.admin.AdminCloudIdentity(
                        uid = "test_global_admin_uid",
                        email = "admin@example.com",
                        adminName = "Global Admin",
                        mobileNumber = "9000000001",
                        adminCode = "ADM-001"
                    )
                )
            } else {
                com.omkar.dairy.data.admin.AdminCredentialLoginResult.InvalidCredentials
            }
        }
        val adminLoginRes = adminRepo.loginAdmin("ADM-001", "AdminPass1")
        assertTrue(adminLoginRes is DomainResult.Success<*>)
        adminRepo.logoutAdmin()
        val unifiedAdminRes = ownerRepo.loginUnified("9000000001", "AdminPass1")
        assertEquals(DomainResult.Success(UnifiedLoginOutcome.AdminDashboard), unifiedAdminRes)
        adminRepo.logoutAdmin()

        // 6. Owner registration & Customer registration still work, neither can promote to Admin
        assertTrue(ownerRepo.loginUnified("9811111111", "OwnerPassword1") is DomainResult.Success<*>)
        assertEquals(
            DomainResult.Failure(AuthError.FORBIDDEN_SELF_REGISTRATION),
            adminRepo.initializeGlobalAdmin("Rogue Owner", "9811111111", null, "OwnerPassword1")
        )
        assertEquals(
            DomainResult.Failure(AuthError.UNAUTHORIZED_ADMIN_ACCESS),
            adminRepo.registerOwner(sampleOwnerRequest("9822222222"))
        )
        val custReg = customerAuthRepo.registerCustomerWithLogin(
            CustomerRegistrationRequest(
                customerName = "Test Farmer",
                mobileNumber = "9833333333",
                fullAddress = "Ward 1",
                village = "TestVillage",
                milkType = MilkType.COW,
                password = "CustomerPassword1",
                status = CustomerStatus.ACTIVE,
                accountStartDate = "2026-01-01",
                remarks = null
            )
        )
        assertTrue(custReg is DomainResult.Success<*>)
        ownerRepo.logout()

        assertTrue(customerAuthRepo.loginCustomer("9833333333", "CustomerPassword1") is DomainResult.Success<*>)
        assertEquals(
            DomainResult.Failure(AuthError.FORBIDDEN_SELF_REGISTRATION),
            adminRepo.initializeGlobalAdmin("Rogue Customer", "9833333333", null, "CustomerPassword1")
        )
        assertEquals(
            DomainResult.Failure(AuthError.UNAUTHORIZED_ADMIN_ACCESS),
            adminRepo.registerOwner(sampleOwnerRequest("9844444444"))
        )
        customerAuthRepo.logoutCustomer()

        // 7. Existing Admin account remains intact and unreplaced
        val storedAdmin = db.adminAccountDao().getAdmin()
        assertNotNull(storedAdmin)
        assertEquals("9000000001", storedAdmin?.mobileNumber)
        assertEquals("ADM-001", storedAdmin?.adminCode)

        // 8. Clearing local data / simulating fresh reinstall STILL cannot create a new Admin on client
        sessionPrefs.clearSession()
        db.clearAllTables()
        testAdminVerifier.setProvisioned(false)
        assertFalse(adminRepo.isAdminInitialized())
        assertEquals(
            DomainResult.Failure(AuthError.FORBIDDEN_SELF_REGISTRATION),
            adminRepo.initializeGlobalAdmin("Reinstall Attacker", "9999999998", null, "StrongPass1")
        )
        assertFalse(adminRepo.isAdminInitialized())
    }

    @Test
    fun revokedAdminSession_cannotPerformAdminOperations() = runBlocking {
        val seeded = TestAdminSeeder.seedAndLoginGlobalAdmin(db, sessionPrefs, "Global Admin", "9000000001", null, "AdminPass1")
        assertTrue(seeded is DomainResult.Success<*>)
        val sid = sessionPrefs.getSessionState().sessionId
        assertNotNull(sid)
        db.phase15SecurityDao().revokeSessionById(sid!!, System.currentTimeMillis(), "Security test revoke")
        assertFalse(adminRepo.isActiveAdminSession())
        assertEquals(
            DomainResult.Failure(AuthError.UNAUTHORIZED_ADMIN_ACCESS),
            adminRepo.registerOwner(sampleOwnerRequest("9855555555"))
        )
    }
}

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
import com.omkar.dairy.data.admin.AdminCloudIdentity
import com.omkar.dairy.data.admin.AdminCloudVerificationResult
import com.omkar.dairy.data.admin.AdminCredentialLoginResult
import com.omkar.dairy.data.admin.FirebaseAdminCloudAuthVerifier
import com.omkar.dairy.data.local.KeystoreCryptoManager
import com.omkar.dairy.data.local.OmkarDairyDatabase
import com.omkar.dairy.data.local.PasswordHasher
import com.omkar.dairy.data.local.SessionPreferences
import com.omkar.dairy.data.repository.AdminRepositoryImpl
import com.omkar.dairy.data.repository.CustomerAuthRepositoryImpl
import com.omkar.dairy.data.repository.DairyProfileRepositoryImpl
import com.omkar.dairy.data.repository.OwnerRepositoryImpl
import com.omkar.dairy.data.repository.ReceiptRepositoryImpl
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
import com.omkar.dairy.presentation.admin.AdminSetupScreen
import com.omkar.dairy.presentation.admin.AdminViewModel
import com.omkar.dairy.presentation.auth.AuthViewModel
import com.omkar.dairy.presentation.auth.OwnerLoginScreen
import com.omkar.dairy.presentation.components.ProvideAppLocale
import com.omkar.dairy.presentation.theme.OmkarDairyTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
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

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OneTimeAdminSetupAndLoginTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var context: Context
    private lateinit var db: OmkarDairyDatabase
    private lateinit var sessionPrefs: SessionPreferences
    private lateinit var verifier: TestAdminCloudAuthVerifier
    private lateinit var adminRepo: AdminRepositoryImpl
    private lateinit var ownerRepo: OwnerRepositoryImpl
    private lateinit var customerAuthRepo: CustomerAuthRepositoryImpl

    private val existingAdminEmail = "admin-test@example.com"
    private val existingAdminPassword = "Strong#Password2026!"
    private val existingAdminIdentity = AdminCloudIdentity(
        uid = FirebaseAdminCloudAuthVerifier.EXISTING_GLOBAL_ADMIN_UID,
        email = existingAdminEmail,
        adminName = "Global Admin",
        mobileNumber = "9876543210",
        adminCode = "ADM-001",
        claimVersion = 1L,
        serverSessionVersion = 1L
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, OmkarDairyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        sessionPrefs = SessionPreferences(context, KeystoreCryptoManager())
        verifier = TestAdminCloudAuthVerifier(
            initialResult = AdminCloudVerificationResult.NotSignedIn,
            initialProvisioned = true,
            initialSetupCompleted = true
        )
        adminRepo = AdminRepositoryImpl(db, sessionPrefs, context, verifier)
        ownerRepo = OwnerRepositoryImpl(db, sessionPrefs, verifier)
        val receiptRepo = ReceiptRepositoryImpl(context, db)
        customerAuthRepo = CustomerAuthRepositoryImpl(db, sessionPrefs, receiptRepo, context)
    }

    @After
    fun tearDown() {
        db.close()
        Dispatchers.resetMain()
    }

    @Test
    fun loginScreen_permanentlyHidesPublicSetupAndGoogleSignIn_evenWhenVerifierReportsIncomplete() {
        verifier.setSetupCompleted(false)
        val authVm = AuthViewModel(ownerRepo, DairyProfileRepositoryImpl(context, db, sessionPrefs))
        testDispatcher.scheduler.advanceUntilIdle()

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
        testDispatcher.scheduler.advanceUntilIdle()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("owner_login_screen").assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithTag("one_time_setup_entry_button").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithTag("admin_google_signin_button").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("Sign in with Google").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun publicAdminSetup_isPermanentlyLockedInRepositoryAndViewModel_evenIfVerifierEmitsFalse() = runBlocking {
        verifier.setSetupCompleted(false)

        assertTrue(adminRepo.isAdminSetupCompleted())
        assertTrue(adminRepo.observeIsAdminSetupCompleted().first())
        assertTrue(ownerRepo.observeIsAdminSetupCompleted().first())

        val repoRes = adminRepo.completeOneTimeAdminSetup(
            userId = "AttemptedAdmin",
            password = existingAdminPassword,
            confirmPassword = existingAdminPassword,
            setupCode = "S".repeat(36)
        )
        assertEquals(DomainResult.Failure(AuthError.ADMIN_SETUP_ALREADY_LOCKED), repoRes)

        val adminVm = AdminViewModel(adminRepo)
        testDispatcher.scheduler.advanceUntilIdle()
        assertTrue(adminVm.isAdminSetupCompleted.value)

        adminVm.onSetupCodeChange("S".repeat(36))
        adminVm.onSetupUserIdChange("AttemptedAdmin")
        adminVm.onSetupPasswordChange(existingAdminPassword)
        adminVm.onSetupConfirmPasswordChange(existingAdminPassword)
        adminVm.submitAdminSetup()
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(R.string.err_admin_setup_already_locked, adminVm.setupState.value.formError)
        assertFalse(adminVm.setupState.value.setupSuccess)
        assertEquals("", adminVm.setupState.value.setupCode)
        assertEquals("", adminVm.setupState.value.password)
        assertEquals("", adminVm.setupState.value.confirmPassword)
    }

    @Test
    fun adminSetupScreen_alwaysRendersDisabledState_withZeroInputs() {
        verifier.setSetupCompleted(false)
        val vm = AdminViewModel(adminRepo)

        composeRule.setContent {
            ProvideAppLocale(language = AppLanguage.MARATHI) {
                OmkarDairyTheme(themeMode = ThemeMode.LIGHT) {
                    AdminSetupScreen(
                        viewModel = vm,
                        onNavigateBack = {},
                        onSetupComplete = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()
        testDispatcher.scheduler.advanceUntilIdle()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("admin_setup_disabled_screen").assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithTag("admin_setup_form_screen").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithTag("admin_setup_code_input").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithTag("admin_setup_user_id_input").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithTag("admin_setup_password_input").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithTag("admin_setup_submit_button").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun unifiedLogin_authenticatesExistingAdminViaEmailAndPassword_rejectsUnauthorizedAndInactive_andKeepsOwnerAndCustomerWorking() = runBlocking {
        verifier.loginCredentialsHandler = { identifier, password ->
            when {
                identifier == "nonadmin@example.com" -> AdminCredentialLoginResult.InsufficientPrivileges
                identifier == "inactive@example.com" -> AdminCredentialLoginResult.AccountDisabled
                identifier == "locked@example.com" -> AdminCredentialLoginResult.AccountLocked
                identifier == "ratelimited@example.com" -> AdminCredentialLoginResult.RateLimited
                identifier.equals(existingAdminEmail, ignoreCase = true) && password == existingAdminPassword ->
                    AdminCredentialLoginResult.Verified(existingAdminIdentity)
                else -> AdminCredentialLoginResult.InvalidCredentials
            }
        }

        // Wrong password rejected
        assertEquals(
            DomainResult.Failure(AuthError.INVALID_CREDENTIALS),
            ownerRepo.loginUnified(existingAdminEmail, "Wrong#Password1")
        )
        // Non-admin / missing claims rejected
        assertEquals(
            DomainResult.Failure(AuthError.UNAUTHORIZED_ADMIN_ACCESS),
            ownerRepo.loginUnified("nonadmin@example.com", existingAdminPassword)
        )
        // Inactive Admin rejected
        assertEquals(
            DomainResult.Failure(AuthError.ACCOUNT_INACTIVE),
            ownerRepo.loginUnified("inactive@example.com", existingAdminPassword)
        )
        // Locked & rate-limited responses map accurately
        assertEquals(
            DomainResult.Failure(AuthError.ACCOUNT_LOCKED),
            ownerRepo.loginUnified("locked@example.com", "AnyPass1!")
        )
        assertEquals(
            DomainResult.Failure(AuthError.RATE_LIMITED),
            ownerRepo.loginUnified("ratelimited@example.com", "AnyPass1!")
        )

        // Valid existing Admin Email + Password succeeds and preserves ADM-001 + single row + random sentinel
        val loginRes = ownerRepo.loginUnified(existingAdminEmail, existingAdminPassword)
        assertEquals(DomainResult.Success(UnifiedLoginOutcome.AdminDashboard), loginRes)
        assertEquals(1, db.adminAccountDao().getAdminCount())

        val projected = db.adminAccountDao().getAdmin()!!
        assertEquals("ADM-001", projected.adminCode)
        assertNotEquals(existingAdminPassword, projected.passwordHash)
        assertFalse(PasswordHasher.verifySecret(existingAdminPassword, projected.passwordHash))

        // Register Owner, logout Admin, confirm Owner login still works
        val ownerCreated = adminRepo.registerOwner(sampleOwner("9844444444"))
        assertTrue(ownerCreated is DomainResult.Success<*>)
        adminRepo.logoutAdmin()

        verifier.result = AdminCloudVerificationResult.NotSignedIn
        val ownerLogin = ownerRepo.loginUnified("9844444444", "OwnerPass1")
        assertEquals(DomainResult.Success(UnifiedLoginOutcome.OwnerDashboard), ownerLogin)

        // Register Customer as Owner, logout Owner, confirm Customer login still works
        val custCreated = (customerAuthRepo.registerCustomerWithLogin(
            CustomerRegistrationRequest(
                customerName = "Demo Customer",
                mobileNumber = "9733333333",
                fullAddress = "Main Road",
                village = "DemoVillage",
                milkType = MilkType.BOTH,
                password = "CustPass1",
                status = CustomerStatus.ACTIVE,
                accountStartDate = "2026-12-01",
                remarks = null
            )
        ) as DomainResult.Success).data
        ownerRepo.logout()

        val custLogin = ownerRepo.loginUnified(custCreated.customer.customerCode, "CustPass1")
        assertEquals(DomainResult.Success(UnifiedLoginOutcome.CustomerDashboard), custLogin)
        customerAuthRepo.logoutCustomer()

        // Re-login as Admin does not duplicate Admin row
        assertEquals(
            DomainResult.Success(UnifiedLoginOutcome.AdminDashboard),
            ownerRepo.loginUnified(existingAdminEmail, existingAdminPassword)
        )
        assertEquals(1, db.adminAccountDao().getAdminCount())
    }

    @Test
    fun sparkConstantsAndRoomSchemaVersion_remainUnchanged() {
        assertEquals("h9K4s20x5LOQ9tOHUBxreDj9GZU2", FirebaseAdminCloudAuthVerifier.EXISTING_GLOBAL_ADMIN_UID)
        assertEquals("ADM-001", FirebaseAdminCloudAuthVerifier.DEFAULT_ADMIN_CODE)
        assertEquals(16, db.openHelper.readableDatabase.version)
    }

    private fun sampleOwner(mobile: String) = OwnerRegistrationRequest(
        ownerName = "Demo Owner",
        mobileNumber = mobile,
        alternateMobile = null,
        email = "demo-owner@example.com",
        fullAddress = "Station Road",
        village = "DemoVillage",
        taluka = "DemoTaluka",
        district = "Pune",
        state = "Maharashtra",
        dairyName = "Demo Dairy",
        dairyCode = "DD-99",
        dairyContactNumber = mobile,
        password = "OwnerPass1",
        initialStatus = AccountStatus.ACTIVE,
        planType = SubscriptionPlanType.YEARLY,
        validFrom = "2026-01-01",
        validTill = "2026-12-31",
        paymentStatus = SubscriptionPaymentStatus.PAID
    )
}

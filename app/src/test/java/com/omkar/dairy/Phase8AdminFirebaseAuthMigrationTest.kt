package com.omkar.dairy

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.omkar.dairy.data.admin.AdminCloudIdentity
import com.omkar.dairy.data.admin.AdminCloudVerificationResult
import com.omkar.dairy.data.local.HelplinePreferences
import com.omkar.dairy.data.local.KeystoreCryptoManager
import com.omkar.dairy.data.local.OmkarDairyDatabase
import com.omkar.dairy.data.local.PasswordHasher
import com.omkar.dairy.data.local.SessionPreferences
import com.omkar.dairy.data.repository.AdminRepositoryImpl
import com.omkar.dairy.data.repository.HelplineConfigRepositoryImpl
import com.omkar.dairy.data.repository.OwnerRepositoryImpl
import com.omkar.dairy.domain.model.AccountStatus
import com.omkar.dairy.domain.model.AppLanguage
import com.omkar.dairy.domain.model.AuthError
import com.omkar.dairy.domain.model.AuthSessionDecision
import com.omkar.dairy.domain.model.DomainResult
import com.omkar.dairy.domain.model.OwnerRegistrationRequest
import com.omkar.dairy.domain.model.SubscriptionPaymentStatus
import com.omkar.dairy.domain.model.SubscriptionPlanType
import com.omkar.dairy.domain.model.ThemeMode
import com.omkar.dairy.presentation.admin.AdminLoginScreen
import com.omkar.dairy.presentation.admin.AdminViewModel
import com.omkar.dairy.presentation.components.ProvideAppLocale
import com.omkar.dairy.presentation.theme.OmkarDairyTheme
import kotlinx.coroutines.runBlocking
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase8AdminFirebaseAuthMigrationTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var db: OmkarDairyDatabase
    private lateinit var sessionPrefs: SessionPreferences
    private lateinit var helplinePrefs: HelplinePreferences
    private lateinit var verifier: TestAdminCloudAuthVerifier
    private lateinit var adminRepo: AdminRepositoryImpl
    private lateinit var ownerRepo: OwnerRepositoryImpl
    private lateinit var helplineRepo: HelplineConfigRepositoryImpl

    private val verifiedIdentity = AdminCloudIdentity(
        uid = "firebase_admin_uid_01",
        email = "admin@example.com",
        adminName = "Verified Admin",
        mobileNumber = "8623010275",
        adminCode = "ADM-001",
        claimVersion = 1L,
        serverSessionVersion = 1L
    )

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, OmkarDairyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        sessionPrefs = SessionPreferences(context, KeystoreCryptoManager())
        helplinePrefs = HelplinePreferences(context)
        verifier = TestAdminCloudAuthVerifier(
            initialResult = AdminCloudVerificationResult.NotSignedIn,
            initialProvisioned = true
        )
        adminRepo = AdminRepositoryImpl(db, sessionPrefs, context, verifier)
        ownerRepo = OwnerRepositoryImpl(db, sessionPrefs, verifier)
        helplineRepo = HelplineConfigRepositoryImpl(db, sessionPrefs, helplinePrefs, context, verifier)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun missingOrRevokedFirebaseClaim_blocksAdminLogin_unifiedLogin_startup_andHelplineWrites() = runBlocking {
        TestAdminSeeder.seedAndLoginGlobalAdmin(db, sessionPrefs, "Admin", "8623010275", "admin@example.com", "AdminPass1")

        // Unauthenticated / missing claim / disabled admin must ALL fail closed.
        listOf(
            AdminCloudVerificationResult.NotSignedIn,
            AdminCloudVerificationResult.InsufficientPrivileges,
            AdminCloudVerificationResult.AccountDisabled
        ).forEach { deniedState ->
            verifier.result = deniedState
            assertFalse(adminRepo.isActiveAdminSession())
            assertTrue(adminRepo.loginAdminWithVerifiedFirebase() is DomainResult.Failure)
            assertEquals(
                AuthError.UNAUTHORIZED_ADMIN_ACCESS,
                (adminRepo.loginAdmin("ADM-001", "AdminPass1") as DomainResult.Failure).error
            )
            val expectedUnifiedError = if (deniedState is AdminCloudVerificationResult.AccountDisabled) {
                AuthError.ACCOUNT_INACTIVE
            } else {
                AuthError.UNAUTHORIZED_ADMIN_ACCESS
            }
            assertEquals(
                expectedUnifiedError,
                (ownerRepo.loginUnified("ADM-001", "AdminPass1") as DomainResult.Failure).error
            )
            assertEquals(
                AuthError.UNAUTHORIZED_ADMIN_ACCESS,
                (helplineRepo.saveHelpline("9876543210") as DomainResult.Failure).error
            )
        }

        // Startup route must revoke local Admin session if server claim is gone.
        verifier.result = AdminCloudVerificationResult.InsufficientPrivileges
        val startupDecision = ownerRepo.evaluateStartupRoute()
        assertTrue(startupDecision is AuthSessionDecision.NeedsLogin)
        assertFalse(sessionPrefs.getSessionState().isLoggedIn)
    }

    @Test
    fun verifiedFirebaseClaim_logsInAdmin_preservesExistingRoomCredentials_andLogoutSignsOutCloud() = runBlocking {
        TestAdminSeeder.seedAndLoginGlobalAdmin(db, sessionPrefs, "Admin", "8623010275", "admin@example.com", "OriginalPass1")
        val originalHash = db.adminAccountDao().getAdmin()!!.passwordHash
        val originalCreatedAt = db.adminAccountDao().getAdmin()!!.createdAt
        adminRepo.logoutAdmin()
        assertEquals(1, verifier.signOutCallCount)

        verifier.result = AdminCloudVerificationResult.Verified(verifiedIdentity)
        val loginRes = adminRepo.loginAdminWithVerifiedFirebase()
        assertTrue(loginRes is DomainResult.Success)
        assertTrue(adminRepo.isActiveAdminSession())

        val afterAdmin = db.adminAccountDao().getAdmin()!!
        assertEquals(1L, afterAdmin.adminId)
        assertEquals("ADM-001", afterAdmin.adminCode)
        assertEquals(originalHash, afterAdmin.passwordHash)
        assertEquals(originalCreatedAt, afterAdmin.createdAt)
        assertTrue(PasswordHasher.verifySecret("OriginalPass1", afterAdmin.passwordHash))

        // Revoking the cloud claim mid-session immediately blocks privileged Admin actions.
        verifier.result = AdminCloudVerificationResult.InsufficientPrivileges
        val registerBlocked = adminRepo.registerOwner(sampleOwner("9822222222"))
        assertEquals(AuthError.UNAUTHORIZED_ADMIN_ACCESS, (registerBlocked as DomainResult.Failure).error)
        val helplineBlocked = helplineRepo.saveHelpline("9876543210")
        assertEquals(AuthError.UNAUTHORIZED_ADMIN_ACCESS, (helplineBlocked as DomainResult.Failure).error)
    }

    @Test
    fun verifiedFirebaseClaim_onFreshRoomDb_projectsAdminWithUnguessableHash_withoutDuplicate() = runBlocking {
        verifier.result = AdminCloudVerificationResult.Verified(verifiedIdentity)
        val res = adminRepo.loginAdminWithVerifiedFirebase()
        assertTrue(res is DomainResult.Success)
        assertEquals(1, db.adminAccountDao().getAdminCount())

        // Re-login does not duplicate the Admin record.
        val res2 = adminRepo.loginAdminWithVerifiedFirebase()
        assertTrue(res2 is DomainResult.Success)
        assertEquals(1, db.adminAccountDao().getAdminCount())

        // Mismatched cloud identity cannot log into another Admin record via password form.
        verifier.result = AdminCloudVerificationResult.Verified(
            verifiedIdentity.copy(email = "other@example.com", mobileNumber = "9111111111", adminCode = "ADM-999")
        )
        assertEquals(
            AuthError.UNAUTHORIZED_ADMIN_ACCESS,
            (adminRepo.loginAdmin("ADM-001", "AnyPass1") as DomainResult.Failure).error
        )
    }

    @Test
    fun ownerAuthentication_continuesWorking_withoutFirebaseAdminSignIn() = runBlocking {
        // Seed owner using temporarily verified Admin, then clear Admin cloud sign-in.
        verifier.result = AdminCloudVerificationResult.Verified(verifiedIdentity)
        TestAdminSeeder.seedAndLoginGlobalAdmin(db, sessionPrefs, "Admin", "8623010275", "admin@example.com", "AdminPass1")
        val regRes = adminRepo.registerOwner(sampleOwner("9833333333"))
        assertTrue(regRes is DomainResult.Success)
        adminRepo.logoutAdmin()

        verifier.result = AdminCloudVerificationResult.NotSignedIn
        val ownerLogin = ownerRepo.loginUnified("9833333333", "OwnerPass1")
        assertTrue(ownerLogin is DomainResult.Success)
    }

    @Test
    fun adminLoginScreen_showsUserIdPasswordAndNoGoogleSignInButton() {
        val vm = AdminViewModel(adminRepo, helplineRepo)
        composeRule.setContent {
            ProvideAppLocale(language = AppLanguage.ENGLISH) {
                OmkarDairyTheme(themeMode = ThemeMode.LIGHT) {
                    AdminLoginScreen(
                        viewModel = vm,
                        onNavigateBack = {},
                        onAdminAuthenticated = {}
                    )
                }
            }
        }
        composeRule.onNodeWithTag("admin_login_screen").assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithTag("admin_google_signin_button").fetchSemanticsNodes().isEmpty())
    }

    private fun sampleOwner(mobile: String) = OwnerRegistrationRequest(
        ownerName = "Synthetic Owner",
        mobileNumber = mobile,
        alternateMobile = null,
        email = "owner@example.com",
        fullAddress = "Main Road",
        village = "DemoVillage",
        taluka = "DemoTaluka",
        district = "Pune",
        state = "Maharashtra",
        dairyName = "Demo Dairy",
        dairyCode = "DD-01",
        dairyContactNumber = mobile,
        password = "OwnerPass1",
        initialStatus = AccountStatus.ACTIVE,
        planType = SubscriptionPlanType.YEARLY,
        validFrom = "2026-01-01",
        validTill = "2026-12-31",
        paymentStatus = SubscriptionPaymentStatus.PAID
    )
}

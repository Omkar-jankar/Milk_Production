package com.omkar.dairy

import android.content.Context
import android.content.res.Configuration
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.R
import com.omkar.dairy.data.local.KeystoreCryptoManager
import com.omkar.dairy.data.local.OmkarDairyDatabase
import com.omkar.dairy.data.local.PasswordHasher
import com.omkar.dairy.data.local.SessionPreferences
import com.omkar.dairy.data.repository.AdminRepositoryImpl
import com.omkar.dairy.data.repository.CustomerAuthRepositoryImpl
import com.omkar.dairy.data.repository.CustomerRepositoryImpl
import com.omkar.dairy.data.repository.DairyProfileRepositoryImpl
import com.omkar.dairy.data.repository.DashboardRepositoryImpl
import com.omkar.dairy.data.repository.OwnerRepositoryImpl
import com.omkar.dairy.data.repository.SettingsRepositoryImpl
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
import com.omkar.dairy.presentation.auth.AuthViewModel
import com.omkar.dairy.presentation.components.ProvideAppLocale
import com.omkar.dairy.presentation.dashboard.DashboardScreen
import com.omkar.dairy.presentation.dashboard.DashboardViewModel
import com.omkar.dairy.presentation.splash.SplashScreen
import com.omkar.dairy.presentation.splash.SplashViewModel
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
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DairySphereFourChangesVerificationTest {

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
    private lateinit var settingsRepository: SettingsRepositoryImpl
    private lateinit var dashboardRepository: DashboardRepositoryImpl
    private lateinit var connectivityMonitor: ConnectivityMonitor

    private val trackedSplashVms = mutableListOf<SplashViewModel>()
    private val trackedDashboardVms = mutableListOf<DashboardViewModel>()
    private val trackedAuthVms = mutableListOf<AuthViewModel>()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, OmkarDairyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        sessionPreferences = SessionPreferences(context, KeystoreCryptoManager())
        runBlocking { sessionPreferences.clearSession() }
        val testAdminVerifier = TestAdminCloudAuthVerifier()
        adminRepository = AdminRepositoryImpl(database, sessionPreferences, context, testAdminVerifier)
        ownerRepository = OwnerRepositoryImpl(database, sessionPreferences, testAdminVerifier)
        dairyProfileRepository = DairyProfileRepositoryImpl(context, database, sessionPreferences)
        customerRepository = CustomerRepositoryImpl(database, context, sessionPreferences)
        customerAuthRepository = CustomerAuthRepositoryImpl(database, sessionPreferences)
        settingsRepository = SettingsRepositoryImpl(database)
        dashboardRepository = DashboardRepositoryImpl(database)
        connectivityMonitor = ConnectivityMonitor(context)
    }

    @After
    fun tearDown() {
        trackedSplashVms.forEach { it.viewModelScope.cancel() }
        trackedDashboardVms.forEach { it.viewModelScope.cancel() }
        trackedAuthVms.forEach { it.viewModelScope.cancel() }
        trackedSplashVms.clear()
        trackedDashboardVms.clear()
        trackedAuthVms.clear()
        database.close()
        Dispatchers.resetMain()
    }

    private fun localizedContext(langCode: String): Context {
        val locale = Locale.forLanguageTag(langCode)
        val config = Configuration(context.resources.configuration)
        config.setLocale(locale)
        return context.createConfigurationContext(config)
    }

    private fun sampleOwnerRequest(
        name: String = "Dairy Owner",
        mobile: String = "9822222222",
        dairyName: String = "Fresh Milk Center",
        password: String = "OldOwnerPass1"
    ) = OwnerRegistrationRequest(
        ownerName = name,
        mobileNumber = mobile,
        alternateMobile = null,
        email = null,
        fullAddress = "Market Road",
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

    @Test
    fun `change 1 - splash screen renders circular logo and DairySphere Management once`() {
        val splashVm = SplashViewModel(ownerRepository, settingsRepository).also {
            trackedSplashVms.add(it)
        }
        composeRule.setContent {
            ProvideAppLocale(language = AppLanguage.ENGLISH) {
                OmkarDairyTheme(themeMode = ThemeMode.LIGHT) {
                    SplashScreen(viewModel = splashVm, onNavigate = {})
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("splash_logo_surface").assertIsDisplayed()
        composeRule.onNodeWithTag("splash_logo_image").assertIsDisplayed()
        composeRule.onNodeWithTag("splash_app_name_text").assertIsDisplayed()
        composeRule.onAllNodesWithText("DairySphere Management").assertCountEquals(1)
        composeRule.onAllNodesWithText("Omkar Dairy", substring = true, ignoreCase = true)
            .assertCountEquals(0)
        assertNotNull(context.getDrawable(R.drawable.img_dairy_logo))
        assertNotNull(context.getDrawable(R.drawable.ic_dairy_launcher_fg))
        assertNotNull(context.getDrawable(R.drawable.ic_launcher_foreground))
        assertNotNull(context.getDrawable(R.drawable.ic_launcher_background))
    }

    @Test
    fun `change 2 - app branding resources use DairySphere Management in english and marathi`() {
        listOf("en", "mr").forEach { lang ->
            val res = localizedContext(lang).resources
            val appName = res.getString(R.string.app_name)
            val wordmark = res.getString(R.string.brand_wordmark)
            val subtitle = res.getString(R.string.brand_subtitle)
            val shareTemplate = res.getString(R.string.share_customer_template)
            val helperTitle = res.getString(R.string.helper_hero_title)

            assertEquals("DairySphere Management", appName)
            assertEquals("DairySphere Management", wordmark)
            assertEquals("DairySphere Management", subtitle)
            assertTrue(shareTemplate.startsWith("DairySphere Management"))
            assertFalse(appName.contains("Omkar Dairy", ignoreCase = true))
            assertFalse(wordmark.contains("Omkar Dairy", ignoreCase = true))
            assertFalse(subtitle.contains("ओंकार डेअरी"))
            assertFalse(shareTemplate.contains("ओंकार डेअरी"))
            assertFalse(helperTitle.contains("Omkar Dairy", ignoreCase = true))
        }
    }

    @Test
    fun `change 3 - owner dashboard logout button confirms, revokes session, and preserves data`() = runBlocking {
        TestAdminSeeder.seedAndLoginGlobalAdmin(database, sessionPreferences, "Admin", "8623010275", null, "AdminPass1")
        val ownerCreated = (adminRepository.registerOwner(sampleOwnerRequest()) as DomainResult.Success).data
        adminRepository.logoutAdmin()

        val loginRes = ownerRepository.loginUnified("9822222222", "OldOwnerPass1")
        assertTrue(loginRes is DomainResult.Success<*>)
        val activeSession = sessionPreferences.getSessionState()
        assertTrue(activeSession.isLoggedIn)
        val sessionId = activeSession.sessionId!!

        var loggedOutNavCount = 0
        val vm = DashboardViewModel(
            dairyProfileRepository = dairyProfileRepository,
            dashboardRepository = dashboardRepository,
            settingsRepository = settingsRepository,
            connectivityMonitor = connectivityMonitor,
            ownerRepository = ownerRepository
        ).also { trackedDashboardVms.add(it) }

        composeRule.setContent {
            ProvideAppLocale(language = AppLanguage.ENGLISH) {
                OmkarDairyTheme(themeMode = ThemeMode.LIGHT) {
                    DashboardScreen(
                        viewModel = vm,
                        onOpenSettings = {},
                        onEditDairyProfile = {},
                        onOpenProducers = {},
                        onOpenCollection = {},
                        onLoggedOut = { loggedOutNavCount++ }
                    )
                }
            }
        }

        composeRule.waitUntil(5_000) {
            vm.contentState.value is com.omkar.dairy.presentation.dashboard.DashboardContentState.Ready
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("dashboard_logout_button").assertIsDisplayed()

        // Tap Logout -> Cancel keeps session active
        composeRule.onNodeWithTag("dashboard_logout_button").performClick()
        composeRule.onNodeWithTag("dashboard_logout_confirm_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("dashboard_cancel_logout_button").performClick()
        composeRule.waitForIdle()
        assertTrue(sessionPreferences.getSessionState().isLoggedIn)
        assertEquals(0, loggedOutNavCount)

        // Tap Logout -> Confirm clears session, revokes DB session, preserves owner & dairy records
        composeRule.onNodeWithTag("dashboard_logout_button").performClick()
        composeRule.onNodeWithTag("dashboard_confirm_logout_button").performClick()
        composeRule.waitUntil(5_000) { loggedOutNavCount == 1 }

        val afterSession = sessionPreferences.getSessionState()
        assertFalse(afterSession.isLoggedIn)
        val dbSession = database.phase15SecurityDao().getSessionById(sessionId)
        assertNotNull(dbSession)
        assertNotNull(dbSession!!.revokedAtMillis)
        // Owner and dairy profile data remain intact
        assertNotNull(database.ownerDao().getOwnerById(ownerCreated.owner.ownerId))
        assertNotNull(database.dairyProfileDao().getDairyProfileByOwnerId(ownerCreated.owner.ownerId))
    }

    @Test
    fun `change 4 - reset password handles anti-enumeration, blocks admin on-device otp, fixes customer mapping lookup, and revokes sessions`() = runBlocking {
        TestAdminSeeder.seedAndLoginGlobalAdmin(database, sessionPreferences, "Admin", "8623010275", null, "AdminSecret1")
        val regOwner = (adminRepository.registerOwner(
            sampleOwnerRequest(mobile = "9833333333", password = "OldOwnerPass1")
        ) as DomainResult.Success).data
        adminRepository.logoutAdmin()

        // Global Admin (8623010275) and unknown number must return the SAME non-enumerating error
        val adminOtpRes = ownerRepository.requestPasswordResetOtp("8623010275")
        val unknownOtpRes = ownerRepository.requestPasswordResetOtp("9999999999")
        assertTrue(adminOtpRes is DomainResult.Failure)
        assertTrue(unknownOtpRes is DomainResult.Failure)
        assertEquals(
            (unknownOtpRes as DomainResult.Failure).error,
            (adminOtpRes as DomainResult.Failure).error
        )

        // AuthViewModel surfaces clear non-enumerating guidance message
        val authVm = AuthViewModel(ownerRepository, dairyProfileRepository).also {
            trackedAuthVms.add(it)
        }
        authVm.onForgotMobileChange("8623010275")
        authVm.requestOtp()
        val afterAdminReq = withTimeout(5_000) {
            authVm.forgotState.first { !it.isLoading && it.formError != null }
        }
        assertEquals(R.string.p15_err_otp_request_generic, afterAdminReq.formError)
        assertEquals(null, afterAdminReq.localChannelOtpCode)

        // Owner Recovery Key reset: wrong key rejected, valid key resets with PBKDF2, old password rejected, old session invalidated
        assertTrue(ownerRepository.loginUnified("9833333333", "OldOwnerPass1") is DomainResult.Success<*>)
        val issuedRecoveryKey = (ownerRepository.regenerateRecoveryKey() as DomainResult.Success<String>).data
        val oldOwnerSession = sessionPreferences.getSessionState()
        assertEquals(
            AuthError.RECOVERY_FAILED,
            (ownerRepository.resetPasswordWithRecoveryKey("9833333333", "WRONGKEY12345678", "NewOwnerPass9") as DomainResult.Failure).error
        )
        val resetOwnerRes = ownerRepository.resetPasswordWithRecoveryKey("9833333333", issuedRecoveryKey, "NewOwnerPass9")
        assertTrue(resetOwnerRes is DomainResult.Success<*>)
        val updatedOwner = database.ownerDao().getOwnerById(regOwner.owner.ownerId)!!
        assertNotEquals("NewOwnerPass9", updatedOwner.passwordHash)
        assertTrue(PasswordHasher.verifySecret("NewOwnerPass9", updatedOwner.passwordHash))
        assertTrue(updatedOwner.sessionVersion > oldOwnerSession.sessionVersion)
        assertNotNull(database.phase15SecurityDao().getSessionById(oldOwnerSession.sessionId!!)?.revokedAtMillis)
        assertTrue(ownerRepository.loginUnified("9833333333", "OldOwnerPass1") is DomainResult.Failure)
        assertTrue(ownerRepository.loginUnified("9833333333", "NewOwnerPass9") is DomainResult.Success<*>)

        // Customer unified reset finds customer via customer_auth_mappings.mobileNumber even if customers.normalizedMobileNumber differs
        val custRes = customerAuthRepository.registerCustomerWithLogin(
            CustomerRegistrationRequest(
                customerName = "Test Producer",
                mobileNumber = "9744444444",
                fullAddress = "Village Rd",
                village = "Baramati",
                milkType = MilkType.COW,
                password = "OldCustPass1",
                status = CustomerStatus.ACTIVE,
                accountStartDate = "2026-12-01",
                remarks = null
            )
        )
        assertTrue(custRes is DomainResult.Success<*>)
        val cust = (custRes as DomainResult.Success<com.omkar.dairy.domain.model.CustomerWithAuthAccount>).data
        val rawCustomer = database.customerDao().getCustomerById(cust.customer.customerId)!!
        // Simulate divergence between customers.normalizedMobileNumber and customer_auth_mappings.mobileNumber
        database.customerDao().updateCustomer(rawCustomer.copy(normalizedMobileNumber = "9700000000"))

        val custDispatch = (ownerRepository.requestPasswordResetOtp("9744444444") as DomainResult.Success<com.omkar.dairy.domain.model.OtpChallengeDispatch>).data
        assertTrue(ownerRepository.completeOtpPasswordReset("9744444444", custDispatch.localChannelOtpCode, "NewCustPass9") is DomainResult.Failure)
        assertTrue(ownerRepository.verifyPasswordResetOtp("9744444444", custDispatch.localChannelOtpCode) is DomainResult.Success<*>)
        assertTrue(ownerRepository.completeOtpPasswordReset("9744444444", custDispatch.localChannelOtpCode, "NewCustPass9") is DomainResult.Success<*>)

        val updatedMapping = database.customerAuthMappingDao().getByCustomerId(cust.customer.customerId)!!
        assertNotEquals("NewCustPass9", updatedMapping.passwordHash)
        assertTrue(PasswordHasher.verifySecret("NewCustPass9", updatedMapping.passwordHash))
        assertTrue(ownerRepository.loginUnified("9744444444", "OldCustPass1") is DomainResult.Failure)
        assertTrue(ownerRepository.loginUnified("9744444444", "NewCustPass9") is DomainResult.Success<*>)
    }
}

package com.omkar.dairy

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.omkar.dairy.data.local.KeystoreCryptoManager
import com.omkar.dairy.data.local.OmkarDairyDatabase
import com.omkar.dairy.data.local.PasswordHasher
import com.omkar.dairy.data.local.SessionPreferences
import com.omkar.dairy.data.repository.AdminRepositoryImpl
import com.omkar.dairy.data.repository.DairyProfileRepositoryImpl
import com.omkar.dairy.data.repository.DashboardRepositoryImpl
import com.omkar.dairy.data.repository.OwnerRepositoryImpl
import com.omkar.dairy.data.repository.SettingsRepositoryImpl
import com.omkar.dairy.domain.model.AccountStatus
import com.omkar.dairy.domain.model.AppLanguage
import com.omkar.dairy.domain.model.AuthError
import com.omkar.dairy.domain.model.AuthSessionDecision
import com.omkar.dairy.domain.model.DomainResult
import com.omkar.dairy.domain.model.OwnerRegistrationRequest
import com.omkar.dairy.domain.model.SubscriptionPaymentStatus
import com.omkar.dairy.domain.model.SubscriptionPlanType
import com.omkar.dairy.domain.model.ThemeMode
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OmkarDairyCoreTest {

    private lateinit var context: Context
    private lateinit var database: OmkarDairyDatabase
    private lateinit var sessionPreferences: SessionPreferences
    private lateinit var adminRepository: AdminRepositoryImpl
    private lateinit var ownerRepository: OwnerRepositoryImpl
    private lateinit var profileRepository: DairyProfileRepositoryImpl
    private lateinit var settingsRepository: SettingsRepositoryImpl
    private lateinit var dashboardRepository: DashboardRepositoryImpl

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, OmkarDairyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        sessionPreferences = SessionPreferences(context, KeystoreCryptoManager())
        val testAdminVerifier = TestAdminCloudAuthVerifier()
        adminRepository = AdminRepositoryImpl(database, sessionPreferences, context, testAdminVerifier)
        ownerRepository = OwnerRepositoryImpl(database, sessionPreferences, testAdminVerifier)
        profileRepository = DairyProfileRepositoryImpl(context, database, sessionPreferences)
        settingsRepository = SettingsRepositoryImpl(database)
        dashboardRepository = DashboardRepositoryImpl(database)
    }

    @After
    fun teardown() {
        database.close()
    }

    private suspend fun setupAdminAndRegisterOwner(
        ownerName: String = "Omkar Jankar",
        mobileNumber: String = "9876543210",
        email: String? = "omkar@example.com",
        password: String = "DairyPassword1"
    ) {
        if (database.adminAccountDao().getAdminCount() == 0) {
            TestAdminSeeder.seedAndLoginGlobalAdmin(
                database = database,
                sessionPreferences = sessionPreferences,
                adminName = "System Admin",
                mobileNumber = "9000000001",
                email = "admin@omkardairy.local",
                password = "AdminPassword1"
            )
        } else {
            adminRepository.loginAdmin("ADM-001", "AdminPassword1")
        }
        val res = adminRepository.registerOwner(
            OwnerRegistrationRequest(
                ownerName = ownerName,
                mobileNumber = mobileNumber,
                alternateMobile = null,
                email = email,
                fullAddress = "Main Road, Shirur",
                village = "Shirur",
                taluka = "Shirur",
                district = "Pune",
                state = "Maharashtra",
                dairyName = "Omkar Milk Collection",
                dairyCode = "OMK-101",
                dairyContactNumber = mobileNumber,
                password = password,
                initialStatus = AccountStatus.ACTIVE,
                planType = SubscriptionPlanType.MONTHLY,
                validFrom = "2026-12-01",
                validTill = "2026-12-31",
                paymentStatus = SubscriptionPaymentStatus.PAID
            )
        )
        assertTrue(res is DomainResult.Success)
        adminRepository.logoutAdmin()
    }

    @Test
    fun `fresh installation shows zero dashboard values and requires login without public registration`() = runBlocking {
        val decision = ownerRepository.evaluateStartupRoute()
        assertTrue(decision is AuthSessionDecision.NeedsLogin)

        val summary = dashboardRepository.observeTodaySummary().first()
        assertEquals(0.0, summary.cowMilkLiters, 0.001)
        assertEquals(0.0, summary.buffaloMilkLiters, 0.001)
        assertEquals(0.0, summary.morningLiters, 0.001)
        assertEquals(0.0, summary.eveningLiters, 0.001)
        assertEquals(0, summary.totalProducers)
    }

    @Test
    fun `admin owner registration prevents duplicate mobile and hashes password`() = runBlocking {
        setupAdminAndRegisterOwner(
            ownerName = "Omkar Jankar",
            mobileNumber = "9876543210",
            email = "omkar@example.com",
            password = "DairyPassword1"
        )

        val storedOwner = database.ownerDao().getOwnerByMobile("9876543210")
        assertNotNull(storedOwner)
        assertNotEquals("DairyPassword1", storedOwner!!.passwordHash)
        assertTrue(PasswordHasher.verifySecret("DairyPassword1", storedOwner.passwordHash))

        // Duplicate mobile must fail under Admin session
        adminRepository.loginAdmin("ADM-001", "AdminPassword1")
        val duplicate = adminRepository.registerOwner(
            OwnerRegistrationRequest(
                ownerName = "Second Owner",
                mobileNumber = "9876543210",
                alternateMobile = null,
                email = null,
                fullAddress = "Station Road",
                village = "Shirur",
                taluka = "Shirur",
                district = "Pune",
                state = "Maharashtra",
                dairyName = "Second Dairy",
                dairyCode = null,
                dairyContactNumber = "9876543210",
                password = "AnotherPassword1",
                initialStatus = AccountStatus.ACTIVE,
                planType = SubscriptionPlanType.MONTHLY,
                validFrom = "2026-12-01",
                validTill = "2026-12-31",
                paymentStatus = SubscriptionPaymentStatus.PAID
            )
        )
        assertTrue(duplicate is DomainResult.Failure)
        assertEquals(AuthError.DUPLICATE_MOBILE, (duplicate as DomainResult.Failure).error)
    }

    @Test
    fun `login validates credentials logout clears session and OTP resets password`() = runBlocking {
        setupAdminAndRegisterOwner(
            ownerName = "Omkar Jankar",
            mobileNumber = "9876543210",
            email = null,
            password = "DairyPassword1"
        )

        // Unauthenticated startup evaluates to NeedsLogin
        assertTrue(ownerRepository.evaluateStartupRoute() is AuthSessionDecision.NeedsLogin)

        // Invalid password rejected
        val invalidLogin = ownerRepository.login("9876543210", "WrongPass9")
        assertTrue(invalidLogin is DomainResult.Failure)
        assertEquals(AuthError.INVALID_CREDENTIALS, (invalidLogin as DomainResult.Failure).error)

        // Valid login succeeds -> Authenticated (since Admin already initialized dairy profile)
        val validLogin = ownerRepository.login("9876543210", "DairyPassword1")
        assertTrue(validLogin is DomainResult.Success)
        assertEquals(AuthSessionDecision.Authenticated, ownerRepository.evaluateStartupRoute())

        ownerRepository.logout()
        assertTrue(ownerRepository.evaluateStartupRoute() is AuthSessionDecision.NeedsLogin)

        // Request OTP, verify, and complete reset
        val otpDispatch = ownerRepository.requestPasswordResetOtp("9876543210") as DomainResult.Success
        val verifyRes = ownerRepository.verifyPasswordResetOtp("9876543210", otpDispatch.data.localChannelOtpCode)
        assertTrue(verifyRes is DomainResult.Success)
        val resetRes = ownerRepository.completeOtpPasswordReset(
            mobileNumber = "9876543210",
            otpCode = otpDispatch.data.localChannelOtpCode,
            newPassword = "NewPassword2"
        )
        assertTrue(resetRes is DomainResult.Success)

        // Old password fails, new password succeeds
        assertTrue(ownerRepository.login("9876543210", "DairyPassword1") is DomainResult.Failure)
        assertTrue(ownerRepository.login("9876543210", "NewPassword2") is DomainResult.Success)
    }

    @Test
    fun `dairy profile save edit and language theme persistence work accurately`() = runBlocking {
        setupAdminAndRegisterOwner(
            ownerName = "Omkar Jankar",
            mobileNumber = "9876543210",
            email = null,
            password = "DairyPassword1"
        )
        assertTrue(ownerRepository.login("9876543210", "DairyPassword1") is DomainResult.Success)
        assertEquals(AuthSessionDecision.Authenticated, ownerRepository.evaluateStartupRoute())

        // Edit profile
        val saved = profileRepository.saveDairyProfile(
            dairyName = "Omkar Dairy Center",
            dairyCode = "OMK-102",
            ownerName = "Omkar Jankar",
            mobileNumber = "9876543210",
            village = "Shirur",
            taluka = "Shirur",
            district = "Pune",
            state = "Maharashtra",
            address = "Near ST Stand, Shirur",
            logoPath = null
        )
        assertTrue(saved is DomainResult.Success)
        val loadedProfile = profileRepository.getDairyProfile()
        assertEquals("Omkar Dairy Center", loadedProfile?.dairyName)
        assertEquals("OMK-102", loadedProfile?.dairyCode)

        // Settings defaults to Marathi & Light
        val initialSettings = settingsRepository.ensureInitialized()
        assertEquals(AppLanguage.MARATHI, initialSettings.language)
        assertEquals(ThemeMode.LIGHT, initialSettings.themeMode)
        assertFalse(initialSettings.lastCloudBackupAt != null)

        // Language & theme switch persists
        settingsRepository.updateLanguage(AppLanguage.ENGLISH)
        settingsRepository.updateThemeMode(ThemeMode.DARK)
        val updatedSettings = settingsRepository.observeSettings().first()
        assertEquals(AppLanguage.ENGLISH, updatedSettings.language)
        assertEquals(ThemeMode.DARK, updatedSettings.themeMode)
    }
}

package com.omkar.dairy

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.omkar.dairy.data.local.KeystoreCryptoManager
import com.omkar.dairy.data.local.OmkarDairyDatabase
import com.omkar.dairy.data.local.PasswordHasher
import com.omkar.dairy.data.local.SessionPreferences
import com.omkar.dairy.data.repository.DairyProfileRepositoryImpl
import com.omkar.dairy.data.repository.DashboardRepositoryImpl
import com.omkar.dairy.data.repository.OwnerRepositoryImpl
import com.omkar.dairy.data.repository.SettingsRepositoryImpl
import com.omkar.dairy.domain.model.AppLanguage
import com.omkar.dairy.domain.model.AuthError
import com.omkar.dairy.domain.model.AuthSessionDecision
import com.omkar.dairy.domain.model.DomainResult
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
        ownerRepository = OwnerRepositoryImpl(database, sessionPreferences)
        profileRepository = DairyProfileRepositoryImpl(context, database)
        settingsRepository = SettingsRepositoryImpl(database)
        dashboardRepository = DashboardRepositoryImpl(database)
    }

    @After
    fun teardown() {
        database.close()
    }

    @Test
    fun `fresh installation shows zero dashboard values and requires registration`() = runBlocking {
        val decision = ownerRepository.evaluateStartupRoute()
        assertEquals(AuthSessionDecision.NeedsRegistration, decision)

        val summary = dashboardRepository.observeTodaySummary().first()
        assertEquals(0.0, summary.cowMilkLiters, 0.001)
        assertEquals(0.0, summary.buffaloMilkLiters, 0.001)
        assertEquals(0.0, summary.morningLiters, 0.001)
        assertEquals(0.0, summary.eveningLiters, 0.001)
        assertEquals(0, summary.totalProducers)
    }

    @Test
    fun `single owner registration prevents duplicates and hashes password`() = runBlocking {
        val first = ownerRepository.registerSingleOwner(
            ownerName = "Omkar Jankar",
            mobileNumber = "9876543210",
            email = "omkar@example.com",
            password = "DairyPassword1"
        )
        assertTrue(first is DomainResult.Success)
        val payload = (first as DomainResult.Success).data
        assertTrue(payload.oneTimeRecoveryKey.isNotBlank())

        // Password stored in Room is hashed, never plain-text
        val storedOwner = database.ownerDao().getOwner()
        assertNotNull(storedOwner)
        assertNotEquals("DairyPassword1", storedOwner!!.passwordHash)
        assertTrue(PasswordHasher.verifySecret("DairyPassword1", storedOwner.passwordHash))

        // Duplicate registration must fail
        val duplicate = ownerRepository.registerSingleOwner(
            ownerName = "Second Owner",
            mobileNumber = "9123456789",
            email = null,
            password = "AnotherPassword1"
        )
        assertTrue(duplicate is DomainResult.Failure)
        assertEquals(AuthError.DUPLICATE_OWNER, (duplicate as DomainResult.Failure).error)
    }

    @Test
    fun `login validates credentials logout clears session and recovery key resets password`() = runBlocking {
        val reg = ownerRepository.registerSingleOwner(
            ownerName = "Omkar Jankar",
            mobileNumber = "9876543210",
            email = null,
            password = "DairyPassword1"
        ) as DomainResult.Success

        // Logout clears session
        ownerRepository.logout()
        assertTrue(ownerRepository.evaluateStartupRoute() is AuthSessionDecision.NeedsLogin)

        // Invalid password rejected
        val invalidLogin = ownerRepository.login("9876543210", "WrongPass9")
        assertTrue(invalidLogin is DomainResult.Failure)
        assertEquals(AuthError.INVALID_CREDENTIALS, (invalidLogin as DomainResult.Failure).error)

        // Valid login succeeds -> needs dairy setup
        val validLogin = ownerRepository.login("9876543210", "DairyPassword1")
        assertTrue(validLogin is DomainResult.Success)
        assertEquals(AuthSessionDecision.NeedsDairyProfileSetup, ownerRepository.evaluateStartupRoute())

        // Wrong recovery key rejected with RECOVERY_FAILED
        val badRecovery = ownerRepository.resetPasswordWithRecoveryKey(
            mobileNumber = "9876543210",
            recoveryKey = "AAAA-BBBB-CCCC-DDDD",
            newPassword = "NewPassword2"
        )
        assertTrue(badRecovery is DomainResult.Failure)
        assertEquals(AuthError.RECOVERY_FAILED, (badRecovery as DomainResult.Failure).error)

        // Unregistered mobile rejected with OWNER_NOT_FOUND
        val badMobile = ownerRepository.resetPasswordWithRecoveryKey(
            mobileNumber = "9999999999",
            recoveryKey = reg.data.oneTimeRecoveryKey,
            newPassword = "NewPassword2"
        )
        assertTrue(badMobile is DomainResult.Failure)
        assertEquals(AuthError.OWNER_NOT_FOUND, (badMobile as DomainResult.Failure).error)

        // Valid recovery key resets password and rotates key
        val goodRecovery = ownerRepository.resetPasswordWithRecoveryKey(
            mobileNumber = "9876543210",
            recoveryKey = reg.data.oneTimeRecoveryKey,
            newPassword = "NewPassword2"
        )
        assertTrue(goodRecovery is DomainResult.Success)
        val newKey = (goodRecovery as DomainResult.Success).data
        assertNotEquals(reg.data.oneTimeRecoveryKey, newKey)

        // Old password fails, new password succeeds
        assertTrue(ownerRepository.login("9876543210", "DairyPassword1") is DomainResult.Failure)
        assertTrue(ownerRepository.login("9876543210", "NewPassword2") is DomainResult.Success)
    }

    @Test
    fun `dairy profile save edit and language theme persistence work accurately`() = runBlocking {
        ownerRepository.registerSingleOwner(
            ownerName = "Omkar Jankar",
            mobileNumber = "9876543210",
            email = null,
            password = "DairyPassword1"
        )

        val saved = profileRepository.saveDairyProfile(
            dairyName = "Omkar Milk Collection",
            dairyCode = "OMK-101",
            ownerName = "Omkar Jankar",
            mobileNumber = "9876543210",
            village = "Shirur",
            taluka = "Shirur",
            district = "Pune",
            state = "Maharashtra",
            address = "Main Road, Shirur",
            logoPath = null
        )
        assertTrue(saved is DomainResult.Success)
        assertEquals(AuthSessionDecision.Authenticated, ownerRepository.evaluateStartupRoute())

        // Edit profile
        profileRepository.saveDairyProfile(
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

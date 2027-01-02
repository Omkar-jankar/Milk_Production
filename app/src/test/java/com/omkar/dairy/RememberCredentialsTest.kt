package com.omkar.dairy

import android.content.Context
import android.net.Uri
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.test.core.app.ApplicationProvider
import com.omkar.dairy.data.local.KeystoreCryptoManager
import com.omkar.dairy.data.local.RememberedCredentials
import com.omkar.dairy.data.local.RememberedCredentialsStore
import com.omkar.dairy.domain.model.AppLanguage
import com.omkar.dairy.domain.model.AuthError
import com.omkar.dairy.domain.model.AuthSessionDecision
import com.omkar.dairy.domain.model.DairyProfile
import com.omkar.dairy.domain.model.DomainResult
import com.omkar.dairy.domain.model.OtpChallengeDispatch
import com.omkar.dairy.domain.model.OwnerAccount
import com.omkar.dairy.domain.model.ThemeMode
import com.omkar.dairy.domain.model.UnifiedLoginOutcome
import com.omkar.dairy.domain.repository.DairyProfileRepository
import com.omkar.dairy.domain.repository.OwnerRepository
import com.omkar.dairy.presentation.auth.AuthViewModel
import com.omkar.dairy.presentation.auth.OwnerLoginScreen
import com.omkar.dairy.presentation.components.ProvideAppLocale
import com.omkar.dairy.presentation.theme.OmkarDairyTheme
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RememberCredentialsTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var context: Context
    private lateinit var storeScope: CoroutineScope
    private lateinit var storeFile: File
    private lateinit var rawDataStore: DataStore<Preferences>
    private lateinit var cryptoManager: KeystoreCryptoManager
    private lateinit var credentialsStore: RememberedCredentialsStore
    private lateinit var fakeOwnerRepo: FakeUnifiedOwnerRepository
    private val fakeDairyRepo = FakeDairyProfileRepository()

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        ShadowLog.clear()
        context = ApplicationProvider.getApplicationContext()
        storeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        storeFile = File(context.cacheDir, "remember_creds_${UUID.randomUUID()}.preferences_pb")
        rawDataStore = PreferenceDataStoreFactory.create(
            scope = storeScope,
            produceFile = { storeFile }
        )
        cryptoManager = KeystoreCryptoManager()
        credentialsStore = RememberedCredentialsStore(
            context = context,
            cryptoManager = cryptoManager,
            dataStoreOverride = rawDataStore
        )
        fakeOwnerRepo = FakeUnifiedOwnerRepository()
    }

    @After
    fun tearDown() {
        storeScope.cancel()
        if (storeFile.exists()) storeFile.delete()
        Dispatchers.resetMain()
    }

    private fun newAuthViewModel(): AuthViewModel = AuthViewModel(
        ownerRepository = fakeOwnerRepo,
        dairyProfileRepository = fakeDairyRepo,
        rememberedCredentialsStore = credentialsStore
    )

    private suspend fun awaitUntil(timeoutMs: Long = 3_000L, predicate: suspend () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            testDispatcher.scheduler.advanceUntilIdle()
            if (predicate()) return
            Thread.sleep(15L)
        }
        testDispatcher.scheduler.advanceUntilIdle()
    }

    private fun assertNoSecretInLogs(vararg secrets: String) {
        val logs = ShadowLog.getLogs()
        logs.forEach { entry ->
            secrets.forEach { secret ->
                if (secret.isNotEmpty()) {
                    assertFalse(
                        "Sensitive credential leaked in log tag=${entry.tag}",
                        entry.msg.orEmpty().contains(secret)
                    )
                }
            }
        }
    }

    @Test
    fun loginScreen_checkboxLabelExact_andEnabledOnlyWhenBothFieldsFilled() {
        val vm = newAuthViewModel()
        var forgotClicked = false

        composeRule.setContent {
            ProvideAppLocale(language = AppLanguage.ENGLISH) {
                OmkarDairyTheme(themeMode = ThemeMode.LIGHT) {
                    OwnerLoginScreen(
                        viewModel = vm,
                        lockedByInactivity = false,
                        onLoginToDashboard = {},
                        onLoginToDairySetup = {},
                        onForgotPassword = { forgotClicked = true }
                    )
                }
            }
        }

        // Exact required label visible
        composeRule.onNodeWithText("Remember User ID & Password").assertIsDisplayed()

        // Both empty -> disabled & unchecked
        composeRule.onNodeWithTag("login_remember_checkbox_row")
            .assertIsNotEnabled()
            .assertIsOff()

        // Only User ID filled -> still disabled
        vm.onLoginUserIdChange("OWN-00001")
        testDispatcher.scheduler.advanceUntilIdle()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("login_remember_checkbox_row")
            .assertIsNotEnabled()
            .assertIsOff()

        // Only Password filled -> still disabled
        vm.onLoginUserIdChange("")
        vm.onLoginPasswordChange("SecretPass1")
        testDispatcher.scheduler.advanceUntilIdle()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("login_remember_checkbox_row")
            .assertIsNotEnabled()
            .assertIsOff()

        // Attempt direct VM enable while incomplete -> ignored
        vm.onRememberCredentialsChange(true)
        assertFalse(vm.loginState.value.rememberCredentials)

        // Both filled -> enabled and clickable
        vm.onLoginUserIdChange("OWN-00001")
        testDispatcher.scheduler.advanceUntilIdle()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("login_remember_checkbox_row")
            .assertIsEnabled()
            .assertIsOff()
            .performClick()
        testDispatcher.scheduler.advanceUntilIdle()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("login_remember_checkbox_row").assertIsOn()

        // Forgot Password remains intact and functional
        composeRule.onNodeWithTag("forgot_password_button")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        assertTrue(forgotClicked)
    }

    @Test
    fun rememberEnabled_successfulLogin_savesEncrypted_andRestoresOnRestart() = runBlocking {
        val userId = "owner@dairy.test"
        val password = "StrongPassword123!"
        fakeOwnerRepo.validCredentials[userId] = password to UnifiedLoginOutcome.OwnerDashboard

        val vm1 = newAuthViewModel()
        testDispatcher.scheduler.advanceUntilIdle()
        vm1.onLoginUserIdChange(userId)
        vm1.onLoginPasswordChange(password)
        vm1.onRememberCredentialsChange(true)
        vm1.submitLogin()
        awaitUntil { vm1.loginState.value.navigateToDashboard }

        assertTrue(vm1.loginState.value.navigateToDashboard)
        assertEquals("", vm1.loginState.value.password) // cleared from in-memory VM after leaving login

        // Verify raw DataStore contains encrypted values ONLY, never plaintext
        val rawPrefs = rawDataStore.data.first()
        assertTrue(rawPrefs[booleanPreferencesKey("remember_enabled")] == true)
        val encUser = rawPrefs[stringPreferencesKey("encrypted_user_id")].orEmpty()
        val encPass = rawPrefs[stringPreferencesKey("encrypted_password")].orEmpty()
        assertTrue(encUser.startsWith("KS:") || encUser.startsWith("SWGCM:"))
        assertTrue(encPass.startsWith("KS:") || encPass.startsWith("SWGCM:"))
        assertFalse(encUser.contains(userId))
        assertFalse(encPass.contains(password))

        // Verify raw bytes on disk contain no plaintext password or userId
        val fileText = storeFile.readBytes().toString(Charsets.ISO_8859_1)
        assertFalse(fileText.contains(userId))
        assertFalse(fileText.contains(password))

        // Simulate app restart with brand new ViewModel
        val vm2 = newAuthViewModel()
        awaitUntil { vm2.loginState.value.rememberCredentials }
        assertEquals(userId, vm2.loginState.value.userId)
        assertEquals(password, vm2.loginState.value.password)
        assertTrue(vm2.loginState.value.rememberCredentials)

        // Ensure masked toString() and no log leaks
        val masked = RememberedCredentials(userId, password).toString()
        assertFalse(masked.contains(userId))
        assertFalse(masked.contains(password))
        assertNoSecretInLogs(userId, password)
    }

    @Test
    fun rememberDisabled_uncheckDeletesSavedCredentials_andNextLaunchIsBlank() = runBlocking {
        val userId = "9876543210"
        val password = "OwnerPass#99"
        fakeOwnerRepo.validCredentials[userId] = password to UnifiedLoginOutcome.OwnerDashboard

        // Save first via successful login
        val vm1 = newAuthViewModel()
        testDispatcher.scheduler.advanceUntilIdle()
        vm1.onLoginUserIdChange(userId)
        vm1.onLoginPasswordChange(password)
        vm1.onRememberCredentialsChange(true)
        vm1.submitLogin()
        awaitUntil { vm1.loginState.value.navigateToDashboard }
        assertNotNull(credentialsStore.load())

        // Simulate restart -> restored & checked -> user unchecks Remember
        val vm2 = newAuthViewModel()
        awaitUntil { vm2.loginState.value.rememberCredentials }
        assertTrue(vm2.loginState.value.rememberCredentials)
        vm2.onRememberCredentialsChange(false)
        awaitUntil { credentialsStore.load() == null }

        assertFalse(vm2.loginState.value.rememberCredentials)
        assertNull(credentialsStore.load())

        // Restart again -> fields empty & checkbox unchecked
        val vm3 = newAuthViewModel()
        testDispatcher.scheduler.advanceUntilIdle()
        Thread.sleep(50L)
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals("", vm3.loginState.value.userId)
        assertEquals("", vm3.loginState.value.password)
        assertFalse(vm3.loginState.value.rememberCredentials)
        assertNoSecretInLogs(password)
    }

    @Test
    fun failedLogin_incorrectPassword_doesNotSaveOrOverwriteExistingCredentials() = runBlocking {
        val validUser = "CUST-00001"
        val validPass = "CustPass123"
        fakeOwnerRepo.validCredentials[validUser] = validPass to UnifiedLoginOutcome.CustomerDashboard

        // Failed login from blank state does NOT save
        val vm1 = newAuthViewModel()
        testDispatcher.scheduler.advanceUntilIdle()
        vm1.onLoginUserIdChange(validUser)
        vm1.onLoginPasswordChange("WrongPassword!")
        vm1.onRememberCredentialsChange(true)
        vm1.submitLogin()
        testDispatcher.scheduler.advanceUntilIdle()
        assertNotNull(vm1.loginState.value.formError)
        assertNull(credentialsStore.load())

        // Save valid credentials first
        assertTrue(credentialsStore.save(validUser, validPass))

        // Attempt login with changed wrong password while Remember checked -> must NOT overwrite
        val vm2 = newAuthViewModel()
        testDispatcher.scheduler.advanceUntilIdle()
        vm2.onLoginUserIdChange("attacker@dairy.test")
        vm2.onLoginPasswordChange("BadAttempt99")
        vm2.onRememberCredentialsChange(true)
        vm2.submitLogin()
        testDispatcher.scheduler.advanceUntilIdle()
        assertNotNull(vm2.loginState.value.formError)

        val preserved = credentialsStore.load()
        assertNotNull(preserved)
        assertEquals(validUser, preserved?.userId)
        assertEquals(validPass, preserved?.password)
        assertNoSecretInLogs(validPass, "WrongPassword!", "BadAttempt99")
    }

    @Test
    fun changingCredentials_andLoggingInWithRemember_replacesOldSavedCredentials() = runBlocking {
        val oldUser = "admin@dairy.test"
        val oldPass = "AdminPass1!"
        val newUser = "OWN-00009"
        val newPass = "OwnerNewPass9!"
        fakeOwnerRepo.validCredentials[oldUser] = oldPass to UnifiedLoginOutcome.AdminDashboard
        fakeOwnerRepo.validCredentials[newUser] = newPass to UnifiedLoginOutcome.OwnerDashboard

        // First login (Admin) with Remember enabled
        val vm1 = newAuthViewModel()
        testDispatcher.scheduler.advanceUntilIdle()
        vm1.onLoginUserIdChange(oldUser)
        vm1.onLoginPasswordChange(oldPass)
        vm1.onRememberCredentialsChange(true)
        vm1.submitLogin()
        awaitUntil { vm1.loginState.value.navigateToAdminDashboard }
        assertTrue(vm1.loginState.value.navigateToAdminDashboard)

        // Logout & login again with new credentials (Owner) + Remember enabled
        fakeOwnerRepo.logout()
        val vm2 = newAuthViewModel()
        awaitUntil { vm2.loginState.value.userId == oldUser }
        assertEquals(oldUser, vm2.loginState.value.userId)
        vm2.onLoginUserIdChange(newUser)
        vm2.onLoginPasswordChange(newPass)
        vm2.onRememberCredentialsChange(true)
        vm2.submitLogin()
        awaitUntil { vm2.loginState.value.navigateToDashboard }
        assertTrue(vm2.loginState.value.navigateToDashboard)

        // Restart -> new credentials restored, old ones replaced
        val vm3 = newAuthViewModel()
        awaitUntil { vm3.loginState.value.userId == newUser }
        assertEquals(newUser, vm3.loginState.value.userId)
        assertEquals(newPass, vm3.loginState.value.password)
        assertTrue(vm3.loginState.value.rememberCredentials)
        assertNoSecretInLogs(oldPass, newPass)
    }

    @Test
    fun logoutAndLoginAgain_reusesRestoredCredentialsAndSupportsAllRoles() = runBlocking {
        val userId = "9999888877"
        val password = "ReLoginPassword1"
        fakeOwnerRepo.validCredentials[userId] = password to UnifiedLoginOutcome.CustomerDashboard

        // Login #1 with Remember enabled
        val vm1 = newAuthViewModel()
        testDispatcher.scheduler.advanceUntilIdle()
        vm1.onLoginUserIdChange(userId)
        vm1.onLoginPasswordChange(password)
        vm1.onRememberCredentialsChange(true)
        vm1.submitLogin()
        awaitUntil { vm1.loginState.value.navigateToCustomerDashboard }
        assertTrue(vm1.loginState.value.navigateToCustomerDashboard)

        // Logout
        fakeOwnerRepo.logout()
        assertTrue(fakeOwnerRepo.logoutCalled)

        // Login #2 directly from restored state
        val vm2 = newAuthViewModel()
        awaitUntil { vm2.loginState.value.rememberCredentials }
        assertEquals(userId, vm2.loginState.value.userId)
        assertEquals(password, vm2.loginState.value.password)
        assertTrue(vm2.loginState.value.rememberCredentials)
        vm2.submitLogin()
        awaitUntil { vm2.loginState.value.navigateToCustomerDashboard }
        assertTrue(vm2.loginState.value.navigateToCustomerDashboard)
        assertNoSecretInLogs(password)
    }

    @Test
    fun corruptedEncryptedPayload_failsClosedAndClearsStore() = runBlocking {
        rawDataStore.edit { prefs ->
            prefs[booleanPreferencesKey("remember_enabled")] = true
            prefs[stringPreferencesKey("encrypted_user_id")] = "PLAINTEXT_INVALID"
            prefs[stringPreferencesKey("encrypted_password")] = "SWGCM:bad:payload"
        }

        val loaded = credentialsStore.load()
        assertNull(loaded)

        val afterClear = rawDataStore.data.first()
        assertNull(afterClear[booleanPreferencesKey("remember_enabled")])
        assertNull(afterClear[stringPreferencesKey("encrypted_user_id")])
        assertNull(afterClear[stringPreferencesKey("encrypted_password")])
    }
}

private class FakeUnifiedOwnerRepository : OwnerRepository {
    val validCredentials = mutableMapOf<String, Pair<String, UnifiedLoginOutcome>>()
    var logoutCalled = false

    override fun observeOwner(): Flow<OwnerAccount?> = flowOf(null)
    override fun observeIsAdminInitialized(): Flow<Boolean> = flowOf(true)
    override fun observeIsAdminSetupCompleted(): Flow<Boolean> = flowOf(true)
    override suspend fun hasRegisteredOwner(): Boolean = true
    override suspend fun evaluateStartupRoute(): AuthSessionDecision = AuthSessionDecision.NeedsLogin(false)

    override suspend fun login(mobileNumber: String, password: String): DomainResult<OwnerAccount> =
        DomainResult.Failure(AuthError.INVALID_CREDENTIALS)

    override suspend fun loginUnified(userId: String, password: String): DomainResult<UnifiedLoginOutcome> {
        val match = validCredentials[userId] ?: return DomainResult.Failure(AuthError.INVALID_CREDENTIALS)
        return if (match.first == password) {
            DomainResult.Success(match.second)
        } else {
            DomainResult.Failure(AuthError.INVALID_CREDENTIALS)
        }
    }

    override suspend fun logout(lockedByInactivity: Boolean) {
        logoutCalled = true
    }

    override suspend fun recordUserActivity() = Unit
    override suspend fun isSessionTimedOut(): Boolean = false
    override suspend fun acknowledgeInactivityNotice() = Unit

    override suspend fun changePassword(currentPassword: String, newPassword: String): DomainResult<Unit> =
        DomainResult.Failure(AuthError.INVALID_CREDENTIALS)

    override suspend fun requestPasswordResetOtp(mobileNumber: String): DomainResult<OtpChallengeDispatch> =
        DomainResult.Failure(AuthError.OWNER_NOT_FOUND)

    override suspend fun verifyPasswordResetOtp(mobileNumber: String, otpCode: String): DomainResult<Unit> =
        DomainResult.Failure(AuthError.OTP_INVALID)

    override suspend fun completeOtpPasswordReset(
        mobileNumber: String,
        otpCode: String,
        newPassword: String
    ): DomainResult<Unit> = DomainResult.Failure(AuthError.OTP_INVALID)

    override suspend fun resetPasswordWithRecoveryKey(
        mobileNumber: String,
        recoveryKey: String,
        newPassword: String
    ): DomainResult<String> = DomainResult.Failure(AuthError.RECOVERY_FAILED)

    override suspend fun regenerateRecoveryKey(): DomainResult<String> =
        DomainResult.Failure(AuthError.INVALID_CREDENTIALS)
}

private class FakeDairyProfileRepository : DairyProfileRepository {
    override fun observeDairyProfile(): Flow<DairyProfile?> = flowOf(null)
    override suspend fun getDairyProfile(): DairyProfile? = null
    override suspend fun saveDairyProfile(
        dairyName: String,
        dairyCode: String?,
        ownerName: String,
        mobileNumber: String,
        village: String,
        taluka: String,
        district: String,
        state: String,
        address: String,
        logoPath: String?
    ): DomainResult<DairyProfile> = DomainResult.Failure(AuthError.INVALID_CREDENTIALS)

    override suspend fun importLogoFromPicker(uri: Uri): String? = null
}

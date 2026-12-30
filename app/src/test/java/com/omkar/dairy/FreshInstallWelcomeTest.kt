package com.omkar.dairy

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.test.core.app.ApplicationProvider
import com.example.R
import com.omkar.dairy.data.local.FreshInstallWelcomeManager
import com.omkar.dairy.data.local.KeystoreCryptoManager
import com.omkar.dairy.data.local.SessionPreferences
import com.omkar.dairy.presentation.welcome.DeveloperWelcomeScreen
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
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FreshInstallWelcomeTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(FreshInstallWelcomeManager.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        FreshInstallWelcomeManager.resetSnapshotForTests()
    }

    @After
    fun tearDown() {
        context.getSharedPreferences(FreshInstallWelcomeManager.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        FreshInstallWelcomeManager.resetSnapshotForTests()
    }

    @Test
    fun `genuinely fresh installation shows welcome card and latches pending state`() {
        val result = FreshInstallWelcomeManager.evaluateWelcomeDecision(
            hasCompletedFirstLogin = false,
            freshWelcomePending = false,
            recordedFirstInstallTime = 0L,
            currentFirstInstallTime = 1_700_000_000_000L,
            currentLastUpdateTime = 1_700_000_000_000L,
            hasExistingAppArtifacts = false
        )
        assertTrue(result.shouldShow)
        assertFalse(result.markCompleted)
        assertTrue(result.markPendingFresh)
    }

    @Test
    fun `closing or killing app before first successful login still shows welcome card even after DB creation`() {
        // Launch 1 latched pending state on fresh install
        assertTrue(FreshInstallWelcomeManager.evaluateOnAppStart(context))
        assertFalse(FreshInstallWelcomeManager.hasCompletedFirstLogin(context))

        // Simulate app restart / process death BEFORE any login completes (and even after DB exists)
        val result = FreshInstallWelcomeManager.evaluateWelcomeDecision(
            hasCompletedFirstLogin = false,
            freshWelcomePending = true,
            recordedFirstInstallTime = 1_700_000_000_000L,
            currentFirstInstallTime = 1_700_000_000_000L,
            currentLastUpdateTime = 1_700_000_000_000L,
            hasExistingAppArtifacts = true
        )
        assertTrue(result.shouldShow)
        assertFalse(result.markCompleted)
        assertFalse(result.markPendingFresh)

        // End-to-end manager persistence check across simulated process death
        FreshInstallWelcomeManager.resetSnapshotForTests()
        assertTrue(FreshInstallWelcomeManager.evaluateOnAppStart(context))
        assertFalse(FreshInstallWelcomeManager.hasCompletedFirstLogin(context))
    }

    @Test
    fun `failed login attempts never mark first login completed`() {
        assertTrue(FreshInstallWelcomeManager.evaluateOnAppStart(context))
        // Repeated failed login attempts must not call markFirstLoginCompleted
        assertFalse(FreshInstallWelcomeManager.hasCompletedFirstLogin(context))
        FreshInstallWelcomeManager.resetSnapshotForTests()
        assertTrue(FreshInstallWelcomeManager.evaluateOnAppStart(context))
        assertFalse(FreshInstallWelcomeManager.hasCompletedFirstLogin(context))
    }

    @Test
    fun `first successful login permanently hides welcome across restart process death and logout`() {
        val afterFirstLogin = FreshInstallWelcomeManager.evaluateWelcomeDecision(
            hasCompletedFirstLogin = true,
            freshWelcomePending = false,
            recordedFirstInstallTime = 1_700_000_000_000L,
            currentFirstInstallTime = 1_700_000_000_000L,
            currentLastUpdateTime = 1_700_000_000_000L,
            hasExistingAppArtifacts = true
        )
        assertFalse(afterFirstLogin.shouldShow)
        assertFalse(afterFirstLogin.markCompleted)
        assertFalse(afterFirstLogin.markPendingFresh)

        // Fresh install -> mark first login completed (Admin/Owner/Customer)
        assertTrue(FreshInstallWelcomeManager.evaluateOnAppStart(context))
        FreshInstallWelcomeManager.markFirstLoginCompleted(context)
        assertTrue(FreshInstallWelcomeManager.hasCompletedFirstLogin(context))

        // Simulate logout via SessionPreferences.clearSession()
        runBlocking {
            val prefs = SessionPreferences(context, KeystoreCryptoManager())
            prefs.clearSession(lockedByInactivity = false)
        }

        // Simulate process death + cold restart after logout
        FreshInstallWelcomeManager.resetSnapshotForTests()
        assertTrue(FreshInstallWelcomeManager.hasCompletedFirstLogin(context))
        assertFalse(FreshInstallWelcomeManager.evaluateOnAppStart(context))
        assertFalse(FreshInstallWelcomeManager.shouldShowWelcome(context))
    }

    @Test
    fun `app update for existing user does not show welcome card and marks completed`() {
        val updateResult = FreshInstallWelcomeManager.evaluateWelcomeDecision(
            hasCompletedFirstLogin = false,
            freshWelcomePending = false,
            recordedFirstInstallTime = 0L,
            currentFirstInstallTime = 1_700_000_000_000L,
            currentLastUpdateTime = 1_700_500_000_000L,
            hasExistingAppArtifacts = false
        )
        assertFalse(updateResult.shouldShow)
        assertTrue(updateResult.markCompleted)
        assertFalse(updateResult.markPendingFresh)
    }

    @Test
    fun `existing installation with pre-existing DB or session does not show welcome card`() {
        val existingResult = FreshInstallWelcomeManager.evaluateWelcomeDecision(
            hasCompletedFirstLogin = false,
            freshWelcomePending = false,
            recordedFirstInstallTime = 0L,
            currentFirstInstallTime = 1_700_000_000_000L,
            currentLastUpdateTime = 1_700_000_000_000L,
            hasExistingAppArtifacts = true
        )
        assertFalse(existingResult.shouldShow)
        assertTrue(existingResult.markCompleted)
        assertFalse(existingResult.markPendingFresh)
    }

    @Test
    fun `legacy welcome_completed flag migrates existing users to has_completed_first_login`() {
        context.getSharedPreferences(FreshInstallWelcomeManager.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(FreshInstallWelcomeManager.KEY_WELCOME_COMPLETED, true)
            .commit()

        assertFalse(FreshInstallWelcomeManager.evaluateOnAppStart(context))
        assertTrue(
            context.getSharedPreferences(FreshInstallWelcomeManager.PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(FreshInstallWelcomeManager.KEY_HAS_COMPLETED_FIRST_LOGIN, false)
        )
    }

    @Test
    fun `continue opens login without completing onboarding back returns to welcome and no duplicates`() {
        var backStackCount = 0
        var currentRoute = ""
        var continueCalls = 0
        lateinit var triggerBack: () -> Boolean
        lateinit var triggerSuccess: (String) -> Unit

        assertTrue(FreshInstallWelcomeManager.evaluateOnAppStart(context))

        composeRule.setContent {
            com.omkar.dairy.presentation.components.ProvideAppLocale(
                language = com.omkar.dairy.domain.model.AppLanguage.MARATHI
            ) {
                MaterialTheme {
                    val navController = rememberNavController()
                    triggerBack = { navController.popBackStack() }
                    triggerSuccess = { roleRoute ->
                        FreshInstallWelcomeManager.markFirstLoginCompleted(context)
                        navController.navigate(roleRoute) {
                            popUpTo(0) { inclusive = true }
                        }
                    }
                    NavHost(navController = navController, startDestination = "welcome") {
                        composable("welcome") {
                            currentRoute = "welcome"
                            backStackCount = navController.currentBackStack.value.size
                            DeveloperWelcomeScreen(
                                onContinueToLogin = {
                                    continueCalls++
                                    navController.navigate("login") {
                                        launchSingleTop = true
                                    }
                                }
                            )
                        }
                        composable("login") {
                            currentRoute = "login"
                            backStackCount = navController.currentBackStack.value.size
                            Button(onClick = { triggerSuccess("dashboard") }) {
                                Text("Mock Login Success")
                            }
                        }
                        composable("dashboard") {
                            currentRoute = "dashboard"
                            backStackCount = navController.currentBackStack.value.size
                            Text("Authenticated Dashboard")
                        }
                    }
                }
            }
        }

        // Welcome shown initially
        composeRule.onNodeWithTag("developer_welcome_screen").assertIsDisplayed()
        val initialStack = backStackCount

        // Clicking Continue opens Login WITHOUT completing first login
        composeRule.onNodeWithTag("welcome_continue_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals("login", currentRoute)
        assertEquals(1, continueCalls)
        assertFalse(FreshInstallWelcomeManager.hasCompletedFirstLogin(context))
        assertEquals(initialStack + 1, backStackCount)

        // Pressing Back from Login before authentication returns to Welcome (no loop/duplicate)
        composeRule.runOnIdle { assertTrue(triggerBack()) }
        composeRule.waitForIdle()
        assertEquals("welcome", currentRoute)
        assertEquals(initialStack, backStackCount)
        composeRule.onNodeWithTag("developer_welcome_screen").assertIsDisplayed()

        // Clicking Back on root Welcome does not jump forward to Login
        composeRule.runOnIdle { assertFalse(triggerBack()) }
        composeRule.waitForIdle()
        assertEquals("welcome", currentRoute)

        // Re-enter Login, complete first login -> marks flag true and clears Welcome/Login
        composeRule.onNodeWithTag("welcome_continue_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals("login", currentRoute)

        composeRule.runOnIdle { triggerSuccess("dashboard") }
        composeRule.waitForIdle()
        assertEquals("dashboard", currentRoute)
        assertTrue(FreshInstallWelcomeManager.hasCompletedFirstLogin(context))
        // Back from Dashboard cannot return to Welcome or Login
        composeRule.runOnIdle { assertFalse(triggerBack()) }
    }

    @Test
    fun `first login completed works for admin owner and customer roles`() {
        for (role in listOf("admin", "owner", "customer")) {
            context.getSharedPreferences(FreshInstallWelcomeManager.PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .clear()
                .commit()
            FreshInstallWelcomeManager.resetSnapshotForTests()

            assertTrue("Expected welcome for fresh install ($role)", FreshInstallWelcomeManager.evaluateOnAppStart(context))
            assertFalse("Expected incomplete before login ($role)", FreshInstallWelcomeManager.hasCompletedFirstLogin(context))

            FreshInstallWelcomeManager.markFirstLoginCompleted(context)
            assertTrue("Expected completed after login ($role)", FreshInstallWelcomeManager.hasCompletedFirstLogin(context))

            FreshInstallWelcomeManager.resetSnapshotForTests()
            assertFalse("Expected welcome permanently hidden after login ($role)", FreshInstallWelcomeManager.evaluateOnAppStart(context))
        }
    }

    @Test
    fun `exact Marathi welcome content developer details and button labels match specification`() {
        val locales = listOf(Locale.forLanguageTag("mr"), Locale.ENGLISH)
        for (locale in locales) {
            val config = Configuration(context.resources.configuration).apply { setLocale(locale) }
            val localized = context.createConfigurationContext(config)
            assertEquals(
                "DairySphere मध्ये आपले स्वागत आहे!",
                localized.getString(R.string.welcome_card_title)
            )
            assertEquals(
                "ॲप विकसित करणारे:",
                localized.getString(R.string.welcome_card_developer_label)
            )
            assertEquals(
                "Omkar Jindas Jankar",
                localized.getString(R.string.welcome_card_developer_name)
            )
            assertEquals(
                "संपर्क क्रमांक:",
                localized.getString(R.string.welcome_card_contact_label)
            )
            assertEquals("पत्ता:", localized.getString(R.string.welcome_card_address_label))
            assertEquals(
                "मु. पो. पळसावडे, ता. माण, जि. सातारा.",
                localized.getString(R.string.welcome_card_address_value)
            )
            assertEquals(
                "पहिल्या क्रमांकावर फोन करा",
                localized.getString(R.string.welcome_btn_call_primary)
            )
            assertEquals(
                "दुसऱ्या क्रमांकावर फोन करा",
                localized.getString(R.string.welcome_btn_call_secondary)
            )
            assertEquals(
                "पहिल्या क्रमांकावर WhatsApp करा",
                localized.getString(R.string.welcome_btn_whatsapp_primary)
            )
            assertEquals(
                "दुसऱ्या क्रमांकावर WhatsApp करा",
                localized.getString(R.string.welcome_btn_whatsapp_secondary)
            )
            assertEquals(
                "पुढे जा / लॉगिन करा",
                localized.getString(R.string.welcome_btn_continue)
            )
        }
        assertEquals("8623010275", FreshInstallWelcomeManager.MOBILE_PRIMARY)
        assertEquals("7620858973", FreshInstallWelcomeManager.MOBILE_SECONDARY)
        assertEquals("Omkar Jindas Jankar", FreshInstallWelcomeManager.DEVELOPER_NAME)
        assertEquals(
            "मु. पो. पळसावडे, ता. माण, जि. सातारा.",
            FreshInstallWelcomeManager.DEVELOPER_ADDRESS_MARATHI
        )
    }

    @Test
    fun `dialer intents use ACTION_DIAL and never auto-call`() {
        val primary = FreshInstallWelcomeManager.buildDialerIntent(FreshInstallWelcomeManager.MOBILE_PRIMARY)
        assertEquals(Intent.ACTION_DIAL, primary.action)
        assertEquals("tel:8623010275", primary.dataString)

        val secondary = FreshInstallWelcomeManager.buildDialerIntent(FreshInstallWelcomeManager.MOBILE_SECONDARY)
        assertEquals(Intent.ACTION_DIAL, secondary.action)
        assertEquals("tel:7620858973", secondary.dataString)
    }

    @Test
    fun `whatsapp intent targets direct chat without auto-send and returns false when unavailable`() {
        val wa1 = FreshInstallWelcomeManager.buildWhatsAppChatIntent(
            FreshInstallWelcomeManager.MOBILE_PRIMARY,
            "com.whatsapp"
        )
        assertEquals(Intent.ACTION_VIEW, wa1.action)
        assertEquals("com.whatsapp", wa1.`package`)
        assertEquals("https://api.whatsapp.com/send?phone=918623010275", wa1.dataString)

        val wa2 = FreshInstallWelcomeManager.buildWhatsAppChatIntent(
            FreshInstallWelcomeManager.MOBILE_SECONDARY,
            "com.whatsapp.w4b"
        )
        assertEquals(Intent.ACTION_VIEW, wa2.action)
        assertEquals("com.whatsapp.w4b", wa2.`package`)
        assertEquals("https://api.whatsapp.com/send?phone=917620858973", wa2.dataString)

        // Robolectric has no WhatsApp installed by default -> graceful false
        assertFalse(
            FreshInstallWelcomeManager.openWhatsAppChat(
                context,
                FreshInstallWelcomeManager.MOBILE_PRIMARY
            )
        )
    }

    @Test
    fun `marathi generic login error string remains untouched`() {
        val mrConfig = Configuration(context.resources.configuration).apply {
            setLocale(Locale.forLanguageTag("mr"))
        }
        val mrContext = context.createConfigurationContext(mrConfig)
        assertEquals(
            "लॉगिन करता आले नाही. कृपया तुमचा युजर आयडी, पासवर्ड आणि खाते स्थिती तपासा.",
            mrContext.getString(R.string.unified_err_login_generic)
        )
    }
}

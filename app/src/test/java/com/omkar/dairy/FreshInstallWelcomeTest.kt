package com.omkar.dairy

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import androidx.test.core.app.ApplicationProvider
import com.example.R
import com.omkar.dairy.data.local.FreshInstallWelcomeManager
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FreshInstallWelcomeTest {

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
            welcomeCompleted = false,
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
    fun `reopening fresh installation before Continue still shows welcome card even after DB creation`() {
        val result = FreshInstallWelcomeManager.evaluateWelcomeDecision(
            welcomeCompleted = false,
            freshWelcomePending = true,
            recordedFirstInstallTime = 1_700_000_000_000L,
            currentFirstInstallTime = 1_700_000_000_000L,
            currentLastUpdateTime = 1_700_000_000_000L,
            hasExistingAppArtifacts = true
        )
        assertTrue(result.shouldShow)
        assertFalse(result.markCompleted)
        assertFalse(result.markPendingFresh)
    }

    @Test
    fun `after Continue is clicked welcome card never shows again`() {
        val afterContinue = FreshInstallWelcomeManager.evaluateWelcomeDecision(
            welcomeCompleted = true,
            freshWelcomePending = false,
            recordedFirstInstallTime = 1_700_000_000_000L,
            currentFirstInstallTime = 1_700_000_000_000L,
            currentLastUpdateTime = 1_700_000_000_000L,
            hasExistingAppArtifacts = true
        )
        assertFalse(afterContinue.shouldShow)
        assertFalse(afterContinue.markCompleted)
        assertFalse(afterContinue.markPendingFresh)

        // Verify persisted completion via manager API
        FreshInstallWelcomeManager.markWelcomeCompleted(context)
        FreshInstallWelcomeManager.resetSnapshotForTests()
        assertFalse(FreshInstallWelcomeManager.evaluateOnAppStart(context))
    }

    @Test
    fun `app update for existing user does not show welcome card and marks completed`() {
        val updateResult = FreshInstallWelcomeManager.evaluateWelcomeDecision(
            welcomeCompleted = false,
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
            welcomeCompleted = false,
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

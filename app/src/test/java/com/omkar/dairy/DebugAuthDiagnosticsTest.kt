package com.omkar.dairy

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.firestore.FirebaseFirestoreException
import com.omkar.dairy.data.admin.FirebaseAdminCloudAuthVerifier
import com.omkar.dairy.debug.DebugAuthDiagnostics
import com.omkar.dairy.debug.DebugAuthDiagnosticsDialog
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DebugAuthDiagnosticsTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private val testPersistenceKey = "TEST_PERSIST_KEY_123"
    private val testPrefsName = "${DebugAuthDiagnostics.APP_CHECK_STORE_PREFIX}$testPersistenceKey"
    private val syntheticSecret = "11112222-3333-4444-5555-66667777ABCD"

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(testPrefsName, Context.MODE_PRIVATE).edit().clear().commit()
        DebugAuthDiagnostics.clearLastDiagnostic()
    }

    @After
    fun tearDown() {
        context.getSharedPreferences(testPrefsName, Context.MODE_PRIVATE).edit().clear().commit()
        DebugAuthDiagnostics.clearLastDiagnostic()
    }

    @Test
    fun readAppCheckDebugSecret_readsExistingSecret_andNeverGeneratesWhenMissing() {
        // When absent: returns null and creates no secret
        assertNull(DebugAuthDiagnostics.readAppCheckDebugSecret(context, testPersistenceKey))
        val storedAfterRead = context.getSharedPreferences(testPrefsName, Context.MODE_PRIVATE)
            .getString(DebugAuthDiagnostics.APP_CHECK_SECRET_KEY, null)
        assertNull(storedAfterRead)

        // When present: reads exact existing SDK secret untouched
        context.getSharedPreferences(testPrefsName, Context.MODE_PRIVATE)
            .edit()
            .putString(DebugAuthDiagnostics.APP_CHECK_SECRET_KEY, syntheticSecret)
            .commit()

        assertEquals(
            syntheticSecret,
            DebugAuthDiagnostics.readAppCheckDebugSecret(context, testPersistenceKey)
        )
    }

    @Test
    fun recordStage_sanitizesSensitiveValues_andCapturesAuthAndFirestoreErrors() {
        DebugAuthDiagnostics.recordStage(
            stage = "FIREBASE_SIGN_IN",
            errorCode = "admin@example.com",
            exceptionClass = "eyJhbGciOiJSUzI1NiJ9.payload.sig",
            status = "9876543210_FAIL"
        )
        val redacted = DebugAuthDiagnostics.lastDiagnostic.value!!
        assertEquals("REDACTED", redacted.errorCode)
        assertEquals("REDACTED", redacted.exceptionClass)
        assertFalse(redacted.status.contains("9876543210"))

        FirebaseAdminCloudAuthVerifier.mapFirebaseSignInException(
            FirebaseAuthException("ERROR_APP_CHECK_FAILED", "Sensitive message should not appear")
        )
        val authSnap = DebugAuthDiagnostics.lastDiagnostic.value!!
        assertEquals("FIREBASE_SIGN_IN", authSnap.stage)
        assertEquals("ERROR_APP_CHECK_FAILED", authSnap.errorCode)
        assertEquals("FirebaseAuthException", authSnap.exceptionClass)
        assertEquals("AUTH_EXCEPTION", authSnap.status)

        FirebaseAdminCloudAuthVerifier.mapFirestoreVerificationException(
            FirebaseFirestoreException("Denied detail", FirebaseFirestoreException.Code.PERMISSION_DENIED)
        )
        val fsSnap = DebugAuthDiagnostics.lastDiagnostic.value!!
        assertEquals("FIRESTORE_ADMIN_DOC", fsSnap.stage)
        assertEquals("PERMISSION_DENIED", fsSnap.errorCode)
        assertEquals("FirebaseFirestoreException", fsSnap.exceptionClass)
        assertEquals("EXCEPTION", fsSnap.status)
    }

    @Test
    fun dialog_masksByDefault_togglesVisibility_copiesLocally_andDisplaysStage() {
        context.getSharedPreferences(testPrefsName, Context.MODE_PRIVATE)
            .edit()
            .putString(DebugAuthDiagnostics.APP_CHECK_SECRET_KEY, syntheticSecret)
            .commit()
        DebugAuthDiagnostics.recordStage(
            stage = "FIRESTORE_ADMIN_DOC",
            errorCode = "PERMISSION_DENIED",
            exceptionClass = "FirebaseFirestoreException",
            status = "EXCEPTION"
        )

        composeRule.setContent {
            MaterialTheme {
                DebugAuthDiagnosticsDialog(
                    onDismiss = {},
                    persistenceKeyOverride = testPersistenceKey
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("debug_auth_diagnostics_dialog").assertIsDisplayed()
        // Masked by default
        composeRule.onNodeWithTag("debug_token_value").assertTextContains("ABCD", substring = true)
        composeRule.onNodeWithTag("debug_token_value").assertTextContains("••••", substring = true)
        // Shows non-sensitive Admin auth diagnostic stage
        composeRule.onNodeWithTag("debug_stage_value").assertTextContains("FIRESTORE_ADMIN_DOC")
        composeRule.onNodeWithTag("debug_error_code_value").assertTextContains("PERMISSION_DENIED")
        composeRule.onNodeWithTag("debug_exception_value").assertTextContains("FirebaseFirestoreException")

        // Reveal & Hide toggle
        composeRule.onNodeWithTag("debug_token_toggle_visibility").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("debug_token_value").assertTextContains(syntheticSecret)
        composeRule.onNodeWithTag("debug_token_toggle_visibility").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("debug_token_value").assertTextContains("••••", substring = true)

        // Copy locally to clipboard
        composeRule.onNodeWithTag("debug_token_copy_button").performClick()
        composeRule.waitForIdle()
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        assertTrue(clipboard.hasPrimaryClip())
        assertEquals(syntheticSecret, clipboard.primaryClip?.getItemAt(0)?.text?.toString())
    }
}

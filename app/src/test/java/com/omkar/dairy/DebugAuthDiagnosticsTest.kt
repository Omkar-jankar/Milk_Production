package com.omkar.dairy

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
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
        DebugAuthDiagnostics.clearAllForTests()
    }

    @After
    fun tearDown() {
        context.getSharedPreferences(testPrefsName, Context.MODE_PRIVATE).edit().clear().commit()
        DebugAuthDiagnostics.clearAllForTests()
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

    @Test
    fun sequenceIncrements_andInitDiagnosticsAppearWithoutSecrets() {
        DebugAuthDiagnostics.recordInitDiagnostic(
            component = "FIREBASE_APP",
            status = "INIT_FAILED",
            errorCode = "NO_GOOGLE_APP_ID",
            exceptionClass = "IllegalStateException"
        )
        DebugAuthDiagnostics.recordInitDiagnostic(
            component = "APP_CHECK",
            status = "SKIPPED",
            errorCode = "FIREBASE_APP_NOT_READY"
        )
        DebugAuthDiagnostics.recordStage(
            stage = "AUTH_INIT",
            errorCode = "NO_DEFAULT_APP",
            exceptionClass = "IllegalStateException",
            status = "AUTH_UNAVAILABLE"
        )
        val firstSeq = DebugAuthDiagnostics.lastDiagnostic.value!!.sequence
        DebugAuthDiagnostics.recordStage(
            stage = "INPUT_VALIDATION",
            errorCode = "USER_ID_TOO_SHORT",
            status = "UI_VALIDATION_FAILED"
        )
        val secondSeq = DebugAuthDiagnostics.lastDiagnostic.value!!.sequence
        assertTrue(secondSeq > firstSeq)

        composeRule.setContent {
            MaterialTheme {
                DebugAuthDiagnosticsDialog(
                    onDismiss = {},
                    persistenceKeyOverride = testPersistenceKey
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("debug_init_apps_count").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("debug_init_firebase_app")
            .performScrollTo()
            .assertTextContains("INIT_FAILED", substring = true)
        composeRule.onNodeWithTag("debug_init_firebase_app")
            .assertTextContains("NO_GOOGLE_APP_ID", substring = true)
        composeRule.onNodeWithTag("debug_sequence_value")
            .performScrollTo()
            .assertTextContains("#$secondSeq", substring = true)
        composeRule.onNodeWithTag("debug_stage_value")
            .assertTextContains("INPUT_VALIDATION", substring = true)
    }

    @Test
    fun firebaseInitAndAppCheckAndAuth_probeWithAppResources() {
        com.google.firebase.FirebaseApp.getApps(context).forEach { it.delete() }

        val googleAppIdRes = context.resources.getIdentifier("google_app_id", "string", context.packageName)
        assertTrue("Expected google_app_id string resource under context.packageName", googleAppIdRes != 0)
        assertTrue("Expected google_app_id string resource to be non-blank", context.getString(googleAppIdRes).isNotBlank())

        val options = com.google.firebase.FirebaseOptions.fromResource(context)
        assertTrue("Expected FirebaseOptions.fromResource to return non-null options", options != null)
        assertTrue("Expected non-blank applicationId in FirebaseOptions", options!!.applicationId.isNotBlank())
        assertTrue("Expected non-blank apiKey in FirebaseOptions", options.apiKey.isNotBlank())
        assertTrue("Expected non-blank projectId in FirebaseOptions", !options.projectId.isNullOrBlank())
        assertTrue("Expected non-blank gcmSenderId in FirebaseOptions", !options.gcmSenderId.isNullOrBlank())
        assertTrue("Expected non-blank storageBucket in FirebaseOptions", !options.storageBucket.isNullOrBlank())

        val app = com.google.firebase.FirebaseApp.initializeApp(context)
        assertTrue("Expected FirebaseApp.initializeApp to succeed with generated google-services resources", app != null)
        val firebaseApp = app!!
        try {
            assertTrue("Expected non-blank FirebaseApp.persistenceKey", firebaseApp.persistenceKey.isNotBlank())

            val debugClazz = Class.forName("com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory")
            val factory = debugClazz.getMethod("getInstance").invoke(null) as com.google.firebase.appcheck.AppCheckProviderFactory
            com.google.firebase.appcheck.FirebaseAppCheck.getInstance(firebaseApp).installAppCheckProviderFactory(factory)

            val auth = com.google.firebase.auth.FirebaseAuth.getInstance(firebaseApp)
            assertEquals(firebaseApp.name, auth.app.name)

            val dbId = context.getString(com.example.R.string.firestore_database_id)
            assertTrue("Expected non-blank firestore_database_id resource", dbId.isNotBlank())
            val firestore = com.google.firebase.firestore.FirebaseFirestore.getInstance(firebaseApp, dbId)
            assertEquals(firebaseApp.name, firestore.app.name)

            val expectedPrefs = "${DebugAuthDiagnostics.APP_CHECK_STORE_PREFIX}${firebaseApp.persistenceKey}"
            var secret: String? = null
            val deadline = System.currentTimeMillis() + 3_000L
            while (System.currentTimeMillis() < deadline && secret == null) {
                secret = context.getSharedPreferences(expectedPrefs, Context.MODE_PRIVATE)
                    .getString(DebugAuthDiagnostics.APP_CHECK_SECRET_KEY, null)
                if (secret == null) Thread.sleep(50L)
            }
            if (secret.isNullOrBlank()) {
                val prefsDir = java.io.File(context.applicationInfo.dataDir, "shared_prefs")
                val prefsFiles = prefsDir.listFiles()?.map { it.name }.orEmpty()
                val provider = factory.create(firebaseApp)
                val taskField = provider.javaClass.getDeclaredField("debugSecretTask").apply { isAccessible = true }
                val task = taskField.get(provider) as com.google.android.gms.tasks.Task<*>
                val initSummary = DebugAuthDiagnostics.initDiagnostics.value.entries.joinToString { (k, v) ->
                    "$k=${v.status}/${v.errorCode}/${v.exceptionClass}"
                }
                val taskInfo = "complete=${task.isComplete},successful=${task.isSuccessful},canceled=${task.isCanceled},ex=${task.exception?.javaClass?.simpleName}:${task.exception?.message}"
                assertTrue(
                    "Secret missing! expectedPrefs=$expectedPrefs, prefsFiles=$prefsFiles, task=[$taskInfo], init=[$initSummary]",
                    false
                )
            }
            assertEquals(secret, DebugAuthDiagnostics.readAppCheckDebugSecret(context))
        } finally {
            firebaseApp.delete()
        }
    }

    @Test
    fun invalidUserId_inVerifier_updatesDiagnosticWithoutLeakingInput() = kotlinx.coroutines.runBlocking {
        val verifier = FirebaseAdminCloudAuthVerifier(context)
        val res = verifier.loginWithCredentials("not-an-email-user", "secret123")
        assertEquals(
            com.omkar.dairy.data.admin.AdminCredentialLoginResult.InvalidCredentials,
            res
        )
        val snap = DebugAuthDiagnostics.lastDiagnostic.value!!
        assertEquals("INPUT_VALIDATION", snap.stage)
        assertEquals("INVALID_FORMAT", snap.status)
        assertFalse(snap.errorCode.contains("not-an-email-user"))
        assertFalse(snap.status.contains("secret123"))
    }
}

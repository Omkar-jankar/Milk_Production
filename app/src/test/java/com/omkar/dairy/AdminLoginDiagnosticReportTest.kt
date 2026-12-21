package com.omkar.dairy

import android.content.Context
import android.content.res.Configuration
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.R
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.firestore.FirebaseFirestoreException
import com.omkar.dairy.data.admin.AdminCloudIdentity
import com.omkar.dairy.data.admin.AdminCloudVerificationResult
import com.omkar.dairy.data.admin.AdminCredentialLoginResult
import com.omkar.dairy.data.admin.AdminDiagnosticStatus
import com.omkar.dairy.data.admin.AdminLoginDiagnosticTracker
import com.omkar.dairy.data.admin.AdminLoginStage
import com.omkar.dairy.data.admin.FirebaseAdminCloudAuthVerifier
import com.omkar.dairy.data.admin.FirebaseAdminCloudAuthVerifier.Companion.AdminDocSnapshot
import com.omkar.dairy.data.local.KeystoreCryptoManager
import com.omkar.dairy.data.local.OmkarDairyDatabase
import com.omkar.dairy.data.local.SessionPreferences
import com.omkar.dairy.data.repository.AdminRepositoryImpl
import com.omkar.dairy.data.repository.CustomerAuthRepositoryImpl
import com.omkar.dairy.data.repository.DairyProfileRepositoryImpl
import com.omkar.dairy.data.repository.OwnerRepositoryImpl
import com.omkar.dairy.data.repository.ReceiptRepositoryImpl
import com.omkar.dairy.domain.model.AccountStatus
import com.omkar.dairy.domain.model.AuthError
import com.omkar.dairy.domain.model.CustomerRegistrationRequest
import com.omkar.dairy.domain.model.CustomerStatus
import com.omkar.dairy.domain.model.DomainResult
import com.omkar.dairy.domain.model.MilkType
import com.omkar.dairy.domain.model.OwnerRegistrationRequest
import com.omkar.dairy.domain.model.SubscriptionPaymentStatus
import com.omkar.dairy.domain.model.SubscriptionPlanType
import com.omkar.dairy.domain.model.UnifiedLoginOutcome
import com.omkar.dairy.presentation.auth.AuthViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AdminLoginDiagnosticReportTest {

    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var context: Context
    private lateinit var db: OmkarDairyDatabase
    private lateinit var sessionPrefs: SessionPreferences
    private lateinit var verifier: TestAdminCloudAuthVerifier
    private lateinit var adminRepo: AdminRepositoryImpl
    private lateinit var ownerRepo: OwnerRepositoryImpl
    private lateinit var dairyProfileRepo: DairyProfileRepositoryImpl
    private lateinit var customerAuthRepo: CustomerAuthRepositoryImpl
    private lateinit var authViewModel: AuthViewModel

    private val expectedUid = FirebaseAdminCloudAuthVerifier.EXISTING_GLOBAL_ADMIN_UID
    private val testEmail = "admin-diag@example.com"
    private val testPassword = "Diag#StrongPassword2026!"
    private val testMobile = "9876543210"
    private val testToken = "eyJhbGciOiJSUzI1NiIsInR5cCI6IkpXVCJ9.SENSITIVE_TOKEN_PAYLOAD"

    private val validAdminDoc = AdminDocSnapshot(
        exists = true,
        uid = expectedUid,
        email = testEmail,
        adminName = "Global Admin",
        mobileNumber = testMobile,
        adminCode = "ADM-001",
        role = "ADMIN",
        status = "ACTIVE",
        active = true,
        serverSessionVersion = 2L
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        AdminLoginDiagnosticTracker.debugEnabledOverrideForTests = true
        AdminLoginDiagnosticTracker.clear()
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
        dairyProfileRepo = DairyProfileRepositoryImpl(context, db, sessionPrefs)
        val receiptRepo = ReceiptRepositoryImpl(context, db)
        customerAuthRepo = CustomerAuthRepositoryImpl(db, sessionPrefs, receiptRepo, context)
        authViewModel = AuthViewModel(ownerRepo, dairyProfileRepo)
    }

    @After
    fun tearDown() {
        AdminLoginDiagnosticTracker.clear()
        AdminLoginDiagnosticTracker.debugEnabledOverrideForTests = null
        db.close()
        Dispatchers.resetMain()
    }

    private fun assertReportContainsNoPiiOrSecrets(reportText: String) {
        assertFalse("Report leaked email", reportText.contains(testEmail))
        assertFalse("Report leaked password", reportText.contains(testPassword))
        assertFalse("Report leaked UID", reportText.contains(expectedUid))
        assertFalse("Report leaked mobile", reportText.contains(testMobile))
        assertFalse("Report leaked token", reportText.contains(testToken))
    }

    @Test
    fun `successful admin login records PASS across verified stages and ROOM_SYNC`() = runBlocking {
        AdminLoginDiagnosticTracker.beginAttempt(timestampMillis = 1234L)
        AdminLoginDiagnosticTracker.recordStage(AdminLoginStage.INPUT_VALIDATION, AdminDiagnosticStatus.PASS)
        AdminLoginDiagnosticTracker.recordStage(AdminLoginStage.AUTH_INIT, AdminDiagnosticStatus.PASS)
        AdminLoginDiagnosticTracker.recordStage(AdminLoginStage.FIRESTORE_INIT, AdminDiagnosticStatus.PASS)
        AdminLoginDiagnosticTracker.recordStage(AdminLoginStage.FIREBASE_SIGN_IN, AdminDiagnosticStatus.PASS)

        val identityResult = FirebaseAdminCloudAuthVerifier.evaluateAdminIdentity(
            signedInUid = expectedUid,
            expectedAdminUid = expectedUid,
            isAdminClaim = true,
            roleClaim = "ADMIN",
            claimVersion = 1L,
            userEmailFallback = testEmail,
            doc = validAdminDoc
        )
        assertTrue(identityResult is AdminCloudVerificationResult.Verified)

        val beforeRoomSync = AdminLoginDiagnosticTracker.report.value!!
        assertEquals(AdminDiagnosticStatus.PASS, beforeRoomSync.stage(AdminLoginStage.UID_CHECK).status)
        assertEquals(AdminDiagnosticStatus.PASS, beforeRoomSync.stage(AdminLoginStage.CLAIMS_CHECK).status)
        assertEquals(AdminDiagnosticStatus.PASS, beforeRoomSync.stage(AdminLoginStage.FIRESTORE_ADMIN_DOC).status)
        assertEquals(AdminDiagnosticStatus.PASS, beforeRoomSync.stage(AdminLoginStage.VERIFIED).status)
        assertReportContainsNoPiiOrSecrets(beforeRoomSync.formatPlainTextReport())

        verifier.loginCredentialsHandler = { _, _ ->
            AdminLoginDiagnosticTracker.beginAttempt(timestampMillis = 2000L)
            AdminLoginDiagnosticTracker.recordStage(AdminLoginStage.FIREBASE_SIGN_IN, AdminDiagnosticStatus.PASS)
            AdminLoginDiagnosticTracker.recordStage(AdminLoginStage.POST_AUTH_VERIFY, AdminDiagnosticStatus.PASS)
            AdminCredentialLoginResult.Verified(
                AdminCloudIdentity(
                    uid = expectedUid,
                    email = testEmail,
                    adminName = "Global Admin",
                    mobileNumber = testMobile,
                    adminCode = "ADM-001",
                    claimVersion = 1L,
                    serverSessionVersion = 2L
                )
            )
        }
        val outcome = ownerRepo.loginUnified(testEmail, testPassword)
        assertEquals(DomainResult.Success(UnifiedLoginOutcome.AdminDashboard), outcome)

        val report = AdminLoginDiagnosticTracker.report.value!!
        assertEquals(AdminDiagnosticStatus.PASS, report.stage(AdminLoginStage.ROOM_SYNC).status)
        assertReportContainsNoPiiOrSecrets(report.formatPlainTextReport())
    }

    @Test
    fun `wrong password records FIREBASE_SIGN_IN FAIL with error code and downstream NOT_REACHED`() {
        AdminLoginDiagnosticTracker.beginAttempt()
        val res = FirebaseAdminCloudAuthVerifier.mapFirebaseSignInException(
            FirebaseAuthInvalidCredentialsException("ERROR_WRONG_PASSWORD", "Bad password $testPassword")
        )
        assertEquals(AdminCredentialLoginResult.InvalidCredentials, res)

        val report = AdminLoginDiagnosticTracker.report.value!!
        val signIn = report.stage(AdminLoginStage.FIREBASE_SIGN_IN)
        assertEquals(AdminDiagnosticStatus.FAIL, signIn.status)
        assertEquals("ERROR_WRONG_PASSWORD", signIn.errorCode)
        assertEquals("FirebaseAuthInvalidCredentialsException", signIn.exceptionClass)
        assertEquals(AdminDiagnosticStatus.NOT_REACHED, report.stage(AdminLoginStage.UID_CHECK).status)
        assertEquals(AdminDiagnosticStatus.NOT_REACHED, report.stage(AdminLoginStage.CLAIMS_CHECK).status)
        assertEquals(AdminDiagnosticStatus.NOT_REACHED, report.stage(AdminLoginStage.FIRESTORE_ADMIN_DOC).status)
        assertReportContainsNoPiiOrSecrets(report.formatPlainTextReport())
    }

    @Test
    fun `network failure records NETWORK_ERROR and downstream NOT_REACHED`() {
        AdminLoginDiagnosticTracker.beginAttempt()
        val res = FirebaseAdminCloudAuthVerifier.mapFirebaseSignInException(
            FirebaseNetworkException("No connection")
        )
        assertEquals(AdminCredentialLoginResult.ServerError("NETWORK_ERROR"), res)

        val report = AdminLoginDiagnosticTracker.report.value!!
        val signIn = report.stage(AdminLoginStage.FIREBASE_SIGN_IN)
        assertEquals(AdminDiagnosticStatus.FAIL, signIn.status)
        assertEquals("NETWORK_ERROR", signIn.errorCode)
        assertEquals(AdminDiagnosticStatus.NOT_REACHED, report.stage(AdminLoginStage.VERIFIED).status)
        assertReportContainsNoPiiOrSecrets(report.formatPlainTextReport())
    }

    @Test
    fun `wrong UID records UID_CHECK FAIL and uidMatchesExpected false`() {
        AdminLoginDiagnosticTracker.beginAttempt()
        val res = FirebaseAdminCloudAuthVerifier.evaluateAdminIdentity(
            signedInUid = "wrong_uid_value_123",
            expectedAdminUid = expectedUid,
            isAdminClaim = true,
            roleClaim = "ADMIN",
            claimVersion = 1L,
            userEmailFallback = testEmail,
            doc = validAdminDoc
        )
        assertEquals(AdminCloudVerificationResult.InsufficientPrivileges, res)

        val report = AdminLoginDiagnosticTracker.report.value!!
        val uidStage = report.stage(AdminLoginStage.UID_CHECK)
        assertEquals(AdminDiagnosticStatus.FAIL, uidStage.status)
        assertEquals(false, uidStage.flags["uidMatchesExpected"])
        assertEquals(AdminDiagnosticStatus.NOT_REACHED, report.stage(AdminLoginStage.CLAIMS_CHECK).status)
        assertEquals(AdminDiagnosticStatus.NOT_REACHED, report.stage(AdminLoginStage.FIRESTORE_ADMIN_DOC).status)
        assertReportContainsNoPiiOrSecrets(report.formatPlainTextReport())
    }

    @Test
    fun `missing claims records UID_CHECK PASS and CLAIMS_CHECK FAIL`() {
        AdminLoginDiagnosticTracker.beginAttempt()
        val res = FirebaseAdminCloudAuthVerifier.evaluateAdminIdentity(
            signedInUid = expectedUid,
            expectedAdminUid = expectedUid,
            isAdminClaim = false,
            roleClaim = "USER",
            claimVersion = 1L,
            userEmailFallback = testEmail,
            doc = validAdminDoc
        )
        assertEquals(AdminCloudVerificationResult.InsufficientPrivileges, res)

        val report = AdminLoginDiagnosticTracker.report.value!!
        assertEquals(AdminDiagnosticStatus.PASS, report.stage(AdminLoginStage.UID_CHECK).status)
        val claimsStage = report.stage(AdminLoginStage.CLAIMS_CHECK)
        assertEquals(AdminDiagnosticStatus.FAIL, claimsStage.status)
        assertEquals(false, claimsStage.flags["adminClaimTrue"])
        assertEquals(false, claimsStage.flags["roleMatchesAdmin"])
        assertEquals(AdminDiagnosticStatus.NOT_REACHED, report.stage(AdminLoginStage.FIRESTORE_ADMIN_DOC).status)
        assertReportContainsNoPiiOrSecrets(report.formatPlainTextReport())
    }

    @Test
    fun `firestore permission denied records PERMISSION_DENIED safely`() {
        AdminLoginDiagnosticTracker.beginAttempt()
        val res = FirebaseAdminCloudAuthVerifier.mapFirestoreVerificationException(
            FirebaseFirestoreException(
                "Missing or insufficient permissions for $testEmail token=$testToken",
                FirebaseFirestoreException.Code.PERMISSION_DENIED
            )
        )
        assertEquals(AdminCloudVerificationResult.InsufficientPrivileges, res)

        val report = AdminLoginDiagnosticTracker.report.value!!
        val docStage = report.stage(AdminLoginStage.FIRESTORE_ADMIN_DOC)
        assertEquals(AdminDiagnosticStatus.FAIL, docStage.status)
        assertEquals("PERMISSION_DENIED", docStage.errorCode)
        assertEquals("FirebaseFirestoreException", docStage.exceptionClass)
        assertReportContainsNoPiiOrSecrets(report.formatPlainTextReport())
    }

    @Test
    fun `inactive admin document records statusActive and activeFlag false`() {
        AdminLoginDiagnosticTracker.beginAttempt()
        val res = FirebaseAdminCloudAuthVerifier.evaluateAdminIdentity(
            signedInUid = expectedUid,
            expectedAdminUid = expectedUid,
            isAdminClaim = true,
            roleClaim = "ADMIN",
            claimVersion = 1L,
            userEmailFallback = testEmail,
            doc = validAdminDoc.copy(status = "INACTIVE", active = false)
        )
        assertEquals(AdminCloudVerificationResult.AccountDisabled, res)

        val report = AdminLoginDiagnosticTracker.report.value!!
        val docStage = report.stage(AdminLoginStage.FIRESTORE_ADMIN_DOC)
        assertEquals(AdminDiagnosticStatus.FAIL, docStage.status)
        assertEquals(false, docStage.flags["docStatusActive"])
        assertEquals(false, docStage.flags["docActiveFlag"])
        assertReportContainsNoPiiOrSecrets(report.formatPlainTextReport())
    }

    @Test
    fun `sanitization redacts PII emails passwords and tokens from diagnostic report`() {
        AdminLoginDiagnosticTracker.beginAttempt()
        AdminLoginDiagnosticTracker.recordStage(
            stage = AdminLoginStage.FIREBASE_SIGN_IN,
            status = AdminDiagnosticStatus.FAIL,
            errorCode = testEmail,
            exceptionClass = "Bearer $testToken",
            flags = mapOf(
                "safeFlag" to true,
                testPassword to true
            )
        )

        val report = AdminLoginDiagnosticTracker.report.value!!
        val signIn = report.stage(AdminLoginStage.FIREBASE_SIGN_IN)
        assertEquals("REDACTED", signIn.errorCode)
        assertEquals("REDACTED", signIn.exceptionClass)
        assertEquals(true, signIn.flags["safeFlag"])
        assertFalse(signIn.flags.containsKey(testPassword))
        assertReportContainsNoPiiOrSecrets(report.formatPlainTextReport())
    }

    @Test
    fun `release mode override disables tracking completely and clear resets state`() {
        AdminLoginDiagnosticTracker.debugEnabledOverrideForTests = false
        AdminLoginDiagnosticTracker.beginAttempt()
        AdminLoginDiagnosticTracker.recordStage(AdminLoginStage.FIREBASE_SIGN_IN, AdminDiagnosticStatus.FAIL, errorCode = "NETWORK_ERROR")
        assertNull(AdminLoginDiagnosticTracker.report.value)

        AdminLoginDiagnosticTracker.debugEnabledOverrideForTests = true
        AdminLoginDiagnosticTracker.beginAttempt()
        assertNotNull(AdminLoginDiagnosticTracker.report.value)
        authViewModel.clearDiagnosticReport()
        assertNull(authViewModel.diagnosticReport.value)
    }

    @Test
    fun `owner and customer logins clear prior admin report and marathi error string is preserved`() = runBlocking {
        // Seed owner & customer after establishing a valid admin session
        verifier.loginCredentialsHandler = { _, _ ->
            AdminCredentialLoginResult.Verified(
                AdminCloudIdentity(
                    uid = expectedUid,
                    email = testEmail,
                    adminName = "Global Admin",
                    mobileNumber = testMobile,
                    adminCode = "ADM-001",
                    claimVersion = 1L,
                    serverSessionVersion = 2L
                )
            )
        }
        assertEquals(DomainResult.Success(UnifiedLoginOutcome.AdminDashboard), ownerRepo.loginUnified(testEmail, testPassword))

        val ownerRes = adminRepo.registerOwner(
            OwnerRegistrationRequest(
                ownerName = "Test Owner",
                mobileNumber = "9123456780",
                alternateMobile = null,
                email = "owner-diag-test@example.com",
                fullAddress = "Main Road",
                village = "Pune",
                taluka = "Pune",
                district = "Pune",
                state = "Maharashtra",
                dairyName = "Test Dairy",
                dairyCode = "TD-10",
                dairyContactNumber = "9123456780",
                password = "Owner#Password123!",
                initialStatus = AccountStatus.ACTIVE,
                planType = SubscriptionPlanType.MONTHLY,
                validFrom = "2026-01-01",
                validTill = "2026-12-31",
                paymentStatus = SubscriptionPaymentStatus.PAID
            )
        )
        assertTrue(ownerRes is DomainResult.Success<*>)
        adminRepo.logoutAdmin()

        verifier.result = AdminCloudVerificationResult.NotSignedIn
        assertEquals(
            DomainResult.Success(UnifiedLoginOutcome.OwnerDashboard),
            ownerRepo.loginUnified("9123456780", "Owner#Password123!")
        )

        val custCreated = (customerAuthRepo.registerCustomerWithLogin(
            CustomerRegistrationRequest(
                customerName = "Test Customer",
                mobileNumber = "9123456781",
                fullAddress = "Main Road",
                village = "Pune",
                milkType = MilkType.COW,
                password = "Cust#Password123!",
                status = CustomerStatus.ACTIVE,
                accountStartDate = "2026-12-01",
                remarks = null
            )
        ) as DomainResult.Success).data
        ownerRepo.logout()

        // Populate a fake prior Admin diagnostic report
        AdminLoginDiagnosticTracker.beginAttempt()
        AdminLoginDiagnosticTracker.recordStage(AdminLoginStage.FIREBASE_SIGN_IN, AdminDiagnosticStatus.FAIL, errorCode = "ERROR_WRONG_PASSWORD")
        assertNotNull(AdminLoginDiagnosticTracker.report.value)

        // Failed Owner login must clear prior Admin report and never populate a new one
        val ownerFail = ownerRepo.loginUnified("9123456780", "WrongPass!")
        assertEquals(DomainResult.Failure(AuthError.INVALID_CREDENTIALS), ownerFail)
        assertNull(AdminLoginDiagnosticTracker.report.value)

        // Populate again and test failed Customer login
        AdminLoginDiagnosticTracker.beginAttempt()
        AdminLoginDiagnosticTracker.recordStage(AdminLoginStage.FIREBASE_SIGN_IN, AdminDiagnosticStatus.FAIL, errorCode = "ERROR_WRONG_PASSWORD")
        val custFail = ownerRepo.loginUnified(custCreated.customer.customerCode, "WrongPass!")
        assertEquals(DomainResult.Failure(AuthError.INVALID_CREDENTIALS), custFail)
        assertNull(AdminLoginDiagnosticTracker.report.value)

        // Verify Marathi generic error message is preserved identically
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

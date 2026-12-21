package com.omkar.dairy

import android.content.Context
import android.content.res.Configuration
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.R
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.FirebaseTooManyRequestsException
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.firestore.FirebaseFirestoreException
import com.omkar.dairy.data.admin.AdminCloudIdentity
import com.omkar.dairy.data.admin.AdminCloudVerificationResult
import com.omkar.dairy.data.admin.AdminCredentialLoginResult
import com.omkar.dairy.data.admin.FirebaseAdminCloudAuthVerifier
import com.omkar.dairy.data.admin.FirebaseAdminCloudAuthVerifier.Companion.AdminDocSnapshot
import com.omkar.dairy.data.local.KeystoreCryptoManager
import com.omkar.dairy.data.local.OmkarDairyDatabase
import com.omkar.dairy.data.local.SessionPreferences
import com.omkar.dairy.data.repository.AdminRepositoryImpl
import com.omkar.dairy.data.repository.CustomerAuthRepositoryImpl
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
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AdminCloudAuthVerifierDiagnosticTest {

    private lateinit var context: Context
    private lateinit var db: OmkarDairyDatabase
    private lateinit var sessionPrefs: SessionPreferences
    private lateinit var verifier: TestAdminCloudAuthVerifier
    private lateinit var adminRepo: AdminRepositoryImpl
    private lateinit var ownerRepo: OwnerRepositoryImpl
    private lateinit var customerAuthRepo: CustomerAuthRepositoryImpl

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
        ShadowLog.clear()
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
        val receiptRepo = ReceiptRepositoryImpl(context, db)
        customerAuthRepo = CustomerAuthRepositoryImpl(db, sessionPrefs, receiptRepo, context)
    }

    @After
    fun tearDown() {
        assertLogsContainNoPiiOrSecrets()
        db.close()
    }

    private fun loggedMessages(tag: String = "AdminCloudAuth"): List<String> {
        return ShadowLog.getLogsForTag(tag).map { it.msg.orEmpty() }
    }

    private fun assertLogsContainNoPiiOrSecrets() {
        val allLogs = ShadowLog.getLogs().joinToString("\n") { it.msg.orEmpty() }
        assertFalse("Log leaked test email", allLogs.contains(testEmail))
        assertFalse("Log leaked test password", allLogs.contains(testPassword))
        assertFalse("Log leaked Admin UID", allLogs.contains(expectedUid))
        assertFalse("Log leaked test mobile", allLogs.contains(testMobile))
        assertFalse("Log leaked token", allLogs.contains(testToken))
    }

    @Test
    fun `1_correctAdminCredentials_and_successfulAdminLogin`() = runBlocking {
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
        val identity = (identityResult as AdminCloudVerificationResult.Verified).identity
        assertEquals(expectedUid, identity.uid)
        assertEquals("ADM-001", identity.adminCode)
        assertTrue(loggedMessages().any { it.contains("STAGE=VERIFIED result=OK") })

        verifier.loginCredentialsHandler = { id, pw ->
            if (id.equals(testEmail, ignoreCase = true) && pw == testPassword) {
                AdminCredentialLoginResult.Verified(identity)
            } else {
                AdminCredentialLoginResult.InvalidCredentials
            }
        }
        val loginRes = ownerRepo.loginUnified(testEmail, testPassword)
        assertEquals(DomainResult.Success(UnifiedLoginOutcome.AdminDashboard), loginRes)
        assertEquals(1, db.adminAccountDao().getAdminCount())
        assertEquals("ADM-001", db.adminAccountDao().getAdmin()?.adminCode)
    }

    @Test
    fun `2_incorrectPassword_mapsToInvalidCredentials_andLogsErrorCode`() {
        val ex = FirebaseAuthInvalidCredentialsException("ERROR_WRONG_PASSWORD", "wrong password $testPassword")
        val res = FirebaseAdminCloudAuthVerifier.mapFirebaseSignInException(ex)
        assertEquals(AdminCredentialLoginResult.InvalidCredentials, res)
        assertTrue(loggedMessages().any { it.contains("STAGE=FIREBASE_SIGN_IN result=INVALID_CREDENTIALS code=ERROR_WRONG_PASSWORD") })
    }

    @Test
    fun `3_incorrectEmail_and_invalidFormat_returnInvalidCredentials`() = runBlocking {
        val ex = FirebaseAuthInvalidUserException("ERROR_USER_NOT_FOUND", "no user $testEmail")
        val res = FirebaseAdminCloudAuthVerifier.mapFirebaseSignInException(ex)
        assertEquals(AdminCredentialLoginResult.InvalidCredentials, res)
        assertTrue(loggedMessages().any { it.contains("STAGE=FIREBASE_SIGN_IN result=INVALID_USER code=ERROR_USER_NOT_FOUND") })

        val realVerifier = FirebaseAdminCloudAuthVerifier(context)
        assertEquals(
            AdminCredentialLoginResult.InvalidCredentials,
            realVerifier.loginWithCredentials("not-an-email", testPassword)
        )
        assertTrue(loggedMessages().any { it.contains("STAGE=INPUT_VALIDATION result=INVALID_FORMAT") })
    }

    @Test
    fun `4_networkUnavailable_mapsToNetworkError_andLogsStage`() {
        val ex = FirebaseNetworkException("network unreachable")
        val res = FirebaseAdminCloudAuthVerifier.mapFirebaseSignInException(ex)
        assertEquals(AdminCredentialLoginResult.ServerError("NETWORK_ERROR"), res)
        assertTrue(loggedMessages().any { it.contains("STAGE=FIREBASE_SIGN_IN result=NETWORK_ERROR") })
    }

    @Test
    fun `5_disabledAccount_and_rateLimited_and_genericAuthException`() {
        val disabled = FirebaseAuthInvalidUserException("ERROR_USER_DISABLED", "disabled")
        assertEquals(
            AdminCredentialLoginResult.AccountDisabled,
            FirebaseAdminCloudAuthVerifier.mapFirebaseSignInException(disabled)
        )
        assertTrue(loggedMessages().any { it.contains("STAGE=FIREBASE_SIGN_IN result=INVALID_USER code=ERROR_USER_DISABLED") })

        val tooMany = FirebaseTooManyRequestsException("throttled")
        assertEquals(
            AdminCredentialLoginResult.RateLimited,
            FirebaseAdminCloudAuthVerifier.mapFirebaseSignInException(tooMany)
        )
        assertTrue(loggedMessages().any { it.contains("STAGE=FIREBASE_SIGN_IN result=RATE_LIMITED") })

        val providerDisabled = FirebaseAuthException("ERROR_OPERATION_NOT_ALLOWED", "disabled provider $testToken")
        assertEquals(
            AdminCredentialLoginResult.ServerError("ERROR_OPERATION_NOT_ALLOWED"),
            FirebaseAdminCloudAuthVerifier.mapFirebaseSignInException(providerDisabled)
        )
        assertTrue(loggedMessages().any { it.contains("STAGE=FIREBASE_SIGN_IN result=AUTH_EXCEPTION code=ERROR_OPERATION_NOT_ALLOWED") })
    }

    @Test
    fun `6_wrongUid_rejected_andLogsUidCheckMismatch`() {
        val res = FirebaseAdminCloudAuthVerifier.evaluateAdminIdentity(
            signedInUid = "different_attacker_uid",
            expectedAdminUid = expectedUid,
            isAdminClaim = true,
            roleClaim = "ADMIN",
            claimVersion = 1L,
            userEmailFallback = testEmail,
            doc = validAdminDoc.copy(uid = "different_attacker_uid")
        )
        assertEquals(AdminCloudVerificationResult.InsufficientPrivileges, res)
        assertTrue(loggedMessages().any { it.contains("STAGE=UID_CHECK result=MISMATCH") })
    }

    @Test
    fun `7_missingAdminClaims_rejected_andLogsClaimsCheck`() {
        val res = FirebaseAdminCloudAuthVerifier.evaluateAdminIdentity(
            signedInUid = expectedUid,
            expectedAdminUid = expectedUid,
            isAdminClaim = false,
            roleClaim = "ADMIN",
            claimVersion = 1L,
            userEmailFallback = testEmail,
            doc = validAdminDoc
        )
        assertEquals(AdminCloudVerificationResult.InsufficientPrivileges, res)
        assertTrue(loggedMessages().any { it.contains("STAGE=CLAIMS_CHECK result=INVALID adminClaim=false roleMatchesAdmin=true") })
    }

    @Test
    fun `8_incorrectAdminRole_inClaimOrFirestoreDoc_rejected`() {
        val badClaimRole = FirebaseAdminCloudAuthVerifier.evaluateAdminIdentity(
            signedInUid = expectedUid,
            expectedAdminUid = expectedUid,
            isAdminClaim = true,
            roleClaim = "OWNER",
            claimVersion = 1L,
            userEmailFallback = testEmail,
            doc = validAdminDoc
        )
        assertEquals(AdminCloudVerificationResult.InsufficientPrivileges, badClaimRole)
        assertTrue(loggedMessages().any { it.contains("STAGE=CLAIMS_CHECK result=INVALID adminClaim=true roleMatchesAdmin=false") })

        val badDocRole = FirebaseAdminCloudAuthVerifier.evaluateAdminIdentity(
            signedInUid = expectedUid,
            expectedAdminUid = expectedUid,
            isAdminClaim = true,
            roleClaim = "ADMIN",
            claimVersion = 1L,
            userEmailFallback = testEmail,
            doc = validAdminDoc.copy(role = "OWNER")
        )
        assertEquals(AdminCloudVerificationResult.InsufficientPrivileges, badDocRole)
        assertTrue(loggedMessages().any { it.contains("STAGE=FIRESTORE_ADMIN_DOC result=IDENTITY_MISMATCH uidMatch=true roleMatch=false") })
    }

    @Test
    fun `9_missingAdminFirestoreDoc_rejected_andLogsMissing`() {
        val res = FirebaseAdminCloudAuthVerifier.evaluateAdminIdentity(
            signedInUid = expectedUid,
            expectedAdminUid = expectedUid,
            isAdminClaim = true,
            roleClaim = "ADMIN",
            claimVersion = 1L,
            userEmailFallback = testEmail,
            doc = AdminDocSnapshot(exists = false)
        )
        assertEquals(AdminCloudVerificationResult.InsufficientPrivileges, res)
        assertTrue(loggedMessages().any { it.contains("STAGE=FIRESTORE_ADMIN_DOC result=MISSING") })
    }

    @Test
    fun `10_inactiveAdminStatus_and_falseActiveFlag_rejected`() {
        val suspendedStatus = FirebaseAdminCloudAuthVerifier.evaluateAdminIdentity(
            signedInUid = expectedUid,
            expectedAdminUid = expectedUid,
            isAdminClaim = true,
            roleClaim = "ADMIN",
            claimVersion = 1L,
            userEmailFallback = testEmail,
            doc = validAdminDoc.copy(status = "SUSPENDED", active = true)
        )
        assertEquals(AdminCloudVerificationResult.AccountDisabled, suspendedStatus)
        assertTrue(loggedMessages().any { it.contains("STAGE=FIRESTORE_ADMIN_DOC result=INACTIVE statusActive=false activeFlag=true") })

        val inactiveFlag = FirebaseAdminCloudAuthVerifier.evaluateAdminIdentity(
            signedInUid = expectedUid,
            expectedAdminUid = expectedUid,
            isAdminClaim = true,
            roleClaim = "ADMIN",
            claimVersion = 1L,
            userEmailFallback = testEmail,
            doc = validAdminDoc.copy(status = "ACTIVE", active = false)
        )
        assertEquals(AdminCloudVerificationResult.AccountDisabled, inactiveFlag)
        assertTrue(loggedMessages().any { it.contains("STAGE=FIRESTORE_ADMIN_DOC result=INACTIVE statusActive=true activeFlag=false") })
    }

    @Test
    fun `11_firestorePermissionFailure_and_unavailable_handledSafely`() {
        val permEx = FirebaseFirestoreException("denied", FirebaseFirestoreException.Code.PERMISSION_DENIED)
        assertEquals(
            AdminCloudVerificationResult.InsufficientPrivileges,
            FirebaseAdminCloudAuthVerifier.mapFirestoreVerificationException(permEx)
        )
        assertTrue(loggedMessages().any { it.contains("STAGE=FIRESTORE_ADMIN_DOC result=EXCEPTION code=PERMISSION_DENIED") })

        val unavailableEx = FirebaseFirestoreException("offline", FirebaseFirestoreException.Code.UNAVAILABLE)
        assertEquals(
            AdminCloudVerificationResult.ServerError("UNAVAILABLE"),
            FirebaseAdminCloudAuthVerifier.mapFirestoreVerificationException(unavailableEx)
        )
        assertTrue(loggedMessages().any { it.contains("STAGE=FIRESTORE_ADMIN_DOC result=EXCEPTION code=UNAVAILABLE") })
    }

    @Test
    fun `12_marathiGenericErrorPreserved_and_ownerAndCustomerLoginUnaffected`() = runBlocking {
        // Verify Marathi generic login error string is untouched.
        val mrConfig = Configuration(context.resources.configuration).apply {
            setLocale(Locale.forLanguageTag("mr"))
        }
        val mrContext = context.createConfigurationContext(mrConfig)
        assertEquals(
            "लॉगिन करता आले नाही. कृपया तुमचा युजर आयडी, पासवर्ड आणि खाते स्थिती तपासा.",
            mrContext.getString(R.string.unified_err_login_generic)
        )

        // Verify Owner and Customer logins still succeed unaffected.
        // Establish verified Admin session before registering an Owner.
        val adminIdentity = AdminCloudIdentity(
            uid = expectedUid,
            email = testEmail,
            adminName = "Global Admin",
            mobileNumber = testMobile,
            adminCode = "ADM-001",
            claimVersion = 1L,
            serverSessionVersion = 1L
        )
        verifier.loginCredentialsHandler = { id, pw ->
            if (id.equals(testEmail, ignoreCase = true) && pw == testPassword) {
                AdminCredentialLoginResult.Verified(adminIdentity)
            } else {
                AdminCredentialLoginResult.InvalidCredentials
            }
        }
        assertEquals(
            DomainResult.Success(UnifiedLoginOutcome.AdminDashboard),
            ownerRepo.loginUnified(testEmail, testPassword)
        )
        val ownerCreated = adminRepo.registerOwner(
            OwnerRegistrationRequest(
                ownerName = "Demo Owner",
                mobileNumber = "9844444444",
                alternateMobile = null,
                email = "owner-diag@example.com",
                fullAddress = "Main Road",
                village = "DemoVillage",
                taluka = "DemoTaluka",
                district = "Pune",
                state = "Maharashtra",
                dairyName = "Demo Dairy",
                dairyCode = "DD-10",
                dairyContactNumber = "9844444444",
                password = "OwnerPass1",
                initialStatus = AccountStatus.ACTIVE,
                planType = SubscriptionPlanType.YEARLY,
                validFrom = "2026-01-01",
                validTill = "2026-12-31",
                paymentStatus = SubscriptionPaymentStatus.PAID
            )
        )
        assertTrue(ownerCreated is DomainResult.Success<*>)
        adminRepo.logoutAdmin()

        verifier.result = AdminCloudVerificationResult.NotSignedIn
        assertEquals(
            DomainResult.Success(UnifiedLoginOutcome.OwnerDashboard),
            ownerRepo.loginUnified("9844444444", "OwnerPass1")
        )

        val custCreated = (customerAuthRepo.registerCustomerWithLogin(
            CustomerRegistrationRequest(
                customerName = "Demo Customer",
                mobileNumber = "9733333333",
                fullAddress = "Main Road",
                village = "DemoVillage",
                milkType = MilkType.BOTH,
                password = "CustPass1",
                status = CustomerStatus.ACTIVE,
                accountStartDate = "2026-12-01",
                remarks = null
            )
        ) as DomainResult.Success).data
        ownerRepo.logout()

        assertEquals(
            DomainResult.Success(UnifiedLoginOutcome.CustomerDashboard),
            ownerRepo.loginUnified(custCreated.customer.customerCode, "CustPass1")
        )
        customerAuthRepo.logoutCustomer()

        // Confirm unauthorized Admin error still maps to AuthError.UNAUTHORIZED_ADMIN_ACCESS
        verifier.loginCredentialsHandler = { _, _ -> AdminCredentialLoginResult.InsufficientPrivileges }
        assertEquals(
            DomainResult.Failure(AuthError.UNAUTHORIZED_ADMIN_ACCESS),
            ownerRepo.loginUnified(testEmail, testPassword)
        )
    }
}

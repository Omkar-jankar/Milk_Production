package com.omkar.dairy.data.admin

import android.app.Activity
import android.content.Context
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import com.example.BuildConfig
import com.example.R
import com.omkar.dairy.debug.DebugAuthDiagnostics
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.FirebaseTooManyRequestsException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Source
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

/**
 * Verified server-side Global Admin identity resolved from Firebase Auth ID token custom claims
 * (`admin == true && role == "ADMIN"`), matching the existing Global Admin UID, AND an active
 * `/admins/{uid}` Firestore document.
 */
data class AdminCloudIdentity(
    val uid: String,
    val email: String,
    val adminName: String,
    val mobileNumber: String,
    val adminCode: String,
    val claimVersion: Long = 1L,
    val serverSessionVersion: Long = 1L
)

sealed interface AdminCloudVerificationResult {
    data class Verified(val identity: AdminCloudIdentity) : AdminCloudVerificationResult
    data object NotSignedIn : AdminCloudVerificationResult
    data object NotProvisioned : AdminCloudVerificationResult
    data object InsufficientPrivileges : AdminCloudVerificationResult
    data object AccountDisabled : AdminCloudVerificationResult
    data class ServerError(val reason: String? = null) : AdminCloudVerificationResult
}

sealed interface AdminCredentialLoginResult {
    data class Verified(val identity: AdminCloudIdentity) : AdminCredentialLoginResult
    data object InvalidCredentials : AdminCredentialLoginResult
    data object AccountLocked : AdminCredentialLoginResult
    data object RateLimited : AdminCredentialLoginResult
    data object AccountDisabled : AdminCredentialLoginResult
    data object InsufficientPrivileges : AdminCredentialLoginResult
    data class ServerError(val reason: String? = null) : AdminCredentialLoginResult
}

sealed interface AdminCredentialSetupResult {
    data class Completed(val uid: String, val adminCode: String) : AdminCredentialSetupResult
    data object AlreadyLocked : AdminCredentialSetupResult
    data object UserIdTaken : AdminCredentialSetupResult
    data object InvalidUserId : AdminCredentialSetupResult
    data object WeakPassword : AdminCredentialSetupResult
    data object PasswordMismatch : AdminCredentialSetupResult
    data object Unauthorized : AdminCredentialSetupResult
    data class ServerError(val reason: String? = null) : AdminCredentialSetupResult
}

interface AdminCloudAuthVerifier {
    suspend fun verifyCurrentAdmin(forceRefresh: Boolean = true): AdminCloudVerificationResult
    suspend fun isAdminProvisionedOnServer(): Boolean
    fun observeAdminProvisionedOnServer(): Flow<Boolean>
    suspend fun isAdminSetupCompletedOnServer(): Boolean = true
    fun observeAdminSetupCompletedOnServer(): Flow<Boolean> = flowOf(true)
    suspend fun completeOneTimeAdminSetup(
        userId: String,
        password: String,
        confirmPassword: String,
        setupCode: String
    ): AdminCredentialSetupResult = AdminCredentialSetupResult.AlreadyLocked
    suspend fun loginWithCredentials(
        userId: String,
        password: String
    ): AdminCredentialLoginResult = AdminCredentialLoginResult.InvalidCredentials
    suspend fun signInWithGoogle(activity: Activity): Result<AdminCloudIdentity>
    suspend fun signOut()
    fun currentFirebaseUid(): String?
}

/**
 * Pure Firebase Spark (Free Plan) compatible verifier backed strictly by:
 * - Native Firebase Authentication Email/Password (`signInWithEmailAndPassword`)
 * - Forced ID token custom claim verification (`admin == true && role == "ADMIN"`)
 * - Existing Global Admin UID enforcement (`EXISTING_GLOBAL_ADMIN_UID`)
 * - Server-read active `/admins/{uid}` document in the named project Firestore database
 *
 * Security invariants:
 * - Zero dependency on Cloud Functions, Secret Manager, or Blaze-only services.
 * - Never calls `signInAnonymously()`.
 * - Never falls back to parameterless `FirebaseFirestore.getInstance()`.
 * - Never exposes public in-app Admin setup (setup is permanently locked on client and run
 *   exclusively via the trusted developer Admin SDK CLI).
 * - Never stores passwords, hashes, or setup secrets in the app or client-readable Firestore docs.
 * - Fails closed on missing claims, wrong UID, inactive status, missing doc, or server errors.
 */
class FirebaseAdminCloudAuthVerifier(
    private val context: Context?,
    private val expectedAdminUid: String = EXISTING_GLOBAL_ADMIN_UID
) : AdminCloudAuthVerifier {

    companion object {
        private const val TAG = "AdminCloudAuth"
        const val EXISTING_GLOBAL_ADMIN_UID = "h9K4s20x5LOQ9tOHUBxreDj9GZU2"
        const val COLLECTION_ADMINS = "admins"
        const val COLLECTION_APP_CONFIG = "app_config"
        const val DOC_ADMIN_PROVISIONING = "admin_provisioning"
        const val CLAIM_ADMIN = "admin"
        const val CLAIM_ROLE = "role"
        const val CLAIM_VERSION = "adminClaimVersion"
        const val ROLE_ADMIN = "ADMIN"
        const val STATUS_ACTIVE = "ACTIVE"
        const val DEFAULT_ADMIN_CODE = "ADM-001"
        private const val ERROR_USER_DISABLED = "ERROR_USER_DISABLED"
        private val EMAIL_REGEX = Regex("^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")

        private fun logStage(stage: String, detail: String) {
            Log.w(TAG, "STAGE=$stage $detail")
            if (BuildConfig.DEBUG) {
                val kv = detail.split(" ")
                    .mapNotNull { token ->
                        val idx = token.indexOf('=')
                        if (idx <= 0 || idx >= token.lastIndex) null
                        else token.substring(0, idx) to token.substring(idx + 1)
                    }
                    .toMap()
                DebugAuthDiagnostics.recordStage(
                    stage = stage,
                    errorCode = kv["code"] ?: kv["reason"],
                    exceptionClass = kv["exception"],
                    status = kv["result"] ?: kv["outcome"]
                )
            }
        }

        /**
         * Pure internal evaluator mirroring the exact Firestore document fields read from `/admins/{uid}`
         * so security checks and safe stage logs are directly unit-testable without mocking Firebase SDK.
         */
        internal data class AdminDocSnapshot(
            val exists: Boolean,
            val uid: String = "",
            val email: String = "",
            val adminName: String = "",
            val mobileNumber: String = "",
            val adminCode: String = "",
            val role: String = "",
            val status: String = "",
            val active: Boolean = false,
            val serverSessionVersion: Long = 1L
        )

        internal fun evaluateAdminIdentity(
            signedInUid: String,
            expectedAdminUid: String,
            isAdminClaim: Boolean,
            roleClaim: String?,
            claimVersion: Long,
            userEmailFallback: String,
            doc: AdminDocSnapshot
        ): AdminCloudVerificationResult {
            // 1. Verify Firebase UID strictly matches the existing Global Admin UID.
            if (expectedAdminUid.isNotBlank() && signedInUid != expectedAdminUid) {
                logStage("UID_CHECK", "result=MISMATCH")
                return AdminCloudVerificationResult.InsufficientPrivileges
            }

            // 2. Verify server-issued custom claims.
            if (!isAdminClaim || roleClaim != ROLE_ADMIN) {
                logStage(
                    "CLAIMS_CHECK",
                    "result=INVALID adminClaim=$isAdminClaim roleMatchesAdmin=${roleClaim == ROLE_ADMIN}"
                )
                return AdminCloudVerificationResult.InsufficientPrivileges
            }

            // 3. Verify active /admins/{uid} Firestore document fields.
            if (!doc.exists) {
                logStage("FIRESTORE_ADMIN_DOC", "result=MISSING")
                return AdminCloudVerificationResult.InsufficientPrivileges
            }
            if (doc.uid != signedInUid || doc.role != ROLE_ADMIN) {
                logStage(
                    "FIRESTORE_ADMIN_DOC",
                    "result=IDENTITY_MISMATCH uidMatch=${doc.uid == signedInUid} roleMatch=${doc.role == ROLE_ADMIN}"
                )
                return AdminCloudVerificationResult.InsufficientPrivileges
            }
            if (doc.status != STATUS_ACTIVE || !doc.active) {
                logStage(
                    "FIRESTORE_ADMIN_DOC",
                    "result=INACTIVE statusActive=${doc.status == STATUS_ACTIVE} activeFlag=${doc.active}"
                )
                return AdminCloudVerificationResult.AccountDisabled
            }

            logStage("VERIFIED", "result=OK")
            return AdminCloudVerificationResult.Verified(
                AdminCloudIdentity(
                    uid = signedInUid,
                    email = doc.email.ifBlank { userEmailFallback },
                    adminName = doc.adminName.ifBlank { "Global Admin" },
                    mobileNumber = doc.mobileNumber,
                    adminCode = doc.adminCode.ifBlank { DEFAULT_ADMIN_CODE },
                    claimVersion = claimVersion,
                    serverSessionVersion = doc.serverSessionVersion
                )
            )
        }

        internal fun mapFirestoreVerificationException(
            e: FirebaseFirestoreException
        ): AdminCloudVerificationResult {
            logStage("FIRESTORE_ADMIN_DOC", "result=EXCEPTION code=${e.code.name} exception=${e.javaClass.simpleName}")
            return if (e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                AdminCloudVerificationResult.InsufficientPrivileges
            } else {
                AdminCloudVerificationResult.ServerError(e.code.name)
            }
        }

        internal fun mapFirebaseSignInException(e: Exception): AdminCredentialLoginResult {
            return when (e) {
                is FirebaseAuthInvalidUserException -> {
                    logStage(
                        "FIREBASE_SIGN_IN",
                        "result=INVALID_USER code=${e.errorCode} exception=${e.javaClass.simpleName}"
                    )
                    if (e.errorCode == ERROR_USER_DISABLED) {
                        AdminCredentialLoginResult.AccountDisabled
                    } else {
                        AdminCredentialLoginResult.InvalidCredentials
                    }
                }
                is FirebaseAuthInvalidCredentialsException -> {
                    logStage(
                        "FIREBASE_SIGN_IN",
                        "result=INVALID_CREDENTIALS code=${e.errorCode} exception=${e.javaClass.simpleName}"
                    )
                    AdminCredentialLoginResult.InvalidCredentials
                }
                is FirebaseTooManyRequestsException -> {
                    logStage("FIREBASE_SIGN_IN", "result=RATE_LIMITED exception=${e.javaClass.simpleName}")
                    AdminCredentialLoginResult.RateLimited
                }
                is FirebaseNetworkException -> {
                    logStage("FIREBASE_SIGN_IN", "result=NETWORK_ERROR code=NETWORK_ERROR exception=${e.javaClass.simpleName}")
                    AdminCredentialLoginResult.ServerError("NETWORK_ERROR")
                }
                is com.google.firebase.auth.FirebaseAuthException -> {
                    logStage(
                        "FIREBASE_SIGN_IN",
                        "result=AUTH_EXCEPTION code=${e.errorCode} exception=${e.javaClass.simpleName}"
                    )
                    AdminCredentialLoginResult.ServerError(e.errorCode.ifBlank { "AUTH_ERROR" })
                }
                else -> {
                    logStage(
                        "FIREBASE_SIGN_IN",
                        "result=ERROR exception=${e.javaClass.simpleName}"
                    )
                    AdminCredentialLoginResult.ServerError("AUTH_ERROR")
                }
            }
        }
    }

    private fun classifyInitThrowable(t: Throwable): String {
        val msg = t.message.orEmpty()
        return when {
            msg.contains("Default FirebaseApp is not initialized", ignoreCase = true) -> "NO_DEFAULT_APP"
            msg.contains("google_app_id", ignoreCase = true) -> "NO_GOOGLE_APP_ID"
            msg.contains("not found", ignoreCase = true) -> "RESOURCE_OR_CLASS_MISSING"
            t is LinkageError -> "LINKAGE_ERROR"
            t is IllegalStateException -> "ILLEGAL_STATE"
            t is SecurityException -> "SECURITY_EXCEPTION"
            else -> "INIT_EXCEPTION"
        }
    }

    private data class AuthResolution(
        val auth: FirebaseAuth?,
        val errorCode: String? = null,
        val exceptionClass: String? = null
    )

    private fun resolveAuthWithDiagnostics(): AuthResolution {
        val ctx = context
        if (ctx != null) {
            val existingApps = runCatching { FirebaseApp.getApps(ctx) }.getOrNull()
            if (existingApps.isNullOrEmpty()) {
                val initResult = try {
                    FirebaseApp.initializeApp(ctx)
                } catch (t: Throwable) {
                    val code = classifyInitThrowable(t)
                    val ex = t.javaClass.simpleName
                    if (BuildConfig.DEBUG) {
                        DebugAuthDiagnostics.recordInitDiagnostic(
                            component = "FIREBASE_APP",
                            status = "INIT_FAILED",
                            errorCode = code,
                            exceptionClass = ex
                        )
                    }
                    logStage("FIREBASE_INIT", "result=INIT_FAILED code=$code exception=$ex")
                    return AuthResolution(null, code, ex)
                }
                if (initResult == null) {
                    val hasGoogleAppId = runCatching {
                        val resId = ctx.resources.getIdentifier("google_app_id", "string", ctx.packageName)
                        resId != 0 && ctx.getString(resId).isNotBlank()
                    }.getOrDefault(false)
                    val code = if (hasGoogleAppId) "INIT_RETURNED_NULL" else "NO_GOOGLE_APP_ID"
                    if (BuildConfig.DEBUG) {
                        DebugAuthDiagnostics.recordInitDiagnostic(
                            component = "FIREBASE_APP",
                            status = "NULL_RETURN",
                            errorCode = code
                        )
                    }
                    logStage("FIREBASE_INIT", "result=NULL_RETURN code=$code")
                    return AuthResolution(null, code, null)
                }
                if (BuildConfig.DEBUG) {
                    DebugAuthDiagnostics.recordInitDiagnostic(
                        component = "FIREBASE_APP",
                        status = "INITIALIZED_FALLBACK"
                    )
                }
                logStage("FIREBASE_INIT", "result=OK")
            }
        }
        return try {
            val auth = FirebaseAuth.getInstance()
            if (BuildConfig.DEBUG) {
                DebugAuthDiagnostics.recordInitDiagnostic(
                    component = "FIREBASE_AUTH",
                    status = "OK"
                )
            }
            AuthResolution(auth)
        } catch (t: Throwable) {
            val code = classifyInitThrowable(t)
            val ex = t.javaClass.simpleName
            if (BuildConfig.DEBUG) {
                DebugAuthDiagnostics.recordInitDiagnostic(
                    component = "FIREBASE_AUTH",
                    status = "AUTH_UNAVAILABLE",
                    errorCode = code,
                    exceptionClass = ex
                )
            }
            AuthResolution(null, code, ex)
        }
    }

    private fun resolveAuth(): FirebaseAuth? = resolveAuthWithDiagnostics().auth

    private fun resolveFirestore(): FirebaseFirestore? {
        val ctx = context ?: return null
        return try {
            val dbId = ctx.getString(R.string.firestore_database_id)
            val db = FirebaseFirestore.getInstance(FirebaseApp.getInstance(), dbId)
            if (BuildConfig.DEBUG) {
                DebugAuthDiagnostics.recordInitDiagnostic(
                    component = "FIRESTORE",
                    status = "OK"
                )
            }
            db
        } catch (t: Throwable) {
            val code = classifyInitThrowable(t)
            val ex = t.javaClass.simpleName
            if (BuildConfig.DEBUG) {
                DebugAuthDiagnostics.recordInitDiagnostic(
                    component = "FIRESTORE",
                    status = "FIRESTORE_UNAVAILABLE",
                    errorCode = code,
                    exceptionClass = ex
                )
            }
            logStage("FIRESTORE_INIT", "result=FIRESTORE_UNAVAILABLE code=$code exception=$ex")
            null
        }
    }

    override fun currentFirebaseUid(): String? {
        return resolveAuth()?.currentUser?.uid?.takeIf { it.isNotBlank() }
    }

    override suspend fun verifyCurrentAdmin(forceRefresh: Boolean): AdminCloudVerificationResult {
        val resolution = resolveAuthWithDiagnostics()
        val auth = resolution.auth ?: run {
            val codePart = resolution.errorCode?.let { " code=$it" }.orEmpty()
            val exPart = resolution.exceptionClass?.let { " exception=$it" }.orEmpty()
            logStage("AUTH_INIT", "result=AUTH_UNAVAILABLE$codePart$exPart")
            return AdminCloudVerificationResult.NotSignedIn
        }
        val user = auth.currentUser ?: run {
            logStage("AUTH_INIT", "result=NO_CURRENT_USER")
            return AdminCloudVerificationResult.NotSignedIn
        }
        val firestore = resolveFirestore() ?: run {
            return AdminCloudVerificationResult.ServerError("Firestore database is unavailable")
        }

        return try {
            // 1. Verify Firebase UID strictly matches the existing Global Admin UID.
            if (expectedAdminUid.isNotBlank() && user.uid != expectedAdminUid) {
                logStage("UID_CHECK", "result=MISMATCH")
                return AdminCloudVerificationResult.InsufficientPrivileges
            }

            // 2. Force-refresh ID token and verify server-issued custom claims.
            val tokenResult = user.getIdToken(forceRefresh).await()
            val claims = tokenResult.claims
            val isAdminClaim = claims[CLAIM_ADMIN] == true
            val roleClaim = claims[CLAIM_ROLE] as? String
            if (!isAdminClaim || roleClaim != ROLE_ADMIN) {
                logStage(
                    "CLAIMS_CHECK",
                    "result=INVALID adminClaim=$isAdminClaim roleMatchesAdmin=${roleClaim == ROLE_ADMIN}"
                )
                return AdminCloudVerificationResult.InsufficientPrivileges
            }

            // 3. Verify active /admins/{uid} Firestore document from the server.
            val source = if (forceRefresh) Source.SERVER else Source.DEFAULT
            val doc = firestore.collection(COLLECTION_ADMINS)
                .document(user.uid)
                .get(source)
                .await()

            val snapshot = AdminDocSnapshot(
                exists = doc.exists(),
                uid = doc.getString("uid").orEmpty(),
                email = doc.getString("email").orEmpty(),
                adminName = doc.getString("adminName").orEmpty(),
                mobileNumber = doc.getString("mobileNumber").orEmpty(),
                adminCode = doc.getString("adminCode").orEmpty(),
                role = doc.getString("role").orEmpty(),
                status = doc.getString("status").orEmpty(),
                active = doc.getBoolean("active") == true,
                serverSessionVersion = (doc.get("sessionVersion") as? Number)?.toLong() ?: 1L
            )
            val claimVersion = (claims[CLAIM_VERSION] as? Number)?.toLong() ?: 1L
            evaluateAdminIdentity(
                signedInUid = user.uid,
                expectedAdminUid = expectedAdminUid,
                isAdminClaim = isAdminClaim,
                roleClaim = roleClaim,
                claimVersion = claimVersion,
                userEmailFallback = user.email.orEmpty(),
                doc = snapshot
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: FirebaseFirestoreException) {
            mapFirestoreVerificationException(e)
        } catch (e: Exception) {
            logStage("VERIFY_CURRENT_ADMIN", "result=ERROR exception=${e.javaClass.simpleName}")
            AdminCloudVerificationResult.ServerError(e.message)
        }
    }

    override suspend fun isAdminProvisionedOnServer(): Boolean {
        val firestore = resolveFirestore() ?: return false
        return try {
            val snap = firestore.collection(COLLECTION_APP_CONFIG)
                .document(DOC_ADMIN_PROVISIONING)
                .get(Source.SERVER)
                .await()
            snap.exists() && snap.getBoolean("provisioned") == true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Failed to query server admin provisioning status: ${e.javaClass.simpleName}")
            false
        }
    }

    override fun observeAdminProvisionedOnServer(): Flow<Boolean> = callbackFlow {
        val firestore = resolveFirestore()
        if (firestore == null) {
            trySend(false)
            close()
            return@callbackFlow
        }
        val registration = firestore.collection(COLLECTION_APP_CONFIG)
            .document(DOC_ADMIN_PROVISIONING)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    Log.w(TAG, "Provisioning status listener error: ${error.code}")
                    trySend(false)
                    return@addSnapshotListener
                }
                trySend(snapshot != null && snapshot.exists() && snapshot.getBoolean("provisioned") == true)
            }
        awaitClose { registration.remove() }
    }

    /**
     * Public in-app one-time Admin setup is permanently disabled on the Spark architecture.
     * Initial password setup runs exclusively from the developer-only Admin SDK CLI.
     */
    override suspend fun isAdminSetupCompletedOnServer(): Boolean = true

    override fun observeAdminSetupCompletedOnServer(): Flow<Boolean> = flowOf(true)

    override suspend fun completeOneTimeAdminSetup(
        userId: String,
        password: String,
        confirmPassword: String,
        setupCode: String
    ): AdminCredentialSetupResult = AdminCredentialSetupResult.AlreadyLocked

    /**
     * Authenticates the existing Global Admin using native Firebase Auth Email/Password
     * (Spark Plan compatible, zero Cloud Functions), then immediately force-refreshes and
     * verifies the UID, custom claims, and active `/admins/{uid}` Firestore document.
     */
    override suspend fun loginWithCredentials(
        userId: String,
        password: String
    ): AdminCredentialLoginResult = withContext(Dispatchers.IO) {
        val email = userId.trim()
        val emailFormatValid = EMAIL_REGEX.matches(email)
        val passwordNotEmpty = password.isNotEmpty()
        if (!emailFormatValid || !passwordNotEmpty) {
            logStage(
                "INPUT_VALIDATION",
                "result=INVALID_FORMAT emailMatches=$emailFormatValid passwordEmpty=${!passwordNotEmpty}"
            )
            return@withContext AdminCredentialLoginResult.InvalidCredentials
        }

        logStage("INPUT_VALIDATION", "result=FORMAT_OK")

        val resolution = resolveAuthWithDiagnostics()
        val auth = resolution.auth ?: run {
            val codePart = resolution.errorCode?.let { " code=$it" }.orEmpty()
            val exPart = resolution.exceptionClass?.let { " exception=$it" }.orEmpty()
            logStage("AUTH_INIT", "result=AUTH_UNAVAILABLE$codePart$exPart")
            return@withContext AdminCredentialLoginResult.ServerError("AUTH_UNAVAILABLE")
        }

        logStage("AUTH_REQUEST", "result=STARTED")
        try {
            auth.signInWithEmailAndPassword(email, password).await()
            logStage("FIREBASE_SIGN_IN", "result=OK")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return@withContext mapFirebaseSignInException(e)
        }

        when (val verified = verifyCurrentAdmin(forceRefresh = true)) {
            is AdminCloudVerificationResult.Verified -> {
                logStage("POST_AUTH_VERIFY", "outcome=VERIFIED")
                AdminCredentialLoginResult.Verified(verified.identity)
            }
            is AdminCloudVerificationResult.AccountDisabled -> {
                logStage("POST_AUTH_VERIFY", "outcome=ACCOUNT_DISABLED")
                signOut()
                AdminCredentialLoginResult.AccountDisabled
            }
            is AdminCloudVerificationResult.InsufficientPrivileges -> {
                logStage("POST_AUTH_VERIFY", "outcome=INSUFFICIENT_PRIVILEGES")
                signOut()
                AdminCredentialLoginResult.InsufficientPrivileges
            }
            is AdminCloudVerificationResult.NotProvisioned -> {
                logStage("POST_AUTH_VERIFY", "outcome=NOT_PROVISIONED")
                signOut()
                AdminCredentialLoginResult.InsufficientPrivileges
            }
            is AdminCloudVerificationResult.NotSignedIn -> {
                logStage("POST_AUTH_VERIFY", "outcome=NOT_SIGNED_IN")
                signOut()
                AdminCredentialLoginResult.InsufficientPrivileges
            }
            is AdminCloudVerificationResult.ServerError -> {
                logStage("POST_AUTH_VERIFY", "outcome=SERVER_ERROR reason=${verified.reason ?: "UNKNOWN"}")
                signOut()
                AdminCredentialLoginResult.ServerError(verified.reason)
            }
        }
    }

    override suspend fun signInWithGoogle(activity: Activity): Result<AdminCloudIdentity> {
        return try {
            val webClientIdResId = activity.resources.getIdentifier(
                "default_web_client_id",
                "string",
                activity.packageName
            )
            val webClientId = if (webClientIdResId != 0) activity.getString(webClientIdResId) else ""
            if (webClientId.isBlank()) {
                return Result.failure(IllegalStateException("Missing default_web_client_id"))
            }
            val option = GetSignInWithGoogleOption.Builder(webClientId).build()
            val request = GetCredentialRequest.Builder()
                .addCredentialOption(option)
                .build()
            val credentialManager = CredentialManager.create(activity)
            val response = credentialManager.getCredential(activity, request)
            val tokenCredential = GoogleIdTokenCredential.createFrom(response.credential.data)
            val firebaseCredential = GoogleAuthProvider.getCredential(tokenCredential.idToken, null)
            val auth = resolveAuth()
                ?: return Result.failure(IllegalStateException("FirebaseAuth is unavailable"))
            auth.signInWithCredential(firebaseCredential).await()

            when (val verified = verifyCurrentAdmin(forceRefresh = true)) {
                is AdminCloudVerificationResult.Verified -> Result.success(verified.identity)
                is AdminCloudVerificationResult.AccountDisabled -> {
                    signOut()
                    Result.failure(SecurityException("Global Admin account is disabled."))
                }
                is AdminCloudVerificationResult.NotProvisioned -> {
                    signOut()
                    Result.failure(SecurityException("Global Admin has not been provisioned on the server."))
                }
                is AdminCloudVerificationResult.InsufficientPrivileges -> {
                    signOut()
                    Result.failure(SecurityException("Signed-in account does not hold verified Global Admin privileges."))
                }
                is AdminCloudVerificationResult.NotSignedIn -> {
                    Result.failure(SecurityException("Sign-in did not establish an active Firebase session."))
                }
                is AdminCloudVerificationResult.ServerError -> {
                    signOut()
                    Result.failure(IllegalStateException(verified.reason ?: "Unable to verify Admin claim with server."))
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: GetCredentialCancellationException) {
            Log.w(TAG, "Admin Google Sign-In cancelled")
            Result.failure(e)
        } catch (e: Exception) {
            Log.w(TAG, "Admin Google Sign-In failed: ${e.javaClass.simpleName}")
            Result.failure(e)
        }
    }

    override suspend fun signOut() {
        withContext(NonCancellable) {
            runCatching { resolveAuth()?.signOut() }
            context?.let { ctx ->
                runCatching {
                    CredentialManager.create(ctx)
                        .clearCredentialState(ClearCredentialStateRequest())
                }
            }
        }
    }
}

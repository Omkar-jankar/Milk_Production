package com.omkar.dairy.data.admin

import android.app.Activity
import android.content.Context
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import com.example.R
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
    }

    private fun resolveAuth(): FirebaseAuth? = runCatching { FirebaseAuth.getInstance() }.getOrNull()

    private fun resolveFirestore(): FirebaseFirestore? {
        val ctx = context ?: return null
        return runCatching {
            val dbId = ctx.getString(R.string.firestore_database_id)
            FirebaseFirestore.getInstance(FirebaseApp.getInstance(), dbId)
        }.getOrNull()
    }

    override fun currentFirebaseUid(): String? {
        return resolveAuth()?.currentUser?.uid?.takeIf { it.isNotBlank() }
    }

    override suspend fun verifyCurrentAdmin(forceRefresh: Boolean): AdminCloudVerificationResult {
        val auth = resolveAuth() ?: return AdminCloudVerificationResult.NotSignedIn
        val user = auth.currentUser ?: return AdminCloudVerificationResult.NotSignedIn
        val firestore = resolveFirestore()
            ?: return AdminCloudVerificationResult.ServerError("Firestore database is unavailable")

        return try {
            // 1. Verify Firebase UID strictly matches the existing Global Admin UID.
            if (expectedAdminUid.isNotBlank() && user.uid != expectedAdminUid) {
                return AdminCloudVerificationResult.InsufficientPrivileges
            }

            // 2. Force-refresh ID token and verify server-issued custom claims.
            val tokenResult = user.getIdToken(forceRefresh).await()
            val claims = tokenResult.claims
            val isAdminClaim = claims[CLAIM_ADMIN] == true
            val roleClaim = claims[CLAIM_ROLE] as? String
            if (!isAdminClaim || roleClaim != ROLE_ADMIN) {
                return AdminCloudVerificationResult.InsufficientPrivileges
            }

            // 3. Verify active /admins/{uid} Firestore document from the server.
            val source = if (forceRefresh) Source.SERVER else Source.DEFAULT
            val doc = firestore.collection(COLLECTION_ADMINS)
                .document(user.uid)
                .get(source)
                .await()

            if (!doc.exists()) {
                return AdminCloudVerificationResult.InsufficientPrivileges
            }
            val docUid = doc.getString("uid").orEmpty()
            val docRole = doc.getString("role").orEmpty()
            val docStatus = doc.getString("status").orEmpty()
            val docActive = doc.getBoolean("active") == true

            if (docUid != user.uid || docRole != ROLE_ADMIN) {
                return AdminCloudVerificationResult.InsufficientPrivileges
            }
            if (docStatus != STATUS_ACTIVE || !docActive) {
                return AdminCloudVerificationResult.AccountDisabled
            }

            val claimVersion = (claims[CLAIM_VERSION] as? Number)?.toLong() ?: 1L
            val serverSessionVersion = (doc.get("sessionVersion") as? Number)?.toLong() ?: 1L

            AdminCloudVerificationResult.Verified(
                AdminCloudIdentity(
                    uid = user.uid,
                    email = doc.getString("email").orEmpty().ifBlank { user.email.orEmpty() },
                    adminName = doc.getString("adminName").orEmpty().ifBlank { "Global Admin" },
                    mobileNumber = doc.getString("mobileNumber").orEmpty(),
                    adminCode = doc.getString("adminCode").orEmpty().ifBlank { DEFAULT_ADMIN_CODE },
                    claimVersion = claimVersion,
                    serverSessionVersion = serverSessionVersion
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: FirebaseFirestoreException) {
            if (e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                AdminCloudVerificationResult.InsufficientPrivileges
            } else {
                Log.w(TAG, "Admin verification Firestore error: ${e.code}")
                AdminCloudVerificationResult.ServerError(e.code.name)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Admin verification failed", e)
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
            Log.w(TAG, "Failed to query server admin provisioning status", e)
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
        if (!EMAIL_REGEX.matches(email) || password.isEmpty()) {
            return@withContext AdminCredentialLoginResult.InvalidCredentials
        }

        val auth = resolveAuth()
            ?: return@withContext AdminCredentialLoginResult.ServerError("AUTH_UNAVAILABLE")

        try {
            auth.signInWithEmailAndPassword(email, password).await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: FirebaseAuthInvalidUserException) {
            return@withContext if (e.errorCode == ERROR_USER_DISABLED) {
                AdminCredentialLoginResult.AccountDisabled
            } else {
                AdminCredentialLoginResult.InvalidCredentials
            }
        } catch (e: FirebaseAuthInvalidCredentialsException) {
            return@withContext AdminCredentialLoginResult.InvalidCredentials
        } catch (e: FirebaseTooManyRequestsException) {
            return@withContext AdminCredentialLoginResult.RateLimited
        } catch (e: FirebaseNetworkException) {
            return@withContext AdminCredentialLoginResult.ServerError("NETWORK_ERROR")
        } catch (e: Exception) {
            Log.w(TAG, "Admin email/password sign-in failed")
            return@withContext AdminCredentialLoginResult.ServerError("AUTH_ERROR")
        }

        when (val verified = verifyCurrentAdmin(forceRefresh = true)) {
            is AdminCloudVerificationResult.Verified -> {
                AdminCredentialLoginResult.Verified(verified.identity)
            }
            is AdminCloudVerificationResult.AccountDisabled -> {
                signOut()
                AdminCredentialLoginResult.AccountDisabled
            }
            is AdminCloudVerificationResult.InsufficientPrivileges,
            is AdminCloudVerificationResult.NotProvisioned,
            is AdminCloudVerificationResult.NotSignedIn -> {
                signOut()
                AdminCredentialLoginResult.InsufficientPrivileges
            }
            is AdminCloudVerificationResult.ServerError -> {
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
            Log.w(TAG, "Admin Google Sign-In failed", e)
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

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
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Source
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

/**
 * Verified server-side Global Admin identity resolved from Firebase Auth ID token custom claims
 * (`admin == true && role == "ADMIN"`) AND the active `/admins/{uid}` Firestore document.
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

interface AdminCloudAuthVerifier {
    suspend fun verifyCurrentAdmin(forceRefresh: Boolean = true): AdminCloudVerificationResult
    suspend fun isAdminProvisionedOnServer(): Boolean
    fun observeAdminProvisionedOnServer(): Flow<Boolean>
    suspend fun signInWithGoogle(activity: Activity): Result<AdminCloudIdentity>
    suspend fun signOut()
    fun currentFirebaseUid(): String?
}

/**
 * Production verifier backed strictly by Firebase Authentication (Google Sign-In via
 * Jetpack Credential Manager) and the named project Firestore database (`R.string.firestore_database_id`).
 *
 * Security invariants:
 * - Never calls `signInAnonymously()` or `signInWithEmailAndPassword()`.
 * - Never falls back to parameterless `FirebaseFirestore.getInstance()`.
 * - Fails closed when Firebase is unavailable, unauthenticated, missing claims, or disabled.
 */
class FirebaseAdminCloudAuthVerifier(
    private val context: Context?
) : AdminCloudAuthVerifier {

    companion object {
        private const val TAG = "AdminCloudAuth"
        const val COLLECTION_ADMINS = "admins"
        const val COLLECTION_APP_CONFIG = "app_config"
        const val DOC_ADMIN_PROVISIONING = "admin_provisioning"
        const val CLAIM_ADMIN = "admin"
        const val CLAIM_ROLE = "role"
        const val CLAIM_VERSION = "adminClaimVersion"
        const val ROLE_ADMIN = "ADMIN"
        const val STATUS_ACTIVE = "ACTIVE"
        const val DEFAULT_ADMIN_CODE = "ADM-001"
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
            val tokenResult = user.getIdToken(forceRefresh).await()
            val claims = tokenResult.claims
            val isAdminClaim = claims[CLAIM_ADMIN] == true
            val roleClaim = claims[CLAIM_ROLE] as? String
            if (!isAdminClaim || roleClaim != ROLE_ADMIN) {
                return AdminCloudVerificationResult.InsufficientPrivileges
            }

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
        val auth = resolveAuth() ?: return false
        if (auth.currentUser == null) return false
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
        val auth = resolveAuth()
        val firestore = resolveFirestore()
        if (auth == null || firestore == null || auth.currentUser == null) {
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

    override suspend fun signInWithGoogle(activity: Activity): Result<AdminCloudIdentity> {
        return try {
            val webClientId = activity.getString(R.string.default_web_client_id)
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

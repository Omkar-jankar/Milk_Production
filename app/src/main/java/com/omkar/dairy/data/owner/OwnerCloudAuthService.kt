package com.omkar.dairy.data.owner

import android.content.Context
import android.util.Log
import com.example.R
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.FirebaseTooManyRequestsException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.Source
import com.omkar.dairy.domain.model.AccountStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Locale

/**
 * Cloud-safe Dairy Owner profile projected to `/owners/{ownerUid}` in Firestore.
 * Security invariant: NEVER contains plaintext passwords, password hashes, salts, or recovery keys.
 */
data class CloudOwnerProfile(
    val ownerUid: String,
    val ownerCode: String,
    val tenantDairyId: String,
    val authEmail: String,
    val ownerName: String,
    val mobileNumber: String,
    val alternateMobile: String? = null,
    val email: String? = null,
    val fullAddress: String = "",
    val village: String = "",
    val taluka: String = "",
    val district: String = "",
    val state: String = "Maharashtra",
    val registrationDate: String = "",
    val accountStatus: AccountStatus = AccountStatus.ACTIVE,
    val sessionVersion: Long = 1L,
    val dairyName: String = "",
    val dairyCode: String? = null,
    val dairyContactNumber: String = "",
    val planType: String = "MONTHLY",
    val validFrom: String = "",
    val validTill: String? = null,
    val paymentStatus: String = "PENDING",
    val updatedAtMillis: Long = System.currentTimeMillis()
)

data class CloudOwnerDeviceRecord(
    val deviceId: String,
    val ownerUid: String,
    val tenantDairyId: String,
    val deviceName: String,
    val deviceModel: String,
    val osVersion: String,
    val isTrusted: Boolean = true,
    val firstSeenAtMillis: Long,
    val lastSeenAtMillis: Long,
    val loginCount: Int = 1
)

data class CloudOwnerSessionRecord(
    val sessionId: String,
    val ownerUid: String,
    val tenantDairyId: String,
    val deviceId: String,
    val deviceName: String,
    val sessionVersion: Long = 1L,
    val createdAtMillis: Long,
    val lastActiveAtMillis: Long,
    val expiresAtMillis: Long,
    val isRevoked: Boolean = false,
    val revokedAtMillis: Long? = null,
    val revokedReason: String? = null
)

sealed interface OwnerCloudProvisionResult {
    data class Provisioned(
        val firebaseUid: String,
        val authEmail: String,
        val profile: CloudOwnerProfile
    ) : OwnerCloudProvisionResult

    data class AlreadyExists(
        val authEmail: String,
        val reason: String? = null
    ) : OwnerCloudProvisionResult

    data class Failed(
        val reason: String,
        val authCreated: Boolean = false
    ) : OwnerCloudProvisionResult
}

enum class CloudErrorCategory {
    OFFLINE_OR_TRANSIENT,
    PERMISSION_DENIED,
    VALIDATION_ERROR,
    AUTH_REQUIRED,
    NOT_FOUND,
    UNKNOWN
}

sealed interface CloudRevocationOutcome {
    data object Revoked : CloudRevocationOutcome
    data object AlreadyRevoked : CloudRevocationOutcome
    data class Failed(
        val category: CloudErrorCategory,
        val retryable: Boolean,
        val diagnosticCode: String
    ) : CloudRevocationOutcome
}

sealed interface OwnerCloudSignInResult {
    data class Authenticated(val profile: CloudOwnerProfile) : OwnerCloudSignInResult
    data object NotFound : OwnerCloudSignInResult
    data object InvalidCredentials : OwnerCloudSignInResult
    data object AccountInactive : OwnerCloudSignInResult
    data object AccountSuspended : OwnerCloudSignInResult
    data object RateLimited : OwnerCloudSignInResult
    data class NetworkOrServerError(val reason: String? = null) : OwnerCloudSignInResult
}

sealed interface OwnerCloudStatusCheck {
    data class Active(val profile: CloudOwnerProfile, val isCurrentSessionRevoked: Boolean) : OwnerCloudStatusCheck
    data class Blocked(val status: AccountStatus) : OwnerCloudStatusCheck
    data object NotFound : OwnerCloudStatusCheck
    data object SessionRevoked : OwnerCloudStatusCheck
    data class SessionVersionStale(
        val remoteSessionVersion: Long,
        val localSessionVersion: Long
    ) : OwnerCloudStatusCheck
    data object OfflineOrUnavailable : OwnerCloudStatusCheck
}

interface OwnerCloudAuthGateway {
    suspend fun provisionOwnerAccount(
        profile: CloudOwnerProfile,
        initialPassword: String
    ): OwnerCloudProvisionResult

    suspend fun syncOwnerProfileByAdmin(
        profile: CloudOwnerProfile,
        previousMobileNumber: String? = null
    ): Result<Unit>

    suspend fun updateOwnerStatusByAdmin(
        ownerUid: String,
        ownerCode: String,
        tenantDairyId: String,
        mobileNumber: String,
        newStatus: AccountStatus,
        reason: String? = null
    ): Result<Unit>

    suspend fun recordAdminPasswordResetNotice(
        ownerUid: String,
        tenantDairyId: String,
        ownerEmail: String? = null,
        newSessionVersion: Long? = null
    ): Result<Unit>

    suspend fun signInOwner(
        identifier: String,
        password: String
    ): OwnerCloudSignInResult

    suspend fun registerDeviceAndSession(
        device: CloudOwnerDeviceRecord,
        session: CloudOwnerSessionRecord
    ): Result<Unit>

    suspend fun revokeDeviceSession(
        tenantDairyId: String,
        ownerUid: String,
        sessionId: String,
        reason: String
    ): Result<Unit>

    suspend fun revokeDeviceSessionClassified(
        tenantDairyId: String,
        ownerUid: String,
        sessionId: String,
        reason: String
    ): CloudRevocationOutcome {
        return revokeDeviceSession(tenantDairyId, ownerUid, sessionId, reason).fold(
            onSuccess = { CloudRevocationOutcome.Revoked },
            onFailure = { err ->
                val msg = err.message ?: err.javaClass.simpleName
                val permDenied = msg.contains("PERMISSION_DENIED", ignoreCase = true)
                CloudRevocationOutcome.Failed(
                    category = if (permDenied) CloudErrorCategory.PERMISSION_DENIED else CloudErrorCategory.OFFLINE_OR_TRANSIENT,
                    retryable = !permDenied,
                    diagnosticCode = msg.take(64)
                )
            }
        )
    }

    suspend fun updateDeviceTrust(
        tenantDairyId: String,
        deviceId: String,
        trusted: Boolean
    ): Result<Unit>

    suspend fun fetchDevices(tenantDairyId: String): List<CloudOwnerDeviceRecord>

    suspend fun fetchSessions(tenantDairyId: String): List<CloudOwnerSessionRecord>

    suspend fun checkOwnerAndSessionStatus(
        ownerUid: String,
        tenantDairyId: String,
        sessionId: String?,
        localSessionVersion: Long? = null
    ): OwnerCloudStatusCheck

    suspend fun signOutOwner()

    fun currentOwnerFirebaseUid(): String?

    fun isConfigured(): Boolean
}

object OwnerCloudIdentifierUtil {
    private const val SYNTHETIC_OWNER_DOMAIN = "owners.dairysphere.app"

    fun syntheticAuthEmail(ownerCode: String): String {
        val clean = ownerCode.trim().lowercase(Locale.US)
            .replace(Regex("[^a-z0-9\\-]"), "-")
            .trim('-')
            .ifBlank { "owner" }
        return "$clean@$SYNTHETIC_OWNER_DOMAIN"
    }

    /**
     * SHA-256 hash prefix for `/owner_login_directory/{hash}` doc IDs so raw mobile numbers
     * are never exposed in Firestore document paths or directory enumerations.
     */
    fun identifierDirectoryKey(rawIdentifier: String): String {
        val normalized = normalizeIdentifier(rawIdentifier)
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("OWNER:$normalized".toByteArray(StandardCharsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(32)
    }

    fun normalizeIdentifier(raw: String): String {
        val trimmed = raw.trim()
        val digitsOnly = trimmed.filter { it.isDigit() }
        return if (trimmed.all { it.isDigit() || it == '+' || it == '-' || it == ' ' } && digitsOnly.length >= 10) {
            digitsOnly.takeLast(10)
        } else {
            trimmed.uppercase(Locale.US)
        }
    }

    fun isAdminEmailLike(raw: String): Boolean {
        val trimmed = raw.trim().lowercase(Locale.US)
        return trimmed.contains("@") && !trimmed.endsWith("@$SYNTHETIC_OWNER_DOMAIN")
    }
}

/**
 * Firebase Spark (Free Plan) compatible Owner Cloud Auth Gateway.
 *
 * Security & preservation guarantees:
 * - Uses a dedicated secondary named FirebaseApp (`dairysphere-owner-provisioner`) when Admin creates
 *   a Dairy Owner, ensuring the Global Admin's primary `FirebaseAuth` session is NEVER signed out.
 * - Never touches Admin UID, claims, ADM-001, setup lock, or AdminCloudAuthVerifier.
 * - Never stores plaintext passwords, PBKDF2 hashes, salts, or recovery keys in Firestore.
 * - Enforces tenant isolation (`tenantDairyId`) and ACTIVE/INACTIVE/SUSPENDED status server-side.
 * - Each device creates an independent session doc under `/dairies/{tenantDairyId}/sessions/{sessionId}`.
 */
class FirebaseOwnerCloudAuthGateway(
    private val context: Context?
) : OwnerCloudAuthGateway {

    companion object {
        private const val TAG = "OwnerCloudAuth"
        private const val PROVISIONER_APP_NAME = "dairysphere-owner-provisioner"
        private const val COLLECTION_OWNERS = "owners"
        private const val COLLECTION_DIRECTORY = "owner_login_directory"
        private const val COLLECTION_DAIRIES = "dairies"
        private const val DOC_ACCESS_META = "access"
        private const val SUBCOL_META = "meta"
        private const val SUBCOL_DEVICES = "devices"
        private const val SUBCOL_SESSIONS = "sessions"
        private const val CLOUD_OPERATION_TIMEOUT_MS = 12_000L
    }

    override fun isConfigured(): Boolean = runCatching {
        context != null &&
            FirebaseApp.getApps(context).isNotEmpty() &&
            context.getString(R.string.firestore_database_id).isNotBlank()
    }.getOrDefault(false)

    private fun primaryAuthOrNull(): FirebaseAuth? = runCatching {
        if (context == null || FirebaseApp.getApps(context).isEmpty()) return null
        FirebaseAuth.getInstance()
    }.getOrNull()

    private fun firestoreOrNull(): FirebaseFirestore? = runCatching {
        val ctx = context ?: return null
        if (FirebaseApp.getApps(ctx).isEmpty()) return null
        val dbId = ctx.getString(R.string.firestore_database_id)
        if (dbId.isBlank()) return null
        FirebaseFirestore.getInstance(FirebaseApp.getInstance(), dbId)
    }.getOrNull()

    private fun provisionerAuthOrNull(): FirebaseAuth? = runCatching {
        val ctx = context ?: return null
        val primaryApp = FirebaseApp.getInstance()
        val secondary = FirebaseApp.getApps(ctx).firstOrNull { it.name == PROVISIONER_APP_NAME }
            ?: FirebaseApp.initializeApp(ctx, primaryApp.options, PROVISIONER_APP_NAME)
        FirebaseAuth.getInstance(secondary)
    }.getOrNull()

    override fun currentOwnerFirebaseUid(): String? =
        runCatching { primaryAuthOrNull()?.currentUser?.uid }.getOrNull()

    override suspend fun provisionOwnerAccount(
        profile: CloudOwnerProfile,
        initialPassword: String
    ): OwnerCloudProvisionResult = withContext(Dispatchers.IO) {
        val db = firestoreOrNull()
            ?: return@withContext OwnerCloudProvisionResult.Failed("Firebase Firestore is not configured")
        val secondaryAuth = provisionerAuthOrNull()
            ?: return@withContext OwnerCloudProvisionResult.Failed("Secondary FirebaseAuth is unavailable")
        val authEmail = profile.authEmail.ifBlank {
            OwnerCloudIdentifierUtil.syntheticAuthEmail(profile.ownerCode)
        }

        val uid = try {
            withTimeout(CLOUD_OPERATION_TIMEOUT_MS) {
                val authRes = secondaryAuth.createUserWithEmailAndPassword(authEmail, initialPassword).await()
                val createdUid = authRes.user?.uid
                    ?: return@withTimeout null
                createdUid
            } ?: return@withContext OwnerCloudProvisionResult.Failed("Owner Auth returned null UID")
        } catch (_: TimeoutCancellationException) {
            return@withContext OwnerCloudProvisionResult.Failed("NETWORK_TIMEOUT")
        } catch (e: CancellationException) {
            throw e
        } catch (_: FirebaseAuthUserCollisionException) {
            // Re-authenticating with the provided password avoids creating duplicates if retried.
            val existingUid = runCatching {
                withTimeout(CLOUD_OPERATION_TIMEOUT_MS) {
                    secondaryAuth.signInWithEmailAndPassword(authEmail, initialPassword).await().user?.uid
                }
            }.getOrNull()
            if (existingUid.isNullOrBlank()) {
                return@withContext OwnerCloudProvisionResult.AlreadyExists(
                    authEmail = authEmail,
                    reason = "Owner cloud login already exists for ${profile.ownerCode}"
                )
            }
            existingUid
        } catch (e: Exception) {
            Log.w(TAG, "Owner provisioning auth error: ${e.javaClass.simpleName}")
            return@withContext OwnerCloudProvisionResult.Failed(e.javaClass.simpleName)
        } finally {
            // Always sign out secondary app so no stray Owner session persists on the provisioner.
            runCatching { secondaryAuth.signOut() }
        }

        val finalizedProfile = profile.copy(
            ownerUid = uid,
            authEmail = authEmail
        )
        return@withContext try {
            writeOwnerProfileBundle(
                db = db,
                profile = finalizedProfile,
                previousMobileNumber = null
            )
            OwnerCloudProvisionResult.Provisioned(
                firebaseUid = uid,
                authEmail = authEmail,
                profile = finalizedProfile
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Owner Firestore bundle write failed (Auth user retained safely): ${e.javaClass.simpleName}")
            OwnerCloudProvisionResult.Failed(
                reason = "FIRESTORE_BUNDLE_FAILED:${e.javaClass.simpleName}",
                authCreated = true
            )
        }
    }

    override suspend fun syncOwnerProfileByAdmin(
        profile: CloudOwnerProfile,
        previousMobileNumber: String?
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val db = firestoreOrNull() ?: return@withContext Result.failure(IllegalStateException("Firestore unavailable"))
        runCatching {
            writeOwnerProfileBundle(db, profile, previousMobileNumber)
        }
    }

    override suspend fun updateOwnerStatusByAdmin(
        ownerUid: String,
        ownerCode: String,
        tenantDairyId: String,
        mobileNumber: String,
        newStatus: AccountStatus,
        reason: String?
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val db = firestoreOrNull() ?: return@withContext Result.failure(IllegalStateException("Firestore unavailable"))
        runCatching {
            val batch = db.batch()
            val ownerRef = db.collection(COLLECTION_OWNERS).document(ownerUid)
            val updates = hashMapOf<String, Any>(
                "status" to newStatus.name,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (!reason.isNullOrBlank()) {
                updates["statusReason"] = reason.take(300)
            }
            batch.set(ownerRef, updates, SetOptions.merge())

            val accessRef = db.collection(COLLECTION_DAIRIES)
                .document(tenantDairyId)
                .collection(SUBCOL_META)
                .document(DOC_ACCESS_META)
            batch.set(
                accessRef,
                mapOf(
                    "ownerUid" to ownerUid,
                    "ownerCode" to ownerCode,
                    "tenantDairyId" to tenantDairyId,
                    "status" to newStatus.name,
                    "updatedAt" to FieldValue.serverTimestamp()
                ),
                SetOptions.merge()
            )

            batch.commit().await()
            Unit
        }
    }

    override suspend fun recordAdminPasswordResetNotice(
        ownerUid: String,
        tenantDairyId: String,
        ownerEmail: String?,
        newSessionVersion: Long?
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val db = firestoreOrNull() ?: return@withContext Result.failure(IllegalStateException("Firestore unavailable"))
        runCatching {
            // Note: Never write passwords or password hashes to Firestore.
            // On Firebase Spark (Free Plan) without Admin SDK, client apps cannot overwrite
            // another Firebase Auth user's password directly; record audit timestamp, bump
            // cloud sessionVersion monotonically so other devices invalidate stale sessions on
            // next verification, and optionally send a reset email if a real email is present.
            val ownerRef = db.collection(COLLECTION_OWNERS).document(ownerUid)
            val remoteVersion = runCatching {
                ownerRef.get(Source.SERVER).await().getLong("sessionVersion") ?: 1L
            }.getOrDefault(1L)
            val nextVersion = maxOf(remoteVersion + 1L, newSessionVersion ?: 1L)
            ownerRef.set(
                mapOf(
                    "passwordResetRequestedAt" to FieldValue.serverTimestamp(),
                    "sessionVersion" to nextVersion,
                    "updatedAt" to FieldValue.serverTimestamp()
                ),
                SetOptions.merge()
            ).await()
            if (!ownerEmail.isNullOrBlank() && !ownerEmail.endsWith("@owners.dairysphere.app", ignoreCase = true)) {
                runCatching {
                    provisionerAuthOrNull()?.sendPasswordResetEmail(ownerEmail.trim())?.await()
                }
            }
            Unit
        }
    }

    private suspend fun writeOwnerProfileBundle(
        db: FirebaseFirestore,
        profile: CloudOwnerProfile,
        previousMobileNumber: String?
    ) {
        val batch = db.batch()
        val authEmail = profile.authEmail.ifBlank {
            OwnerCloudIdentifierUtil.syntheticAuthEmail(profile.ownerCode)
        }
        val ownerMap = hashMapOf<String, Any?>(
            "ownerUid" to profile.ownerUid,
            "ownerCode" to profile.ownerCode,
            "tenantDairyId" to profile.tenantDairyId,
            "authEmail" to authEmail,
            "ownerName" to profile.ownerName,
            "mobileNumber" to profile.mobileNumber,
            "alternateMobile" to profile.alternateMobile,
            "email" to profile.email,
            "fullAddress" to profile.fullAddress,
            "village" to profile.village,
            "taluka" to profile.taluka,
            "district" to profile.district,
            "state" to profile.state,
            "registrationDate" to profile.registrationDate,
            "status" to profile.accountStatus.name,
            "sessionVersion" to profile.sessionVersion,
            "dairyName" to profile.dairyName,
            "dairyCode" to profile.dairyCode,
            "dairyContactNumber" to profile.dairyContactNumber,
            "planType" to profile.planType,
            "validFrom" to profile.validFrom,
            "validTill" to profile.validTill,
            "paymentStatus" to profile.paymentStatus,
            "updatedAt" to FieldValue.serverTimestamp()
        ).filterValues { it != null }

        batch.set(db.collection(COLLECTION_OWNERS).document(profile.ownerUid), ownerMap, SetOptions.merge())

        val accessRef = db.collection(COLLECTION_DAIRIES)
            .document(profile.tenantDairyId)
            .collection(SUBCOL_META)
            .document(DOC_ACCESS_META)
        batch.set(
            accessRef,
            mapOf(
                "ownerUid" to profile.ownerUid,
                "ownerCode" to profile.ownerCode,
                "tenantDairyId" to profile.tenantDairyId,
                "status" to profile.accountStatus.name,
                "updatedAt" to FieldValue.serverTimestamp()
            ),
            SetOptions.merge()
        )

        val directoryEntry = mapOf(
            "authEmail" to authEmail,
            "updatedAt" to FieldValue.serverTimestamp()
        )
        // Full-document overwrite (no SetOptions.merge) so any legacy extra fields
        // (ownerCode, tenantDairyId, status) on pre-hardening directory docs are removed
        // and the written doc satisfies strict hasOnly(['authEmail', 'updatedAt']) rules.
        val ownerCodeKey = OwnerCloudIdentifierUtil.identifierDirectoryKey(profile.ownerCode)
        batch.set(
            db.collection(COLLECTION_DIRECTORY).document(ownerCodeKey),
            directoryEntry
        )

        val normalizedNewMobile = profile.mobileNumber.trim().takeIf { it.isNotBlank() }
            ?.let { OwnerCloudIdentifierUtil.normalizeIdentifier(it) }
        val newMobileKey = normalizedNewMobile?.let {
            OwnerCloudIdentifierUtil.identifierDirectoryKey(it)
        }
        val normalizedOldMobile = previousMobileNumber?.trim()?.takeIf { it.isNotBlank() }
            ?.let { OwnerCloudIdentifierUtil.normalizeIdentifier(it) }
        val oldMobileKey = normalizedOldMobile?.let {
            OwnerCloudIdentifierUtil.identifierDirectoryKey(it)
        }

        if (newMobileKey != null && newMobileKey != ownerCodeKey) {
            batch.set(
                db.collection(COLLECTION_DIRECTORY).document(newMobileKey),
                directoryEntry
            )
        }
        if (oldMobileKey != null && oldMobileKey != newMobileKey && oldMobileKey != ownerCodeKey) {
            batch.delete(
                db.collection(COLLECTION_DIRECTORY).document(oldMobileKey)
            )
        }
        batch.commit().await()
    }

    override suspend fun signInOwner(
        identifier: String,
        password: String
    ): OwnerCloudSignInResult = withContext(Dispatchers.IO) {
        if (OwnerCloudIdentifierUtil.isAdminEmailLike(identifier)) {
            return@withContext OwnerCloudSignInResult.NotFound
        }
        val db = firestoreOrNull()
            ?: return@withContext OwnerCloudSignInResult.NetworkOrServerError("Firestore unavailable")
        val auth = primaryAuthOrNull()
            ?: return@withContext OwnerCloudSignInResult.NetworkOrServerError("FirebaseAuth unavailable")

        val dirKey = OwnerCloudIdentifierUtil.identifierDirectoryKey(identifier)
        val dirSnap = try {
            withTimeout(CLOUD_OPERATION_TIMEOUT_MS) {
                db.collection(COLLECTION_DIRECTORY).document(dirKey).get(Source.SERVER).await()
            }
        } catch (_: TimeoutCancellationException) {
            return@withContext OwnerCloudSignInResult.NetworkOrServerError("NETWORK_TIMEOUT")
        } catch (e: CancellationException) {
            throw e
        } catch (e: FirebaseFirestoreException) {
            return@withContext when (e.code) {
                FirebaseFirestoreException.Code.PERMISSION_DENIED,
                FirebaseFirestoreException.Code.NOT_FOUND -> OwnerCloudSignInResult.NotFound
                else -> OwnerCloudSignInResult.NetworkOrServerError(e.code.name)
            }
        } catch (e: Exception) {
            return@withContext OwnerCloudSignInResult.NetworkOrServerError(e.javaClass.simpleName)
        }

        if (!dirSnap.exists()) {
            return@withContext OwnerCloudSignInResult.NotFound
        }

        val authEmail = dirSnap.getString("authEmail")?.trim().orEmpty()
        if (authEmail.isBlank()) {
            return@withContext OwnerCloudSignInResult.NotFound
        }

        val signedInUid = try {
            withTimeout(CLOUD_OPERATION_TIMEOUT_MS) {
                val authRes = auth.signInWithEmailAndPassword(authEmail, password).await()
                authRes.user?.uid
            } ?: return@withContext OwnerCloudSignInResult.InvalidCredentials
        } catch (_: TimeoutCancellationException) {
            return@withContext OwnerCloudSignInResult.NetworkOrServerError("NETWORK_TIMEOUT")
        } catch (e: CancellationException) {
            throw e
        } catch (_: FirebaseAuthInvalidCredentialsException) {
            return@withContext OwnerCloudSignInResult.InvalidCredentials
        } catch (_: FirebaseAuthInvalidUserException) {
            return@withContext OwnerCloudSignInResult.InvalidCredentials
        } catch (_: FirebaseTooManyRequestsException) {
            return@withContext OwnerCloudSignInResult.RateLimited
        } catch (_: FirebaseNetworkException) {
            return@withContext OwnerCloudSignInResult.NetworkOrServerError("NETWORK_ERROR")
        } catch (e: Exception) {
            return@withContext OwnerCloudSignInResult.NetworkOrServerError(e.javaClass.simpleName)
        }

        return@withContext try {
            val ownerDoc = withTimeout(CLOUD_OPERATION_TIMEOUT_MS) {
                db.collection(COLLECTION_OWNERS)
                    .document(signedInUid)
                    .get(Source.SERVER)
                    .await()
            }
            if (!ownerDoc.exists()) {
                auth.signOut()
                return@withContext OwnerCloudSignInResult.NotFound
            }
            val profile = parseOwnerProfile(ownerDoc.id, ownerDoc.data.orEmpty())
            when (profile.accountStatus) {
                AccountStatus.INACTIVE -> {
                    auth.signOut()
                    OwnerCloudSignInResult.AccountInactive
                }
                AccountStatus.SUSPENDED -> {
                    auth.signOut()
                    OwnerCloudSignInResult.AccountSuspended
                }
                AccountStatus.ACTIVE -> OwnerCloudSignInResult.Authenticated(profile)
            }
        } catch (_: TimeoutCancellationException) {
            OwnerCloudSignInResult.NetworkOrServerError("NETWORK_TIMEOUT")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            OwnerCloudSignInResult.NetworkOrServerError(e.javaClass.simpleName)
        }
    }

    override suspend fun registerDeviceAndSession(
        device: CloudOwnerDeviceRecord,
        session: CloudOwnerSessionRecord
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val db = firestoreOrNull() ?: return@withContext Result.failure(IllegalStateException("Firestore unavailable"))
        val safeDeviceName = com.omkar.dairy.data.security.SecurityCoordinator.sanitizeDeviceName(device.deviceName)
        val safeDeviceModel = com.omkar.dairy.data.security.SecurityCoordinator.sanitizeDeviceModel(device.deviceModel)
        val safeOsVersion = com.omkar.dairy.data.security.SecurityCoordinator.sanitizeOsVersion(device.osVersion)
        val safeSessionDeviceName = com.omkar.dairy.data.security.SecurityCoordinator.sanitizeDeviceName(session.deviceName)
        val safeFirstSeen = device.firstSeenAtMillis.coerceAtLeast(0L)
        val safeLastSeen = device.lastSeenAtMillis.coerceAtLeast(safeFirstSeen)
        val safeCreatedAt = session.createdAtMillis.coerceAtLeast(0L)
        val safeLastActive = session.lastActiveAtMillis.coerceAtLeast(safeCreatedAt)
        val safeExpiresAt = maxOf(session.expiresAtMillis, safeCreatedAt + 60_000L)
        runCatching {
            val batch = db.batch()
            val deviceRef = db.collection(COLLECTION_DAIRIES)
                .document(device.tenantDairyId)
                .collection(SUBCOL_DEVICES)
                .document(device.deviceId)
            batch.set(
                deviceRef,
                mapOf(
                    "deviceId" to device.deviceId,
                    "ownerUid" to device.ownerUid,
                    "tenantDairyId" to device.tenantDairyId,
                    "deviceName" to safeDeviceName,
                    "deviceModel" to safeDeviceModel,
                    "osVersion" to safeOsVersion,
                    "isTrusted" to device.isTrusted,
                    "firstSeenAtMillis" to safeFirstSeen,
                    "lastSeenAtMillis" to safeLastSeen,
                    "loginCount" to device.loginCount.coerceAtLeast(1),
                    "updatedAt" to FieldValue.serverTimestamp()
                ),
                SetOptions.merge()
            )

            val sessionRef = db.collection(COLLECTION_DAIRIES)
                .document(session.tenantDairyId)
                .collection(SUBCOL_SESSIONS)
                .document(session.sessionId)
            batch.set(
                sessionRef,
                mapOf(
                    "sessionId" to session.sessionId,
                    "ownerUid" to session.ownerUid,
                    "tenantDairyId" to session.tenantDairyId,
                    "deviceId" to session.deviceId,
                    "deviceName" to safeSessionDeviceName,
                    "sessionVersion" to session.sessionVersion.coerceAtLeast(1L),
                    "createdAtMillis" to safeCreatedAt,
                    "lastActiveAtMillis" to safeLastActive,
                    "expiresAtMillis" to safeExpiresAt,
                    "isRevoked" to session.isRevoked,
                    "updatedAt" to FieldValue.serverTimestamp()
                ),
                SetOptions.merge()
            )
            batch.commit().await()
            Unit
        }.onFailure { err ->
            val (category, _, code) = classifyCloudFailure(err)
            Log.w(TAG, "Device/session registration failed: category=$category code=$code")
        }
    }

    override suspend fun revokeDeviceSession(
        tenantDairyId: String,
        ownerUid: String,
        sessionId: String,
        reason: String
    ): Result<Unit> = when (
        val outcome = revokeDeviceSessionClassified(tenantDairyId, ownerUid, sessionId, reason)
    ) {
        CloudRevocationOutcome.Revoked,
        CloudRevocationOutcome.AlreadyRevoked -> Result.success(Unit)
        is CloudRevocationOutcome.Failed -> Result.failure(
            IllegalStateException("${outcome.category.name}:${outcome.diagnosticCode}")
        )
    }

    override suspend fun revokeDeviceSessionClassified(
        tenantDairyId: String,
        ownerUid: String,
        sessionId: String,
        reason: String
    ): CloudRevocationOutcome = withContext(Dispatchers.IO) {
        if (tenantDairyId.isBlank() || ownerUid.isBlank() || sessionId.isBlank()) {
            return@withContext CloudRevocationOutcome.Failed(
                category = CloudErrorCategory.VALIDATION_ERROR,
                retryable = false,
                diagnosticCode = "MISSING_SESSION_IDENTIFIER"
            )
        }
        val db = firestoreOrNull() ?: return@withContext CloudRevocationOutcome.Failed(
            category = CloudErrorCategory.OFFLINE_OR_TRANSIENT,
            retryable = true,
            diagnosticCode = "FIRESTORE_UNAVAILABLE"
        )
        val sessionRef = db.collection(COLLECTION_DAIRIES)
            .document(tenantDairyId)
            .collection(SUBCOL_SESSIONS)
            .document(sessionId)

        try {
            withTimeout(CLOUD_OPERATION_TIMEOUT_MS) {
                val existingSnap = sessionRef.get(Source.SERVER).await()
                if (!existingSnap.exists()) {
                    // Nothing exists remotely to revoke; treat idempotently so retry queue does not spin.
                    return@withTimeout CloudRevocationOutcome.AlreadyRevoked
                }
                if (existingSnap.getBoolean("isRevoked") == true) {
                    return@withTimeout CloudRevocationOutcome.AlreadyRevoked
                }
                // Clamp client timestamp against existing createdAtMillis for compatibility with both
                // legacy and Phase 17B rules; updatedAt serverTimestamp() is authoritative.
                val existingCreatedAt = existingSnap.getLong("createdAtMillis") ?: 0L
                val safeRevokedAt = maxOf(System.currentTimeMillis(), existingCreatedAt).coerceAtLeast(0L)
                sessionRef.update(
                    mapOf(
                        "isRevoked" to true,
                        "revokedAtMillis" to safeRevokedAt,
                        "revokedReason" to reason.trim().take(160).ifBlank { "Session revoked" },
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
                CloudRevocationOutcome.Revoked
            }
        } catch (e: CancellationException) {
            if (e is TimeoutCancellationException) {
                CloudRevocationOutcome.Failed(
                    category = CloudErrorCategory.OFFLINE_OR_TRANSIENT,
                    retryable = true,
                    diagnosticCode = "NETWORK_TIMEOUT"
                )
            } else {
                throw e
            }
        } catch (e: FirebaseFirestoreException) {
            // Re-check once on PERMISSION_DENIED in case another device revoked this session concurrently.
            if (e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                val already = runCatching {
                    withTimeout(5_000L) {
                        sessionRef.get(Source.SERVER).await().getBoolean("isRevoked") == true
                    }
                }.getOrDefault(false)
                if (already) {
                    return@withContext CloudRevocationOutcome.AlreadyRevoked
                }
            }
            val (category, retryable, code) = classifyCloudFailure(e)
            Log.w(TAG, "Cloud session revocation failed: category=$category retryable=$retryable code=$code")
            CloudRevocationOutcome.Failed(category, retryable, code)
        } catch (e: Exception) {
            val (category, retryable, code) = classifyCloudFailure(e)
            Log.w(TAG, "Cloud session revocation error: category=$category retryable=$retryable code=$code")
            CloudRevocationOutcome.Failed(category, retryable, code)
        }
    }

    private fun classifyCloudFailure(t: Throwable): Triple<CloudErrorCategory, Boolean, String> {
        return when (t) {
            is TimeoutCancellationException ->
                Triple(CloudErrorCategory.OFFLINE_OR_TRANSIENT, true, "NETWORK_TIMEOUT")
            is FirebaseNetworkException ->
                Triple(CloudErrorCategory.OFFLINE_OR_TRANSIENT, true, "NETWORK_ERROR")
            is FirebaseTooManyRequestsException ->
                Triple(CloudErrorCategory.OFFLINE_OR_TRANSIENT, true, "TOO_MANY_REQUESTS")
            is FirebaseAuthInvalidUserException ->
                Triple(CloudErrorCategory.AUTH_REQUIRED, false, "AUTH_INVALID_USER")
            is IllegalArgumentException ->
                Triple(CloudErrorCategory.VALIDATION_ERROR, false, "INVALID_ARGUMENT")
            is FirebaseFirestoreException -> when (t.code) {
                FirebaseFirestoreException.Code.UNAVAILABLE,
                FirebaseFirestoreException.Code.DEADLINE_EXCEEDED,
                FirebaseFirestoreException.Code.ABORTED,
                FirebaseFirestoreException.Code.RESOURCE_EXHAUSTED,
                FirebaseFirestoreException.Code.INTERNAL ->
                    Triple(CloudErrorCategory.OFFLINE_OR_TRANSIENT, true, t.code.name)
                FirebaseFirestoreException.Code.PERMISSION_DENIED ->
                    Triple(CloudErrorCategory.PERMISSION_DENIED, false, t.code.name)
                FirebaseFirestoreException.Code.UNAUTHENTICATED ->
                    Triple(CloudErrorCategory.AUTH_REQUIRED, false, t.code.name)
                FirebaseFirestoreException.Code.INVALID_ARGUMENT,
                FirebaseFirestoreException.Code.FAILED_PRECONDITION ->
                    Triple(CloudErrorCategory.VALIDATION_ERROR, false, t.code.name)
                FirebaseFirestoreException.Code.NOT_FOUND ->
                    Triple(CloudErrorCategory.NOT_FOUND, false, t.code.name)
                else ->
                    Triple(CloudErrorCategory.UNKNOWN, false, t.code.name)
            }
            else -> Triple(CloudErrorCategory.UNKNOWN, false, t.javaClass.simpleName.take(40))
        }
    }

    override suspend fun updateDeviceTrust(
        tenantDairyId: String,
        deviceId: String,
        trusted: Boolean
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val db = firestoreOrNull() ?: return@withContext Result.failure(IllegalStateException("Firestore unavailable"))
        runCatching {
            db.collection(COLLECTION_DAIRIES)
                .document(tenantDairyId)
                .collection(SUBCOL_DEVICES)
                .document(deviceId)
                .update(
                    mapOf(
                        "isTrusted" to trusted,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                .await()
            Unit
        }
    }

    override suspend fun fetchDevices(tenantDairyId: String): List<CloudOwnerDeviceRecord> =
        withContext(Dispatchers.IO) {
            val db = firestoreOrNull() ?: return@withContext emptyList()
            runCatching {
                val snap = db.collection(COLLECTION_DAIRIES)
                    .document(tenantDairyId)
                    .collection(SUBCOL_DEVICES)
                    .get(Source.SERVER)
                    .await()
                snap.documents.mapNotNull { doc ->
                    val data = doc.data ?: return@mapNotNull null
                    CloudOwnerDeviceRecord(
                        deviceId = doc.id,
                        ownerUid = data["ownerUid"] as? String ?: return@mapNotNull null,
                        tenantDairyId = tenantDairyId,
                        deviceName = data["deviceName"] as? String ?: "Android Device",
                        deviceModel = data["deviceModel"] as? String ?: "Android",
                        osVersion = data["osVersion"] as? String ?: "Android",
                        isTrusted = data["isTrusted"] as? Boolean ?: true,
                        firstSeenAtMillis = (data["firstSeenAtMillis"] as? Number)?.toLong() ?: 0L,
                        lastSeenAtMillis = (data["lastSeenAtMillis"] as? Number)?.toLong() ?: 0L,
                        loginCount = (data["loginCount"] as? Number)?.toInt() ?: 1
                    )
                }
            }.getOrDefault(emptyList())
        }

    override suspend fun fetchSessions(tenantDairyId: String): List<CloudOwnerSessionRecord> =
        withContext(Dispatchers.IO) {
            val db = firestoreOrNull() ?: return@withContext emptyList()
            runCatching {
                val snap = db.collection(COLLECTION_DAIRIES)
                    .document(tenantDairyId)
                    .collection(SUBCOL_SESSIONS)
                    .get(Source.SERVER)
                    .await()
                snap.documents.mapNotNull { doc ->
                    val data = doc.data ?: return@mapNotNull null
                    CloudOwnerSessionRecord(
                        sessionId = doc.id,
                        ownerUid = data["ownerUid"] as? String ?: return@mapNotNull null,
                        tenantDairyId = tenantDairyId,
                        deviceId = data["deviceId"] as? String ?: "",
                        deviceName = data["deviceName"] as? String ?: "Android Device",
                        sessionVersion = (data["sessionVersion"] as? Number)?.toLong() ?: 1L,
                        createdAtMillis = (data["createdAtMillis"] as? Number)?.toLong() ?: 0L,
                        lastActiveAtMillis = (data["lastActiveAtMillis"] as? Number)?.toLong() ?: 0L,
                        expiresAtMillis = (data["expiresAtMillis"] as? Number)?.toLong() ?: 0L,
                        isRevoked = data["isRevoked"] as? Boolean ?: false,
                        revokedAtMillis = (data["revokedAtMillis"] as? Number)?.toLong(),
                        revokedReason = data["revokedReason"] as? String
                    )
                }
            }.getOrDefault(emptyList())
        }

    override suspend fun checkOwnerAndSessionStatus(
        ownerUid: String,
        tenantDairyId: String,
        sessionId: String?,
        localSessionVersion: Long?
    ): OwnerCloudStatusCheck = withContext(Dispatchers.IO) {
        val db = firestoreOrNull() ?: return@withContext OwnerCloudStatusCheck.OfflineOrUnavailable
        try {
            return@withContext withTimeout(CLOUD_OPERATION_TIMEOUT_MS) {
                val ownerDoc = db.collection(COLLECTION_OWNERS)
                    .document(ownerUid)
                    .get(Source.SERVER)
                    .await()
                if (!ownerDoc.exists()) {
                    return@withTimeout OwnerCloudStatusCheck.NotFound
                }
                val profile = parseOwnerProfile(ownerDoc.id, ownerDoc.data.orEmpty())
                if (profile.accountStatus != AccountStatus.ACTIVE) {
                    return@withTimeout OwnerCloudStatusCheck.Blocked(profile.accountStatus)
                }
                if (localSessionVersion != null && localSessionVersion > 0L && profile.sessionVersion > localSessionVersion) {
                    return@withTimeout OwnerCloudStatusCheck.SessionVersionStale(
                        remoteSessionVersion = profile.sessionVersion,
                        localSessionVersion = localSessionVersion
                    )
                }
                var sessionRevoked = false
                if (!sessionId.isNullOrBlank()) {
                    val sessDoc = db.collection(COLLECTION_DAIRIES)
                        .document(tenantDairyId)
                        .collection(SUBCOL_SESSIONS)
                        .document(sessionId)
                        .get(Source.SERVER)
                        .await()
                    if (sessDoc.exists() && sessDoc.getBoolean("isRevoked") == true) {
                        sessionRevoked = true
                    }
                }
                if (sessionRevoked) {
                    OwnerCloudStatusCheck.SessionRevoked
                } else {
                    OwnerCloudStatusCheck.Active(profile, isCurrentSessionRevoked = false)
                }
            }
        } catch (_: TimeoutCancellationException) {
            OwnerCloudStatusCheck.OfflineOrUnavailable
        } catch (e: CancellationException) {
            throw e
        } catch (e: FirebaseFirestoreException) {
            if (e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                OwnerCloudStatusCheck.Blocked(AccountStatus.SUSPENDED)
            } else {
                OwnerCloudStatusCheck.OfflineOrUnavailable
            }
        } catch (_: Exception) {
            OwnerCloudStatusCheck.OfflineOrUnavailable
        }
    }

    override suspend fun signOutOwner() {
        runCatching { primaryAuthOrNull()?.signOut() }
    }

    private fun parseOwnerProfile(uid: String, data: Map<String, Any?>): CloudOwnerProfile {
        return CloudOwnerProfile(
            ownerUid = uid,
            ownerCode = data["ownerCode"] as? String ?: "",
            tenantDairyId = data["tenantDairyId"] as? String ?: "",
            authEmail = data["authEmail"] as? String ?: "",
            ownerName = data["ownerName"] as? String ?: "",
            mobileNumber = data["mobileNumber"] as? String ?: "",
            alternateMobile = data["alternateMobile"] as? String,
            email = data["email"] as? String,
            fullAddress = data["fullAddress"] as? String ?: "",
            village = data["village"] as? String ?: "",
            taluka = data["taluka"] as? String ?: "",
            district = data["district"] as? String ?: "",
            state = data["state"] as? String ?: "Maharashtra",
            registrationDate = data["registrationDate"] as? String ?: "",
            accountStatus = AccountStatus.fromName(data["status"] as? String),
            sessionVersion = (data["sessionVersion"] as? Number)?.toLong() ?: 1L,
            dairyName = data["dairyName"] as? String ?: "",
            dairyCode = data["dairyCode"] as? String,
            dairyContactNumber = data["dairyContactNumber"] as? String ?: "",
            planType = data["planType"] as? String ?: "MONTHLY",
            validFrom = data["validFrom"] as? String ?: "",
            validTill = data["validTill"] as? String,
            paymentStatus = data["paymentStatus"] as? String ?: "PENDING"
        )
    }
}

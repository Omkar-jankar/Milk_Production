package com.omkar.dairy.data.repository

import android.content.Context
import android.util.Log
import androidx.room.withTransaction
import com.example.R
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.ListenerRegistration
import com.omkar.dairy.data.admin.AdminCloudAuthVerifier
import com.omkar.dairy.data.admin.AdminCloudVerificationResult
import com.omkar.dairy.data.admin.FirebaseAdminCloudAuthVerifier
import com.omkar.dairy.data.audit.AuditRecorder
import com.omkar.dairy.data.entity.AdminAccountEntity
import com.omkar.dairy.data.entity.AdminAuditLogEntity
import com.omkar.dairy.data.local.HelplinePreferences
import com.omkar.dairy.data.local.OmkarDairyDatabase
import com.omkar.dairy.data.local.SessionPreferences
import com.omkar.dairy.domain.model.AuditActionType
import com.omkar.dairy.domain.model.AuditModule
import com.omkar.dairy.domain.model.AuthError
import com.omkar.dairy.domain.model.DomainResult
import com.omkar.dairy.domain.model.SessionRole
import com.omkar.dairy.domain.repository.HelplineConfig
import com.omkar.dairy.domain.repository.HelplineConfigRepository
import com.omkar.dairy.domain.usecase.ValidationUseCases
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

/**
 * Manages the global dynamic helpline number with strict defense-in-depth:
 * - Reads are available to all app roles (Admin, Owner, Customer).
 * - Writes/deletes require a verified, active Global Admin session in the data layer.
 * - Cloud writes to `/app_config/helpline` are additionally enforced by `firestore.rules`
 *   so only a provisioned `/admins/{uid}` (`role == 'ADMIN'`) can create, update, or delete.
 * - Every Admin add/update/delete is recorded in both `AdminAuditLogEntity` and `AuditHistoryEntity`.
 * - No hardcoded default helpline number exists anywhere.
 */
class HelplineConfigRepositoryImpl(
    private val database: OmkarDairyDatabase,
    private val sessionPreferences: SessionPreferences,
    private val helplinePreferences: HelplinePreferences,
    private val context: Context? = null,
    private val adminCloudAuthVerifier: AdminCloudAuthVerifier = FirebaseAdminCloudAuthVerifier(context)
) : HelplineConfigRepository {

    companion object {
        private const val TAG = "HelplineConfigRepo"
        const val COLLECTION_APP_CONFIG = "app_config"
        const val DOC_HELPLINE = "helpline"
        const val FIELD_HELPLINE_NUMBER = "helplineNumber"
        const val FIELD_UPDATED_BY_UID = "updatedByUid"
        const val FIELD_UPDATED_BY_ADMIN_CODE = "updatedByAdminCode"
        const val FIELD_UPDATED_AT = "updatedAt"
        const val AUDIT_ACTION_ADDED = "HELPLINE_ADDED"
        const val AUDIT_ACTION_UPDATED = "HELPLINE_UPDATED"
        const val AUDIT_ACTION_DELETED = "HELPLINE_DELETED"
    }

    private val adminDao = database.adminAccountDao()
    private val adminAuditDao = database.adminAuditLogDao()
    private val securityDao = database.phase15SecurityDao()
    private val syncScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var snapshotListener: ListenerRegistration? = null

    @Volatile
    private var listenerUid: String? = null

    private fun resolveFirestore(): FirebaseFirestore? {
        val ctx = context ?: return null
        return runCatching {
            val dbId = ctx.getString(R.string.firestore_database_id)
            FirebaseFirestore.getInstance(dbId)
        }.getOrNull()
    }

    private fun resolveCurrentFirebaseUid(): String? {
        return runCatching { FirebaseAuth.getInstance().currentUser?.uid }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
    }

    @Synchronized
    private fun ensureCloudListener() {
        val uid = resolveCurrentFirebaseUid()
        if (uid == null) {
            snapshotListener?.remove()
            snapshotListener = null
            listenerUid = null
            return
        }
        if (snapshotListener != null && listenerUid == uid) return
        val firestore = resolveFirestore() ?: return
        snapshotListener?.remove()
        listenerUid = uid
        snapshotListener = runCatching {
            firestore.collection(COLLECTION_APP_CONFIG)
                .document(DOC_HELPLINE)
                .addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        Log.w(TAG, "Helpline listener error: ${error.code}")
                        return@addSnapshotListener
                    }
                    syncScope.launch {
                        try {
                            if (snapshot == null || !snapshot.exists()) {
                                helplinePreferences.clearHelpline()
                            } else {
                                val remoteNum = snapshot.getString(FIELD_HELPLINE_NUMBER).orEmpty()
                                if (ValidationUseCases.validateMobileNumber(remoteNum)) {
                                    val normalized = ValidationUseCases.normalizeMobileNumber(remoteNum)
                                    val updatedAt = snapshot.getTimestamp(FIELD_UPDATED_AT)
                                        ?.toDate()?.time ?: System.currentTimeMillis()
                                    val adminCode = snapshot.getString(FIELD_UPDATED_BY_ADMIN_CODE).orEmpty()
                                    helplinePreferences.setHelpline(
                                        HelplineConfig(
                                            number = normalized,
                                            updatedAtMillis = updatedAt,
                                            updatedByAdminCode = adminCode
                                        )
                                    )
                                } else {
                                    helplinePreferences.clearHelpline()
                                }
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Log.w(TAG, "Failed to apply remote helpline snapshot", e)
                        }
                    }
                }
        }.getOrNull()
    }

    override fun observeHelpline(): Flow<HelplineConfig?> {
        return helplinePreferences.helplineFlow.onStart {
            ensureCloudListener()
        }
    }

    override suspend fun getHelpline(): HelplineConfig? = withContext(Dispatchers.IO) {
        ensureCloudListener()
        helplinePreferences.getHelpline()
    }

    override suspend fun saveHelpline(rawNumber: String): DomainResult<HelplineConfig> =
        withContext(Dispatchers.IO) {
            val admin = requireAuthorizedGlobalAdmin()
                ?: return@withContext DomainResult.Failure(AuthError.UNAUTHORIZED_ADMIN_ACCESS)

            val normalized = ValidationUseCases.normalizeMobileNumber(rawNumber)
            if (!ValidationUseCases.validateMobileNumber(normalized)) {
                return@withContext DomainResult.Failure(AuthError.INVALID_INPUT)
            }

            try {
                val now = System.currentTimeMillis()
                val previous = helplinePreferences.getHelpline()?.number

                // When Firebase Auth is signed in, enforce server-side rules BEFORE updating local cache.
                val firebaseUid = resolveCurrentFirebaseUid()
                val firestore = resolveFirestore()
                if (firebaseUid != null && firestore != null) {
                    val payload = mapOf(
                        FIELD_HELPLINE_NUMBER to normalized,
                        FIELD_UPDATED_BY_UID to firebaseUid,
                        FIELD_UPDATED_BY_ADMIN_CODE to admin.adminCode,
                        FIELD_UPDATED_AT to FieldValue.serverTimestamp()
                    )
                    try {
                        firestore.collection(COLLECTION_APP_CONFIG)
                            .document(DOC_HELPLINE)
                            .set(payload)
                            .await()
                    } catch (e: FirebaseFirestoreException) {
                        if (e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                            Log.w(TAG, "Cloud helpline write denied by security rules")
                            return@withContext DomainResult.Failure(AuthError.UNAUTHORIZED_ADMIN_ACCESS)
                        }
                        Log.w(TAG, "Cloud helpline write deferred/offline: ${e.code}")
                    }
                }

                val updatedConfig = HelplineConfig(
                    number = normalized,
                    updatedAtMillis = now,
                    updatedByAdminCode = admin.adminCode
                )

                // Record immutable audit trail atomically.
                database.withTransaction {
                    val isUpdate = !previous.isNullOrBlank()
                    val action = if (isUpdate) AUDIT_ACTION_UPDATED else AUDIT_ACTION_ADDED
                    val details = if (isUpdate) {
                        "Global Admin updated helpline number from $previous to $normalized"
                    } else {
                        "Global Admin added helpline number: $normalized"
                    }
                    adminAuditDao.insertLog(
                        AdminAuditLogEntity(
                            adminId = admin.adminId,
                            actorCode = admin.adminCode,
                            action = action,
                            targetOwnerId = null,
                            targetOwnerCode = null,
                            details = details,
                            createdAt = now
                        )
                    )
                    AuditRecorder.recordInTransaction(
                        database = database,
                        module = AuditModule.SETTINGS,
                        action = AuditActionType.IMPORTANT_SETTINGS_UPDATED,
                        recordId = "HELPLINE",
                        recordTitle = "Support Helpline",
                        previousValue = previous,
                        newValue = normalized,
                        diffSummary = details,
                        performedByOverride = admin.adminCode,
                        createdAtMillis = now
                    )
                }

                helplinePreferences.setHelpline(updatedConfig)
                DomainResult.Success(updatedConfig)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Failed to save helpline configuration", e)
                DomainResult.Failure(AuthError.DATABASE_ERROR)
            }
        }

    override suspend fun deleteHelpline(): DomainResult<Unit> = withContext(Dispatchers.IO) {
        val admin = requireAuthorizedGlobalAdmin()
            ?: return@withContext DomainResult.Failure(AuthError.UNAUTHORIZED_ADMIN_ACCESS)

        try {
            val previous = helplinePreferences.getHelpline()?.number
            if (previous.isNullOrBlank()) {
                return@withContext DomainResult.Success(Unit)
            }

            // When Firebase Auth is signed in, enforce server-side rules BEFORE clearing local cache.
            val firebaseUid = resolveCurrentFirebaseUid()
            val firestore = resolveFirestore()
            if (firebaseUid != null && firestore != null) {
                try {
                    firestore.collection(COLLECTION_APP_CONFIG)
                        .document(DOC_HELPLINE)
                        .delete()
                        .await()
                } catch (e: FirebaseFirestoreException) {
                    if (e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                        Log.w(TAG, "Cloud helpline delete denied by security rules")
                        return@withContext DomainResult.Failure(AuthError.UNAUTHORIZED_ADMIN_ACCESS)
                    }
                    Log.w(TAG, "Cloud helpline delete deferred/offline: ${e.code}")
                }
            }

            val now = System.currentTimeMillis()
            val details = "Global Admin deleted helpline number: $previous"

            database.withTransaction {
                adminAuditDao.insertLog(
                    AdminAuditLogEntity(
                        adminId = admin.adminId,
                        actorCode = admin.adminCode,
                        action = AUDIT_ACTION_DELETED,
                        targetOwnerId = null,
                        targetOwnerCode = null,
                        details = details,
                        createdAt = now
                    )
                )
                AuditRecorder.recordInTransaction(
                    database = database,
                    module = AuditModule.SETTINGS,
                    action = AuditActionType.IMPORTANT_SETTINGS_UPDATED,
                    recordId = "HELPLINE",
                    recordTitle = "Support Helpline",
                    previousValue = previous,
                    newValue = null,
                    diffSummary = details,
                    performedByOverride = admin.adminCode,
                    createdAtMillis = now
                )
            }

            helplinePreferences.clearHelpline()
            DomainResult.Success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Failed to delete helpline configuration", e)
            DomainResult.Failure(AuthError.DATABASE_ERROR)
        }
    }

    override suspend fun refreshFromCloud(): DomainResult<HelplineConfig?> =
        withContext(Dispatchers.IO) {
            ensureCloudListener()
            val firebaseUid = resolveCurrentFirebaseUid()
                ?: return@withContext DomainResult.Success(helplinePreferences.getHelpline())
            val firestore = resolveFirestore()
                ?: return@withContext DomainResult.Success(helplinePreferences.getHelpline())
            if (firebaseUid.isBlank()) {
                return@withContext DomainResult.Success(helplinePreferences.getHelpline())
            }
            try {
                val snapshot = firestore.collection(COLLECTION_APP_CONFIG)
                    .document(DOC_HELPLINE)
                    .get()
                    .await()
                if (!snapshot.exists()) {
                    helplinePreferences.clearHelpline()
                    DomainResult.Success(null)
                } else {
                    val remoteNum = snapshot.getString(FIELD_HELPLINE_NUMBER).orEmpty()
                    if (!ValidationUseCases.validateMobileNumber(remoteNum)) {
                        helplinePreferences.clearHelpline()
                        DomainResult.Success(null)
                    } else {
                        val cfg = HelplineConfig(
                            number = ValidationUseCases.normalizeMobileNumber(remoteNum),
                            updatedAtMillis = snapshot.getTimestamp(FIELD_UPDATED_AT)
                                ?.toDate()?.time ?: System.currentTimeMillis(),
                            updatedByAdminCode = snapshot.getString(FIELD_UPDATED_BY_ADMIN_CODE).orEmpty()
                        )
                        helplinePreferences.setHelpline(cfg)
                        DomainResult.Success(cfg)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Failed to refresh helpline from cloud", e)
                DomainResult.Failure(AuthError.DATABASE_ERROR)
            }
        }

    private suspend fun requireAuthorizedGlobalAdmin(): AdminAccountEntity? {
        val session = sessionPreferences.getSessionState()
        if (!session.isLoggedIn || session.role != SessionRole.ADMIN || session.adminId == null) {
            return null
        }
        val admin = adminDao.getAdmin() ?: return null
        if (admin.adminId != session.adminId) return null
        if (admin.sessionVersion != session.sessionVersion) return null

        val sessionId = session.sessionId
        if (!sessionId.isNullOrBlank()) {
            val now = System.currentTimeMillis()
            val activeSession = securityDao.getSessionById(sessionId)
            if (activeSession != null && (
                    activeSession.isRevoked ||
                        activeSession.expiresAtMillis <= now ||
                        activeSession.actorRole != SessionRole.ADMIN.name ||
                        activeSession.actorId != admin.adminId ||
                        activeSession.sessionVersion != admin.sessionVersion
                    )
            ) {
                return null
            }
        }
        val cloudCheck = adminCloudAuthVerifier.verifyCurrentAdmin(forceRefresh = false)
        if (cloudCheck !is AdminCloudVerificationResult.Verified) {
            return null
        }
        return admin
    }
}

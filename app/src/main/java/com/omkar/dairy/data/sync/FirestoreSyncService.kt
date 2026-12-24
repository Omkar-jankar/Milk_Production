package com.omkar.dairy.data.sync

import android.app.Activity
import android.content.Context
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.NoCredentialException
import androidx.room.withTransaction
import com.example.R
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.omkar.dairy.data.entity.AuthSessionEntity
import com.omkar.dairy.data.entity.RegisteredDeviceEntity
import com.omkar.dairy.data.entity.SyncQueueEntity
import com.omkar.dairy.data.local.OmkarDairyDatabase
import com.omkar.dairy.data.local.SessionPreferences
import com.omkar.dairy.data.local.SessionState
import com.omkar.dairy.data.owner.OwnerCloudAuthGateway
import com.omkar.dairy.data.owner.OwnerCloudStatusCheck
import com.omkar.dairy.data.receipt.CustomerCloudSlipService
import com.omkar.dairy.data.security.SecurityCoordinator
import com.omkar.dairy.domain.model.AuditActionType
import com.omkar.dairy.domain.model.AuditModule
import com.omkar.dairy.domain.model.SessionRole
import com.omkar.dairy.domain.model.SyncEntityType
import com.omkar.dairy.domain.model.SyncRecordStatus
import com.omkar.dairy.domain.model.SyncRunResult
import com.omkar.dairy.utils.ConnectivityMonitor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Phase 9: Offline-first Cloud Sync Engine backed by Firebase Auth (Google Sign-In via Credential Manager)
 * and the single provisioned Firestore database (`R.string.firestore_database_id`).
 *
 * Guarantees:
 * - Idempotency via `sync_operations/{operationId}` check before writing
 * - Safe conflict detection via remote `recordVersion` & SHA-256 comparison
 * - Marks `SYNCED` locally only after Firestore commit confirmation
 * - Zero direct Room wipes; financial records protected against silent overwrites
 */
class FirestoreSyncService(
    private val context: Context,
    private val database: OmkarDairyDatabase,
    private val syncPreferences: SyncPreferences,
    private val connectivityMonitor: ConnectivityMonitor,
    private val sessionPreferences: SessionPreferences? = null,
    private val ownerCloudAuthGateway: OwnerCloudAuthGateway? = null,
    private val tenantTransport: TenantCloudSyncTransport? = null,
    private val pendingRevocationStore: com.omkar.dairy.data.owner.PendingSessionRevocationStore? = null
) {
    companion object {
        const val SYNC_CURSOR_OVERLAP_MILLIS: Long = 120_000L
        const val STUCK_SYNCING_RECOVERY_MILLIS: Long = 120_000L
        const val DEVICE_SESSION_SYNC_INTERVAL_MILLIS: Long = 5 * 60_000L
    }
    private val syncMutex = Mutex()
    private val auth: FirebaseAuth by lazy { FirebaseAuth.getInstance() }
    private val firestore: FirebaseFirestore by lazy {
        FirebaseFirestore.getInstance(
            FirebaseApp.getInstance(),
            context.getString(R.string.firestore_database_id)
        )
    }
    private val resolvedTenantTransport: TenantCloudSyncTransport by lazy {
        tenantTransport ?: FirestoreTenantCloudSyncTransport {
            runCatching { firestore }.getOrNull()
        }
    }

    fun getCurrentUser(): FirebaseUser? = runCatching { auth.currentUser }.getOrNull()

    suspend fun signInWithGoogle(activity: Activity): Result<FirebaseUser> {
        return try {
            val webClientIdResId = context.resources.getIdentifier(
                "default_web_client_id",
                "string",
                context.packageName
            )
            val webClientId = if (webClientIdResId != 0) context.getString(webClientIdResId) else ""
            if (webClientId.isBlank()) {
                return Result.failure(IllegalStateException("Missing default_web_client_id"))
            }
            val credentialManager = CredentialManager.create(activity)
            val result = try {
                val signInOption = GetSignInWithGoogleOption.Builder(webClientId).build()
                val req = GetCredentialRequest.Builder().addCredentialOption(signInOption).build()
                credentialManager.getCredential(activity, req)
            } catch (noCred: NoCredentialException) {
                val googleIdOption = GetGoogleIdOption.Builder()
                    .setFilterByAuthorizedAccounts(false)
                    .setServerClientId(webClientId)
                    .setAutoSelectEnabled(false)
                    .build()
                val req = GetCredentialRequest.Builder().addCredentialOption(googleIdOption).build()
                credentialManager.getCredential(activity, req)
            }

            val tokenCred = GoogleIdTokenCredential.createFrom(result.credential.data)
            val firebaseCred = GoogleAuthProvider.getCredential(tokenCred.idToken, null)
            val authResult = auth.signInWithCredential(firebaseCred).await()
            val user = authResult.user
                ?: return Result.failure(IllegalStateException("Firebase sign-in returned null user"))
            Result.success(user)
        } catch (e: CancellationException) {
            throw e
        } catch (_: GetCredentialCancellationException) {
            Result.failure(IllegalStateException("Google Sign-In cancelled"))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun signOut() {
        runCatching {
            CredentialManager.create(context).clearCredentialState(ClearCredentialStateRequest())
        }
        runCatching { auth.signOut() }
    }

    suspend fun syncPendingQueue(includeFailed: Boolean = true): SyncRunResult =
        withContext(Dispatchers.IO) {
            if (!syncMutex.tryLock()) {
                return@withContext SyncRunResult.Completed(
                    syncedCount = 0,
                    failedCount = 0,
                    conflictCount = 0,
                    skippedReason = "Sync already in progress"
                )
            }
            try {
            val activeSession = sessionPreferences?.getSessionState()
            if (activeSession != null &&
                activeSession.isLoggedIn &&
                activeSession.role == SessionRole.OWNER &&
                !activeSession.tenantDairyId.isNullOrBlank() &&
                !activeSession.ownerFirebaseUid.isNullOrBlank() &&
                activeSession.ownerId != null
            ) {
                return@withContext syncTenantBidirectional(
                    session = activeSession,
                    includeFailed = includeFailed
                )
            }

            val user = getCurrentUser()
            if (user == null) {
                val reason = "Google Sign-In required for Cloud Sync"
                syncPreferences.recordSyncResult(
                    state = "AUTH_REQUIRED",
                    errorMessage = reason
                )
                return@withContext SyncRunResult.AuthRequired(reason)
            }

            if (!connectivityMonitor.isCurrentlyOnline()) {
                val reason = "Device offline; changes saved locally"
                syncPreferences.recordSyncResult(
                    state = "OFFLINE",
                    errorMessage = reason
                )
                return@withContext SyncRunResult.Completed(
                    syncedCount = 0,
                    failedCount = 0,
                    conflictCount = 0,
                    skippedReason = reason
                )
            }

            val cloudSlipService = CustomerCloudSlipService(
                context = context.applicationContext,
                database = database,
                connectivityMonitor = connectivityMonitor
            )

            val queueDao = database.syncQueueDao()
            val recoverNow = System.currentTimeMillis()
            queueDao.recoverStuckSyncingItems(
                staleBeforeMillis = recoverNow - STUCK_SYNCING_RECOVERY_MILLIS,
                updatedAt = recoverNow
            )
            val pendingItems = queueDao.getPendingOrFailedItems().filter {
                includeFailed || it.status == SyncRecordStatus.PENDING.name
            }

            if (pendingItems.isEmpty()) {
                val cloudSynced = runCatching { cloudSlipService.syncPendingCloudSlips() }.getOrDefault(0)
                val now = System.currentTimeMillis()
                syncPreferences.recordSyncResult(
                    state = if (cloudSynced > 0) "SYNCED" else "IDLE",
                    succeededAt = now,
                    attemptAt = now,
                    errorMessage = null
                )
                return@withContext SyncRunResult.Completed(cloudSynced, 0, 0)
            }

            syncPreferences.setSyncing()

            var synced = 0
            var failed = 0
            var conflicts = 0
            var lastErr: String? = null

            for (item in pendingItems) {
                when (val outcome = processSingleQueueItem(user.uid, item)) {
                    ItemOutcome.SYNCED -> synced++
                    ItemOutcome.CONFLICT -> conflicts++
                    is ItemOutcome.FAILED -> {
                        failed++
                        if (lastErr == null) lastErr = outcome.reason
                    }
                }
            }

            val cloudSlipsSynced = runCatching { cloudSlipService.syncPendingCloudSlips() }.getOrDefault(0)
            synced += cloudSlipsSynced

            val finishedAt = System.currentTimeMillis()
            val finalState = when {
                conflicts > 0 -> "CONFLICT"
                failed > 0 -> "PARTIAL_ERROR"
                else -> "SYNCED"
            }
            syncPreferences.recordSyncResult(
                state = finalState,
                succeededAt = if (synced > 0 && failed == 0) finishedAt else syncPreferences.getState().lastSuccessfulSyncAt,
                attemptAt = finishedAt,
                errorMessage = lastErr
            )

            SyncRunResult.Completed(
                syncedCount = synced,
                failedCount = failed,
                conflictCount = conflicts
            )
            } finally {
                syncMutex.unlock()
            }
        }

    private suspend fun syncTenantBidirectional(
        session: SessionState,
        includeFailed: Boolean
    ): SyncRunResult {
        val tenantDairyId = session.tenantDairyId.orEmpty()
        val ownerUid = session.ownerFirebaseUid.orEmpty()
        val localOwnerId = session.ownerId ?: return SyncRunResult.AuthRequired("Owner session missing")
        val localDairyId = session.dairyId
            ?: database.dairyProfileDao().getDairyProfileByOwnerId(localOwnerId)?.dairyId
            ?: localOwnerId

        val checkNow = System.currentTimeMillis()
        // 0. Layer A local session integrity check before any cloud call or queue push.
        sessionPreferences?.let { sp ->
            when (
                val localCheck = SecurityCoordinator.validateCurrentOwnerSession(
                    database = database,
                    sessionPreferences = sp,
                    featureName = "cloud_sync",
                    recordAuditOnFailure = true,
                    nowMillis = checkNow
                )
            ) {
                is SecurityCoordinator.LocalSessionValidationResult.Invalid -> {
                    if (localCheck.requiresReauth) {
                        sp.clearSession(lockedByInactivity = false)
                    }
                    syncPreferences.recordSyncResult(state = "AUTH_REQUIRED", errorMessage = localCheck.summary)
                    return SyncRunResult.AuthRequired(localCheck.summary)
                }
                is SecurityCoordinator.LocalSessionValidationResult.Valid -> Unit
            }
        }

        if (!connectivityMonitor.isCurrentlyOnline()) {
            if (ownerUid.isNotBlank() && sessionPreferences?.isOfflineGraceExpired(session, checkNow) == true) {
                val reason = "Offline verification grace period expired; online verification required"
                SecurityCoordinator.recordSecurityEventSafe(
                    database = database,
                    action = AuditActionType.OWNER_SESSION_REAUTH_REQUIRED,
                    recordId = session.sessionId ?: tenantDairyId,
                    recordTitle = "cloud_sync",
                    diffSummary = reason,
                    module = AuditModule.SECURITY,
                    nowMillis = checkNow
                )
                syncPreferences.recordSyncResult(state = "AUTH_REQUIRED", errorMessage = reason)
                return SyncRunResult.AuthRequired(reason)
            }
            val reason = "Device offline; changes saved locally"
            syncPreferences.recordSyncResult(state = "OFFLINE", errorMessage = reason)
            return SyncRunResult.Completed(0, 0, 0, skippedReason = reason)
        }

        // 1. Enforce cloud Owner ACTIVE status, sessionVersion, and single-device session revocation before syncing data.
        ownerCloudAuthGateway?.let { gateway ->
            when (
                val statusCheck = gateway.checkOwnerAndSessionStatus(
                    ownerUid = ownerUid,
                    tenantDairyId = tenantDairyId,
                    sessionId = session.sessionId,
                    localSessionVersion = session.sessionVersion
                )
            ) {
                is OwnerCloudStatusCheck.Blocked -> {
                    val eventNow = System.currentTimeMillis()
                    database.ownerDao().getOwnerById(localOwnerId)?.let { owner ->
                        database.ownerDao().updateOwner(owner.copy(accountStatus = statusCheck.status.name))
                    }
                    sessionPreferences?.clearCloudVerification()
                    runCatching { gateway.signOutOwner() }
                    sessionPreferences?.clearSession(lockedByInactivity = false)
                    val reason = "Account status is ${statusCheck.status.name}"
                    SecurityCoordinator.recordSecurityEventSafe(
                        database = database,
                        action = AuditActionType.OWNER_SESSION_REAUTH_REQUIRED,
                        recordId = session.sessionId ?: tenantDairyId,
                        recordTitle = "cloud_sync",
                        diffSummary = "Cloud verification blocked session: $reason",
                        module = AuditModule.SECURITY,
                        nowMillis = eventNow
                    )
                    syncPreferences.recordSyncResult(state = "AUTH_REQUIRED", errorMessage = reason)
                    return SyncRunResult.AuthRequired(reason)
                }
                OwnerCloudStatusCheck.NotFound -> {
                    val eventNow = System.currentTimeMillis()
                    session.sessionId?.let { sid ->
                        database.phase15SecurityDao().revokeSessionById(
                            sid,
                            eventNow,
                            "Owner cloud account not found or deleted"
                        )
                    }
                    sessionPreferences?.clearCloudVerification()
                    runCatching { gateway.signOutOwner() }
                    sessionPreferences?.clearSession(lockedByInactivity = false)
                    val reason = "Owner cloud account not found or deleted"
                    SecurityCoordinator.recordSecurityEventSafe(
                        database = database,
                        action = AuditActionType.OWNER_SESSION_REAUTH_REQUIRED,
                        recordId = session.sessionId ?: tenantDairyId,
                        recordTitle = "cloud_sync",
                        diffSummary = reason,
                        module = AuditModule.SECURITY,
                        nowMillis = eventNow
                    )
                    syncPreferences.recordSyncResult(state = "AUTH_REQUIRED", errorMessage = reason)
                    return SyncRunResult.AuthRequired(reason)
                }
                is OwnerCloudStatusCheck.SessionVersionStale -> {
                    val eventNow = System.currentTimeMillis()
                    database.ownerDao().getOwnerById(localOwnerId)?.let { owner ->
                        database.ownerDao().updateOwner(
                            owner.copy(
                                sessionVersion = maxOf(owner.sessionVersion, statusCheck.remoteSessionVersion),
                                updatedAt = eventNow
                            )
                        )
                    }
                    session.sessionId?.let { sid ->
                        database.phase15SecurityDao().revokeSessionById(
                            sid,
                            eventNow,
                            "Session expired due to newer account version"
                        )
                    }
                    runCatching { gateway.signOutOwner() }
                    sessionPreferences?.clearSession(lockedByInactivity = false)
                    val reason = "Session expired due to newer account version"
                    SecurityCoordinator.recordSecurityEventSafe(
                        database = database,
                        action = AuditActionType.STALE_SESSION_BLOCKED,
                        recordId = session.sessionId ?: tenantDairyId,
                        recordTitle = "cloud_sync",
                        diffSummary = reason,
                        module = AuditModule.SECURITY,
                        nowMillis = eventNow
                    )
                    syncPreferences.recordSyncResult(state = "AUTH_REQUIRED", errorMessage = reason)
                    return SyncRunResult.AuthRequired(reason)
                }
                OwnerCloudStatusCheck.SessionRevoked -> {
                    val eventNow = System.currentTimeMillis()
                    session.sessionId?.let { sid ->
                        database.phase15SecurityDao().revokeSessionById(
                            sid,
                            eventNow,
                            "Revoked from another device"
                        )
                    }
                    runCatching { gateway.signOutOwner() }
                    sessionPreferences?.clearSession(lockedByInactivity = false)
                    val reason = "This device session was revoked"
                    SecurityCoordinator.recordSecurityEventSafe(
                        database = database,
                        action = AuditActionType.STALE_SESSION_BLOCKED,
                        recordId = session.sessionId ?: tenantDairyId,
                        recordTitle = "cloud_sync",
                        diffSummary = reason,
                        module = AuditModule.SECURITY,
                        nowMillis = eventNow
                    )
                    syncPreferences.recordSyncResult(state = "AUTH_REQUIRED", errorMessage = reason)
                    return SyncRunResult.AuthRequired(reason)
                }
                is OwnerCloudStatusCheck.Active -> {
                    val verifiedNow = System.currentTimeMillis()
                    sessionPreferences?.recordCloudVerification(ownerUid, verifiedNow)
                    database.ownerDao().getOwnerById(localOwnerId)?.let { owner ->
                        val remoteProfile = statusCheck.profile
                        if (owner.accountStatus != remoteProfile.accountStatus.name ||
                            (remoteProfile.ownerName.isNotBlank() && owner.ownerName != remoteProfile.ownerName) ||
                            remoteProfile.sessionVersion > owner.sessionVersion
                        ) {
                            database.ownerDao().updateOwner(
                                owner.copy(
                                    ownerName = remoteProfile.ownerName.ifBlank { owner.ownerName },
                                    accountStatus = remoteProfile.accountStatus.name,
                                    sessionVersion = maxOf(owner.sessionVersion, remoteProfile.sessionVersion),
                                    updatedAt = verifiedNow
                                )
                            )
                        }
                    }
                }
                OwnerCloudStatusCheck.OfflineOrUnavailable -> {
                    val offlineNow = System.currentTimeMillis()
                    if (ownerUid.isNotBlank() && sessionPreferences?.isOfflineGraceExpired(session, offlineNow) == true) {
                        val reason = "Offline verification grace period expired; online verification required"
                        SecurityCoordinator.recordSecurityEventSafe(
                            database = database,
                            action = AuditActionType.OWNER_SESSION_REAUTH_REQUIRED,
                            recordId = session.sessionId ?: tenantDairyId,
                            recordTitle = "cloud_sync",
                            diffSummary = reason,
                            module = AuditModule.SECURITY,
                            nowMillis = offlineNow
                        )
                        syncPreferences.recordSyncResult(state = "AUTH_REQUIRED", errorMessage = reason)
                        return SyncRunResult.AuthRequired(reason)
                    }
                    val reason = "Cloud verification unavailable; changes saved locally"
                    syncPreferences.recordSyncResult(state = "OFFLINE", errorMessage = reason)
                    return SyncRunResult.Completed(0, 0, 0, skippedReason = reason)
                }
            }
        }

        // 1b. Retry any queued cloud session revocations scoped strictly to this Owner & tenant.
        ownerCloudAuthGateway?.let { gateway ->
            val retryNow = System.currentTimeMillis()
            val retrySummary = pendingRevocationStore?.processDueRevocations(
                gateway = gateway,
                tenantDairyId = tenantDairyId,
                ownerUid = ownerUid,
                nowMillis = retryNow
            )
            if (retrySummary != null) {
                for ((failedSid, code) in retrySummary.failedEntries) {
                    SecurityCoordinator.recordSecurityEventSafe(
                        database = database,
                        action = AuditActionType.SESSION_REVOCATION_RETRY_FAILED,
                        recordId = failedSid,
                        recordTitle = "cloud_sync",
                        diffSummary = "Queued revocation retry deferred (code=$code)",
                        module = AuditModule.SESSION,
                        nowMillis = retryNow
                    )
                }
                for ((droppedSid, code) in retrySummary.droppedEntries) {
                    SecurityCoordinator.recordSecurityEventSafe(
                        database = database,
                        action = AuditActionType.SESSION_REVOCATION_RETRY_FAILED,
                        recordId = droppedSid,
                        recordTitle = "cloud_sync",
                        diffSummary = "Queued revocation dropped permanently (code=$code)",
                        module = AuditModule.SESSION,
                        nowMillis = retryNow
                    )
                }
            }
        }

        syncPreferences.setSyncing()
        val queueDao = database.syncQueueDao()
        val recoverNow = System.currentTimeMillis()
        queueDao.recoverStuckSyncingItems(
            staleBeforeMillis = recoverNow - STUCK_SYNCING_RECOVERY_MILLIS,
            updatedAt = recoverNow
        )
        val pendingItems = queueDao.getPendingOrFailedItems().filter {
            includeFailed || it.status == SyncRecordStatus.PENDING.name
        }

        var synced = 0
        var failed = 0
        var conflicts = 0
        var lastErr: String? = null

        // 2. PUSH local pending domain mutations to /dairies/{tenantDairyId}/sync_records
        for (item in pendingItems) {
            val entityType = SyncEntityType.fromCode(item.entityType)
            if (entityType == SyncEntityType.AUDIT_HISTORY || entityType == SyncEntityType.RECYCLE_BIN) {
                continue
            }
            when (val outcome = pushTenantQueueItem(tenantDairyId, ownerUid, item, entityType)) {
                ItemOutcome.SYNCED -> synced++
                ItemOutcome.CONFLICT -> conflicts++
                is ItemOutcome.FAILED -> {
                    failed++
                    lastErr = outcome.reason
                }
            }
        }

        // 3. PULL remote tenant mutations since lastPulledAt with overlap window so skewed clocks
        //    or slightly delayed server commits are never skipped; TenantRecordApplier deduplicates safely.
        val lastPulledAt = syncPreferences.getLastPulledAt(tenantDairyId)
        val effectiveSince = if (lastPulledAt > 0L) {
            (lastPulledAt - SYNC_CURSOR_OVERLAP_MILLIS).coerceAtLeast(0L)
        } else {
            0L
        }
        val pullResult = resolvedTenantTransport.pullRecords(tenantDairyId, effectiveSince)
        if (pullResult.isSuccess) {
            val pulledRecords = pullResult.getOrNull().orEmpty()
            if (pulledRecords.isNotEmpty()) {
                val applySummary = TenantRecordApplier(database).applyRemoteBatch(
                    expectedTenantDairyId = tenantDairyId,
                    ownerId = localOwnerId,
                    dairyId = localDairyId,
                    records = pulledRecords
                )
                synced += applySummary.appliedCount
                conflicts += applySummary.conflictCount
                if (applySummary.failedCount > 0) {
                    failed += applySummary.failedCount
                    lastErr = applySummary.lastError ?: lastErr ?: "Failed to apply ${applySummary.failedCount} remote record(s)"
                }
                val earliestFailedTs = applySummary.earliestFailedUpdatedAtMillis
                val maxSafeServerTs = pulledRecords
                    .mapNotNull { rec ->
                        rec.updatedAtMillis.takeIf { ts ->
                            ts > 0L && (earliestFailedTs == null || ts < earliestFailedTs)
                        }
                    }
                    .maxOrNull() ?: lastPulledAt
                if (maxSafeServerTs > lastPulledAt) {
                    syncPreferences.setLastPulledAt(tenantDairyId, maxSafeServerTs)
                }
            }
        } else {
            val pullErr = pullResult.exceptionOrNull()?.let {
                com.omkar.dairy.domain.usecase.SecurityInputValidator.scrubSensitiveError(
                    it.localizedMessage ?: it.javaClass.simpleName
                )
            } ?: "Cloud pull failed"
            failed++
            lastErr = pullErr
        }

        // 4. Synchronize multi-device registry and session list into local Room for Security Dashboard.
        //    Throttled to reduce redundant Firestore Spark reads on back-to-back syncs; authoritative
        //    owner/session validity check (Step 1) still runs on every sync.
        ownerCloudAuthGateway?.let { gateway ->
            val deviceSyncNow = System.currentTimeMillis()
            val lastDeviceSyncAt = syncPreferences.getLastDeviceSyncAt(tenantDairyId)
            val shouldRefreshDevices = lastDeviceSyncAt <= 0L ||
                (deviceSyncNow - lastDeviceSyncAt) >= DEVICE_SESSION_SYNC_INTERVAL_MILLIS
            if (shouldRefreshDevices) {
                runCatching {
                    val remoteDevices = gateway.fetchDevices(tenantDairyId)
                    val remoteSessions = gateway.fetchSessions(tenantDairyId)
                    val ownerLabel = database.ownerDao().getOwnerById(localOwnerId)?.ownerName ?: "Dairy Owner"
                    val securityDao = database.phase15SecurityDao()
                    val fallbackCreatedAt = System.currentTimeMillis()
                    database.withTransaction {
                        for (rd in remoteDevices) {
                            val existing = securityDao.getDeviceById(rd.deviceId)
                            securityDao.upsertDevice(
                                RegisteredDeviceEntity(
                                    deviceId = rd.deviceId,
                                    actorRole = SessionRole.OWNER.name,
                                    actorId = localOwnerId,
                                    ownerId = localOwnerId,
                                    dairyId = localDairyId,
                                    deviceName = rd.deviceName,
                                    deviceModel = rd.deviceModel,
                                    osVersion = rd.osVersion,
                                    isTrusted = rd.isTrusted,
                                    firstSeenAtMillis = existing?.firstSeenAtMillis?.let { minOf(it, rd.firstSeenAtMillis) } ?: rd.firstSeenAtMillis,
                                    lastSeenAtMillis = maxOf(existing?.lastSeenAtMillis ?: 0L, rd.lastSeenAtMillis),
                                    loginCount = maxOf(existing?.loginCount ?: 1, rd.loginCount)
                                )
                            )
                        }
                        for (rs in remoteSessions) {
                            val isCurrent = rs.sessionId == session.sessionId
                            val existing = securityDao.getSessionById(rs.sessionId)
                            securityDao.upsertSession(
                                AuthSessionEntity(
                                    sessionId = rs.sessionId,
                                    actorRole = SessionRole.OWNER.name,
                                    actorId = localOwnerId,
                                    ownerId = localOwnerId,
                                    dairyId = localDairyId,
                                    actorLabel = existing?.actorLabel ?: ownerLabel,
                                    deviceId = rs.deviceId,
                                    deviceName = rs.deviceName,
                                    sessionVersion = rs.sessionVersion,
                                    createdAtMillis = if (rs.createdAtMillis > 0L) rs.createdAtMillis else (existing?.createdAtMillis ?: fallbackCreatedAt),
                                    lastActiveAtMillis = maxOf(existing?.lastActiveAtMillis ?: 0L, rs.lastActiveAtMillis),
                                    expiresAtMillis = if (rs.expiresAtMillis > 0L) rs.expiresAtMillis else (existing?.expiresAtMillis ?: (fallbackCreatedAt + 86_400_000L)),
                                    isCurrentDevice = isCurrent,
                                    isRevoked = rs.isRevoked || (existing?.isRevoked == true),
                                    revokedAtMillis = rs.revokedAtMillis ?: existing?.revokedAtMillis,
                                    revokedReason = rs.revokedReason ?: existing?.revokedReason,
                                    suspiciousFlag = existing?.suspiciousFlag ?: false,
                                    suspiciousReason = existing?.suspiciousReason
                                )
                            )
                        }
                    }
                    syncPreferences.setLastDeviceSyncAt(tenantDairyId, deviceSyncNow)
                }
            }
        }

        val finishedAt = System.currentTimeMillis()
        val finalState = when {
            conflicts > 0 -> "CONFLICT"
            failed > 0 -> "PARTIAL_ERROR"
            else -> "SYNCED"
        }
        syncPreferences.recordSyncResult(
            state = finalState,
            succeededAt = if (failed == 0) finishedAt else syncPreferences.getState().lastSuccessfulSyncAt,
            attemptAt = finishedAt,
            errorMessage = lastErr
        )
        return SyncRunResult.Completed(
            syncedCount = synced,
            failedCount = failed,
            conflictCount = conflicts
        )
    }

    private suspend fun pushTenantQueueItem(
        tenantDairyId: String,
        ownerUid: String,
        item: SyncQueueEntity,
        entityType: SyncEntityType
    ): ItemOutcome {
        val queueDao = database.syncQueueDao()
        val now = System.currentTimeMillis()
        queueDao.update(item.copy(status = SyncRecordStatus.SYNCING.name, updatedAt = now))

        val opId = sanitizeId(item.operationId)
        val syncUuid = sanitizeId(item.syncUuid)
        val recordKey = sanitizeId("${entityType.name}_$syncUuid")
        val localJsonObj = runCatching { JSONObject(item.payloadJson) }.getOrElse { JSONObject() }
        val isDeleted = localJsonObj.optBoolean("isDeleted", false) || localJsonObj.optInt("isDeleted", 0) == 1
        val localRecordIdLong = item.localRecordId.toLongOrNull() ?: 0L
        val checksum = SyncQueueEnqueuer.sha256Hex(item.payloadJson)

        val request = TenantPushRequest(
            tenantDairyId = tenantDairyId,
            ownerUid = ownerUid,
            recordKey = recordKey,
            operationId = opId,
            entityType = entityType,
            localRecordId = localRecordIdLong,
            syncUuid = syncUuid,
            operationType = item.operationType,
            recordVersion = item.recordVersion.coerceAtLeast(1),
            deleted = isDeleted,
            financialProtected = item.isFinancialProtected,
            checksumSha256 = checksum,
            payloadJson = item.payloadJson
        )

        return when (val res = resolvedTenantTransport.pushRecord(request)) {
            TenantPushResult.Committed,
            TenantPushResult.AlreadyApplied -> {
                markQueueAndEntitySynced(item)
                ItemOutcome.SYNCED
            }
            is TenantPushResult.Conflict -> {
                val detectedAt = System.currentTimeMillis()
                val sanitizedLocal = sanitizePayloadForStorage(item.payloadJson)
                val sanitizedRemote = sanitizePayloadForStorage(res.remote.payloadJson)
                database.withTransaction {
                    database.syncQueueDao().update(
                        item.copy(
                            status = SyncRecordStatus.CONFLICT.name,
                            conflictLocalJson = sanitizedLocal,
                            conflictRemoteJson = sanitizedRemote,
                            conflictRemoteVersion = res.remote.recordVersion,
                            conflictRemoteUpdatedAt = res.remote.updatedAtMillis,
                            conflictDetectedAt = detectedAt,
                            updatedAt = detectedAt
                        )
                    )
                    updateEntitySyncStatusLocked(entityType, localRecordIdLong, SyncRecordStatus.CONFLICT.name)
                }
                ItemOutcome.CONFLICT
            }
            is TenantPushResult.Failed -> {
                markQueueFailed(item, res.reason)
                ItemOutcome.FAILED(res.reason)
            }
        }
    }

    private sealed interface ItemOutcome {
        data object SYNCED : ItemOutcome
        data object CONFLICT : ItemOutcome
        data class FAILED(val reason: String) : ItemOutcome
    }

    private suspend fun processSingleQueueItem(
        uid: String,
        item: SyncQueueEntity
    ): ItemOutcome {
        val queueDao = database.syncQueueDao()
        val now = System.currentTimeMillis()
        queueDao.update(item.copy(status = SyncRecordStatus.SYNCING.name, updatedAt = now))

        val entityType = SyncEntityType.fromCode(item.entityType)
        return when (entityType) {
            SyncEntityType.AUDIT_HISTORY -> pushAuditHistoryItem(uid, item)
            SyncEntityType.RECYCLE_BIN -> pushRecycleBinItem(uid, item)
            else -> pushDomainSyncRecord(uid, item, entityType)
        }
    }

    private suspend fun pushAuditHistoryItem(
        uid: String,
        item: SyncQueueEntity
    ): ItemOutcome {
        val auditUuid = sanitizeId(item.syncUuid)
        val docPath = "users/$uid/audit_history/$auditUuid"
        return try {
            val docRef = firestore.document(docPath)
            val existing = docRef.get().await()
            if (!existing.exists()) {
                val json = JSONObject(item.payloadJson)
                val payload = mapOf<String, Any?>(
                    "userId" to uid,
                    "auditUuid" to auditUuid,
                    "auditId" to json.optLong("auditId", item.localRecordId.toLongOrNull() ?: 1L).coerceAtLeast(1L),
                    "moduleName" to json.optString("moduleName", "SETTINGS").take(40),
                    "recordId" to json.optString("recordId", item.localRecordId).take(64),
                    "actionType" to json.optString("actionType", "IMPORTANT_SETTINGS_UPDATED").take(64),
                    "actionDate" to json.optString("actionDate", "1970-01-01").take(20),
                    "actionTime" to json.optString("actionTime", "00:00:00").take(20),
                    "performedBy" to json.optString("performedBy", "Dairy Owner").take(80),
                    "previousValue" to json.optStringOrNull("previousValue")?.take(16000),
                    "newValue" to json.optStringOrNull("newValue")?.take(16000),
                    "diffSummary" to json.optStringOrNull("diffSummary")?.take(4000),
                    "reasonRemark" to json.optStringOrNull("reasonOrRemark")?.take(500),
                    "syncedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                docRef.set(payload).await()
            }
            markQueueAndEntitySynced(item)
            ItemOutcome.SYNCED
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            val errJson = FirestoreErrorHandler.handleFirestoreError(
                t, SyncFirestoreOperationType.WRITE, docPath, auth
            )
            val safeErr = com.omkar.dairy.domain.usecase.SecurityInputValidator.scrubSensitiveError(t.localizedMessage ?: errJson)
            markQueueFailed(item, safeErr)
            ItemOutcome.FAILED(safeErr)
        }
    }

    private suspend fun pushRecycleBinItem(
        uid: String,
        item: SyncQueueEntity
    ): ItemOutcome {
        val recycleUuid = sanitizeId(item.syncUuid)
        val docPath = "users/$uid/recycle_bin/$recycleUuid"
        return try {
            val docRef = firestore.document(docPath)
            val json = JSONObject(item.payloadJson)
            val existing = docRef.get().await()
            val status = json.optString("status", "IN_BIN")

            if (!existing.exists()) {
                val payload = mapOf<String, Any?>(
                    "userId" to uid,
                    "recycleUuid" to recycleUuid,
                    "category" to json.optString("category", "NON_FINANCIAL"),
                    "entityType" to json.optString("entityTable", "customers").take(40),
                    "originalRecordId" to json.optLong("originalRecordId", 1L).coerceAtLeast(1L),
                    "displayTitle" to json.optString("displayTitle", "Record").take(150).ifBlank { "Record" },
                    "displaySubtitle" to json.optString("displaySubtitle", "").take(250),
                    "status" to status,
                    "deletedBy" to json.optString("deletedBy", "Dairy Owner").take(80).ifBlank { "Dairy Owner" },
                    "deletionReason" to json.optStringOrNull("deletionReason")?.take(500),
                    "deletedAtMillis" to json.optLong("deletedAt", item.createdAt).coerceAtLeast(0L),
                    "restoredAtMillis" to json.optLongOrNull("restoredAt")?.coerceAtLeast(0L),
                    "permanentlyDeletedAtMillis" to json.optLongOrNull("permanentlyDeletedAt")?.coerceAtLeast(0L),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                docRef.set(payload).await()
            } else if (existing.getString("status") == "IN_BIN" && status != "IN_BIN") {
                val updates = hashMapOf<String, Any>(
                    "status" to status,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                json.optLongOrNull("restoredAt")?.coerceAtLeast(0L)?.let {
                    updates["restoredAtMillis"] = it
                }
                json.optLongOrNull("permanentlyDeletedAt")?.coerceAtLeast(0L)?.let {
                    updates["permanentlyDeletedAtMillis"] = it
                }
                docRef.update(updates).await()
            }

            markQueueAndEntitySynced(item)
            ItemOutcome.SYNCED
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            val errJson = FirestoreErrorHandler.handleFirestoreError(
                t, SyncFirestoreOperationType.WRITE, docPath, auth
            )
            val safeErr = com.omkar.dairy.domain.usecase.SecurityInputValidator.scrubSensitiveError(t.localizedMessage ?: errJson)
            markQueueFailed(item, safeErr)
            ItemOutcome.FAILED(safeErr)
        }
    }

    private suspend fun pushDomainSyncRecord(
        uid: String,
        item: SyncQueueEntity,
        entityType: SyncEntityType
    ): ItemOutcome {
        val opId = sanitizeId(item.operationId)
        val syncUuid = sanitizeId(item.syncUuid)
        val recordKey = sanitizeId("${entityType.name}_$syncUuid")
        val recordPath = "users/$uid/sync_records/$recordKey"
        val opPath = "users/$uid/sync_operations/$opId"

        return try {
            // 1. Idempotency check: if operationId already committed on server, mark synced immediately
            val opSnap = firestore.document(opPath).get().await()
            if (opSnap.exists()) {
                markQueueAndEntitySynced(item)
                return ItemOutcome.SYNCED
            }

            val recordRef = firestore.document(recordPath)
            val opRef = firestore.document(opPath)
            val remoteSnap = recordRef.get().await()
            val localChecksum = SyncQueueEnqueuer.sha256Hex(item.payloadJson)
            val localJsonObj = runCatching { JSONObject(item.payloadJson) }.getOrElse { JSONObject() }
            val isDeleted = localJsonObj.optBoolean("isDeleted", false)
            val localRecordIdLong = item.localRecordId.toLongOrNull() ?: 0L

            if (remoteSnap.exists()) {
                val remoteVersion = (remoteSnap.getLong("recordVersion") ?: 1L).toInt()
                val remoteChecksum = remoteSnap.getString("checksumSha256")
                val remotePayload = remoteSnap.getString("payloadJson")
                val remoteLastOpId = remoteSnap.getString("lastOperationId")

                val hasVersionConflict = remoteVersion > item.recordVersion ||
                    (remoteVersion == item.recordVersion &&
                        remoteChecksum != null &&
                        remoteChecksum != localChecksum &&
                        remoteLastOpId != opId)

                if (hasVersionConflict) {
                    val detectedAt = System.currentTimeMillis()
                    val sanitizedLocal = sanitizePayloadForStorage(item.payloadJson)
                    val sanitizedRemote = remotePayload?.let { sanitizePayloadForStorage(it) }
                    database.withTransaction {
                        database.syncQueueDao().update(
                            item.copy(
                                status = SyncRecordStatus.CONFLICT.name,
                                conflictLocalJson = sanitizedLocal,
                                conflictRemoteJson = sanitizedRemote,
                                conflictRemoteVersion = remoteVersion,
                                conflictRemoteUpdatedAt = remoteSnap.getTimestamp("updatedAt")?.toDate()?.time,
                                conflictDetectedAt = detectedAt,
                                updatedAt = detectedAt
                            )
                        )
                        updateEntitySyncStatusLocked(entityType, localRecordIdLong, SyncRecordStatus.CONFLICT.name)
                    }
                    return ItemOutcome.CONFLICT
                }

                // Safe monotonic update allowed by firestore.rules (one-way latch on financialProtected)
                val effectiveProtected = (remoteSnap.getBoolean("financialProtected") == true) || item.isFinancialProtected
                val batch = firestore.batch()
                batch.update(
                    recordRef,
                    mapOf(
                        "recordVersion" to item.recordVersion,
                        "deleted" to isDeleted,
                        "financialProtected" to effectiveProtected,
                        "checksumSha256" to localChecksum,
                        "payloadJson" to item.payloadJson.take(65000),
                        "lastOperationId" to opId,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                batch.set(
                    opRef,
                    buildOperationLogMap(uid, opId, entityType, localRecordIdLong, syncUuid, item.operationType, item.recordVersion)
                )
                batch.commit().await()
            } else {
                // First create for this recordKey
                val batch = firestore.batch()
                batch.set(
                    recordRef,
                    mapOf(
                        "userId" to uid,
                        "recordKey" to recordKey,
                        "entityType" to entityType.name,
                        "localRecordId" to localRecordIdLong,
                        "syncUuid" to syncUuid,
                        "recordVersion" to item.recordVersion,
                        "deleted" to isDeleted,
                        "financialProtected" to item.isFinancialProtected,
                        "checksumSha256" to localChecksum,
                        "payloadJson" to item.payloadJson.take(65000),
                        "lastOperationId" to opId,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                batch.set(
                    opRef,
                    buildOperationLogMap(uid, opId, entityType, localRecordIdLong, syncUuid, item.operationType, item.recordVersion)
                )
                batch.commit().await()
            }

            markQueueAndEntitySynced(item)
            ItemOutcome.SYNCED
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            val errJson = FirestoreErrorHandler.handleFirestoreError(
                t, SyncFirestoreOperationType.WRITE, recordPath, auth
            )
            val safeErr = com.omkar.dairy.domain.usecase.SecurityInputValidator.scrubSensitiveError(t.localizedMessage ?: errJson)
            markQueueFailed(item, safeErr)
            ItemOutcome.FAILED(safeErr)
        }
    }

    private fun buildOperationLogMap(
        uid: String,
        opId: String,
        entityType: SyncEntityType,
        localRecordId: Long,
        syncUuid: String,
        rawOperationType: String,
        recordVersion: Int
    ): Map<String, Any> {
        val normalizedOp = when (rawOperationType) {
            "CREATE", "UPDATE", "SOFT_DELETE", "RESTORE", "REVERSE_OR_CORRECT", "CONFLICT_RESOLVED" -> rawOperationType
            "UPSERT" -> "UPDATE"
            "APPEND" -> "CREATE"
            else -> "UPDATE"
        }
        return mapOf(
            "userId" to uid,
            "operationId" to opId,
            "entityType" to entityType.name,
            "localRecordId" to localRecordId.coerceAtLeast(0L),
            "syncUuid" to syncUuid,
            "operationType" to normalizedOp,
            "recordVersion" to recordVersion.coerceAtLeast(1),
            "appliedAt" to FieldValue.serverTimestamp()
        )
    }

    private suspend fun markQueueAndEntitySynced(item: SyncQueueEntity) {
        val now = System.currentTimeMillis()
        val entityType = SyncEntityType.fromCode(item.entityType)
        val localId = item.localRecordId.toLongOrNull() ?: 0L
        database.withTransaction {
            database.syncQueueDao().update(
                item.copy(
                    status = SyncRecordStatus.SYNCED.name,
                    lastError = null,
                    updatedAt = now
                )
            )
            updateEntitySyncStatusLocked(entityType, localId, SyncRecordStatus.SYNCED.name)
        }
    }

    private suspend fun markQueueFailed(item: SyncQueueEntity, errorMsg: String) {
        val now = System.currentTimeMillis()
        val entityType = SyncEntityType.fromCode(item.entityType)
        val localId = item.localRecordId.toLongOrNull() ?: 0L
        database.withTransaction {
            database.syncQueueDao().update(
                item.copy(
                    status = SyncRecordStatus.FAILED.name,
                    retryCount = item.retryCount + 1,
                    lastError = errorMsg.take(300),
                    updatedAt = now
                )
            )
            updateEntitySyncStatusLocked(entityType, localId, SyncRecordStatus.FAILED.name)
        }
    }

    private suspend fun updateEntitySyncStatusLocked(
        entityType: SyncEntityType,
        localId: Long,
        syncStatus: String
    ) {
        if (localId <= 0L) return
        when (entityType) {
            SyncEntityType.CUSTOMER -> {
                database.customerDao().getCustomerById(localId)?.let {
                    database.customerDao().updateCustomer(it.copy(syncStatus = syncStatus))
                }
            }
            SyncEntityType.MILK_COLLECTION -> {
                database.milkCollectionDao().getById(localId)?.let {
                    database.milkCollectionDao().update(it.copy(syncStatus = syncStatus))
                }
            }
            SyncEntityType.RATE_CHART -> {
                database.rateChartDao().getChartById(localId)?.let {
                    database.rateChartDao().updateChart(it.copy(syncStatus = syncStatus))
                }
            }
            SyncEntityType.RATE_ENTRY -> {
                database.rateEntryDao().getEntryById(localId)?.let {
                    database.rateEntryDao().updateEntry(it.copy(syncStatus = syncStatus))
                }
            }
            SyncEntityType.LEDGER_TRANSACTION -> {
                database.customerLedgerDao().getById(localId)?.let {
                    database.customerLedgerDao().update(it.copy(syncStatus = syncStatus))
                }
            }
            SyncEntityType.ADVANCE -> {
                database.customerAdvanceDao().getById(localId)?.let {
                    database.customerAdvanceDao().update(it.copy(syncStatus = syncStatus))
                }
            }
            SyncEntityType.RECEIPT -> {
                database.receiptDao().getById(localId)?.let {
                    database.receiptDao().update(it.copy(syncStatus = syncStatus))
                }
            }
            SyncEntityType.DAIRY_PROFILE -> {
                database.dairyProfileDao().getDairyProfile()?.let {
                    database.dairyProfileDao().upsertDairyProfile(it.copy(syncStatus = syncStatus))
                }
            }
            SyncEntityType.APP_SETTINGS -> {
                database.appSettingsDao().getSettings()?.let {
                    database.appSettingsDao().upsertSettings(it.copy(syncStatus = syncStatus))
                }
            }
            SyncEntityType.AUDIT_HISTORY -> {
                database.auditHistoryDao().updateSyncStatus(localId, syncStatus)
            }
            SyncEntityType.RECYCLE_BIN -> {
                database.recycleBinDao().updateSyncStatus(localId, syncStatus)
            }
            SyncEntityType.SALARY_SLIP -> {
                database.salarySlipDao().getById(localId)?.let {
                    database.salarySlipDao().update(it.copy(syncStatus = syncStatus))
                }
            }
            SyncEntityType.ADVANCE_ADJUSTMENT -> {
                database.advanceAdjustmentDao().getById(localId)?.let {
                    database.tenantSyncDao().updateAdvanceAdjustment(it.copy(syncStatus = syncStatus))
                }
            }
            SyncEntityType.FEED_PRODUCT -> {
                database.tenantSyncDao().getFeedProductById(localId)?.let {
                    database.tenantSyncDao().updateFeedProduct(it.copy(syncStatus = syncStatus))
                }
            }
            SyncEntityType.FEED_STOCK_MOVEMENT -> {
                database.tenantSyncDao().getFeedMovementById(localId)?.let {
                    database.tenantSyncDao().updateFeedMovement(it.copy(syncStatus = syncStatus))
                }
            }
            SyncEntityType.FEED_PURCHASE -> {
                database.tenantSyncDao().getFeedPurchaseById(localId)?.let {
                    database.tenantSyncDao().updateFeedPurchase(it.copy(syncStatus = syncStatus))
                }
            }
            SyncEntityType.FEED_ORDER -> {
                database.tenantSyncDao().getFeedOrderById(localId)?.let {
                    database.tenantSyncDao().updateFeedOrder(it.copy(syncStatus = syncStatus))
                }
            }
            SyncEntityType.FEED_PAYMENT -> {
                database.tenantSyncDao().getFeedPaymentById(localId)?.let {
                    database.tenantSyncDao().updateFeedPayment(it.copy(syncStatus = syncStatus))
                }
            }
            SyncEntityType.DAIRY_EXPENSE -> {
                database.tenantSyncDao().getDairyExpenseById(localId)?.let {
                    database.tenantSyncDao().updateDairyExpense(it.copy(syncStatus = syncStatus))
                }
            }
            SyncEntityType.DAIRY_INCOME -> {
                database.tenantSyncDao().getDairyIncomeById(localId)?.let {
                    database.tenantSyncDao().updateDairyIncome(it.copy(syncStatus = syncStatus))
                }
            }
            SyncEntityType.SECURITY_EVENT -> Unit
        }
    }

    private fun sanitizeId(raw: String): String {
        return raw.replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
            .take(120)
            .ifBlank { "doc_id" }
    }

    private fun sanitizePayloadForStorage(raw: String): String {
        return runCatching {
            com.omkar.dairy.data.audit.AuditRecorder
                .sanitizeJsonObject(JSONObject(raw))
                .toString()
        }.getOrElse { "{}" }.take(64000)
    }

    private fun JSONObject.optStringOrNull(key: String): String? {
        if (!has(key) || isNull(key)) return null
        return optString(key).takeIf { it.isNotBlank() && it != "null" }
    }

    private fun JSONObject.optLongOrNull(key: String): Long? {
        if (!has(key) || isNull(key)) return null
        return optLong(key, -1L).takeIf { it >= 0L }
    }
}

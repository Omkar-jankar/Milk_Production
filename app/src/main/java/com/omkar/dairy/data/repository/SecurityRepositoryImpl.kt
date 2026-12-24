package com.omkar.dairy.data.repository

import androidx.room.withTransaction
import com.omkar.dairy.data.audit.AuditRecorder
import com.omkar.dairy.data.backup.BackupPreferences
import com.omkar.dairy.data.backup.FirebaseBackupService
import com.omkar.dairy.data.entity.AuditHistoryEntity
import com.omkar.dairy.data.entity.AuthSessionEntity
import com.omkar.dairy.data.entity.RegisteredDeviceEntity
import com.omkar.dairy.data.local.OmkarDairyDatabase
import com.omkar.dairy.data.local.SessionPreferences
import com.omkar.dairy.data.owner.OwnerCloudAuthGateway
import com.omkar.dairy.data.security.SecurityCoordinator
import com.omkar.dairy.domain.model.AuditActionType
import com.omkar.dairy.domain.model.AuditHistoryRecord
import com.omkar.dairy.domain.model.AuditModule
import com.omkar.dairy.domain.model.RegisteredDeviceItem
import com.omkar.dairy.domain.model.SecurityDashboardData
import com.omkar.dairy.domain.model.SecurityError
import com.omkar.dairy.domain.model.SecurityOverviewStats
import com.omkar.dairy.domain.model.SecurityResult
import com.omkar.dairy.domain.model.SecuritySessionItem
import com.omkar.dairy.domain.model.SessionRole
import com.omkar.dairy.domain.repository.SecurityRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

private fun AuthSessionEntity.toDomain() = SecuritySessionItem(
    sessionId = sessionId,
    actorRole = SessionRole.fromName(actorRole),
    actorId = actorId,
    ownerId = ownerId,
    dairyId = dairyId,
    actorLabel = actorLabel,
    deviceId = deviceId,
    deviceName = deviceName,
    sessionVersion = sessionVersion,
    createdAtMillis = createdAtMillis,
    lastActiveAtMillis = lastActiveAtMillis,
    expiresAtMillis = expiresAtMillis,
    isCurrentDevice = isCurrentDevice,
    isRevoked = isRevoked,
    revokedAtMillis = revokedAtMillis,
    revokedReason = revokedReason,
    suspiciousFlag = suspiciousFlag,
    suspiciousReason = suspiciousReason
)

private fun RegisteredDeviceEntity.toDomain() = RegisteredDeviceItem(
    deviceId = deviceId,
    actorRole = SessionRole.fromName(actorRole),
    actorId = actorId,
    ownerId = ownerId,
    dairyId = dairyId,
    deviceName = deviceName,
    deviceModel = deviceModel,
    osVersion = osVersion,
    isTrusted = isTrusted,
    firstSeenAtMillis = firstSeenAtMillis,
    lastSeenAtMillis = lastSeenAtMillis,
    loginCount = loginCount
)

private fun AuditHistoryEntity.toSecurityDomain() = AuditHistoryRecord(
    auditId = auditId,
    auditUuid = auditUuid,
    moduleName = moduleName,
    recordId = recordId,
    recordTitle = recordTitle,
    actionType = actionType,
    actionDate = actionDate,
    actionTime = actionTime,
    performedBy = performedBy,
    previousValue = previousValue,
    newValue = newValue,
    diffSummary = diffSummary,
    reasonOrRemark = reasonOrRemark,
    customerId = customerId,
    customerCodeSnapshot = customerCodeSnapshot,
    syncStatus = syncStatus,
    createdAt = createdAt
)

@OptIn(ExperimentalCoroutinesApi::class)
class SecurityRepositoryImpl(
    private val database: OmkarDairyDatabase,
    private val sessionPreferences: SessionPreferences,
    private val backupPreferences: BackupPreferences,
    private val firebaseBackupService: FirebaseBackupService,
    private val ownerCloudAuthGateway: OwnerCloudAuthGateway? = null,
    private val pendingRevocationStore: com.omkar.dairy.data.owner.PendingSessionRevocationStore? = null
) : SecurityRepository {

    private val securityDao = database.phase15SecurityDao()
    private val auditHistoryDao = database.auditHistoryDao()
    private val adminDao = database.adminAccountDao()
    private val ownerDao = database.ownerDao()
    private val customerAuthMappingDao = database.customerAuthMappingDao()

    override fun observeSecurityDashboard(limit: Int): Flow<SecurityDashboardData> {
        return sessionPreferences.sessionStateFlow.flatMapLatest { session ->
            if (!session.isLoggedIn || (session.role != SessionRole.ADMIN && session.role != SessionRole.OWNER)) {
                return@flatMapLatest flowOf(
                    SecurityDashboardData(viewerRole = session.role)
                )
            }

            val sessionsFlow = when (session.role) {
                SessionRole.ADMIN -> securityDao.observeAllSessions(limit)
                SessionRole.OWNER -> {
                    val did = session.dairyId
                    if (did != null) {
                        securityDao.observeSessionsForDairy(did, limit)
                    } else {
                        session.ownerId?.let { securityDao.observeActiveSessionsForActor(SessionRole.OWNER.name, it) }
                            ?: flowOf(emptyList())
                    }
                }
                else -> flowOf(emptyList())
            }

            val devicesFlow = when (session.role) {
                SessionRole.ADMIN -> securityDao.observeAllDevices(limit)
                SessionRole.OWNER -> {
                    session.dairyId?.let { securityDao.observeDevicesForDairy(it, limit) }
                        ?: flowOf(emptyList())
                }
                else -> flowOf(emptyList())
            }

            combine(
                sessionsFlow,
                devicesFlow,
                securityDao.observeActiveLockouts(System.currentTimeMillis()),
                auditHistoryDao.observeAllAudits(limit * 2),
                backupPreferences.settingsFlow
            ) { sessions, devices, lockouts, allAudits, backupSettings ->
                val dayAgo = System.currentTimeMillis() - 24L * 60L * 60L * 1000L
                val scopedLockouts = if (session.role == SessionRole.ADMIN) {
                    lockouts
                } else {
                    lockouts.filter { it.dairyId == session.dairyId }
                }

                val relevantAudits = allAudits.filter { entity ->
                    entity.moduleName == AuditModule.SECURITY.name ||
                        entity.moduleName == AuditModule.SESSION.name ||
                        entity.moduleName == AuditModule.BACKUP.name
                }.let { filtered ->
                    if (session.role == SessionRole.ADMIN) {
                        filtered
                    } else {
                        val ownerLabel = session.ownerId?.let { oid -> ownerDao.getOwnerById(oid)?.ownerName }
                        filtered.filter {
                            it.performedBy == ownerLabel ||
                                it.moduleName == AuditModule.BACKUP.name ||
                                it.recordId.contains("_${session.dairyId}") ||
                                it.recordId == session.sessionId
                        }
                    }
                }.take(limit)

                val activeSessions = sessions.filter { !it.isRevoked && it.expiresAtMillis > System.currentTimeMillis() }
                val currentSession = sessions.firstOrNull { it.sessionId == session.sessionId }
                val previousLoginSession = sessions
                    .filter {
                        it.actorRole == session.role.name &&
                            it.actorId == (session.adminId ?: session.ownerId ?: session.customerId) &&
                            it.sessionId != session.sessionId
                    }
                    .maxByOrNull { it.createdAtMillis }
                    ?: currentSession

                SecurityDashboardData(
                    viewerRole = session.role,
                    scopedDairyId = if (session.role == SessionRole.OWNER) session.dairyId else null,
                    currentSessionId = session.sessionId,
                    lastLoginAtMillis = previousLoginSession?.createdAtMillis,
                    lastLoginDeviceName = previousLoginSession?.deviceName,
                    stats = SecurityOverviewStats(
                        activeSessionCount = activeSessions.size,
                        lockedAccountCount = scopedLockouts.size,
                        failedLoginsLast24Hours = relevantAudits.count {
                            it.actionType == AuditActionType.LOGIN_FAILED.name && it.createdAt >= dayAgo
                        },
                        otpRequestsLast24Hours = relevantAudits.count {
                            it.actionType == AuditActionType.OTP_REQUESTED.name && it.createdAt >= dayAgo
                        },
                        suspiciousAlertsCount = sessions.count { it.suspiciousFlag } +
                            relevantAudits.count { it.actionType == AuditActionType.SUSPICIOUS_LOGIN_DETECTED.name },
                        registeredDevicesCount = devices.size,
                        securityAuditsCount = relevantAudits.size
                    ),
                    activeSessions = activeSessions.map { it.toDomain() },
                    registeredDevices = devices.map { it.toDomain() },
                    securityEvents = relevantAudits.map { it.toSecurityDomain() },
                    backupPassphraseConfigured = backupSettings.passphraseConfigured,
                    encryptedCloudSyncSignedIn = firebaseBackupService.getCurrentUser() != null
                )
            }
        }
    }

    override fun observeMyActiveSessions(): Flow<List<SecuritySessionItem>> {
        return sessionPreferences.sessionStateFlow.flatMapLatest { session ->
            if (!session.isLoggedIn || session.role == SessionRole.NONE) {
                return@flatMapLatest flowOf(emptyList())
            }
            val actorId = when (session.role) {
                SessionRole.ADMIN -> session.adminId
                SessionRole.OWNER -> session.ownerId
                SessionRole.CUSTOMER -> session.customerId
                SessionRole.NONE -> null
            } ?: return@flatMapLatest flowOf(emptyList())

            securityDao.observeActiveSessionsForActor(session.role.name, actorId).map { list ->
                val now = System.currentTimeMillis()
                list.filter { !it.isRevoked && it.expiresAtMillis > now }.map { it.toDomain() }
            }
        }
    }

    override suspend fun revokeSession(sessionId: String): SecurityResult<Unit> = withContext(Dispatchers.IO) {
        val current = sessionPreferences.getSessionState()
        if (!current.isLoggedIn || current.role == SessionRole.NONE) {
            return@withContext SecurityResult.Failure(SecurityError.UNAUTHORIZED)
        }
        if (current.role == SessionRole.OWNER) {
            val check = SecurityCoordinator.validateCurrentOwnerSession(
                database = database,
                sessionPreferences = sessionPreferences,
                featureName = "revoke_session",
                recordAuditOnFailure = true
            )
            if (check is SecurityCoordinator.LocalSessionValidationResult.Invalid) {
                if (check.requiresReauth) {
                    sessionPreferences.clearSession(lockedByInactivity = false)
                }
                return@withContext SecurityResult.Failure(SecurityError.UNAUTHORIZED)
            }
        }
        val target = securityDao.getSessionById(sessionId)
            ?: return@withContext SecurityResult.Failure(SecurityError.SESSION_NOT_FOUND)

        val currentActorId = current.adminId ?: current.ownerId ?: current.customerId
        val isSelf = target.actorRole == current.role.name && target.actorId == currentActorId
        val isAllowedOwnerTarget = current.role == SessionRole.OWNER && target.dairyId == current.dairyId
        val isAllowed = current.role == SessionRole.ADMIN || isSelf || isAllowedOwnerTarget
        if (!isAllowed) {
            recordSecurityAudit(
                module = AuditModule.SECURITY,
                action = AuditActionType.UNAUTHORIZED_ACCESS_BLOCKED,
                recordId = sessionId,
                recordTitle = target.actorLabel,
                diffSummary = "Blocked unauthorized session revocation attempt by ${current.role}",
                performedBy = current.role.name
            )
            return@withContext SecurityResult.Failure(SecurityError.UNAUTHORIZED)
        }

        val now = System.currentTimeMillis()
        database.withTransaction {
            securityDao.revokeSessionById(sessionId, now, "Revoked by ${current.role.name}")
            AuditRecorder.recordInTransaction(
                database = database,
                module = AuditModule.SESSION,
                action = AuditActionType.SESSION_REVOKED,
                recordId = sessionId,
                recordTitle = target.actorLabel,
                diffSummary = "Session revoked for ${target.actorLabel} on ${target.deviceName}",
                performedByOverride = current.role.name,
                createdAtMillis = now
            )
        }
        if (current.role == SessionRole.OWNER && !current.tenantDairyId.isNullOrBlank() && !current.ownerFirebaseUid.isNullOrBlank()) {
            val cloudStatus = revokeCloudSessionWithQueue(
                tenantDairyId = current.tenantDairyId,
                ownerUid = current.ownerFirebaseUid,
                sessionId = sessionId,
                reason = "Revoked by ${current.role.name}",
                nowMillis = now
            )
            if (cloudStatus != null && cloudStatus.startsWith("cloud-revocation-queued")) {
                SecurityCoordinator.recordSecurityEventSafe(
                    database = database,
                    action = AuditActionType.SESSION_REVOCATION_QUEUED,
                    recordId = sessionId,
                    recordTitle = target.actorLabel,
                    diffSummary = "Cloud session revocation queued: $cloudStatus",
                    performedBy = current.role.name,
                    module = AuditModule.SESSION,
                    nowMillis = now
                )
            } else if (cloudStatus != null && cloudStatus.startsWith("cloud-revocation-failed")) {
                SecurityCoordinator.recordSecurityEventSafe(
                    database = database,
                    action = AuditActionType.SESSION_REVOCATION_RETRY_FAILED,
                    recordId = sessionId,
                    recordTitle = target.actorLabel,
                    diffSummary = "Cloud session revocation failed: $cloudStatus",
                    performedBy = current.role.name,
                    module = AuditModule.SESSION,
                    nowMillis = now
                )
            }
        }
        if (sessionId == current.sessionId) {
            sessionPreferences.clearSession(lockedByInactivity = false)
            if (current.role == SessionRole.OWNER) {
                runCatching { ownerCloudAuthGateway?.signOutOwner() }
                    .onFailure { err ->
                        android.util.Log.w("SecurityRepo", "Cloud sign-out failed: ${err.javaClass.simpleName}")
                    }
            }
        }
        SecurityResult.Success(Unit)
    }

    override suspend fun logoutCurrentSession(): SecurityResult<Unit> = withContext(Dispatchers.IO) {
        val current = sessionPreferences.getSessionState()
        val now = System.currentTimeMillis()
        // Always clear local session immediately even if cloud revocation/logout is unavailable.
        sessionPreferences.clearSession(lockedByInactivity = false)
        var cloudStatusNote = "local-only"
        if (current.isLoggedIn && current.sessionId != null) {
            if (current.role == SessionRole.OWNER && !current.tenantDairyId.isNullOrBlank() && !current.ownerFirebaseUid.isNullOrBlank()) {
                cloudStatusNote = revokeCloudSessionWithQueue(
                    tenantDairyId = current.tenantDairyId,
                    ownerUid = current.ownerFirebaseUid,
                    sessionId = current.sessionId,
                    reason = "User signed out",
                    nowMillis = now
                ) ?: "cloud-unconfigured"
                runCatching { ownerCloudAuthGateway?.signOutOwner() }
                    .onFailure { err ->
                        android.util.Log.w("SecurityRepo", "Cloud sign-out failed: ${err.javaClass.simpleName}")
                    }
            }
            database.withTransaction {
                securityDao.revokeSessionById(current.sessionId, now, "User signed out")
                AuditRecorder.recordInTransaction(
                    database = database,
                    module = AuditModule.SESSION,
                    action = AuditActionType.SESSION_LOGOUT,
                    recordId = current.sessionId,
                    recordTitle = current.role.name,
                    diffSummary = "Signed out current session ($cloudStatusNote)",
                    performedByOverride = current.role.name,
                    createdAtMillis = now
                )
            }
            if (cloudStatusNote.startsWith("cloud-revocation-queued")) {
                SecurityCoordinator.recordSecurityEventSafe(
                    database = database,
                    action = AuditActionType.SESSION_REVOCATION_QUEUED,
                    recordId = current.sessionId,
                    recordTitle = current.role.name,
                    diffSummary = "Logout cloud revocation queued: $cloudStatusNote",
                    performedBy = current.role.name,
                    module = AuditModule.SESSION,
                    nowMillis = now
                )
            } else if (cloudStatusNote.startsWith("cloud-revocation-failed")) {
                SecurityCoordinator.recordSecurityEventSafe(
                    database = database,
                    action = AuditActionType.SESSION_REVOCATION_RETRY_FAILED,
                    recordId = current.sessionId,
                    recordTitle = current.role.name,
                    diffSummary = "Logout cloud revocation failed: $cloudStatusNote",
                    performedBy = current.role.name,
                    module = AuditModule.SESSION,
                    nowMillis = now
                )
            }
        }
        SecurityResult.Success(Unit)
    }

    override suspend fun revokeAllOtherSessions(): SecurityResult<Int> = withContext(Dispatchers.IO) {
        val current = sessionPreferences.getSessionState()
        if (!current.isLoggedIn || current.role == SessionRole.NONE) {
            return@withContext SecurityResult.Failure(SecurityError.UNAUTHORIZED)
        }
        if (current.role == SessionRole.OWNER) {
            val check = SecurityCoordinator.validateCurrentOwnerSession(
                database = database,
                sessionPreferences = sessionPreferences,
                featureName = "revoke_all_other_sessions",
                recordAuditOnFailure = true
            )
            if (check is SecurityCoordinator.LocalSessionValidationResult.Invalid) {
                if (check.requiresReauth) {
                    sessionPreferences.clearSession(lockedByInactivity = false)
                }
                return@withContext SecurityResult.Failure(SecurityError.UNAUTHORIZED)
            }
        }
        val actorId = current.adminId ?: current.ownerId ?: current.customerId
            ?: return@withContext SecurityResult.Failure(SecurityError.UNAUTHORIZED)
        val keepSid = current.sessionId ?: ""
        val now = System.currentTimeMillis()

        val revokedSessionIds = database.withTransaction {
            val existing = securityDao.getActiveSessionsForActor(current.role.name, actorId)
            val others = existing.filter { it.sessionId != keepSid && !it.isRevoked }
            securityDao.revokeOtherSessionsForActor(
                actorRole = current.role.name,
                actorId = actorId,
                keepSessionId = keepSid,
                nowMillis = now,
                reason = "All other sessions revoked"
            )
            // Also bump sessionVersion on the actor entity while updating current sessionVersion so stale tokens fail immediately
            val nextVersion = current.sessionVersion + 1L
            when (current.role) {
                SessionRole.ADMIN -> adminDao.getAdmin()?.let {
                    adminDao.updateAdmin(it.copy(sessionVersion = nextVersion, updatedAt = now))
                }
                SessionRole.OWNER -> ownerDao.getOwnerById(actorId)?.let {
                    ownerDao.updateOwner(it.copy(sessionVersion = nextVersion, updatedAt = now))
                }
                SessionRole.CUSTOMER -> customerAuthMappingDao.getByCustomerId(actorId)?.let {
                    customerAuthMappingDao.upsertMapping(it.copy(sessionVersion = nextVersion, updatedAt = now))
                }
                SessionRole.NONE -> Unit
            }
            if (keepSid.isNotBlank()) {
                securityDao.getSessionById(keepSid)?.let { cur ->
                    securityDao.upsertSession(cur.copy(sessionVersion = nextVersion, lastActiveAtMillis = now))
                }
            }
            sessionPreferences.updateSessionVersion(nextVersion)

            AuditRecorder.recordInTransaction(
                database = database,
                module = AuditModule.SESSION,
                action = AuditActionType.ALL_OTHER_SESSIONS_REVOKED,
                recordId = keepSid.ifBlank { actorId.toString() },
                recordTitle = current.role.name,
                diffSummary = "Revoked ${others.size} other active session(s) and rotated session version",
                performedByOverride = current.role.name,
                createdAtMillis = now
            )
            others.map { it.sessionId }
        }

        if (current.role == SessionRole.OWNER && !current.tenantDairyId.isNullOrBlank() && !current.ownerFirebaseUid.isNullOrBlank()) {
            revokedSessionIds.forEach { sid ->
                val status = revokeCloudSessionWithQueue(
                    tenantDairyId = current.tenantDairyId,
                    ownerUid = current.ownerFirebaseUid,
                    sessionId = sid,
                    reason = "All other sessions revoked",
                    nowMillis = now
                )
                if (status != null && status.startsWith("cloud-revocation-queued")) {
                    SecurityCoordinator.recordSecurityEventSafe(
                        database = database,
                        action = AuditActionType.SESSION_REVOCATION_QUEUED,
                        recordId = sid,
                        recordTitle = current.role.name,
                        diffSummary = "Cloud session revocation queued: $status",
                        performedBy = current.role.name,
                        module = AuditModule.SESSION,
                        nowMillis = now
                    )
                } else if (status != null && status.startsWith("cloud-revocation-failed")) {
                    SecurityCoordinator.recordSecurityEventSafe(
                        database = database,
                        action = AuditActionType.SESSION_REVOCATION_RETRY_FAILED,
                        recordId = sid,
                        recordTitle = current.role.name,
                        diffSummary = "Cloud session revocation failed: $status",
                        performedBy = current.role.name,
                        module = AuditModule.SESSION,
                        nowMillis = now
                    )
                }
            }
        }

        SecurityResult.Success(revokedSessionIds.size)
    }

    private suspend fun revokeCloudSessionWithQueue(
        tenantDairyId: String,
        ownerUid: String,
        sessionId: String,
        reason: String,
        nowMillis: Long
    ): String? {
        val gateway = ownerCloudAuthGateway ?: return null
        if (!gateway.isConfigured()) return null
        return when (
            val outcome = gateway.revokeDeviceSessionClassified(
                tenantDairyId = tenantDairyId,
                ownerUid = ownerUid,
                sessionId = sessionId,
                reason = reason
            )
        ) {
            com.omkar.dairy.data.owner.CloudRevocationOutcome.Revoked -> "cloud-revoked"
            com.omkar.dairy.data.owner.CloudRevocationOutcome.AlreadyRevoked -> "cloud-already-revoked"
            is com.omkar.dairy.data.owner.CloudRevocationOutcome.Failed -> {
                if (outcome.retryable) {
                    pendingRevocationStore?.enqueue(
                        tenantDairyId = tenantDairyId,
                        ownerUid = ownerUid,
                        sessionId = sessionId,
                        reason = reason,
                        diagnosticCode = outcome.diagnosticCode,
                        nowMillis = nowMillis
                    )
                    android.util.Log.w("SecurityRepo", "Cloud session revocation queued for retry: code=${outcome.diagnosticCode}")
                    "cloud-revocation-queued(${outcome.diagnosticCode})"
                } else {
                    android.util.Log.w("SecurityRepo", "Cloud session revocation non-retryable failure: category=${outcome.category} code=${outcome.diagnosticCode}")
                    "cloud-revocation-failed(${outcome.diagnosticCode})"
                }
            }
        }
    }

    override suspend fun toggleDeviceTrust(deviceId: String, trusted: Boolean): SecurityResult<Unit> =
        withContext(Dispatchers.IO) {
            val current = sessionPreferences.getSessionState()
            if (!current.isLoggedIn || (current.role != SessionRole.ADMIN && current.role != SessionRole.OWNER)) {
                return@withContext SecurityResult.Failure(SecurityError.UNAUTHORIZED)
            }
            if (current.role == SessionRole.OWNER) {
                val check = SecurityCoordinator.validateCurrentOwnerSession(
                    database = database,
                    sessionPreferences = sessionPreferences,
                    featureName = "toggle_device_trust",
                    recordAuditOnFailure = true
                )
                if (check is SecurityCoordinator.LocalSessionValidationResult.Invalid) {
                    if (check.requiresReauth) {
                        sessionPreferences.clearSession(lockedByInactivity = false)
                    }
                    return@withContext SecurityResult.Failure(SecurityError.UNAUTHORIZED)
                }
            }
            val device = securityDao.getDeviceById(deviceId)
                ?: return@withContext SecurityResult.Failure(SecurityError.SESSION_NOT_FOUND)
            if (current.role == SessionRole.OWNER && device.dairyId != current.dairyId) {
                return@withContext SecurityResult.Failure(SecurityError.UNAUTHORIZED)
            }
            val now = System.currentTimeMillis()
            database.withTransaction {
                securityDao.upsertDevice(device.copy(isTrusted = trusted, lastSeenAtMillis = now))
                AuditRecorder.recordInTransaction(
                    database = database,
                    module = AuditModule.SECURITY,
                    action = AuditActionType.IMPORTANT_SETTINGS_UPDATED,
                    recordId = deviceId,
                    recordTitle = device.deviceName,
                    diffSummary = "Device ${device.deviceName} trust set to $trusted",
                    performedByOverride = current.role.name,
                    createdAtMillis = now
                )
            }
            if (current.role == SessionRole.OWNER && !current.tenantDairyId.isNullOrBlank()) {
                ownerCloudAuthGateway?.updateDeviceTrust(current.tenantDairyId, deviceId, trusted)
                    ?.onFailure { err ->
                        android.util.Log.w("SecurityRepo", "Cloud device trust update failed: ${err.javaClass.simpleName}")
                    }
            }
            SecurityResult.Success(Unit)
        }

    override suspend fun recordSecurityAudit(
        module: AuditModule,
        action: AuditActionType,
        recordId: String,
        recordTitle: String?,
        diffSummary: String,
        performedBy: String,
        reasonOrRemark: String?
    ) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        database.withTransaction {
            AuditRecorder.recordInTransaction(
                database = database,
                module = module,
                action = action,
                recordId = recordId,
                recordTitle = recordTitle,
                diffSummary = diffSummary,
                reasonOrRemark = reasonOrRemark,
                performedByOverride = performedBy,
                createdAtMillis = now
            )
        }
        Unit
    }

    override suspend fun assertRoleAuthorized(
        allowedRoles: Set<SessionRole>,
        featureName: String
    ): Boolean = withContext(Dispatchers.IO) {
        val current = sessionPreferences.getSessionState()
        val ok = current.isLoggedIn && current.role in allowedRoles
        if (!ok) {
            recordSecurityAudit(
                module = AuditModule.SECURITY,
                action = AuditActionType.UNAUTHORIZED_ACCESS_BLOCKED,
                recordId = featureName,
                recordTitle = featureName,
                diffSummary = "Blocked access to $featureName for role=${current.role}",
                performedBy = current.role.name
            )
        }
        ok
    }
}

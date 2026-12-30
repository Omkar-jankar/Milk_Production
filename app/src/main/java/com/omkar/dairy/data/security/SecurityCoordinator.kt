package com.omkar.dairy.data.security

import android.os.Build
import androidx.room.withTransaction
import com.omkar.dairy.data.audit.AuditRecorder
import com.omkar.dairy.data.entity.AuthSessionEntity
import com.omkar.dairy.data.entity.OwnerEntity
import com.omkar.dairy.data.entity.RateLimitBucketEntity
import com.omkar.dairy.data.entity.RegisteredDeviceEntity
import com.omkar.dairy.data.local.OmkarDairyDatabase
import com.omkar.dairy.data.local.SessionPreferences
import com.omkar.dairy.data.local.SessionState
import com.omkar.dairy.domain.model.AccountStatus
import com.omkar.dairy.domain.model.AuditActionType
import com.omkar.dairy.domain.model.AuditModule
import com.omkar.dairy.domain.model.SessionRole
import com.omkar.dairy.domain.usecase.SecurityInputValidator
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Phase 15 centralized authentication security, rate-limit, session tracking,
 * registered-device, and suspicious-login helper.
 */
object SecurityCoordinator {

    const val MAX_FAILED_LOGIN_ATTEMPTS = 5
    const val BASE_LOCKOUT_MILLIS = 15 * 60_000L // 15 minutes
    const val MAX_LOCKOUT_ESCALATION_LEVEL = 3 // 15m -> 30m -> 60m
    const val OTP_RATE_LIMIT_WINDOW_MILLIS = 15 * 60_000L // 15 minutes
    const val SESSION_LIFETIME_MILLIS = 7L * 24L * 60L * 60L * 1000L // 7 days max session lifetime
    const val SESSION_EXPIRY_CLOCK_SKEW_TOLERANCE_MILLIS = 5L * 60L * 1000L // 5 min clock-skew tolerance
    private const val AUDIT_DEDUP_WINDOW_MILLIS = 15_000L
    private const val MAX_AUDIT_DEDUP_KEYS = 128

    private val recentSecurityAuditTimestamps = ConcurrentHashMap<String, Long>()

    sealed interface LocalSessionValidationResult {
        data class Valid(
            val session: SessionState,
            val owner: OwnerEntity,
            val trackedSession: AuthSessionEntity?,
            val resolvedDairyId: Long
        ) : LocalSessionValidationResult

        data class Invalid(
            val reasonCode: String,
            val summary: String,
            val auditAction: AuditActionType,
            val requiresReauth: Boolean
        ) : LocalSessionValidationResult
    }

    sealed interface WriteAuthResult {
        data class AuthorizedOwner(
            val session: SessionState,
            val owner: OwnerEntity,
            val resolvedDairyId: Long,
            val actorName: String
        ) : WriteAuthResult

        data class AuthorizedAdmin(
            val session: SessionState,
            val adminId: Long,
            val actorName: String
        ) : WriteAuthResult

        data class Denied(
            val reasonCode: String,
            val summary: String,
            val isSessionExpired: Boolean,
            val auditAction: AuditActionType
        ) : WriteAuthResult
    }

    data class FailureRateOutcome(
        val shouldLock: Boolean,
        val attemptCount: Int,
        val lockedUntilMillis: Long?,
        val escalationLevel: Int
    )

    fun clearAuditDedupCacheForTesting() {
        recentSecurityAuditTimestamps.clear()
    }

    /**
     * Records a non-PII security/session audit event while preventing duplicate event spam
     * for the same (action, recordId) inside a short sliding window.
     */
    suspend fun recordSecurityEventSafe(
        database: OmkarDairyDatabase,
        action: AuditActionType,
        recordId: String,
        recordTitle: String?,
        diffSummary: String,
        performedBy: String = SessionRole.OWNER.name,
        module: AuditModule = AuditModule.SESSION,
        nowMillis: Long = System.currentTimeMillis(),
        bypassDedup: Boolean = false
    ) {
        val safeRecordId = SecurityInputValidator.scrubSensitiveError(recordId).take(96).ifBlank { "SESSION" }
        val safeTitle = recordTitle?.let { SecurityInputValidator.scrubSensitiveError(it).take(64) }?.ifBlank { null }
        val safeSummary = SecurityInputValidator.scrubSensitiveError(diffSummary).take(220).ifBlank { action.name }
        val safeActor = SecurityInputValidator.scrubSensitiveError(performedBy).take(40).ifBlank { SessionRole.OWNER.name }

        if (!bypassDedup) {
            val dedupKey = "${action.name}|$safeRecordId"
            val prev = recentSecurityAuditTimestamps[dedupKey]
            if (prev != null && nowMillis >= prev && (nowMillis - prev) < AUDIT_DEDUP_WINDOW_MILLIS) {
                return
            }
            if (recentSecurityAuditTimestamps.size >= MAX_AUDIT_DEDUP_KEYS) {
                recentSecurityAuditTimestamps.entries.removeIf { (nowMillis - it.value) >= AUDIT_DEDUP_WINDOW_MILLIS }
                if (recentSecurityAuditTimestamps.size >= MAX_AUDIT_DEDUP_KEYS) {
                    recentSecurityAuditTimestamps.clear()
                }
            }
            recentSecurityAuditTimestamps[dedupKey] = nowMillis
        }

        runCatching {
            database.withTransaction {
                AuditRecorder.recordInTransaction(
                    database = database,
                    module = module,
                    action = action,
                    recordId = safeRecordId,
                    recordTitle = safeTitle,
                    diffSummary = safeSummary,
                    performedByOverride = safeActor,
                    createdAtMillis = nowMillis
                )
            }
        }
    }

    /**
     * Centralized local Owner session validator (Layer A - client-side enforcement).
     * Verifies session authentication state, Owner ACTIVE status, sessionVersion match,
     * tenantDairyId and ownerFirebaseUid match, tracked AuthSessionEntity ownership/revocation/
     * deviceId/expiry (with clock-skew tolerance), and registered device ownership.
     *
     * Note: Under Firebase Spark with shared Owner Auth UIDs across devices, this provides
     * immediate offline/local enforcement and defense-in-depth, NOT cryptographic server-side
     * per-device isolation.
     */
    suspend fun validateCurrentOwnerSession(
        database: OmkarDairyDatabase,
        sessionPreferences: SessionPreferences,
        featureName: String,
        recordAuditOnFailure: Boolean = false,
        nowMillis: Long = System.currentTimeMillis()
    ): LocalSessionValidationResult {
        val session = sessionPreferences.getSessionState()
        val result = validateOwnerSessionState(
            database = database,
            session = session,
            featureName = featureName,
            nowMillis = nowMillis
        )
        if (recordAuditOnFailure && result is LocalSessionValidationResult.Invalid) {
            recordSecurityEventSafe(
                database = database,
                action = result.auditAction,
                recordId = "${featureName}_${session.sessionId ?: result.reasonCode}",
                recordTitle = featureName,
                diffSummary = "${result.reasonCode}: ${result.summary}",
                performedBy = if (session.role != SessionRole.NONE) session.role.name else "UNAUTHENTICATED",
                module = AuditModule.SECURITY,
                nowMillis = nowMillis
            )
        }
        return result
    }

    suspend fun validateOwnerSessionState(
        database: OmkarDairyDatabase,
        session: SessionState,
        featureName: String,
        nowMillis: Long = System.currentTimeMillis()
    ): LocalSessionValidationResult {
        if (!session.isLoggedIn || session.role != SessionRole.OWNER || session.ownerId == null) {
            return LocalSessionValidationResult.Invalid(
                reasonCode = "SESSION_NOT_AUTHENTICATED",
                summary = "Active Owner session required for $featureName",
                auditAction = AuditActionType.SESSION_VALIDATION_FAILED,
                requiresReauth = true
            )
        }

        val owner = database.ownerDao().getOwnerById(session.ownerId)
            ?: return LocalSessionValidationResult.Invalid(
                reasonCode = "OWNER_MISSING",
                summary = "Local Owner profile not found for $featureName",
                auditAction = AuditActionType.STALE_SESSION_BLOCKED,
                requiresReauth = true
            )

        if (owner.accountStatus != AccountStatus.ACTIVE.name) {
            return LocalSessionValidationResult.Invalid(
                reasonCode = "OWNER_STATUS_${owner.accountStatus}",
                summary = "Owner account is not ACTIVE for $featureName",
                auditAction = AuditActionType.OWNER_SESSION_REAUTH_REQUIRED,
                requiresReauth = true
            )
        }

        if (session.sessionVersion <= 0L || owner.sessionVersion != session.sessionVersion) {
            return LocalSessionValidationResult.Invalid(
                reasonCode = "SESSION_VERSION_MISMATCH",
                summary = "Local session version is stale for $featureName",
                auditAction = AuditActionType.STALE_SESSION_BLOCKED,
                requiresReauth = true
            )
        }

        val ownerTenant = owner.tenantDairyId.trim()
        val sessionTenant = session.tenantDairyId?.trim().orEmpty()
        if (ownerTenant.isNotBlank() && sessionTenant.isNotBlank() && ownerTenant != sessionTenant) {
            return LocalSessionValidationResult.Invalid(
                reasonCode = "TENANT_DAIRY_MISMATCH",
                summary = "Session tenant does not match Owner tenant for $featureName",
                auditAction = AuditActionType.STALE_SESSION_BLOCKED,
                requiresReauth = true
            )
        }

        val ownerUid = owner.firebaseUid?.trim().orEmpty()
        val sessionUid = session.ownerFirebaseUid?.trim().orEmpty()
        if (ownerUid.isNotBlank() && sessionUid.isNotBlank() && ownerUid != sessionUid) {
            return LocalSessionValidationResult.Invalid(
                reasonCode = "OWNER_UID_MISMATCH",
                summary = "Session UID does not match Owner UID for $featureName",
                auditAction = AuditActionType.STALE_SESSION_BLOCKED,
                requiresReauth = true
            )
        }

        val resolvedDairyId = session.dairyId
            ?: database.dairyProfileDao().getDairyProfileByOwnerId(owner.ownerId)?.dairyId
            ?: owner.ownerId

        val securityDao = database.phase15SecurityDao()
        val trackedSession = session.sessionId?.takeIf { it.isNotBlank() }?.let { securityDao.getSessionById(it) }
        if (trackedSession != null) {
            if (trackedSession.isRevoked) {
                return LocalSessionValidationResult.Invalid(
                    reasonCode = "SESSION_REVOKED",
                    summary = "Local device session was revoked before $featureName",
                    auditAction = AuditActionType.STALE_SESSION_BLOCKED,
                    requiresReauth = true
                )
            }
            if (trackedSession.actorRole != SessionRole.OWNER.name || trackedSession.ownerId != session.ownerId) {
                return LocalSessionValidationResult.Invalid(
                    reasonCode = "SESSION_OWNER_MISMATCH",
                    summary = "Tracked session does not belong to current Owner for $featureName",
                    auditAction = AuditActionType.STALE_SESSION_BLOCKED,
                    requiresReauth = true
                )
            }
            if (trackedSession.dairyId != null && trackedSession.dairyId != resolvedDairyId) {
                return LocalSessionValidationResult.Invalid(
                    reasonCode = "SESSION_DAIRY_MISMATCH",
                    summary = "Tracked session dairy does not match current dairy for $featureName",
                    auditAction = AuditActionType.STALE_SESSION_BLOCKED,
                    requiresReauth = true
                )
            }
            val currentDeviceId = session.deviceId?.trim().orEmpty()
            val trackedDeviceId = trackedSession.deviceId.trim()
            if (currentDeviceId.isNotBlank() && trackedDeviceId.isNotBlank() && currentDeviceId != trackedDeviceId) {
                return LocalSessionValidationResult.Invalid(
                    reasonCode = "SESSION_DEVICE_MISMATCH",
                    summary = "Tracked session belongs to a different device for $featureName",
                    auditAction = AuditActionType.STALE_SESSION_BLOCKED,
                    requiresReauth = true
                )
            }
            if (trackedSession.sessionVersion != session.sessionVersion) {
                return LocalSessionValidationResult.Invalid(
                    reasonCode = "TRACKED_VERSION_MISMATCH",
                    summary = "Tracked session version is stale for $featureName",
                    auditAction = AuditActionType.STALE_SESSION_BLOCKED,
                    requiresReauth = true
                )
            }
            if (nowMillis > trackedSession.expiresAtMillis) {
                return LocalSessionValidationResult.Invalid(
                    reasonCode = "SESSION_EXPIRED",
                    summary = "Local device session expired before $featureName",
                    auditAction = AuditActionType.OWNER_SESSION_REAUTH_REQUIRED,
                    requiresReauth = true
                )
            }
            if (trackedSession.createdAtMillis - nowMillis > SESSION_EXPIRY_CLOCK_SKEW_TOLERANCE_MILLIS) {
                return LocalSessionValidationResult.Invalid(
                    reasonCode = "SESSION_CLOCK_SKEW_FUTURE",
                    summary = "Tracked session timestamp is excessively ahead of device clock for $featureName",
                    auditAction = AuditActionType.SESSION_VALIDATION_FAILED,
                    requiresReauth = true
                )
            }
        }

        val currentDeviceId = session.deviceId?.trim().orEmpty()
        if (currentDeviceId.isNotBlank()) {
            val registeredDevice = securityDao.getDeviceById(currentDeviceId)
            if (registeredDevice != null && registeredDevice.actorRole == SessionRole.CUSTOMER.name) {
                return LocalSessionValidationResult.Invalid(
                    reasonCode = "DEVICE_ROLE_MISMATCH",
                    summary = "Registered device role mismatch for $featureName",
                    auditAction = AuditActionType.SESSION_VALIDATION_FAILED,
                    requiresReauth = true
                )
            }
        }

        return LocalSessionValidationResult.Valid(
            session = session,
            owner = owner,
            trackedSession = trackedSession,
            resolvedDairyId = resolvedDairyId
        )
    }

    /**
     * Centralized write-session validator for Owner and Global Admin financial/rate operations.
     * Supports legitimate Global Admin sessions while enforcing full Owner status, tenant/dairy,
     * device, version, revocation, and expiry checks. Rejects Customer/unauthenticated sessions.
     */
    suspend fun validateOwnerOrAdminWriteSession(
        database: OmkarDairyDatabase,
        sessionPreferences: SessionPreferences,
        featureName: String,
        recordAuditOnFailure: Boolean = true,
        nowMillis: Long = System.currentTimeMillis()
    ): WriteAuthResult {
        val session = sessionPreferences.getSessionState()
        val result: WriteAuthResult = when {
            !session.isLoggedIn || session.role == SessionRole.NONE -> {
                WriteAuthResult.Denied(
                    reasonCode = "SESSION_NOT_AUTHENTICATED",
                    summary = "Authenticated Admin or Owner session required for $featureName",
                    isSessionExpired = true,
                    auditAction = AuditActionType.SESSION_VALIDATION_FAILED
                )
            }

            session.role == SessionRole.ADMIN -> {
                val adminId = session.adminId
                val admin = if (adminId != null) database.adminAccountDao().getAdmin() else null
                if (admin == null || admin.adminId != adminId) {
                    WriteAuthResult.Denied(
                        reasonCode = "ADMIN_MISSING",
                        summary = "Local Admin account not found for $featureName",
                        isSessionExpired = true,
                        auditAction = AuditActionType.STALE_SESSION_BLOCKED
                    )
                } else if (session.sessionVersion <= 0L || admin.sessionVersion != session.sessionVersion) {
                    WriteAuthResult.Denied(
                        reasonCode = "ADMIN_SESSION_VERSION_MISMATCH",
                        summary = "Local Admin session version is stale for $featureName",
                        isSessionExpired = true,
                        auditAction = AuditActionType.STALE_SESSION_BLOCKED
                    )
                } else {
                    val tracked = session.sessionId?.takeIf { it.isNotBlank() }
                        ?.let { database.phase15SecurityDao().getSessionById(it) }
                    when {
                        tracked != null && tracked.isRevoked -> WriteAuthResult.Denied(
                            reasonCode = "SESSION_REVOKED",
                            summary = "Admin session was revoked before $featureName",
                            isSessionExpired = true,
                            auditAction = AuditActionType.STALE_SESSION_BLOCKED
                        )
                        tracked != null && (tracked.actorRole != SessionRole.ADMIN.name || tracked.actorId != admin.adminId) -> WriteAuthResult.Denied(
                            reasonCode = "SESSION_OWNER_MISMATCH",
                            summary = "Tracked session does not belong to current Admin for $featureName",
                            isSessionExpired = true,
                            auditAction = AuditActionType.STALE_SESSION_BLOCKED
                        )
                        tracked != null && tracked.sessionVersion != admin.sessionVersion -> WriteAuthResult.Denied(
                            reasonCode = "TRACKED_VERSION_MISMATCH",
                            summary = "Tracked Admin session version is stale for $featureName",
                            isSessionExpired = true,
                            auditAction = AuditActionType.STALE_SESSION_BLOCKED
                        )
                        tracked != null && nowMillis > tracked.expiresAtMillis -> WriteAuthResult.Denied(
                            reasonCode = "SESSION_EXPIRED",
                            summary = "Admin session expired before $featureName",
                            isSessionExpired = true,
                            auditAction = AuditActionType.STALE_SESSION_BLOCKED
                        )
                        tracked != null && (tracked.createdAtMillis - nowMillis > SESSION_EXPIRY_CLOCK_SKEW_TOLERANCE_MILLIS) -> WriteAuthResult.Denied(
                            reasonCode = "SESSION_CLOCK_SKEW_FUTURE",
                            summary = "Tracked Admin session clock skew exceeded for $featureName",
                            isSessionExpired = true,
                            auditAction = AuditActionType.SESSION_VALIDATION_FAILED
                        )
                        else -> WriteAuthResult.AuthorizedAdmin(
                            session = session,
                            adminId = admin.adminId,
                            actorName = admin.adminName.ifBlank { "Global Admin" }
                        )
                    }
                }
            }

            session.role == SessionRole.OWNER -> {
                when (val ownerCheck = validateOwnerSessionState(database, session, featureName, nowMillis)) {
                    is LocalSessionValidationResult.Valid -> WriteAuthResult.AuthorizedOwner(
                        session = ownerCheck.session,
                        owner = ownerCheck.owner,
                        resolvedDairyId = ownerCheck.resolvedDairyId,
                        actorName = ownerCheck.owner.ownerName.ifBlank { "Dairy Owner" }
                    )
                    is LocalSessionValidationResult.Invalid -> {
                        val expiredReasons = setOf(
                            "SESSION_NOT_AUTHENTICATED",
                            "SESSION_EXPIRED",
                            "SESSION_REVOKED",
                            "SESSION_VERSION_MISMATCH",
                            "TRACKED_VERSION_MISMATCH",
                            "SESSION_CLOCK_SKEW_FUTURE"
                        )
                        WriteAuthResult.Denied(
                            reasonCode = ownerCheck.reasonCode,
                            summary = ownerCheck.summary,
                            isSessionExpired = ownerCheck.reasonCode in expiredReasons,
                            auditAction = ownerCheck.auditAction
                        )
                    }
                }
            }

            else -> {
                WriteAuthResult.Denied(
                    reasonCode = "ROLE_NOT_AUTHORIZED_${session.role.name}",
                    summary = "Role ${session.role.name} is not permitted for $featureName",
                    isSessionExpired = false,
                    auditAction = AuditActionType.UNAUTHORIZED_ACCESS_BLOCKED
                )
            }
        }

        if (recordAuditOnFailure && result is WriteAuthResult.Denied) {
            recordSecurityEventSafe(
                database = database,
                action = result.auditAction,
                recordId = "${featureName}_${session.sessionId ?: result.reasonCode}",
                recordTitle = featureName,
                diffSummary = "${result.reasonCode}: ${result.summary}",
                performedBy = if (session.role != SessionRole.NONE) session.role.name else "UNAUTHENTICATED",
                module = AuditModule.SECURITY,
                nowMillis = nowMillis
            )
        }
        return result
    }

    fun sha256Identifier(raw: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(raw.trim().lowercase().toByteArray(StandardCharsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(32)
    }

    fun sanitizeDeviceModel(raw: String?): String {
        val cleaned = raw
            ?.replace(Regex("[\\p{Cntrl}]"), " ")
            ?.replace(Regex("[^a-zA-Z0-9 ._+\\-/():]"), "")
            ?.replace(Regex("\\s+"), " ")
            ?.trim()
            .orEmpty()
        return cleaned.ifBlank { "Android" }.take(80).trim().ifBlank { "Android" }
    }

    fun sanitizeDeviceName(raw: String?): String {
        val cleaned = raw
            ?.replace(Regex("[\\p{Cntrl}]"), " ")
            ?.replace(Regex("[^a-zA-Z0-9 ._+\\-/():]"), "")
            ?.replace(Regex("\\s+"), " ")
            ?.trim()
            .orEmpty()
        return cleaned.ifBlank { "Android Device" }.take(80).trim().ifBlank { "Android Device" }
    }

    fun sanitizeOsVersion(raw: String?): String {
        val cleaned = raw
            ?.replace(Regex("[\\p{Cntrl}]"), " ")
            ?.replace(Regex("\\s+"), " ")
            ?.trim()
            .orEmpty()
        return cleaned.ifBlank { "Android" }.take(40).trim().ifBlank { "Android" }
    }

    fun currentDeviceDisplayName(): String {
        val manu = Build.MANUFACTURER?.trim().orEmpty()
        val model = Build.MODEL?.trim().orEmpty()
        val combined = listOf(manu, model).filter { it.isNotBlank() }.distinct().joinToString(" ")
        return sanitizeDeviceName(combined)
    }

    fun currentOsVersionLabel(): String {
        val rel = Build.VERSION.RELEASE?.trim().orEmpty()
        return sanitizeOsVersion(if (rel.isNotBlank()) "Android $rel" else "Android SDK ${Build.VERSION.SDK_INT}")
    }

    suspend fun recordFailedLoginAttempt(
        database: OmkarDairyDatabase,
        role: SessionRole,
        identifier: String,
        dairyId: Long?,
        actorLabel: String,
        nowMillis: Long = System.currentTimeMillis()
    ): FailureRateOutcome {
        val dao = database.phase15SecurityDao()
        val idHash = sha256Identifier("${role.name}:$identifier")
        val bucketKey = "LOGIN_${role.name}:$idHash"
        val existing = dao.getRateLimitBucket(bucketKey)

        if (existing?.lockedUntilMillis != null && existing.lockedUntilMillis > nowMillis) {
            return FailureRateOutcome(
                shouldLock = true,
                attemptCount = existing.attemptCount,
                lockedUntilMillis = existing.lockedUntilMillis,
                escalationLevel = existing.lockoutEscalationLevel
            )
        }

        val windowExpired = existing == null || (nowMillis - existing.windowStartMillis > BASE_LOCKOUT_MILLIS)
        val previousAttempts = if (windowExpired && existing?.lockedUntilMillis == null) 0 else (existing?.attemptCount ?: 0)
        val nextAttempts = previousAttempts + 1
        val shouldLock = nextAttempts >= MAX_FAILED_LOGIN_ATTEMPTS
        val nextEscalation = if (shouldLock) {
            ((existing?.lockoutEscalationLevel ?: 0) + 1).coerceAtMost(MAX_LOCKOUT_ESCALATION_LEVEL)
        } else {
            existing?.lockoutEscalationLevel ?: 0
        }
        val lockoutMs = if (shouldLock) {
            val multiplier = 1L shl (nextEscalation - 1).coerceAtLeast(0)
            BASE_LOCKOUT_MILLIS * multiplier
        } else {
            null
        }
        val lockedUntil = lockoutMs?.let { nowMillis + it }

        dao.upsertRateLimitBucket(
            RateLimitBucketEntity(
                bucketKey = bucketKey,
                scopeType = "LOGIN",
                actorRole = role.name,
                identifierHash = idHash,
                dairyId = dairyId,
                attemptCount = if (shouldLock) 0 else nextAttempts,
                windowStartMillis = if (windowExpired) nowMillis else (existing?.windowStartMillis ?: nowMillis),
                lockedUntilMillis = lockedUntil,
                lockoutEscalationLevel = nextEscalation,
                updatedAtMillis = nowMillis
            )
        )

        AuditRecorder.recordInTransaction(
            database = database,
            module = AuditModule.SECURITY,
            action = if (shouldLock) AuditActionType.ACCOUNT_LOCKED else AuditActionType.LOGIN_FAILED,
            recordId = "${role.name}_$idHash",
            recordTitle = actorLabel,
            diffSummary = if (shouldLock) {
                "Account temporarily locked for ${(lockoutMs ?: BASE_LOCKOUT_MILLIS) / 60_000L}m (level $nextEscalation) after failed login attempts"
            } else {
                "Failed ${role.name} login attempt ($nextAttempts/$MAX_FAILED_LOGIN_ATTEMPTS)"
            },
            performedByOverride = actorLabel,
            createdAtMillis = nowMillis
        )

        return FailureRateOutcome(
            shouldLock = shouldLock,
            attemptCount = nextAttempts,
            lockedUntilMillis = lockedUntil,
            escalationLevel = nextEscalation
        )
    }

    suspend fun clearLoginRateLimit(
        database: OmkarDairyDatabase,
        role: SessionRole,
        identifier: String
    ) {
        val idHash = sha256Identifier("${role.name}:$identifier")
        database.phase15SecurityDao().deleteRateLimitBucket("LOGIN_${role.name}:$idHash")
    }

    suspend fun isLoginCurrentlyLocked(
        database: OmkarDairyDatabase,
        role: SessionRole,
        identifier: String,
        nowMillis: Long = System.currentTimeMillis()
    ): Long? {
        val idHash = sha256Identifier("${role.name}:$identifier")
        val bucket = database.phase15SecurityDao().getRateLimitBucket("LOGIN_${role.name}:$idHash")
        return bucket?.lockedUntilMillis?.takeIf { it > nowMillis }
    }

    /**
     * Enforces OTP request throttling within a 15-minute window.
     * Returns true if allowed, false if rate-limit exceeded.
     */
    suspend fun consumeOtpRateLimitQuota(
        database: OmkarDairyDatabase,
        role: SessionRole,
        identifier: String,
        dairyId: Long?,
        maxRequestsInWindow: Int,
        nowMillis: Long = System.currentTimeMillis(),
        resetWindow: Boolean = false
    ): Boolean {
        val dao = database.phase15SecurityDao()
        val idHash = sha256Identifier("${role.name}:$identifier")
        val bucketKey = "OTP_${role.name}:$idHash"
        val existing = dao.getRateLimitBucket(bucketKey)
        val expired = resetWindow || existing == null || (nowMillis - existing.windowStartMillis > OTP_RATE_LIMIT_WINDOW_MILLIS)

        val currentCount = if (expired) 0 else existing!!.attemptCount
        if (currentCount >= maxRequestsInWindow) {
            return false
        }

        dao.upsertRateLimitBucket(
            RateLimitBucketEntity(
                bucketKey = bucketKey,
                scopeType = "OTP_REQUEST",
                actorRole = role.name,
                identifierHash = idHash,
                dairyId = dairyId,
                attemptCount = currentCount + 1,
                windowStartMillis = if (expired) nowMillis else existing!!.windowStartMillis,
                lockedUntilMillis = null,
                lockoutEscalationLevel = 0,
                updatedAtMillis = nowMillis
            )
        )
        return true
    }

    suspend fun registerLoginSession(
        database: OmkarDairyDatabase,
        sessionPreferences: SessionPreferences,
        role: SessionRole,
        actorId: Long,
        ownerId: Long?,
        dairyId: Long?,
        actorLabel: String,
        sessionVersion: Long,
        hadPriorFailures: Boolean = false,
        nowMillis: Long = System.currentTimeMillis(),
        deviceIdOverride: String? = null,
        deviceNameOverride: String? = null
    ): AuthSessionEntity {
        val dao = database.phase15SecurityDao()
        dao.expireOldSessions(nowMillis)

        val deviceId = deviceIdOverride?.takeIf { it.isNotBlank() }
            ?: sessionPreferences.getOrCreateInstallationDeviceId()
        val deviceName = deviceNameOverride?.takeIf { it.isNotBlank() }
            ?: currentDeviceDisplayName()
        val existingDevices = dao.getDevicesForActor(role.name, actorId)
        val knownDevice = existingDevices.firstOrNull { it.deviceId == deviceId }
        val isNewUnseenDevice = existingDevices.isNotEmpty() && knownDevice == null
        val otherActiveDevices = dao.getActiveSessionsForActor(role.name, actorId)
            .any { it.deviceId != deviceId }

        val suspiciousReasons = mutableListOf<String>()
        if (isNewUnseenDevice) suspiciousReasons.add("New unrecognized device")
        if (otherActiveDevices && isNewUnseenDevice) suspiciousReasons.add("Concurrent multi-device login")
        if (hadPriorFailures) suspiciousReasons.add("Succeeded after prior failed attempts")
        val isSuspicious = suspiciousReasons.isNotEmpty()
        val suspiciousReason = suspiciousReasons.joinToString("; ").ifBlank { null }

        dao.upsertDevice(
            RegisteredDeviceEntity(
                deviceId = deviceId,
                actorRole = role.name,
                actorId = actorId,
                ownerId = ownerId,
                dairyId = dairyId,
                deviceName = sanitizeDeviceName(deviceName),
                deviceModel = sanitizeDeviceModel(Build.MODEL),
                osVersion = sanitizeOsVersion(currentOsVersionLabel()),
                isTrusted = knownDevice?.isTrusted ?: true,
                firstSeenAtMillis = knownDevice?.firstSeenAtMillis ?: nowMillis,
                lastSeenAtMillis = nowMillis,
                loginCount = (knownDevice?.loginCount ?: 0) + 1
            )
        )

        dao.clearCurrentDeviceFlagForActor(role.name, actorId)

        val sessionEntity = AuthSessionEntity(
            sessionId = UUID.randomUUID().toString(),
            actorRole = role.name,
            actorId = actorId,
            ownerId = ownerId,
            dairyId = dairyId,
            actorLabel = actorLabel,
            deviceId = deviceId,
            deviceName = deviceName,
            sessionVersion = sessionVersion,
            createdAtMillis = nowMillis,
            lastActiveAtMillis = nowMillis,
            expiresAtMillis = nowMillis + SESSION_LIFETIME_MILLIS,
            isCurrentDevice = true,
            isRevoked = false,
            revokedAtMillis = null,
            revokedReason = null,
            suspiciousFlag = isSuspicious,
            suspiciousReason = suspiciousReason
        )
        dao.upsertSession(sessionEntity)

        AuditRecorder.recordInTransaction(
            database = database,
            module = AuditModule.SESSION,
            action = AuditActionType.LOGIN_SUCCESS,
            recordId = sessionEntity.sessionId,
            recordTitle = actorLabel,
            diffSummary = "${role.name} authenticated on $deviceName",
            performedByOverride = actorLabel,
            createdAtMillis = nowMillis
        )
        if (isSuspicious && suspiciousReason != null) {
            AuditRecorder.recordInTransaction(
                database = database,
                module = AuditModule.SECURITY,
                action = AuditActionType.SUSPICIOUS_LOGIN_DETECTED,
                recordId = sessionEntity.sessionId,
                recordTitle = actorLabel,
                diffSummary = suspiciousReason,
                performedByOverride = actorLabel,
                createdAtMillis = nowMillis
            )
        }
        return sessionEntity
    }
}

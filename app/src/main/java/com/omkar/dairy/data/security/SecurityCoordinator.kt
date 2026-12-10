package com.omkar.dairy.data.security

import android.os.Build
import com.omkar.dairy.data.audit.AuditRecorder
import com.omkar.dairy.data.entity.AuthSessionEntity
import com.omkar.dairy.data.entity.RateLimitBucketEntity
import com.omkar.dairy.data.entity.RegisteredDeviceEntity
import com.omkar.dairy.data.local.OmkarDairyDatabase
import com.omkar.dairy.data.local.SessionPreferences
import com.omkar.dairy.domain.model.AuditActionType
import com.omkar.dairy.domain.model.AuditModule
import com.omkar.dairy.domain.model.SessionRole
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.UUID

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

    data class FailureRateOutcome(
        val shouldLock: Boolean,
        val attemptCount: Int,
        val lockedUntilMillis: Long?,
        val escalationLevel: Int
    )

    fun sha256Identifier(raw: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(raw.trim().lowercase().toByteArray(StandardCharsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(32)
    }

    fun currentDeviceDisplayName(): String {
        val manu = Build.MANUFACTURER?.trim().orEmpty()
        val model = Build.MODEL?.trim().orEmpty()
        val combined = listOf(manu, model).filter { it.isNotBlank() }.distinct().joinToString(" ")
        return combined.ifBlank { "Android Device" }.take(80)
    }

    fun currentOsVersionLabel(): String {
        val rel = Build.VERSION.RELEASE?.trim().orEmpty()
        return if (rel.isNotBlank()) "Android $rel" else "Android SDK ${Build.VERSION.SDK_INT}"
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
                deviceName = deviceName,
                deviceModel = Build.MODEL.orEmpty().ifBlank { "Android" },
                osVersion = currentOsVersionLabel(),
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

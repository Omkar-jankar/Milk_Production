package com.omkar.dairy.data.repository

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.omkar.dairy.data.audit.AuditRecorder
import com.omkar.dairy.data.entity.AppSettingsEntity
import com.omkar.dairy.data.entity.ApplicationActivityEntity
import com.omkar.dairy.data.entity.DairyProfileEntity
import com.omkar.dairy.data.entity.OwnerEntity
import com.omkar.dairy.data.entity.OwnerOtpChallengeEntity
import com.omkar.dairy.data.local.OmkarDairyDatabase
import com.omkar.dairy.data.local.PasswordHasher
import com.omkar.dairy.data.local.SessionPreferences
import com.omkar.dairy.data.security.SecurityCoordinator
import com.omkar.dairy.data.sync.SyncQueueEnqueuer
import com.omkar.dairy.data.sync.SyncScheduler
import com.omkar.dairy.domain.model.AccountStatus
import com.omkar.dairy.domain.model.ActivityLogItem
import com.omkar.dairy.domain.model.AppLanguage
import com.omkar.dairy.domain.model.AppSettings
import com.omkar.dairy.domain.model.AuditActionType
import com.omkar.dairy.domain.model.AuditModule
import com.omkar.dairy.domain.model.AuthError
import com.omkar.dairy.domain.model.AuthSessionDecision
import com.omkar.dairy.domain.model.DairyProfile
import com.omkar.dairy.domain.model.DashboardCollectionSummary
import com.omkar.dairy.domain.model.DomainResult
import com.omkar.dairy.domain.model.OtpChallengeDispatch
import com.omkar.dairy.domain.model.OwnerAccount
import com.omkar.dairy.domain.model.SessionRole
import com.omkar.dairy.domain.model.SyncRecordStatus
import com.omkar.dairy.domain.model.ThemeMode
import com.omkar.dairy.domain.repository.DairyProfileRepository
import com.omkar.dairy.domain.repository.DashboardRepository
import com.omkar.dairy.domain.repository.OwnerRepository
import com.omkar.dairy.domain.repository.SettingsRepository
import com.omkar.dairy.domain.usecase.ValidationUseCases
import com.omkar.dairy.utils.DateTimeFormatterUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

private const val OWNER_MAX_FAILED_ATTEMPTS = SecurityCoordinator.MAX_FAILED_LOGIN_ATTEMPTS
private const val OWNER_LOCKOUT_DURATION_MILLIS = SecurityCoordinator.BASE_LOCKOUT_MILLIS
private const val OTP_EXPIRY_MILLIS = 5 * 60_000L
private const val OTP_MAX_ATTEMPTS = 5
private const val OWNER_OTP_MAX_REQUESTS_15M = 3

private fun OwnerEntity.toDomain() = OwnerAccount(
    ownerId = ownerId,
    ownerName = ownerName,
    mobileNumber = mobileNumber,
    email = email,
    createdAt = createdAt,
    updatedAt = updatedAt,
    ownerCode = ownerCode.ifBlank { String.format(Locale.US, "OWN-%05d", ownerId) },
    tenantDairyId = tenantDairyId.ifBlank { String.format(Locale.US, "DRY-%05d", ownerId) },
    alternateMobile = alternateMobile,
    fullAddress = fullAddress,
    village = village,
    taluka = taluka,
    district = district,
    state = state,
    registrationDate = registrationDate,
    accountStatus = AccountStatus.fromName(accountStatus)
)

private fun DairyProfileEntity.toDomain() = DairyProfile(
    dairyId = dairyId,
    ownerId = ownerId,
    dairyName = dairyName,
    dairyCode = dairyCode,
    ownerName = ownerName,
    mobileNumber = mobileNumber,
    address = address,
    village = village,
    taluka = taluka,
    district = district,
    state = state,
    logoPath = logoPath,
    createdAt = createdAt,
    updatedAt = updatedAt,
    tenantDairyCode = tenantDairyCode.ifBlank { String.format(Locale.US, "DRY-%05d", dairyId) },
    contactNumber = contactNumber.ifBlank { mobileNumber }
)

private fun AppSettingsEntity.toDomain() = AppSettings(
    language = AppLanguage.fromCode(selectedLanguage),
    themeMode = ThemeMode.fromName(themeMode),
    autoLockEnabled = autoLockEnabled,
    autoLockTimeoutMinutes = autoLockTimeoutMinutes,
    lastLocalBackupAt = lastLocalBackupAt,
    lastCloudBackupAt = lastCloudBackupAt,
    cloudBackupStatus = cloudBackupStatus,
    allowFutureCollectionDate = allowFutureCollectionDate,
    minFatLimit = minFatLimit,
    maxFatLimit = maxFatLimit,
    minSnfLimit = minSnfLimit,
    maxSnfLimit = maxSnfLimit
)

@OptIn(ExperimentalCoroutinesApi::class)
class OwnerRepositoryImpl(
    private val database: OmkarDairyDatabase,
    private val sessionPreferences: SessionPreferences
) : OwnerRepository {

    private val adminDao = database.adminAccountDao()
    private val ownerDao = database.ownerDao()
    private val dairyProfileDao = database.dairyProfileDao()
    private val customerDao = database.customerDao()
    private val customerAuthMappingDao = database.customerAuthMappingDao()
    private val otpChallengeDao = database.ownerOtpChallengeDao()
    private val settingsDao = database.appSettingsDao()
    private val activityDao = database.applicationActivityDao()
    private val securityDao = database.phase15SecurityDao()

    override fun observeOwner(): Flow<OwnerAccount?> {
        return sessionPreferences.sessionStateFlow.flatMapLatest { session ->
            val activeOwnerId = if (session.isLoggedIn && session.role == SessionRole.OWNER) {
                session.ownerId
            } else {
                null
            }
            if (activeOwnerId != null) {
                ownerDao.observeOwnerById(activeOwnerId)
            } else {
                ownerDao.observeOwner()
            }
        }.map { it?.toDomain() }
    }

    override suspend fun hasRegisteredOwner(): Boolean = withContext(Dispatchers.IO) {
        ownerDao.getOwnerCount() > 0
    }

    override suspend fun evaluateStartupRoute(): AuthSessionDecision = withContext(Dispatchers.IO) {
        val session = sessionPreferences.getSessionState()
        if (!session.isLoggedIn || session.role == SessionRole.NONE) {
            return@withContext AuthSessionDecision.NeedsLogin(
                lockedByInactivity = session.lockedByInactivity
            )
        }

        val now = System.currentTimeMillis()
        val settings = settingsDao.getSettings()
        val autoLockEnabled = settings?.autoLockEnabled ?: true
        val timeoutMinutes = settings?.autoLockTimeoutMinutes ?: 5
        val elapsedMillis = now - session.lastActiveAtMillis
        if (autoLockEnabled && session.lastActiveAtMillis > 0L && elapsedMillis > timeoutMinutes * 60_000L) {
            sessionPreferences.clearSession(lockedByInactivity = true)
            database.withTransaction {
                session.sessionId?.let { sid ->
                    securityDao.revokeSessionById(sid, now, "Session locked automatically due to inactivity")
                }
                activityDao.insertActivity(
                    ApplicationActivityEntity(
                        action = "AUTO_LOCK",
                        description = "Session locked automatically due to inactivity",
                        createdAt = now
                    )
                )
                AuditRecorder.recordInTransaction(
                    database = database,
                    module = AuditModule.SESSION,
                    action = AuditActionType.AUTO_LOCK_TRIGGERED,
                    recordId = session.sessionId ?: session.role.name,
                    recordTitle = session.role.name,
                    diffSummary = "Session auto-locked after $timeoutMinutes min inactivity",
                    performedByOverride = session.role.name,
                    createdAtMillis = now
                )
            }
            return@withContext AuthSessionDecision.NeedsLogin(lockedByInactivity = true)
        }

        val trackedSession = session.sessionId?.let { securityDao.getSessionById(it) }
        if (trackedSession != null && (trackedSession.isRevoked || now > trackedSession.expiresAtMillis)) {
            sessionPreferences.clearSession(lockedByInactivity = false)
            return@withContext AuthSessionDecision.NeedsLogin(lockedByInactivity = false)
        }

        when (session.role) {
            SessionRole.ADMIN -> {
                val admin = adminDao.getAdmin()
                val versionMatches = session.sessionVersion <= 0L || admin?.sessionVersion == session.sessionVersion
                if (admin == null || admin.adminId != session.adminId || !versionMatches) {
                    sessionPreferences.clearSession(lockedByInactivity = false)
                    AuthSessionDecision.NeedsLogin(lockedByInactivity = false)
                } else {
                    sessionPreferences.updateLastActive(now)
                    session.sessionId?.let { securityDao.touchSessionActivity(it, now) }
                    AuthSessionDecision.AdminAuthenticated
                }
            }
            SessionRole.OWNER -> {
                val owner = session.ownerId?.let { ownerDao.getOwnerById(it) }
                val versionMatches = session.sessionVersion <= 0L || owner?.sessionVersion == session.sessionVersion
                if (owner == null || owner.accountStatus != AccountStatus.ACTIVE.name || !versionMatches) {
                    sessionPreferences.clearSession(lockedByInactivity = false)
                    AuthSessionDecision.NeedsLogin(lockedByInactivity = false)
                } else {
                    sessionPreferences.updateLastActive(now)
                    session.sessionId?.let { securityDao.touchSessionActivity(it, now) }
                    val dairyProfile = dairyProfileDao.getDairyProfileByOwnerId(owner.ownerId)
                    if (dairyProfile == null) {
                        AuthSessionDecision.NeedsDairyProfileSetup
                    } else {
                        AuthSessionDecision.Authenticated
                    }
                }
            }
            SessionRole.CUSTOMER -> {
                val customer = session.customerId?.let { customerDao.getCustomerById(it) }
                val mapping = customer?.let { customerAuthMappingDao.getByCustomerId(it.customerId) }
                val linkedOwner = customer?.let { ownerDao.getOwnerById(it.ownerId) }
                val validCustomerSession = customer != null &&
                    !customer.isDeleted &&
                    customer.status == "ACTIVE" &&
                    mapping != null &&
                    mapping.loginEnabled &&
                    mapping.accountStatus == "ACTIVE" &&
                    mapping.sessionVersion == session.sessionVersion &&
                    (linkedOwner == null || linkedOwner.accountStatus == AccountStatus.ACTIVE.name)
                if (!validCustomerSession) {
                    sessionPreferences.clearSession(lockedByInactivity = false)
                    AuthSessionDecision.NeedsLogin(lockedByInactivity = false)
                } else {
                    sessionPreferences.updateLastActive(now)
                    session.sessionId?.let { securityDao.touchSessionActivity(it, now) }
                    AuthSessionDecision.CustomerAuthenticated
                }
            }
            SessionRole.NONE -> AuthSessionDecision.NeedsLogin(lockedByInactivity = session.lockedByInactivity)
        }
    }

    override suspend fun login(
        mobileNumber: String,
        password: String
    ): DomainResult<OwnerAccount> = withContext(Dispatchers.IO) {
        try {
            val normalizedMobile = ValidationUseCases.normalizeMobileNumber(mobileNumber)
            val now = System.currentTimeMillis()
            val owner = ownerDao.getOwnerByMobile(normalizedMobile)
                ?: return@withContext DomainResult.Failure(AuthError.OWNER_NOT_FOUND)

            when (AccountStatus.fromName(owner.accountStatus)) {
                AccountStatus.INACTIVE -> return@withContext DomainResult.Failure(AuthError.ACCOUNT_INACTIVE)
                AccountStatus.SUSPENDED -> return@withContext DomainResult.Failure(AuthError.ACCOUNT_SUSPENDED)
                AccountStatus.ACTIVE -> Unit
            }

            val dairyProfile = dairyProfileDao.getDairyProfileByOwnerId(owner.ownerId)
            val bucketLockedUntil = SecurityCoordinator.isLoginCurrentlyLocked(
                database = database,
                role = SessionRole.OWNER,
                identifier = normalizedMobile,
                nowMillis = now
            )
            val lockedUntil = listOfNotNull(owner.lockedUntilMillis, bucketLockedUntil).maxOrNull()
            if (lockedUntil != null && lockedUntil > now) {
                return@withContext DomainResult.Failure(AuthError.ACCOUNT_LOCKED)
            }

            val verified = PasswordHasher.verifySecret(password, owner.passwordHash)
            if (!verified) {
                val failureOutcome = database.withTransaction {
                    val outcome = SecurityCoordinator.recordFailedLoginAttempt(
                        database = database,
                        role = SessionRole.OWNER,
                        identifier = normalizedMobile,
                        dairyId = dairyProfile?.dairyId,
                        actorLabel = owner.ownerCode.ifBlank { owner.ownerName },
                        nowMillis = now
                    )
                    ownerDao.updateOwner(
                        owner.copy(
                            failedLoginAttempts = if (outcome.shouldLock) 0 else outcome.attemptCount,
                            lockedUntilMillis = outcome.lockedUntilMillis,
                            updatedAt = now
                        )
                    )
                    outcome
                }
                return@withContext DomainResult.Failure(
                    if (failureOutcome.shouldLock) AuthError.ACCOUNT_LOCKED else AuthError.INVALID_CREDENTIALS
                )
            }

            val updatedOwner = owner.copy(
                failedLoginAttempts = 0,
                lockedUntilMillis = null,
                lastLoginAt = now,
                updatedAt = now
            )
            val registeredSession = database.withTransaction {
                ownerDao.updateOwner(updatedOwner)
                SecurityCoordinator.clearLoginRateLimit(database, SessionRole.OWNER, normalizedMobile)
                activityDao.insertActivity(
                    ApplicationActivityEntity(
                        action = "OWNER_LOGIN",
                        description = "Owner signed in (${updatedOwner.ownerCode.ifBlank { updatedOwner.ownerName }})",
                        createdAt = now
                    )
                )
                SecurityCoordinator.registerLoginSession(
                    database = database,
                    sessionPreferences = sessionPreferences,
                    role = SessionRole.OWNER,
                    actorId = updatedOwner.ownerId,
                    ownerId = updatedOwner.ownerId,
                    dairyId = dairyProfile?.dairyId,
                    actorLabel = "${updatedOwner.ownerCode.ifBlank { updatedOwner.ownerName }} (${updatedOwner.ownerName})",
                    sessionVersion = updatedOwner.sessionVersion,
                    hadPriorFailures = owner.failedLoginAttempts > 0,
                    nowMillis = now
                )
            }

            sessionPreferences.startOwnerSession(
                ownerId = updatedOwner.ownerId,
                dairyId = dairyProfile?.dairyId,
                nowMillis = now,
                sessionVersion = updatedOwner.sessionVersion,
                sessionId = registeredSession.sessionId
            )
            DomainResult.Success(updatedOwner.toDomain())
        } catch (e: Exception) {
            DomainResult.Failure(AuthError.DATABASE_ERROR)
        }
    }

    override suspend fun logout(lockedByInactivity: Boolean) = withContext(Dispatchers.IO) {
        val currentSession = sessionPreferences.getSessionState()
        sessionPreferences.clearSession(lockedByInactivity = lockedByInactivity)
        val now = System.currentTimeMillis()
        database.withTransaction {
            currentSession.sessionId?.let { sid ->
                securityDao.revokeSessionById(
                    sessionId = sid,
                    nowMillis = now,
                    reason = if (lockedByInactivity) "Session locked after inactivity" else "Owner signed out"
                )
            }
            activityDao.insertActivity(
                ApplicationActivityEntity(
                    action = if (lockedByInactivity) "AUTO_LOCK" else "OWNER_LOGOUT",
                    description = if (lockedByInactivity) {
                        "Session locked after inactivity"
                    } else {
                        "Owner signed out"
                    },
                    createdAt = now
                )
            )
            AuditRecorder.recordInTransaction(
                database = database,
                module = AuditModule.SESSION,
                action = if (lockedByInactivity) AuditActionType.AUTO_LOCK_TRIGGERED else AuditActionType.SESSION_LOGOUT,
                recordId = currentSession.sessionId ?: (currentSession.ownerId?.toString() ?: "OWNER"),
                recordTitle = currentSession.role.name,
                diffSummary = if (lockedByInactivity) "Owner session auto-locked" else "Owner signed out",
                performedByOverride = currentSession.role.name,
                createdAtMillis = now
            )
        }
        Unit
    }

    override suspend fun recordUserActivity() {
        sessionPreferences.updateLastActive()
    }

    override suspend fun isSessionTimedOut(): Boolean = withContext(Dispatchers.IO) {
        val session = sessionPreferences.getSessionState()
        if (!session.isLoggedIn) return@withContext false
        val settings = settingsDao.getSettings()
        val autoLockEnabled = settings?.autoLockEnabled ?: true
        if (!autoLockEnabled) return@withContext false
        val timeoutMinutes = settings?.autoLockTimeoutMinutes ?: 5
        val elapsed = System.currentTimeMillis() - session.lastActiveAtMillis
        session.lastActiveAtMillis > 0L && elapsed > timeoutMinutes * 60_000L
    }

    override suspend fun acknowledgeInactivityNotice() {
        sessionPreferences.acknowledgeInactivityLockNotice()
    }

    override suspend fun changePassword(
        currentPassword: String,
        newPassword: String
    ): DomainResult<Unit> = withContext(Dispatchers.IO) {
        try {
            val owner = resolveActiveOwnerEntity()
                ?: return@withContext DomainResult.Failure(AuthError.OWNER_NOT_FOUND)
            if (!PasswordHasher.verifySecret(currentPassword, owner.passwordHash)) {
                return@withContext DomainResult.Failure(AuthError.WRONG_CURRENT_PASSWORD)
            }
            val now = System.currentTimeMillis()
            val nextVersion = owner.sessionVersion + 1L
            val currentSession = sessionPreferences.getSessionState()
            val keepSid = currentSession.sessionId ?: ""
            database.withTransaction {
                val updated = owner.copy(
                    passwordHash = PasswordHasher.hashSecret(newPassword),
                    failedLoginAttempts = 0,
                    lockedUntilMillis = null,
                    sessionVersion = nextVersion,
                    updatedAt = now
                )
                ownerDao.updateOwner(updated)
                securityDao.revokeOtherSessionsForActor(
                    actorRole = SessionRole.OWNER.name,
                    actorId = owner.ownerId,
                    keepSessionId = keepSid,
                    nowMillis = now,
                    reason = "Owner password changed"
                )
                if (keepSid.isNotBlank()) {
                    securityDao.getSessionById(keepSid)?.let { cur ->
                        securityDao.upsertSession(cur.copy(sessionVersion = nextVersion, lastActiveAtMillis = now))
                    }
                }
                activityDao.insertActivity(
                    ApplicationActivityEntity(
                        action = "PASSWORD_CHANGED",
                        description = "Owner login password updated",
                        createdAt = now
                    )
                )
                AuditRecorder.recordInTransaction(
                    database = database,
                    module = AuditModule.SECURITY,
                    action = AuditActionType.PASSWORD_CHANGED,
                    recordId = owner.ownerCode.ifBlank { owner.ownerId.toString() },
                    recordTitle = owner.ownerName,
                    diffSummary = "Owner changed password (other active sessions revoked)",
                    performedByOverride = owner.ownerName,
                    createdAtMillis = now
                )
            }
            sessionPreferences.updateSessionVersion(nextVersion)
            DomainResult.Success(Unit)
        } catch (e: Exception) {
            DomainResult.Failure(AuthError.DATABASE_ERROR)
        }
    }

    override suspend fun requestPasswordResetOtp(
        mobileNumber: String
    ): DomainResult<OtpChallengeDispatch> = withContext(Dispatchers.IO) {
        val normalized = ValidationUseCases.normalizeMobileNumber(mobileNumber)
        if (!ValidationUseCases.validateMobileNumber(normalized)) {
            return@withContext DomainResult.Failure(AuthError.INVALID_INPUT)
        }
        try {
            val owner = ownerDao.getOwnerByMobile(normalized)
                ?: return@withContext DomainResult.Failure(AuthError.OWNER_NOT_FOUND)

            when (AccountStatus.fromName(owner.accountStatus)) {
                AccountStatus.INACTIVE -> return@withContext DomainResult.Failure(AuthError.ACCOUNT_INACTIVE)
                AccountStatus.SUSPENDED -> return@withContext DomainResult.Failure(AuthError.ACCOUNT_SUSPENDED)
                AccountStatus.ACTIVE -> Unit
            }

            val now = System.currentTimeMillis()
            val dairyProfile = dairyProfileDao.getDairyProfileByOwnerId(owner.ownerId)
            val expiresAt = now + OTP_EXPIRY_MILLIS
            val otpCode = PasswordHasher.generateNumericOtp(6)
            val otpHash = PasswordHasher.hashSecret(otpCode)

            val resendCount = database.withTransaction {
                val allowed = SecurityCoordinator.consumeOtpRateLimitQuota(
                    database = database,
                    role = SessionRole.OWNER,
                    identifier = normalized,
                    dairyId = dairyProfile?.dairyId,
                    maxRequestsInWindow = OWNER_OTP_MAX_REQUESTS_15M,
                    nowMillis = now,
                    resetWindow = false
                )
                if (!allowed) {
                    return@withTransaction null
                }
                val prev = otpChallengeDao.getLatestActiveChallenge(normalized)
                val nextResend = (prev?.resendCount ?: 0) + 1
                otpChallengeDao.invalidateActiveChallengesForOwner(owner.ownerId)
                otpChallengeDao.insertChallenge(
                    OwnerOtpChallengeEntity(
                        ownerId = owner.ownerId,
                        mobileNumber = normalized,
                        otpHash = otpHash,
                        createdAtMillis = now,
                        expiresAtMillis = expiresAt,
                        attemptsRemaining = OTP_MAX_ATTEMPTS,
                        resendCount = nextResend,
                        isVerified = false,
                        isConsumed = false
                    )
                )
                activityDao.insertActivity(
                    ApplicationActivityEntity(
                        action = "OTP_REQUESTED",
                        description = "Password reset OTP generated for ${ValidationUseCases.maskMobileNumber(normalized)}",
                        createdAt = now
                    )
                )
                AuditRecorder.recordInTransaction(
                    database = database,
                    module = AuditModule.SECURITY,
                    action = AuditActionType.OTP_REQUESTED,
                    recordId = owner.ownerCode.ifBlank { owner.ownerId.toString() },
                    recordTitle = ValidationUseCases.maskMobileNumber(normalized),
                    diffSummary = "Owner password reset OTP issued (5 min expiry)",
                    performedByOverride = owner.ownerName,
                    createdAtMillis = now
                )
                nextResend
            } ?: return@withContext DomainResult.Failure(AuthError.OTP_RESEND_LIMIT_EXCEEDED)

            DomainResult.Success(
                OtpChallengeDispatch(
                    ownerId = owner.ownerId,
                    maskedMobile = ValidationUseCases.maskMobileNumber(normalized),
                    expiresAtMillis = expiresAt,
                    resendCount = resendCount,
                    remainingAttempts = OTP_MAX_ATTEMPTS,
                    localChannelOtpCode = otpCode
                )
            )
        } catch (e: Exception) {
            DomainResult.Failure(AuthError.DATABASE_ERROR)
        }
    }

    override suspend fun verifyPasswordResetOtp(
        mobileNumber: String,
        otpCode: String
    ): DomainResult<Unit> = withContext(Dispatchers.IO) {
        val normalized = ValidationUseCases.normalizeMobileNumber(mobileNumber)
        val cleanOtp = otpCode.trim()
        if (!ValidationUseCases.validateMobileNumber(normalized) ||
            !ValidationUseCases.validateOtpCode(cleanOtp)
        ) {
            return@withContext DomainResult.Failure(AuthError.OTP_INVALID)
        }
        try {
            val owner = ownerDao.getOwnerByMobile(normalized)
                ?: return@withContext DomainResult.Failure(AuthError.OWNER_NOT_FOUND)
            when (AccountStatus.fromName(owner.accountStatus)) {
                AccountStatus.INACTIVE -> return@withContext DomainResult.Failure(AuthError.ACCOUNT_INACTIVE)
                AccountStatus.SUSPENDED -> return@withContext DomainResult.Failure(AuthError.ACCOUNT_SUSPENDED)
                AccountStatus.ACTIVE -> Unit
            }

            val challenge = otpChallengeDao.getLatestActiveChallenge(normalized)
                ?: return@withContext DomainResult.Failure(AuthError.OTP_EXPIRED)
            val now = System.currentTimeMillis()
            if (now > challenge.expiresAtMillis) {
                otpChallengeDao.updateChallenge(challenge.copy(isConsumed = true))
                return@withContext DomainResult.Failure(AuthError.OTP_EXPIRED)
            }
            if (challenge.attemptsRemaining <= 0) {
                return@withContext DomainResult.Failure(AuthError.OTP_RETRY_LIMIT_EXCEEDED)
            }

            if (!PasswordHasher.verifySecret(cleanOtp, challenge.otpHash)) {
                val remaining = (challenge.attemptsRemaining - 1).coerceAtLeast(0)
                otpChallengeDao.updateChallenge(challenge.copy(attemptsRemaining = remaining))
                return@withContext DomainResult.Failure(
                    if (remaining == 0) AuthError.OTP_RETRY_LIMIT_EXCEEDED else AuthError.OTP_INVALID
                )
            }

            otpChallengeDao.updateChallenge(challenge.copy(isVerified = true))
            AuditRecorder.recordInTransaction(
                database = database,
                module = AuditModule.SECURITY,
                action = AuditActionType.OTP_VERIFIED,
                recordId = owner.ownerCode.ifBlank { owner.ownerId.toString() },
                recordTitle = ValidationUseCases.maskMobileNumber(normalized),
                diffSummary = "Owner verified OTP challenge",
                performedByOverride = owner.ownerName,
                createdAtMillis = now
            )
            DomainResult.Success(Unit)
        } catch (e: Exception) {
            DomainResult.Failure(AuthError.DATABASE_ERROR)
        }
    }

    override suspend fun completeOtpPasswordReset(
        mobileNumber: String,
        otpCode: String,
        newPassword: String
    ): DomainResult<Unit> = withContext(Dispatchers.IO) {
        val normalized = ValidationUseCases.normalizeMobileNumber(mobileNumber)
        val cleanOtp = otpCode.trim()
        if (!ValidationUseCases.validateMobileNumber(normalized) ||
            !ValidationUseCases.validateOtpCode(cleanOtp)
        ) {
            return@withContext DomainResult.Failure(AuthError.OTP_INVALID)
        }
        if (!ValidationUseCases.validatePasswordStrength(newPassword)) {
            return@withContext DomainResult.Failure(AuthError.INVALID_INPUT)
        }

        try {
            val now = System.currentTimeMillis()
            val passwordHash = PasswordHasher.hashSecret(newPassword)
            database.withTransaction {
                val owner = ownerDao.getOwnerByMobile(normalized)
                    ?: return@withTransaction DomainResult.Failure(AuthError.OWNER_NOT_FOUND)
                when (AccountStatus.fromName(owner.accountStatus)) {
                    AccountStatus.INACTIVE -> return@withTransaction DomainResult.Failure(AuthError.ACCOUNT_INACTIVE)
                    AccountStatus.SUSPENDED -> return@withTransaction DomainResult.Failure(AuthError.ACCOUNT_SUSPENDED)
                    AccountStatus.ACTIVE -> Unit
                }

                val challenge = otpChallengeDao.getLatestActiveChallenge(normalized)
                    ?: return@withTransaction DomainResult.Failure(AuthError.OTP_EXPIRED)
                if (now > challenge.expiresAtMillis) {
                    otpChallengeDao.updateChallenge(challenge.copy(isConsumed = true))
                    return@withTransaction DomainResult.Failure(AuthError.OTP_EXPIRED)
                }
                if (!challenge.isVerified) {
                    return@withTransaction DomainResult.Failure(AuthError.OTP_NOT_VERIFIED)
                }
                if (!PasswordHasher.verifySecret(cleanOtp, challenge.otpHash)) {
                    return@withTransaction DomainResult.Failure(AuthError.OTP_INVALID)
                }

                ownerDao.updateOwner(
                    owner.copy(
                        passwordHash = passwordHash,
                        failedLoginAttempts = 0,
                        lockedUntilMillis = null,
                        sessionVersion = owner.sessionVersion + 1L,
                        updatedAt = now
                    )
                )
                otpChallengeDao.updateChallenge(challenge.copy(isConsumed = true))
                otpChallengeDao.invalidateActiveChallengesForOwner(owner.ownerId)
                SecurityCoordinator.clearLoginRateLimit(database, SessionRole.OWNER, normalized)
                securityDao.revokeAllSessionsForActor(
                    actorRole = SessionRole.OWNER.name,
                    actorId = owner.ownerId,
                    nowMillis = now,
                    reason = "Owner password reset via OTP"
                )
                activityDao.insertActivity(
                    ApplicationActivityEntity(
                        action = "PASSWORD_RESET",
                        description = "Password reset after OTP verification",
                        createdAt = now
                    )
                )
                AuditRecorder.recordInTransaction(
                    database = database,
                    module = AuditModule.SECURITY,
                    action = AuditActionType.PASSWORD_CHANGED,
                    recordId = owner.ownerCode.ifBlank { owner.ownerId.toString() },
                    recordTitle = owner.ownerName,
                    diffSummary = "Owner reset password via OTP (all sessions invalidated)",
                    performedByOverride = owner.ownerName,
                    createdAtMillis = now
                )
                DomainResult.Success(Unit)
            }
        } catch (e: Exception) {
            DomainResult.Failure(AuthError.DATABASE_ERROR)
        }
    }

    override suspend fun resetPasswordWithRecoveryKey(
        mobileNumber: String,
        recoveryKey: String,
        newPassword: String
    ): DomainResult<String> = withContext(Dispatchers.IO) {
        try {
            val normalized = ValidationUseCases.normalizeMobileNumber(mobileNumber)
            val owner = ownerDao.getOwnerByMobile(normalized)
                ?: return@withContext DomainResult.Failure(AuthError.OWNER_NOT_FOUND)
            when (AccountStatus.fromName(owner.accountStatus)) {
                AccountStatus.INACTIVE -> return@withContext DomainResult.Failure(AuthError.ACCOUNT_INACTIVE)
                AccountStatus.SUSPENDED -> return@withContext DomainResult.Failure(AuthError.ACCOUNT_SUSPENDED)
                AccountStatus.ACTIVE -> Unit
            }
            if (!PasswordHasher.verifyRecoveryKey(recoveryKey, owner.recoveryKeyHash)) {
                return@withContext DomainResult.Failure(AuthError.RECOVERY_FAILED)
            }
            val now = System.currentTimeMillis()
            val nextRecoveryKey = PasswordHasher.generateRecoveryKey()
            val updated = owner.copy(
                passwordHash = PasswordHasher.hashSecret(newPassword),
                recoveryKeyHash = PasswordHasher.hashRecoveryKey(nextRecoveryKey),
                failedLoginAttempts = 0,
                lockedUntilMillis = null,
                sessionVersion = owner.sessionVersion + 1L,
                updatedAt = now
            )
            database.withTransaction {
                ownerDao.updateOwner(updated)
                SecurityCoordinator.clearLoginRateLimit(database, SessionRole.OWNER, normalized)
                securityDao.revokeAllSessionsForActor(
                    actorRole = SessionRole.OWNER.name,
                    actorId = owner.ownerId,
                    nowMillis = now,
                    reason = "Owner password reset via recovery key"
                )
                activityDao.insertActivity(
                    ApplicationActivityEntity(
                        action = "PASSWORD_RESET",
                        description = "Password reset after recovery key verification",
                        createdAt = now
                    )
                )
                AuditRecorder.recordInTransaction(
                    database = database,
                    module = AuditModule.SECURITY,
                    action = AuditActionType.PASSWORD_CHANGED,
                    recordId = owner.ownerCode.ifBlank { owner.ownerId.toString() },
                    recordTitle = owner.ownerName,
                    diffSummary = "Owner reset password via recovery key (all sessions invalidated)",
                    performedByOverride = owner.ownerName,
                    createdAtMillis = now
                )
            }
            DomainResult.Success(nextRecoveryKey)
        } catch (e: Exception) {
            DomainResult.Failure(AuthError.DATABASE_ERROR)
        }
    }

    override suspend fun regenerateRecoveryKey(): DomainResult<String> = withContext(Dispatchers.IO) {
        try {
            val owner = resolveActiveOwnerEntity()
                ?: return@withContext DomainResult.Failure(AuthError.OWNER_NOT_FOUND)
            val now = System.currentTimeMillis()
            val nextRecoveryKey = PasswordHasher.generateRecoveryKey()
            ownerDao.updateOwner(
                owner.copy(
                    recoveryKeyHash = PasswordHasher.hashRecoveryKey(nextRecoveryKey),
                    updatedAt = now
                )
            )
            activityDao.insertActivity(
                ApplicationActivityEntity(
                    action = "RECOVERY_KEY_ROTATED",
                    description = "Owner generated a new recovery key",
                    createdAt = now
                )
            )
            DomainResult.Success(nextRecoveryKey)
        } catch (e: Exception) {
            DomainResult.Failure(AuthError.DATABASE_ERROR)
        }
    }

    private suspend fun resolveActiveOwnerEntity(): OwnerEntity? {
        val session = sessionPreferences.getSessionState()
        val activeId = if (session.isLoggedIn && session.role == SessionRole.OWNER) session.ownerId else null
        return if (activeId != null) {
            ownerDao.getOwnerById(activeId)
        } else {
            ownerDao.getOwner()
        }
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class DairyProfileRepositoryImpl(
    private val context: Context,
    private val database: OmkarDairyDatabase,
    private val sessionPreferences: SessionPreferences? = null
) : DairyProfileRepository {

    private val ownerDao = database.ownerDao()
    private val profileDao = database.dairyProfileDao()
    private val settingsDao = database.appSettingsDao()
    private val activityDao = database.applicationActivityDao()

    override fun observeDairyProfile(): Flow<DairyProfile?> {
        return if (sessionPreferences == null) {
            profileDao.observeDairyProfile().map { it?.toDomain() }
        } else {
            sessionPreferences.sessionStateFlow.flatMapLatest { session ->
                val activeOwnerId = if (session.isLoggedIn && session.role == SessionRole.OWNER) {
                    session.ownerId
                } else {
                    null
                }
                if (activeOwnerId != null) {
                    profileDao.observeDairyProfileByOwnerId(activeOwnerId)
                } else {
                    profileDao.observeDairyProfile()
                }
            }.map { it?.toDomain() }
        }
    }

    override suspend fun getDairyProfile(): DairyProfile? = withContext(Dispatchers.IO) {
        val activeOwnerId = resolveActiveOwnerId()
        val entity = if (activeOwnerId != null) {
            profileDao.getDairyProfileByOwnerId(activeOwnerId)
        } else {
            profileDao.getDairyProfile()
        }
        entity?.toDomain()
    }

    override suspend fun saveDairyProfile(
        dairyName: String,
        dairyCode: String?,
        ownerName: String,
        mobileNumber: String,
        village: String,
        taluka: String,
        district: String,
        state: String,
        address: String,
        logoPath: String?
    ): DomainResult<DairyProfile> = withContext(Dispatchers.IO) {
        try {
            val activeOwnerId = resolveActiveOwnerId()
            val owner = if (activeOwnerId != null) {
                ownerDao.getOwnerById(activeOwnerId)
            } else {
                ownerDao.getOwner()
            } ?: return@withContext DomainResult.Failure(AuthError.OWNER_NOT_FOUND)

            val existing = profileDao.getDairyProfileByOwnerId(owner.ownerId)
            val now = System.currentTimeMillis()
            val targetDairyId = existing?.dairyId ?: if (profileDao.getDairyProfileCount() == 0) 1L else 0L
            val draftEntity = DairyProfileEntity(
                dairyId = targetDairyId,
                ownerId = owner.ownerId,
                dairyName = dairyName.trim(),
                dairyCode = dairyCode?.trim()?.takeIf { it.isNotEmpty() },
                ownerName = ownerName.trim(),
                mobileNumber = mobileNumber.trim(),
                address = address.trim(),
                village = village.trim(),
                taluka = taluka.trim(),
                district = district.trim(),
                state = state.trim(),
                logoPath = logoPath?.takeIf { it.isNotBlank() },
                createdAt = existing?.createdAt ?: now,
                updatedAt = now,
                recordVersion = (existing?.recordVersion ?: 0) + 1,
                syncStatus = SyncRecordStatus.PENDING.name,
                syncUuid = existing?.syncUuid?.takeIf { it.isNotBlank() } ?: SyncQueueEnqueuer.newSyncUuid("DAIRY"),
                tenantDairyCode = existing?.tenantDairyCode?.takeIf { it.isNotBlank() }
                    ?: owner.tenantDairyId.ifBlank { "DRY-00001" },
                contactNumber = existing?.contactNumber?.takeIf { it.isNotBlank() } ?: mobileNumber.trim()
            )
            val prevMap = existing?.let {
                mapOf(
                    "dairyName" to it.dairyName,
                    "dairyCode" to it.dairyCode,
                    "ownerName" to it.ownerName,
                    "mobileNumber" to it.mobileNumber,
                    "village" to it.village,
                    "taluka" to it.taluka,
                    "district" to it.district,
                    "state" to it.state,
                    "address" to it.address
                )
            } ?: emptyMap()
            val nextMap = mapOf(
                "dairyName" to draftEntity.dairyName,
                "dairyCode" to draftEntity.dairyCode,
                "ownerName" to draftEntity.ownerName,
                "mobileNumber" to draftEntity.mobileNumber,
                "village" to draftEntity.village,
                "taluka" to draftEntity.taluka,
                "district" to draftEntity.district,
                "state" to draftEntity.state,
                "address" to draftEntity.address
            )
            val diffs = AuditRecorder.computeFieldDiffs(prevMap, nextMap)
            val savedEntity = database.withTransaction {
                val insertedOrUpdatedId = profileDao.upsertDairyProfile(draftEntity)
                val finalId = if (existing != null) existing.dairyId else insertedOrUpdatedId
                val finalCode = draftEntity.tenantDairyCode.ifBlank {
                    String.format(Locale.US, "DRY-%05d", finalId)
                }
                val persisted = draftEntity.copy(dairyId = finalId, tenantDairyCode = finalCode)
                if (persisted.tenantDairyCode != draftEntity.tenantDairyCode) {
                    profileDao.upsertDairyProfile(persisted)
                }
                database.customerAuthMappingDao().updateDairyNameForOwner(
                    ownerId = owner.ownerId,
                    dairyName = persisted.dairyName,
                    updatedAt = now
                )
                SyncQueueEnqueuer.enqueueDairyProfile(
                    database = database,
                    entity = persisted,
                    operationType = if (existing == null) "CREATE" else "UPDATE",
                    now = now
                )
                settingsDao.getSettings()?.let { settings ->
                    settingsDao.upsertSettings(
                        settings.copy(lastLocalBackupAt = now, updatedAt = now)
                    )
                }
                activityDao.insertActivity(
                    ApplicationActivityEntity(
                        action = "DAIRY_PROFILE_SAVED",
                        description = "Dairy profile updated: ${persisted.dairyName}",
                        createdAt = now
                    )
                )
                val auditEntry = AuditRecorder.recordInTransaction(
                    database = database,
                    module = AuditModule.SETTINGS,
                    action = AuditActionType.IMPORTANT_SETTINGS_UPDATED,
                    recordId = "DAIRY_PROFILE_${persisted.dairyId}",
                    recordTitle = persisted.dairyName,
                    previousValue = if (existing == null) null else AuditRecorder.snapshotJson(prevMap),
                    newValue = AuditRecorder.snapshotJson(nextMap),
                    diffSummary = AuditRecorder.formatDiffSummary(diffs, "Dairy profile saved: ${persisted.dairyName}"),
                    performedByOverride = owner.ownerName,
                    createdAtMillis = now
                )
                SyncQueueEnqueuer.enqueueAuditHistory(database, auditEntry, now)
                persisted
            }
            SyncScheduler.enqueueImmediateSync(context)
            DomainResult.Success(savedEntity.toDomain())
        } catch (e: Exception) {
            DomainResult.Failure(AuthError.DATABASE_ERROR)
        }
    }

    override suspend fun importLogoFromPicker(uri: Uri): String? = withContext(Dispatchers.IO) {
        runCatching {
            val validation = com.omkar.dairy.domain.usecase.SecurityInputValidator.validateLogoUri(context, uri)
            if (validation !is com.omkar.dairy.domain.usecase.AttachmentValidationResult.Valid) {
                return@runCatching null
            }
            val logosDir = File(context.filesDir, "dairy_logos").apply { mkdirs() }
            val destFile = File(logosDir, "dairy_logo_${System.currentTimeMillis()}.${validation.safeExtension}")
            FileOutputStream(destFile).use { output ->
                output.write(validation.bytes)
            }
            if (destFile.exists() && destFile.length() > 0L) destFile.absolutePath else null
        }.getOrNull()
    }

    private suspend fun resolveActiveOwnerId(): Long? {
        val session = sessionPreferences?.getSessionState() ?: return null
        return if (session.isLoggedIn && session.role == SessionRole.OWNER) session.ownerId else null
    }
}

class SettingsRepositoryImpl(
    private val database: OmkarDairyDatabase,
    private val context: Context? = null
) : SettingsRepository {
    private val settingsDao = database.appSettingsDao()
    private val activityDao = database.applicationActivityDao()

    override fun observeSettings(): Flow<AppSettings> {
        return settingsDao.observeSettings().map { entity ->
            entity?.toDomain() ?: AppSettings()
        }
    }

    override suspend fun ensureInitialized(): AppSettings = withContext(Dispatchers.IO) {
        val existing = settingsDao.getSettings()
        if (existing != null) return@withContext existing.toDomain()
        val now = System.currentTimeMillis()
        val initial = AppSettingsEntity(
            settingId = 1L,
            selectedLanguage = AppLanguage.MARATHI.code,
            themeMode = ThemeMode.LIGHT.name,
            autoLockEnabled = true,
            autoLockTimeoutMinutes = 5,
            lastLocalBackupAt = now,
            lastCloudBackupAt = null,
            cloudBackupStatus = null,
            createdAt = now,
            updatedAt = now,
            recordVersion = 1,
            syncStatus = SyncRecordStatus.PENDING.name,
            syncUuid = SyncQueueEnqueuer.newSyncUuid("SETTINGS")
        )
        settingsDao.upsertSettings(initial)
        initial.toDomain()
    }

    override suspend fun updateLanguage(language: AppLanguage) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        database.withTransaction {
            val current = ensureEntity()
            val updated = current.copy(
                selectedLanguage = language.code,
                updatedAt = now,
                recordVersion = current.recordVersion + 1,
                syncStatus = SyncRecordStatus.PENDING.name,
                syncUuid = current.syncUuid.ifBlank { "SETTINGS_${current.settingId}" }
            )
            settingsDao.upsertSettings(updated)
            SyncQueueEnqueuer.enqueueAppSettings(database, updated, "UPDATE", now)
            activityDao.insertActivity(
                ApplicationActivityEntity(
                    action = "LANGUAGE_CHANGED",
                    description = "App language changed to ${language.name}",
                    createdAt = now
                )
            )
            val auditEntry = AuditRecorder.recordInTransaction(
                database = database,
                module = AuditModule.SETTINGS,
                action = AuditActionType.IMPORTANT_SETTINGS_UPDATED,
                recordId = "APP_SETTINGS_LANGUAGE",
                recordTitle = "App Language",
                previousValue = "selectedLanguage: ${current.selectedLanguage}",
                newValue = "selectedLanguage: ${language.code}",
                diffSummary = "selectedLanguage: ${current.selectedLanguage} -> ${language.code}",
                createdAtMillis = now
            )
            SyncQueueEnqueuer.enqueueAuditHistory(database, auditEntry, now)
        }
        SyncScheduler.enqueueImmediateSync(context)
        Unit
    }

    override suspend fun updateThemeMode(themeMode: ThemeMode) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        database.withTransaction {
            val current = ensureEntity()
            val updated = current.copy(
                themeMode = themeMode.name,
                updatedAt = now,
                recordVersion = current.recordVersion + 1,
                syncStatus = SyncRecordStatus.PENDING.name,
                syncUuid = current.syncUuid.ifBlank { "SETTINGS_${current.settingId}" }
            )
            settingsDao.upsertSettings(updated)
            SyncQueueEnqueuer.enqueueAppSettings(database, updated, "UPDATE", now)
            val auditEntry = AuditRecorder.recordInTransaction(
                database = database,
                module = AuditModule.SETTINGS,
                action = AuditActionType.IMPORTANT_SETTINGS_UPDATED,
                recordId = "APP_SETTINGS_THEME",
                recordTitle = "Theme Mode",
                previousValue = "themeMode: ${current.themeMode}",
                newValue = "themeMode: ${themeMode.name}",
                diffSummary = "themeMode: ${current.themeMode} -> ${themeMode.name}",
                createdAtMillis = now
            )
            SyncQueueEnqueuer.enqueueAuditHistory(database, auditEntry, now)
        }
        SyncScheduler.enqueueImmediateSync(context)
        Unit
    }

    override suspend fun updateAutoLock(enabled: Boolean, timeoutMinutes: Int) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val coercedMinutes = timeoutMinutes.coerceIn(1, 60)
        database.withTransaction {
            val current = ensureEntity()
            val updated = current.copy(
                autoLockEnabled = enabled,
                autoLockTimeoutMinutes = coercedMinutes,
                updatedAt = now,
                recordVersion = current.recordVersion + 1,
                syncStatus = SyncRecordStatus.PENDING.name,
                syncUuid = current.syncUuid.ifBlank { "SETTINGS_${current.settingId}" }
            )
            settingsDao.upsertSettings(updated)
            SyncQueueEnqueuer.enqueueAppSettings(database, updated, "UPDATE", now)
            val prevMap = mapOf(
                "autoLockEnabled" to current.autoLockEnabled,
                "autoLockTimeoutMinutes" to current.autoLockTimeoutMinutes
            )
            val nextMap = mapOf(
                "autoLockEnabled" to enabled,
                "autoLockTimeoutMinutes" to coercedMinutes
            )
            val diffs = AuditRecorder.computeFieldDiffs(prevMap, nextMap)
            val auditEntry = AuditRecorder.recordInTransaction(
                database = database,
                module = AuditModule.SETTINGS,
                action = AuditActionType.IMPORTANT_SETTINGS_UPDATED,
                recordId = "APP_SETTINGS_AUTOLOCK",
                recordTitle = "Auto-Lock Security",
                previousValue = AuditRecorder.snapshotJson(prevMap),
                newValue = AuditRecorder.snapshotJson(nextMap),
                diffSummary = AuditRecorder.formatDiffSummary(diffs, "Auto-lock settings updated"),
                createdAtMillis = now
            )
            SyncQueueEnqueuer.enqueueAuditHistory(database, auditEntry, now)
        }
        SyncScheduler.enqueueImmediateSync(context)
        Unit
    }

    override suspend fun updateCollectionRules(
        allowFutureCollectionDate: Boolean,
        minFatLimit: Double?,
        maxFatLimit: Double?,
        minSnfLimit: Double?,
        maxSnfLimit: Double?
    ) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        database.withTransaction {
            val current = ensureEntity()
            val updated = current.copy(
                allowFutureCollectionDate = allowFutureCollectionDate,
                minFatLimit = minFatLimit,
                maxFatLimit = maxFatLimit,
                minSnfLimit = minSnfLimit,
                maxSnfLimit = maxSnfLimit,
                updatedAt = now,
                recordVersion = current.recordVersion + 1,
                syncStatus = SyncRecordStatus.PENDING.name,
                syncUuid = current.syncUuid.ifBlank { "SETTINGS_${current.settingId}" }
            )
            settingsDao.upsertSettings(updated)
            SyncQueueEnqueuer.enqueueAppSettings(database, updated, "UPDATE", now)
            activityDao.insertActivity(
                ApplicationActivityEntity(
                    action = "COLLECTION_RULES_UPDATED",
                    description = "Milk collection rules and validation limits updated",
                    createdAt = now
                )
            )
            val prevMap = mapOf(
                "allowFutureCollectionDate" to current.allowFutureCollectionDate,
                "minFatLimit" to current.minFatLimit,
                "maxFatLimit" to current.maxFatLimit,
                "minSnfLimit" to current.minSnfLimit,
                "maxSnfLimit" to current.maxSnfLimit
            )
            val nextMap = mapOf(
                "allowFutureCollectionDate" to allowFutureCollectionDate,
                "minFatLimit" to minFatLimit,
                "maxFatLimit" to maxFatLimit,
                "minSnfLimit" to minSnfLimit,
                "maxSnfLimit" to maxSnfLimit
            )
            val diffs = AuditRecorder.computeFieldDiffs(prevMap, nextMap)
            val auditEntry = AuditRecorder.recordInTransaction(
                database = database,
                module = AuditModule.SETTINGS,
                action = AuditActionType.IMPORTANT_SETTINGS_UPDATED,
                recordId = "APP_SETTINGS_COLLECTION_RULES",
                recordTitle = "Milk Collection Rules",
                previousValue = AuditRecorder.snapshotJson(prevMap),
                newValue = AuditRecorder.snapshotJson(nextMap),
                diffSummary = AuditRecorder.formatDiffSummary(diffs, "Collection rules updated"),
                createdAtMillis = now
            )
            SyncQueueEnqueuer.enqueueAuditHistory(database, auditEntry, now)
        }
        SyncScheduler.enqueueImmediateSync(context)
        Unit
    }

    override suspend fun markLocalDatabaseRefreshed() = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val current = ensureEntity()
        settingsDao.upsertSettings(
            current.copy(lastLocalBackupAt = now, updatedAt = now)
        )
        Unit
    }

    private suspend fun ensureEntity(): AppSettingsEntity {
        val existing = settingsDao.getSettings()
        if (existing != null) return existing
        val now = System.currentTimeMillis()
        val created = AppSettingsEntity(
            settingId = 1L,
            selectedLanguage = AppLanguage.MARATHI.code,
            themeMode = ThemeMode.LIGHT.name,
            autoLockEnabled = true,
            autoLockTimeoutMinutes = 5,
            lastLocalBackupAt = now,
            lastCloudBackupAt = null,
            cloudBackupStatus = null,
            createdAt = now,
            updatedAt = now
        )
        settingsDao.upsertSettings(created)
        return created
    }
}

class DashboardRepositoryImpl(
    private val database: OmkarDairyDatabase
) : DashboardRepository {
    private val statsDao = database.dashboardStatsDao()
    private val activityDao = database.applicationActivityDao()

    override fun observeTodaySummary(): Flow<DashboardCollectionSummary> {
        val today = DateTimeFormatterUtil.todayIsoDate()
        return combine(
            statsDao.observeTodayCollection(today),
            statsDao.observeActiveProducerCount()
        ) { collection, producerCount ->
            DashboardCollectionSummary(
                cowMilkLiters = collection.cowMilkLiters,
                buffaloMilkLiters = collection.buffaloMilkLiters,
                morningLiters = collection.morningLiters,
                eveningLiters = collection.eveningLiters,
                totalProducers = producerCount
            )
        }
    }

    override fun observeRecentActivities(limit: Int): Flow<List<ActivityLogItem>> {
        return activityDao.observeRecentActivities(limit).map { rows ->
            rows.map {
                ActivityLogItem(
                    activityId = it.activityId,
                    action = it.action,
                    description = it.description,
                    createdAt = it.createdAt
                )
            }
        }
    }

    override suspend fun logActivity(action: String, description: String) = withContext(Dispatchers.IO) {
        activityDao.insertActivity(
            ApplicationActivityEntity(
                action = action,
                description = description,
                createdAt = System.currentTimeMillis()
            )
        )
        Unit
    }
}

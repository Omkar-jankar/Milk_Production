package com.omkar.dairy.data.repository

import android.content.Context
import androidx.room.withTransaction
import com.omkar.dairy.data.admin.AdminCloudAuthVerifier
import com.omkar.dairy.data.admin.AdminCloudIdentity
import com.omkar.dairy.data.admin.AdminCloudVerificationResult
import com.omkar.dairy.data.admin.FirebaseAdminCloudAuthVerifier
import com.omkar.dairy.data.audit.AuditRecorder
import com.omkar.dairy.data.entity.AdminAccountEntity
import com.omkar.dairy.data.entity.AdminAuditLogEntity
import com.omkar.dairy.data.entity.AppSettingsEntity
import com.omkar.dairy.data.entity.ApplicationActivityEntity
import com.omkar.dairy.data.entity.DairyProfileEntity
import com.omkar.dairy.data.entity.OwnerAuthMappingEntity
import com.omkar.dairy.data.entity.OwnerEntity
import com.omkar.dairy.data.entity.OwnerSequenceEntity
import com.omkar.dairy.data.entity.OwnerSubscriptionEntity
import com.omkar.dairy.data.local.OmkarDairyDatabase
import com.omkar.dairy.data.local.PasswordHasher
import com.omkar.dairy.data.local.SessionPreferences
import com.omkar.dairy.data.security.SecurityCoordinator
import com.omkar.dairy.data.sync.SyncQueueEnqueuer
import com.omkar.dairy.data.sync.SyncScheduler
import com.omkar.dairy.domain.model.AccountStatus
import com.omkar.dairy.domain.model.AdminAccount
import com.omkar.dairy.domain.model.AdminAuditLogItem
import com.omkar.dairy.domain.model.AdminOverviewStats
import com.omkar.dairy.domain.model.AppLanguage
import com.omkar.dairy.domain.model.AuditActionType
import com.omkar.dairy.domain.model.AuditModule
import com.omkar.dairy.domain.model.AuthError
import com.omkar.dairy.domain.model.CustomerWithAuthAccount
import com.omkar.dairy.domain.model.DairyProfile
import com.omkar.dairy.domain.model.DomainResult
import com.omkar.dairy.domain.model.OwnerAccount
import com.omkar.dairy.domain.model.OwnerFullRecord
import com.omkar.dairy.domain.model.OwnerRegistrationRequest
import com.omkar.dairy.domain.model.OwnerSubscription
import com.omkar.dairy.domain.model.OwnerUpdateRequest
import com.omkar.dairy.domain.model.SessionRole
import com.omkar.dairy.domain.model.SubscriptionPaymentStatus
import com.omkar.dairy.domain.model.SubscriptionPlanType
import com.omkar.dairy.domain.model.SyncRecordStatus
import com.omkar.dairy.domain.model.ThemeMode
import com.omkar.dairy.domain.repository.AdminRepository
import com.omkar.dairy.domain.usecase.ValidationUseCases
import com.omkar.dairy.utils.DateTimeFormatterUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.util.Locale

private const val ADMIN_MAX_FAILED_ATTEMPTS = SecurityCoordinator.MAX_FAILED_LOGIN_ATTEMPTS
private const val ADMIN_LOCKOUT_DURATION_MILLIS = SecurityCoordinator.BASE_LOCKOUT_MILLIS

private fun AdminAccountEntity.toDomain() = AdminAccount(
    adminId = adminId,
    adminCode = adminCode,
    adminName = adminName,
    mobileNumber = mobileNumber,
    email = email,
    lastLoginAt = lastLoginAt,
    createdAt = createdAt,
    updatedAt = updatedAt
)

private fun OwnerSubscriptionEntity.toDomain() = OwnerSubscription(
    subscriptionId = subscriptionId,
    ownerId = ownerId,
    planType = SubscriptionPlanType.fromName(planType),
    validFrom = validFrom,
    validTill = validTill,
    paymentStatus = SubscriptionPaymentStatus.fromName(paymentStatus),
    createdAt = createdAt,
    updatedAt = updatedAt
)

private fun OwnerEntity.toAdminDomainOwner() = OwnerAccount(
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

private fun DairyProfileEntity.toAdminDomainDairy() = DairyProfile(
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

@OptIn(ExperimentalCoroutinesApi::class)
class AdminRepositoryImpl(
    private val database: OmkarDairyDatabase,
    private val sessionPreferences: SessionPreferences,
    private val context: Context? = null,
    private val adminCloudAuthVerifier: AdminCloudAuthVerifier = FirebaseAdminCloudAuthVerifier(context),
    private val ownerCloudAuthGateway: com.omkar.dairy.data.owner.OwnerCloudAuthGateway =
        com.omkar.dairy.data.owner.FirebaseOwnerCloudAuthGateway(null)
) : AdminRepository {

    private val adminDao = database.adminAccountDao()
    private val ownerDao = database.ownerDao()
    private val ownerSequenceDao = database.ownerSequenceDao()
    private val dairyProfileDao = database.dairyProfileDao()
    private val subscriptionDao = database.ownerSubscriptionDao()
    private val authMappingDao = database.ownerAuthMappingDao()
    private val otpChallengeDao = database.ownerOtpChallengeDao()
    private val adminAuditDao = database.adminAuditLogDao()
    private val customerDao = database.customerDao()
    private val customerAuthMappingDao = database.customerAuthMappingDao()
    private val settingsDao = database.appSettingsDao()
    private val activityDao = database.applicationActivityDao()
    private val securityDao = database.phase15SecurityDao()

    override fun observeIsAdminInitialized(): Flow<Boolean> {
        return adminCloudAuthVerifier.observeAdminProvisionedOnServer()
    }

    override suspend fun isAdminInitialized(): Boolean = withContext(Dispatchers.IO) {
        adminCloudAuthVerifier.isAdminProvisionedOnServer()
    }

    override fun observeIsAdminSetupCompleted(): Flow<Boolean> = flowOf(true)

    override suspend fun isAdminSetupCompleted(): Boolean = true

    override suspend fun completeOneTimeAdminSetup(
        userId: String,
        password: String,
        confirmPassword: String,
        setupCode: String
    ): DomainResult<Unit> = withContext(Dispatchers.IO) {
        // Security policy (Spark Plan): public in-app Admin setup is permanently disabled.
        // Initial password setup is performed exclusively via the trusted developer CLI.
        DomainResult.Failure(AuthError.ADMIN_SETUP_ALREADY_LOCKED)
    }

    override fun observeAdminAccount(): Flow<AdminAccount?> {
        return sessionPreferences.sessionStateFlow.flatMapLatest { session ->
            if (session.isLoggedIn && session.role == SessionRole.ADMIN) {
                adminDao.observeAdmin().map { it?.toDomain() }
            } else {
                flowOf(null)
            }
        }
    }

    override suspend fun isActiveAdminSession(): Boolean = withContext(Dispatchers.IO) {
        requireAdminSession() != null
    }

    @Deprecated("Client-side Global Admin provisioning is permanently disabled. Provision exclusively via trusted server-side Admin SDK.")
    override suspend fun initializeGlobalAdmin(
        adminName: String,
        mobileNumber: String,
        email: String?,
        password: String
    ): DomainResult<AdminAccount> = withContext(Dispatchers.IO) {
        // Security policy: the Android client must NEVER create or promote a Global Admin account.
        // Provisioning is restricted exclusively to a trusted server-side Admin SDK process.
        DomainResult.Failure(AuthError.FORBIDDEN_SELF_REGISTRATION)
    }

    private fun matchesCloudIdentity(admin: AdminAccountEntity, identity: AdminCloudIdentity): Boolean {
        val emailMatch = identity.email.isNotBlank() &&
            !admin.email.isNullOrBlank() &&
            admin.email.equals(identity.email, ignoreCase = true)
        val mobileMatch = identity.mobileNumber.isNotBlank() &&
            admin.mobileNumber == identity.mobileNumber
        val codeMatch = identity.adminCode.isNotBlank() &&
            admin.adminCode.equals(identity.adminCode, ignoreCase = true)
        return emailMatch || mobileMatch || codeMatch
    }

    private suspend fun persistVerifiedAdminSession(
        verified: AdminCloudIdentity,
        auditAction: String,
        auditDetails: String
    ): DomainResult<AdminAccount> {
        return try {
            val now = System.currentTimeMillis()
            val (updatedAdmin, registeredSession) = database.withTransaction {
                val existing = adminDao.getAdmin()
                val adminEntity = if (existing != null) {
                    // Preserve existing Admin row, PBKDF2 password hash, and createdAt untouched.
                    val synced = existing.copy(
                        email = existing.email?.takeIf { it.isNotBlank() } ?: verified.email.ifBlank { null },
                        failedAttempts = 0,
                        lockedUntilMillis = null,
                        sessionVersion = verified.serverSessionVersion.coerceAtLeast(existing.sessionVersion),
                        lastLoginAt = now,
                        updatedAt = now
                    )
                    adminDao.updateAdmin(synced)
                    synced
                } else {
                    // Project verified server identity locally with an unguessable random PBKDF2 sentinel.
                    val sentinelHash = PasswordHasher.hashSecret(
                        java.util.UUID.randomUUID().toString() + java.util.UUID.randomUUID().toString()
                    )
                    val normalizedMobile = ValidationUseCases.normalizeMobileNumber(verified.mobileNumber)
                        .takeIf { ValidationUseCases.validateMobileNumber(it) }
                        ?: "9000000000"
                    val projected = AdminAccountEntity(
                        adminId = 1L,
                        singletonGuard = 1,
                        adminCode = verified.adminCode.ifBlank { "ADM-001" },
                        adminName = verified.adminName.ifBlank { "Global Admin" },
                        mobileNumber = normalizedMobile,
                        email = verified.email.ifBlank { null },
                        passwordHash = sentinelHash,
                        failedAttempts = 0,
                        lockedUntilMillis = null,
                        sessionVersion = verified.serverSessionVersion.coerceAtLeast(1L),
                        lastLoginAt = now,
                        createdAt = now,
                        updatedAt = now
                    )
                    adminDao.insertAdmin(projected)
                    projected
                }

                val bucketKeyId = adminEntity.adminCode.ifBlank { adminEntity.mobileNumber }
                SecurityCoordinator.clearLoginRateLimit(database, SessionRole.ADMIN, bucketKeyId)
                adminAuditDao.insertLog(
                    AdminAuditLogEntity(
                        adminId = adminEntity.adminId,
                        actorCode = adminEntity.adminCode,
                        action = auditAction,
                        targetOwnerId = null,
                        targetOwnerCode = null,
                        details = auditDetails,
                        createdAt = now
                    )
                )
                val sess = SecurityCoordinator.registerLoginSession(
                    database = database,
                    sessionPreferences = sessionPreferences,
                    role = SessionRole.ADMIN,
                    actorId = adminEntity.adminId,
                    ownerId = null,
                    dairyId = null,
                    actorLabel = "${adminEntity.adminCode} (${adminEntity.adminName})",
                    sessionVersion = adminEntity.sessionVersion,
                    hadPriorFailures = false,
                    nowMillis = now
                )
                adminEntity to sess
            }

            sessionPreferences.startAdminSession(
                adminId = updatedAdmin.adminId,
                nowMillis = now,
                sessionVersion = updatedAdmin.sessionVersion,
                sessionId = registeredSession.sessionId
            )
            DomainResult.Success(updatedAdmin.toDomain())
        } catch (e: Exception) {
            if (com.example.BuildConfig.DEBUG) {
                com.omkar.dairy.debug.DebugAuthDiagnostics.recordStage(
                    stage = "SESSION_PERSIST",
                    errorCode = "DATABASE_ERROR",
                    exceptionClass = e.javaClass.simpleName,
                    status = "ROOM_OR_KEYSTORE_ERROR"
                )
            }
            DomainResult.Failure(AuthError.DATABASE_ERROR)
        }
    }

    override suspend fun loginAdminWithCredentials(
        userId: String,
        password: String
    ): DomainResult<AdminAccount> = withContext(Dispatchers.IO) {
        val trimmed = userId.trim()
        if (trimmed.isEmpty() || password.isEmpty()) {
            return@withContext DomainResult.Failure(AuthError.INVALID_CREDENTIALS)
        }
        val verified = when (val res = adminCloudAuthVerifier.loginWithCredentials(trimmed, password)) {
            is com.omkar.dairy.data.admin.AdminCredentialLoginResult.Verified -> res.identity
            is com.omkar.dairy.data.admin.AdminCredentialLoginResult.InvalidCredentials -> {
                return@withContext DomainResult.Failure(AuthError.INVALID_CREDENTIALS)
            }
            is com.omkar.dairy.data.admin.AdminCredentialLoginResult.AccountLocked -> {
                return@withContext DomainResult.Failure(AuthError.ACCOUNT_LOCKED)
            }
            is com.omkar.dairy.data.admin.AdminCredentialLoginResult.RateLimited -> {
                return@withContext DomainResult.Failure(AuthError.RATE_LIMITED)
            }
            is com.omkar.dairy.data.admin.AdminCredentialLoginResult.AccountDisabled -> {
                return@withContext DomainResult.Failure(AuthError.ACCOUNT_INACTIVE)
            }
            is com.omkar.dairy.data.admin.AdminCredentialLoginResult.InsufficientPrivileges -> {
                return@withContext DomainResult.Failure(AuthError.UNAUTHORIZED_ADMIN_ACCESS)
            }
            is com.omkar.dairy.data.admin.AdminCredentialLoginResult.ServerError -> {
                return@withContext DomainResult.Failure(AuthError.DATABASE_ERROR)
            }
        }
        persistVerifiedAdminSession(
            verified = verified,
            auditAction = "ADMIN_LOGIN",
            auditDetails = "Global Admin authenticated via server-verified credentials (${verified.adminCode})"
        )
    }

    override suspend fun loginAdminWithVerifiedFirebase(): DomainResult<AdminAccount> =
        withContext(Dispatchers.IO) {
            val verified = when (val res = adminCloudAuthVerifier.verifyCurrentAdmin(forceRefresh = true)) {
                is AdminCloudVerificationResult.Verified -> res.identity
                is AdminCloudVerificationResult.NotProvisioned -> {
                    return@withContext DomainResult.Failure(AuthError.ADMIN_NOT_INITIALIZED)
                }
                is AdminCloudVerificationResult.NotSignedIn,
                is AdminCloudVerificationResult.InsufficientPrivileges,
                is AdminCloudVerificationResult.AccountDisabled -> {
                    return@withContext DomainResult.Failure(AuthError.UNAUTHORIZED_ADMIN_ACCESS)
                }
                is AdminCloudVerificationResult.ServerError -> {
                    return@withContext DomainResult.Failure(AuthError.DATABASE_ERROR)
                }
            }
            persistVerifiedAdminSession(
                verified = verified,
                auditAction = "ADMIN_FIREBASE_LOGIN",
                auditDetails = "Global Admin authenticated via Firebase Auth verified custom claim"
            )
        }

    override suspend fun loginAdmin(
        identifier: String,
        password: String
    ): DomainResult<AdminAccount> = withContext(Dispatchers.IO) {
        val trimmed = identifier.trim()
        if (trimmed.isEmpty() || password.isEmpty()) {
            return@withContext DomainResult.Failure(AuthError.INVALID_CREDENTIALS)
        }

        // Security gate: local Room credentials alone can NEVER authenticate a Global Admin.
        // Require a verified Firebase Auth ID token carrying server-issued Admin custom claims.
        val cloudIdentity = when (val cloudRes = adminCloudAuthVerifier.verifyCurrentAdmin(forceRefresh = true)) {
            is AdminCloudVerificationResult.Verified -> cloudRes.identity
            is AdminCloudVerificationResult.NotProvisioned -> {
                return@withContext DomainResult.Failure(AuthError.ADMIN_NOT_INITIALIZED)
            }
            is AdminCloudVerificationResult.NotSignedIn,
            is AdminCloudVerificationResult.InsufficientPrivileges,
            is AdminCloudVerificationResult.AccountDisabled -> {
                return@withContext DomainResult.Failure(AuthError.UNAUTHORIZED_ADMIN_ACCESS)
            }
            is AdminCloudVerificationResult.ServerError -> {
                return@withContext DomainResult.Failure(AuthError.DATABASE_ERROR)
            }
        }

        try {
            if (adminDao.getAdminCount() == 0) {
                return@withContext DomainResult.Failure(AuthError.ADMIN_NOT_INITIALIZED)
            }
            val normalizedDigits = ValidationUseCases.normalizeMobileNumber(trimmed)
            val admin = adminDao.findByIdentifier(trimmed)
                ?: normalizedDigits.takeIf { it.length == 10 }?.let { adminDao.findByIdentifier(it) }
                ?: return@withContext DomainResult.Failure(AuthError.INVALID_CREDENTIALS)

            if (!matchesCloudIdentity(admin, cloudIdentity)) {
                return@withContext DomainResult.Failure(AuthError.UNAUTHORIZED_ADMIN_ACCESS)
            }

            val now = System.currentTimeMillis()
            val bucketKeyId = admin.adminCode.ifBlank { admin.mobileNumber }
            val bucketLockedUntil = SecurityCoordinator.isLoginCurrentlyLocked(
                database = database,
                role = SessionRole.ADMIN,
                identifier = bucketKeyId,
                nowMillis = now
            )
            val lockedUntil = listOfNotNull(admin.lockedUntilMillis, bucketLockedUntil).maxOrNull()
            if (lockedUntil != null && lockedUntil > now) {
                return@withContext DomainResult.Failure(AuthError.ACCOUNT_LOCKED)
            }

            if (!PasswordHasher.verifySecret(password, admin.passwordHash)) {
                val failureOutcome = database.withTransaction {
                    val outcome = SecurityCoordinator.recordFailedLoginAttempt(
                        database = database,
                        role = SessionRole.ADMIN,
                        identifier = bucketKeyId,
                        dairyId = null,
                        actorLabel = admin.adminCode,
                        nowMillis = now
                    )
                    adminDao.updateAdmin(
                        admin.copy(
                            failedAttempts = if (outcome.shouldLock) 0 else outcome.attemptCount,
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

            val updatedAdmin = admin.copy(
                failedAttempts = 0,
                lockedUntilMillis = null,
                lastLoginAt = now,
                updatedAt = now
            )
            val registeredSession = database.withTransaction {
                adminDao.updateAdmin(updatedAdmin)
                SecurityCoordinator.clearLoginRateLimit(database, SessionRole.ADMIN, bucketKeyId)
                adminAuditDao.insertLog(
                    AdminAuditLogEntity(
                        adminId = updatedAdmin.adminId,
                        actorCode = updatedAdmin.adminCode,
                        action = "ADMIN_LOGIN",
                        targetOwnerId = null,
                        targetOwnerCode = null,
                        details = "Global Admin authenticated successfully",
                        createdAt = now
                    )
                )
                SecurityCoordinator.registerLoginSession(
                    database = database,
                    sessionPreferences = sessionPreferences,
                    role = SessionRole.ADMIN,
                    actorId = updatedAdmin.adminId,
                    ownerId = null,
                    dairyId = null,
                    actorLabel = "${updatedAdmin.adminCode} (${updatedAdmin.adminName})",
                    sessionVersion = updatedAdmin.sessionVersion,
                    hadPriorFailures = admin.failedAttempts > 0,
                    nowMillis = now
                )
            }
            sessionPreferences.startAdminSession(
                adminId = updatedAdmin.adminId,
                nowMillis = now,
                sessionVersion = updatedAdmin.sessionVersion,
                sessionId = registeredSession.sessionId
            )
            DomainResult.Success(updatedAdmin.toDomain())
        } catch (e: Exception) {
            DomainResult.Failure(AuthError.DATABASE_ERROR)
        }
    }

    override suspend fun logoutAdmin(lockedByInactivity: Boolean) = withContext(Dispatchers.IO) {
        val currentSession = sessionPreferences.getSessionState()
        sessionPreferences.clearSession(lockedByInactivity = lockedByInactivity)
        adminCloudAuthVerifier.signOut()
        val now = System.currentTimeMillis()
        if (currentSession.role == SessionRole.ADMIN && currentSession.adminId != null) {
            val admin = adminDao.getAdmin()
            database.withTransaction {
                currentSession.sessionId?.let { sid ->
                    securityDao.revokeSessionById(
                        sessionId = sid,
                        nowMillis = now,
                        reason = if (lockedByInactivity) "Auto-locked due to inactivity" else "Admin signed out"
                    )
                }
                if (admin != null) {
                    adminAuditDao.insertLog(
                        AdminAuditLogEntity(
                            adminId = admin.adminId,
                            actorCode = admin.adminCode,
                            action = if (lockedByInactivity) "ADMIN_AUTO_LOCK" else "ADMIN_LOGOUT",
                            targetOwnerId = null,
                            targetOwnerCode = null,
                            details = if (lockedByInactivity) "Admin session locked due to inactivity" else "Admin signed out",
                            createdAt = now
                        )
                    )
                    AuditRecorder.recordInTransaction(
                        database = database,
                        module = AuditModule.SESSION,
                        action = if (lockedByInactivity) AuditActionType.AUTO_LOCK_TRIGGERED else AuditActionType.SESSION_LOGOUT,
                        recordId = currentSession.sessionId ?: admin.adminCode,
                        recordTitle = admin.adminCode,
                        diffSummary = if (lockedByInactivity) "Admin session auto-locked" else "Admin signed out",
                        performedByOverride = admin.adminCode,
                        createdAtMillis = now
                    )
                }
            }
        }
        Unit
    }

    override fun observeAllOwners(
        searchQuery: String,
        statusFilter: AccountStatus?
    ): Flow<List<OwnerFullRecord>> {
        val cleanQuery = searchQuery.trim().lowercase(Locale.US)
        return sessionPreferences.sessionStateFlow.flatMapLatest { session ->
            if (!session.isLoggedIn || session.role != SessionRole.ADMIN) {
                flowOf(emptyList())
            } else {
                combine(
                    ownerDao.observeAllOwners(),
                    dairyProfileDao.observeAllDairyProfiles(),
                    subscriptionDao.observeAllSubscriptions()
                ) { owners, profiles, subscriptions ->
                    val profileByOwner = profiles.associateBy { it.ownerId }
                    val subByOwner = subscriptions.associateBy { it.ownerId }
                    owners.mapNotNull { entity ->
                        val domainOwner = entity.toAdminDomainOwner()
                        if (statusFilter != null && domainOwner.accountStatus != statusFilter) {
                            return@mapNotNull null
                        }
                        val profile = profileByOwner[entity.ownerId]?.toAdminDomainDairy()
                        if (cleanQuery.isNotEmpty()) {
                            val matches = domainOwner.ownerName.lowercase(Locale.US).contains(cleanQuery) ||
                                domainOwner.mobileNumber.contains(cleanQuery) ||
                                domainOwner.ownerCode.lowercase(Locale.US).contains(cleanQuery) ||
                                domainOwner.tenantDairyId.lowercase(Locale.US).contains(cleanQuery) ||
                                (profile?.dairyName?.lowercase(Locale.US)?.contains(cleanQuery) == true)
                            if (!matches) return@mapNotNull null
                        }
                        OwnerFullRecord(
                            owner = domainOwner,
                            dairyProfile = profile,
                            subscription = subByOwner[entity.ownerId]?.toDomain(),
                            linkedCustomerCount = customerDao.countCustomersForOwner(entity.ownerId),
                            linkedCollectionCount = customerDao.countCollectionsForOwner(entity.ownerId),
                            linkedLedgerTransactionCount = customerDao.countLedgerTransactionsForOwner(entity.ownerId)
                        )
                    }
                }.flowOn(Dispatchers.IO)
            }
        }
    }

    override fun observeAdminOverviewStats(): Flow<AdminOverviewStats> {
        return sessionPreferences.sessionStateFlow.flatMapLatest { session ->
            if (!session.isLoggedIn || session.role != SessionRole.ADMIN) {
                flowOf(AdminOverviewStats())
            } else {
                combine(
                    ownerDao.observeAllOwners(),
                    dairyProfileDao.observeAllDairyProfiles(),
                    customerDao.observeTotalCustomerCount()
                ) { owners, profiles, totalCustomers ->
                    val active = owners.count { it.accountStatus == AccountStatus.ACTIVE.name }
                    val inactive = owners.count { it.accountStatus == AccountStatus.INACTIVE.name }
                    val suspended = owners.count { it.accountStatus == AccountStatus.SUSPENDED.name }
                    val totalCollections = customerDao.countTotalActiveCollections()
                    AdminOverviewStats(
                        totalOwners = owners.size,
                        activeOwners = active,
                        inactiveOwners = inactive,
                        suspendedOwners = suspended,
                        totalDairies = profiles.size,
                        totalCustomersAcrossDairies = totalCustomers,
                        totalCollectionsAcrossDairies = totalCollections
                    )
                }.flowOn(Dispatchers.IO)
            }
        }
    }

    override fun observeAdminAuditLogs(limit: Int): Flow<List<AdminAuditLogItem>> {
        return sessionPreferences.sessionStateFlow.flatMapLatest { session ->
            if (!session.isLoggedIn || session.role != SessionRole.ADMIN) {
                flowOf(emptyList())
            } else {
                adminAuditDao.observeRecentLogs(limit).map { rows ->
                    rows.map { row ->
                        AdminAuditLogItem(
                            auditId = row.auditId,
                            action = row.action,
                            targetOwnerId = row.targetOwnerId,
                            targetOwnerCode = row.targetOwnerCode,
                            details = row.details,
                            performedByAdmin = row.actorCode,
                            createdAt = row.createdAt
                        )
                    }
                }
            }
        }
    }

    override suspend fun getOwnerFullRecord(ownerId: Long): DomainResult<OwnerFullRecord> =
        withContext(Dispatchers.IO) {
            if (requireAdminSession() == null) {
                return@withContext DomainResult.Failure(AuthError.UNAUTHORIZED_ADMIN_ACCESS)
            }
            val owner = ownerDao.getOwnerById(ownerId)
                ?: return@withContext DomainResult.Failure(AuthError.OWNER_NOT_FOUND)
            val profile = dairyProfileDao.getDairyProfileByOwnerId(ownerId)?.toAdminDomainDairy()
            val sub = subscriptionDao.getByOwnerId(ownerId)?.toDomain()
            DomainResult.Success(
                OwnerFullRecord(
                    owner = owner.toAdminDomainOwner(),
                    dairyProfile = profile,
                    subscription = sub,
                    linkedCustomerCount = customerDao.countCustomersForOwner(ownerId),
                    linkedCollectionCount = customerDao.countCollectionsForOwner(ownerId),
                    linkedLedgerTransactionCount = customerDao.countLedgerTransactionsForOwner(ownerId)
                )
            )
        }

    override fun observeCustomersForOwner(ownerId: Long): Flow<List<CustomerWithAuthAccount>> {
        return sessionPreferences.sessionStateFlow.flatMapLatest { session ->
            if (!session.isLoggedIn || session.role != SessionRole.ADMIN) {
                flowOf(emptyList())
            } else {
                combine(
                    customerDao.observeFilteredCustomersByOwner(
                        ownerId = ownerId,
                        query = "",
                        statusFilter = "ALL",
                        milkTypeFilter = "ALL",
                        sortBy = "NAME_ASC",
                        limit = Int.MAX_VALUE
                    ),
                    customerAuthMappingDao.observeByOwnerId(ownerId),
                    dairyProfileDao.observeDairyProfileByOwnerId(ownerId)
                ) { customers, mappings, dairy ->
                    val mappingByCustomer = mappings.associateBy { it.customerId }
                    val dairyName = dairy?.dairyName
                    customers.map { cust ->
                        CustomerWithAuthAccount(
                            customer = cust.toLedgerCustomerDomain(),
                            authAccount = mappingByCustomer[cust.customerId]?.toDomain(),
                            dairyName = dairyName
                        )
                    }
                }.flowOn(Dispatchers.IO)
            }
        }
    }

    override suspend fun previewNextOwnerAndDairyCodes(): Pair<String, String> =
        withContext(Dispatchers.IO) {
            val seq = ownerSequenceDao.getSequence()?.lastNumber ?: 0L
            val maxOwner = ownerDao.getMaxOwnerId()
            var candidateOwner = maxOf(seq, maxOwner) + 1L
            var ownerCode = String.format(Locale.US, "OWN-%05d", candidateOwner)
            while (ownerDao.countByOwnerCode(ownerCode) > 0) {
                candidateOwner++
                ownerCode = String.format(Locale.US, "OWN-%05d", candidateOwner)
            }
            val dairyCount = dairyProfileDao.getDairyProfileCount().toLong()
            val candidateDairy = maxOf(candidateOwner, dairyCount + 1L)
            val dairyCode = String.format(Locale.US, "DRY-%05d", candidateDairy)
            ownerCode to dairyCode
        }

    override suspend fun registerOwner(request: OwnerRegistrationRequest): DomainResult<OwnerFullRecord> =
        withContext(Dispatchers.IO) {
            val admin = requireAdminSession()
                ?: return@withContext DomainResult.Failure(AuthError.UNAUTHORIZED_ADMIN_ACCESS)

            val cleanName = request.ownerName.trim()
            val normalizedMobile = ValidationUseCases.normalizeMobileNumber(request.mobileNumber)
            val cleanAltMobile = request.alternateMobile?.let { ValidationUseCases.normalizeMobileNumber(it) }
                ?.takeIf { it.isNotEmpty() }
            val cleanEmail = request.email?.trim()?.takeIf { it.isNotEmpty() }
            val cleanAddress = request.fullAddress.trim()
            val cleanVillage = request.village.trim()
            val cleanTaluka = request.taluka.trim()
            val cleanDistrict = request.district.trim()
            val cleanState = request.state.trim().ifEmpty { "Maharashtra" }
            val cleanDairyName = request.dairyName.trim()
            val cleanDairyCode = request.dairyCode?.trim()?.takeIf { it.isNotEmpty() }
            val normalizedDairyContact = ValidationUseCases.normalizeMobileNumber(
                request.dairyContactNumber.ifBlank { normalizedMobile }
            )
            val cleanValidFrom = request.validFrom.trim().ifEmpty { DateTimeFormatterUtil.todayIsoDate() }
            val cleanValidTill = if (request.planType == SubscriptionPlanType.LIFETIME) {
                null
            } else {
                request.validTill?.trim()?.takeIf { it.isNotEmpty() }
            }

            if (!ValidationUseCases.validateOwnerName(cleanName) ||
                !ValidationUseCases.validateMobileNumber(normalizedMobile) ||
                (cleanAltMobile != null && !ValidationUseCases.validateMobileNumber(cleanAltMobile)) ||
                !ValidationUseCases.validateOptionalEmail(cleanEmail.orEmpty()) ||
                cleanAddress.isEmpty() ||
                cleanVillage.isEmpty() ||
                cleanTaluka.isEmpty() ||
                cleanDistrict.isEmpty() ||
                cleanState.isEmpty() ||
                cleanDairyName.isEmpty() ||
                !ValidationUseCases.validateMobileNumber(normalizedDairyContact) ||
                !ValidationUseCases.validatePasswordStrength(request.password) ||
                !ValidationUseCases.validateIsoDate(cleanValidFrom) ||
                (cleanValidTill != null && (!ValidationUseCases.validateIsoDate(cleanValidTill) || cleanValidTill < cleanValidFrom))
            ) {
                return@withContext DomainResult.Failure(AuthError.INVALID_INPUT)
            }

            try {
                val now = System.currentTimeMillis()
                val todayIso = DateTimeFormatterUtil.todayIsoDate()
                val passwordHash = PasswordHasher.hashSecret(request.password)
                val initialRecoveryHash = PasswordHasher.hashRecoveryKey(PasswordHasher.generateRecoveryKey())

                val outcome: DomainResult<OwnerFullRecord> = database.withTransaction {
                    if (ownerDao.getOwnerByMobile(normalizedMobile) != null) {
                        return@withTransaction DomainResult.Failure(AuthError.DUPLICATE_MOBILE)
                    }
                    if (!GlobalMobileRegistryHelper.isMobileAvailableForActor(
                            database = database,
                            normalizedMobile = normalizedMobile,
                            targetRole = SessionRole.OWNER,
                            excludeActorId = null
                        )
                    ) {
                        return@withTransaction DomainResult.Failure(AuthError.DUPLICATE_GLOBAL_MOBILE)
                    }

                    val ownerCode = allocateNextUniqueOwnerCodeLocked()
                    val ownerEntity = OwnerEntity(
                        ownerName = cleanName,
                        mobileNumber = normalizedMobile,
                        email = cleanEmail,
                        passwordHash = passwordHash,
                        recoveryKeyHash = initialRecoveryHash,
                        createdAt = now,
                        updatedAt = now,
                        ownerCode = ownerCode,
                        tenantDairyId = "",
                        alternateMobile = cleanAltMobile,
                        fullAddress = cleanAddress,
                        village = cleanVillage,
                        taluka = cleanTaluka,
                        district = cleanDistrict,
                        state = cleanState,
                        registrationDate = todayIso,
                        accountStatus = request.initialStatus.name,
                        createdByAdminId = admin.adminId,
                        failedLoginAttempts = 0,
                        lockedUntilMillis = null,
                        lastLoginAt = null
                    )
                    val newOwnerId = ownerDao.insertOwner(ownerEntity)

                    val draftProfile = DairyProfileEntity(
                        dairyId = 0L,
                        ownerId = newOwnerId,
                        dairyName = cleanDairyName,
                        dairyCode = cleanDairyCode,
                        ownerName = cleanName,
                        mobileNumber = normalizedMobile,
                        address = cleanAddress,
                        village = cleanVillage,
                        taluka = cleanTaluka,
                        district = cleanDistrict,
                        state = cleanState,
                        logoPath = null,
                        createdAt = now,
                        updatedAt = now,
                        recordVersion = 1,
                        syncStatus = SyncRecordStatus.PENDING.name,
                        syncUuid = SyncQueueEnqueuer.newSyncUuid("DAIRY"),
                        tenantDairyCode = "",
                        contactNumber = normalizedDairyContact
                    )
                    val newDairyId = dairyProfileDao.upsertDairyProfile(draftProfile)
                    val tenantDairyId = String.format(Locale.US, "DRY-%05d", newDairyId)

                    val finalOwner = ownerEntity.copy(
                        ownerId = newOwnerId,
                        tenantDairyId = tenantDairyId
                    )
                    ownerDao.updateOwner(finalOwner)

                    val finalDairy = draftProfile.copy(
                        dairyId = newDairyId,
                        tenantDairyCode = tenantDairyId
                    )
                    dairyProfileDao.upsertDairyProfile(finalDairy)

                    val subEntity = OwnerSubscriptionEntity(
                        ownerId = newOwnerId,
                        planType = request.planType.name,
                        validFrom = cleanValidFrom,
                        validTill = cleanValidTill,
                        paymentStatus = request.paymentStatus.name,
                        createdAt = now,
                        updatedAt = now
                    )
                    val subId = subscriptionDao.upsertSubscription(subEntity)

                    authMappingDao.upsertMapping(
                        OwnerAuthMappingEntity(
                            ownerId = newOwnerId,
                            ownerCode = ownerCode,
                            dairyId = newDairyId,
                            tenantDairyId = tenantDairyId,
                            mobileNumber = normalizedMobile,
                            accountStatus = request.initialStatus.name,
                            updatedAt = now
                        )
                    )
                    GlobalMobileRegistryHelper.claimMobile(
                        database = database,
                        normalizedMobile = normalizedMobile,
                        ownerRole = SessionRole.OWNER,
                        actorId = newOwnerId,
                        ownerId = newOwnerId,
                        dairyId = newDairyId,
                        nowMillis = now
                    )

                    if (settingsDao.getSettings() == null) {
                        settingsDao.upsertSettings(
                            AppSettingsEntity(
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
                        )
                    }

                    adminAuditDao.insertLog(
                        AdminAuditLogEntity(
                            adminId = admin.adminId,
                            actorCode = admin.adminCode,
                            action = "OWNER_REGISTERED",
                            targetOwnerId = newOwnerId,
                            targetOwnerCode = ownerCode,
                            details = "Registered owner $ownerCode ($cleanName, $normalizedMobile) for dairy $tenantDairyId ($cleanDairyName) [${request.initialStatus.name}]",
                            createdAt = now
                        )
                    )
                    activityDao.insertActivity(
                        ApplicationActivityEntity(
                            action = "OWNER_REGISTERED",
                            description = "Admin registered owner $ownerCode ($cleanDairyName)",
                            createdAt = now
                        )
                    )
                    SyncQueueEnqueuer.enqueueDairyProfile(database, finalDairy, "CREATE", now)

                    DomainResult.Success(
                        OwnerFullRecord(
                            owner = finalOwner.toAdminDomainOwner(),
                            dairyProfile = finalDairy.toAdminDomainDairy(),
                            subscription = subEntity.copy(subscriptionId = subId).toDomain(),
                            linkedCustomerCount = 0,
                            linkedCollectionCount = 0,
                            linkedLedgerTransactionCount = 0
                        )
                    )
                }

                if (outcome is DomainResult.Success) {
                    val created = outcome.data
                    val authEmail = com.omkar.dairy.data.owner.OwnerCloudIdentifierUtil.syntheticAuthEmail(
                        created.owner.ownerCode
                    )
                    if (ownerCloudAuthGateway.isConfigured()) {
                        val cloudProfile = com.omkar.dairy.data.owner.CloudOwnerProfile(
                            ownerUid = "",
                            ownerCode = created.owner.ownerCode,
                            tenantDairyId = created.owner.tenantDairyId,
                            authEmail = authEmail,
                            ownerName = created.owner.ownerName,
                            mobileNumber = created.owner.mobileNumber,
                            alternateMobile = created.owner.alternateMobile,
                            email = created.owner.email,
                            fullAddress = created.owner.fullAddress.orEmpty(),
                            village = created.owner.village,
                            taluka = created.owner.taluka,
                            district = created.owner.district,
                            state = created.owner.state,
                            registrationDate = created.owner.registrationDate,
                            accountStatus = created.owner.accountStatus,
                            sessionVersion = 1L,
                            dairyName = created.dairyProfile?.dairyName.orEmpty(),
                            dairyCode = created.dairyProfile?.dairyCode,
                            dairyContactNumber = created.dairyProfile?.contactNumber.orEmpty(),
                            planType = created.subscription?.planType?.name ?: request.planType.name,
                            validFrom = created.subscription?.validFrom ?: cleanValidFrom,
                            validTill = created.subscription?.validTill,
                            paymentStatus = created.subscription?.paymentStatus?.name ?: request.paymentStatus.name,
                            updatedAtMillis = now
                        )
                        val provisionRes = ownerCloudAuthGateway.provisionOwnerAccount(
                            profile = cloudProfile,
                            initialPassword = request.password
                        )
                        when (provisionRes) {
                            is com.omkar.dairy.data.owner.OwnerCloudProvisionResult.Provisioned -> {
                                database.withTransaction {
                                    ownerDao.getOwnerById(created.owner.ownerId)?.let { localOwner ->
                                        ownerDao.updateOwner(
                                            localOwner.copy(
                                                firebaseUid = provisionRes.firebaseUid,
                                                authEmail = provisionRes.authEmail,
                                                updatedAt = System.currentTimeMillis()
                                            )
                                        )
                                    }
                                    authMappingDao.getByOwnerId(created.owner.ownerId)?.let { mapping ->
                                        authMappingDao.upsertMapping(
                                            mapping.copy(
                                                firebaseUid = provisionRes.firebaseUid,
                                                updatedAt = System.currentTimeMillis()
                                            )
                                        )
                                    }
                                }
                            }
                            is com.omkar.dairy.data.owner.OwnerCloudProvisionResult.AlreadyExists -> {
                                android.util.Log.w("AdminOwnerProvision", "Cloud login already exists for ${created.owner.ownerCode}; manual reconciliation may be needed.")
                            }
                            is com.omkar.dairy.data.owner.OwnerCloudProvisionResult.Failed -> {
                                val detail = if (provisionRes.authCreated) {
                                    "Partial cloud provisioning for ${created.owner.ownerCode}: Auth account retained safely, Firestore profile write pending (${provisionRes.reason.take(64)})"
                                } else {
                                    "Cloud provisioning deferred for ${created.owner.ownerCode}: ${provisionRes.reason.take(64)}"
                                }
                                android.util.Log.w("AdminOwnerProvision", detail)
                                runCatching {
                                    adminAuditDao.insertLog(
                                        AdminAuditLogEntity(
                                            adminId = admin.adminId,
                                            actorCode = admin.adminCode,
                                            action = if (provisionRes.authCreated) "OWNER_CLOUD_PROVISION_PARTIAL" else "OWNER_CLOUD_PROVISION_FAILED",
                                            targetOwnerId = created.owner.ownerId,
                                            targetOwnerCode = created.owner.ownerCode,
                                            details = detail,
                                            createdAt = System.currentTimeMillis()
                                        )
                                    )
                                }
                            }
                        }
                    }
                    SyncScheduler.enqueueImmediateSync(context)
                }
                outcome
            } catch (e: Exception) {
                DomainResult.Failure(AuthError.DATABASE_ERROR)
            }
        }

    override suspend fun updateOwner(request: OwnerUpdateRequest): DomainResult<OwnerFullRecord> =
        withContext(Dispatchers.IO) {
            val admin = requireAdminSession()
                ?: return@withContext DomainResult.Failure(AuthError.UNAUTHORIZED_ADMIN_ACCESS)

            val cleanName = request.ownerName.trim()
            val normalizedMobile = ValidationUseCases.normalizeMobileNumber(request.mobileNumber)
            val cleanAltMobile = request.alternateMobile?.let { ValidationUseCases.normalizeMobileNumber(it) }
                ?.takeIf { it.isNotEmpty() }
            val cleanEmail = request.email?.trim()?.takeIf { it.isNotEmpty() }
            val cleanAddress = request.fullAddress.trim()
            val cleanVillage = request.village.trim()
            val cleanTaluka = request.taluka.trim()
            val cleanDistrict = request.district.trim()
            val cleanState = request.state.trim().ifEmpty { "Maharashtra" }
            val cleanDairyName = request.dairyName.trim()
            val cleanDairyCode = request.dairyCode?.trim()?.takeIf { it.isNotEmpty() }
            val normalizedDairyContact = ValidationUseCases.normalizeMobileNumber(
                request.dairyContactNumber.ifBlank { normalizedMobile }
            )
            val cleanValidFrom = request.validFrom.trim().ifEmpty { DateTimeFormatterUtil.todayIsoDate() }
            val cleanValidTill = if (request.planType == SubscriptionPlanType.LIFETIME) {
                null
            } else {
                request.validTill?.trim()?.takeIf { it.isNotEmpty() }
            }

            if (!ValidationUseCases.validateOwnerName(cleanName) ||
                !ValidationUseCases.validateMobileNumber(normalizedMobile) ||
                (cleanAltMobile != null && !ValidationUseCases.validateMobileNumber(cleanAltMobile)) ||
                !ValidationUseCases.validateOptionalEmail(cleanEmail.orEmpty()) ||
                cleanAddress.isEmpty() ||
                cleanVillage.isEmpty() ||
                cleanTaluka.isEmpty() ||
                cleanDistrict.isEmpty() ||
                cleanState.isEmpty() ||
                cleanDairyName.isEmpty() ||
                !ValidationUseCases.validateMobileNumber(normalizedDairyContact) ||
                !ValidationUseCases.validateIsoDate(cleanValidFrom) ||
                (cleanValidTill != null && (!ValidationUseCases.validateIsoDate(cleanValidTill) || cleanValidTill < cleanValidFrom))
            ) {
                return@withContext DomainResult.Failure(AuthError.INVALID_INPUT)
            }

            try {
                val now = System.currentTimeMillis()
                var previousMobileNumber: String? = null
                val outcome = database.withTransaction {
                    val existingOwner = ownerDao.getOwnerById(request.ownerId)
                        ?: return@withTransaction DomainResult.Failure(AuthError.OWNER_NOT_FOUND)
                    previousMobileNumber = existingOwner.mobileNumber
                    if (!GlobalMobileRegistryHelper.isMobileAvailableForActor(
                            database = database,
                            normalizedMobile = normalizedMobile,
                            targetRole = SessionRole.OWNER,
                            excludeActorId = request.ownerId
                        )
                    ) {
                        return@withTransaction DomainResult.Failure(AuthError.DUPLICATE_GLOBAL_MOBILE)
                    }

                    val existingDairy = dairyProfileDao.getDairyProfileByOwnerId(request.ownerId)
                    val resolvedOwnerCode = existingOwner.ownerCode.ifBlank {
                        String.format(Locale.US, "OWN-%05d", existingOwner.ownerId)
                    }

                    val updatedDairyDraft = if (existingDairy != null) {
                        existingDairy.copy(
                            dairyName = cleanDairyName,
                            dairyCode = cleanDairyCode,
                            ownerName = cleanName,
                            mobileNumber = normalizedMobile,
                            address = cleanAddress,
                            village = cleanVillage,
                            taluka = cleanTaluka,
                            district = cleanDistrict,
                            state = cleanState,
                            updatedAt = now,
                            recordVersion = existingDairy.recordVersion + 1,
                            syncStatus = SyncRecordStatus.PENDING.name,
                            syncUuid = existingDairy.syncUuid.ifBlank { SyncQueueEnqueuer.newSyncUuid("DAIRY") },
                            contactNumber = normalizedDairyContact
                        )
                    } else {
                        DairyProfileEntity(
                            dairyId = 0L,
                            ownerId = existingOwner.ownerId,
                            dairyName = cleanDairyName,
                            dairyCode = cleanDairyCode,
                            ownerName = cleanName,
                            mobileNumber = normalizedMobile,
                            address = cleanAddress,
                            village = cleanVillage,
                            taluka = cleanTaluka,
                            district = cleanDistrict,
                            state = cleanState,
                            createdAt = now,
                            updatedAt = now,
                            recordVersion = 1,
                            syncStatus = SyncRecordStatus.PENDING.name,
                            syncUuid = SyncQueueEnqueuer.newSyncUuid("DAIRY"),
                            tenantDairyCode = "",
                            contactNumber = normalizedDairyContact
                        )
                    }
                    val savedDairyId = if (existingDairy != null) {
                        dairyProfileDao.upsertDairyProfile(updatedDairyDraft)
                        existingDairy.dairyId
                    } else {
                        dairyProfileDao.upsertDairyProfile(updatedDairyDraft)
                    }
                    val tenantDairyId = existingOwner.tenantDairyId.ifBlank {
                        String.format(Locale.US, "DRY-%05d", savedDairyId)
                    }
                    val finalDairy = updatedDairyDraft.copy(
                        dairyId = savedDairyId,
                        tenantDairyCode = tenantDairyId
                    )
                    dairyProfileDao.upsertDairyProfile(finalDairy)

                    val clearLockout = request.accountStatus == AccountStatus.ACTIVE
                    val updatedOwner = existingOwner.copy(
                        ownerName = cleanName,
                        mobileNumber = normalizedMobile,
                        email = cleanEmail,
                        updatedAt = now,
                        ownerCode = resolvedOwnerCode,
                        tenantDairyId = tenantDairyId,
                        alternateMobile = cleanAltMobile,
                        fullAddress = cleanAddress,
                        village = cleanVillage,
                        taluka = cleanTaluka,
                        district = cleanDistrict,
                        state = cleanState,
                        accountStatus = request.accountStatus.name,
                        failedLoginAttempts = if (clearLockout) 0 else existingOwner.failedLoginAttempts,
                        lockedUntilMillis = if (clearLockout) null else existingOwner.lockedUntilMillis
                    )
                    ownerDao.updateOwner(updatedOwner)

                    val existingSub = subscriptionDao.getByOwnerId(existingOwner.ownerId)
                    val subEntity = OwnerSubscriptionEntity(
                        subscriptionId = existingSub?.subscriptionId ?: 0L,
                        ownerId = existingOwner.ownerId,
                        planType = request.planType.name,
                        validFrom = cleanValidFrom,
                        validTill = cleanValidTill,
                        paymentStatus = request.paymentStatus.name,
                        createdAt = existingSub?.createdAt ?: now,
                        updatedAt = now
                    )
                    val subId = subscriptionDao.upsertSubscription(subEntity)

                    val existingMapping = authMappingDao.getByOwnerId(existingOwner.ownerId)
                    authMappingDao.upsertMapping(
                        OwnerAuthMappingEntity(
                            mappingId = existingMapping?.mappingId ?: 0L,
                            ownerId = existingOwner.ownerId,
                            ownerCode = resolvedOwnerCode,
                            dairyId = savedDairyId,
                            tenantDairyId = tenantDairyId,
                            mobileNumber = normalizedMobile,
                            accountStatus = request.accountStatus.name,
                            firebaseUid = existingMapping?.firebaseUid ?: existingOwner.firebaseUid,
                            updatedAt = now
                        )
                    )
                    GlobalMobileRegistryHelper.claimMobile(
                        database = database,
                        normalizedMobile = normalizedMobile,
                        ownerRole = SessionRole.OWNER,
                        actorId = existingOwner.ownerId,
                        ownerId = existingOwner.ownerId,
                        dairyId = savedDairyId,
                        nowMillis = now
                    )
                    customerAuthMappingDao.updateDairyNameForOwner(
                        ownerId = existingOwner.ownerId,
                        dairyName = cleanDairyName,
                        updatedAt = now
                    )

                    adminAuditDao.insertLog(
                        AdminAuditLogEntity(
                            adminId = admin.adminId,
                            actorCode = admin.adminCode,
                            action = "OWNER_UPDATED",
                            targetOwnerId = existingOwner.ownerId,
                            targetOwnerCode = resolvedOwnerCode,
                            details = "Updated owner $resolvedOwnerCode ($cleanName, $normalizedMobile, $cleanDairyName, ${request.accountStatus.name})",
                            createdAt = now
                        )
                    )
                    SyncQueueEnqueuer.enqueueDairyProfile(database, finalDairy, "UPDATE", now)

                    DomainResult.Success(
                        OwnerFullRecord(
                            owner = updatedOwner.toAdminDomainOwner(),
                            dairyProfile = finalDairy.toAdminDomainDairy(),
                            subscription = subEntity.copy(subscriptionId = subId).toDomain(),
                            linkedCustomerCount = customerDao.countCustomersForOwner(existingOwner.ownerId),
                            linkedCollectionCount = customerDao.countCollectionsForOwner(existingOwner.ownerId),
                            linkedLedgerTransactionCount = customerDao.countLedgerTransactionsForOwner(existingOwner.ownerId)
                        )
                    )
                }
                if (outcome is DomainResult.Success) {
                    val updated = outcome.data
                    val localOwner = ownerDao.getOwnerById(updated.owner.ownerId)
                    val uid = localOwner?.firebaseUid
                    if (ownerCloudAuthGateway.isConfigured() && !uid.isNullOrBlank()) {
                        val cloudProfile = com.omkar.dairy.data.owner.CloudOwnerProfile(
                            ownerUid = uid,
                            ownerCode = updated.owner.ownerCode,
                            tenantDairyId = updated.owner.tenantDairyId,
                            authEmail = localOwner.authEmail
                                ?: com.omkar.dairy.data.owner.OwnerCloudIdentifierUtil.syntheticAuthEmail(updated.owner.ownerCode),
                            ownerName = updated.owner.ownerName,
                            mobileNumber = updated.owner.mobileNumber,
                            alternateMobile = updated.owner.alternateMobile,
                            email = updated.owner.email,
                            fullAddress = updated.owner.fullAddress.orEmpty(),
                            village = updated.owner.village,
                            taluka = updated.owner.taluka,
                            district = updated.owner.district,
                            state = updated.owner.state,
                            registrationDate = updated.owner.registrationDate,
                            accountStatus = updated.owner.accountStatus,
                            sessionVersion = localOwner.sessionVersion,
                            dairyName = updated.dairyProfile?.dairyName.orEmpty(),
                            dairyCode = updated.dairyProfile?.dairyCode,
                            dairyContactNumber = updated.dairyProfile?.contactNumber.orEmpty(),
                            planType = updated.subscription?.planType?.name ?: request.planType.name,
                            validFrom = updated.subscription?.validFrom ?: cleanValidFrom,
                            validTill = updated.subscription?.validTill,
                            paymentStatus = updated.subscription?.paymentStatus?.name ?: request.paymentStatus.name,
                            updatedAtMillis = now
                        )
                        val prevNormalized = previousMobileNumber
                            ?.trim()
                            ?.takeIf { it.isNotBlank() }
                            ?.let { ValidationUseCases.normalizeMobileNumber(it) }
                        ownerCloudAuthGateway.syncOwnerProfileByAdmin(
                            profile = cloudProfile,
                            previousMobileNumber = prevNormalized?.takeIf { it != normalizedMobile }
                        )
                    }
                    SyncScheduler.enqueueImmediateSync(context)
                }
                outcome
            } catch (e: Exception) {
                DomainResult.Failure(AuthError.DATABASE_ERROR)
            }
        }

    override suspend fun setOwnerAccountStatus(
        ownerId: Long,
        newStatus: AccountStatus,
        reason: String?
    ): DomainResult<Unit> = withContext(Dispatchers.IO) {
        val admin = requireAdminSession()
            ?: return@withContext DomainResult.Failure(AuthError.UNAUTHORIZED_ADMIN_ACCESS)

        try {
            val now = System.currentTimeMillis()
            val outcome = database.withTransaction {
                val owner = ownerDao.getOwnerById(ownerId)
                    ?: return@withTransaction DomainResult.Failure(AuthError.OWNER_NOT_FOUND)
                val ownerCode = owner.ownerCode.ifBlank { String.format(Locale.US, "OWN-%05d", owner.ownerId) }
                val updated = owner.copy(
                    accountStatus = newStatus.name,
                    failedLoginAttempts = if (newStatus == AccountStatus.ACTIVE) 0 else owner.failedLoginAttempts,
                    lockedUntilMillis = if (newStatus == AccountStatus.ACTIVE) null else owner.lockedUntilMillis,
                    updatedAt = now
                )
                ownerDao.updateOwner(updated)

                authMappingDao.getByOwnerId(ownerId)?.let { mapping ->
                    authMappingDao.upsertMapping(
                        mapping.copy(accountStatus = newStatus.name, updatedAt = now)
                    )
                }
                if (newStatus != AccountStatus.ACTIVE) {
                    securityDao.revokeAllSessionsForActor(
                        actorRole = SessionRole.OWNER.name,
                        actorId = ownerId,
                        nowMillis = now,
                        reason = "Owner account set to ${newStatus.name} by Admin"
                    )
                }

                val cleanReason = reason?.trim()?.takeIf { it.isNotEmpty() }
                val details = buildString {
                    append("Changed status of $ownerCode (${owner.ownerName}) from ${owner.accountStatus} to ${newStatus.name}")
                    if (cleanReason != null) append(" — Reason: $cleanReason")
                }
                adminAuditDao.insertLog(
                    AdminAuditLogEntity(
                        adminId = admin.adminId,
                        actorCode = admin.adminCode,
                        action = "OWNER_STATUS_CHANGED",
                        targetOwnerId = ownerId,
                        targetOwnerCode = ownerCode,
                        details = details,
                        createdAt = now
                    )
                )
                DomainResult.Success(Unit)
            }
            if (outcome is DomainResult.Success && ownerCloudAuthGateway.isConfigured()) {
                val localOwner = ownerDao.getOwnerById(ownerId)
                val uid = localOwner?.firebaseUid
                if (localOwner != null && !uid.isNullOrBlank()) {
                    ownerCloudAuthGateway.updateOwnerStatusByAdmin(
                        ownerUid = uid,
                        ownerCode = localOwner.ownerCode.ifBlank { String.format(Locale.US, "OWN-%05d", localOwner.ownerId) },
                        tenantDairyId = localOwner.tenantDairyId,
                        mobileNumber = localOwner.mobileNumber,
                        newStatus = newStatus,
                        reason = reason
                    )
                }
            }
            outcome
        } catch (e: Exception) {
            DomainResult.Failure(AuthError.DATABASE_ERROR)
        }
    }

    override suspend fun resetOwnerPasswordByAdmin(
        ownerId: Long,
        newPassword: String
    ): DomainResult<Unit> = withContext(Dispatchers.IO) {
        val admin = requireAdminSession()
            ?: return@withContext DomainResult.Failure(AuthError.UNAUTHORIZED_ADMIN_ACCESS)

        if (!ValidationUseCases.validatePasswordStrength(newPassword)) {
            return@withContext DomainResult.Failure(AuthError.INVALID_INPUT)
        }

        try {
            val now = System.currentTimeMillis()
            val passwordHash = PasswordHasher.hashSecret(newPassword)
            val outcome = database.withTransaction {
                val owner = ownerDao.getOwnerById(ownerId)
                    ?: return@withTransaction DomainResult.Failure(AuthError.OWNER_NOT_FOUND)
                val ownerCode = owner.ownerCode.ifBlank { String.format(Locale.US, "OWN-%05d", owner.ownerId) }
                ownerDao.updateOwner(
                    owner.copy(
                        passwordHash = passwordHash,
                        failedLoginAttempts = 0,
                        lockedUntilMillis = null,
                        sessionVersion = owner.sessionVersion + 1L,
                        updatedAt = now
                    )
                )
                otpChallengeDao.invalidateActiveChallengesForOwner(ownerId)
                SecurityCoordinator.clearLoginRateLimit(database, SessionRole.OWNER, owner.mobileNumber)
                securityDao.revokeAllSessionsForActor(
                    actorRole = SessionRole.OWNER.name,
                    actorId = ownerId,
                    nowMillis = now,
                    reason = "Owner password reset by Admin"
                )
                adminAuditDao.insertLog(
                    AdminAuditLogEntity(
                        adminId = admin.adminId,
                        actorCode = admin.adminCode,
                        action = "OWNER_PASSWORD_RESET_BY_ADMIN",
                        targetOwnerId = ownerId,
                        targetOwnerCode = ownerCode,
                        details = "Admin reset login password for owner $ownerCode (${owner.ownerName})",
                        createdAt = now
                    )
                )
                AuditRecorder.recordInTransaction(
                    database = database,
                    module = AuditModule.SECURITY,
                    action = AuditActionType.PASSWORD_CHANGED,
                    recordId = ownerCode,
                    recordTitle = owner.ownerName,
                    diffSummary = "Owner password reset by Admin (all sessions invalidated)",
                    performedByOverride = admin.adminCode,
                    createdAtMillis = now
                )
                DomainResult.Success(Unit)
            }
            if (outcome is DomainResult.Success && ownerCloudAuthGateway.isConfigured()) {
                val localOwner = ownerDao.getOwnerById(ownerId)
                val uid = localOwner?.firebaseUid
                if (localOwner != null && !uid.isNullOrBlank()) {
                    ownerCloudAuthGateway.recordAdminPasswordResetNotice(
                        ownerUid = uid,
                        tenantDairyId = localOwner.tenantDairyId,
                        ownerEmail = localOwner.email,
                        newSessionVersion = localOwner.sessionVersion
                    )
                }
            }
            outcome
        } catch (e: Exception) {
            DomainResult.Failure(AuthError.DATABASE_ERROR)
        }
    }

    override suspend fun deleteOwnerIfNoDependencies(
        ownerId: Long,
        reason: String
    ): DomainResult<Unit> = withContext(Dispatchers.IO) {
        val admin = requireAdminSession()
            ?: return@withContext DomainResult.Failure(AuthError.UNAUTHORIZED_ADMIN_ACCESS)

        val cleanReason = reason.trim()
        if (cleanReason.isEmpty()) {
            return@withContext DomainResult.Failure(AuthError.INVALID_INPUT)
        }

        try {
            val now = System.currentTimeMillis()
            database.withTransaction {
                val owner = ownerDao.getOwnerById(ownerId)
                    ?: return@withTransaction DomainResult.Failure(AuthError.OWNER_NOT_FOUND)
                val ownerCode = owner.ownerCode.ifBlank { String.format(Locale.US, "OWN-%05d", owner.ownerId) }

                val totalDeps = customerDao.countAllCustomersIncludingDeletedForOwner(ownerId) +
                    customerDao.countCollectionsForOwner(ownerId) +
                    customerDao.countLedgerTransactionsForOwner(ownerId)
                if (totalDeps > 0) {
                    return@withTransaction DomainResult.Failure(AuthError.CANNOT_DELETE_HAS_DEPENDENCIES)
                }

                otpChallengeDao.deleteByOwnerId(ownerId)
                authMappingDao.deleteByOwnerId(ownerId)
                subscriptionDao.deleteByOwnerId(ownerId)
                dairyProfileDao.deleteByOwnerId(ownerId)
                GlobalMobileRegistryHelper.releaseActorMobile(database, SessionRole.OWNER, ownerId)
                ownerDao.deleteOwnerById(ownerId)

                adminAuditDao.insertLog(
                    AdminAuditLogEntity(
                        adminId = admin.adminId,
                        actorCode = admin.adminCode,
                        action = "OWNER_DELETED",
                        targetOwnerId = ownerId,
                        targetOwnerCode = ownerCode,
                        details = "Deleted owner $ownerCode (${owner.ownerName}) with zero dependencies — Reason: $cleanReason",
                        createdAt = now
                    )
                )
                DomainResult.Success(Unit)
            }
        } catch (e: Exception) {
            DomainResult.Failure(AuthError.DATABASE_ERROR)
        }
    }

    private suspend fun requireAdminSession(): AdminAccountEntity? {
        val session = sessionPreferences.getSessionState()
        if (!session.isLoggedIn || session.role != SessionRole.ADMIN || session.adminId == null) {
            return null
        }
        val admin = adminDao.getAdmin() ?: return null
        if (admin.adminId != session.adminId) return null
        if (session.sessionVersion > 0L && admin.sessionVersion != session.sessionVersion) {
            return null
        }
        val sid = session.sessionId
        if (!sid.isNullOrBlank()) {
            val tracked = securityDao.getSessionById(sid)
            if (tracked != null) {
                val now = System.currentTimeMillis()
                if (tracked.isRevoked ||
                    tracked.expiresAtMillis <= now ||
                    tracked.actorRole != SessionRole.ADMIN.name ||
                    tracked.actorId != admin.adminId ||
                    tracked.sessionVersion != admin.sessionVersion
                ) {
                    return null
                }
            }
        }
        val cloudCheck = adminCloudAuthVerifier.verifyCurrentAdmin(forceRefresh = false)
        if (cloudCheck !is AdminCloudVerificationResult.Verified) {
            return null
        }
        if (!matchesCloudIdentity(admin, cloudCheck.identity)) {
            return null
        }
        return admin
    }

    private suspend fun allocateNextUniqueOwnerCodeLocked(): String {
        val seq = ownerSequenceDao.getSequence()?.lastNumber ?: 0L
        val maxId = ownerDao.getMaxOwnerId()
        var nextNum = maxOf(seq, maxId) + 1L
        var code = String.format(Locale.US, "OWN-%05d", nextNum)
        while (ownerDao.countByOwnerCode(code) > 0) {
            nextNum++
            code = String.format(Locale.US, "OWN-%05d", nextNum)
        }
        ownerSequenceDao.upsertSequence(OwnerSequenceEntity(seqId = 1L, lastNumber = nextNum))
        return code
    }

    override suspend fun changeAdminPassword(
        currentPassword: String,
        newPassword: String
    ): DomainResult<Unit> = withContext(Dispatchers.IO) {
        val admin = requireAdminSession()
            ?: return@withContext DomainResult.Failure(AuthError.UNAUTHORIZED_ADMIN_ACCESS)
        if (!ValidationUseCases.validatePasswordStrength(newPassword)) {
            return@withContext DomainResult.Failure(AuthError.INVALID_INPUT)
        }
        if (!PasswordHasher.verifySecret(currentPassword, admin.passwordHash)) {
            return@withContext DomainResult.Failure(AuthError.WRONG_CURRENT_PASSWORD)
        }
        try {
            val now = System.currentTimeMillis()
            val currentSession = sessionPreferences.getSessionState()
            val keepSid = currentSession.sessionId ?: ""
            val nextVersion = admin.sessionVersion + 1L
            val newHash = PasswordHasher.hashSecret(newPassword)

            database.withTransaction {
                adminDao.updateAdmin(
                    admin.copy(
                        passwordHash = newHash,
                        failedAttempts = 0,
                        lockedUntilMillis = null,
                        sessionVersion = nextVersion,
                        updatedAt = now
                    )
                )
                securityDao.revokeOtherSessionsForActor(
                    actorRole = SessionRole.ADMIN.name,
                    actorId = admin.adminId,
                    keepSessionId = keepSid,
                    nowMillis = now,
                    reason = "Admin password changed"
                )
                if (keepSid.isNotBlank()) {
                    securityDao.getSessionById(keepSid)?.let { cur ->
                        securityDao.upsertSession(cur.copy(sessionVersion = nextVersion, lastActiveAtMillis = now))
                    }
                }
                adminAuditDao.insertLog(
                    AdminAuditLogEntity(
                        adminId = admin.adminId,
                        actorCode = admin.adminCode,
                        action = "ADMIN_PASSWORD_CHANGED",
                        targetOwnerId = null,
                        targetOwnerCode = null,
                        details = "Global Admin changed password; older sessions invalidated.",
                        createdAt = now
                    )
                )
                AuditRecorder.recordInTransaction(
                    database = database,
                    module = AuditModule.SECURITY,
                    action = AuditActionType.PASSWORD_CHANGED,
                    recordId = admin.adminCode,
                    recordTitle = admin.adminName,
                    diffSummary = "Admin password changed (other sessions revoked)",
                    performedByOverride = admin.adminCode,
                    createdAtMillis = now
                )
            }
            sessionPreferences.updateSessionVersion(nextVersion)
            DomainResult.Success(Unit)
        } catch (e: Exception) {
            DomainResult.Failure(AuthError.DATABASE_ERROR)
        }
    }
}

package com.omkar.dairy.data.repository

import android.content.Context
import androidx.room.withTransaction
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
import com.omkar.dairy.data.sync.SyncQueueEnqueuer
import com.omkar.dairy.data.sync.SyncScheduler
import com.omkar.dairy.domain.model.AccountStatus
import com.omkar.dairy.domain.model.AdminAccount
import com.omkar.dairy.domain.model.AdminAuditLogItem
import com.omkar.dairy.domain.model.AdminOverviewStats
import com.omkar.dairy.domain.model.AppLanguage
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

private const val ADMIN_MAX_FAILED_ATTEMPTS = 5
private const val ADMIN_LOCKOUT_DURATION_MILLIS = 5 * 60_000L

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
    private val context: Context? = null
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

    override fun observeIsAdminInitialized(): Flow<Boolean> {
        return adminDao.observeIsAdminInitialized()
    }

    override suspend fun isAdminInitialized(): Boolean = withContext(Dispatchers.IO) {
        adminDao.getAdminCount() > 0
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

    override suspend fun initializeGlobalAdmin(
        adminName: String,
        mobileNumber: String,
        email: String?,
        password: String
    ): DomainResult<AdminAccount> = withContext(Dispatchers.IO) {
        val cleanName = adminName.trim()
        val normalizedMobile = ValidationUseCases.normalizeMobileNumber(mobileNumber)
        val cleanEmail = email?.trim()?.takeIf { it.isNotEmpty() }

        if (!ValidationUseCases.validateOwnerName(cleanName) ||
            !ValidationUseCases.validateMobileNumber(normalizedMobile) ||
            !ValidationUseCases.validateOptionalEmail(cleanEmail.orEmpty()) ||
            !ValidationUseCases.validatePasswordStrength(password)
        ) {
            return@withContext DomainResult.Failure(AuthError.INVALID_INPUT)
        }

        try {
            val now = System.currentTimeMillis()
            val passwordHash = PasswordHasher.hashSecret(password)
            val created = database.withTransaction {
                if (adminDao.getAdminCount() > 0) {
                    return@withTransaction DomainResult.Failure(AuthError.DUPLICATE_ADMIN)
                }
                if (!GlobalMobileRegistryHelper.isMobileAvailableForActor(
                        database = database,
                        normalizedMobile = normalizedMobile,
                        targetRole = SessionRole.ADMIN,
                        excludeActorId = 1L
                    )
                ) {
                    return@withTransaction DomainResult.Failure(AuthError.DUPLICATE_GLOBAL_MOBILE)
                }
                val entity = AdminAccountEntity(
                    adminId = 1L,
                    singletonGuard = 1,
                    adminCode = "ADM-001",
                    adminName = cleanName,
                    mobileNumber = normalizedMobile,
                    email = cleanEmail,
                    passwordHash = passwordHash,
                    failedAttempts = 0,
                    lockedUntilMillis = null,
                    lastLoginAt = now,
                    createdAt = now,
                    updatedAt = now
                )
                adminDao.insertAdmin(entity)
                GlobalMobileRegistryHelper.claimMobile(
                    database = database,
                    normalizedMobile = normalizedMobile,
                    ownerRole = SessionRole.ADMIN,
                    actorId = 1L,
                    ownerId = null,
                    dairyId = null,
                    nowMillis = now
                )
                adminAuditDao.insertLog(
                    AdminAuditLogEntity(
                        adminId = 1L,
                        actorCode = "ADM-001",
                        action = "GLOBAL_ADMIN_INITIALIZED",
                        targetOwnerId = null,
                        targetOwnerCode = null,
                        details = "Protected single Global Admin account initialized: $cleanName ($normalizedMobile)",
                        createdAt = now
                    )
                )
                DomainResult.Success(entity)
            }
            when (created) {
                is DomainResult.Success -> {
                    sessionPreferences.startAdminSession(created.data.adminId, now)
                    DomainResult.Success(created.data.toDomain())
                }
                is DomainResult.Failure -> created
            }
        } catch (e: Exception) {
            DomainResult.Failure(AuthError.DATABASE_ERROR)
        }
    }

    override suspend fun loginAdmin(
        identifier: String,
        password: String
    ): DomainResult<AdminAccount> = withContext(Dispatchers.IO) {
        val trimmed = identifier.trim()
        if (trimmed.isEmpty() || password.isEmpty()) {
            return@withContext DomainResult.Failure(AuthError.INVALID_CREDENTIALS)
        }

        try {
            if (adminDao.getAdminCount() == 0) {
                return@withContext DomainResult.Failure(AuthError.ADMIN_NOT_INITIALIZED)
            }
            val normalizedDigits = ValidationUseCases.normalizeMobileNumber(trimmed)
            val admin = adminDao.findByIdentifier(trimmed)
                ?: normalizedDigits.takeIf { it.length == 10 }?.let { adminDao.findByIdentifier(it) }
                ?: return@withContext DomainResult.Failure(AuthError.INVALID_CREDENTIALS)

            val now = System.currentTimeMillis()
            val lockedUntil = admin.lockedUntilMillis
            if (lockedUntil != null && lockedUntil > now) {
                return@withContext DomainResult.Failure(AuthError.ACCOUNT_LOCKED)
            }

            if (!PasswordHasher.verifySecret(password, admin.passwordHash)) {
                val nextAttempts = admin.failedAttempts + 1
                val shouldLock = nextAttempts >= ADMIN_MAX_FAILED_ATTEMPTS
                val nextLockedUntil = if (shouldLock) now + ADMIN_LOCKOUT_DURATION_MILLIS else null
                adminDao.updateAdmin(
                    admin.copy(
                        failedAttempts = nextAttempts,
                        lockedUntilMillis = nextLockedUntil,
                        updatedAt = now
                    )
                )
                return@withContext DomainResult.Failure(
                    if (shouldLock) AuthError.ACCOUNT_LOCKED else AuthError.INVALID_CREDENTIALS
                )
            }

            val updatedAdmin = admin.copy(
                failedAttempts = 0,
                lockedUntilMillis = null,
                lastLoginAt = now,
                updatedAt = now
            )
            database.withTransaction {
                adminDao.updateAdmin(updatedAdmin)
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
            }
            sessionPreferences.startAdminSession(updatedAdmin.adminId, now)
            DomainResult.Success(updatedAdmin.toDomain())
        } catch (e: Exception) {
            DomainResult.Failure(AuthError.DATABASE_ERROR)
        }
    }

    override suspend fun logoutAdmin(lockedByInactivity: Boolean) = withContext(Dispatchers.IO) {
        val currentSession = sessionPreferences.getSessionState()
        sessionPreferences.clearSession(lockedByInactivity = lockedByInactivity)
        if (currentSession.role == SessionRole.ADMIN && currentSession.adminId != null) {
            val admin = adminDao.getAdmin()
            if (admin != null) {
                adminAuditDao.insertLog(
                    AdminAuditLogEntity(
                        adminId = admin.adminId,
                        actorCode = admin.adminCode,
                        action = if (lockedByInactivity) "ADMIN_AUTO_LOCK" else "ADMIN_LOGOUT",
                        targetOwnerId = null,
                        targetOwnerCode = null,
                        details = if (lockedByInactivity) "Admin session locked due to inactivity" else "Admin signed out",
                        createdAt = System.currentTimeMillis()
                    )
                )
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
                val outcome = database.withTransaction {
                    val existingOwner = ownerDao.getOwnerById(request.ownerId)
                        ?: return@withTransaction DomainResult.Failure(AuthError.OWNER_NOT_FOUND)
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
            database.withTransaction {
                val owner = ownerDao.getOwnerById(ownerId)
                    ?: return@withTransaction DomainResult.Failure(AuthError.OWNER_NOT_FOUND)
                val ownerCode = owner.ownerCode.ifBlank { String.format(Locale.US, "OWN-%05d", owner.ownerId) }
                ownerDao.updateOwner(
                    owner.copy(
                        passwordHash = passwordHash,
                        failedLoginAttempts = 0,
                        lockedUntilMillis = null,
                        updatedAt = now
                    )
                )
                otpChallengeDao.invalidateActiveChallengesForOwner(ownerId)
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
                DomainResult.Success(Unit)
            }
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
        return if (admin.adminId == session.adminId) admin else null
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
}

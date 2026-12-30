package com.omkar.dairy.data.repository

import android.content.Context
import androidx.room.withTransaction
import com.omkar.dairy.data.audit.AuditRecorder
import com.omkar.dairy.data.entity.ApplicationActivityEntity
import com.omkar.dairy.data.entity.CustomerAuditLogEntity
import com.omkar.dairy.data.entity.CustomerAuthMappingEntity
import com.omkar.dairy.data.entity.CustomerEntity
import com.omkar.dairy.data.entity.CustomerOtpChallengeEntity
import com.omkar.dairy.data.entity.CustomerSequenceEntity
import com.omkar.dairy.data.entity.DairyProfileEntity
import com.omkar.dairy.data.entity.MilkCollectionEntity
import com.omkar.dairy.data.entity.OwnerEntity
import com.omkar.dairy.data.entity.ReceiptEntity
import com.omkar.dairy.data.entity.SalarySlipEntity
import com.omkar.dairy.data.local.OmkarDairyDatabase
import com.omkar.dairy.data.local.PasswordHasher
import com.omkar.dairy.data.local.SessionPreferences
import com.omkar.dairy.data.local.SessionState
import com.omkar.dairy.data.receipt.CustomerCloudSlipService
import com.omkar.dairy.data.security.SecurityCoordinator
import com.omkar.dairy.data.sync.SyncQueueEnqueuer
import com.omkar.dairy.data.sync.SyncScheduler
import com.omkar.dairy.domain.model.AccountStatus
import com.omkar.dairy.domain.model.AdvanceAdjustment
import com.omkar.dairy.domain.model.AuditActionType
import com.omkar.dairy.domain.model.AuditModule
import com.omkar.dairy.domain.model.AuthError
import com.omkar.dairy.domain.model.Customer
import com.omkar.dairy.domain.model.CustomerAdvance
import com.omkar.dairy.domain.model.CustomerAuditLogItem
import com.omkar.dairy.domain.model.CustomerAuthAccount
import com.omkar.dairy.domain.model.CustomerCloudSlipMetadata
import com.omkar.dairy.domain.model.CustomerFinancialSummary
import com.omkar.dairy.domain.model.CustomerOtpChallengeDispatch
import com.omkar.dairy.domain.model.CustomerPortalProfile
import com.omkar.dairy.domain.model.CustomerRegistrationRequest
import com.omkar.dairy.domain.model.CustomerSalarySlip
import com.omkar.dairy.domain.model.CustomerStatus
import com.omkar.dairy.domain.model.CustomerWithAuthAccount
import com.omkar.dairy.domain.model.DairyProfile
import com.omkar.dairy.domain.model.DomainResult
import com.omkar.dairy.domain.model.FeedCustomerLedgerDetail
import com.omkar.dairy.domain.model.LedgerTransaction
import com.omkar.dairy.domain.model.LedgerTransactionStatus
import com.omkar.dairy.domain.model.LedgerTransactionWithBalance
import com.omkar.dairy.domain.model.MilkCollection
import com.omkar.dairy.domain.model.MilkType
import com.omkar.dairy.domain.model.MonthlyCustomerStatementData
import com.omkar.dairy.domain.model.RateStatus
import com.omkar.dairy.domain.model.ReceiptRecord
import com.omkar.dairy.domain.model.ReceiptStatus
import com.omkar.dairy.domain.model.ReceiptType
import com.omkar.dairy.domain.model.SessionRole
import com.omkar.dairy.domain.model.SyncRecordStatus
import com.omkar.dairy.domain.model.TenDayMilkSlipData
import com.omkar.dairy.domain.rate.CollectionMoneyCalculator
import com.omkar.dairy.domain.repository.CustomerAuthRepository
import com.omkar.dairy.domain.repository.ReceiptRepository
import com.omkar.dairy.domain.usecase.AnimalFeedValidation
import com.omkar.dairy.domain.usecase.LedgerValidation
import com.omkar.dairy.domain.usecase.ValidationUseCases
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

private const val CUSTOMER_MAX_FAILED_ATTEMPTS = SecurityCoordinator.MAX_FAILED_LOGIN_ATTEMPTS
private const val CUSTOMER_LOCKOUT_DURATION_MILLIS = SecurityCoordinator.BASE_LOCKOUT_MILLIS
private const val CUSTOMER_OTP_EXPIRY_MILLIS = 5 * 60_000L
private const val CUSTOMER_OTP_MAX_ATTEMPTS = 5
private const val CUSTOMER_OTP_MAX_RESENDS = 3

internal fun CustomerAuthMappingEntity.toDomain() = CustomerAuthAccount(
    mappingId = mappingId,
    customerId = customerId,
    customerCode = customerCode,
    ownerId = ownerId,
    dairyId = dairyId,
    dairyName = dairyNameSnapshot,
    normalizedMobileNumber = normalizedMobileNumber,
    accountStatus = CustomerStatus.fromCode(accountStatus),
    loginEnabled = loginEnabled,
    lastLoginAt = lastLoginAt,
    sessionVersion = sessionVersion,
    createdAt = createdAt,
    updatedAt = updatedAt
)

internal fun CustomerAuditLogEntity.toDomain() = CustomerAuditLogItem(
    auditId = auditId,
    customerId = customerId,
    customerCode = customerCode,
    ownerId = ownerId,
    dairyId = dairyId,
    actorRole = actorRole,
    actorId = actorId,
    action = action,
    details = details,
    createdAt = createdAt
)

private fun DairyProfileEntity.toPortalDairyDomain() = DairyProfile(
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

private fun ReceiptEntity.toPortalReceiptDomain(customer: Customer): ReceiptRecord = ReceiptRecord(
    receiptId = receiptId,
    receiptNumber = receiptNumber,
    receiptType = ReceiptType.fromCode(receiptType),
    customerId = customerId,
    customerCode = customer.customerCode,
    customerName = customer.customerName,
    customerMobile = customer.mobileNumber,
    sourceTransactionId = sourceTransactionId,
    periodStartDate = periodStartDate,
    periodEndDate = periodEndDate,
    amount = amountText?.let { CollectionMoneyCalculator.parseBigDecimalOrNull(it) },
    rateStatusSnapshot = rateStatusSnapshot?.let { RateStatus.fromCode(it) },
    generatedAt = generatedAt,
    fileName = fileName,
    fileUri = fileUri,
    status = ReceiptStatus.fromCode(status)
)

@OptIn(ExperimentalCoroutinesApi::class)
class CustomerAuthRepositoryImpl(
    private val database: OmkarDairyDatabase,
    private val sessionPreferences: SessionPreferences,
    private val receiptRepository: ReceiptRepository? = null,
    private val context: Context? = null,
    private val cloudSlipService: CustomerCloudSlipService? = null
) : CustomerAuthRepository {

    private val ownerDao = database.ownerDao()
    private val dairyProfileDao = database.dairyProfileDao()
    private val customerDao = database.customerDao()
    private val authMappingDao = database.customerAuthMappingDao()
    private val otpChallengeDao = database.customerOtpChallengeDao()
    private val customerAuditDao = database.customerAuditLogDao()
    private val activityDao = database.applicationActivityDao()
    private val settingsDao = database.appSettingsDao()
    private val collectionDao = database.milkCollectionDao()
    private val ledgerDao = database.customerLedgerDao()
    private val advanceDao = database.customerAdvanceDao()
    private val adjustmentDao = database.advanceAdjustmentDao()
    private val receiptDao = database.receiptDao()
    private val salarySlipDao = database.salarySlipDao()
    private val animalFeedDao = database.animalFeedDao()
    private val legacyFeedDao = database.animalFeedSaleDao()
    private val securityDao = database.phase15SecurityDao()
    private val recycleBinDao = database.recycleBinDao()

    private val resolvedCloudSlipService: CustomerCloudSlipService? by lazy {
        cloudSlipService ?: context?.let { CustomerCloudSlipService(it.applicationContext, database) }
    }

    private val resolvedReceiptRepository: ReceiptRepository? by lazy {
        receiptRepository ?: context?.let {
            ReceiptRepositoryImpl(
                context = it,
                database = database,
                cloudSlipService = resolvedCloudSlipService ?: CustomerCloudSlipService(it.applicationContext, database)
            )
        }
    }

    override suspend fun registerCustomerWithLogin(
        request: CustomerRegistrationRequest
    ): DomainResult<CustomerWithAuthAccount> = withContext(Dispatchers.IO) {
        val owner = requireActiveOwnerSession()
            ?: return@withContext DomainResult.Failure(AuthError.UNAUTHORIZED_ACCESS)

        val cleanName = request.customerName.trim()
        val normalizedMobile = ValidationUseCases.normalizeMobileNumber(request.mobileNumber)
        val cleanAddress = request.fullAddress.trim()
        val cleanVillage = request.village.trim()
        val cleanStartDate = request.accountStartDate.trim()
        val cleanRemarks = request.remarks?.trim()?.takeIf { it.isNotEmpty() }

        if (!ValidationUseCases.validateCustomerName(cleanName)) {
            return@withContext DomainResult.Failure(AuthError.INVALID_INPUT)
        }
        if (!ValidationUseCases.validateMobileNumber(normalizedMobile)) {
            return@withContext DomainResult.Failure(AuthError.INVALID_INPUT)
        }
        if (cleanAddress.isEmpty()) {
            return@withContext DomainResult.Failure(AuthError.INVALID_ADDRESS)
        }
        if (!ValidationUseCases.validateNonEmptyField(cleanVillage) ||
            !ValidationUseCases.validateIsoDate(cleanStartDate) ||
            !ValidationUseCases.validatePasswordStrength(request.password)
        ) {
            return@withContext DomainResult.Failure(AuthError.INVALID_INPUT)
        }

        try {
            val now = System.currentTimeMillis()
            val passwordHash = PasswordHasher.hashSecret(request.password)
            val outcome = database.withTransaction {
                if (!GlobalMobileRegistryHelper.isMobileAvailableForActor(
                        database = database,
                        normalizedMobile = normalizedMobile,
                        targetRole = SessionRole.CUSTOMER,
                        excludeActorId = null
                    )
                ) {
                    return@withTransaction DomainResult.Failure(AuthError.DUPLICATE_GLOBAL_MOBILE)
                }

                val dairyProfile = dairyProfileDao.getDairyProfileByOwnerId(owner.ownerId)
                val resolvedDairyId = dairyProfile?.dairyId ?: owner.ownerId
                val resolvedDairyName = dairyProfile?.dairyName
                    ?.takeIf { it.isNotBlank() }
                    ?: owner.tenantDairyId.ifBlank { "DairySphere Management" }

                val customerCode = allocateNextUniqueCustomerCodeLocked()
                val syncUuid = SyncQueueEnqueuer.newSyncUuid("CUST")
                val customerEntity = CustomerEntity(
                    customerCode = customerCode,
                    customerName = cleanName,
                    mobileNumber = normalizedMobile,
                    normalizedMobileNumber = normalizedMobile,
                    village = cleanVillage,
                    fullAddress = cleanAddress,
                    milkType = request.milkType.name,
                    accountStartDate = cleanStartDate,
                    status = request.status.name,
                    remarks = cleanRemarks,
                    createdAt = now,
                    updatedAt = now,
                    recordVersion = 1,
                    syncStatus = SyncRecordStatus.PENDING.name,
                    syncUuid = syncUuid,
                    ownerId = owner.ownerId,
                    dairyId = resolvedDairyId
                )
                val insertedCustomerId = customerDao.insertCustomer(customerEntity)
                val savedCustomer = customerEntity.copy(customerId = insertedCustomerId)

                GlobalMobileRegistryHelper.claimMobile(
                    database = database,
                    normalizedMobile = normalizedMobile,
                    ownerRole = SessionRole.CUSTOMER,
                    actorId = insertedCustomerId,
                    ownerId = owner.ownerId,
                    dairyId = resolvedDairyId,
                    nowMillis = now
                )

                val mappingEntity = CustomerAuthMappingEntity(
                    customerId = insertedCustomerId,
                    ownerId = owner.ownerId,
                    dairyId = resolvedDairyId,
                    customerCode = customerCode,
                    dairyNameSnapshot = resolvedDairyName,
                    normalizedMobileNumber = normalizedMobile,
                    passwordHash = passwordHash,
                    accountStatus = request.status.name,
                    loginEnabled = true,
                    failedLoginAttempts = 0,
                    lockedUntilMillis = null,
                    lastLoginAt = null,
                    sessionVersion = 1L,
                    authUid = null,
                    createdAt = now,
                    updatedAt = now
                )
                val mappingId = authMappingDao.upsertMapping(mappingEntity)
                val savedMapping = mappingEntity.copy(mappingId = mappingId)

                settingsDao.getSettings()?.let { settings ->
                    settingsDao.upsertSettings(
                        settings.copy(lastLocalBackupAt = now, updatedAt = now)
                    )
                }

                customerAuditDao.insertLog(
                    CustomerAuditLogEntity(
                        customerId = insertedCustomerId,
                        customerCode = customerCode,
                        ownerId = owner.ownerId,
                        dairyId = resolvedDairyId,
                        actorRole = SessionRole.OWNER.name,
                        actorId = owner.ownerId,
                        action = "CUSTOMER_REGISTERED_WITH_LOGIN",
                        details = "Owner ${owner.ownerCode} registered customer $customerCode ($cleanName, $normalizedMobile, ${request.milkType.name}) with login enabled.",
                        createdAt = now
                    )
                )

                activityDao.insertActivity(
                    ApplicationActivityEntity(
                        action = "CUSTOMER_CREATED",
                        description = "Customer registered with login: $customerCode - $cleanName",
                        createdAt = now,
                        customerId = insertedCustomerId
                    )
                )

                val audit = AuditRecorder.recordInTransaction(
                    database = database,
                    module = AuditModule.CUSTOMER,
                    action = AuditActionType.CUSTOMER_CREATED,
                    recordId = insertedCustomerId.toString(),
                    recordTitle = "$customerCode - $cleanName",
                    previousValue = null,
                    newValue = AuditRecorder.snapshotJson(
                        linkedMapOf(
                            "customerCode" to customerCode,
                            "customerName" to cleanName,
                            "mobileNumber" to normalizedMobile,
                            "village" to cleanVillage,
                            "fullAddress" to cleanAddress,
                            "milkType" to request.milkType.name,
                            "status" to request.status.name,
                            "loginEnabled" to true
                        )
                    ),
                    diffSummary = "Created customer $customerCode ($cleanName, $normalizedMobile, ${request.milkType.name}) with customer login",
                    customerId = insertedCustomerId,
                    customerCodeSnapshot = customerCode,
                    performedByOverride = owner.ownerName,
                    createdAtMillis = now
                )
                SyncQueueEnqueuer.enqueueCustomer(database, savedCustomer, "CREATE", now)
                SyncQueueEnqueuer.enqueueAuditHistory(database, audit, now)

                DomainResult.Success(
                    CustomerWithAuthAccount(
                        customer = savedCustomer.toLedgerCustomerDomain(),
                        authAccount = savedMapping.toDomain(),
                        dairyName = resolvedDairyName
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

    override suspend fun enableLoginForExistingCustomer(
        customerId: Long,
        password: String
    ): DomainResult<CustomerAuthAccount> = withContext(Dispatchers.IO) {
        val owner = requireActiveOwnerSession()
            ?: return@withContext DomainResult.Failure(AuthError.UNAUTHORIZED_ACCESS)

        if (!ValidationUseCases.validatePasswordStrength(password)) {
            return@withContext DomainResult.Failure(AuthError.INVALID_INPUT)
        }

        try {
            val now = System.currentTimeMillis()
            val passwordHash = PasswordHasher.hashSecret(password)
            database.withTransaction {
                val existingCustomer = customerDao.getCustomerById(customerId)
                    ?: return@withTransaction DomainResult.Failure(AuthError.CUSTOMER_NOT_FOUND)
                if (existingCustomer.isDeleted) {
                    return@withTransaction DomainResult.Failure(AuthError.CUSTOMER_NOT_FOUND)
                }
                if (existingCustomer.ownerId != owner.ownerId) {
                    return@withTransaction DomainResult.Failure(AuthError.UNAUTHORIZED_ACCESS)
                }

                val normalizedMobile = ValidationUseCases.normalizeMobileNumber(existingCustomer.normalizedMobileNumber)
                if (!ValidationUseCases.validateMobileNumber(normalizedMobile)) {
                    return@withTransaction DomainResult.Failure(AuthError.INVALID_INPUT)
                }

                if (!GlobalMobileRegistryHelper.isMobileAvailableForActor(
                        database = database,
                        normalizedMobile = normalizedMobile,
                        targetRole = SessionRole.CUSTOMER,
                        excludeActorId = existingCustomer.customerId
                    )
                ) {
                    return@withTransaction DomainResult.Failure(AuthError.DUPLICATE_GLOBAL_MOBILE)
                }

                val dairyProfile = dairyProfileDao.getDairyProfileByOwnerId(owner.ownerId)
                val resolvedDairyId = existingCustomer.dairyId.takeIf { it > 0L }
                    ?: dairyProfile?.dairyId
                    ?: owner.ownerId
                val resolvedDairyName = dairyProfile?.dairyName
                    ?.takeIf { it.isNotBlank() }
                    ?: owner.tenantDairyId.ifBlank { "DairySphere Management" }

                GlobalMobileRegistryHelper.claimMobile(
                    database = database,
                    normalizedMobile = normalizedMobile,
                    ownerRole = SessionRole.CUSTOMER,
                    actorId = existingCustomer.customerId,
                    ownerId = existingCustomer.ownerId,
                    dairyId = resolvedDairyId,
                    nowMillis = now
                )

                val previousMapping = authMappingDao.getByCustomerId(existingCustomer.customerId)
                val mappingEntity = if (previousMapping != null) {
                    previousMapping.copy(
                        ownerId = existingCustomer.ownerId,
                        dairyId = resolvedDairyId,
                        customerCode = existingCustomer.customerCode,
                        dairyNameSnapshot = resolvedDairyName,
                        normalizedMobileNumber = normalizedMobile,
                        passwordHash = passwordHash,
                        accountStatus = existingCustomer.status,
                        loginEnabled = true,
                        failedLoginAttempts = 0,
                        lockedUntilMillis = null,
                        sessionVersion = previousMapping.sessionVersion + 1L,
                        updatedAt = now
                    )
                } else {
                    CustomerAuthMappingEntity(
                        customerId = existingCustomer.customerId,
                        ownerId = existingCustomer.ownerId,
                        dairyId = resolvedDairyId,
                        customerCode = existingCustomer.customerCode,
                        dairyNameSnapshot = resolvedDairyName,
                        normalizedMobileNumber = normalizedMobile,
                        passwordHash = passwordHash,
                        accountStatus = existingCustomer.status,
                        loginEnabled = true,
                        failedLoginAttempts = 0,
                        lockedUntilMillis = null,
                        lastLoginAt = null,
                        sessionVersion = 1L,
                        authUid = null,
                        createdAt = now,
                        updatedAt = now
                    )
                }
                val savedId = authMappingDao.upsertMapping(mappingEntity)
                val savedMapping = if (previousMapping != null) mappingEntity else mappingEntity.copy(mappingId = savedId)

                customerAuditDao.insertLog(
                    CustomerAuditLogEntity(
                        customerId = existingCustomer.customerId,
                        customerCode = existingCustomer.customerCode,
                        ownerId = existingCustomer.ownerId,
                        dairyId = resolvedDairyId,
                        actorRole = SessionRole.OWNER.name,
                        actorId = owner.ownerId,
                        action = "CUSTOMER_LOGIN_ENABLED",
                        details = "Owner ${owner.ownerCode} enabled login for existing customer ${existingCustomer.customerCode} (${existingCustomer.customerName}).",
                        createdAt = now
                    )
                )
                activityDao.insertActivity(
                    ApplicationActivityEntity(
                        action = "CUSTOMER_LOGIN_ENABLED",
                        description = "Customer login enabled: ${existingCustomer.customerCode} - ${existingCustomer.customerName}",
                        createdAt = now,
                        customerId = existingCustomer.customerId
                    )
                )
                DomainResult.Success(savedMapping.toDomain())
            }
        } catch (e: Exception) {
            DomainResult.Failure(AuthError.DATABASE_ERROR)
        }
    }

    override suspend fun resetCustomerPasswordByOwner(
        customerId: Long,
        newPassword: String
    ): DomainResult<Unit> = withContext(Dispatchers.IO) {
        val owner = requireActiveOwnerSession()
            ?: return@withContext DomainResult.Failure(AuthError.UNAUTHORIZED_ACCESS)

        if (!ValidationUseCases.validatePasswordStrength(newPassword)) {
            return@withContext DomainResult.Failure(AuthError.INVALID_INPUT)
        }

        try {
            val now = System.currentTimeMillis()
            val passwordHash = PasswordHasher.hashSecret(newPassword)
            database.withTransaction {
                val existingCustomer = customerDao.getCustomerById(customerId)
                    ?: return@withTransaction DomainResult.Failure(AuthError.CUSTOMER_NOT_FOUND)
                if (existingCustomer.isDeleted) {
                    return@withTransaction DomainResult.Failure(AuthError.CUSTOMER_NOT_FOUND)
                }
                if (existingCustomer.ownerId != owner.ownerId) {
                    return@withTransaction DomainResult.Failure(AuthError.UNAUTHORIZED_ACCESS)
                }

                val existingMapping = authMappingDao.getByCustomerId(customerId)
                    ?: return@withTransaction DomainResult.Failure(AuthError.CUSTOMER_LOGIN_DISABLED)

                authMappingDao.upsertMapping(
                    existingMapping.copy(
                        passwordHash = passwordHash,
                        failedLoginAttempts = 0,
                        lockedUntilMillis = null,
                        sessionVersion = existingMapping.sessionVersion + 1L,
                        updatedAt = now
                    )
                )
                otpChallengeDao.invalidateActiveChallengesForCustomer(customerId)
                SecurityCoordinator.clearLoginRateLimit(database, SessionRole.CUSTOMER, existingMapping.normalizedMobileNumber)
                securityDao.revokeAllSessionsForActor(
                    actorRole = SessionRole.CUSTOMER.name,
                    actorId = customerId,
                    nowMillis = now,
                    reason = "Customer password reset by Owner"
                )
                customerAuditDao.insertLog(
                    CustomerAuditLogEntity(
                        customerId = customerId,
                        customerCode = existingCustomer.customerCode,
                        ownerId = existingCustomer.ownerId,
                        dairyId = existingMapping.dairyId,
                        actorRole = SessionRole.OWNER.name,
                        actorId = owner.ownerId,
                        action = "CUSTOMER_PASSWORD_RESET_BY_OWNER",
                        details = "Owner ${owner.ownerCode} reset login password for customer ${existingCustomer.customerCode}.",
                        createdAt = now
                    )
                )
                activityDao.insertActivity(
                    ApplicationActivityEntity(
                        action = "CUSTOMER_PASSWORD_RESET",
                        description = "Customer password reset by owner: ${existingCustomer.customerCode}",
                        createdAt = now,
                        customerId = customerId
                    )
                )
                AuditRecorder.recordInTransaction(
                    database = database,
                    module = AuditModule.SECURITY,
                    action = AuditActionType.PASSWORD_CHANGED,
                    recordId = existingCustomer.customerCode,
                    recordTitle = existingCustomer.customerName,
                    diffSummary = "Customer password reset by Owner (all sessions invalidated)",
                    customerId = customerId,
                    customerCodeSnapshot = existingCustomer.customerCode,
                    performedByOverride = owner.ownerName,
                    createdAtMillis = now
                )
                DomainResult.Success(Unit)
            }
        } catch (e: Exception) {
            DomainResult.Failure(AuthError.DATABASE_ERROR)
        }
    }

    override fun observeCustomerAuthAccount(customerId: Long): Flow<CustomerAuthAccount?> {
        return authMappingDao.observeByCustomerId(customerId).map { it?.toDomain() }
    }

    override fun observeCustomerAuthAuditLogs(
        customerId: Long,
        limit: Int
    ): Flow<List<CustomerAuditLogItem>> {
        return customerAuditDao.observeForCustomer(customerId, limit).map { rows ->
            rows.map { it.toDomain() }
        }
    }

    override suspend fun loginCustomer(
        mobileNumber: String,
        password: String
    ): DomainResult<CustomerAuthAccount> = withContext(Dispatchers.IO) {
        val normalizedMobile = ValidationUseCases.normalizeMobileNumber(mobileNumber)
        if (!ValidationUseCases.validateMobileNumber(normalizedMobile) || password.isEmpty()) {
            return@withContext DomainResult.Failure(AuthError.INVALID_INPUT)
        }

        try {
            val mapping = authMappingDao.getByMobile(normalizedMobile)
            val customer = mapping?.let { customerDao.getCustomerById(it.customerId) }
                ?: customerDao.findByNormalizedMobile(normalizedMobile)
                ?: return@withContext DomainResult.Failure(AuthError.CUSTOMER_NOT_FOUND)

            if (customer.isDeleted) {
                return@withContext DomainResult.Failure(AuthError.CUSTOMER_NOT_FOUND)
            }
            if (mapping == null || !mapping.loginEnabled) {
                return@withContext DomainResult.Failure(AuthError.CUSTOMER_LOGIN_DISABLED)
            }
            if (customer.status != CustomerStatus.ACTIVE.name ||
                mapping.accountStatus != CustomerStatus.ACTIVE.name
            ) {
                return@withContext DomainResult.Failure(AuthError.ACCOUNT_INACTIVE)
            }

            val linkedOwner = ownerDao.getOwnerById(customer.ownerId)
            if (linkedOwner != null && linkedOwner.accountStatus != AccountStatus.ACTIVE.name) {
                return@withContext DomainResult.Failure(AuthError.ACCOUNT_INACTIVE)
            }

            val now = System.currentTimeMillis()
            val bucketLockedUntil = SecurityCoordinator.isLoginCurrentlyLocked(
                database = database,
                role = SessionRole.CUSTOMER,
                identifier = normalizedMobile,
                nowMillis = now
            )
            val lockedUntil = listOfNotNull(mapping.lockedUntilMillis, bucketLockedUntil).maxOrNull()
            if (lockedUntil != null && lockedUntil > now) {
                return@withContext DomainResult.Failure(AuthError.ACCOUNT_LOCKED)
            }

            if (!PasswordHasher.verifySecret(password, mapping.passwordHash)) {
                val failureOutcome = database.withTransaction {
                    val outcome = SecurityCoordinator.recordFailedLoginAttempt(
                        database = database,
                        role = SessionRole.CUSTOMER,
                        identifier = normalizedMobile,
                        dairyId = mapping.dairyId,
                        actorLabel = "${customer.customerCode} (${customer.customerName})",
                        nowMillis = now
                    )
                    authMappingDao.upsertMapping(
                        mapping.copy(
                            failedLoginAttempts = if (outcome.shouldLock) 0 else outcome.attemptCount,
                            lockedUntilMillis = outcome.lockedUntilMillis,
                            updatedAt = now
                        )
                    )
                    customerAuditDao.insertLog(
                        CustomerAuditLogEntity(
                            customerId = customer.customerId,
                            customerCode = customer.customerCode,
                            ownerId = mapping.ownerId,
                            dairyId = mapping.dairyId,
                            actorRole = SessionRole.CUSTOMER.name,
                            actorId = customer.customerId,
                            action = if (outcome.shouldLock) "CUSTOMER_ACCOUNT_LOCKED" else "CUSTOMER_LOGIN_FAILED",
                            details = if (outcome.shouldLock) {
                                "Customer login locked for 15+ minutes after failed attempts (level ${outcome.escalationLevel})."
                            } else {
                                "Invalid password attempt (${outcome.attemptCount}/$CUSTOMER_MAX_FAILED_ATTEMPTS)."
                            },
                            createdAt = now
                        )
                    )
                    outcome
                }
                return@withContext DomainResult.Failure(
                    if (failureOutcome.shouldLock) AuthError.ACCOUNT_LOCKED else AuthError.INVALID_CREDENTIALS
                )
            }

            val updatedMapping = mapping.copy(
                failedLoginAttempts = 0,
                lockedUntilMillis = null,
                lastLoginAt = now,
                updatedAt = now
            )
            val registeredSession = database.withTransaction {
                authMappingDao.upsertMapping(updatedMapping)
                SecurityCoordinator.clearLoginRateLimit(database, SessionRole.CUSTOMER, normalizedMobile)
                customerAuditDao.insertLog(
                    CustomerAuditLogEntity(
                        customerId = customer.customerId,
                        customerCode = customer.customerCode,
                        ownerId = updatedMapping.ownerId,
                        dairyId = updatedMapping.dairyId,
                        actorRole = SessionRole.CUSTOMER.name,
                        actorId = customer.customerId,
                        action = "CUSTOMER_LOGIN",
                        details = "Customer ${customer.customerCode} signed in to read-only portal.",
                        createdAt = now
                    )
                )
                activityDao.insertActivity(
                    ApplicationActivityEntity(
                        action = "CUSTOMER_LOGIN",
                        description = "Customer signed in: ${customer.customerCode}",
                        createdAt = now,
                        customerId = customer.customerId
                    )
                )
                SecurityCoordinator.registerLoginSession(
                    database = database,
                    sessionPreferences = sessionPreferences,
                    role = SessionRole.CUSTOMER,
                    actorId = customer.customerId,
                    ownerId = updatedMapping.ownerId,
                    dairyId = updatedMapping.dairyId,
                    actorLabel = "${customer.customerCode} (${customer.customerName})",
                    sessionVersion = updatedMapping.sessionVersion,
                    hadPriorFailures = mapping.failedLoginAttempts > 0,
                    nowMillis = now
                )
            }

            sessionPreferences.startCustomerSession(
                customerId = customer.customerId,
                ownerId = updatedMapping.ownerId,
                dairyId = updatedMapping.dairyId,
                sessionVersion = updatedMapping.sessionVersion,
                nowMillis = now,
                sessionId = registeredSession.sessionId
            )
            DomainResult.Success(updatedMapping.toDomain())
        } catch (e: Exception) {
            DomainResult.Failure(AuthError.DATABASE_ERROR)
        }
    }

    override suspend fun logoutCustomer(lockedByInactivity: Boolean) = withContext(Dispatchers.IO) {
        val currentSession = sessionPreferences.getSessionState()
        sessionPreferences.clearSession(lockedByInactivity = lockedByInactivity)
        val now = System.currentTimeMillis()
        if (currentSession.role == SessionRole.CUSTOMER && currentSession.customerId != null) {
            val customer = customerDao.getCustomerById(currentSession.customerId)
            database.withTransaction {
                currentSession.sessionId?.let { sid ->
                    securityDao.revokeSessionById(
                        sessionId = sid,
                        nowMillis = now,
                        reason = if (lockedByInactivity) "Customer session auto-locked" else "Customer signed out"
                    )
                }
                if (customer != null) {
                    customerAuditDao.insertLog(
                        CustomerAuditLogEntity(
                            customerId = customer.customerId,
                            customerCode = customer.customerCode,
                            ownerId = currentSession.ownerId ?: customer.ownerId,
                            dairyId = currentSession.dairyId ?: customer.dairyId,
                            actorRole = SessionRole.CUSTOMER.name,
                            actorId = customer.customerId,
                            action = if (lockedByInactivity) "CUSTOMER_AUTO_LOCK" else "CUSTOMER_LOGOUT",
                            details = if (lockedByInactivity) {
                                "Customer session locked automatically after inactivity."
                            } else {
                                "Customer signed out."
                            },
                            createdAt = now
                        )
                    )
                    AuditRecorder.recordInTransaction(
                        database = database,
                        module = AuditModule.SESSION,
                        action = if (lockedByInactivity) AuditActionType.AUTO_LOCK_TRIGGERED else AuditActionType.SESSION_LOGOUT,
                        recordId = currentSession.sessionId ?: customer.customerCode,
                        recordTitle = customer.customerCode,
                        diffSummary = if (lockedByInactivity) "Customer auto-locked" else "Customer signed out",
                        customerId = customer.customerId,
                        customerCodeSnapshot = customer.customerCode,
                        performedByOverride = customer.customerCode,
                        createdAtMillis = now
                    )
                }
            }
        }
        Unit
    }

    override suspend fun requestCustomerOtp(
        mobileNumber: String
    ): DomainResult<CustomerOtpChallengeDispatch> = withContext(Dispatchers.IO) {
        val normalized = ValidationUseCases.normalizeMobileNumber(mobileNumber)
        if (!ValidationUseCases.validateMobileNumber(normalized)) {
            return@withContext DomainResult.Failure(AuthError.INVALID_INPUT)
        }

        try {
            val mapping = authMappingDao.getByMobile(normalized)
            val customer = mapping?.let { customerDao.getCustomerById(it.customerId) }
                ?: customerDao.findByNormalizedMobile(normalized)
                ?: return@withContext DomainResult.Failure(AuthError.CUSTOMER_NOT_FOUND)

            if (customer.isDeleted) {
                return@withContext DomainResult.Failure(AuthError.CUSTOMER_NOT_FOUND)
            }
            if (mapping == null || !mapping.loginEnabled) {
                return@withContext DomainResult.Failure(AuthError.CUSTOMER_LOGIN_DISABLED)
            }
            if (customer.status != CustomerStatus.ACTIVE.name ||
                mapping.accountStatus != CustomerStatus.ACTIVE.name
            ) {
                return@withContext DomainResult.Failure(AuthError.ACCOUNT_INACTIVE)
            }
            val linkedOwner = ownerDao.getOwnerById(customer.ownerId)
            if (linkedOwner != null && linkedOwner.accountStatus != AccountStatus.ACTIVE.name) {
                return@withContext DomainResult.Failure(AuthError.ACCOUNT_INACTIVE)
            }

            val now = System.currentTimeMillis()
            val expiresAt = now + CUSTOMER_OTP_EXPIRY_MILLIS
            val otpCode = PasswordHasher.generateNumericOtp(6)
            val otpHash = PasswordHasher.hashSecret(otpCode)

            val resendOutcome = database.withTransaction {
                val prev = otpChallengeDao.getLatestActiveChallenge(normalized)
                val withinWindow = prev != null && !prev.isConsumed && now <= prev.expiresAtMillis
                val nextResendCount = if (withinWindow) prev!!.resendCount + 1 else 0
                val quotaOk = SecurityCoordinator.consumeOtpRateLimitQuota(
                    database = database,
                    role = SessionRole.CUSTOMER,
                    identifier = normalized,
                    dairyId = mapping.dairyId,
                    maxRequestsInWindow = CUSTOMER_OTP_MAX_RESENDS + 1,
                    nowMillis = now,
                    resetWindow = !withinWindow
                )
                if (!quotaOk || (withinWindow && nextResendCount > CUSTOMER_OTP_MAX_RESENDS)) {
                    return@withTransaction null
                }

                otpChallengeDao.invalidateActiveChallengesForCustomer(customer.customerId)
                otpChallengeDao.insertChallenge(
                    CustomerOtpChallengeEntity(
                        customerId = customer.customerId,
                        mobileNumber = normalized,
                        otpHash = otpHash,
                        createdAtMillis = now,
                        expiresAtMillis = expiresAt,
                        attemptsRemaining = CUSTOMER_OTP_MAX_ATTEMPTS,
                        resendCount = nextResendCount,
                        isVerified = false,
                        isConsumed = false
                    )
                )
                customerAuditDao.insertLog(
                    CustomerAuditLogEntity(
                        customerId = customer.customerId,
                        customerCode = customer.customerCode,
                        ownerId = mapping.ownerId,
                        dairyId = mapping.dairyId,
                        actorRole = SessionRole.CUSTOMER.name,
                        actorId = customer.customerId,
                        action = "CUSTOMER_OTP_REQUESTED",
                        details = "Password reset OTP generated for ${ValidationUseCases.maskMobileNumber(normalized)} (resend #$nextResendCount).",
                        createdAt = now
                    )
                )
                AuditRecorder.recordInTransaction(
                    database = database,
                    module = AuditModule.SECURITY,
                    action = AuditActionType.OTP_REQUESTED,
                    recordId = customer.customerCode,
                    recordTitle = ValidationUseCases.maskMobileNumber(normalized),
                    diffSummary = "Customer OTP requested (resend #$nextResendCount)",
                    customerId = customer.customerId,
                    customerCodeSnapshot = customer.customerCode,
                    performedByOverride = customer.customerCode,
                    createdAtMillis = now
                )
                nextResendCount
            } ?: return@withContext DomainResult.Failure(AuthError.OTP_RESEND_LIMIT_EXCEEDED)

            DomainResult.Success(
                CustomerOtpChallengeDispatch(
                    customerId = customer.customerId,
                    maskedMobile = ValidationUseCases.maskMobileNumber(normalized),
                    expiresAtMillis = expiresAt,
                    resendCount = resendOutcome,
                    remainingAttempts = CUSTOMER_OTP_MAX_ATTEMPTS,
                    localChannelOtpCode = otpCode
                )
            )
        } catch (e: Exception) {
            DomainResult.Failure(AuthError.DATABASE_ERROR)
        }
    }

    override suspend fun verifyCustomerOtp(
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
            val mapping = authMappingDao.getByMobile(normalized)
            val customer = mapping?.let { customerDao.getCustomerById(it.customerId) }
                ?: customerDao.findByNormalizedMobile(normalized)
                ?: return@withContext DomainResult.Failure(AuthError.CUSTOMER_NOT_FOUND)
            if (customer.isDeleted) {
                return@withContext DomainResult.Failure(AuthError.CUSTOMER_NOT_FOUND)
            }
            if (mapping == null || !mapping.loginEnabled) {
                return@withContext DomainResult.Failure(AuthError.CUSTOMER_LOGIN_DISABLED)
            }
            if (customer.status != CustomerStatus.ACTIVE.name ||
                mapping.accountStatus != CustomerStatus.ACTIVE.name
            ) {
                return@withContext DomainResult.Failure(AuthError.ACCOUNT_INACTIVE)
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
                recordId = customer.customerCode,
                recordTitle = ValidationUseCases.maskMobileNumber(normalized),
                diffSummary = "Customer verified OTP challenge",
                customerId = customer.customerId,
                customerCodeSnapshot = customer.customerCode,
                performedByOverride = customer.customerCode,
                createdAtMillis = now
            )
            DomainResult.Success(Unit)
        } catch (e: Exception) {
            DomainResult.Failure(AuthError.DATABASE_ERROR)
        }
    }

    override suspend fun completeCustomerOtpReset(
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
                val mapping = authMappingDao.getByMobile(normalized)
                val customer = mapping?.let { customerDao.getCustomerById(it.customerId) }
                    ?: customerDao.findByNormalizedMobile(normalized)
                    ?: return@withTransaction DomainResult.Failure(AuthError.CUSTOMER_NOT_FOUND)
                if (customer.isDeleted) {
                    return@withTransaction DomainResult.Failure(AuthError.CUSTOMER_NOT_FOUND)
                }
                if (mapping == null || !mapping.loginEnabled) {
                    return@withTransaction DomainResult.Failure(AuthError.CUSTOMER_LOGIN_DISABLED)
                }
                if (customer.status != CustomerStatus.ACTIVE.name ||
                    mapping.accountStatus != CustomerStatus.ACTIVE.name
                ) {
                    return@withTransaction DomainResult.Failure(AuthError.ACCOUNT_INACTIVE)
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

                authMappingDao.upsertMapping(
                    mapping.copy(
                        passwordHash = passwordHash,
                        failedLoginAttempts = 0,
                        lockedUntilMillis = null,
                        sessionVersion = mapping.sessionVersion + 1L,
                        updatedAt = now
                    )
                )
                otpChallengeDao.updateChallenge(challenge.copy(isConsumed = true))
                otpChallengeDao.invalidateActiveChallengesForCustomer(customer.customerId)
                SecurityCoordinator.clearLoginRateLimit(database, SessionRole.CUSTOMER, normalized)
                securityDao.revokeAllSessionsForActor(
                    actorRole = SessionRole.CUSTOMER.name,
                    actorId = customer.customerId,
                    nowMillis = now,
                    reason = "Customer password reset via OTP"
                )

                customerAuditDao.insertLog(
                    CustomerAuditLogEntity(
                        customerId = customer.customerId,
                        customerCode = customer.customerCode,
                        ownerId = mapping.ownerId,
                        dairyId = mapping.dairyId,
                        actorRole = SessionRole.CUSTOMER.name,
                        actorId = customer.customerId,
                        action = "CUSTOMER_PASSWORD_RESET_OTP",
                        details = "Customer ${customer.customerCode} reset login password via OTP verification.",
                        createdAt = now
                    )
                )
                activityDao.insertActivity(
                    ApplicationActivityEntity(
                        action = "CUSTOMER_PASSWORD_RESET",
                        description = "Customer password reset via OTP: ${customer.customerCode}",
                        createdAt = now,
                        customerId = customer.customerId
                    )
                )
                AuditRecorder.recordInTransaction(
                    database = database,
                    module = AuditModule.SECURITY,
                    action = AuditActionType.PASSWORD_CHANGED,
                    recordId = customer.customerCode,
                    recordTitle = customer.customerName,
                    diffSummary = "Customer reset password via OTP (all sessions invalidated)",
                    customerId = customer.customerId,
                    customerCodeSnapshot = customer.customerCode,
                    performedByOverride = customer.customerCode,
                    createdAtMillis = now
                )
                DomainResult.Success(Unit)
            }
        } catch (e: Exception) {
            DomainResult.Failure(AuthError.DATABASE_ERROR)
        }
    }

    // --- Strictly Read-Only Customer Portal APIs ---

    override fun observeMyPortalProfile(): Flow<CustomerPortalProfile?> {
        return sessionPreferences.sessionStateFlow.flatMapLatest { session ->
            if (activeCustomerIdFromSession(session) == null) return@flatMapLatest flowOf(null)
            combine(
                observeAuthorizedCustomerContext(session),
                dairyProfileDao.observeAllDairyProfiles()
            ) { authCtx, dairies ->
                val ctx = authCtx ?: return@combine null
                val matchingDairy = dairies.firstOrNull {
                    it.dairyId == ctx.customer.dairyId &&
                        (ctx.customer.ownerId <= 0L || it.ownerId == ctx.customer.ownerId)
                } ?: dairies.firstOrNull { ctx.customer.ownerId > 0L && it.ownerId == ctx.customer.ownerId }
                CustomerPortalProfile(
                    customer = ctx.customer.toLedgerCustomerDomain(),
                    dairyProfile = matchingDairy?.toPortalDairyDomain(),
                    authAccount = ctx.mapping.toDomain()
                )
            }
        }
    }

    override fun observeMyMilkCollections(): Flow<List<MilkCollection>> {
        return sessionPreferences.sessionStateFlow.flatMapLatest { session ->
            val cid = activeCustomerIdFromSession(session) ?: return@flatMapLatest flowOf(emptyList())
            combine(
                observeAuthorizedCustomerContext(session),
                collectionDao.observeCollectionsForCustomer(cid),
                recycleBinDao.observeActiveOriginalIdsForTable("milk_collections")
            ) { authCtx, rows, inBinIds ->
                val ctx = authCtx ?: return@combine emptyList()
                val customerType = MilkType.fromCode(ctx.customer.milkType)
                deduplicateActiveCollections(
                    rows = rows,
                    inBinIds = inBinIds.toSet(),
                    customerType = customerType,
                    customerId = ctx.customer.customerId
                )
            }
        }
    }

    override fun observeMyPayments(): Flow<List<LedgerTransaction>> {
        return sessionPreferences.sessionStateFlow.flatMapLatest { session ->
            val cid = activeCustomerIdFromSession(session) ?: return@flatMapLatest flowOf(emptyList())
            combine(
                observeAuthorizedCustomerContext(session),
                ledgerDao.observePaymentsForCustomer(cid)
            ) { authCtx, rows ->
                if (authCtx == null) return@combine emptyList()
                rows.filter { it.customerId == cid }.map { it.toDomain() }
            }
        }
    }

    override fun observeMyLedgerTransactions(): Flow<List<LedgerTransactionWithBalance>> {
        return sessionPreferences.sessionStateFlow.flatMapLatest { session ->
            val cid = activeCustomerIdFromSession(session) ?: return@flatMapLatest flowOf(emptyList())
            combine(
                observeAuthorizedCustomerContext(session),
                ledgerDao.observeTransactionsForCustomer(cid)
            ) { authCtx, rows ->
                if (authCtx == null) return@combine emptyList()
                LedgerValidation.computeRunningBalances(
                    rows.filter { it.customerId == cid }.map { it.toDomain() }
                )
            }
        }
    }

    override fun observeMyFinancialSummary(): Flow<CustomerFinancialSummary?> {
        return sessionPreferences.sessionStateFlow.flatMapLatest { session ->
            val cid = activeCustomerIdFromSession(session) ?: return@flatMapLatest flowOf(null)
            combine(
                observeAuthorizedCustomerContext(session),
                ledgerDao.observeTransactionsForCustomer(cid),
                advanceDao.observeAdvancesForCustomer(cid),
                collectionDao.observeCollectionsForCustomer(cid),
                recycleBinDao.observeActiveOriginalIdsForTable("milk_collections")
            ) { authCtx, txEntities, advEntities, collEntities, inBinIds ->
                val ctx = authCtx ?: return@combine null
                val customer = ctx.customer.toLedgerCustomerDomain()
                val activeCollections = deduplicateActiveCollections(
                    rows = collEntities,
                    inBinIds = inBinIds.toSet(),
                    customerType = customer.milkType,
                    customerId = customer.customerId
                )
                LedgerValidation.computeFinancialSummary(
                    customer = customer,
                    transactions = txEntities.filter { it.customerId == cid }.map { it.toDomain() },
                    advances = advEntities.filter { it.customerId == cid }
                        .map { it.toDomain(customer.customerName, customer.customerCode) },
                    collections = activeCollections
                )
            }
        }
    }

    override fun observeMyAdvances(): Flow<List<CustomerAdvance>> {
        return sessionPreferences.sessionStateFlow.flatMapLatest { session ->
            val cid = activeCustomerIdFromSession(session) ?: return@flatMapLatest flowOf(emptyList())
            combine(
                observeAuthorizedCustomerContext(session),
                advanceDao.observeAdvancesForCustomer(cid)
            ) { authCtx, rows ->
                val customer = authCtx?.customer ?: return@combine emptyList()
                rows.filter { it.customerId == cid }
                    .map { it.toDomain(customer.customerName, customer.customerCode) }
            }
        }
    }

    override fun observeMyAdvanceAdjustments(): Flow<List<AdvanceAdjustment>> {
        return sessionPreferences.sessionStateFlow.flatMapLatest { session ->
            val cid = activeCustomerIdFromSession(session) ?: return@flatMapLatest flowOf(emptyList())
            combine(
                observeAuthorizedCustomerContext(session),
                adjustmentDao.observeAdjustmentsForCustomer(cid),
                ledgerDao.observeTransactionsForCustomer(cid)
            ) { authCtx, rows, txs ->
                if (authCtx == null) return@combine emptyList()
                val reversedIds = txs
                    .filter { it.status == LedgerTransactionStatus.REVERSED.name }
                    .map { it.transactionId }
                    .toSet()
                rows.filter { it.customerId == cid }.map { it.toDomain(reversedIds) }
            }
        }
    }

    override fun observeMyReceipts(): Flow<List<ReceiptRecord>> {
        return sessionPreferences.sessionStateFlow.flatMapLatest { session ->
            val cid = activeCustomerIdFromSession(session) ?: return@flatMapLatest flowOf(emptyList())
            combine(
                observeAuthorizedCustomerContext(session),
                receiptDao.observeReceiptsForCustomer(cid)
            ) { authCtx, rows ->
                val customer = authCtx?.customer?.toLedgerCustomerDomain() ?: return@combine emptyList()
                rows.filter { it.customerId == cid }.map { it.toPortalReceiptDomain(customer) }
            }
        }
    }

    override fun observeMySalarySlips(): Flow<List<CustomerSalarySlip>> {
        return sessionPreferences.sessionStateFlow.flatMapLatest { session ->
            val cid = activeCustomerIdFromSession(session) ?: return@flatMapLatest flowOf(emptyList())
            combine(
                observeAuthorizedCustomerContext(session),
                salarySlipDao.observeForCustomer(cid)
            ) { authCtx, rows ->
                val ctx = authCtx ?: return@combine emptyList()
                val customer = ctx.customer.toLedgerCustomerDomain()
                rows.filter { row ->
                    row.customerId == cid &&
                        (ctx.customer.dairyId <= 0L || row.dairyId <= 0L || row.dairyId == ctx.customer.dairyId) &&
                        matchesCustomerMilkType(customer.milkType, MilkType.fromCode(row.milkType))
                }.map { it.toPortalSalarySlipDomain(customer) }
            }
        }
    }

    override fun observeMyFeedLedgerDetail(): Flow<FeedCustomerLedgerDetail?> {
        return sessionPreferences.sessionStateFlow.flatMapLatest { session ->
            val cid = activeCustomerIdFromSession(session) ?: return@flatMapLatest flowOf(null)
            combine(
                observeAuthorizedCustomerContext(session),
                animalFeedDao.observeOrdersForCustomer(cid),
                animalFeedDao.observeOrderItemsForCustomer(cid),
                animalFeedDao.observePaymentsForCustomer(cid),
                legacyFeedDao.observeAllActive()
            ) { authCtx, orderEntities, orderItems, paymentEntities, legacyEntities ->
                val ctx = authCtx ?: return@combine null
                val customer = ctx.customer.toLedgerCustomerDomain()
                val scopedOrders = orderEntities.filter {
                    !it.isDeleted &&
                        it.customerId == cid &&
                        (ctx.customer.dairyId <= 0L || it.dairyId <= 0L || it.dairyId == ctx.customer.dairyId)
                }
                val scopedOrderIds = scopedOrders.map { it.orderId }.toSet()
                val itemsByOrder = orderItems
                    .filter { it.orderId in scopedOrderIds }
                    .groupBy { it.orderId }
                val orders = scopedOrders.map { o ->
                    o.toDomain(itemsByOrder[o.orderId].orEmpty().map { it.toDomain() })
                }
                val payments = paymentEntities
                    .filter {
                        it.customerId == cid &&
                            (ctx.customer.dairyId <= 0L || it.dairyId <= 0L || it.dairyId == ctx.customer.dairyId)
                    }
                    .map { it.toDomain() }
                val legacy = legacyEntities
                    .filter { it.customerId == cid && it.isDeleted == 0 }
                    .map { it.toLegacyFeedDomain() }
                val summary = AnimalFeedValidation.computeCustomerSummaries(
                    customers = listOf(customer),
                    orders = orders,
                    payments = payments,
                    legacySales = legacy
                ).first()
                val entries = AnimalFeedValidation.buildCustomerLedgerEntries(
                    orders = orders,
                    payments = payments,
                    legacySales = legacy
                )
                FeedCustomerLedgerDetail(
                    summary = summary,
                    orders = orders,
                    payments = payments,
                    legacySales = legacy,
                    entries = entries
                )
            }
        }
    }

    override suspend fun getMyMonthlyStatement(
        month: Int,
        year: Int
    ): DomainResult<MonthlyCustomerStatementData> = withContext(Dispatchers.IO) {
        val customer = requireActiveCustomerSession()
            ?: return@withContext DomainResult.Failure(AuthError.UNAUTHORIZED_ACCESS)
        val repo = resolvedReceiptRepository
            ?: return@withContext DomainResult.Failure(AuthError.DATABASE_ERROR)

        val data = repo.getMonthlyStatementData(customer.customerId, month, year)
            ?: return@withContext DomainResult.Failure(AuthError.CUSTOMER_NOT_FOUND)

        val customerType = MilkType.fromCode(customer.milkType)
        val filteredCollections = data.collections.filter { matchesCustomerMilkType(customerType, it.milkType) }
        DomainResult.Success(data.copy(collections = filteredCollections))
    }

    override suspend fun getMyTenDaySlip(
        startDate: String,
        endDate: String
    ): DomainResult<TenDayMilkSlipData> = withContext(Dispatchers.IO) {
        val customer = requireActiveCustomerSession()
            ?: return@withContext DomainResult.Failure(AuthError.UNAUTHORIZED_ACCESS)
        val repo = resolvedReceiptRepository
            ?: return@withContext DomainResult.Failure(AuthError.DATABASE_ERROR)

        val data = repo.getTenDayMilkSlipData(customer.customerId, startDate, endDate)
            ?: return@withContext DomainResult.Failure(AuthError.CUSTOMER_NOT_FOUND)

        val customerType = MilkType.fromCode(customer.milkType)
        val filteredRows = data.dailyRows.filter { matchesCustomerMilkType(customerType, it.milkType) }
        val cowAllowed = matchesCustomerMilkType(customerType, MilkType.COW)
        val buffaloAllowed = matchesCustomerMilkType(customerType, MilkType.BUFFALO)
        DomainResult.Success(
            data.copy(
                dailyRows = filteredRows,
                cowDailyRows = if (cowAllowed) data.cowDailyRows else emptyList(),
                cowTotals = if (cowAllowed) data.cowTotals else null,
                buffaloDailyRows = if (buffaloAllowed) data.buffaloDailyRows else emptyList(),
                buffaloTotals = if (buffaloAllowed) data.buffaloTotals else null
            )
        )
    }

    override fun observeMyCloudSlips(): Flow<List<CustomerCloudSlipMetadata>> {
        val service = resolvedCloudSlipService ?: return flowOf(emptyList())
        return sessionPreferences.sessionStateFlow.flatMapLatest { session ->
            val cid = activeCustomerIdFromSession(session) ?: return@flatMapLatest flowOf(emptyList())
            val dairyId = session.dairyId ?: 1L
            combine(
                observeAuthorizedCustomerContext(session),
                service.observeCustomerSlips(dairyId, cid)
            ) { authCtx, slips ->
                val customer = authCtx?.customer ?: return@combine emptyList()
                val allowedType = MilkType.fromCode(customer.milkType)
                slips.filter { slip ->
                    slip.customerId == customer.customerId &&
                        (customer.dairyId <= 0L || slip.dairyId == customer.dairyId) &&
                        (slip.milkTypeCode == "BOTH" || matchesCustomerMilkType(allowedType, MilkType.fromCode(slip.milkTypeCode)))
                }
            }
        }
    }

    override suspend fun downloadMyCloudSlipPdf(slipId: String): DomainResult<File> =
        withContext(Dispatchers.IO) {
            val customer = requireActiveCustomerSession()
                ?: return@withContext DomainResult.Failure(AuthError.UNAUTHORIZED_ACCESS)
            val service = resolvedCloudSlipService
                ?: return@withContext DomainResult.Failure(AuthError.DATABASE_ERROR)
            val meta = service.store.getBySlipId(slipId)
                ?: return@withContext DomainResult.Failure(AuthError.CUSTOMER_NOT_FOUND)
            if (meta.customerId != customer.customerId ||
                (customer.dairyId > 0L && meta.dairyId != customer.dairyId)
            ) {
                return@withContext DomainResult.Failure(AuthError.UNAUTHORIZED_ACCESS)
            }
            val file = service.downloadSlipPdf(slipId)
                ?: return@withContext DomainResult.Failure(AuthError.DATABASE_ERROR)
            DomainResult.Success(file)
        }

    override suspend fun refreshMyCloudSlips(): DomainResult<Int> = withContext(Dispatchers.IO) {
        val customer = requireActiveCustomerSession()
            ?: return@withContext DomainResult.Failure(AuthError.UNAUTHORIZED_ACCESS)
        val service = resolvedCloudSlipService
            ?: return@withContext DomainResult.Failure(AuthError.DATABASE_ERROR)
        val dairyProfile = dairyProfileDao.getDairyProfileByOwnerId(customer.ownerId)
            ?: dairyProfileDao.getDairyProfile()
        val dairyCode = dairyProfile?.tenantDairyCode?.takeIf { it.isNotBlank() }
            ?: dairyProfile?.dairyCode?.takeIf { it.isNotBlank() }
            ?: "DRY_${customer.dairyId.toString().padStart(5, '0')}"
        val linkedCustomerUid = runCatching {
            authMappingDao.getByCustomerId(customer.customerId)?.authUid
        }.getOrNull()
        val pulled = service.pullCustomerSlipsIfSignedIn(
            dairyId = customer.dairyId.coerceAtLeast(1L),
            dairyCode = dairyCode,
            customerId = customer.customerId,
            customerUid = linkedCustomerUid
        )
        DomainResult.Success(pulled)
    }

    private fun SalarySlipEntity.toPortalSalarySlipDomain(customer: Customer): CustomerSalarySlip = CustomerSalarySlip(
        salarySlipId = salarySlipId,
        ownerId = ownerId,
        dairyId = dairyId,
        customerId = customerId,
        customerCode = customer.customerCode,
        customerName = customer.customerName,
        slipNumber = slipNumber,
        milkType = MilkType.fromCode(milkType),
        periodStartDate = periodStartDate,
        periodEndDate = periodEndDate,
        totalEntries = totalEntries,
        totalLiters = totalLiters,
        avgFat = avgFat,
        avgSnf = avgSnf,
        ratePerLiter = CollectionMoneyCalculator.parseBigDecimalOrNull(ratePerLiterText) ?: LedgerValidation.ZERO,
        milkAmount = CollectionMoneyCalculator.parseBigDecimalOrNull(milkAmountText) ?: LedgerValidation.ZERO,
        openingBalance = CollectionMoneyCalculator.parseBigDecimalOrNull(openingBalanceText) ?: LedgerValidation.ZERO,
        deductions = CollectionMoneyCalculator.parseBigDecimalOrNull(deductionsText) ?: LedgerValidation.ZERO,
        advancesAdjusted = CollectionMoneyCalculator.parseBigDecimalOrNull(advancesAdjustedText) ?: LedgerValidation.ZERO,
        netPayable = CollectionMoneyCalculator.parseBigDecimalOrNull(netPayableText) ?: LedgerValidation.ZERO,
        closingDue = CollectionMoneyCalculator.parseBigDecimalOrNull(closingDueText) ?: LedgerValidation.ZERO,
        remarks = remarks,
        isManuallyEdited = isManuallyEdited,
        modifiedBy = modifiedBy,
        modifiedAt = modifiedAt,
        recordVersion = recordVersion,
        syncStatus = syncStatus,
        createdAt = createdAt,
        updatedAt = updatedAt
    )

    private data class AuthorizedCustomerContext(
        val customer: CustomerEntity,
        val mapping: CustomerAuthMappingEntity
    )

    private fun observeAuthorizedCustomerContext(session: SessionState): Flow<AuthorizedCustomerContext?> {
        val cid = activeCustomerIdFromSession(session) ?: return flowOf(null)
        return combine(
            customerDao.observeCustomerById(cid),
            authMappingDao.observeByCustomerId(cid),
            ownerDao.observeOwnerById(session.ownerId ?: 0L)
        ) { custEntity, mappingEntity, ownerEntity ->
            if (isAuthorizedCustomerRecord(session, custEntity, mappingEntity, ownerEntity)) {
                AuthorizedCustomerContext(custEntity!!, mappingEntity!!)
            } else {
                null
            }
        }
    }

    private fun isAuthorizedCustomerRecord(
        session: SessionState,
        custEntity: CustomerEntity?,
        mapping: CustomerAuthMappingEntity?,
        owner: OwnerEntity?
    ): Boolean {
        if (!session.isLoggedIn || session.role != SessionRole.CUSTOMER || session.customerId == null) {
            return false
        }
        if (custEntity == null || custEntity.isDeleted || custEntity.status != CustomerStatus.ACTIVE.name) {
            return false
        }
        if (custEntity.customerId != session.customerId) {
            return false
        }
        if (session.ownerId != null && custEntity.ownerId > 0L && custEntity.ownerId != session.ownerId) {
            return false
        }
        if (session.dairyId != null && custEntity.dairyId > 0L && custEntity.dairyId != session.dairyId) {
            return false
        }
        if (mapping == null || !mapping.loginEnabled || mapping.accountStatus != CustomerStatus.ACTIVE.name) {
            return false
        }
        if (mapping.sessionVersion != session.sessionVersion) {
            return false
        }
        if (mapping.ownerId > 0L && custEntity.ownerId > 0L && mapping.ownerId != custEntity.ownerId) {
            return false
        }
        if (mapping.dairyId > 0L && custEntity.dairyId > 0L && mapping.dairyId != custEntity.dairyId) {
            return false
        }
        if (owner != null && owner.accountStatus != AccountStatus.ACTIVE.name) {
            return false
        }
        return true
    }

    private fun deduplicateActiveCollections(
        rows: List<MilkCollectionEntity>,
        inBinIds: Set<Long>,
        customerType: MilkType,
        customerId: Long
    ): List<MilkCollection> {
        val activeRows = rows.filter { row ->
            !row.isDeleted &&
                !row.isReversed &&
                row.collectionId !in inBinIds &&
                row.customerId == customerId &&
                matchesCustomerMilkType(customerType, MilkType.fromCode(row.milkType))
        }.sortedWith(
            compareByDescending<MilkCollectionEntity> { it.recordVersion }
                .thenByDescending { it.modifiedAt }
                .thenByDescending { it.collectionId }
        )

        val seenSyncUuids = HashSet<String>()
        val seenSlotKeys = HashSet<String>()
        val deduplicated = ArrayList<MilkCollection>(activeRows.size)
        for (row in activeRows) {
            val syncKey = row.syncUuid.trim()
            if (syncKey.isNotEmpty() && !seenSyncUuids.add(syncKey)) {
                continue
            }
            val slotKey = "${row.customerId}|${row.collectionDate}|${row.session}|${row.milkType}"
            if (!seenSlotKeys.add(slotKey)) {
                continue
            }
            deduplicated.add(row.toLedgerCollectionDomain())
        }
        return deduplicated.sortedWith(
            compareByDescending<MilkCollection> { it.collectionDate }
                .thenByDescending { it.createdAt }
                .thenByDescending { it.collectionId }
        )
    }

    private fun activeCustomerIdFromSession(session: SessionState): Long? {
        return if (session.isLoggedIn && session.role == SessionRole.CUSTOMER) session.customerId else null
    }

    private suspend fun requireActiveOwnerSession(): OwnerEntity? {
        val session = sessionPreferences.getSessionState()
        if (!session.isLoggedIn || session.role != SessionRole.OWNER || session.ownerId == null) {
            return null
        }
        val owner = ownerDao.getOwnerById(session.ownerId) ?: return null
        return if (owner.accountStatus == AccountStatus.ACTIVE.name) owner else null
    }

    private suspend fun requireActiveCustomerSession(): CustomerEntity? {
        val session = sessionPreferences.getSessionState()
        if (!session.isLoggedIn || session.role != SessionRole.CUSTOMER || session.customerId == null) {
            return null
        }
        val customer = customerDao.getCustomerById(session.customerId) ?: return null
        val mapping = authMappingDao.getByCustomerId(customer.customerId)
        val owner = (session.ownerId ?: customer.ownerId.takeIf { it > 0L })?.let { ownerDao.getOwnerById(it) }
        return if (isAuthorizedCustomerRecord(session, customer, mapping, owner)) customer else null
    }

    private fun matchesCustomerMilkType(customerType: MilkType, collectionType: MilkType): Boolean {
        return when (customerType) {
            MilkType.COW -> collectionType == MilkType.COW
            MilkType.BUFFALO -> collectionType == MilkType.BUFFALO
            MilkType.BOTH -> collectionType == MilkType.COW || collectionType == MilkType.BUFFALO
        }
    }

    private suspend fun allocateNextUniqueCustomerCodeLocked(): String {
        val seq = customerDao.getSequence()?.lastNumber ?: 0L
        val maxId = customerDao.getMaxCustomerId()
        var nextNumber = maxOf(seq, maxId) + 1L
        var code = String.format(Locale.US, "CUST-%05d", nextNumber)
        while (customerDao.countByCustomerCode(code) > 0) {
            nextNumber++
            code = String.format(Locale.US, "CUST-%05d", nextNumber)
        }
        customerDao.upsertSequence(CustomerSequenceEntity(seqId = 1L, lastNumber = nextNumber))
        return code
    }
}

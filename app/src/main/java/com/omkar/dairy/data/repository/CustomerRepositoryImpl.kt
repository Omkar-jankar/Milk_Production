package com.omkar.dairy.data.repository

import android.content.Context
import androidx.room.withTransaction
import com.omkar.dairy.data.audit.AuditRecorder
import com.omkar.dairy.data.entity.ApplicationActivityEntity
import com.omkar.dairy.data.entity.CustomerAuditLogEntity
import com.omkar.dairy.data.entity.CustomerEntity
import com.omkar.dairy.data.entity.CustomerSequenceEntity
import com.omkar.dairy.data.entity.RecycleBinEntity
import com.omkar.dairy.data.local.OmkarDairyDatabase
import com.omkar.dairy.data.local.SessionPreferences
import com.omkar.dairy.data.security.SecurityCoordinator
import com.omkar.dairy.data.sync.SyncQueueEnqueuer
import com.omkar.dairy.data.sync.SyncScheduler
import com.omkar.dairy.domain.model.ActivityLogItem
import com.omkar.dairy.domain.model.AuditActionType
import com.omkar.dairy.domain.model.AuditModule
import com.omkar.dairy.domain.model.Customer
import com.omkar.dairy.domain.model.CustomerError
import com.omkar.dairy.domain.model.CustomerFilterOption
import com.omkar.dairy.domain.model.CustomerFilterQuery
import com.omkar.dairy.domain.model.CustomerResult
import com.omkar.dairy.domain.model.CustomerStatus
import com.omkar.dairy.domain.model.MilkType
import com.omkar.dairy.domain.model.RecycleBinCategory
import com.omkar.dairy.domain.model.RecycleBinStatus
import com.omkar.dairy.domain.model.SessionRole
import com.omkar.dairy.domain.model.SyncRecordStatus
import com.omkar.dairy.domain.repository.CustomerRepository
import com.omkar.dairy.domain.usecase.ValidationUseCases
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun CustomerEntity.toDomain() = Customer(
    customerId = customerId,
    customerCode = customerCode,
    customerName = customerName,
    mobileNumber = mobileNumber,
    normalizedMobileNumber = normalizedMobileNumber,
    village = village,
    fullAddress = fullAddress,
    milkType = MilkType.fromCode(milkType),
    accountStartDate = accountStartDate,
    status = CustomerStatus.fromCode(status),
    remarks = remarks,
    createdAt = createdAt,
    updatedAt = updatedAt
)

@OptIn(ExperimentalCoroutinesApi::class)
class CustomerRepositoryImpl(
    private val database: OmkarDairyDatabase,
    private val context: Context? = null,
    private val sessionPreferences: SessionPreferences? = null
) : CustomerRepository {

    private val customerDao = database.customerDao()
    private val customerAuthMappingDao = database.customerAuthMappingDao()
    private val customerOtpDao = database.customerOtpChallengeDao()
    private val customerAuditDao = database.customerAuditLogDao()
    private val settingsDao = database.appSettingsDao()
    private val activityDao = database.applicationActivityDao()
    private val recycleBinDao = database.recycleBinDao()

    override fun observeCustomers(query: CustomerFilterQuery): Flow<List<Customer>> {
        val (statusFilter, milkFilter) = resolveFilters(query.filterOption)
        val cleanQuery = query.searchQuery.trim()
        val limit = query.limit.coerceAtLeast(1)
        val flow = if (sessionPreferences == null) {
            customerDao.observeFilteredCustomers(
                query = cleanQuery,
                statusFilter = statusFilter,
                milkTypeFilter = milkFilter,
                sortBy = query.sortOption.name,
                limit = limit
            )
        } else {
            sessionPreferences.sessionStateFlow.flatMapLatest { session ->
                when {
                    !session.isLoggedIn -> kotlinx.coroutines.flow.flowOf(emptyList())
                    session.role == SessionRole.OWNER && session.ownerId != null -> {
                        customerDao.observeFilteredCustomersByOwner(
                            ownerId = session.ownerId,
                            query = cleanQuery,
                            statusFilter = statusFilter,
                            milkTypeFilter = milkFilter,
                            sortBy = query.sortOption.name,
                            limit = limit
                        )
                    }
                    session.role == SessionRole.ADMIN -> {
                        customerDao.observeFilteredCustomers(
                            query = cleanQuery,
                            statusFilter = statusFilter,
                            milkTypeFilter = milkFilter,
                            sortBy = query.sortOption.name,
                            limit = limit
                        )
                    }
                    else -> kotlinx.coroutines.flow.flowOf(emptyList())
                }
            }
        }
        return flow.map { list -> list.map { it.toDomain() } }
    }

    override fun observeFilteredCount(query: CustomerFilterQuery): Flow<Int> {
        val (statusFilter, milkFilter) = resolveFilters(query.filterOption)
        val cleanQuery = query.searchQuery.trim()
        return if (sessionPreferences == null) {
            customerDao.observeFilteredCustomerCount(
                query = cleanQuery,
                statusFilter = statusFilter,
                milkTypeFilter = milkFilter
            )
        } else {
            sessionPreferences.sessionStateFlow.flatMapLatest { session ->
                when {
                    !session.isLoggedIn -> kotlinx.coroutines.flow.flowOf(0)
                    session.role == SessionRole.OWNER && session.ownerId != null -> {
                        customerDao.observeFilteredCustomerCountByOwner(
                            ownerId = session.ownerId,
                            query = cleanQuery,
                            statusFilter = statusFilter,
                            milkTypeFilter = milkFilter
                        )
                    }
                    session.role == SessionRole.ADMIN -> {
                        customerDao.observeFilteredCustomerCount(
                            query = cleanQuery,
                            statusFilter = statusFilter,
                            milkTypeFilter = milkFilter
                        )
                    }
                    else -> kotlinx.coroutines.flow.flowOf(0)
                }
            }
        }
    }

    override fun observeTotalCustomerCount(): Flow<Int> {
        return if (sessionPreferences == null) {
            customerDao.observeTotalCustomerCount()
        } else {
            sessionPreferences.sessionStateFlow.flatMapLatest { session ->
                when {
                    !session.isLoggedIn -> kotlinx.coroutines.flow.flowOf(0)
                    session.role == SessionRole.OWNER && session.ownerId != null -> {
                        customerDao.observeTotalCustomerCountByOwner(session.ownerId)
                    }
                    session.role == SessionRole.ADMIN -> {
                        customerDao.observeTotalCustomerCount()
                    }
                    else -> kotlinx.coroutines.flow.flowOf(0)
                }
            }
        }
    }

    override fun observeCustomerById(customerId: Long): Flow<Customer?> {
        val sp = sessionPreferences ?: return customerDao.observeCustomerById(customerId).map { it?.toDomain() }
        return sp.sessionStateFlow.flatMapLatest { session ->
            if (!session.isLoggedIn) {
                kotlinx.coroutines.flow.flowOf(null)
            } else {
                customerDao.observeCustomerById(customerId).map { entity ->
                    if (entity == null) null
                    else when (session.role) {
                        SessionRole.OWNER -> entity.takeIf { it.ownerId == session.ownerId }?.toDomain()
                        SessionRole.CUSTOMER -> entity.takeIf { it.customerId == session.customerId }?.toDomain()
                        SessionRole.ADMIN -> entity.toDomain()
                        SessionRole.NONE -> null
                    }
                }
            }
        }
    }

    override fun observeCustomerActivities(
        customerId: Long,
        limit: Int
    ): Flow<List<ActivityLogItem>> {
        return activityDao.observeCustomerActivities(customerId, limit).map { rows ->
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

    override fun observeActiveCustomersForCollection(): Flow<List<Customer>> {
        val flow = if (sessionPreferences == null) {
            customerDao.observeActiveCustomersForCollection()
        } else {
            sessionPreferences.sessionStateFlow.flatMapLatest { session ->
                when {
                    !session.isLoggedIn -> kotlinx.coroutines.flow.flowOf(emptyList())
                    session.role == SessionRole.OWNER && session.ownerId != null -> {
                        customerDao.observeActiveCustomersForCollectionByOwner(session.ownerId)
                    }
                    session.role == SessionRole.ADMIN -> {
                        customerDao.observeActiveCustomersForCollection()
                    }
                    else -> kotlinx.coroutines.flow.flowOf(emptyList())
                }
            }
        }
        return flow.map { list -> list.map { it.toDomain() } }
    }

    override suspend fun getCustomerById(customerId: Long): Customer? = withContext(Dispatchers.IO) {
        val entity = customerDao.getCustomerById(customerId) ?: return@withContext null
        val sp = sessionPreferences ?: return@withContext entity.toDomain()
        val session = sp.getSessionState()
        if (!session.isLoggedIn) return@withContext null
        when (session.role) {
            SessionRole.OWNER -> entity.takeIf { it.ownerId == session.ownerId }?.toDomain()
            SessionRole.CUSTOMER -> entity.takeIf { it.customerId == session.customerId }?.toDomain()
            SessionRole.ADMIN -> entity.toDomain()
            SessionRole.NONE -> null
        }
    }

    override suspend fun previewNextCustomerCode(): String = withContext(Dispatchers.IO) {
        val seq = customerDao.getSequence()?.lastNumber ?: 0L
        val maxId = customerDao.getMaxCustomerId()
        var candidate = maxOf(seq, maxId) + 1L
        var code = formatCustomerCode(candidate)
        while (customerDao.countByCustomerCode(code) > 0) {
            candidate++
            code = formatCustomerCode(candidate)
        }
        code
    }

    override suspend fun createCustomer(
        customerName: String,
        mobileNumber: String,
        village: String,
        fullAddress: String?,
        milkType: MilkType,
        accountStartDate: String,
        status: CustomerStatus,
        remarks: String?
    ): CustomerResult<Customer> = withContext(Dispatchers.IO) {
        val cleanName = customerName.trim()
        val normalizedMobile = ValidationUseCases.normalizeMobileNumber(mobileNumber)
        val cleanVillage = village.trim()

        if (!ValidationUseCases.validateCustomerName(cleanName)) {
            return@withContext CustomerResult.Failure(CustomerError.INVALID_NAME)
        }
        if (!ValidationUseCases.validateMobileNumber(normalizedMobile)) {
            return@withContext CustomerResult.Failure(CustomerError.INVALID_MOBILE)
        }
        if (!ValidationUseCases.validateNonEmptyField(cleanVillage)) {
            return@withContext CustomerResult.Failure(CustomerError.INVALID_VILLAGE)
        }

        try {
            val result = database.withTransaction {
                val session = sessionPreferences?.getSessionState()
                if (sessionPreferences != null) {
                    val check = SecurityCoordinator.validateCurrentOwnerSession(
                        database = database,
                        sessionPreferences = sessionPreferences,
                        featureName = "customer_create",
                        recordAuditOnFailure = true
                    )
                    if (check !is SecurityCoordinator.LocalSessionValidationResult.Valid) {
                        return@withTransaction CustomerResult.Failure(CustomerError.UNAUTHORIZED_ACCESS)
                    }
                } else if (session != null && session.isLoggedIn &&
                    (session.role == SessionRole.CUSTOMER || session.role == SessionRole.ADMIN)
                ) {
                    return@withTransaction CustomerResult.Failure(CustomerError.UNAUTHORIZED_ACCESS)
                }

                if (!GlobalMobileRegistryHelper.isMobileAvailableForActor(
                        database = database,
                        normalizedMobile = normalizedMobile,
                        targetRole = SessionRole.CUSTOMER,
                        excludeActorId = null
                    )
                ) {
                    return@withTransaction CustomerResult.Failure(CustomerError.DUPLICATE_MOBILE)
                }

                val resolvedOwnerId = if (session?.isLoggedIn == true && session.role == SessionRole.OWNER) {
                    session.ownerId ?: 1L
                } else {
                    database.ownerDao().getOwner()?.ownerId ?: 1L
                }
                val resolvedDairyId = if (session?.isLoggedIn == true && session.role == SessionRole.OWNER && session.dairyId != null) {
                    session.dairyId
                } else {
                    database.dairyProfileDao().getDairyProfileByOwnerId(resolvedOwnerId)?.dairyId ?: 1L
                }
                val code = allocateNextUniqueCustomerCodeLocked()
                val now = System.currentTimeMillis()
                val syncUuid = SyncQueueEnqueuer.newSyncUuid("CUST")
                val entity = CustomerEntity(
                    customerCode = code,
                    customerName = cleanName,
                    mobileNumber = normalizedMobile,
                    normalizedMobileNumber = normalizedMobile,
                    village = cleanVillage,
                    fullAddress = fullAddress?.trim()?.takeIf { it.isNotEmpty() },
                    milkType = milkType.name,
                    accountStartDate = accountStartDate.trim(),
                    status = status.name,
                    remarks = remarks?.trim()?.takeIf { it.isNotEmpty() },
                    createdAt = now,
                    updatedAt = now,
                    recordVersion = 1,
                    syncStatus = SyncRecordStatus.PENDING.name,
                    syncUuid = syncUuid,
                    ownerId = resolvedOwnerId,
                    dairyId = resolvedDairyId
                )
                val insertedId = customerDao.insertCustomer(entity)
                val savedEntity = entity.copy(customerId = insertedId)
                GlobalMobileRegistryHelper.claimMobile(
                    database = database,
                    normalizedMobile = normalizedMobile,
                    ownerRole = SessionRole.CUSTOMER,
                    actorId = insertedId,
                    ownerId = resolvedOwnerId,
                    dairyId = resolvedDairyId,
                    nowMillis = now
                )
                markLocalUpdateLocked(now)

                activityDao.insertActivity(
                    ApplicationActivityEntity(
                        action = "CUSTOMER_CREATED",
                        description = "Customer registered: $code - $cleanName",
                        createdAt = now,
                        customerId = insertedId
                    )
                )

                val newSnapshot = customerSnapshotJson(savedEntity)
                val audit = AuditRecorder.recordInTransaction(
                    database = database,
                    module = AuditModule.CUSTOMER,
                    action = AuditActionType.CUSTOMER_CREATED,
                    recordId = insertedId.toString(),
                    recordTitle = "$code - $cleanName",
                    previousValue = null,
                    newValue = newSnapshot,
                    diffSummary = "Created customer $code ($cleanName, $normalizedMobile, $cleanVillage, ${milkType.name})",
                    customerId = insertedId,
                    customerCodeSnapshot = code,
                    createdAtMillis = now
                )
                SyncQueueEnqueuer.enqueueCustomer(database, savedEntity, "CREATE", now)
                SyncQueueEnqueuer.enqueueAuditHistory(database, audit, now)

                CustomerResult.Success(savedEntity.toDomain())
            }
            if (result is CustomerResult.Success) {
                SyncScheduler.enqueueImmediateSync(context)
            }
            result
        } catch (e: Exception) {
            CustomerResult.Failure(CustomerError.DATABASE_ERROR)
        }
    }

    override suspend fun updateCustomer(
        customerId: Long,
        customerName: String,
        mobileNumber: String,
        village: String,
        fullAddress: String?,
        milkType: MilkType,
        accountStartDate: String,
        status: CustomerStatus,
        remarks: String?
    ): CustomerResult<Customer> = withContext(Dispatchers.IO) {
        val cleanName = customerName.trim()
        val normalizedMobile = ValidationUseCases.normalizeMobileNumber(mobileNumber)
        val cleanVillage = village.trim()

        if (!ValidationUseCases.validateCustomerName(cleanName)) {
            return@withContext CustomerResult.Failure(CustomerError.INVALID_NAME)
        }
        if (!ValidationUseCases.validateMobileNumber(normalizedMobile)) {
            return@withContext CustomerResult.Failure(CustomerError.INVALID_MOBILE)
        }
        if (!ValidationUseCases.validateNonEmptyField(cleanVillage)) {
            return@withContext CustomerResult.Failure(CustomerError.INVALID_VILLAGE)
        }

        try {
            val result = database.withTransaction {
                val session = sessionPreferences?.getSessionState()
                if (sessionPreferences != null) {
                    val check = SecurityCoordinator.validateCurrentOwnerSession(
                        database = database,
                        sessionPreferences = sessionPreferences,
                        featureName = "customer_update",
                        recordAuditOnFailure = true
                    )
                    if (check !is SecurityCoordinator.LocalSessionValidationResult.Valid) {
                        return@withTransaction CustomerResult.Failure(CustomerError.UNAUTHORIZED_ACCESS)
                    }
                } else if (session != null && session.isLoggedIn &&
                    (session.role == SessionRole.CUSTOMER || session.role == SessionRole.ADMIN)
                ) {
                    return@withTransaction CustomerResult.Failure(CustomerError.UNAUTHORIZED_ACCESS)
                }

                val existing = customerDao.getCustomerById(customerId)
                    ?: return@withTransaction CustomerResult.Failure(CustomerError.CUSTOMER_NOT_FOUND)
                if (existing.isDeleted) {
                    return@withTransaction CustomerResult.Failure(CustomerError.CUSTOMER_NOT_FOUND)
                }
                if (session != null && session.isLoggedIn && session.role == SessionRole.OWNER &&
                    existing.ownerId != session.ownerId
                ) {
                    return@withTransaction CustomerResult.Failure(CustomerError.UNAUTHORIZED_ACCESS)
                }

                if (!GlobalMobileRegistryHelper.isMobileAvailableForActor(
                        database = database,
                        normalizedMobile = normalizedMobile,
                        targetRole = SessionRole.CUSTOMER,
                        excludeActorId = customerId
                    )
                ) {
                    return@withTransaction CustomerResult.Failure(CustomerError.DUPLICATE_MOBILE)
                }

                val now = System.currentTimeMillis()
                val updated = existing.copy(
                    customerName = cleanName,
                    mobileNumber = normalizedMobile,
                    normalizedMobileNumber = normalizedMobile,
                    village = cleanVillage,
                    fullAddress = fullAddress?.trim()?.takeIf { it.isNotEmpty() },
                    milkType = milkType.name,
                    accountStartDate = accountStartDate.trim(),
                    status = status.name,
                    remarks = remarks?.trim()?.takeIf { it.isNotEmpty() },
                    updatedAt = now,
                    recordVersion = existing.recordVersion + 1,
                    syncStatus = SyncRecordStatus.PENDING.name,
                    syncUuid = existing.syncUuid.ifBlank { "CUST_${existing.customerId}" }
                )
                customerDao.updateCustomer(updated)
                GlobalMobileRegistryHelper.claimMobile(
                    database = database,
                    normalizedMobile = normalizedMobile,
                    ownerRole = SessionRole.CUSTOMER,
                    actorId = customerId,
                    ownerId = existing.ownerId,
                    dairyId = existing.dairyId,
                    nowMillis = now
                )
                customerAuthMappingDao.getByCustomerId(customerId)?.let { mapping ->
                    val statusBecameInactive = status != CustomerStatus.ACTIVE
                    val mobileChanged = existing.normalizedMobileNumber != normalizedMobile
                    val nextSessionVersion = if (statusBecameInactive || mobileChanged) {
                        mapping.sessionVersion + 1L
                    } else {
                        mapping.sessionVersion
                    }
                    customerAuthMappingDao.upsertMapping(
                        mapping.copy(
                            normalizedMobileNumber = normalizedMobile,
                            accountStatus = status.name,
                            sessionVersion = nextSessionVersion,
                            updatedAt = now
                        )
                    )
                    if (statusBecameInactive || mobileChanged) {
                        customerAuditDao.insertLog(
                            CustomerAuditLogEntity(
                                customerId = customerId,
                                customerCode = existing.customerCode,
                                ownerId = existing.ownerId,
                                dairyId = existing.dairyId,
                                actorRole = SessionRole.OWNER.name,
                                actorId = existing.ownerId,
                                action = "CUSTOMER_PROFILE_AUTH_SYNC",
                                details = "Updated auth mapping for ${existing.customerCode} (status=${status.name}, mobileChanged=$mobileChanged).",
                                createdAt = now
                            )
                        )
                    }
                }
                markLocalUpdateLocked(now)

                val details = buildString {
                    append("Customer updated: ${existing.customerCode} - $cleanName")
                    if (existing.normalizedMobileNumber != normalizedMobile) {
                        append(" (Mobile updated)")
                    }
                    if (existing.status != status.name) {
                        append(" (Status: ${status.name})")
                    }
                }
                activityDao.insertActivity(
                    ApplicationActivityEntity(
                        action = "CUSTOMER_UPDATED",
                        description = details,
                        createdAt = now,
                        customerId = customerId
                    )
                )

                val diffs = AuditRecorder.computeFieldDiffs(customerMap(existing), customerMap(updated))
                val audit = AuditRecorder.recordInTransaction(
                    database = database,
                    module = AuditModule.CUSTOMER,
                    action = AuditActionType.CUSTOMER_UPDATED,
                    recordId = customerId.toString(),
                    recordTitle = "${existing.customerCode} - $cleanName",
                    previousValue = customerSnapshotJson(existing),
                    newValue = customerSnapshotJson(updated),
                    diffSummary = AuditRecorder.formatDiffSummary(diffs, details),
                    customerId = customerId,
                    customerCodeSnapshot = existing.customerCode,
                    createdAtMillis = now
                )
                SyncQueueEnqueuer.enqueueCustomer(database, updated, "UPDATE", now)
                SyncQueueEnqueuer.enqueueAuditHistory(database, audit, now)

                CustomerResult.Success(updated.toDomain())
            }
            if (result is CustomerResult.Success) {
                SyncScheduler.enqueueImmediateSync(context)
            }
            result
        } catch (e: Exception) {
            CustomerResult.Failure(CustomerError.DATABASE_ERROR)
        }
    }

    override suspend fun setCustomerStatus(
        customerId: Long,
        newStatus: CustomerStatus
    ): CustomerResult<Unit> = withContext(Dispatchers.IO) {
        try {
            val result = database.withTransaction {
                val session = sessionPreferences?.getSessionState()
                if (sessionPreferences != null) {
                    val check = SecurityCoordinator.validateCurrentOwnerSession(
                        database = database,
                        sessionPreferences = sessionPreferences,
                        featureName = "customer_status",
                        recordAuditOnFailure = true
                    )
                    if (check !is SecurityCoordinator.LocalSessionValidationResult.Valid) {
                        return@withTransaction CustomerResult.Failure(CustomerError.UNAUTHORIZED_ACCESS)
                    }
                } else if (session != null && session.isLoggedIn &&
                    (session.role == SessionRole.CUSTOMER || session.role == SessionRole.ADMIN)
                ) {
                    return@withTransaction CustomerResult.Failure(CustomerError.UNAUTHORIZED_ACCESS)
                }
                val existing = customerDao.getCustomerById(customerId)
                    ?: return@withTransaction CustomerResult.Failure(CustomerError.CUSTOMER_NOT_FOUND)
                if (existing.isDeleted) {
                    return@withTransaction CustomerResult.Failure(CustomerError.CUSTOMER_NOT_FOUND)
                }
                if (session != null && session.isLoggedIn && session.role == SessionRole.OWNER &&
                    existing.ownerId != session.ownerId
                ) {
                    return@withTransaction CustomerResult.Failure(CustomerError.UNAUTHORIZED_ACCESS)
                }
                if (existing.status == newStatus.name) {
                    return@withTransaction CustomerResult.Success(Unit)
                }
                val now = System.currentTimeMillis()
                val updated = existing.copy(
                    status = newStatus.name,
                    updatedAt = now,
                    recordVersion = existing.recordVersion + 1,
                    syncStatus = SyncRecordStatus.PENDING.name,
                    syncUuid = existing.syncUuid.ifBlank { "CUST_${existing.customerId}" }
                )
                customerDao.updateCustomer(updated)
                customerAuthMappingDao.getByCustomerId(customerId)?.let { mapping ->
                    val bumpVersion = newStatus != CustomerStatus.ACTIVE
                    customerAuthMappingDao.upsertMapping(
                        mapping.copy(
                            accountStatus = newStatus.name,
                            sessionVersion = if (bumpVersion) mapping.sessionVersion + 1L else mapping.sessionVersion,
                            failedLoginAttempts = if (newStatus == CustomerStatus.ACTIVE) 0 else mapping.failedLoginAttempts,
                            lockedUntilMillis = if (newStatus == CustomerStatus.ACTIVE) null else mapping.lockedUntilMillis,
                            updatedAt = now
                        )
                    )
                    customerAuditDao.insertLog(
                        CustomerAuditLogEntity(
                            customerId = customerId,
                            customerCode = existing.customerCode,
                            ownerId = existing.ownerId,
                            dairyId = existing.dairyId,
                            actorRole = SessionRole.OWNER.name,
                            actorId = existing.ownerId,
                            action = if (newStatus == CustomerStatus.ACTIVE) "CUSTOMER_ACTIVATED" else "CUSTOMER_DEACTIVATED",
                            details = "Customer ${existing.customerCode} status changed to ${newStatus.name}.",
                            createdAt = now
                        )
                    )
                }
                markLocalUpdateLocked(now)
                val action = if (newStatus == CustomerStatus.ACTIVE) {
                    "CUSTOMER_ACTIVATED"
                } else {
                    "CUSTOMER_DEACTIVATED"
                }
                val verb = if (newStatus == CustomerStatus.ACTIVE) "activated" else "deactivated"
                activityDao.insertActivity(
                    ApplicationActivityEntity(
                        action = action,
                        description = "Customer $verb: ${existing.customerCode} - ${existing.customerName}",
                        createdAt = now,
                        customerId = customerId
                    )
                )
                val audit = AuditRecorder.recordInTransaction(
                    database = database,
                    module = AuditModule.CUSTOMER,
                    action = AuditActionType.CUSTOMER_UPDATED,
                    recordId = customerId.toString(),
                    recordTitle = "${existing.customerCode} - ${existing.customerName}",
                    previousValue = customerSnapshotJson(existing),
                    newValue = customerSnapshotJson(updated),
                    diffSummary = "status: ${existing.status} -> ${newStatus.name}",
                    customerId = customerId,
                    customerCodeSnapshot = existing.customerCode,
                    createdAtMillis = now
                )
                SyncQueueEnqueuer.enqueueCustomer(database, updated, "UPDATE", now)
                SyncQueueEnqueuer.enqueueAuditHistory(database, audit, now)
                CustomerResult.Success(Unit)
            }
            if (result is CustomerResult.Success) {
                SyncScheduler.enqueueImmediateSync(context)
            }
            result
        } catch (e: Exception) {
            CustomerResult.Failure(CustomerError.DATABASE_ERROR)
        }
    }

    override suspend fun softDeleteCustomer(
        customerId: Long,
        reason: String
    ): CustomerResult<Unit> = withContext(Dispatchers.IO) {
        val cleanReason = reason.trim()
        if (cleanReason.isEmpty()) {
            return@withContext CustomerResult.Failure(CustomerError.REASON_REQUIRED)
        }
        try {
            val result = database.withTransaction {
                val session = sessionPreferences?.getSessionState()
                if (sessionPreferences != null) {
                    val check = SecurityCoordinator.validateCurrentOwnerSession(
                        database = database,
                        sessionPreferences = sessionPreferences,
                        featureName = "customer_delete",
                        recordAuditOnFailure = true
                    )
                    if (check !is SecurityCoordinator.LocalSessionValidationResult.Valid) {
                        return@withTransaction CustomerResult.Failure(CustomerError.UNAUTHORIZED_ACCESS)
                    }
                } else if (session != null && session.isLoggedIn &&
                    (session.role == SessionRole.CUSTOMER || session.role == SessionRole.ADMIN)
                ) {
                    return@withTransaction CustomerResult.Failure(CustomerError.UNAUTHORIZED_ACCESS)
                }
                val existing = customerDao.getCustomerById(customerId)
                    ?: return@withTransaction CustomerResult.Failure(CustomerError.CUSTOMER_NOT_FOUND)
                if (existing.isDeleted) {
                    return@withTransaction CustomerResult.Failure(CustomerError.CUSTOMER_NOT_FOUND)
                }
                if (session != null && session.isLoggedIn && session.role == SessionRole.OWNER &&
                    existing.ownerId != session.ownerId
                ) {
                    return@withTransaction CustomerResult.Failure(CustomerError.UNAUTHORIZED_ACCESS)
                }

                val depCount = customerDao.countCollectionsForCustomer(customerId) +
                    customerDao.countLedgerTransactionsForCustomer(customerId) +
                    customerDao.countAdvancesForCustomer(customerId) +
                    customerDao.countAdvanceAdjustmentsForCustomer(customerId) +
                    customerDao.countReceiptsForCustomer(customerId)
                if (depCount > 0) {
                    return@withTransaction CustomerResult.Failure(CustomerError.CANNOT_DELETE_HAS_DEPENDENCIES)
                }

                val now = System.currentTimeMillis()
                val actor = AuditRecorder.resolveActorName(database)
                val snapshotJson = customerSnapshotJson(existing)
                val updated = existing.copy(
                    isDeleted = true,
                    deletedAt = now,
                    deletedBy = actor,
                    deletionReason = cleanReason,
                    updatedAt = now,
                    recordVersion = existing.recordVersion + 1,
                    syncStatus = SyncRecordStatus.PENDING.name,
                    syncUuid = existing.syncUuid.ifBlank { "CUST_${existing.customerId}" }
                )
                customerDao.updateCustomer(updated)
                GlobalMobileRegistryHelper.releaseActorMobile(database, SessionRole.CUSTOMER, customerId)
                customerOtpDao.invalidateActiveChallengesForCustomer(customerId)
                customerAuthMappingDao.getByCustomerId(customerId)?.let { mapping ->
                    customerAuthMappingDao.upsertMapping(
                        mapping.copy(
                            loginEnabled = false,
                            accountStatus = CustomerStatus.INACTIVE.name,
                            sessionVersion = mapping.sessionVersion + 1L,
                            updatedAt = now
                        )
                    )
                    customerAuditDao.insertLog(
                        CustomerAuditLogEntity(
                            customerId = customerId,
                            customerCode = existing.customerCode,
                            ownerId = existing.ownerId,
                            dairyId = existing.dairyId,
                            actorRole = SessionRole.OWNER.name,
                            actorId = existing.ownerId,
                            action = "CUSTOMER_SOFT_DELETED",
                            details = "Customer ${existing.customerCode} soft deleted; login disabled and mobile released.",
                            createdAt = now
                        )
                    )
                }
                markLocalUpdateLocked(now)

                val dateStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(now))
                val timeStr = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(now))
                val recycleEntity = RecycleBinEntity(
                    recycleUuid = SyncQueueEnqueuer.newSyncUuid("REC"),
                    category = RecycleBinCategory.CUSTOMER.name,
                    entityTable = "customers",
                    originalRecordId = customerId,
                    recordCodeOrKey = existing.customerCode,
                    displayTitle = "${existing.customerCode} • ${existing.customerName}",
                    displaySubtitle = "${existing.mobileNumber} • ${existing.village}",
                    snapshotJson = snapshotJson,
                    deletedAt = now,
                    deletedDate = dateStr,
                    deletedTime = timeStr,
                    deletedBy = actor,
                    deletionReason = cleanReason,
                    status = RecycleBinStatus.IN_BIN.name,
                    syncStatus = SyncRecordStatus.PENDING.name
                )
                val recId = recycleBinDao.insert(recycleEntity)
                val savedRecycle = recycleEntity.copy(recycleId = recId)

                activityDao.insertActivity(
                    ApplicationActivityEntity(
                        action = "CUSTOMER_DELETED",
                        description = "Customer moved to Recycle Bin: ${existing.customerCode} - ${existing.customerName}",
                        createdAt = now,
                        customerId = customerId,
                        previousValue = snapshotJson,
                        newValue = "Moved to Recycle Bin ($cleanReason)"
                    )
                )

                val audit = AuditRecorder.recordInTransaction(
                    database = database,
                    module = AuditModule.CUSTOMER,
                    action = AuditActionType.CUSTOMER_DELETED,
                    recordId = customerId.toString(),
                    recordTitle = "${existing.customerCode} - ${existing.customerName}",
                    previousValue = snapshotJson,
                    newValue = "IN_RECYCLE_BIN",
                    diffSummary = "isDeleted: false -> true",
                    reasonOrRemark = cleanReason,
                    customerId = customerId,
                    customerCodeSnapshot = existing.customerCode,
                    performedByOverride = actor,
                    createdAtMillis = now
                )

                SyncQueueEnqueuer.enqueueCustomer(database, updated, "SOFT_DELETE", now)
                SyncQueueEnqueuer.enqueueRecycleBin(database, savedRecycle, "CREATE", now)
                SyncQueueEnqueuer.enqueueAuditHistory(database, audit, now)
                CustomerResult.Success(Unit)
            }
            if (result is CustomerResult.Success) {
                SyncScheduler.enqueueImmediateSync(context)
            }
            result
        } catch (e: Exception) {
            CustomerResult.Failure(CustomerError.DATABASE_ERROR)
        }
    }

    private fun customerMap(entity: CustomerEntity): Map<String, Any?> = linkedMapOf(
        "customerCode" to entity.customerCode,
        "customerName" to entity.customerName,
        "mobileNumber" to entity.mobileNumber,
        "village" to entity.village,
        "fullAddress" to entity.fullAddress,
        "milkType" to entity.milkType,
        "accountStartDate" to entity.accountStartDate,
        "status" to entity.status,
        "remarks" to entity.remarks
    )

    private fun customerSnapshotJson(entity: CustomerEntity): String =
        AuditRecorder.snapshotJson(customerMap(entity))

    private suspend fun allocateNextUniqueCustomerCodeLocked(): String {
        val seq = customerDao.getSequence()?.lastNumber ?: 0L
        val maxId = customerDao.getMaxCustomerId()
        var nextNumber = maxOf(seq, maxId) + 1L
        var code = formatCustomerCode(nextNumber)
        while (customerDao.countByCustomerCode(code) > 0) {
            nextNumber++
            code = formatCustomerCode(nextNumber)
        }
        customerDao.upsertSequence(CustomerSequenceEntity(seqId = 1L, lastNumber = nextNumber))
        return code
    }

    private suspend fun markLocalUpdateLocked(now: Long) {
        settingsDao.getSettings()?.let { settings ->
            settingsDao.upsertSettings(
                settings.copy(lastLocalBackupAt = now, updatedAt = now)
            )
        }
    }

    private fun resolveFilters(option: CustomerFilterOption): Pair<String, String> {
        return when (option) {
            CustomerFilterOption.ALL -> "ALL" to "ALL"
            CustomerFilterOption.ACTIVE -> "ACTIVE" to "ALL"
            CustomerFilterOption.INACTIVE -> "INACTIVE" to "ALL"
            CustomerFilterOption.COW -> "ALL" to "COW"
            CustomerFilterOption.BUFFALO -> "ALL" to "BUFFALO"
            CustomerFilterOption.BOTH -> "ALL" to "BOTH"
        }
    }

    private fun formatCustomerCode(number: Long): String {
        return String.format(Locale.US, "CUST-%05d", number)
    }
}

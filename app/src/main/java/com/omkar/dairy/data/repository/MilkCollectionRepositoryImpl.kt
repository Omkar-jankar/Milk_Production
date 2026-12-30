package com.omkar.dairy.data.repository

import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import androidx.room.withTransaction
import com.omkar.dairy.data.audit.AuditRecorder
import com.omkar.dairy.data.entity.ApplicationActivityEntity
import com.omkar.dairy.data.entity.CustomerEntity
import com.omkar.dairy.data.entity.CustomerLedgerTransactionEntity
import com.omkar.dairy.data.entity.LedgerAuditEntity
import com.omkar.dairy.data.entity.MilkCollectionEntity
import com.omkar.dairy.data.entity.RecycleBinEntity
import com.omkar.dairy.data.local.OmkarDairyDatabase
import com.omkar.dairy.data.local.SessionPreferences
import com.omkar.dairy.data.security.SecurityCoordinator
import com.omkar.dairy.data.sync.SyncQueueEnqueuer
import com.omkar.dairy.data.sync.SyncScheduler
import com.omkar.dairy.domain.model.ActivityLogItem
import com.omkar.dairy.domain.model.AppLanguage
import com.omkar.dairy.domain.model.AttendanceDateReportRow
import com.omkar.dairy.domain.model.AttendanceReportData
import com.omkar.dairy.domain.model.AuditActionType
import com.omkar.dairy.domain.model.AuditModule
import com.omkar.dairy.domain.model.CollectionError
import com.omkar.dairy.domain.model.CollectionFilterQuery
import com.omkar.dairy.domain.model.CollectionResult
import com.omkar.dairy.domain.model.CollectionSession
import com.omkar.dairy.domain.model.CollectionSummary
import com.omkar.dairy.domain.model.CollectionValidationConfig
import com.omkar.dairy.domain.model.CustomerAttendanceRow
import com.omkar.dairy.domain.model.CustomerAttendanceSummary
import com.omkar.dairy.domain.model.CustomerStatus
import com.omkar.dairy.domain.model.LedgerSourceType
import com.omkar.dairy.domain.model.LedgerTransactionStatus
import com.omkar.dairy.domain.model.LedgerTransactionType
import com.omkar.dairy.domain.model.MilkCollection
import com.omkar.dairy.domain.model.MilkType
import com.omkar.dairy.domain.model.RateStatus
import com.omkar.dairy.domain.model.ReceiptType
import com.omkar.dairy.domain.model.RecycleBinCategory
import com.omkar.dairy.domain.model.RecycleBinStatus
import com.omkar.dairy.domain.model.SyncRecordStatus
import com.omkar.dairy.domain.rate.CollectionMoneyCalculator
import com.omkar.dairy.domain.rate.RateLookupRequest
import com.omkar.dairy.domain.rate.RateLookupResult
import com.omkar.dairy.domain.rate.RatePendingReason
import com.omkar.dairy.domain.rate.RateProvider
import com.omkar.dairy.domain.repository.MilkCollectionRepository
import com.omkar.dairy.domain.repository.ReceiptRepository
import com.omkar.dairy.domain.usecase.CollectionValidation
import com.omkar.dairy.utils.DateTimeFormatterUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun MilkCollectionEntity.toDomain() = MilkCollection(
    collectionId = collectionId,
    customerId = customerId,
    customerCodeSnapshot = customerCodeSnapshot,
    customerNameSnapshot = customerNameSnapshot,
    mobileNumberSnapshot = mobileNumberSnapshot,
    collectionDate = collectionDate,
    session = CollectionSession.fromCode(session),
    milkType = MilkType.fromCode(milkType),
    liters = liters,
    fat = fat,
    snf = snf,
    ratePerLiter = CollectionMoneyCalculator.parseBigDecimalOrNull(ratePerLiter),
    totalAmount = CollectionMoneyCalculator.parseBigDecimalOrNull(totalAmount),
    rateStatus = RateStatus.fromCode(rateStatus),
    rateSourceId = rateSourceId,
    calculationVersion = calculationVersion,
    pendingReason = RatePendingReason.fromCode(pendingReason),
    createdAt = createdAt,
    modifiedAt = modifiedAt,
    isDeleted = isDeleted,
    isReversed = isReversed,
    reversedReason = reversedReason,
    reversedAt = reversedAt,
    correctedFromId = correctedFromId
)

class MilkCollectionRepositoryImpl(
    private val database: OmkarDairyDatabase,
    private val rateProvider: RateProvider,
    private val context: Context? = null,
    private val receiptRepositoryProvider: (() -> ReceiptRepository)? = null,
    private val sessionPreferences: SessionPreferences? = null
) : MilkCollectionRepository {

    private suspend fun isAuthorizedWrite(featureName: String): Boolean {
        val sp = sessionPreferences ?: return true
        val check = SecurityCoordinator.validateCurrentOwnerSession(
            database = database,
            sessionPreferences = sp,
            featureName = featureName,
            recordAuditOnFailure = true
        )
        return check is SecurityCoordinator.LocalSessionValidationResult.Valid
    }

    private val collectionDao = database.milkCollectionDao()
    private val customerDao = database.customerDao()
    private val settingsDao = database.appSettingsDao()
    private val activityDao = database.applicationActivityDao()
    private val rateChartDao = database.rateChartDao()
    private val ownerDao = database.ownerDao()
    private val ledgerDao = database.customerLedgerDao()
    private val ledgerAuditDao = database.ledgerAuditDao()
    private val recycleBinDao = database.recycleBinDao()

    override fun observeCollectionsForDate(dateIso: String): Flow<List<MilkCollection>> {
        return collectionDao.observeCollectionsForDate(dateIso).map { list ->
            list.map { it.toDomain() }
        }
    }

    override fun observeSummaryForDate(dateIso: String): Flow<CollectionSummary> {
        return observeCollectionsForDate(dateIso).map { items ->
            computeSummary(items.filter { !it.isReversed })
        }
    }

    override fun observeHistoryCollections(query: CollectionFilterQuery): Flow<List<MilkCollection>> {
        return collectionDao.observeHistoryCollections(
            startDate = query.startDate.trim(),
            endDate = query.endDate.trim(),
            sessionFilter = query.sessionFilter.name,
            milkTypeFilter = query.milkTypeFilter.name,
            rateStatusFilter = query.rateStatusFilter.name,
            customerIdFilter = query.customerIdFilter,
            query = query.searchQuery.trim(),
            limit = query.limit.coerceAtLeast(1)
        ).map { list -> list.map { it.toDomain() } }
    }

    override fun observeHistoryCount(query: CollectionFilterQuery): Flow<Int> {
        return collectionDao.observeHistoryCount(
            startDate = query.startDate.trim(),
            endDate = query.endDate.trim(),
            sessionFilter = query.sessionFilter.name,
            milkTypeFilter = query.milkTypeFilter.name,
            rateStatusFilter = query.rateStatusFilter.name,
            customerIdFilter = query.customerIdFilter,
            query = query.searchQuery.trim()
        )
    }

    override fun observeSummaryForQuery(query: CollectionFilterQuery): Flow<CollectionSummary> {
        return collectionDao.observeCollectionsForSummary(
            startDate = query.startDate.trim(),
            endDate = query.endDate.trim(),
            sessionFilter = query.sessionFilter.name,
            milkTypeFilter = query.milkTypeFilter.name,
            rateStatusFilter = query.rateStatusFilter.name,
            customerIdFilter = query.customerIdFilter,
            query = query.searchQuery.trim()
        ).map { list -> computeSummary(list.map { it.toDomain() }) }
    }

    override fun observeCollectionById(collectionId: Long): Flow<MilkCollection?> {
        return collectionDao.observeById(collectionId).map { it?.toDomain() }
    }

    override fun observeCollectionActivities(
        collectionId: Long,
        limit: Int
    ): Flow<List<ActivityLogItem>> {
        return activityDao.observeCollectionActivities(collectionId, limit).map { rows ->
            rows.map {
                ActivityLogItem(
                    activityId = it.activityId,
                    action = it.action,
                    description = it.description,
                    createdAt = it.createdAt,
                    previousValue = it.previousValue,
                    newValue = it.newValue
                )
            }
        }
    }

    override suspend fun getCollectionById(collectionId: Long): MilkCollection? =
        withContext(Dispatchers.IO) {
            collectionDao.getById(collectionId)?.toDomain()
        }

    override suspend fun getRecentValidCollectionsForVariation(
        customerId: Long,
        milkType: MilkType,
        excludeCollectionId: Long,
        limit: Int
    ): List<MilkCollection> = withContext(Dispatchers.IO) {
        if (customerId <= 0L || (milkType != MilkType.COW && milkType != MilkType.BUFFALO)) {
            return@withContext emptyList()
        }
        collectionDao.getRecentValidCollectionsForCustomerAndMilkType(
            customerId = customerId,
            milkType = milkType.name,
            excludeCollectionId = excludeCollectionId,
            limit = limit.coerceIn(1, 100)
        ).map { it.toDomain() }
    }

    override suspend fun previewRate(
        collectionDate: String,
        session: CollectionSession,
        milkType: MilkType,
        fat: Double,
        snf: Double
    ): RateLookupResult = withContext(Dispatchers.IO) {
        if (milkType != MilkType.COW && milkType != MilkType.BUFFALO) {
            return@withContext RateLookupResult.Pending(RatePendingReason.NO_ACTIVE_CHART_FOR_DATE)
        }
        rateProvider.lookupRate(
            RateLookupRequest(
                collectionDate = collectionDate,
                session = session,
                milkType = milkType,
                fat = fat,
                snf = snf
            )
        )
    }

    override suspend fun saveCollection(
        customerId: Long,
        collectionDate: String,
        session: CollectionSession,
        milkType: MilkType,
        liters: Double,
        fat: Double,
        snf: Double
    ): CollectionResult<MilkCollection> = withContext(Dispatchers.IO) {
        if (!isAuthorizedWrite("milk_collection_save")) {
            return@withContext CollectionResult.Failure(CollectionError.UNAUTHORIZED_ACCESS)
        }
        val cleanDate = collectionDate.trim()
        if (!DateTimeFormatterUtil.isValidIsoDate(cleanDate)) {
            return@withContext CollectionResult.Failure(CollectionError.INVALID_DATE)
        }
        if (milkType != MilkType.COW && milkType != MilkType.BUFFALO) {
            return@withContext CollectionResult.Failure(CollectionError.MILK_TYPE_NOT_ALLOWED)
        }
        if (!liters.isFinite() || liters <= 0.0) {
            return@withContext CollectionResult.Failure(CollectionError.INVALID_LITERS)
        }
        if (!fat.isFinite() || fat <= 0.0) {
            return@withContext CollectionResult.Failure(CollectionError.INVALID_FAT)
        }
        if (!snf.isFinite() || snf <= 0.0) {
            return@withContext CollectionResult.Failure(CollectionError.INVALID_SNF)
        }

        val rateResult = rateProvider.lookupRate(
            RateLookupRequest(
                collectionDate = cleanDate,
                session = session,
                milkType = milkType,
                fat = fat,
                snf = snf
            )
        )

        try {
            val result = database.withTransaction {
                val settings = settingsDao.getSettings()
                val config = CollectionValidationConfig(
                    allowFutureCollectionDate = settings?.allowFutureCollectionDate ?: false,
                    minFatLimit = settings?.minFatLimit,
                    maxFatLimit = settings?.maxFatLimit,
                    minSnfLimit = settings?.minSnfLimit,
                    maxSnfLimit = settings?.maxSnfLimit
                )

                if (!config.allowFutureCollectionDate &&
                    DateTimeFormatterUtil.isFutureIsoDate(cleanDate)
                ) {
                    return@withTransaction CollectionResult.Failure(CollectionError.FUTURE_DATE_NOT_ALLOWED)
                }

                if ((config.minFatLimit != null && fat < config.minFatLimit) ||
                    (config.maxFatLimit != null && fat > config.maxFatLimit)
                ) {
                    return@withTransaction CollectionResult.Failure(CollectionError.FAT_OUT_OF_RANGE)
                }
                if ((config.minSnfLimit != null && snf < config.minSnfLimit) ||
                    (config.maxSnfLimit != null && snf > config.maxSnfLimit)
                ) {
                    return@withTransaction CollectionResult.Failure(CollectionError.SNF_OUT_OF_RANGE)
                }

                val customer = customerDao.getCustomerById(customerId)
                    ?: return@withTransaction CollectionResult.Failure(CollectionError.CUSTOMER_REQUIRED)
                if (customer.isDeleted) {
                    return@withTransaction CollectionResult.Failure(CollectionError.CUSTOMER_REQUIRED)
                }
                if (customer.status != CustomerStatus.ACTIVE.name) {
                    return@withTransaction CollectionResult.Failure(CollectionError.CUSTOMER_INACTIVE)
                }

                val customerMilkType = MilkType.fromCode(customer.milkType)
                if (!CollectionValidation.isMilkTypeAllowedForCustomer(customerMilkType, milkType)) {
                    return@withTransaction CollectionResult.Failure(CollectionError.MILK_TYPE_NOT_ALLOWED)
                }

                val duplicate = collectionDao.findDuplicate(
                    customerId = customerId,
                    collectionDate = cleanDate,
                    session = session.name,
                    milkType = milkType.name
                )
                if (duplicate != null) {
                    return@withTransaction CollectionResult.Failure(CollectionError.DUPLICATE_ENTRY)
                }

                if (rateResult is RateLookupResult.Pending) {
                    return@withTransaction CollectionResult.Failure(CollectionError.RATE_NOT_AVAILABLE)
                }

                val now = System.currentTimeMillis()
                val rateColumns = buildRateFields(liters, rateResult)
                val syncUuid = SyncQueueEnqueuer.newSyncUuid("COL")

                val entity = MilkCollectionEntity(
                    customerId = customerId,
                    customerCodeSnapshot = customer.customerCode,
                    customerNameSnapshot = customer.customerName,
                    mobileNumberSnapshot = customer.mobileNumber,
                    collectionDate = cleanDate,
                    session = session.name,
                    milkType = milkType.name,
                    liters = liters,
                    fat = fat,
                    snf = snf,
                    ratePerLiter = rateColumns.rateText,
                    totalAmount = rateColumns.totalText,
                    rateStatus = rateColumns.rateStatus,
                    rateSourceId = rateColumns.rateSourceId,
                    calculationVersion = rateColumns.calculationVersion,
                    pendingReason = rateColumns.pendingReason,
                    createdAt = now,
                    modifiedAt = now,
                    recordVersion = 1,
                    syncStatus = SyncRecordStatus.PENDING.name,
                    syncUuid = syncUuid
                )
                val insertedId = collectionDao.insert(entity)
                if (rateResult is RateLookupResult.Calculated && rateResult.chartId != null) {
                    rateChartDao.markChartLockedUsed(rateResult.chartId)
                }
                markLocalUpdateLocked(now)

                val savedEntity = entity.copy(collectionId = insertedId)
                val actor = ownerDao.getOwner()?.ownerName ?: "Dairy Owner"
                MilkCollectionLedgerSync.syncInTransaction(
                    database = database,
                    collection = savedEntity,
                    actorName = actor,
                    now = now
                )
                activityDao.insertActivity(
                    ApplicationActivityEntity(
                        action = "COLLECTION_CREATED",
                        description = "Milk collected: ${customer.customerCode} (${customer.customerName}) • ${formatQty(liters)} L",
                        createdAt = now,
                        customerId = customerId,
                        collectionId = insertedId,
                        previousValue = null,
                        newValue = formatAuditSnapshot(savedEntity)
                    )
                )

                val audit = AuditRecorder.recordInTransaction(
                    database = database,
                    module = AuditModule.MILK_COLLECTION,
                    action = AuditActionType.MILK_COLLECTION_CREATED,
                    recordId = insertedId.toString(),
                    recordTitle = "${customer.customerCode} • $cleanDate (${session.name})",
                    previousValue = null,
                    newValue = collectionSnapshotJson(savedEntity),
                    diffSummary = formatAuditSnapshot(savedEntity),
                    customerId = customerId,
                    customerCodeSnapshot = customer.customerCode,
                    performedByOverride = actor,
                    createdAtMillis = now
                )
                SyncQueueEnqueuer.enqueueMilkCollection(database, savedEntity, "CREATE", now)
                SyncQueueEnqueuer.enqueueAuditHistory(database, audit, now)

                CollectionResult.Success(savedEntity.toDomain())
            }
            if (result is CollectionResult.Success) {
                SyncScheduler.enqueueImmediateSync(context)
            }
            result
        } catch (e: SQLiteConstraintException) {
            CollectionResult.Failure(CollectionError.DUPLICATE_ENTRY)
        } catch (e: Exception) {
            CollectionResult.Failure(CollectionError.DATABASE_ERROR)
        }
    }

    override suspend fun updateCollection(
        collectionId: Long,
        customerId: Long,
        collectionDate: String,
        session: CollectionSession,
        milkType: MilkType,
        liters: Double,
        fat: Double,
        snf: Double
    ): CollectionResult<MilkCollection> = withContext(Dispatchers.IO) {
        if (!isAuthorizedWrite("milk_collection_update")) {
            return@withContext CollectionResult.Failure(CollectionError.UNAUTHORIZED_ACCESS)
        }
        val cleanDate = collectionDate.trim()
        if (!DateTimeFormatterUtil.isValidIsoDate(cleanDate)) {
            return@withContext CollectionResult.Failure(CollectionError.INVALID_DATE)
        }
        if (milkType != MilkType.COW && milkType != MilkType.BUFFALO) {
            return@withContext CollectionResult.Failure(CollectionError.MILK_TYPE_NOT_ALLOWED)
        }
        if (!liters.isFinite() || liters <= 0.0) {
            return@withContext CollectionResult.Failure(CollectionError.INVALID_LITERS)
        }
        if (!fat.isFinite() || fat <= 0.0) {
            return@withContext CollectionResult.Failure(CollectionError.INVALID_FAT)
        }
        if (!snf.isFinite() || snf <= 0.0) {
            return@withContext CollectionResult.Failure(CollectionError.INVALID_SNF)
        }

        val rateResult = rateProvider.lookupRate(
            RateLookupRequest(
                collectionDate = cleanDate,
                session = session,
                milkType = milkType,
                fat = fat,
                snf = snf
            )
        )

        try {
            val result = database.withTransaction {
                val existing = collectionDao.getById(collectionId)
                    ?: return@withTransaction CollectionResult.Failure(CollectionError.RECORD_NOT_FOUND)
                if (existing.isDeleted) {
                    return@withTransaction CollectionResult.Failure(CollectionError.RECORD_NOT_FOUND)
                }
                if (existing.isReversed) {
                    return@withTransaction CollectionResult.Failure(CollectionError.ALREADY_REVERSED)
                }

                val settings = settingsDao.getSettings()
                val config = CollectionValidationConfig(
                    allowFutureCollectionDate = settings?.allowFutureCollectionDate ?: false,
                    minFatLimit = settings?.minFatLimit,
                    maxFatLimit = settings?.maxFatLimit,
                    minSnfLimit = settings?.minSnfLimit,
                    maxSnfLimit = settings?.maxSnfLimit
                )

                if (!config.allowFutureCollectionDate &&
                    DateTimeFormatterUtil.isFutureIsoDate(cleanDate)
                ) {
                    return@withTransaction CollectionResult.Failure(CollectionError.FUTURE_DATE_NOT_ALLOWED)
                }

                if ((config.minFatLimit != null && fat < config.minFatLimit) ||
                    (config.maxFatLimit != null && fat > config.maxFatLimit)
                ) {
                    return@withTransaction CollectionResult.Failure(CollectionError.FAT_OUT_OF_RANGE)
                }
                if ((config.minSnfLimit != null && snf < config.minSnfLimit) ||
                    (config.maxSnfLimit != null && snf > config.maxSnfLimit)
                ) {
                    return@withTransaction CollectionResult.Failure(CollectionError.SNF_OUT_OF_RANGE)
                }

                val customer = customerDao.getCustomerById(customerId)
                    ?: return@withTransaction CollectionResult.Failure(CollectionError.CUSTOMER_REQUIRED)

                if (customerId != existing.customerId &&
                    customer.status != CustomerStatus.ACTIVE.name
                ) {
                    return@withTransaction CollectionResult.Failure(CollectionError.CUSTOMER_INACTIVE)
                }

                val customerMilkType = MilkType.fromCode(customer.milkType)
                if (!CollectionValidation.isMilkTypeAllowedForCustomer(customerMilkType, milkType)) {
                    return@withTransaction CollectionResult.Failure(CollectionError.MILK_TYPE_NOT_ALLOWED)
                }

                val duplicate = collectionDao.findDuplicateExcludingId(
                    customerId = customerId,
                    collectionDate = cleanDate,
                    session = session.name,
                    milkType = milkType.name,
                    excludeCollectionId = collectionId
                )
                if (duplicate != null) {
                    return@withTransaction CollectionResult.Failure(CollectionError.DUPLICATE_ENTRY)
                }

                if (rateResult is RateLookupResult.Pending) {
                    return@withTransaction CollectionResult.Failure(CollectionError.RATE_NOT_AVAILABLE)
                }

                val now = System.currentTimeMillis()
                val rateColumns = buildRateFields(liters, rateResult)

                val codeSnap = if (customerId == existing.customerId) {
                    existing.customerCodeSnapshot
                } else {
                    customer.customerCode
                }
                val nameSnap = if (customerId == existing.customerId) {
                    existing.customerNameSnapshot
                } else {
                    customer.customerName
                }
                val mobileSnap = if (customerId == existing.customerId) {
                    existing.mobileNumberSnapshot
                } else {
                    customer.mobileNumber
                }

                val updated = existing.copy(
                    customerId = customerId,
                    customerCodeSnapshot = codeSnap,
                    customerNameSnapshot = nameSnap,
                    mobileNumberSnapshot = mobileSnap,
                    collectionDate = cleanDate,
                    session = session.name,
                    milkType = milkType.name,
                    liters = liters,
                    fat = fat,
                    snf = snf,
                    ratePerLiter = rateColumns.rateText,
                    totalAmount = rateColumns.totalText,
                    rateStatus = rateColumns.rateStatus,
                    rateSourceId = rateColumns.rateSourceId,
                    calculationVersion = rateColumns.calculationVersion,
                    pendingReason = rateColumns.pendingReason,
                    modifiedAt = now,
                    recordVersion = existing.recordVersion + 1,
                    syncStatus = SyncRecordStatus.PENDING.name,
                    syncUuid = existing.syncUuid.ifBlank { "COL_${existing.collectionId}" }
                )
                collectionDao.update(updated)
                if (rateResult is RateLookupResult.Calculated && rateResult.chartId != null) {
                    rateChartDao.markChartLockedUsed(rateResult.chartId)
                }
                val actor = ownerDao.getOwner()?.ownerName ?: "Dairy Owner"
                MilkCollectionLedgerSync.syncInTransaction(
                    database = database,
                    collection = updated,
                    actorName = actor,
                    now = now
                )
                markLocalUpdateLocked(now)

                activityDao.insertActivity(
                    ApplicationActivityEntity(
                        action = "COLLECTION_UPDATED",
                        description = "Collection updated: $codeSnap ($nameSnap) • ${formatQty(liters)} L",
                        createdAt = now,
                        customerId = customerId,
                        collectionId = collectionId,
                        previousValue = formatAuditSnapshot(existing),
                        newValue = formatAuditSnapshot(updated)
                    )
                )

                val diffs = AuditRecorder.computeFieldDiffs(collectionMap(existing), collectionMap(updated))
                val audit = AuditRecorder.recordInTransaction(
                    database = database,
                    module = AuditModule.MILK_COLLECTION,
                    action = AuditActionType.MILK_COLLECTION_UPDATED,
                    recordId = collectionId.toString(),
                    recordTitle = "$codeSnap • $cleanDate (${session.name})",
                    previousValue = collectionSnapshotJson(existing),
                    newValue = collectionSnapshotJson(updated),
                    diffSummary = AuditRecorder.formatDiffSummary(diffs, formatAuditSnapshot(updated)),
                    customerId = customerId,
                    customerCodeSnapshot = codeSnap,
                    performedByOverride = actor,
                    createdAtMillis = now
                )
                SyncQueueEnqueuer.enqueueMilkCollection(database, updated, "UPDATE", now)
                SyncQueueEnqueuer.enqueueAuditHistory(database, audit, now)

                CollectionResult.Success(updated.toDomain())
            }
            if (result is CollectionResult.Success) {
                SyncScheduler.enqueueImmediateSync(context)
                val existingReceipt = database.receiptDao().findBySource(
                    receiptType = ReceiptType.MILK_COLLECTION.name,
                    sourceTransactionId = collectionId
                )
                if (existingReceipt != null) {
                    val lang = AppLanguage.fromCode(settingsDao.getSettings()?.selectedLanguage)
                    runCatching {
                        receiptRepositoryProvider?.invoke()?.regenerateReceipt(existingReceipt.receiptId, lang)
                    }
                }
            }
            result
        } catch (e: SQLiteConstraintException) {
            CollectionResult.Failure(CollectionError.DUPLICATE_ENTRY)
        } catch (e: Exception) {
            CollectionResult.Failure(CollectionError.DATABASE_ERROR)
        }
    }

    override suspend fun softDeletePendingCollection(
        collectionId: Long,
        reason: String
    ): CollectionResult<Unit> = withContext(Dispatchers.IO) {
        if (!isAuthorizedWrite("milk_collection_delete_pending")) {
            return@withContext CollectionResult.Failure(CollectionError.UNAUTHORIZED_ACCESS)
        }
        val cleanReason = reason.trim()
        if (cleanReason.isEmpty()) {
            return@withContext CollectionResult.Failure(CollectionError.REASON_REQUIRED)
        }
        try {
            val result = database.withTransaction {
                val existing = collectionDao.getById(collectionId)
                    ?: return@withTransaction CollectionResult.Failure(CollectionError.RECORD_NOT_FOUND)
                if (existing.isDeleted) {
                    return@withTransaction CollectionResult.Failure(CollectionError.RECORD_NOT_FOUND)
                }
                if (existing.isReversed) {
                    return@withTransaction CollectionResult.Failure(CollectionError.ALREADY_REVERSED)
                }
                val receiptCount = collectionDao.countReceiptsForCollection(collectionId)
                val linkedLedger = ledgerDao.findBySource(LedgerSourceType.MILK_COLLECTION.name, collectionId)
                if (existing.rateStatus != RateStatus.PENDING.name || receiptCount > 0 || linkedLedger != null) {
                    return@withTransaction CollectionResult.Failure(CollectionError.CANNOT_DELETE_CONFIRMED_COLLECTION)
                }

                val now = System.currentTimeMillis()
                val actor = AuditRecorder.resolveActorName(database)
                val snapJson = collectionSnapshotJson(existing)
                val updated = existing.copy(
                    isDeleted = true,
                    deletedAt = now,
                    deletedBy = actor,
                    deletionReason = cleanReason,
                    modifiedAt = now,
                    recordVersion = existing.recordVersion + 1,
                    syncStatus = SyncRecordStatus.PENDING.name,
                    syncUuid = existing.syncUuid.ifBlank { "COL_${existing.collectionId}" }
                )
                collectionDao.update(updated)
                markLocalUpdateLocked(now)

                val dateStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(now))
                val timeStr = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(now))
                val recycleEntity = RecycleBinEntity(
                    recycleUuid = SyncQueueEnqueuer.newSyncUuid("REC"),
                    category = RecycleBinCategory.MILK_COLLECTION.name,
                    entityTable = "milk_collections",
                    originalRecordId = collectionId,
                    recordCodeOrKey = "COL-${existing.collectionId}",
                    displayTitle = "${existing.customerNameSnapshot} • ${formatQty(existing.liters)} L (${existing.milkType})",
                    displaySubtitle = "${existing.collectionDate} • ${existing.session} • PENDING",
                    snapshotJson = snapJson,
                    deletedAt = now,
                    deletedDate = dateStr,
                    deletedTime = timeStr,
                    deletedBy = actor,
                    deletionReason = cleanReason,
                    status = RecycleBinStatus.IN_BIN.name,
                    syncStatus = SyncRecordStatus.PENDING.name
                )
                val recId = recycleBinDao.insert(recycleEntity)
                val savedRec = recycleEntity.copy(recycleId = recId)

                activityDao.insertActivity(
                    ApplicationActivityEntity(
                        action = "COLLECTION_DELETED",
                        description = "Pending collection moved to Recycle Bin: ${existing.customerCodeSnapshot} • ${formatQty(existing.liters)} L",
                        createdAt = now,
                        customerId = existing.customerId,
                        collectionId = collectionId,
                        previousValue = formatAuditSnapshot(existing),
                        newValue = "Moved to Recycle Bin ($cleanReason)"
                    )
                )

                val audit = AuditRecorder.recordInTransaction(
                    database = database,
                    module = AuditModule.MILK_COLLECTION,
                    action = AuditActionType.MILK_COLLECTION_DELETED,
                    recordId = collectionId.toString(),
                    recordTitle = "${existing.customerCodeSnapshot} • ${existing.collectionDate}",
                    previousValue = snapJson,
                    newValue = "IN_RECYCLE_BIN",
                    diffSummary = "isDeleted: false -> true",
                    reasonOrRemark = cleanReason,
                    customerId = existing.customerId,
                    customerCodeSnapshot = existing.customerCodeSnapshot,
                    performedByOverride = actor,
                    createdAtMillis = now
                )
                SyncQueueEnqueuer.enqueueMilkCollection(database, updated, "SOFT_DELETE", now)
                SyncQueueEnqueuer.enqueueRecycleBin(database, savedRec, "CREATE", now)
                SyncQueueEnqueuer.enqueueAuditHistory(database, audit, now)
                CollectionResult.Success(Unit)
            }
            if (result is CollectionResult.Success) {
                SyncScheduler.enqueueImmediateSync(context)
            }
            result
        } catch (e: Exception) {
            CollectionResult.Failure(CollectionError.DATABASE_ERROR)
        }
    }

    override suspend fun softDeleteCollection(
        collectionId: Long,
        reason: String
    ): CollectionResult<Unit> = withContext(Dispatchers.IO) {
        if (!isAuthorizedWrite("milk_collection_delete")) {
            return@withContext CollectionResult.Failure(CollectionError.UNAUTHORIZED_ACCESS)
        }
        val cleanReason = reason.trim().ifEmpty { "Deleted by owner" }
        try {
            val result = database.withTransaction {
                val existing = collectionDao.getById(collectionId)
                    ?: return@withTransaction CollectionResult.Failure(CollectionError.RECORD_NOT_FOUND)
                if (existing.isDeleted) {
                    return@withTransaction CollectionResult.Failure(CollectionError.RECORD_NOT_FOUND)
                }
                if (existing.isReversed) {
                    return@withTransaction CollectionResult.Failure(CollectionError.ALREADY_REVERSED)
                }

                val now = System.currentTimeMillis()
                val actor = AuditRecorder.resolveActorName(database)
                val snapJson = collectionSnapshotJson(existing)
                val updated = existing.copy(
                    isDeleted = true,
                    deletedAt = now,
                    deletedBy = actor,
                    deletionReason = cleanReason,
                    modifiedAt = now,
                    recordVersion = existing.recordVersion + 1,
                    syncStatus = SyncRecordStatus.PENDING.name,
                    syncUuid = existing.syncUuid.ifBlank { "COL_${existing.collectionId}" }
                )
                collectionDao.update(updated)
                // If CALCULATED, cleanly void active MILK_EARNING ledger tx without deleting history.
                MilkCollectionLedgerSync.syncInTransaction(
                    database = database,
                    collection = updated,
                    actorName = actor,
                    now = now
                )
                markLocalUpdateLocked(now)

                val dateStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(now))
                val timeStr = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(now))
                val amountSubtitle = if (existing.rateStatus == RateStatus.CALCULATED.name && !existing.totalAmount.isNullOrBlank()) {
                    "CALCULATED • ₹${existing.totalAmount}"
                } else {
                    existing.rateStatus
                }
                val displayDate = DateTimeFormatterUtil.formatIndianDate(existing.collectionDate)
                val recycleEntity = RecycleBinEntity(
                    recycleUuid = SyncQueueEnqueuer.newSyncUuid("REC"),
                    category = RecycleBinCategory.MILK_COLLECTION.name,
                    entityTable = "milk_collections",
                    originalRecordId = collectionId,
                    recordCodeOrKey = "COL-${existing.collectionId}",
                    displayTitle = "${existing.customerNameSnapshot} • ${formatQty(existing.liters)} L (${existing.milkType})",
                    displaySubtitle = "$displayDate • ${existing.session} • $amountSubtitle",
                    snapshotJson = snapJson,
                    deletedAt = now,
                    deletedDate = dateStr,
                    deletedTime = timeStr,
                    deletedBy = actor,
                    deletionReason = cleanReason,
                    status = RecycleBinStatus.IN_BIN.name,
                    syncStatus = SyncRecordStatus.PENDING.name
                )
                val recId = recycleBinDao.insert(recycleEntity)
                val savedRec = recycleEntity.copy(recycleId = recId)

                activityDao.insertActivity(
                    ApplicationActivityEntity(
                        action = "COLLECTION_DELETED",
                        description = "Milk entry moved to Recycle Bin: ${existing.customerCodeSnapshot} • ${formatQty(existing.liters)} L (${existing.milkType})",
                        createdAt = now,
                        customerId = existing.customerId,
                        collectionId = collectionId,
                        previousValue = formatAuditSnapshot(existing),
                        newValue = "Moved to Recycle Bin ($cleanReason)"
                    )
                )

                val audit = AuditRecorder.recordInTransaction(
                    database = database,
                    module = AuditModule.MILK_COLLECTION,
                    action = AuditActionType.MILK_COLLECTION_DELETED,
                    recordId = collectionId.toString(),
                    recordTitle = "${existing.customerCodeSnapshot} • ${existing.collectionDate}",
                    previousValue = snapJson,
                    newValue = "IN_RECYCLE_BIN",
                    diffSummary = "isDeleted: false -> true (${existing.rateStatus})",
                    reasonOrRemark = cleanReason,
                    customerId = existing.customerId,
                    customerCodeSnapshot = existing.customerCodeSnapshot,
                    performedByOverride = actor,
                    createdAtMillis = now
                )
                SyncQueueEnqueuer.enqueueMilkCollection(database, updated, "SOFT_DELETE", now)
                SyncQueueEnqueuer.enqueueRecycleBin(database, savedRec, "CREATE", now)
                SyncQueueEnqueuer.enqueueAuditHistory(database, audit, now)
                CollectionResult.Success(Unit)
            }
            if (result is CollectionResult.Success) {
                SyncScheduler.enqueueImmediateSync(context)
            }
            result
        } catch (e: Exception) {
            CollectionResult.Failure(CollectionError.DATABASE_ERROR)
        }
    }

    override suspend fun softDeleteCollectionsBulk(
        collectionIds: List<Long>,
        reason: String
    ): CollectionResult<Int> = withContext(Dispatchers.IO) {
        if (!isAuthorizedWrite("milk_collection_bulk_delete")) {
            return@withContext CollectionResult.Failure(CollectionError.UNAUTHORIZED_ACCESS)
        }
        val cleanIds = collectionIds.distinct().filter { it > 0L }
        if (cleanIds.isEmpty()) {
            return@withContext CollectionResult.Failure(CollectionError.RECORD_NOT_FOUND)
        }
        val cleanReason = reason.trim().ifEmpty {
            return@withContext CollectionResult.Failure(CollectionError.REASON_REQUIRED)
        }
        try {
            val result = database.withTransaction {
                val now = System.currentTimeMillis()
                val actor = AuditRecorder.resolveActorName(database)
                val dateStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(now))
                val timeStr = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(now))
                var deletedCount = 0
                val deletedSummaryIds = mutableListOf<Long>()

                for (id in cleanIds) {
                    val existing = collectionDao.getById(id) ?: continue
                    if (existing.isDeleted || existing.isReversed) continue
                    val snapJson = collectionSnapshotJson(existing)
                    val updated = existing.copy(
                        isDeleted = true,
                        deletedAt = now,
                        deletedBy = actor,
                        deletionReason = cleanReason,
                        modifiedAt = now,
                        recordVersion = existing.recordVersion + 1,
                        syncStatus = SyncRecordStatus.PENDING.name,
                        syncUuid = existing.syncUuid.ifBlank { "COL_${existing.collectionId}" }
                    )
                    collectionDao.update(updated)
                    MilkCollectionLedgerSync.syncInTransaction(
                        database = database,
                        collection = updated,
                        actorName = actor,
                        now = now
                    )

                    val amountSubtitle = if (existing.rateStatus == RateStatus.CALCULATED.name && !existing.totalAmount.isNullOrBlank()) {
                        "CALCULATED • ₹${existing.totalAmount}"
                    } else {
                        existing.rateStatus
                    }
                    val displayDate = DateTimeFormatterUtil.formatIndianDate(existing.collectionDate)
                    val recycleEntity = RecycleBinEntity(
                        recycleUuid = SyncQueueEnqueuer.newSyncUuid("REC"),
                        category = RecycleBinCategory.MILK_COLLECTION.name,
                        entityTable = "milk_collections",
                        originalRecordId = id,
                        recordCodeOrKey = "COL-${existing.collectionId}",
                        displayTitle = "${existing.customerNameSnapshot} • ${formatQty(existing.liters)} L (${existing.milkType})",
                        displaySubtitle = "$displayDate • ${existing.session} • $amountSubtitle",
                        snapshotJson = snapJson,
                        deletedAt = now,
                        deletedDate = dateStr,
                        deletedTime = timeStr,
                        deletedBy = actor,
                        deletionReason = cleanReason,
                        status = RecycleBinStatus.IN_BIN.name,
                        syncStatus = SyncRecordStatus.PENDING.name
                    )
                    val recId = recycleBinDao.insert(recycleEntity)
                    val savedRec = recycleEntity.copy(recycleId = recId)

                    activityDao.insertActivity(
                        ApplicationActivityEntity(
                            action = "COLLECTION_BULK_DELETED",
                            description = "Bulk deleted to Recycle Bin: ${existing.customerCodeSnapshot} • ${formatQty(existing.liters)} L (${existing.milkType})",
                            createdAt = now,
                            customerId = existing.customerId,
                            collectionId = id,
                            previousValue = formatAuditSnapshot(existing),
                            newValue = "Moved to Recycle Bin ($cleanReason)"
                        )
                    )
                    SyncQueueEnqueuer.enqueueMilkCollection(database, updated, "SOFT_DELETE", now)
                    SyncQueueEnqueuer.enqueueRecycleBin(database, savedRec, "CREATE", now)
                    deletedCount++
                    deletedSummaryIds.add(id)
                }

                if (deletedCount == 0) {
                    return@withTransaction CollectionResult.Failure(CollectionError.RECORD_NOT_FOUND)
                }
                markLocalUpdateLocked(now)

                val bulkAudit = AuditRecorder.recordInTransaction(
                    database = database,
                    module = AuditModule.MILK_COLLECTION,
                    action = AuditActionType.MILK_COLLECTION_BULK_DELETED,
                    recordId = deletedSummaryIds.joinToString(","),
                    recordTitle = "Bulk delete ($deletedCount entries)",
                    previousValue = "ACTIVE:$deletedCount",
                    newValue = "IN_RECYCLE_BIN:$deletedCount",
                    diffSummary = "Bulk soft-deleted IDs: ${deletedSummaryIds.joinToString(",")}",
                    reasonOrRemark = cleanReason,
                    performedByOverride = actor,
                    createdAtMillis = now
                )
                SyncQueueEnqueuer.enqueueAuditHistory(database, bulkAudit, now)
                CollectionResult.Success(deletedCount)
            }
            if (result is CollectionResult.Success) {
                SyncScheduler.enqueueImmediateSync(context)
            }
            result
        } catch (e: Exception) {
            CollectionResult.Failure(CollectionError.DATABASE_ERROR)
        }
    }

    override fun observeAttendanceForDate(dateIso: String): Flow<CustomerAttendanceSummary> {
        val customersFlow = customerDao.observeActiveCustomersForCollection()
        val collectionsFlow = collectionDao.observeValidCollectionsForDate(dateIso)
        return kotlinx.coroutines.flow.combine(customersFlow, collectionsFlow) { customers, collections ->
            computeAttendanceSummary(dateIso, customers, collections)
        }
    }

    override suspend fun getAttendanceForDate(dateIso: String): CustomerAttendanceSummary =
        withContext(Dispatchers.IO) {
            val customers = customerDao.getActiveCustomersForAttendance()
            val collections = collectionDao.getValidCollectionsForDate(dateIso)
            computeAttendanceSummary(dateIso, customers, collections)
        }

    override suspend fun getAttendanceReport(
        startDate: String,
        endDate: String
    ): AttendanceReportData = withContext(Dispatchers.IO) {
        val safeStart = startDate.trim()
        val safeEnd = endDate.trim()
        if (safeStart.isBlank() || safeEnd.isBlank() || safeStart > safeEnd) {
            return@withContext AttendanceReportData(startDate = safeStart, endDate = safeEnd)
        }
        val activeCustomers = customerDao.getActiveCustomersForAttendance()
        val collections = collectionDao.getValidCollectionsBetween(safeStart, safeEnd)
        val byDate = collections.groupBy { it.collectionDate }

        val cal = java.util.Calendar.getInstance()
        val startMillis = DateTimeFormatterUtil.isoDateToEpochMillis(safeStart)
            ?: return@withContext AttendanceReportData(startDate = safeStart, endDate = safeEnd)
        val endMillis = DateTimeFormatterUtil.isoDateToEpochMillis(safeEnd)
            ?: return@withContext AttendanceReportData(startDate = safeStart, endDate = safeEnd)
        cal.timeInMillis = startMillis

        val dailyRows = mutableListOf<AttendanceDateReportRow>()
        var totalPresent = 0
        var totalAbsent = 0
        var guard = 0
        while (cal.timeInMillis <= endMillis && guard < 366) {
            val dIso = DateTimeFormatterUtil.todayIsoDate(cal.timeInMillis)
            val summary = computeAttendanceSummary(dIso, activeCustomers, byDate[dIso].orEmpty())
            dailyRows.add(
                AttendanceDateReportRow(
                    dateIso = dIso,
                    totalActiveCustomers = summary.totalActiveCustomers,
                    presentCount = summary.presentCustomers,
                    absentCount = summary.absentCustomers,
                    morningPresentCount = summary.morningPresentCount,
                    eveningPresentCount = summary.eveningPresentCount,
                    cowLiters = summary.cowLiters,
                    buffaloLiters = summary.buffaloLiters
                )
            )
            totalPresent += summary.presentCustomers
            totalAbsent += summary.absentCustomers
            cal.add(java.util.Calendar.DAY_OF_YEAR, 1)
            guard++
        }

        AttendanceReportData(
            startDate = safeStart,
            endDate = safeEnd,
            dailyRows = dailyRows,
            totalDays = dailyRows.size,
            totalPresentInstances = totalPresent,
            totalAbsentInstances = totalAbsent
        )
    }

    override suspend fun reverseOrCorrectCollection(
        collectionId: Long,
        reason: String,
        correctedLiters: Double?,
        correctedFat: Double?,
        correctedSnf: Double?
    ): CollectionResult<MilkCollection> = withContext(Dispatchers.IO) {
        if (!isAuthorizedWrite("milk_collection_reverse")) {
            return@withContext CollectionResult.Failure(CollectionError.UNAUTHORIZED_ACCESS)
        }
        val cleanReason = reason.trim()
        if (cleanReason.isEmpty()) {
            return@withContext CollectionResult.Failure(CollectionError.REASON_REQUIRED)
        }

        val hasCorrection = correctedLiters != null || correctedFat != null || correctedSnf != null
        if (hasCorrection) {
            val l = correctedLiters ?: -1.0
            val f = correctedFat ?: -1.0
            val s = correctedSnf ?: -1.0
            if (!l.isFinite() || l <= 0.0) return@withContext CollectionResult.Failure(CollectionError.INVALID_LITERS)
            if (!f.isFinite() || f <= 0.0) return@withContext CollectionResult.Failure(CollectionError.INVALID_FAT)
            if (!s.isFinite() || s <= 0.0) return@withContext CollectionResult.Failure(CollectionError.INVALID_SNF)
        }

        try {
            val result = database.withTransaction {
                val existing = collectionDao.getById(collectionId)
                    ?: return@withTransaction CollectionResult.Failure(CollectionError.RECORD_NOT_FOUND)
                if (existing.isDeleted) {
                    return@withTransaction CollectionResult.Failure(CollectionError.RECORD_NOT_FOUND)
                }
                if (existing.isReversed) {
                    return@withTransaction CollectionResult.Failure(CollectionError.ALREADY_REVERSED)
                }

                val now = System.currentTimeMillis()
                val actor = AuditRecorder.resolveActorName(database)

                // If creating a replacement correction entry, validate fat/snf config limits first
                val resolvedNewRate: RateLookupResult? = if (hasCorrection) {
                    val settings = settingsDao.getSettings()
                    val f = correctedFat!!
                    val s = correctedSnf!!
                    if ((settings?.minFatLimit != null && f < settings.minFatLimit) ||
                        (settings?.maxFatLimit != null && f > settings.maxFatLimit)
                    ) {
                        return@withTransaction CollectionResult.Failure(CollectionError.FAT_OUT_OF_RANGE)
                    }
                    if ((settings?.minSnfLimit != null && s < settings.minSnfLimit) ||
                        (settings?.maxSnfLimit != null && s > settings.maxSnfLimit)
                    ) {
                        return@withTransaction CollectionResult.Failure(CollectionError.SNF_OUT_OF_RANGE)
                    }
                    val lookedUp = rateProvider.lookupRate(
                        RateLookupRequest(
                            collectionDate = existing.collectionDate,
                            session = CollectionSession.fromCode(existing.session),
                            milkType = MilkType.fromCode(existing.milkType),
                            fat = f,
                            snf = s
                        )
                    )
                    if (lookedUp is RateLookupResult.Pending) {
                        return@withTransaction CollectionResult.Failure(CollectionError.RATE_NOT_AVAILABLE)
                    }
                    lookedUp
                } else {
                    null
                }

                // 1. Mark original collection as REVERSED cleanly without deleting it
                val reversedOriginal = existing.copy(
                    isReversed = true,
                    reversedReason = cleanReason,
                    reversedAt = now,
                    modifiedAt = now,
                    recordVersion = existing.recordVersion + 1,
                    syncStatus = SyncRecordStatus.PENDING.name,
                    syncUuid = existing.syncUuid.ifBlank { "COL_${existing.collectionId}" }
                )
                collectionDao.update(reversedOriginal)
                SyncQueueEnqueuer.enqueueMilkCollection(database, reversedOriginal, "REVERSE_OR_CORRECT", now)

                // 2. Reverse linked MILK_EARNING ledger entry cleanly via linked REVERSAL transaction
                val linkedTx = ledgerDao.findBySource(LedgerSourceType.MILK_COLLECTION.name, collectionId)
                if (linkedTx != null && linkedTx.status != LedgerTransactionStatus.REVERSED.name) {
                    val updatedOrigTx = linkedTx.copy(
                        status = LedgerTransactionStatus.REVERSED.name,
                        updatedAt = now,
                        recordVersion = linkedTx.recordVersion + 1,
                        syncStatus = SyncRecordStatus.PENDING.name,
                        syncUuid = linkedTx.syncUuid.ifBlank { "TX_${linkedTx.transactionId}" }
                    )
                    ledgerDao.update(updatedOrigTx)
                    SyncQueueEnqueuer.enqueueLedgerTransaction(database, updatedOrigTx, "REVERSE_OR_CORRECT", now)

                    val revSyncUuid = SyncQueueEnqueuer.newSyncUuid("TX")
                    val revTxDraft = CustomerLedgerTransactionEntity(
                        customerId = linkedTx.customerId,
                        transactionDate = DateTimeFormatterUtil.todayIsoDate(now),
                        transactionType = LedgerTransactionType.REVERSAL.name,
                        creditAmount = "0.00",
                        debitAmount = linkedTx.creditAmount,
                        description = "Collection Reversal (#$collectionId): ${linkedTx.description}",
                        sourceType = null,
                        sourceId = null,
                        referenceNumber = linkedTx.referenceNumber,
                        paymentMode = null,
                        paymentType = null,
                        status = LedgerTransactionStatus.POSTED.name,
                        reversedTransactionId = linkedTx.transactionId,
                        remarks = cleanReason,
                        createdAt = now,
                        updatedAt = now,
                        recordVersion = 1,
                        syncStatus = SyncRecordStatus.PENDING.name,
                        syncUuid = revSyncUuid
                    )
                    val revTxId = ledgerDao.insert(revTxDraft)
                    val savedRevTx = revTxDraft.copy(
                        transactionId = revTxId,
                        sourceType = LedgerSourceType.REVERSAL.name,
                        sourceId = revTxId
                    )
                    ledgerDao.update(savedRevTx)
                    SyncQueueEnqueuer.enqueueLedgerTransaction(database, savedRevTx, "CREATE", now)

                    ledgerAuditDao.insert(
                        LedgerAuditEntity(
                            customerId = linkedTx.customerId,
                            transactionId = linkedTx.transactionId,
                            action = "MILK_COLLECTION_REVERSED",
                            actorName = actor,
                            oldValue = "Tx #${linkedTx.transactionId}: Cr ₹${linkedTx.creditAmount}",
                            newValue = "REVERSED via Tx #$revTxId",
                            remarks = cleanReason,
                            createdAt = now
                        )
                    )
                }

                // 3. Optionally create linked replacement correction entry
                var finalReturned = reversedOriginal
                if (hasCorrection && resolvedNewRate != null) {
                    val newLiters = correctedLiters!!
                    val newFat = correctedFat!!
                    val newSnf = correctedSnf!!
                    val rateCols = buildRateFields(newLiters, resolvedNewRate)
                    val replacementDraft = MilkCollectionEntity(
                        customerId = existing.customerId,
                        customerCodeSnapshot = existing.customerCodeSnapshot,
                        customerNameSnapshot = existing.customerNameSnapshot,
                        mobileNumberSnapshot = existing.mobileNumberSnapshot,
                        collectionDate = existing.collectionDate,
                        session = existing.session,
                        milkType = existing.milkType,
                        liters = newLiters,
                        fat = newFat,
                        snf = newSnf,
                        ratePerLiter = rateCols.rateText,
                        totalAmount = rateCols.totalText,
                        rateStatus = rateCols.rateStatus,
                        rateSourceId = rateCols.rateSourceId,
                        calculationVersion = rateCols.calculationVersion,
                        pendingReason = rateCols.pendingReason,
                        createdAt = now,
                        modifiedAt = now,
                        correctedFromId = collectionId,
                        recordVersion = 1,
                        syncStatus = SyncRecordStatus.PENDING.name,
                        syncUuid = SyncQueueEnqueuer.newSyncUuid("COL")
                    )
                    val newColId = collectionDao.insert(replacementDraft)
                    val savedReplacement = replacementDraft.copy(collectionId = newColId)
                    if (resolvedNewRate is RateLookupResult.Calculated && resolvedNewRate.chartId != null) {
                        rateChartDao.markChartLockedUsed(resolvedNewRate.chartId)
                    }
                    MilkCollectionLedgerSync.syncInTransaction(
                        database = database,
                        collection = savedReplacement,
                        actorName = actor,
                        now = now
                    )
                    SyncQueueEnqueuer.enqueueMilkCollection(database, savedReplacement, "CREATE", now)
                    finalReturned = savedReplacement
                }

                markLocalUpdateLocked(now)

                val diffText = if (hasCorrection) {
                    "Reversed #$collectionId and created correction #${finalReturned.collectionId} (${formatQty(finalReturned.liters)}L)"
                } else {
                    "Reversed collection #$collectionId (₹${existing.totalAmount ?: "0.00"})"
                }

                activityDao.insertActivity(
                    ApplicationActivityEntity(
                        action = if (hasCorrection) "COLLECTION_CORRECTED" else "COLLECTION_REVERSED",
                        description = "$diffText • $cleanReason",
                        createdAt = now,
                        customerId = existing.customerId,
                        collectionId = finalReturned.collectionId,
                        previousValue = formatAuditSnapshot(existing),
                        newValue = if (hasCorrection) formatAuditSnapshot(finalReturned) else "REVERSED ($cleanReason)"
                    )
                )

                val audit = AuditRecorder.recordInTransaction(
                    database = database,
                    module = AuditModule.MILK_COLLECTION,
                    action = AuditActionType.MILK_COLLECTION_CORRECTED_OR_REVERSED,
                    recordId = collectionId.toString(),
                    recordTitle = "${existing.customerCodeSnapshot} • ${existing.collectionDate}",
                    previousValue = collectionSnapshotJson(existing),
                    newValue = collectionSnapshotJson(finalReturned),
                    diffSummary = diffText,
                    reasonOrRemark = cleanReason,
                    customerId = existing.customerId,
                    customerCodeSnapshot = existing.customerCodeSnapshot,
                    performedByOverride = actor,
                    createdAtMillis = now
                )
                SyncQueueEnqueuer.enqueueAuditHistory(database, audit, now)

                CollectionResult.Success(finalReturned.toDomain())
            }
            if (result is CollectionResult.Success) {
                SyncScheduler.enqueueImmediateSync(context)
            }
            result
        } catch (e: Exception) {
            CollectionResult.Failure(CollectionError.DATABASE_ERROR)
        }
    }

    private fun collectionMap(entity: MilkCollectionEntity): Map<String, Any?> = linkedMapOf(
        "collectionDate" to entity.collectionDate,
        "session" to entity.session,
        "milkType" to entity.milkType,
        "liters" to formatQty(entity.liters),
        "fat" to formatQty(entity.fat),
        "snf" to formatQty(entity.snf),
        "ratePerLiter" to entity.ratePerLiter,
        "totalAmount" to entity.totalAmount,
        "rateStatus" to entity.rateStatus,
        "isReversed" to entity.isReversed,
        "correctedFromId" to entity.correctedFromId
    )

    private fun collectionSnapshotJson(entity: MilkCollectionEntity): String =
        AuditRecorder.snapshotJson(collectionMap(entity))

    private data class RateColumns(
        val rateText: String?,
        val totalText: String?,
        val rateStatus: String,
        val rateSourceId: String?,
        val calculationVersion: String?,
        val pendingReason: String?
    )

    private fun buildRateFields(liters: Double, result: RateLookupResult): RateColumns {
        return when (result) {
            is RateLookupResult.Pending -> RateColumns(
                rateText = null,
                totalText = null,
                rateStatus = RateStatus.PENDING.name,
                rateSourceId = null,
                calculationVersion = null,
                pendingReason = result.reason.name
            )

            is RateLookupResult.Calculated -> {
                val scaledRate = result.ratePerLiter.setScale(2, RoundingMode.HALF_UP)
                val total = CollectionMoneyCalculator.calculateTotal(liters, scaledRate)
                RateColumns(
                    rateText = scaledRate.toPlainString(),
                    totalText = total.toPlainString(),
                    rateStatus = RateStatus.CALCULATED.name,
                    rateSourceId = result.rateSourceId,
                    calculationVersion = result.calculationVersion,
                    pendingReason = null
                )
            }
        }
    }

    private suspend fun markLocalUpdateLocked(now: Long) {
        settingsDao.getSettings()?.let { settings ->
            settingsDao.upsertSettings(
                settings.copy(lastLocalBackupAt = now, updatedAt = now)
            )
        }
    }

    private fun formatAuditSnapshot(entity: MilkCollectionEntity): String {
        val dateDisplay = DateTimeFormatterUtil.formatIndianDate(entity.collectionDate)
        val ratePart = if (entity.rateStatus == RateStatus.CALCULATED.name && entity.totalAmount != null) {
            "₹${entity.totalAmount}"
        } else {
            "PENDING"
        }
        return "$dateDisplay | ${entity.session} | ${entity.milkType} | ${formatQty(entity.liters)}L | Fat ${formatQty(entity.fat)} | SNF ${formatQty(entity.snf)} | $ratePart"
    }

    private fun formatQty(value: Double): String {
        return String.format(Locale.US, "%.2f", value)
    }

    companion object {
        fun computeSummary(items: List<MilkCollection>): CollectionSummary {
            var totalLiters = 0.0
            var cowLiters = 0.0
            var cowEntries = 0
            var buffaloLiters = 0.0
            var buffaloEntries = 0
            var morningLiters = 0.0
            var morningEntries = 0
            var eveningLiters = 0.0
            var eveningEntries = 0
            var calculatedCount = 0
            var pendingRateCount = 0
            val confirmedAmounts = mutableListOf<BigDecimal?>()

            for (item in items) {
                if (item.isDeleted || item.isReversed) continue
                totalLiters += item.liters
                when (item.milkType) {
                    MilkType.COW -> {
                        cowLiters += item.liters
                        cowEntries++
                    }
                    MilkType.BUFFALO -> {
                        buffaloLiters += item.liters
                        buffaloEntries++
                    }
                    MilkType.BOTH -> Unit
                }
                when (item.session) {
                    CollectionSession.MORNING -> {
                        morningLiters += item.liters
                        morningEntries++
                    }
                    CollectionSession.EVENING -> {
                        eveningLiters += item.liters
                        eveningEntries++
                    }
                }
                if (item.rateStatus == RateStatus.CALCULATED && item.totalAmount != null) {
                    calculatedCount++
                    confirmedAmounts.add(item.totalAmount)
                } else {
                    pendingRateCount++
                }
            }

            return CollectionSummary(
                totalEntries = items.count { !it.isDeleted && !it.isReversed },
                totalLiters = totalLiters,
                cowLiters = cowLiters,
                cowEntries = cowEntries,
                buffaloLiters = buffaloLiters,
                buffaloEntries = buffaloEntries,
                morningLiters = morningLiters,
                morningEntries = morningEntries,
                eveningLiters = eveningLiters,
                eveningEntries = eveningEntries,
                calculatedCount = calculatedCount,
                pendingRateCount = pendingRateCount,
                confirmedTotalAmount = CollectionMoneyCalculator.sumAmounts(confirmedAmounts)
            )
        }

        fun computeAttendanceSummary(
            dateIso: String,
            activeCustomers: List<CustomerEntity>,
            validCollections: List<MilkCollectionEntity>
        ): CustomerAttendanceSummary {
            val eligibleCustomers = activeCustomers.filter {
                !it.isDeleted && it.status == CustomerStatus.ACTIVE.name
            }
            val validByCustomer = validCollections
                .filter { !it.isDeleted && !it.isReversed && it.collectionDate == dateIso }
                .groupBy { it.customerId }

            var presentCount = 0
            var absentCount = 0
            var morningPresentCount = 0
            var morningAbsentCount = 0
            var eveningPresentCount = 0
            var eveningAbsentCount = 0
            var cowActiveCount = 0
            var cowPresentCount = 0
            var cowAbsentCount = 0
            var cowLiters = 0.0
            var buffaloActiveCount = 0
            var buffaloPresentCount = 0
            var buffaloAbsentCount = 0
            var buffaloLiters = 0.0

            val rows = eligibleCustomers.map { customer ->
                val entries = validByCustomer[customer.customerId].orEmpty()
                val morningEntries = entries.filter { it.session == CollectionSession.MORNING.name }
                val eveningEntries = entries.filter { it.session == CollectionSession.EVENING.name }
                val mPresent = morningEntries.isNotEmpty()
                val ePresent = eveningEntries.isNotEmpty()
                val mLiters = morningEntries.sumOf { it.liters }
                val eLiters = eveningEntries.sumOf { it.liters }
                val isPresent = mPresent || ePresent

                if (isPresent) presentCount++ else absentCount++
                if (mPresent) morningPresentCount++ else morningAbsentCount++
                if (ePresent) eveningPresentCount++ else eveningAbsentCount++

                val cMilkType = MilkType.fromCode(customer.milkType)
                val cCowLiters = entries.filter { it.milkType == MilkType.COW.name }.sumOf { it.liters }
                val cBufLiters = entries.filter { it.milkType == MilkType.BUFFALO.name }.sumOf { it.liters }
                cowLiters += cCowLiters
                buffaloLiters += cBufLiters

                if (cMilkType == MilkType.COW || cMilkType == MilkType.BOTH) {
                    cowActiveCount++
                    if (entries.any { it.milkType == MilkType.COW.name }) cowPresentCount++ else cowAbsentCount++
                }
                if (cMilkType == MilkType.BUFFALO || cMilkType == MilkType.BOTH) {
                    buffaloActiveCount++
                    if (entries.any { it.milkType == MilkType.BUFFALO.name }) buffaloPresentCount++ else buffaloAbsentCount++
                }

                CustomerAttendanceRow(
                    customerId = customer.customerId,
                    customerCode = customer.customerCode,
                    customerName = customer.customerName,
                    mobileNumber = customer.mobileNumber,
                    milkType = cMilkType,
                    dateIso = dateIso,
                    morningPresent = mPresent,
                    morningLiters = mLiters,
                    eveningPresent = ePresent,
                    eveningLiters = eLiters
                )
            }

            return CustomerAttendanceSummary(
                dateIso = dateIso,
                totalActiveCustomers = eligibleCustomers.size,
                presentCustomers = presentCount,
                absentCustomers = absentCount,
                morningPresentCount = morningPresentCount,
                morningAbsentCount = morningAbsentCount,
                eveningPresentCount = eveningPresentCount,
                eveningAbsentCount = eveningAbsentCount,
                cowActiveCount = cowActiveCount,
                cowPresentCount = cowPresentCount,
                cowAbsentCount = cowAbsentCount,
                cowLiters = cowLiters,
                buffaloActiveCount = buffaloActiveCount,
                buffaloPresentCount = buffaloPresentCount,
                buffaloAbsentCount = buffaloAbsentCount,
                buffaloLiters = buffaloLiters,
                rows = rows
            )
        }
    }
}

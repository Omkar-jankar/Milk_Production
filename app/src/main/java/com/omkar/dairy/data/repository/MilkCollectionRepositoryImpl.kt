package com.omkar.dairy.data.repository

import android.database.sqlite.SQLiteConstraintException
import androidx.room.withTransaction
import com.omkar.dairy.data.entity.ApplicationActivityEntity
import com.omkar.dairy.data.entity.MilkCollectionEntity
import com.omkar.dairy.data.local.OmkarDairyDatabase
import com.omkar.dairy.domain.model.ActivityLogItem
import com.omkar.dairy.domain.model.CollectionError
import com.omkar.dairy.domain.model.CollectionFilterQuery
import com.omkar.dairy.domain.model.CollectionResult
import com.omkar.dairy.domain.model.CollectionSession
import com.omkar.dairy.domain.model.CollectionSummary
import com.omkar.dairy.domain.model.CollectionValidationConfig
import com.omkar.dairy.domain.model.CustomerStatus
import com.omkar.dairy.domain.model.MilkCollection
import com.omkar.dairy.domain.model.MilkType
import com.omkar.dairy.domain.model.RateStatus
import com.omkar.dairy.domain.rate.CollectionMoneyCalculator
import com.omkar.dairy.domain.rate.RateLookupRequest
import com.omkar.dairy.domain.rate.RateLookupResult
import com.omkar.dairy.domain.rate.RateProvider
import com.omkar.dairy.domain.repository.MilkCollectionRepository
import com.omkar.dairy.domain.usecase.CollectionValidation
import com.omkar.dairy.utils.DateTimeFormatterUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.math.BigDecimal
import java.math.RoundingMode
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
    createdAt = createdAt,
    modifiedAt = modifiedAt
)

class MilkCollectionRepositoryImpl(
    private val database: OmkarDairyDatabase,
    private val rateProvider: RateProvider
) : MilkCollectionRepository {

    private val collectionDao = database.milkCollectionDao()
    private val customerDao = database.customerDao()
    private val settingsDao = database.appSettingsDao()
    private val activityDao = database.applicationActivityDao()

    override fun observeCollectionsForDate(dateIso: String): Flow<List<MilkCollection>> {
        return collectionDao.observeCollectionsForDate(dateIso).map { list ->
            list.map { it.toDomain() }
        }
    }

    override fun observeSummaryForDate(dateIso: String): Flow<CollectionSummary> {
        return observeCollectionsForDate(dateIso).map { computeSummary(it) }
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

    override suspend fun previewRate(
        collectionDate: String,
        session: CollectionSession,
        milkType: MilkType,
        fat: Double,
        snf: Double
    ): RateLookupResult = withContext(Dispatchers.IO) {
        if (milkType != MilkType.COW && milkType != MilkType.BUFFALO) {
            return@withContext RateLookupResult.Pending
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
            database.withTransaction {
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

                val now = System.currentTimeMillis()
                val (rateText, totalText, rateStatusName, rateSourceId, calcVersion) =
                    buildRateFields(liters, rateResult)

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
                    ratePerLiter = rateText,
                    totalAmount = totalText,
                    rateStatus = rateStatusName,
                    rateSourceId = rateSourceId,
                    calculationVersion = calcVersion,
                    createdAt = now,
                    modifiedAt = now
                )
                val insertedId = collectionDao.insert(entity)
                markLocalUpdateLocked(now)

                val savedEntity = entity.copy(collectionId = insertedId)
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
                CollectionResult.Success(savedEntity.toDomain())
            }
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
            database.withTransaction {
                val existing = collectionDao.getById(collectionId)
                    ?: return@withTransaction CollectionResult.Failure(CollectionError.RECORD_NOT_FOUND)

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

                val now = System.currentTimeMillis()
                val (rateText, totalText, rateStatusName, rateSourceId, calcVersion) =
                    buildRateFields(liters, rateResult)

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
                    ratePerLiter = rateText,
                    totalAmount = totalText,
                    rateStatus = rateStatusName,
                    rateSourceId = rateSourceId,
                    calculationVersion = calcVersion,
                    modifiedAt = now
                )
                collectionDao.update(updated)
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
                CollectionResult.Success(updated.toDomain())
            }
        } catch (e: SQLiteConstraintException) {
            CollectionResult.Failure(CollectionError.DUPLICATE_ENTRY)
        } catch (e: Exception) {
            CollectionResult.Failure(CollectionError.DATABASE_ERROR)
        }
    }

    private data class RateColumns(
        val rateText: String?,
        val totalText: String?,
        val rateStatus: String,
        val rateSourceId: String?,
        val calculationVersion: String?
    )

    private fun buildRateFields(liters: Double, result: RateLookupResult): RateColumns {
        return when (result) {
            RateLookupResult.Pending -> RateColumns(
                rateText = null,
                totalText = null,
                rateStatus = RateStatus.PENDING.name,
                rateSourceId = null,
                calculationVersion = null
            )

            is RateLookupResult.Calculated -> {
                val scaledRate = result.ratePerLiter.setScale(2, RoundingMode.HALF_UP)
                val total = CollectionMoneyCalculator.calculateTotal(liters, scaledRate)
                RateColumns(
                    rateText = scaledRate.toPlainString(),
                    totalText = total.toPlainString(),
                    rateStatus = RateStatus.CALCULATED.name,
                    rateSourceId = result.rateSourceId,
                    calculationVersion = result.calculationVersion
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
                totalEntries = items.size,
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
    }
}

package com.omkar.dairy.data.repository

import android.content.Context
import androidx.room.withTransaction
import com.omkar.dairy.data.audit.AuditRecorder
import com.omkar.dairy.data.entity.ApplicationActivityEntity
import com.omkar.dairy.data.entity.MilkCollectionEntity
import com.omkar.dairy.data.entity.RateAuditEntity
import com.omkar.dairy.data.entity.RateChartEntity
import com.omkar.dairy.data.entity.RateEntryEntity
import com.omkar.dairy.data.entity.RecycleBinEntity
import com.omkar.dairy.data.local.OmkarDairyDatabase
import com.omkar.dairy.data.local.SessionPreferences
import com.omkar.dairy.data.rate.toDomain
import com.omkar.dairy.data.security.SecurityCoordinator
import com.omkar.dairy.data.sync.SyncQueueEnqueuer
import com.omkar.dairy.data.sync.SyncScheduler
import com.omkar.dairy.domain.model.AuditActionType
import com.omkar.dairy.domain.model.AuditModule
import com.omkar.dairy.domain.model.MilkCollection
import com.omkar.dairy.domain.model.MilkType
import com.omkar.dairy.domain.model.PendingCollectionEvaluation
import com.omkar.dairy.domain.model.RateAdjustmentDirection
import com.omkar.dairy.domain.model.RateAdjustmentType
import com.omkar.dairy.domain.model.RateAuditLog
import com.omkar.dairy.domain.model.RateChart
import com.omkar.dairy.domain.model.RateChartStatus
import com.omkar.dairy.domain.model.RateChartSummary
import com.omkar.dairy.domain.model.RateEntry
import com.omkar.dairy.domain.model.RateEntryMode
import com.omkar.dairy.domain.model.RateEntryStatus
import com.omkar.dairy.domain.model.RateError
import com.omkar.dairy.domain.model.RateResult
import com.omkar.dairy.domain.model.RateStatus
import com.omkar.dairy.domain.model.RecalculationPreviewItem
import com.omkar.dairy.domain.model.RecycleBinCategory
import com.omkar.dairy.domain.model.RecycleBinStatus
import com.omkar.dairy.domain.model.SyncRecordStatus
import com.omkar.dairy.domain.rate.CollectionMoneyCalculator
import com.omkar.dairy.domain.rate.RateLookupRequest
import com.omkar.dairy.domain.rate.RateLookupResult
import com.omkar.dairy.domain.rate.RateProvider
import com.omkar.dairy.domain.repository.RateRepository
import com.omkar.dairy.domain.usecase.RateValidation
import com.omkar.dairy.utils.DateTimeFormatterUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun RateAuditEntity.toDomain() = RateAuditLog(
    auditId = auditId,
    rateChartId = rateChartId,
    rateEntryId = rateEntryId,
    collectionId = collectionId,
    milkType = milkType?.let { MilkType.fromCode(it) },
    action = action,
    actorName = actorName,
    oldValue = oldValue,
    newValue = newValue,
    remarks = remarks,
    createdAt = createdAt
)

@OptIn(ExperimentalCoroutinesApi::class)
class RateRepositoryImpl(
    private val database: OmkarDairyDatabase,
    private val rateProvider: RateProvider,
    private val context: Context? = null,
    private val sessionPreferences: SessionPreferences? = null
) : RateRepository {

    private val rateChartDao = database.rateChartDao()
    private val rateEntryDao = database.rateEntryDao()
    private val rateAuditDao = database.rateAuditDao()
    private val collectionDao = database.milkCollectionDao()
    private val ownerDao = database.ownerDao()
    private val settingsDao = database.appSettingsDao()
    private val activityDao = database.applicationActivityDao()
    private val recycleBinDao = database.recycleBinDao()

    override fun observeChartSummaries(): Flow<List<RateChartSummary>> {
        return combine(
            rateChartDao.observeAllCharts(),
            rateEntryDao.observeAllEntries()
        ) { charts, entries ->
            buildSummaries(charts, entries)
        }
    }

    override fun observeChartSummariesByMilkType(milkType: MilkType): Flow<List<RateChartSummary>> {
        return combine(
            rateChartDao.observeChartsByMilkType(milkType.name),
            rateEntryDao.observeAllEntries()
        ) { charts, entries ->
            buildSummaries(charts, entries)
        }
    }

    private fun buildSummaries(
        charts: List<RateChartEntity>,
        entries: List<RateEntryEntity>
    ): List<RateChartSummary> {
        val grouped = entries.groupBy { it.rateChartId }
        return charts.map { chart ->
            val chartEntries = grouped[chart.rateChartId].orEmpty()
            RateChartSummary(
                chart = chart.toDomain(),
                totalEntries = chartEntries.size,
                activeEntries = chartEntries.count { it.status == RateEntryStatus.ACTIVE.name }
            )
        }
    }

    override fun observeChartById(rateChartId: Long): Flow<RateChart?> {
        return rateChartDao.observeChartById(rateChartId).map { it?.toDomain() }
    }

    override fun observeEntriesForChart(rateChartId: Long): Flow<List<RateEntry>> {
        return rateEntryDao.observeEntriesByChartId(rateChartId).map { list ->
            list.map { it.toDomain() }
        }
    }

    override fun observeRecentAudits(milkType: MilkType?, limit: Int): Flow<List<RateAuditLog>> {
        val source = if (milkType == null || milkType == MilkType.BOTH) {
            rateAuditDao.observeRecentAudits(limit)
        } else {
            rateAuditDao.observeAuditsByMilkType(milkType.name, limit)
        }
        return source.map { list -> list.map { it.toDomain() } }
    }

    override fun observeAuditsForChart(rateChartId: Long, limit: Int): Flow<List<RateAuditLog>> {
        return rateAuditDao.observeAuditsForChart(rateChartId, limit).map { list ->
            list.map { it.toDomain() }
        }
    }

    override fun observePendingCollectionsCount(): Flow<Int> {
        return collectionDao.observePendingCollectionsCount()
    }

    override fun observePendingEvaluations(): Flow<List<PendingCollectionEvaluation>> {
        return combine(
            collectionDao.observePendingCollections(),
            rateChartDao.observeAllCharts(),
            rateEntryDao.observeAllEntries()
        ) { pendingEntities, allCharts, allEntries ->
            val activeCharts = allCharts.filter { !it.isDeleted && it.status == RateChartStatus.ACTIVE.name }.map { it.toDomain() }
            val entriesByChart = allEntries.groupBy { it.rateChartId }
                .mapValues { (_, list) -> list.map { it.toDomain() } }

            pendingEntities.map { entity ->
                val domain = entity.toCollectionDomain()
                val lookup = RateValidation.resolveRate(
                    milkType = domain.milkType,
                    collectionDate = domain.collectionDate,
                    fat = domain.fat,
                    snf = domain.snf,
                    activeChartsForDate = activeCharts,
                    entriesByChartId = entriesByChart
                )
                val total = when (lookup) {
                    is RateLookupResult.Calculated -> CollectionMoneyCalculator.calculateTotal(
                        liters = domain.liters,
                        ratePerLiter = lookup.ratePerLiter
                    )
                    is RateLookupResult.Pending -> null
                }
                PendingCollectionEvaluation(
                    collection = domain,
                    liveLookup = lookup,
                    previewTotalAmount = total
                )
            }
        }
    }

    override suspend fun getChartById(rateChartId: Long): RateChart? = withContext(Dispatchers.IO) {
        rateChartDao.getChartById(rateChartId)?.toDomain()
    }

    override suspend fun getEntryById(rateEntryId: Long): RateEntry? = withContext(Dispatchers.IO) {
        rateEntryDao.getEntryById(rateEntryId)?.toDomain()
    }

    override suspend fun createRateChart(
        chartName: String,
        milkType: MilkType,
        effectiveFrom: String,
        effectiveTo: String?,
        remarks: String?
    ): RateResult<RateChart> = withContext(Dispatchers.IO) {
        val cleanName = chartName.trim()
        val cleanFrom = effectiveFrom.trim()
        val cleanTo = effectiveTo?.trim()?.takeIf { it.isNotEmpty() }
        val cleanRemarks = remarks?.trim()?.takeIf { it.isNotEmpty() }

        val error = RateValidation.validateChartInputs(cleanName, milkType, cleanFrom, cleanTo)
        if (error != null) return@withContext RateResult.Failure(error)

        try {
            val result = database.withTransaction {
                val now = System.currentTimeMillis()
                val actor = currentActorName()
                val nextVersion = rateChartDao.getMaxVersionForMilkType(milkType.name) + 1
                val entity = RateChartEntity(
                    chartName = cleanName,
                    milkType = milkType.name,
                    effectiveFrom = cleanFrom,
                    effectiveTo = cleanTo,
                    chartVersion = nextVersion,
                    status = RateChartStatus.DRAFT.name,
                    isLockedUsed = false,
                    parentChartId = null,
                    remarks = cleanRemarks,
                    createdBy = actor,
                    updatedBy = actor,
                    createdAt = now,
                    updatedAt = now,
                    recordVersion = 1,
                    syncStatus = SyncRecordStatus.PENDING.name,
                    syncUuid = SyncQueueEnqueuer.newSyncUuid("RCHART")
                )
                val id = rateChartDao.insertChart(entity)
                val saved = entity.copy(rateChartId = id)
                markLocalUpdateLocked(now)

                rateAuditDao.insertAudit(
                    RateAuditEntity(
                        rateChartId = id,
                        milkType = milkType.name,
                        action = "RATE_CHART_CREATED",
                        actorName = actor,
                        oldValue = null,
                        newValue = formatChartAuditSummary(saved),
                        remarks = cleanRemarks,
                        createdAt = now
                    )
                )
                activityDao.insertActivity(
                    ApplicationActivityEntity(
                        action = "RATE_CHART_CREATED",
                        description = "Rate chart created: ${saved.chartName} (v${saved.chartVersion}, ${milkType.name})",
                        createdAt = now,
                        newValue = formatChartAuditSummary(saved)
                    )
                )

                val audit = AuditRecorder.recordInTransaction(
                    database = database,
                    module = AuditModule.RATE_CHART,
                    action = AuditActionType.RATE_CHART_CREATED,
                    recordId = id.toString(),
                    recordTitle = "${saved.chartName} (v${saved.chartVersion})",
                    previousValue = null,
                    newValue = formatChartAuditSummary(saved),
                    diffSummary = formatChartAuditSummary(saved),
                    reasonOrRemark = cleanRemarks,
                    performedByOverride = actor,
                    createdAtMillis = now
                )
                SyncQueueEnqueuer.enqueueRateChart(database, saved, "CREATE", now)
                SyncQueueEnqueuer.enqueueAuditHistory(database, audit, now)
                RateResult.Success(saved.toDomain())
            }
            if (result is RateResult.Success) SyncScheduler.enqueueImmediateSync(context)
            result
        } catch (e: Exception) {
            RateResult.Failure(RateError.DATABASE_ERROR)
        }
    }

    override suspend fun updateDraftChartDetails(
        rateChartId: Long,
        chartName: String,
        effectiveFrom: String,
        effectiveTo: String?,
        remarks: String?
    ): RateResult<RateChart> = withContext(Dispatchers.IO) {
        val cleanName = chartName.trim()
        val cleanFrom = effectiveFrom.trim()
        val cleanTo = effectiveTo?.trim()?.takeIf { it.isNotEmpty() }
        val cleanRemarks = remarks?.trim()?.takeIf { it.isNotEmpty() }

        try {
            val result = database.withTransaction {
                val existing = rateChartDao.getChartById(rateChartId)
                    ?: return@withTransaction RateResult.Failure(RateError.CHART_NOT_FOUND)
                if (existing.isDeleted) {
                    return@withTransaction RateResult.Failure(RateError.CHART_NOT_FOUND)
                }
                if (isChartImmutable(existing)) {
                    return@withTransaction RateResult.Failure(RateError.CHART_LOCKED_REQUIRES_NEW_VERSION)
                }

                val milkType = MilkType.fromCode(existing.milkType)
                val validationErr = RateValidation.validateChartInputs(cleanName, milkType, cleanFrom, cleanTo)
                if (validationErr != null) {
                    return@withTransaction RateResult.Failure(validationErr)
                }

                val now = System.currentTimeMillis()
                val actor = currentActorName()
                val updated = existing.copy(
                    chartName = cleanName,
                    effectiveFrom = cleanFrom,
                    effectiveTo = cleanTo,
                    remarks = cleanRemarks,
                    updatedBy = actor,
                    updatedAt = now,
                    recordVersion = existing.recordVersion + 1,
                    syncStatus = SyncRecordStatus.PENDING.name,
                    syncUuid = existing.syncUuid.ifBlank { "RCHART_${existing.rateChartId}" }
                )
                rateChartDao.updateChart(updated)
                markLocalUpdateLocked(now)

                rateAuditDao.insertAudit(
                    RateAuditEntity(
                        rateChartId = rateChartId,
                        milkType = existing.milkType,
                        action = "RATE_CHART_UPDATED",
                        actorName = actor,
                        oldValue = formatChartAuditSummary(existing),
                        newValue = formatChartAuditSummary(updated),
                        remarks = cleanRemarks,
                        createdAt = now
                    )
                )

                val audit = AuditRecorder.recordInTransaction(
                    database = database,
                    module = AuditModule.RATE_CHART,
                    action = AuditActionType.RATE_CHART_UPDATED,
                    recordId = rateChartId.toString(),
                    recordTitle = "${updated.chartName} (v${updated.chartVersion})",
                    previousValue = formatChartAuditSummary(existing),
                    newValue = formatChartAuditSummary(updated),
                    diffSummary = "Updated draft chart metadata (${updated.chartName})",
                    reasonOrRemark = cleanRemarks,
                    performedByOverride = actor,
                    createdAtMillis = now
                )
                SyncQueueEnqueuer.enqueueRateChart(database, updated, "UPDATE", now)
                SyncQueueEnqueuer.enqueueAuditHistory(database, audit, now)
                RateResult.Success(updated.toDomain())
            }
            if (result is RateResult.Success) SyncScheduler.enqueueImmediateSync(context)
            result
        } catch (e: Exception) {
            RateResult.Failure(RateError.DATABASE_ERROR)
        }
    }

    override suspend fun createNewChartVersion(
        sourceChartId: Long,
        newEffectiveFrom: String,
        newChartName: String?,
        remarks: String?
    ): RateResult<RateChart> = withContext(Dispatchers.IO) {
        val cleanFrom = newEffectiveFrom.trim()
        if (!DateTimeFormatterUtil.isValidIsoDate(cleanFrom)) {
            return@withContext RateResult.Failure(RateError.INVALID_EFFECTIVE_FROM)
        }

        try {
            val result = database.withTransaction {
                val source = rateChartDao.getChartById(sourceChartId)
                    ?: return@withTransaction RateResult.Failure(RateError.CHART_NOT_FOUND)
                val cleanName = newChartName?.trim()?.takeIf { it.isNotEmpty() } ?: source.chartName
                val cleanRemarks = remarks?.trim()?.takeIf { it.isNotEmpty() }
                val now = System.currentTimeMillis()
                val actor = currentActorName()
                val nextVersion = rateChartDao.getMaxVersionForMilkType(source.milkType) + 1

                val newChart = RateChartEntity(
                    chartName = cleanName,
                    milkType = source.milkType,
                    effectiveFrom = cleanFrom,
                    effectiveTo = null,
                    chartVersion = nextVersion,
                    status = RateChartStatus.DRAFT.name,
                    isLockedUsed = false,
                    parentChartId = source.rateChartId,
                    remarks = cleanRemarks,
                    createdBy = actor,
                    updatedBy = actor,
                    createdAt = now,
                    updatedAt = now,
                    recordVersion = 1,
                    syncStatus = SyncRecordStatus.PENDING.name,
                    syncUuid = SyncQueueEnqueuer.newSyncUuid("RCHART")
                )
                val newChartId = rateChartDao.insertChart(newChart)
                val sourceEntries = rateEntryDao.getEntriesByChartId(source.rateChartId)
                if (sourceEntries.isNotEmpty()) {
                    val clonedEntries = sourceEntries.map { entry ->
                        entry.copy(
                            rateEntryId = 0L,
                            rateChartId = newChartId,
                            effectiveFrom = cleanFrom,
                            createdBy = actor,
                            updatedBy = actor,
                            createdAt = now,
                            updatedAt = now,
                            recordVersion = 1,
                            syncStatus = SyncRecordStatus.PENDING.name,
                            syncUuid = SyncQueueEnqueuer.newSyncUuid("RENTRY")
                        )
                    }
                    rateEntryDao.insertEntries(clonedEntries)
                }
                markLocalUpdateLocked(now)

                val saved = newChart.copy(rateChartId = newChartId)
                val newSummary = "${saved.chartName} (v${saved.chartVersion}) | Eff: ${
                    DateTimeFormatterUtil.formatIndianDate(saved.effectiveFrom)
                } | ${sourceEntries.size} entries"

                rateAuditDao.insertAudit(
                    RateAuditEntity(
                        rateChartId = newChartId,
                        milkType = source.milkType,
                        action = "RATE_CHART_VERSION_CREATED",
                        actorName = actor,
                        oldValue = "Source: ${source.chartName} (v${source.chartVersion})",
                        newValue = newSummary,
                        remarks = cleanRemarks,
                        createdAt = now
                    )
                )
                activityDao.insertActivity(
                    ApplicationActivityEntity(
                        action = "RATE_CHART_VERSION_CREATED",
                        description = "New rate chart version: ${saved.chartName} v${saved.chartVersion} (${saved.milkType})",
                        createdAt = now
                    )
                )

                val audit = AuditRecorder.recordInTransaction(
                    database = database,
                    module = AuditModule.RATE_CHART,
                    action = AuditActionType.RATE_CHART_CREATED,
                    recordId = newChartId.toString(),
                    recordTitle = "${saved.chartName} (v${saved.chartVersion})",
                    previousValue = "Source: ${source.chartName} (v${source.chartVersion})",
                    newValue = newSummary,
                    diffSummary = newSummary,
                    reasonOrRemark = cleanRemarks,
                    performedByOverride = actor,
                    createdAtMillis = now
                )
                SyncQueueEnqueuer.enqueueRateChart(database, saved, "CREATE", now)
                SyncQueueEnqueuer.enqueueAuditHistory(database, audit, now)
                RateResult.Success(saved.toDomain())
            }
            if (result is RateResult.Success) SyncScheduler.enqueueImmediateSync(context)
            result
        } catch (e: Exception) {
            RateResult.Failure(RateError.DATABASE_ERROR)
        }
    }

    override suspend fun activateRateChart(rateChartId: Long): RateResult<RateChart> =
        withContext(Dispatchers.IO) {
            try {
                val result = database.withTransaction {
                    val chart = rateChartDao.getChartById(rateChartId)
                        ?: return@withTransaction RateResult.Failure(RateError.CHART_NOT_FOUND)
                    if (chart.isDeleted) {
                        return@withTransaction RateResult.Failure(RateError.CHART_NOT_FOUND)
                    }
                    if (chart.status == RateChartStatus.ACTIVE.name) {
                        return@withTransaction RateResult.Success(chart.toDomain())
                    }

                    val entries = rateEntryDao.getEntriesByChartId(rateChartId).map { it.toDomain() }
                    val activeEntries = entries.filter { it.status == RateEntryStatus.ACTIVE }
                    if (activeEntries.isEmpty()) {
                        return@withTransaction RateResult.Failure(RateError.CHART_HAS_NO_ACTIVE_ENTRIES)
                    }
                    if (RateValidation.hasAnyActiveOverlap(entries)) {
                        return@withTransaction RateResult.Failure(RateError.CHART_HAS_AMBIGUOUS_ENTRIES)
                    }

                    val now = System.currentTimeMillis()
                    val actor = currentActorName()

                    val existingActives = rateChartDao.getActiveChartsByMilkType(chart.milkType)
                    for (other in existingActives) {
                        if (other.rateChartId == chart.rateChartId) continue
                        val overlaps = RateValidation.chartEffectivePeriodsOverlap(
                            fromA = chart.effectiveFrom,
                            toA = chart.effectiveTo,
                            fromB = other.effectiveFrom,
                            toB = other.effectiveTo
                        )
                        if (overlaps) {
                            if (other.effectiveTo == null && other.effectiveFrom < chart.effectiveFrom) {
                                val dayBefore = DateTimeFormatterUtil.shiftIsoDate(chart.effectiveFrom, -1)
                                val closedOther = other.copy(
                                    effectiveTo = dayBefore,
                                    updatedBy = actor,
                                    updatedAt = now,
                                    recordVersion = other.recordVersion + 1,
                                    syncStatus = SyncRecordStatus.PENDING.name,
                                    syncUuid = other.syncUuid.ifBlank { "RCHART_${other.rateChartId}" }
                                )
                                rateChartDao.updateChart(closedOther)
                                SyncQueueEnqueuer.enqueueRateChart(database, closedOther, "UPDATE", now)

                                rateAuditDao.insertAudit(
                                    RateAuditEntity(
                                        rateChartId = other.rateChartId,
                                        milkType = other.milkType,
                                        action = "RATE_CHART_EFFECTIVE_PERIOD_CLOSED",
                                        actorName = actor,
                                        oldValue = "${other.chartName} (v${other.chartVersion}) open-ended",
                                        newValue = "Closed effectiveTo=${DateTimeFormatterUtil.formatIndianDate(dayBefore)} upon activating v${chart.chartVersion}",
                                        createdAt = now
                                    )
                                )
                            } else {
                                return@withTransaction RateResult.Failure(RateError.OVERLAPPING_ACTIVE_CHART)
                            }
                        }
                    }

                    val activated = chart.copy(
                        status = RateChartStatus.ACTIVE.name,
                        updatedBy = actor,
                        updatedAt = now,
                        recordVersion = chart.recordVersion + 1,
                        syncStatus = SyncRecordStatus.PENDING.name,
                        syncUuid = chart.syncUuid.ifBlank { "RCHART_${chart.rateChartId}" }
                    )
                    rateChartDao.updateChart(activated)
                    markLocalUpdateLocked(now)

                    rateAuditDao.insertAudit(
                        RateAuditEntity(
                            rateChartId = chart.rateChartId,
                            milkType = chart.milkType,
                            action = "RATE_CHART_ACTIVATED",
                            actorName = actor,
                            oldValue = chart.status,
                            newValue = "${RateChartStatus.ACTIVE.name} (${activeEntries.size} active entries)",
                            createdAt = now
                        )
                    )
                    activityDao.insertActivity(
                        ApplicationActivityEntity(
                            action = "RATE_CHART_ACTIVATED",
                            description = "Rate chart activated: ${chart.chartName} (v${chart.chartVersion}, ${chart.milkType})",
                            createdAt = now
                        )
                    )
                    val audit = AuditRecorder.recordInTransaction(
                        database = database,
                        module = AuditModule.RATE_CHART,
                        action = AuditActionType.RATE_CHART_UPDATED,
                        recordId = chart.rateChartId.toString(),
                        recordTitle = "${chart.chartName} (v${chart.chartVersion})",
                        previousValue = chart.status,
                        newValue = RateChartStatus.ACTIVE.name,
                        diffSummary = "status: ${chart.status} -> ACTIVE (${activeEntries.size} entries)",
                        performedByOverride = actor,
                        createdAtMillis = now
                    )
                    SyncQueueEnqueuer.enqueueRateChart(database, activated, "UPDATE", now)
                    SyncQueueEnqueuer.enqueueAuditHistory(database, audit, now)
                    RateResult.Success(activated.toDomain())
                }
                if (result is RateResult.Success) SyncScheduler.enqueueImmediateSync(context)
                result
            } catch (e: Exception) {
                RateResult.Failure(RateError.DATABASE_ERROR)
            }
        }

    override suspend fun deactivateRateChart(rateChartId: Long): RateResult<RateChart> =
        withContext(Dispatchers.IO) {
            try {
                val result = database.withTransaction {
                    val chart = rateChartDao.getChartById(rateChartId)
                        ?: return@withTransaction RateResult.Failure(RateError.CHART_NOT_FOUND)
                    val usedInCollections = isChartUsedInCollections(chart)
                    val targetStatus = if (usedInCollections) {
                        RateChartStatus.ARCHIVED
                    } else {
                        RateChartStatus.INACTIVE
                    }
                    val now = System.currentTimeMillis()
                    val actor = currentActorName()
                    val updated = chart.copy(
                        status = targetStatus.name,
                        isLockedUsed = chart.isLockedUsed || usedInCollections,
                        updatedBy = actor,
                        updatedAt = now,
                        recordVersion = chart.recordVersion + 1,
                        syncStatus = SyncRecordStatus.PENDING.name,
                        syncUuid = chart.syncUuid.ifBlank { "RCHART_${chart.rateChartId}" }
                    )
                    rateChartDao.updateChart(updated)
                    markLocalUpdateLocked(now)

                    rateAuditDao.insertAudit(
                        RateAuditEntity(
                            rateChartId = chart.rateChartId,
                            milkType = chart.milkType,
                            action = "RATE_CHART_DEACTIVATED",
                            actorName = actor,
                            oldValue = chart.status,
                            newValue = targetStatus.name,
                            createdAt = now
                        )
                    )
                    activityDao.insertActivity(
                        ApplicationActivityEntity(
                            action = "RATE_CHART_DEACTIVATED",
                            description = "Rate chart deactivated: ${chart.chartName} (v${chart.chartVersion}, ${chart.milkType})",
                            createdAt = now
                        )
                    )
                    val audit = AuditRecorder.recordInTransaction(
                        database = database,
                        module = AuditModule.RATE_CHART,
                        action = AuditActionType.RATE_CHART_UPDATED,
                        recordId = chart.rateChartId.toString(),
                        recordTitle = "${chart.chartName} (v${chart.chartVersion})",
                        previousValue = chart.status,
                        newValue = targetStatus.name,
                        diffSummary = "status: ${chart.status} -> ${targetStatus.name}",
                        performedByOverride = actor,
                        createdAtMillis = now
                    )
                    SyncQueueEnqueuer.enqueueRateChart(database, updated, "UPDATE", now)
                    SyncQueueEnqueuer.enqueueAuditHistory(database, audit, now)
                    RateResult.Success(updated.toDomain())
                }
                if (result is RateResult.Success) SyncScheduler.enqueueImmediateSync(context)
                result
            } catch (e: Exception) {
                RateResult.Failure(RateError.DATABASE_ERROR)
            }
        }

    override suspend fun softDeleteUnusedChart(
        rateChartId: Long,
        reason: String
    ): RateResult<Unit> = withContext(Dispatchers.IO) {
        val cleanReason = reason.trim()
        if (cleanReason.isEmpty()) {
            return@withContext RateResult.Failure(RateError.REASON_REQUIRED)
        }
        try {
            val result = database.withTransaction {
                val chart = rateChartDao.getChartById(rateChartId)
                    ?: return@withTransaction RateResult.Failure(RateError.CHART_NOT_FOUND)
                if (chart.isDeleted) {
                    return@withTransaction RateResult.Failure(RateError.CHART_NOT_FOUND)
                }
                if (chart.isLockedUsed ||
                    chart.status == RateChartStatus.ACTIVE.name ||
                    chart.status == RateChartStatus.ARCHIVED.name ||
                    isChartUsedInCollections(chart)
                ) {
                    return@withTransaction RateResult.Failure(RateError.CANNOT_DELETE_USED_OR_ACTIVE_CHART)
                }

                val now = System.currentTimeMillis()
                val actor = currentActorName()
                val summary = formatChartAuditSummary(chart)
                val updated = chart.copy(
                    isDeleted = true,
                    deletedAt = now,
                    deletedBy = actor,
                    deletionReason = cleanReason,
                    updatedBy = actor,
                    updatedAt = now,
                    recordVersion = chart.recordVersion + 1,
                    syncStatus = SyncRecordStatus.PENDING.name,
                    syncUuid = chart.syncUuid.ifBlank { "RCHART_${chart.rateChartId}" }
                )
                rateChartDao.updateChart(updated)
                markLocalUpdateLocked(now)

                val dateStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(now))
                val timeStr = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(now))
                val rec = RecycleBinEntity(
                    recycleUuid = SyncQueueEnqueuer.newSyncUuid("REC"),
                    category = RecycleBinCategory.RATE_CHART.name,
                    entityTable = "rate_charts",
                    originalRecordId = rateChartId,
                    recordCodeOrKey = "${chart.milkType}-v${chart.chartVersion}",
                    displayTitle = "${chart.chartName} (v${chart.chartVersion})",
                    displaySubtitle = "${chart.milkType} • Eff ${chart.effectiveFrom} • ${chart.status}",
                    snapshotJson = summary,
                    deletedAt = now,
                    deletedDate = dateStr,
                    deletedTime = timeStr,
                    deletedBy = actor,
                    deletionReason = cleanReason,
                    status = RecycleBinStatus.IN_BIN.name,
                    syncStatus = SyncRecordStatus.PENDING.name
                )
                val recId = recycleBinDao.insert(rec)
                val savedRec = rec.copy(recycleId = recId)

                rateAuditDao.insertAudit(
                    RateAuditEntity(
                        rateChartId = rateChartId,
                        milkType = chart.milkType,
                        action = "RATE_CHART_DELETED",
                        actorName = actor,
                        oldValue = summary,
                        newValue = "IN_RECYCLE_BIN",
                        remarks = cleanReason,
                        createdAt = now
                    )
                )
                val audit = AuditRecorder.recordInTransaction(
                    database = database,
                    module = AuditModule.RATE_CHART,
                    action = AuditActionType.RATE_CHART_DELETED,
                    recordId = rateChartId.toString(),
                    recordTitle = "${chart.chartName} (v${chart.chartVersion})",
                    previousValue = summary,
                    newValue = "IN_RECYCLE_BIN",
                    diffSummary = "isDeleted: false -> true",
                    reasonOrRemark = cleanReason,
                    performedByOverride = actor,
                    createdAtMillis = now
                )
                SyncQueueEnqueuer.enqueueRateChart(database, updated, "SOFT_DELETE", now)
                SyncQueueEnqueuer.enqueueRecycleBin(database, savedRec, "CREATE", now)
                SyncQueueEnqueuer.enqueueAuditHistory(database, audit, now)
                RateResult.Success(Unit)
            }
            if (result is RateResult.Success) SyncScheduler.enqueueImmediateSync(context)
            result
        } catch (e: Exception) {
            RateResult.Failure(RateError.DATABASE_ERROR)
        }
    }

    override suspend fun addRateEntry(
        rateChartId: Long,
        entryMode: RateEntryMode,
        fatRaw: String,
        snfRaw: String,
        fatMinRaw: String,
        fatMaxRaw: String,
        snfMinRaw: String,
        snfMaxRaw: String,
        rateRaw: String,
        effectiveFrom: String,
        remarks: String?,
        status: RateEntryStatus
    ): RateResult<RateEntry> = withContext(Dispatchers.IO) {
        try {
            val result = database.withTransaction {
                val chart = rateChartDao.getChartById(rateChartId)
                    ?: return@withTransaction RateResult.Failure(RateError.CHART_NOT_FOUND)
                if (chart.isDeleted) {
                    return@withTransaction RateResult.Failure(RateError.CHART_NOT_FOUND)
                }
                if (isChartImmutable(chart)) {
                    return@withTransaction RateResult.Failure(RateError.CHART_LOCKED_REQUIRES_NEW_VERSION)
                }

                val chartMilkType = MilkType.fromCode(chart.milkType)
                val cleanDate = effectiveFrom.trim().ifEmpty { chart.effectiveFrom }
                val inputError = RateValidation.validateEntryInputs(
                    milkType = chartMilkType,
                    entryMode = entryMode,
                    fatRaw = fatRaw,
                    snfRaw = snfRaw,
                    fatMinRaw = fatMinRaw,
                    fatMaxRaw = fatMaxRaw,
                    snfMinRaw = snfMinRaw,
                    snfMaxRaw = snfMaxRaw,
                    rateRaw = rateRaw,
                    effectiveFrom = cleanDate
                )
                if (inputError != null) {
                    return@withTransaction RateResult.Failure(inputError)
                }

                val rateScaled = RateValidation.parseDecimal(rateRaw)!!
                    .setScale(2, RoundingMode.HALF_UP)

                val now = System.currentTimeMillis()
                val actor = currentActorName()
                val cleanRemarks = remarks?.trim()?.takeIf { it.isNotEmpty() }

                val entity = RateEntryEntity(
                    rateChartId = rateChartId,
                    milkType = chart.milkType,
                    entryMode = entryMode.name,
                    fatValue = if (entryMode == RateEntryMode.EXACT) RateValidation.parseDecimal(fatRaw)!!.stripTrailingZeros().toPlainString() else null,
                    snfValue = if (entryMode == RateEntryMode.EXACT) RateValidation.parseDecimal(snfRaw)!!.stripTrailingZeros().toPlainString() else null,
                    fatMin = if (entryMode == RateEntryMode.SLAB) RateValidation.parseDecimal(fatMinRaw)!!.stripTrailingZeros().toPlainString() else null,
                    fatMax = if (entryMode == RateEntryMode.SLAB) RateValidation.parseDecimal(fatMaxRaw)!!.stripTrailingZeros().toPlainString() else null,
                    snfMin = if (entryMode == RateEntryMode.SLAB) RateValidation.parseDecimal(snfMinRaw)!!.stripTrailingZeros().toPlainString() else null,
                    snfMax = if (entryMode == RateEntryMode.SLAB) RateValidation.parseDecimal(snfMaxRaw)!!.stripTrailingZeros().toPlainString() else null,
                    ratePerLiter = rateScaled.toPlainString(),
                    effectiveFrom = cleanDate,
                    remarks = cleanRemarks,
                    status = status.name,
                    createdBy = actor,
                    updatedBy = actor,
                    createdAt = now,
                    updatedAt = now,
                    recordVersion = 1,
                    syncStatus = SyncRecordStatus.PENDING.name,
                    syncUuid = SyncQueueEnqueuer.newSyncUuid("RENTRY")
                )

                val existingEntries = rateEntryDao.getEntriesByChartId(rateChartId).map { it.toDomain() }
                val conflictError = RateValidation.findEntryConflict(entity.toDomain(), existingEntries)
                if (conflictError != null) {
                    return@withTransaction RateResult.Failure(conflictError)
                }

                val id = rateEntryDao.insertEntry(entity)
                val saved = entity.copy(rateEntryId = id)
                markLocalUpdateLocked(now)

                rateAuditDao.insertAudit(
                    RateAuditEntity(
                        rateChartId = rateChartId,
                        rateEntryId = id,
                        milkType = chart.milkType,
                        action = "RATE_ENTRY_ADDED",
                        actorName = actor,
                        oldValue = null,
                        newValue = formatEntryAuditSummary(saved),
                        remarks = cleanRemarks,
                        createdAt = now
                    )
                )
                val audit = AuditRecorder.recordInTransaction(
                    database = database,
                    module = AuditModule.RATE_CHART,
                    action = AuditActionType.RATE_CHART_UPDATED,
                    recordId = rateChartId.toString(),
                    recordTitle = "${chart.chartName} • Entry #$id",
                    previousValue = null,
                    newValue = formatEntryAuditSummary(saved),
                    diffSummary = "Added rate entry: ${formatEntryAuditSummary(saved)}",
                    reasonOrRemark = cleanRemarks,
                    performedByOverride = actor,
                    createdAtMillis = now
                )
                SyncQueueEnqueuer.enqueueRateEntry(database, saved, "CREATE", now)
                SyncQueueEnqueuer.enqueueAuditHistory(database, audit, now)
                RateResult.Success(saved.toDomain())
            }
            if (result is RateResult.Success) SyncScheduler.enqueueImmediateSync(context)
            result
        } catch (e: Exception) {
            RateResult.Failure(RateError.DATABASE_ERROR)
        }
    }

    override suspend fun updateRateEntry(
        rateEntryId: Long,
        entryMode: RateEntryMode,
        fatRaw: String,
        snfRaw: String,
        fatMinRaw: String,
        fatMaxRaw: String,
        snfMinRaw: String,
        snfMaxRaw: String,
        rateRaw: String,
        effectiveFrom: String,
        remarks: String?,
        status: RateEntryStatus
    ): RateResult<RateEntry> = withContext(Dispatchers.IO) {
        try {
            val result = database.withTransaction {
                val existing = rateEntryDao.getEntryById(rateEntryId)
                    ?: return@withTransaction RateResult.Failure(RateError.ENTRY_NOT_FOUND)
                val chart = rateChartDao.getChartById(existing.rateChartId)
                    ?: return@withTransaction RateResult.Failure(RateError.CHART_NOT_FOUND)
                if (isChartImmutable(chart)) {
                    return@withTransaction RateResult.Failure(RateError.CHART_LOCKED_REQUIRES_NEW_VERSION)
                }

                val chartMilkType = MilkType.fromCode(chart.milkType)
                val cleanDate = effectiveFrom.trim().ifEmpty { chart.effectiveFrom }
                val inputError = RateValidation.validateEntryInputs(
                    milkType = chartMilkType,
                    entryMode = entryMode,
                    fatRaw = fatRaw,
                    snfRaw = snfRaw,
                    fatMinRaw = fatMinRaw,
                    fatMaxRaw = fatMaxRaw,
                    snfMinRaw = snfMinRaw,
                    snfMaxRaw = snfMaxRaw,
                    rateRaw = rateRaw,
                    effectiveFrom = cleanDate
                )
                if (inputError != null) {
                    return@withTransaction RateResult.Failure(inputError)
                }

                val rateScaled = RateValidation.parseDecimal(rateRaw)!!
                    .setScale(2, RoundingMode.HALF_UP)

                val now = System.currentTimeMillis()
                val actor = currentActorName()
                val cleanRemarks = remarks?.trim()?.takeIf { it.isNotEmpty() }

                val updated = existing.copy(
                    entryMode = entryMode.name,
                    fatValue = if (entryMode == RateEntryMode.EXACT) RateValidation.parseDecimal(fatRaw)!!.stripTrailingZeros().toPlainString() else null,
                    snfValue = if (entryMode == RateEntryMode.EXACT) RateValidation.parseDecimal(snfRaw)!!.stripTrailingZeros().toPlainString() else null,
                    fatMin = if (entryMode == RateEntryMode.SLAB) RateValidation.parseDecimal(fatMinRaw)!!.stripTrailingZeros().toPlainString() else null,
                    fatMax = if (entryMode == RateEntryMode.SLAB) RateValidation.parseDecimal(fatMaxRaw)!!.stripTrailingZeros().toPlainString() else null,
                    snfMin = if (entryMode == RateEntryMode.SLAB) RateValidation.parseDecimal(snfMinRaw)!!.stripTrailingZeros().toPlainString() else null,
                    snfMax = if (entryMode == RateEntryMode.SLAB) RateValidation.parseDecimal(snfMaxRaw)!!.stripTrailingZeros().toPlainString() else null,
                    ratePerLiter = rateScaled.toPlainString(),
                    effectiveFrom = cleanDate,
                    remarks = cleanRemarks,
                    status = status.name,
                    updatedBy = actor,
                    updatedAt = now,
                    recordVersion = existing.recordVersion + 1,
                    syncStatus = SyncRecordStatus.PENDING.name,
                    syncUuid = existing.syncUuid.ifBlank { "RENTRY_${existing.rateEntryId}" }
                )

                val existingEntries = rateEntryDao.getEntriesByChartId(chart.rateChartId).map { it.toDomain() }
                val conflictError = RateValidation.findEntryConflict(updated.toDomain(), existingEntries)
                if (conflictError != null) {
                    return@withTransaction RateResult.Failure(conflictError)
                }

                rateEntryDao.updateEntry(updated)
                markLocalUpdateLocked(now)

                rateAuditDao.insertAudit(
                    RateAuditEntity(
                        rateChartId = chart.rateChartId,
                        rateEntryId = rateEntryId,
                        milkType = chart.milkType,
                        action = "RATE_ENTRY_EDITED",
                        actorName = actor,
                        oldValue = formatEntryAuditSummary(existing),
                        newValue = formatEntryAuditSummary(updated),
                        remarks = cleanRemarks,
                        createdAt = now
                    )
                )
                val audit = AuditRecorder.recordInTransaction(
                    database = database,
                    module = AuditModule.RATE_CHART,
                    action = AuditActionType.RATE_CHART_UPDATED,
                    recordId = chart.rateChartId.toString(),
                    recordTitle = "${chart.chartName} • Entry #$rateEntryId",
                    previousValue = formatEntryAuditSummary(existing),
                    newValue = formatEntryAuditSummary(updated),
                    diffSummary = "${formatEntryAuditSummary(existing)} -> ${formatEntryAuditSummary(updated)}",
                    reasonOrRemark = cleanRemarks,
                    performedByOverride = actor,
                    createdAtMillis = now
                )
                SyncQueueEnqueuer.enqueueRateEntry(database, updated, "UPDATE", now)
                SyncQueueEnqueuer.enqueueAuditHistory(database, audit, now)
                RateResult.Success(updated.toDomain())
            }
            if (result is RateResult.Success) SyncScheduler.enqueueImmediateSync(context)
            result
        } catch (e: Exception) {
            RateResult.Failure(RateError.DATABASE_ERROR)
        }
    }

    override suspend fun upsertMatrixCell(
        rateChartId: Long,
        fat: BigDecimal,
        snf: BigDecimal,
        ratePerLiter: BigDecimal
    ): RateResult<RateEntry> = withContext(Dispatchers.IO) {
        if (fat < BigDecimal.ZERO) return@withContext RateResult.Failure(RateError.NEGATIVE_FAT)
        if (snf < BigDecimal.ZERO) return@withContext RateResult.Failure(RateError.NEGATIVE_SNF)
        if (ratePerLiter <= BigDecimal.ZERO) return@withContext RateResult.Failure(RateError.NEGATIVE_OR_ZERO_RATE)

        val cleanFat = fat.setScale(1, RoundingMode.HALF_UP)
        val cleanSnf = snf.setScale(1, RoundingMode.HALF_UP)
        val rateScaled = ratePerLiter.setScale(2, RoundingMode.HALF_UP)

        try {
            val result = database.withTransaction {
                val chart = rateChartDao.getChartById(rateChartId)
                    ?: return@withTransaction RateResult.Failure(RateError.CHART_NOT_FOUND)
                if (chart.isDeleted) {
                    return@withTransaction RateResult.Failure(RateError.CHART_NOT_FOUND)
                }
                if (isChartImmutable(chart)) {
                    return@withTransaction RateResult.Failure(RateError.CHART_LOCKED_REQUIRES_NEW_VERSION)
                }

                val now = System.currentTimeMillis()
                val actor = currentActorName()
                val existingEntities = rateEntryDao.getEntriesByChartId(rateChartId)
                val existingDomains = existingEntities.map { it.toDomain() }

                val matchedEntity = existingEntities.firstOrNull { entity ->
                    entity.entryMode == RateEntryMode.EXACT.name &&
                        RateValidation.parseDecimal(entity.fatValue.orEmpty())?.compareTo(cleanFat) == 0 &&
                        RateValidation.parseDecimal(entity.snfValue.orEmpty())?.compareTo(cleanSnf) == 0
                }

                if (matchedEntity != null) {
                    val updated = matchedEntity.copy(
                        fatValue = cleanFat.stripTrailingZeros().toPlainString(),
                        snfValue = cleanSnf.stripTrailingZeros().toPlainString(),
                        ratePerLiter = rateScaled.toPlainString(),
                        status = RateEntryStatus.ACTIVE.name,
                        updatedBy = actor,
                        updatedAt = now,
                        recordVersion = matchedEntity.recordVersion + 1,
                        syncStatus = SyncRecordStatus.PENDING.name,
                        syncUuid = matchedEntity.syncUuid.ifBlank { "RENTRY_${matchedEntity.rateEntryId}" }
                    )
                    val conflict = RateValidation.findEntryConflict(updated.toDomain(), existingDomains)
                    if (conflict != null) {
                        return@withTransaction RateResult.Failure(conflict)
                    }
                    rateEntryDao.updateEntry(updated)
                    markLocalUpdateLocked(now)
                    rateAuditDao.insertAudit(
                        RateAuditEntity(
                            rateChartId = rateChartId,
                            rateEntryId = updated.rateEntryId,
                            milkType = chart.milkType,
                            action = "RATE_ENTRY_EDITED",
                            actorName = actor,
                            oldValue = formatEntryAuditSummary(matchedEntity),
                            newValue = formatEntryAuditSummary(updated),
                            remarks = "Matrix cell updated",
                            createdAt = now
                        )
                    )
                    SyncQueueEnqueuer.enqueueRateEntry(database, updated, "UPDATE", now)
                    RateResult.Success(updated.toDomain())
                } else {
                    val newEntity = RateEntryEntity(
                        rateChartId = rateChartId,
                        milkType = chart.milkType,
                        entryMode = RateEntryMode.EXACT.name,
                        fatValue = cleanFat.stripTrailingZeros().toPlainString(),
                        snfValue = cleanSnf.stripTrailingZeros().toPlainString(),
                        fatMin = null,
                        fatMax = null,
                        snfMin = null,
                        snfMax = null,
                        ratePerLiter = rateScaled.toPlainString(),
                        effectiveFrom = chart.effectiveFrom,
                        remarks = null,
                        status = RateEntryStatus.ACTIVE.name,
                        createdBy = actor,
                        updatedBy = actor,
                        createdAt = now,
                        updatedAt = now,
                        recordVersion = 1,
                        syncStatus = SyncRecordStatus.PENDING.name,
                        syncUuid = SyncQueueEnqueuer.newSyncUuid("RENTRY")
                    )
                    val conflict = RateValidation.findEntryConflict(newEntity.toDomain(), existingDomains)
                    if (conflict != null) {
                        return@withTransaction RateResult.Failure(conflict)
                    }
                    val id = rateEntryDao.insertEntry(newEntity)
                    val saved = newEntity.copy(rateEntryId = id)
                    markLocalUpdateLocked(now)
                    rateAuditDao.insertAudit(
                        RateAuditEntity(
                            rateChartId = rateChartId,
                            rateEntryId = id,
                            milkType = chart.milkType,
                            action = "RATE_ENTRY_ADDED",
                            actorName = actor,
                            oldValue = null,
                            newValue = formatEntryAuditSummary(saved),
                            remarks = "Matrix cell added",
                            createdAt = now
                        )
                    )
                    SyncQueueEnqueuer.enqueueRateEntry(database, saved, "CREATE", now)
                    RateResult.Success(saved.toDomain())
                }
            }
            if (result is RateResult.Success) SyncScheduler.enqueueImmediateSync(context)
            result
        } catch (e: Exception) {
            RateResult.Failure(RateError.DATABASE_ERROR)
        }
    }

    override suspend fun generateRateMatrix(
        rateChartId: Long,
        fatStart: BigDecimal,
        fatEnd: BigDecimal,
        snfStart: BigDecimal,
        snfEnd: BigDecimal,
        baseRate: BigDecimal,
        fatStepInc: BigDecimal,
        snfStepInc: BigDecimal
    ): RateResult<Int> = withContext(Dispatchers.IO) {
        val fStart = fatStart.setScale(1, RoundingMode.HALF_UP)
        val fEnd = fatEnd.setScale(1, RoundingMode.HALF_UP)
        val sStart = snfStart.setScale(1, RoundingMode.HALF_UP)
        val sEnd = snfEnd.setScale(1, RoundingMode.HALF_UP)

        if (fStart < BigDecimal.ZERO || fEnd < BigDecimal.ZERO) return@withContext RateResult.Failure(RateError.NEGATIVE_FAT)
        if (fStart > fEnd) return@withContext RateResult.Failure(RateError.INVALID_FAT_RANGE)
        if (sStart < BigDecimal.ZERO || sEnd < BigDecimal.ZERO) return@withContext RateResult.Failure(RateError.NEGATIVE_SNF)
        if (sStart > sEnd) return@withContext RateResult.Failure(RateError.INVALID_SNF_RANGE)
        if (baseRate <= BigDecimal.ZERO) return@withContext RateResult.Failure(RateError.NEGATIVE_OR_ZERO_RATE)

        val step = BigDecimal("0.1")
        val fatValues = generateSequence(fStart) { cur ->
            val next = cur.add(step)
            if (next.compareTo(fEnd) <= 0) next else null
        }.toList()
        val snfValues = generateSequence(sStart) { cur ->
            val next = cur.add(step)
            if (next.compareTo(sEnd) <= 0) next else null
        }.toList()

        if (fatValues.isEmpty()) return@withContext RateResult.Failure(RateError.INVALID_FAT_RANGE)
        if (snfValues.isEmpty()) return@withContext RateResult.Failure(RateError.INVALID_SNF_RANGE)
        if (fatValues.size * snfValues.size > 1500) {
            return@withContext RateResult.Failure(RateError.INVALID_FAT_RANGE)
        }

        try {
            val result = database.withTransaction {
                val chart = rateChartDao.getChartById(rateChartId)
                    ?: return@withTransaction RateResult.Failure(RateError.CHART_NOT_FOUND)
                if (chart.isDeleted) {
                    return@withTransaction RateResult.Failure(RateError.CHART_NOT_FOUND)
                }
                if (isChartImmutable(chart)) {
                    return@withTransaction RateResult.Failure(RateError.CHART_LOCKED_REQUIRES_NEW_VERSION)
                }

                val now = System.currentTimeMillis()
                val actor = currentActorName()
                val existingEntities = rateEntryDao.getEntriesByChartId(rateChartId)
                val activeSlabs = existingEntities
                    .map { it.toDomain() }
                    .filter { it.entryMode == RateEntryMode.SLAB && it.status == RateEntryStatus.ACTIVE }

                val existingExactMap = existingEntities
                    .filter { it.entryMode == RateEntryMode.EXACT.name }
                    .mapNotNull { entity ->
                        val f = RateValidation.parseDecimal(entity.fatValue.orEmpty())?.setScale(1, RoundingMode.HALF_UP)
                        val s = RateValidation.parseDecimal(entity.snfValue.orEmpty())?.setScale(1, RoundingMode.HALF_UP)
                        if (f != null && s != null) (f to s) to entity else null
                    }
                    .toMap()

                val toInsert = mutableListOf<RateEntryEntity>()
                val toUpdate = mutableListOf<RateEntryEntity>()

                fatValues.forEachIndexed { fIdx, fat ->
                    snfValues.forEachIndexed { sIdx, snf ->
                        val rate = baseRate
                            .add(fatStepInc.multiply(BigDecimal(fIdx)))
                            .add(snfStepInc.multiply(BigDecimal(sIdx)))
                            .setScale(2, RoundingMode.HALF_UP)

                        if (rate <= BigDecimal.ZERO) {
                            return@withTransaction RateResult.Failure(RateError.NEGATIVE_OR_ZERO_RATE)
                        }

                        val dummyExact = RateEntry(
                            rateEntryId = 0L,
                            rateChartId = rateChartId,
                            milkType = MilkType.fromCode(chart.milkType),
                            entryMode = RateEntryMode.EXACT,
                            fatValue = fat,
                            snfValue = snf,
                            fatMin = null,
                            fatMax = null,
                            snfMin = null,
                            snfMax = null,
                            ratePerLiter = rate,
                            effectiveFrom = chart.effectiveFrom,
                            remarks = null,
                            status = RateEntryStatus.ACTIVE,
                            createdBy = actor,
                            updatedBy = actor,
                            createdAt = now,
                            updatedAt = now
                        )
                        if (activeSlabs.any { RateValidation.rangesOverlap(dummyExact, it) }) {
                            return@withTransaction RateResult.Failure(RateError.OVERLAPPING_RATE_RANGE)
                        }

                        val existing = existingExactMap[fat to snf]
                        if (existing != null) {
                            val updated = existing.copy(
                                ratePerLiter = rate.toPlainString(),
                                status = RateEntryStatus.ACTIVE.name,
                                updatedBy = actor,
                                updatedAt = now,
                                recordVersion = existing.recordVersion + 1,
                                syncStatus = SyncRecordStatus.PENDING.name,
                                syncUuid = existing.syncUuid.ifBlank { "RENTRY_${existing.rateEntryId}" }
                            )
                            toUpdate.add(updated)
                        } else {
                            toInsert.add(
                                RateEntryEntity(
                                    rateChartId = rateChartId,
                                    milkType = chart.milkType,
                                    entryMode = RateEntryMode.EXACT.name,
                                    fatValue = fat.stripTrailingZeros().toPlainString(),
                                    snfValue = snf.stripTrailingZeros().toPlainString(),
                                    fatMin = null,
                                    fatMax = null,
                                    snfMin = null,
                                    snfMax = null,
                                    ratePerLiter = rate.toPlainString(),
                                    effectiveFrom = chart.effectiveFrom,
                                    remarks = null,
                                    status = RateEntryStatus.ACTIVE.name,
                                    createdBy = actor,
                                    updatedBy = actor,
                                    createdAt = now,
                                    updatedAt = now,
                                    recordVersion = 1,
                                    syncStatus = SyncRecordStatus.PENDING.name,
                                    syncUuid = SyncQueueEnqueuer.newSyncUuid("RENTRY")
                                )
                            )
                        }
                    }
                }

                toUpdate.forEach { entry ->
                    rateEntryDao.updateEntry(entry)
                    SyncQueueEnqueuer.enqueueRateEntry(database, entry, "UPDATE", now)
                }
                if (toInsert.isNotEmpty()) {
                    rateEntryDao.insertEntries(toInsert)
                    val savedInserted = rateEntryDao.getEntriesByChartId(rateChartId)
                        .filter { it.createdAt == now && it.entryMode == RateEntryMode.EXACT.name }
                    savedInserted.forEach { SyncQueueEnqueuer.enqueueRateEntry(database, it, "CREATE", now) }
                }

                val affectedCount = toInsert.size + toUpdate.size
                markLocalUpdateLocked(now)
                val summaryDesc = "Matrix ${fStart}-${fEnd} x ${sStart}-${sEnd} ($affectedCount cells)"
                rateAuditDao.insertAudit(
                    RateAuditEntity(
                        rateChartId = rateChartId,
                        milkType = chart.milkType,
                        action = "RATE_MATRIX_GENERATED",
                        actorName = actor,
                        oldValue = null,
                        newValue = summaryDesc,
                        remarks = "Base ₹${baseRate.setScale(2, RoundingMode.HALF_UP)}",
                        createdAt = now
                    )
                )
                val audit = AuditRecorder.recordInTransaction(
                    database = database,
                    module = AuditModule.RATE_CHART,
                    action = AuditActionType.RATE_CHART_UPDATED,
                    recordId = rateChartId.toString(),
                    recordTitle = "${chart.chartName} (v${chart.chartVersion})",
                    previousValue = null,
                    newValue = summaryDesc,
                    diffSummary = summaryDesc,
                    performedByOverride = actor,
                    createdAtMillis = now
                )
                SyncQueueEnqueuer.enqueueAuditHistory(database, audit, now)
                RateResult.Success(affectedCount)
            }
            if (result is RateResult.Success) SyncScheduler.enqueueImmediateSync(context)
            result
        } catch (e: Exception) {
            RateResult.Failure(RateError.DATABASE_ERROR)
        }
    }

    override suspend fun previewLookup(
        milkType: MilkType,
        collectionDate: String,
        fat: Double,
        snf: Double
    ): RateLookupResult = withContext(Dispatchers.IO) {
        rateProvider.lookupRate(
            RateLookupRequest(
                collectionDate = collectionDate.trim(),
                session = com.omkar.dairy.domain.model.CollectionSession.MORNING,
                milkType = milkType,
                fat = fat,
                snf = snf
            )
        )
    }

    override suspend fun buildRecalculationPreview(
        collectionIds: List<Long>
    ): RateResult<List<RecalculationPreviewItem>> = withContext(Dispatchers.IO) {
        if (collectionIds.isEmpty()) {
            return@withContext RateResult.Failure(RateError.NOTHING_SELECTED_FOR_RECALCULATION)
        }
        val pendingRecords = collectionDao.getPendingCollectionsByIds(collectionIds)
        if (pendingRecords.isEmpty()) {
            return@withContext RateResult.Failure(RateError.NOTHING_SELECTED_FOR_RECALCULATION)
        }

        val previewItems = mutableListOf<RecalculationPreviewItem>()
        for (entity in pendingRecords) {
            val domain = entity.toCollectionDomain()
            val lookup = rateProvider.lookupRate(
                RateLookupRequest(
                    collectionDate = domain.collectionDate,
                    session = domain.session,
                    milkType = domain.milkType,
                    fat = domain.fat,
                    snf = domain.snf
                )
            )
            when (lookup) {
                is RateLookupResult.Pending -> {
                    val err = if (lookup.reason == com.omkar.dairy.domain.rate.RatePendingReason.AMBIGUOUS_CONFIGURATION) {
                        RateError.AMBIGUOUS_RATE_FOR_PENDING
                    } else {
                        RateError.CHART_HAS_NO_ACTIVE_ENTRIES
                    }
                    return@withContext RateResult.Failure(err)
                }

                is RateLookupResult.Calculated -> {
                    val total = CollectionMoneyCalculator.calculateTotal(
                        liters = domain.liters,
                        ratePerLiter = lookup.ratePerLiter
                    )
                    previewItems.add(
                        RecalculationPreviewItem(
                            collection = domain,
                            calculatedRate = lookup,
                            newTotalAmount = total
                        )
                    )
                }
            }
        }
        RateResult.Success(previewItems)
    }

    override suspend fun recalculatePendingCollections(
        collectionIds: List<Long>
    ): RateResult<List<MilkCollection>> = withContext(Dispatchers.IO) {
        if (collectionIds.isEmpty()) {
            return@withContext RateResult.Failure(RateError.NOTHING_SELECTED_FOR_RECALCULATION)
        }
        try {
            val result = database.withTransaction {
                val pendingRecords = collectionDao.getPendingCollectionsByIds(collectionIds)
                if (pendingRecords.isEmpty()) {
                    return@withTransaction RateResult.Failure(RateError.NOTHING_SELECTED_FOR_RECALCULATION)
                }

                val now = System.currentTimeMillis()
                val actor = currentActorName()
                val updatedDomains = mutableListOf<MilkCollection>()

                for (entity in pendingRecords) {
                    val milkType = MilkType.fromCode(entity.milkType)
                    val activeCharts = rateChartDao.getActiveChartsForDate(
                        milkType = milkType.name,
                        collectionDate = entity.collectionDate
                    ).map { it.toDomain() }
                    val entriesByChart = activeCharts.associate { c ->
                        c.rateChartId to rateEntryDao.getActiveEntriesByChartId(c.rateChartId).map { it.toDomain() }
                    }
                    val lookup = RateValidation.resolveRate(
                        milkType = milkType,
                        collectionDate = entity.collectionDate,
                        fat = entity.fat,
                        snf = entity.snf,
                        activeChartsForDate = activeCharts,
                        entriesByChartId = entriesByChart
                    )
                    if (lookup !is RateLookupResult.Calculated) {
                        val err = if ((lookup as? RateLookupResult.Pending)?.reason ==
                            com.omkar.dairy.domain.rate.RatePendingReason.AMBIGUOUS_CONFIGURATION
                        ) {
                            RateError.AMBIGUOUS_RATE_FOR_PENDING
                        } else {
                            RateError.CHART_HAS_NO_ACTIVE_ENTRIES
                        }
                        return@withTransaction RateResult.Failure(err)
                    }

                    val scaledRate = lookup.ratePerLiter.setScale(2, RoundingMode.HALF_UP)
                    val total = CollectionMoneyCalculator.calculateTotal(entity.liters, scaledRate)

                    val updatedEntity = entity.copy(
                        ratePerLiter = scaledRate.toPlainString(),
                        totalAmount = total.toPlainString(),
                        rateStatus = RateStatus.CALCULATED.name,
                        rateSourceId = lookup.rateSourceId,
                        calculationVersion = lookup.calculationVersion,
                        pendingReason = null,
                        modifiedAt = now,
                        recordVersion = entity.recordVersion + 1,
                        syncStatus = SyncRecordStatus.PENDING.name,
                        syncUuid = entity.syncUuid.ifBlank { "COL_${entity.collectionId}" }
                    )
                    collectionDao.update(updatedEntity)
                    MilkCollectionLedgerSync.syncInTransaction(
                        database = database,
                        collection = updatedEntity,
                        actorName = actor,
                        now = now
                    )

                    lookup.chartId?.let { usedChartId ->
                        rateChartDao.markChartLockedUsed(usedChartId)
                    }

                    val oldDesc = "PENDING (${entity.pendingReason ?: "UNCONFIGURED"}) | ${entity.liters}L"
                    val newDesc = "CALCULATED: ₹${scaledRate.toPlainString()}/L • Total ₹${total.toPlainString()} | ${lookup.calculationVersion}"

                    rateAuditDao.insertAudit(
                        RateAuditEntity(
                            rateChartId = lookup.chartId,
                            rateEntryId = lookup.entryId,
                            collectionId = entity.collectionId,
                            milkType = entity.milkType,
                            action = "PENDING_RATE_RECALCULATED",
                            actorName = actor,
                            oldValue = oldDesc,
                            newValue = newDesc,
                            remarks = "${entity.customerCodeSnapshot} (${entity.customerNameSnapshot})",
                            createdAt = now
                        )
                    )

                    activityDao.insertActivity(
                        ApplicationActivityEntity(
                            action = "PENDING_RATE_RECALCULATED",
                            description = "Pending rate calculated: ${entity.customerCodeSnapshot} • ₹${total.toPlainString()}",
                            createdAt = now,
                            customerId = entity.customerId,
                            collectionId = entity.collectionId,
                            previousValue = oldDesc,
                            newValue = newDesc
                        )
                    )

                    val audit = AuditRecorder.recordInTransaction(
                        database = database,
                        module = AuditModule.MILK_COLLECTION,
                        action = AuditActionType.MILK_COLLECTION_UPDATED,
                        recordId = entity.collectionId.toString(),
                        recordTitle = "${entity.customerCodeSnapshot} • ${entity.collectionDate}",
                        previousValue = oldDesc,
                        newValue = newDesc,
                        diffSummary = "rateStatus: PENDING -> CALCULATED (₹${total.toPlainString()})",
                        customerId = entity.customerId,
                        customerCodeSnapshot = entity.customerCodeSnapshot,
                        performedByOverride = actor,
                        createdAtMillis = now
                    )
                    SyncQueueEnqueuer.enqueueMilkCollection(database, updatedEntity, "UPDATE", now)
                    SyncQueueEnqueuer.enqueueAuditHistory(database, audit, now)

                    updatedDomains.add(updatedEntity.toCollectionDomain())
                }
                markLocalUpdateLocked(now)
                RateResult.Success(updatedDomains)
            }
            if (result is RateResult.Success) SyncScheduler.enqueueImmediateSync(context)
            result
        } catch (e: Exception) {
            RateResult.Failure(RateError.DATABASE_ERROR)
        }
    }

    override suspend fun adjustRateChartRates(
        sourceChartId: Long,
        direction: RateAdjustmentDirection,
        adjustmentType: RateAdjustmentType,
        adjustmentValue: BigDecimal,
        effectiveFrom: String,
        newChartName: String?,
        remarks: String?,
        activateImmediately: Boolean
    ): RateResult<RateChart> = withContext(Dispatchers.IO) {
        val sp = sessionPreferences
        var preAuthActor: String? = null
        if (sp != null) {
            when (val auth = SecurityCoordinator.validateOwnerOrAdminWriteSession(database, sp, "rate_chart_adjust", recordAuditOnFailure = true)) {
                is SecurityCoordinator.WriteAuthResult.Denied -> {
                    return@withContext RateResult.Failure(
                        if (auth.isSessionExpired) RateError.SESSION_EXPIRED else RateError.UNAUTHORIZED_ACCESS
                    )
                }
                is SecurityCoordinator.WriteAuthResult.AuthorizedOwner -> preAuthActor = auth.actorName
                is SecurityCoordinator.WriteAuthResult.AuthorizedAdmin -> preAuthActor = auth.actorName
            }
        }

        val cleanFrom = effectiveFrom.trim()
        if (!DateTimeFormatterUtil.isValidIsoDate(cleanFrom)) {
            return@withContext RateResult.Failure(RateError.INVALID_EFFECTIVE_FROM)
        }
        if (adjustmentValue <= BigDecimal.ZERO) {
            return@withContext RateResult.Failure(RateError.NEGATIVE_OR_ZERO_RATE)
        }

        try {
            val result = database.withTransaction {
                val txActor = if (sp != null) {
                    when (val txAuth = SecurityCoordinator.validateOwnerOrAdminWriteSession(database, sp, "rate_chart_adjust", recordAuditOnFailure = true)) {
                        is SecurityCoordinator.WriteAuthResult.Denied -> {
                            return@withTransaction RateResult.Failure(
                                if (txAuth.isSessionExpired) RateError.SESSION_EXPIRED else RateError.UNAUTHORIZED_ACCESS
                            )
                        }
                        is SecurityCoordinator.WriteAuthResult.AuthorizedOwner -> txAuth.actorName
                        is SecurityCoordinator.WriteAuthResult.AuthorizedAdmin -> txAuth.actorName
                    }
                } else {
                    preAuthActor
                }
                val source = rateChartDao.getChartById(sourceChartId)
                    ?: return@withTransaction RateResult.Failure(RateError.CHART_NOT_FOUND)
                if (source.isDeleted) {
                    return@withTransaction RateResult.Failure(RateError.CHART_NOT_FOUND)
                }
                val sourceEntries = rateEntryDao.getEntriesByChartId(source.rateChartId)
                val activeSourceEntries = sourceEntries.filter { it.status == RateEntryStatus.ACTIVE.name }
                if (activeSourceEntries.isEmpty()) {
                    return@withTransaction RateResult.Failure(RateError.CHART_HAS_NO_ACTIVE_ENTRIES)
                }

                // Compute and validate every adjusted rate before inserting anything.
                val hundred = BigDecimal("100")
                val adjustedPairs = mutableListOf<Triple<RateEntryEntity, BigDecimal, BigDecimal>>()
                for (entry in sourceEntries) {
                    val oldRate = CollectionMoneyCalculator.parseBigDecimalOrNull(entry.ratePerLiter)
                        ?: return@withTransaction RateResult.Failure(RateError.INVALID_RATE)
                    val newRate = if (entry.status != RateEntryStatus.ACTIVE.name) {
                        oldRate.setScale(2, RoundingMode.HALF_UP)
                    } else {
                        val delta = when (adjustmentType) {
                            RateAdjustmentType.FIXED_AMOUNT -> adjustmentValue
                            RateAdjustmentType.PERCENTAGE -> oldRate.multiply(adjustmentValue)
                                .divide(hundred, 4, RoundingMode.HALF_UP)
                        }
                        val rawNew = when (direction) {
                            RateAdjustmentDirection.INCREASE -> oldRate.add(delta)
                            RateAdjustmentDirection.DECREASE -> oldRate.subtract(delta)
                        }
                        val scaled = rawNew.setScale(2, RoundingMode.HALF_UP)
                        if (scaled <= BigDecimal.ZERO) {
                            return@withTransaction RateResult.Failure(RateError.NEGATIVE_OR_ZERO_RATE)
                        }
                        scaled
                    }
                    adjustedPairs.add(Triple(entry, oldRate.setScale(2, RoundingMode.HALF_UP), newRate))
                }

                val now = System.currentTimeMillis()
                val actor = txActor ?: currentActorName()
                val nextVersion = rateChartDao.getMaxVersionForMilkType(source.milkType) + 1
                val signLabel = if (direction == RateAdjustmentDirection.INCREASE) "+" else "-"
                val valLabel = if (adjustmentType == RateAdjustmentType.PERCENTAGE) {
                    "${adjustmentValue.stripTrailingZeros().toPlainString()}%"
                } else {
                    "₹${adjustmentValue.setScale(2, RoundingMode.HALF_UP).toPlainString()}/L"
                }
                val resolvedName = newChartName?.trim()?.takeIf { it.isNotEmpty() }
                    ?: "${source.chartName} ($signLabel$valLabel)"
                val cleanRemarks = remarks?.trim()?.takeIf { it.isNotEmpty() }
                    ?: "Rate ${direction.name.lowercase(Locale.US)} by $signLabel$valLabel from $cleanFrom"

                // Check overlapping active charts before saving when activating immediately.
                val chartsToClose = mutableListOf<RateChartEntity>()
                if (activateImmediately) {
                    val existingActives = rateChartDao.getActiveChartsByMilkType(source.milkType)
                    for (other in existingActives) {
                        val overlaps = RateValidation.chartEffectivePeriodsOverlap(
                            fromA = cleanFrom,
                            toA = null,
                            fromB = other.effectiveFrom,
                            toB = other.effectiveTo
                        )
                        if (overlaps) {
                            if (other.effectiveTo == null && other.effectiveFrom < cleanFrom) {
                                chartsToClose.add(other)
                            } else {
                                return@withTransaction RateResult.Failure(RateError.OVERLAPPING_ACTIVE_CHART)
                            }
                        }
                    }
                }

                val newStatus = if (activateImmediately) RateChartStatus.ACTIVE.name else RateChartStatus.DRAFT.name
                val newChart = RateChartEntity(
                    chartName = resolvedName,
                    milkType = source.milkType,
                    effectiveFrom = cleanFrom,
                    effectiveTo = null,
                    chartVersion = nextVersion,
                    status = newStatus,
                    isLockedUsed = false,
                    parentChartId = source.rateChartId,
                    remarks = cleanRemarks,
                    createdBy = actor,
                    updatedBy = actor,
                    createdAt = now,
                    updatedAt = now,
                    recordVersion = 1,
                    syncStatus = SyncRecordStatus.PENDING.name,
                    syncUuid = SyncQueueEnqueuer.newSyncUuid("RCHART")
                )
                val newChartId = rateChartDao.insertChart(newChart)
                val savedChart = newChart.copy(rateChartId = newChartId)

                val newEntries = adjustedPairs.map { (orig, _, newRate) ->
                    orig.copy(
                        rateEntryId = 0L,
                        rateChartId = newChartId,
                        ratePerLiter = newRate.toPlainString(),
                        effectiveFrom = cleanFrom,
                        remarks = cleanRemarks,
                        createdBy = actor,
                        updatedBy = actor,
                        createdAt = now,
                        updatedAt = now,
                        recordVersion = 1,
                        syncStatus = SyncRecordStatus.PENDING.name,
                        syncUuid = SyncQueueEnqueuer.newSyncUuid("RENTRY")
                    )
                }
                rateEntryDao.insertEntries(newEntries)

                // Close open-ended predecessor effective period to the day before new effectiveFrom.
                // Historical milk collections and bills remain untouched because their saved rates are preserved.
                for (other in chartsToClose) {
                    val dayBefore = DateTimeFormatterUtil.shiftIsoDate(cleanFrom, -1)
                    val closedOther = other.copy(
                        effectiveTo = dayBefore,
                        updatedBy = actor,
                        updatedAt = now,
                        recordVersion = other.recordVersion + 1,
                        syncStatus = SyncRecordStatus.PENDING.name,
                        syncUuid = other.syncUuid.ifBlank { "RCHART_${other.rateChartId}" }
                    )
                    rateChartDao.updateChart(closedOther)
                    SyncQueueEnqueuer.enqueueRateChart(database, closedOther, "UPDATE", now)
                    rateAuditDao.insertAudit(
                        RateAuditEntity(
                            rateChartId = other.rateChartId,
                            milkType = other.milkType,
                            action = "RATE_CHART_EFFECTIVE_PERIOD_CLOSED",
                            actorName = actor,
                            oldValue = "${other.chartName} (v${other.chartVersion}) open-ended",
                            newValue = "Closed effectiveTo=${DateTimeFormatterUtil.formatIndianDate(dayBefore)} for new v$nextVersion",
                            remarks = cleanRemarks,
                            createdAt = now
                        )
                    )
                }

                val sampleOld = adjustedPairs.filter { it.first.status == RateEntryStatus.ACTIVE.name }
                    .let { list ->
                        val minOld = list.minOf { it.second }.toPlainString()
                        val maxOld = list.maxOf { it.second }.toPlainString()
                        if (minOld == maxOld) "₹$minOld/L" else "₹$minOld–₹$maxOld/L"
                    }
                val sampleNew = adjustedPairs.filter { it.first.status == RateEntryStatus.ACTIVE.name }
                    .let { list ->
                        val minNew = list.minOf { it.third }.toPlainString()
                        val maxNew = list.maxOf { it.third }.toPlainString()
                        if (minNew == maxNew) "₹$minNew/L" else "₹$minNew–₹$maxNew/L"
                    }

                rateAuditDao.insertAudit(
                    RateAuditEntity(
                        rateChartId = newChartId,
                        milkType = source.milkType,
                        action = "RATE_BULK_${direction.name}",
                        actorName = actor,
                        oldValue = "${source.chartName} (v${source.chartVersion}) | $sampleOld",
                        newValue = "${savedChart.chartName} (v${savedChart.chartVersion}) | $sampleNew | Eff: ${DateTimeFormatterUtil.formatIndianDate(cleanFrom)} | $newStatus",
                        remarks = "$signLabel$valLabel | $cleanRemarks",
                        createdAt = now
                    )
                )
                activityDao.insertActivity(
                    ApplicationActivityEntity(
                        action = "RATE_ADJUSTED_${direction.name}",
                        description = "${source.milkType} rate ${direction.name.lowercase(Locale.US)} by $signLabel$valLabel ($sampleOld -> $sampleNew, Eff: $cleanFrom)",
                        createdAt = now,
                        previousValue = sampleOld,
                        newValue = sampleNew
                    )
                )
                val audit = AuditRecorder.recordInTransaction(
                    database = database,
                    module = AuditModule.RATE_CHART,
                    action = AuditActionType.RATE_CHART_CREATED,
                    recordId = newChartId.toString(),
                    recordTitle = "${savedChart.chartName} (v${savedChart.chartVersion})",
                    previousValue = "${source.chartName} v${source.chartVersion}: $sampleOld",
                    newValue = "${savedChart.chartName} v${savedChart.chartVersion}: $sampleNew ($newStatus)",
                    diffSummary = "Bulk $direction $signLabel$valLabel (${activeSourceEntries.size} active entries), Eff $cleanFrom",
                    reasonOrRemark = cleanRemarks,
                    performedByOverride = actor,
                    createdAtMillis = now
                )
                SyncQueueEnqueuer.enqueueRateChart(database, savedChart, "CREATE", now)
                SyncQueueEnqueuer.enqueueAuditHistory(database, audit, now)
                markLocalUpdateLocked(now)
                RateResult.Success(savedChart.toDomain())
            }
            if (result is RateResult.Success) SyncScheduler.enqueueImmediateSync(context)
            result
        } catch (_: Exception) {
            RateResult.Failure(RateError.DATABASE_ERROR)
        }
    }

    private suspend fun isChartImmutable(chart: RateChartEntity): Boolean {
        if (chart.isLockedUsed) return true
        if (chart.status == RateChartStatus.ARCHIVED.name) return true
        if (chart.status == RateChartStatus.ACTIVE.name) return true
        return isChartUsedInCollections(chart)
    }

    private suspend fun isChartUsedInCollections(chart: RateChartEntity): Boolean {
        if (chart.isLockedUsed) return true
        val count = collectionDao.countCollectionsUsingRateChart("RC-${chart.rateChartId}-")
        return count > 0
    }

    private suspend fun currentActorName(): String {
        return ownerDao.getOwner()?.ownerName ?: "Dairy Owner"
    }

    private suspend fun markLocalUpdateLocked(now: Long) {
        settingsDao.getSettings()?.let { settings ->
            settingsDao.upsertSettings(
                settings.copy(lastLocalBackupAt = now, updatedAt = now)
            )
        }
    }

    private fun formatChartAuditSummary(chart: RateChartEntity): String {
        val from = DateTimeFormatterUtil.formatIndianDate(chart.effectiveFrom)
        val to = chart.effectiveTo?.let { DateTimeFormatterUtil.formatIndianDate(it) } ?: "Ongoing"
        return "${chart.chartName} (v${chart.chartVersion}) | ${chart.milkType} | $from -> $to | ${chart.status}"
    }

    private fun formatEntryAuditSummary(entry: RateEntryEntity): String {
        val spec = if (entry.entryMode == RateEntryMode.EXACT.name) {
            "Fat ${entry.fatValue}, SNF ${entry.snfValue}"
        } else {
            "Fat ${entry.fatMin}-${entry.fatMax}, SNF ${entry.snfMin}-${entry.snfMax}"
        }
        return "$spec | ₹${entry.ratePerLiter}/L | ${entry.status}"
    }

    private fun MilkCollectionEntity.toCollectionDomain(): MilkCollection {
        return MilkCollection(
            collectionId = collectionId,
            customerId = customerId,
            customerCodeSnapshot = customerCodeSnapshot,
            customerNameSnapshot = customerNameSnapshot,
            mobileNumberSnapshot = mobileNumberSnapshot,
            collectionDate = collectionDate,
            session = com.omkar.dairy.domain.model.CollectionSession.fromCode(session),
            milkType = MilkType.fromCode(milkType),
            liters = liters,
            fat = fat,
            snf = snf,
            ratePerLiter = CollectionMoneyCalculator.parseBigDecimalOrNull(ratePerLiter),
            totalAmount = CollectionMoneyCalculator.parseBigDecimalOrNull(totalAmount),
            rateStatus = RateStatus.fromCode(rateStatus),
            rateSourceId = rateSourceId,
            calculationVersion = calculationVersion,
            pendingReason = com.omkar.dairy.domain.rate.RatePendingReason.fromCode(pendingReason),
            createdAt = createdAt,
            modifiedAt = modifiedAt,
            isDeleted = isDeleted,
            isReversed = isReversed,
            reversedReason = reversedReason,
            reversedAt = reversedAt,
            correctedFromId = correctedFromId
        )
    }
}

package com.omkar.dairy.data.sync

import androidx.room.withTransaction
import com.omkar.dairy.data.audit.AuditRecorder
import com.omkar.dairy.data.local.OmkarDairyDatabase
import com.omkar.dairy.domain.model.AuditActionType
import com.omkar.dairy.domain.model.AuditModule
import com.omkar.dairy.domain.model.ConflictResolutionChoice
import com.omkar.dairy.domain.model.SyncEntityType
import com.omkar.dairy.domain.model.SyncRecordStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Phase 9: Explicit Conflict Resolution Service.
 * Never silently discards user or financial data:
 * - KEEP_LOCAL: bumps local version above remote & re-enqueues for authoritative cloud update.
 * - USE_REMOTE: applies remote snapshot to Room for non-financial records (protected financial records refuse blind overwrite).
 * - CREATE_CORRECTION_OR_REVERSAL: preserves full comparison in Audit History and promotes local state for explicit accounting review.
 */
class ConflictResolutionService(
    private val database: OmkarDairyDatabase
) {
    suspend fun resolveConflict(
        queueId: Long,
        choice: ConflictResolutionChoice,
        resolutionReason: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val cleanReason = resolutionReason.trim().ifEmpty { "Resolved via ${choice.name}" }
        runCatching {
            database.withTransaction {
                val item = database.syncQueueDao().getById(queueId)
                    ?: error("Sync queue item not found")
                if (item.status != SyncRecordStatus.CONFLICT.name) {
                    error("Item is not in CONFLICT state")
                }

                val entityType = SyncEntityType.fromCode(item.entityType)
                val localId = item.localRecordId.toLongOrNull() ?: 0L
                val now = System.currentTimeMillis()
                val nextVersion = maxOf(item.recordVersion, item.conflictRemoteVersion ?: item.recordVersion) + 1

                if (choice == ConflictResolutionChoice.USE_REMOTE && item.isFinancialProtected) {
                    error("Confirmed financial records cannot be blindly overwritten by remote; choose Keep Local or Create Correction.")
                }

                when (choice) {
                    ConflictResolutionChoice.KEEP_LOCAL -> {
                        val bumpedPayload = bumpVersionAndEnqueue(
                            entityType = entityType,
                            localId = localId,
                            nextVersion = nextVersion,
                            now = now
                        )
                        database.syncQueueDao().update(
                            item.copy(
                                status = SyncRecordStatus.SYNCED.name,
                                resolutionStrategy = choice.name,
                                resolvedAt = now,
                                lastError = null,
                                updatedAt = now
                            )
                        )
                        if (bumpedPayload != null) {
                            SyncQueueEnqueuer.enqueueMutationInTransaction(
                                database = database,
                                entityType = entityType,
                                localRecordId = localId,
                                syncUuid = item.syncUuid,
                                operationType = "CONFLICT_RESOLVED",
                                payloadJson = bumpedPayload,
                                recordVersion = nextVersion,
                                isFinancialProtected = item.isFinancialProtected,
                                now = now
                            )
                        }
                    }

                    ConflictResolutionChoice.USE_REMOTE -> {
                        val remoteJsonStr = item.conflictRemoteJson
                            ?: error("Remote conflict payload unavailable")
                        applyRemoteNonFinancial(
                            entityType = entityType,
                            localId = localId,
                            remoteJson = JSONObject(remoteJsonStr),
                            remoteVersion = item.conflictRemoteVersion ?: nextVersion,
                            now = now
                        )
                        database.syncQueueDao().update(
                            item.copy(
                                status = SyncRecordStatus.SYNCED.name,
                                resolutionStrategy = choice.name,
                                resolvedAt = now,
                                lastError = null,
                                updatedAt = now
                            )
                        )
                    }

                    ConflictResolutionChoice.CREATE_CORRECTION_OR_REVERSAL -> {
                        val bumpedPayload = bumpVersionAndEnqueue(
                            entityType = entityType,
                            localId = localId,
                            nextVersion = nextVersion,
                            now = now
                        )
                        database.syncQueueDao().update(
                            item.copy(
                                status = SyncRecordStatus.SYNCED.name,
                                resolutionStrategy = choice.name,
                                resolvedAt = now,
                                lastError = null,
                                updatedAt = now
                            )
                        )
                        if (bumpedPayload != null) {
                            SyncQueueEnqueuer.enqueueMutationInTransaction(
                                database = database,
                                entityType = entityType,
                                localRecordId = localId,
                                syncUuid = item.syncUuid,
                                operationType = "CONFLICT_RESOLVED",
                                payloadJson = bumpedPayload,
                                recordVersion = nextVersion,
                                isFinancialProtected = item.isFinancialProtected,
                                now = now
                            )
                        }
                    }
                }

                val audit = AuditRecorder.recordInTransaction(
                    database = database,
                    module = AuditModule.SYNC,
                    action = AuditActionType.CONFLICT_RESOLVED,
                    recordId = item.localRecordId,
                    recordTitle = "${item.entityType} #${item.localRecordId}",
                    previousValue = item.conflictRemoteJson ?: item.payloadJson,
                    newValue = item.conflictLocalJson ?: item.payloadJson,
                    diffSummary = "Strategy: ${choice.name} (local v${item.recordVersion} vs remote v${item.conflictRemoteVersion ?: "?"})",
                    reasonOrRemark = cleanReason,
                    createdAtMillis = now
                )
                SyncQueueEnqueuer.enqueueAuditHistory(database, audit, now)
            }
        }
    }

    private suspend fun bumpVersionAndEnqueue(
        entityType: SyncEntityType,
        localId: Long,
        nextVersion: Int,
        now: Long
    ): String? {
        if (localId <= 0L) return null
        return when (entityType) {
            SyncEntityType.CUSTOMER -> {
                val cust = database.customerDao().getCustomerById(localId) ?: return null
                val updated = cust.copy(recordVersion = nextVersion, syncStatus = SyncRecordStatus.PENDING.name, updatedAt = now)
                database.customerDao().updateCustomer(updated)
                JSONObject().apply {
                    put("customerId", updated.customerId)
                    put("customerCode", updated.customerCode)
                    put("customerName", updated.customerName)
                    put("mobileNumber", updated.mobileNumber)
                    put("normalizedMobileNumber", updated.normalizedMobileNumber)
                    put("village", updated.village)
                    put("fullAddress", updated.fullAddress)
                    put("milkType", updated.milkType)
                    put("accountStartDate", updated.accountStartDate)
                    put("status", updated.status)
                    put("remarks", updated.remarks)
                    put("isDeleted", updated.isDeleted)
                    put("recordVersion", updated.recordVersion)
                    put("syncUuid", updated.syncUuid)
                    put("updatedAt", updated.updatedAt)
                }.toString()
            }
            SyncEntityType.MILK_COLLECTION -> {
                val col = database.milkCollectionDao().getById(localId) ?: return null
                val updated = col.copy(recordVersion = nextVersion, syncStatus = SyncRecordStatus.PENDING.name, modifiedAt = now)
                database.milkCollectionDao().update(updated)
                JSONObject().apply {
                    put("collectionId", updated.collectionId)
                    put("customerId", updated.customerId)
                    put("collectionDate", updated.collectionDate)
                    put("session", updated.session)
                    put("milkType", updated.milkType)
                    put("liters", updated.liters)
                    put("fat", updated.fat)
                    put("snf", updated.snf)
                    put("ratePerLiter", updated.ratePerLiter)
                    put("totalAmount", updated.totalAmount)
                    put("rateStatus", updated.rateStatus)
                    put("isDeleted", updated.isDeleted)
                    put("isReversed", updated.isReversed)
                    put("recordVersion", updated.recordVersion)
                    put("syncUuid", updated.syncUuid)
                }.toString()
            }
            SyncEntityType.RATE_CHART -> {
                val chart = database.rateChartDao().getChartById(localId) ?: return null
                val updated = chart.copy(recordVersion = nextVersion, syncStatus = SyncRecordStatus.PENDING.name, updatedAt = now)
                database.rateChartDao().updateChart(updated)
                JSONObject().apply {
                    put("rateChartId", updated.rateChartId)
                    put("chartName", updated.chartName)
                    put("milkType", updated.milkType)
                    put("status", updated.status)
                    put("isDeleted", updated.isDeleted)
                    put("recordVersion", updated.recordVersion)
                    put("syncUuid", updated.syncUuid)
                }.toString()
            }
            SyncEntityType.DAIRY_PROFILE -> {
                val prof = database.dairyProfileDao().getDairyProfile() ?: return null
                val updated = prof.copy(recordVersion = nextVersion, syncStatus = SyncRecordStatus.PENDING.name, updatedAt = now)
                database.dairyProfileDao().upsertDairyProfile(updated)
                JSONObject().apply {
                    put("dairyId", updated.dairyId)
                    put("dairyName", updated.dairyName)
                    put("ownerName", updated.ownerName)
                    put("mobileNumber", updated.mobileNumber)
                    put("recordVersion", updated.recordVersion)
                    put("syncUuid", updated.syncUuid)
                }.toString()
            }
            SyncEntityType.APP_SETTINGS -> {
                val settings = database.appSettingsDao().getSettings() ?: return null
                val updated = settings.copy(recordVersion = nextVersion, syncStatus = SyncRecordStatus.PENDING.name, updatedAt = now)
                database.appSettingsDao().upsertSettings(updated)
                JSONObject().apply {
                    put("settingId", updated.settingId)
                    put("selectedLanguage", updated.selectedLanguage)
                    put("recordVersion", updated.recordVersion)
                    put("syncUuid", updated.syncUuid)
                }.toString()
            }
            else -> null
        }
    }

    private suspend fun applyRemoteNonFinancial(
        entityType: SyncEntityType,
        localId: Long,
        remoteJson: JSONObject,
        remoteVersion: Int,
        now: Long
    ) {
        when (entityType) {
            SyncEntityType.CUSTOMER -> {
                val local = database.customerDao().getCustomerById(localId) ?: return
                val updated = local.copy(
                    customerName = remoteJson.optString("customerName", local.customerName),
                    mobileNumber = remoteJson.optString("mobileNumber", local.mobileNumber),
                    normalizedMobileNumber = remoteJson.optString("normalizedMobileNumber", local.normalizedMobileNumber),
                    village = remoteJson.optString("village", local.village),
                    fullAddress = remoteJson.optString("fullAddress").takeIf { it.isNotBlank() && it != "null" },
                    milkType = remoteJson.optString("milkType", local.milkType),
                    status = remoteJson.optString("status", local.status),
                    remarks = remoteJson.optString("remarks").takeIf { it.isNotBlank() && it != "null" },
                    isDeleted = remoteJson.optBoolean("isDeleted", local.isDeleted),
                    recordVersion = remoteVersion,
                    syncStatus = SyncRecordStatus.SYNCED.name,
                    updatedAt = now
                )
                database.customerDao().updateCustomer(updated)
            }
            SyncEntityType.DAIRY_PROFILE -> {
                val local = database.dairyProfileDao().getDairyProfile() ?: return
                val updated = local.copy(
                    dairyName = remoteJson.optString("dairyName", local.dairyName),
                    ownerName = remoteJson.optString("ownerName", local.ownerName),
                    mobileNumber = remoteJson.optString("mobileNumber", local.mobileNumber),
                    address = remoteJson.optString("address", local.address),
                    village = remoteJson.optString("village", local.village),
                    taluka = remoteJson.optString("taluka", local.taluka),
                    district = remoteJson.optString("district", local.district),
                    state = remoteJson.optString("state", local.state),
                    recordVersion = remoteVersion,
                    syncStatus = SyncRecordStatus.SYNCED.name,
                    updatedAt = now
                )
                database.dairyProfileDao().upsertDairyProfile(updated)
            }
            SyncEntityType.APP_SETTINGS -> {
                val local = database.appSettingsDao().getSettings() ?: return
                val updated = local.copy(
                    selectedLanguage = remoteJson.optString("selectedLanguage", local.selectedLanguage),
                    themeMode = remoteJson.optString("themeMode", local.themeMode),
                    autoLockEnabled = remoteJson.optBoolean("autoLockEnabled", local.autoLockEnabled),
                    autoLockTimeoutMinutes = remoteJson.optInt("autoLockTimeoutMinutes", local.autoLockTimeoutMinutes),
                    allowFutureCollectionDate = remoteJson.optBoolean("allowFutureCollectionDate", local.allowFutureCollectionDate),
                    recordVersion = remoteVersion,
                    syncStatus = SyncRecordStatus.SYNCED.name,
                    updatedAt = now
                )
                database.appSettingsDao().upsertSettings(updated)
            }
            SyncEntityType.RATE_CHART -> {
                val local = database.rateChartDao().getChartById(localId) ?: return
                val updated = local.copy(
                    chartName = remoteJson.optString("chartName", local.chartName),
                    remarks = remoteJson.optString("remarks").takeIf { it.isNotBlank() && it != "null" },
                    recordVersion = remoteVersion,
                    syncStatus = SyncRecordStatus.SYNCED.name,
                    updatedAt = now
                )
                database.rateChartDao().updateChart(updated)
            }
            else -> Unit
        }
    }
}

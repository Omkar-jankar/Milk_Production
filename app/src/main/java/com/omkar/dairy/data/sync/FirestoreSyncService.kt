package com.omkar.dairy.data.sync

import android.app.Activity
import android.content.Context
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.NoCredentialException
import androidx.room.withTransaction
import com.example.R
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.omkar.dairy.data.entity.SyncQueueEntity
import com.omkar.dairy.data.local.OmkarDairyDatabase
import com.omkar.dairy.data.receipt.CustomerCloudSlipService
import com.omkar.dairy.domain.model.SyncEntityType
import com.omkar.dairy.domain.model.SyncRecordStatus
import com.omkar.dairy.domain.model.SyncRunResult
import com.omkar.dairy.utils.ConnectivityMonitor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Phase 9: Offline-first Cloud Sync Engine backed by Firebase Auth (Google Sign-In via Credential Manager)
 * and the single provisioned Firestore database (`R.string.firestore_database_id`).
 *
 * Guarantees:
 * - Idempotency via `sync_operations/{operationId}` check before writing
 * - Safe conflict detection via remote `recordVersion` & SHA-256 comparison
 * - Marks `SYNCED` locally only after Firestore commit confirmation
 * - Zero direct Room wipes; financial records protected against silent overwrites
 */
class FirestoreSyncService(
    private val context: Context,
    private val database: OmkarDairyDatabase,
    private val syncPreferences: SyncPreferences,
    private val connectivityMonitor: ConnectivityMonitor
) {
    private val auth: FirebaseAuth by lazy { FirebaseAuth.getInstance() }
    private val firestore: FirebaseFirestore by lazy {
        FirebaseFirestore.getInstance(
            FirebaseApp.getInstance(),
            context.getString(R.string.firestore_database_id)
        )
    }

    fun getCurrentUser(): FirebaseUser? = runCatching { auth.currentUser }.getOrNull()

    suspend fun signInWithGoogle(activity: Activity): Result<FirebaseUser> {
        return try {
            val webClientIdResId = context.resources.getIdentifier(
                "default_web_client_id",
                "string",
                context.packageName
            )
            val webClientId = if (webClientIdResId != 0) context.getString(webClientIdResId) else ""
            if (webClientId.isBlank()) {
                return Result.failure(IllegalStateException("Missing default_web_client_id"))
            }
            val credentialManager = CredentialManager.create(activity)
            val result = try {
                val signInOption = GetSignInWithGoogleOption.Builder(webClientId).build()
                val req = GetCredentialRequest.Builder().addCredentialOption(signInOption).build()
                credentialManager.getCredential(activity, req)
            } catch (noCred: NoCredentialException) {
                val googleIdOption = GetGoogleIdOption.Builder()
                    .setFilterByAuthorizedAccounts(false)
                    .setServerClientId(webClientId)
                    .setAutoSelectEnabled(false)
                    .build()
                val req = GetCredentialRequest.Builder().addCredentialOption(googleIdOption).build()
                credentialManager.getCredential(activity, req)
            }

            val tokenCred = GoogleIdTokenCredential.createFrom(result.credential.data)
            val firebaseCred = GoogleAuthProvider.getCredential(tokenCred.idToken, null)
            val authResult = auth.signInWithCredential(firebaseCred).await()
            val user = authResult.user
                ?: return Result.failure(IllegalStateException("Firebase sign-in returned null user"))
            Result.success(user)
        } catch (e: CancellationException) {
            throw e
        } catch (_: GetCredentialCancellationException) {
            Result.failure(IllegalStateException("Google Sign-In cancelled"))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun signOut() {
        runCatching {
            CredentialManager.create(context).clearCredentialState(ClearCredentialStateRequest())
        }
        runCatching { auth.signOut() }
    }

    suspend fun syncPendingQueue(includeFailed: Boolean = true): SyncRunResult =
        withContext(Dispatchers.IO) {
            val user = getCurrentUser()
            if (user == null) {
                val reason = "Google Sign-In required for Cloud Sync"
                syncPreferences.recordSyncResult(
                    state = "AUTH_REQUIRED",
                    errorMessage = reason
                )
                return@withContext SyncRunResult.AuthRequired(reason)
            }

            if (!connectivityMonitor.isCurrentlyOnline()) {
                val reason = "Device offline; changes saved locally"
                syncPreferences.recordSyncResult(
                    state = "OFFLINE",
                    errorMessage = reason
                )
                return@withContext SyncRunResult.Completed(
                    syncedCount = 0,
                    failedCount = 0,
                    conflictCount = 0,
                    skippedReason = reason
                )
            }

            val cloudSlipService = CustomerCloudSlipService(
                context = context.applicationContext,
                database = database,
                connectivityMonitor = connectivityMonitor
            )

            val queueDao = database.syncQueueDao()
            val pendingItems = queueDao.getPendingOrFailedItems().filter {
                includeFailed || it.status == SyncRecordStatus.PENDING.name
            }

            if (pendingItems.isEmpty()) {
                val cloudSynced = runCatching { cloudSlipService.syncPendingCloudSlips() }.getOrDefault(0)
                val now = System.currentTimeMillis()
                syncPreferences.recordSyncResult(
                    state = if (cloudSynced > 0) "SYNCED" else "IDLE",
                    succeededAt = now,
                    attemptAt = now,
                    errorMessage = null
                )
                return@withContext SyncRunResult.Completed(cloudSynced, 0, 0)
            }

            syncPreferences.setSyncing()

            var synced = 0
            var failed = 0
            var conflicts = 0
            var lastErr: String? = null

            for (item in pendingItems) {
                when (processSingleQueueItem(user.uid, item)) {
                    ItemOutcome.SYNCED -> synced++
                    ItemOutcome.CONFLICT -> conflicts++
                    is ItemOutcome.FAILED -> {
                        failed++
                    }
                }
            }

            if (failed > 0) {
                lastErr = queueDao.getPendingOrFailedItems()
                    .firstOrNull { it.status == SyncRecordStatus.FAILED.name }
                    ?.lastError
            }

            val cloudSlipsSynced = runCatching { cloudSlipService.syncPendingCloudSlips() }.getOrDefault(0)
            synced += cloudSlipsSynced

            val finishedAt = System.currentTimeMillis()
            val finalState = when {
                conflicts > 0 -> "CONFLICT"
                failed > 0 -> "PARTIAL_ERROR"
                else -> "SYNCED"
            }
            syncPreferences.recordSyncResult(
                state = finalState,
                succeededAt = if (synced > 0 && failed == 0) finishedAt else syncPreferences.getState().lastSuccessfulSyncAt,
                attemptAt = finishedAt,
                errorMessage = lastErr
            )

            SyncRunResult.Completed(
                syncedCount = synced,
                failedCount = failed,
                conflictCount = conflicts
            )
        }

    private sealed interface ItemOutcome {
        data object SYNCED : ItemOutcome
        data object CONFLICT : ItemOutcome
        data class FAILED(val reason: String) : ItemOutcome
    }

    private suspend fun processSingleQueueItem(
        uid: String,
        item: SyncQueueEntity
    ): ItemOutcome {
        val queueDao = database.syncQueueDao()
        val now = System.currentTimeMillis()
        queueDao.update(item.copy(status = SyncRecordStatus.SYNCING.name, updatedAt = now))

        val entityType = SyncEntityType.fromCode(item.entityType)
        return when (entityType) {
            SyncEntityType.AUDIT_HISTORY -> pushAuditHistoryItem(uid, item)
            SyncEntityType.RECYCLE_BIN -> pushRecycleBinItem(uid, item)
            else -> pushDomainSyncRecord(uid, item, entityType)
        }
    }

    private suspend fun pushAuditHistoryItem(
        uid: String,
        item: SyncQueueEntity
    ): ItemOutcome {
        val auditUuid = sanitizeId(item.syncUuid)
        val docPath = "users/$uid/audit_history/$auditUuid"
        return try {
            val docRef = firestore.document(docPath)
            val existing = docRef.get().await()
            if (!existing.exists()) {
                val json = JSONObject(item.payloadJson)
                val payload = mapOf<String, Any?>(
                    "userId" to uid,
                    "auditUuid" to auditUuid,
                    "auditId" to json.optLong("auditId", item.localRecordId.toLongOrNull() ?: 1L).coerceAtLeast(1L),
                    "moduleName" to json.optString("moduleName", "SETTINGS").take(40),
                    "recordId" to json.optString("recordId", item.localRecordId).take(64),
                    "actionType" to json.optString("actionType", "IMPORTANT_SETTINGS_UPDATED").take(64),
                    "actionDate" to json.optString("actionDate", "1970-01-01").take(20),
                    "actionTime" to json.optString("actionTime", "00:00:00").take(20),
                    "performedBy" to json.optString("performedBy", "Dairy Owner").take(80),
                    "previousValue" to json.optStringOrNull("previousValue")?.take(16000),
                    "newValue" to json.optStringOrNull("newValue")?.take(16000),
                    "diffSummary" to json.optStringOrNull("diffSummary")?.take(4000),
                    "reasonRemark" to json.optStringOrNull("reasonOrRemark")?.take(500),
                    "syncedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                docRef.set(payload).await()
            }
            markQueueAndEntitySynced(item)
            ItemOutcome.SYNCED
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            val errJson = FirestoreErrorHandler.handleFirestoreError(
                t, SyncFirestoreOperationType.WRITE, docPath, auth
            )
            val safeErr = com.omkar.dairy.domain.usecase.SecurityInputValidator.scrubSensitiveError(t.localizedMessage ?: errJson)
            markQueueFailed(item, safeErr)
            ItemOutcome.FAILED(safeErr)
        }
    }

    private suspend fun pushRecycleBinItem(
        uid: String,
        item: SyncQueueEntity
    ): ItemOutcome {
        val recycleUuid = sanitizeId(item.syncUuid)
        val docPath = "users/$uid/recycle_bin/$recycleUuid"
        return try {
            val docRef = firestore.document(docPath)
            val json = JSONObject(item.payloadJson)
            val existing = docRef.get().await()
            val status = json.optString("status", "IN_BIN")

            if (!existing.exists()) {
                val payload = mapOf<String, Any?>(
                    "userId" to uid,
                    "recycleUuid" to recycleUuid,
                    "category" to json.optString("category", "NON_FINANCIAL"),
                    "entityType" to json.optString("entityTable", "customers").take(40),
                    "originalRecordId" to json.optLong("originalRecordId", 1L).coerceAtLeast(1L),
                    "displayTitle" to json.optString("displayTitle", "Record").take(150).ifBlank { "Record" },
                    "displaySubtitle" to json.optString("displaySubtitle", "").take(250),
                    "status" to status,
                    "deletedBy" to json.optString("deletedBy", "Dairy Owner").take(80).ifBlank { "Dairy Owner" },
                    "deletionReason" to json.optStringOrNull("deletionReason")?.take(500),
                    "deletedAtMillis" to json.optLong("deletedAt", item.createdAt).coerceAtLeast(0L),
                    "restoredAtMillis" to json.optLongOrNull("restoredAt")?.coerceAtLeast(0L),
                    "permanentlyDeletedAtMillis" to json.optLongOrNull("permanentlyDeletedAt")?.coerceAtLeast(0L),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                docRef.set(payload).await()
            } else if (existing.getString("status") == "IN_BIN" && status != "IN_BIN") {
                val updates = hashMapOf<String, Any>(
                    "status" to status,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                json.optLongOrNull("restoredAt")?.coerceAtLeast(0L)?.let {
                    updates["restoredAtMillis"] = it
                }
                json.optLongOrNull("permanentlyDeletedAt")?.coerceAtLeast(0L)?.let {
                    updates["permanentlyDeletedAtMillis"] = it
                }
                docRef.update(updates).await()
            }

            markQueueAndEntitySynced(item)
            ItemOutcome.SYNCED
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            val errJson = FirestoreErrorHandler.handleFirestoreError(
                t, SyncFirestoreOperationType.WRITE, docPath, auth
            )
            val safeErr = com.omkar.dairy.domain.usecase.SecurityInputValidator.scrubSensitiveError(t.localizedMessage ?: errJson)
            markQueueFailed(item, safeErr)
            ItemOutcome.FAILED(safeErr)
        }
    }

    private suspend fun pushDomainSyncRecord(
        uid: String,
        item: SyncQueueEntity,
        entityType: SyncEntityType
    ): ItemOutcome {
        val opId = sanitizeId(item.operationId)
        val syncUuid = sanitizeId(item.syncUuid)
        val recordKey = sanitizeId("${entityType.name}_$syncUuid")
        val recordPath = "users/$uid/sync_records/$recordKey"
        val opPath = "users/$uid/sync_operations/$opId"

        return try {
            // 1. Idempotency check: if operationId already committed on server, mark synced immediately
            val opSnap = firestore.document(opPath).get().await()
            if (opSnap.exists()) {
                markQueueAndEntitySynced(item)
                return ItemOutcome.SYNCED
            }

            val recordRef = firestore.document(recordPath)
            val opRef = firestore.document(opPath)
            val remoteSnap = recordRef.get().await()
            val localChecksum = SyncQueueEnqueuer.sha256Hex(item.payloadJson)
            val localJsonObj = runCatching { JSONObject(item.payloadJson) }.getOrElse { JSONObject() }
            val isDeleted = localJsonObj.optBoolean("isDeleted", false)
            val localRecordIdLong = item.localRecordId.toLongOrNull() ?: 0L

            if (remoteSnap.exists()) {
                val remoteVersion = (remoteSnap.getLong("recordVersion") ?: 1L).toInt()
                val remoteChecksum = remoteSnap.getString("checksumSha256")
                val remotePayload = remoteSnap.getString("payloadJson")
                val remoteLastOpId = remoteSnap.getString("lastOperationId")

                val hasVersionConflict = remoteVersion > item.recordVersion ||
                    (remoteVersion == item.recordVersion &&
                        remoteChecksum != null &&
                        remoteChecksum != localChecksum &&
                        remoteLastOpId != opId &&
                        item.operationType != "CONFLICT_RESOLVED")

                if (hasVersionConflict) {
                    val detectedAt = System.currentTimeMillis()
                    database.withTransaction {
                        database.syncQueueDao().update(
                            item.copy(
                                status = SyncRecordStatus.CONFLICT.name,
                                conflictLocalJson = item.payloadJson,
                                conflictRemoteJson = remotePayload,
                                conflictRemoteVersion = remoteVersion,
                                conflictRemoteUpdatedAt = remoteSnap.getTimestamp("updatedAt")?.toDate()?.time,
                                conflictDetectedAt = detectedAt,
                                updatedAt = detectedAt
                            )
                        )
                        updateEntitySyncStatusLocked(entityType, localRecordIdLong, SyncRecordStatus.CONFLICT.name)
                    }
                    return ItemOutcome.CONFLICT
                }

                // Safe monotonic update allowed by firestore.rules (one-way latch on financialProtected)
                val effectiveProtected = (remoteSnap.getBoolean("financialProtected") == true) || item.isFinancialProtected
                val batch = firestore.batch()
                batch.update(
                    recordRef,
                    mapOf(
                        "recordVersion" to item.recordVersion,
                        "deleted" to isDeleted,
                        "financialProtected" to effectiveProtected,
                        "checksumSha256" to localChecksum,
                        "payloadJson" to item.payloadJson.take(65000),
                        "lastOperationId" to opId,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                batch.set(
                    opRef,
                    buildOperationLogMap(uid, opId, entityType, localRecordIdLong, syncUuid, item.operationType, item.recordVersion)
                )
                batch.commit().await()
            } else {
                // First create for this recordKey
                val batch = firestore.batch()
                batch.set(
                    recordRef,
                    mapOf(
                        "userId" to uid,
                        "recordKey" to recordKey,
                        "entityType" to entityType.name,
                        "localRecordId" to localRecordIdLong,
                        "syncUuid" to syncUuid,
                        "recordVersion" to item.recordVersion,
                        "deleted" to isDeleted,
                        "financialProtected" to item.isFinancialProtected,
                        "checksumSha256" to localChecksum,
                        "payloadJson" to item.payloadJson.take(65000),
                        "lastOperationId" to opId,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                batch.set(
                    opRef,
                    buildOperationLogMap(uid, opId, entityType, localRecordIdLong, syncUuid, item.operationType, item.recordVersion)
                )
                batch.commit().await()
            }

            markQueueAndEntitySynced(item)
            ItemOutcome.SYNCED
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            val errJson = FirestoreErrorHandler.handleFirestoreError(
                t, SyncFirestoreOperationType.WRITE, recordPath, auth
            )
            val safeErr = com.omkar.dairy.domain.usecase.SecurityInputValidator.scrubSensitiveError(t.localizedMessage ?: errJson)
            markQueueFailed(item, safeErr)
            ItemOutcome.FAILED(safeErr)
        }
    }

    private fun buildOperationLogMap(
        uid: String,
        opId: String,
        entityType: SyncEntityType,
        localRecordId: Long,
        syncUuid: String,
        rawOperationType: String,
        recordVersion: Int
    ): Map<String, Any> {
        val normalizedOp = when (rawOperationType) {
            "CREATE", "UPDATE", "SOFT_DELETE", "RESTORE", "REVERSE_OR_CORRECT", "CONFLICT_RESOLVED" -> rawOperationType
            "UPSERT" -> "UPDATE"
            "APPEND" -> "CREATE"
            else -> "UPDATE"
        }
        return mapOf(
            "userId" to uid,
            "operationId" to opId,
            "entityType" to entityType.name,
            "localRecordId" to localRecordId.coerceAtLeast(0L),
            "syncUuid" to syncUuid,
            "operationType" to normalizedOp,
            "recordVersion" to recordVersion.coerceAtLeast(1),
            "appliedAt" to FieldValue.serverTimestamp()
        )
    }

    private suspend fun markQueueAndEntitySynced(item: SyncQueueEntity) {
        val now = System.currentTimeMillis()
        val entityType = SyncEntityType.fromCode(item.entityType)
        val localId = item.localRecordId.toLongOrNull() ?: 0L
        database.withTransaction {
            database.syncQueueDao().update(
                item.copy(
                    status = SyncRecordStatus.SYNCED.name,
                    lastError = null,
                    updatedAt = now
                )
            )
            updateEntitySyncStatusLocked(entityType, localId, SyncRecordStatus.SYNCED.name)
        }
    }

    private suspend fun markQueueFailed(item: SyncQueueEntity, errorMsg: String) {
        val now = System.currentTimeMillis()
        val entityType = SyncEntityType.fromCode(item.entityType)
        val localId = item.localRecordId.toLongOrNull() ?: 0L
        database.withTransaction {
            database.syncQueueDao().update(
                item.copy(
                    status = SyncRecordStatus.FAILED.name,
                    retryCount = item.retryCount + 1,
                    lastError = errorMsg.take(300),
                    updatedAt = now
                )
            )
            updateEntitySyncStatusLocked(entityType, localId, SyncRecordStatus.FAILED.name)
        }
    }

    private suspend fun updateEntitySyncStatusLocked(
        entityType: SyncEntityType,
        localId: Long,
        syncStatus: String
    ) {
        if (localId <= 0L) return
        when (entityType) {
            SyncEntityType.CUSTOMER -> {
                database.customerDao().getCustomerById(localId)?.let {
                    database.customerDao().updateCustomer(it.copy(syncStatus = syncStatus))
                }
            }
            SyncEntityType.MILK_COLLECTION -> {
                database.milkCollectionDao().getById(localId)?.let {
                    database.milkCollectionDao().update(it.copy(syncStatus = syncStatus))
                }
            }
            SyncEntityType.RATE_CHART -> {
                database.rateChartDao().getChartById(localId)?.let {
                    database.rateChartDao().updateChart(it.copy(syncStatus = syncStatus))
                }
            }
            SyncEntityType.RATE_ENTRY -> {
                database.rateEntryDao().getEntryById(localId)?.let {
                    database.rateEntryDao().updateEntry(it.copy(syncStatus = syncStatus))
                }
            }
            SyncEntityType.LEDGER_TRANSACTION -> {
                database.customerLedgerDao().getById(localId)?.let {
                    database.customerLedgerDao().update(it.copy(syncStatus = syncStatus))
                }
            }
            SyncEntityType.ADVANCE -> {
                database.customerAdvanceDao().getById(localId)?.let {
                    database.customerAdvanceDao().update(it.copy(syncStatus = syncStatus))
                }
            }
            SyncEntityType.RECEIPT -> {
                database.receiptDao().getById(localId)?.let {
                    database.receiptDao().update(it.copy(syncStatus = syncStatus))
                }
            }
            SyncEntityType.DAIRY_PROFILE -> {
                database.dairyProfileDao().getDairyProfile()?.let {
                    database.dairyProfileDao().upsertDairyProfile(it.copy(syncStatus = syncStatus))
                }
            }
            SyncEntityType.APP_SETTINGS -> {
                database.appSettingsDao().getSettings()?.let {
                    database.appSettingsDao().upsertSettings(it.copy(syncStatus = syncStatus))
                }
            }
            SyncEntityType.AUDIT_HISTORY -> {
                database.auditHistoryDao().updateSyncStatus(localId, syncStatus)
            }
            SyncEntityType.RECYCLE_BIN -> {
                database.recycleBinDao().updateSyncStatus(localId, syncStatus)
            }
            SyncEntityType.SALARY_SLIP -> {
                database.salarySlipDao().getById(localId)?.let {
                    database.salarySlipDao().update(it.copy(syncStatus = syncStatus))
                }
            }
            SyncEntityType.ADVANCE_ADJUSTMENT,
            SyncEntityType.FEED_PRODUCT,
            SyncEntityType.FEED_STOCK_MOVEMENT,
            SyncEntityType.FEED_PURCHASE,
            SyncEntityType.FEED_ORDER,
            SyncEntityType.FEED_PAYMENT,
            SyncEntityType.DAIRY_EXPENSE,
            SyncEntityType.DAIRY_INCOME,
            SyncEntityType.SECURITY_EVENT -> Unit
        }
    }

    private fun sanitizeId(raw: String): String {
        return raw.replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
            .take(120)
            .ifBlank { "doc_id" }
    }

    private fun JSONObject.optStringOrNull(key: String): String? {
        if (!has(key) || isNull(key)) return null
        return optString(key).takeIf { it.isNotBlank() && it != "null" }
    }

    private fun JSONObject.optLongOrNull(key: String): Long? {
        if (!has(key) || isNull(key)) return null
        return optLong(key, -1L).takeIf { it >= 0L }
    }
}

package com.omkar.dairy.data.sync

import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import com.omkar.dairy.domain.model.SyncEntityType
import kotlinx.coroutines.tasks.await

data class RemoteTenantRecord(
    val recordKey: String,
    val tenantDairyId: String,
    val ownerUid: String,
    val entityType: String,
    val localRecordId: Long,
    val syncUuid: String,
    val recordVersion: Int,
    val deleted: Boolean,
    val financialProtected: Boolean,
    val checksumSha256: String,
    val payloadJson: String,
    val lastOperationId: String,
    val updatedAtMillis: Long
)

data class TenantPushRequest(
    val tenantDairyId: String,
    val ownerUid: String,
    val recordKey: String,
    val operationId: String,
    val entityType: SyncEntityType,
    val localRecordId: Long,
    val syncUuid: String,
    val operationType: String,
    val recordVersion: Int,
    val deleted: Boolean,
    val financialProtected: Boolean,
    val checksumSha256: String,
    val payloadJson: String
)

sealed interface TenantPushResult {
    data object Committed : TenantPushResult
    data object AlreadyApplied : TenantPushResult
    data class Conflict(val remote: RemoteTenantRecord) : TenantPushResult
    data class Failed(val reason: String, val permissionDenied: Boolean = false) : TenantPushResult
}

interface TenantCloudSyncTransport {
    suspend fun pushRecord(request: TenantPushRequest): TenantPushResult
    suspend fun pullRecords(
        tenantDairyId: String,
        sinceUpdatedAtMillis: Long
    ): Result<List<RemoteTenantRecord>>
}

/**
 * Spark-compatible Firestore transport targeting tenant-scoped collections:
 * - `/dairies/{tenantDairyId}/sync_records/{recordKey}`
 * - `/dairies/{tenantDairyId}/sync_operations/{operationId}`
 */
class FirestoreTenantCloudSyncTransport(
    private val firestoreProvider: () -> FirebaseFirestore?
) : TenantCloudSyncTransport {

    override suspend fun pushRecord(request: TenantPushRequest): TenantPushResult {
        val db = firestoreProvider() ?: return TenantPushResult.Failed("Firestore unavailable")
        val tenant = sanitizeId(request.tenantDairyId)
        val recordKey = sanitizeId(request.recordKey)
        val opId = sanitizeId(request.operationId)
        val recordRef = db.collection("dairies").document(tenant)
            .collection("sync_records").document(recordKey)
        val opRef = db.collection("dairies").document(tenant)
            .collection("sync_operations").document(opId)

        return try {
            val opSnap = opRef.get(Source.SERVER).await()
            if (opSnap.exists()) {
                return TenantPushResult.AlreadyApplied
            }

            val remoteSnap = recordRef.get(Source.SERVER).await()
            val normalizedOp = when (request.operationType) {
                "CREATE", "UPDATE", "SOFT_DELETE", "RESTORE", "REVERSE_OR_CORRECT", "CONFLICT_RESOLVED" -> request.operationType
                "UPSERT" -> "UPDATE"
                "APPEND" -> "CREATE"
                else -> "UPDATE"
            }

            if (remoteSnap.exists()) {
                val remoteVersion = (remoteSnap.getLong("recordVersion") ?: 1L).toInt()
                val remoteChecksum = remoteSnap.getString("checksumSha256").orEmpty()
                val remoteLastOpId = remoteSnap.getString("lastOperationId").orEmpty()
                val hasVersionConflict = remoteVersion > request.recordVersion ||
                    (remoteVersion == request.recordVersion &&
                        remoteChecksum.isNotEmpty() &&
                        remoteChecksum != request.checksumSha256 &&
                        remoteLastOpId != opId)

                if (hasVersionConflict) {
                    val remote = RemoteTenantRecord(
                        recordKey = recordKey,
                        tenantDairyId = tenant,
                        ownerUid = remoteSnap.getString("ownerUid").orEmpty(),
                        entityType = remoteSnap.getString("entityType") ?: request.entityType.name,
                        localRecordId = remoteSnap.getLong("localRecordId") ?: 0L,
                        syncUuid = remoteSnap.getString("syncUuid") ?: request.syncUuid,
                        recordVersion = remoteVersion,
                        deleted = remoteSnap.getBoolean("deleted") == true,
                        financialProtected = remoteSnap.getBoolean("financialProtected") == true,
                        checksumSha256 = remoteChecksum,
                        payloadJson = remoteSnap.getString("payloadJson") ?: "{}",
                        lastOperationId = remoteLastOpId,
                        updatedAtMillis = remoteSnap.getTimestamp("updatedAt")?.toDate()?.time
                            ?: remoteSnap.getLong("clientUpdatedAtMillis") ?: 0L
                    )
                    return TenantPushResult.Conflict(remote)
                }

                val effectiveProtected = (remoteSnap.getBoolean("financialProtected") == true) || request.financialProtected
                val batch = db.batch()
                batch.update(
                    recordRef,
                    mapOf(
                        "recordVersion" to request.recordVersion,
                        "deleted" to request.deleted,
                        "financialProtected" to effectiveProtected,
                        "checksumSha256" to request.checksumSha256,
                        "payloadJson" to request.payloadJson.take(65000),
                        "lastOperationId" to opId,
                        "clientUpdatedAtMillis" to System.currentTimeMillis(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                batch.set(
                    opRef,
                    mapOf(
                        "tenantDairyId" to tenant,
                        "ownerUid" to request.ownerUid,
                        "operationId" to opId,
                        "entityType" to request.entityType.name,
                        "localRecordId" to request.localRecordId.coerceAtLeast(0L),
                        "syncUuid" to request.syncUuid,
                        "operationType" to normalizedOp,
                        "recordVersion" to request.recordVersion.coerceAtLeast(1),
                        "appliedAt" to FieldValue.serverTimestamp()
                    )
                )
                batch.commit().await()
            } else {
                val batch = db.batch()
                batch.set(
                    recordRef,
                    mapOf(
                        "tenantDairyId" to tenant,
                        "ownerUid" to request.ownerUid,
                        "recordKey" to recordKey,
                        "entityType" to request.entityType.name,
                        "localRecordId" to request.localRecordId.coerceAtLeast(0L),
                        "syncUuid" to request.syncUuid,
                        "recordVersion" to request.recordVersion.coerceAtLeast(1),
                        "deleted" to request.deleted,
                        "financialProtected" to request.financialProtected,
                        "checksumSha256" to request.checksumSha256,
                        "payloadJson" to request.payloadJson.take(65000),
                        "lastOperationId" to opId,
                        "clientUpdatedAtMillis" to System.currentTimeMillis(),
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                batch.set(
                    opRef,
                    mapOf(
                        "tenantDairyId" to tenant,
                        "ownerUid" to request.ownerUid,
                        "operationId" to opId,
                        "entityType" to request.entityType.name,
                        "localRecordId" to request.localRecordId.coerceAtLeast(0L),
                        "syncUuid" to request.syncUuid,
                        "operationType" to normalizedOp,
                        "recordVersion" to request.recordVersion.coerceAtLeast(1),
                        "appliedAt" to FieldValue.serverTimestamp()
                    )
                )
                batch.commit().await()
            }
            TenantPushResult.Committed
        } catch (t: Throwable) {
            val isPerm = t.javaClass.simpleName.contains("Firestore") &&
                (t.message?.contains("PERMISSION_DENIED", ignoreCase = true) == true)
            TenantPushResult.Failed(
                reason = com.omkar.dairy.domain.usecase.SecurityInputValidator.scrubSensitiveError(
                    t.localizedMessage ?: t.javaClass.simpleName
                ),
                permissionDenied = isPerm
            )
        }
    }

    override suspend fun pullRecords(
        tenantDairyId: String,
        sinceUpdatedAtMillis: Long
    ): Result<List<RemoteTenantRecord>> {
        val db = firestoreProvider() ?: return Result.failure(IllegalStateException("Firestore unavailable"))
        val tenant = sanitizeId(tenantDairyId)
        return runCatching {
            val col = db.collection("dairies").document(tenant).collection("sync_records")
            val snap = if (sinceUpdatedAtMillis > 0L) {
                val sinceSeconds = sinceUpdatedAtMillis / 1000L
                val sinceNanos = ((sinceUpdatedAtMillis % 1000L) * 1_000_000L).toInt()
                val cursorTs = com.google.firebase.Timestamp(sinceSeconds, sinceNanos)
                col.whereGreaterThanOrEqualTo("updatedAt", cursorTs).get(Source.SERVER).await()
            } else {
                col.get(Source.SERVER).await()
            }
            snap.documents.mapNotNull { doc ->
                val entityType = doc.getString("entityType") ?: return@mapNotNull null
                val syncUuid = doc.getString("syncUuid") ?: return@mapNotNull null
                val payloadJson = doc.getString("payloadJson") ?: return@mapNotNull null
                // Prefer authoritative Firestore server timestamp over untrusted client wall-clock
                // so a device with a skewed clock cannot skip or poison the incremental sync cursor.
                val serverUpdatedAtMillis = doc.getTimestamp("updatedAt")?.toDate()?.time ?: 0L
                RemoteTenantRecord(
                    recordKey = doc.id,
                    tenantDairyId = doc.getString("tenantDairyId") ?: tenant,
                    ownerUid = doc.getString("ownerUid").orEmpty(),
                    entityType = entityType,
                    localRecordId = doc.getLong("localRecordId") ?: 0L,
                    syncUuid = syncUuid,
                    recordVersion = (doc.getLong("recordVersion") ?: 1L).toInt(),
                    deleted = doc.getBoolean("deleted") == true,
                    financialProtected = doc.getBoolean("financialProtected") == true,
                    checksumSha256 = doc.getString("checksumSha256").orEmpty(),
                    payloadJson = payloadJson,
                    lastOperationId = doc.getString("lastOperationId").orEmpty(),
                    updatedAtMillis = serverUpdatedAtMillis
                )
            }
        }
    }

    private fun sanitizeId(raw: String): String =
        raw.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").take(120).ifBlank { "doc_id" }
}

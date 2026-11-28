package com.omkar.dairy.data.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Phase 9: Comprehensive, immutable application-wide Audit History record.
 * Stores structured old/new values and field-level diff summaries without storing sensitive credentials.
 */
@Entity(
    tableName = "audit_history",
    indices = [
        Index(value = ["auditUuid"], unique = true),
        Index(value = ["moduleName"]),
        Index(value = ["actionType"]),
        Index(value = ["actionDate"]),
        Index(value = ["recordId"]),
        Index(value = ["customerId"]),
        Index(value = ["createdAt"])
    ]
)
data class AuditHistoryEntity(
    @PrimaryKey(autoGenerate = true)
    val auditId: Long = 0L,
    val auditUuid: String,
    val moduleName: String,
    val recordId: String,
    val recordTitle: String? = null,
    val actionType: String,
    val actionDate: String, // ISO YYYY-MM-DD
    val actionTime: String, // HH:mm:ss
    val performedBy: String,
    val previousValue: String? = null,
    val newValue: String? = null,
    val diffSummary: String? = null,
    val reasonOrRemark: String? = null,
    val customerId: Long? = null,
    val customerCodeSnapshot: String? = null,
    @ColumnInfo(defaultValue = "'PENDING'")
    val syncStatus: String = "PENDING",
    val createdAt: Long
)

/**
 * Phase 9: Soft-delete Recycle Bin tracking for safe restore and dependency-protected permanent deletion.
 * Confirmed financial records are never inserted here; they use reversal/correction workflows instead.
 */
@Entity(
    tableName = "recycle_bin",
    indices = [
        Index(value = ["recycleUuid"], unique = true),
        Index(value = ["category"]),
        Index(value = ["entityTable", "originalRecordId"]),
        Index(value = ["status"]),
        Index(value = ["deletedAt"])
    ]
)
data class RecycleBinEntity(
    @PrimaryKey(autoGenerate = true)
    val recycleId: Long = 0L,
    val recycleUuid: String,
    val category: String, // CUSTOMER, MILK_COLLECTION, RATE_CHART, OTHER_MASTER, NON_FINANCIAL
    val entityTable: String,
    val originalRecordId: Long,
    val recordCodeOrKey: String,
    val displayTitle: String,
    val displaySubtitle: String,
    val snapshotJson: String,
    val deletedAt: Long,
    val deletedDate: String,
    val deletedTime: String,
    val deletedBy: String,
    val deletionReason: String? = null,
    val status: String, // IN_BIN, RESTORED, PERMANENTLY_DELETED
    val restoredAt: Long? = null,
    val restoredBy: String? = null,
    val permanentlyDeletedAt: Long? = null,
    @ColumnInfo(defaultValue = "'PENDING'")
    val syncStatus: String = "PENDING"
)

/**
 * Phase 9: Idempotent offline-first Cloud Sync Queue with version-based conflict preservation.
 * Each queued mutation carries a unique `operationId` so retried network writes never duplicate server rows.
 */
@Entity(
    tableName = "sync_queue",
    indices = [
        Index(value = ["operationId"], unique = true),
        Index(value = ["entityType", "localRecordId"]),
        Index(value = ["syncUuid"]),
        Index(value = ["status"]),
        Index(value = ["updatedAt"])
    ]
)
data class SyncQueueEntity(
    @PrimaryKey(autoGenerate = true)
    val queueId: Long = 0L,
    val operationId: String,
    val entityType: String,
    val localRecordId: String,
    val syncUuid: String,
    val operationType: String, // UPSERT, SOFT_DELETE, APPEND
    val payloadJson: String,
    val recordVersion: Int,
    val clientUpdatedAt: Long,
    @ColumnInfo(defaultValue = "0")
    val isFinancialProtected: Boolean = false,
    val status: String, // PENDING, SYNCING, SYNCED, FAILED, CONFLICT
    @ColumnInfo(defaultValue = "0")
    val retryCount: Int = 0,
    val lastError: String? = null,
    val conflictLocalJson: String? = null,
    val conflictRemoteJson: String? = null,
    val conflictRemoteVersion: Int? = null,
    val conflictRemoteUpdatedAt: Long? = null,
    val conflictDetectedAt: Long? = null,
    val resolutionStrategy: String? = null, // KEEP_LOCAL, USE_REMOTE, CREATE_CORRECTION_OR_REVERSAL
    val resolvedAt: Long? = null,
    val createdAt: Long,
    val updatedAt: Long
)

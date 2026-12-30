package com.omkar.dairy.domain.model

enum class AuditModule {
    ALL,
    CUSTOMER,
    MILK_COLLECTION,
    RATE_CHART,
    LEDGER,
    PAYMENT,
    ADVANCE,
    ANIMAL_FEED,
    EXPENSE,
    INCOME,
    RECEIPT,
    BACKUP,
    RECYCLE_BIN,
    SETTINGS,
    SYNC,
    SECURITY,
    SESSION;

    companion object {
        fun fromCode(code: String?): AuditModule {
            return entries.firstOrNull { it.name == code } ?: SETTINGS
        }
    }
}

enum class AuditActionType {
    ALL,
    CUSTOMER_CREATED,
    CUSTOMER_UPDATED,
    CUSTOMER_DELETED,
    MILK_COLLECTION_CREATED,
    MILK_COLLECTION_UPDATED,
    MILK_COLLECTION_DELETED,
    MILK_COLLECTION_BULK_DELETED,
    MILK_COLLECTION_CORRECTED_OR_REVERSED,
    TEN_DAY_BILL_GENERATED,
    TEN_DAY_BILL_EDITED,
    RATE_CHART_CREATED,
    RATE_CHART_UPDATED,
    RATE_CHART_DELETED,
    PAYMENT_CREATED,
    PAYMENT_CORRECTED_OR_REVERSED,
    ADVANCE_CREATED,
    ADVANCE_ADJUSTED,
    LEDGER_ADJUSTMENT_CREATED,
    ANIMAL_FEED_PRODUCT_SAVED,
    ANIMAL_FEED_STOCK_ADJUSTED,
    ANIMAL_FEED_PURCHASE_CREATED,
    ANIMAL_FEED_PURCHASE_CANCELLED,
    ANIMAL_FEED_SALE_CREATED,
    ANIMAL_FEED_PAYMENT_RECORDED,
    EXPENSE_CREATED,
    EXPENSE_UPDATED,
    EXPENSE_DELETED,
    EXPENSE_RESTORED,
    EXPENSE_CATEGORY_SAVED,
    INCOME_CREATED,
    INCOME_UPDATED,
    INCOME_DELETED,
    INCOME_RESTORED,
    INCOME_REVERSED,
    RECEIPT_GENERATED,
    BACKUP_CREATED,
    BACKUP_RESTORED,
    RECORD_RESTORED_FROM_RECYCLE_BIN,
    RECORD_PERMANENTLY_DELETED,
    IMPORTANT_SETTINGS_UPDATED,
    CONFLICT_RESOLVED,
    LOGIN_SUCCESS,
    LOGIN_FAILED,
    ACCOUNT_LOCKED,
    OTP_REQUESTED,
    OTP_VERIFIED,
    PASSWORD_CHANGED,
    SESSION_CREATED,
    SESSION_LOGOUT,
    SESSION_REVOKED,
    ALL_OTHER_SESSIONS_REVOKED,
    SUSPICIOUS_LOGIN_DETECTED,
    UNAUTHORIZED_ACCESS_BLOCKED,
    AUTO_LOCK_TRIGGERED,
    SESSION_VALIDATION_FAILED,
    SESSION_REVOCATION_QUEUED,
    SESSION_REVOCATION_RETRY_FAILED,
    STALE_SESSION_BLOCKED,
    OWNER_SESSION_REAUTH_REQUIRED;

    companion object {
        fun fromCode(code: String?): AuditActionType {
            return entries.firstOrNull { it.name == code } ?: IMPORTANT_SETTINGS_UPDATED
        }
    }
}

enum class AuditDatePreset {
    ALL,
    TODAY,
    YESTERDAY,
    THIS_WEEK,
    THIS_MONTH,
    CUSTOM
}

data class AuditFilterQuery(
    val datePreset: AuditDatePreset = AuditDatePreset.ALL,
    val startDate: String = "",
    val endDate: String = "",
    val moduleFilter: AuditModule = AuditModule.ALL,
    val actionFilter: AuditActionType = AuditActionType.ALL,
    val recordIdFilter: String = "",
    val searchQuery: String = "",
    val limit: Int = 500
)

data class AuditHistoryRecord(
    val auditId: Long,
    val auditUuid: String,
    val moduleName: String,
    val recordId: String,
    val recordTitle: String?,
    val actionType: String,
    val actionDate: String,
    val actionTime: String,
    val performedBy: String,
    val previousValue: String?,
    val newValue: String?,
    val diffSummary: String?,
    val reasonOrRemark: String?,
    val customerId: Long?,
    val customerCodeSnapshot: String?,
    val syncStatus: String,
    val createdAt: Long
)

enum class RecycleBinCategory {
    ALL,
    CUSTOMER,
    MILK_COLLECTION,
    RATE_CHART,
    OTHER_MASTER,
    NON_FINANCIAL;

    companion object {
        fun fromCode(code: String?): RecycleBinCategory {
            return entries.firstOrNull { it.name == code } ?: NON_FINANCIAL
        }
    }
}

enum class RecycleBinStatus {
    IN_BIN,
    RESTORED,
    PERMANENTLY_DELETED;

    companion object {
        fun fromCode(code: String?): RecycleBinStatus {
            return entries.firstOrNull { it.name == code } ?: IN_BIN
        }
    }
}

data class RecycleBinItem(
    val recycleId: Long,
    val recycleUuid: String,
    val category: RecycleBinCategory,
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
    val deletionReason: String?,
    val status: RecycleBinStatus,
    val restoredAt: Long?,
    val restoredBy: String?,
    val permanentlyDeletedAt: Long?,
    val syncStatus: String
)

enum class RecycleBinError {
    ITEM_NOT_FOUND,
    ALREADY_RESTORED_OR_REMOVED,
    PARENT_RECORD_MISSING_OR_DELETED,
    DUPLICATE_CONFLICT_CANNOT_RESTORE,
    FINANCIAL_RECORD_PROTECTED,
    BLOCKED_FINANCIAL_DEPENDENCIES,
    DATABASE_ERROR
}

sealed interface RecycleBinResult<out T> {
    data class Success<T>(val data: T) : RecycleBinResult<T>
    data class Failure(val error: RecycleBinError, val detail: String? = null) : RecycleBinResult<Nothing>
}

enum class SyncRecordStatus {
    PENDING,
    SYNCING,
    SYNCED,
    FAILED,
    CONFLICT;

    companion object {
        fun fromCode(code: String?): SyncRecordStatus {
            return entries.firstOrNull { it.name == code } ?: PENDING
        }
    }
}

enum class SyncEntityType {
    CUSTOMER,
    MILK_COLLECTION,
    RATE_CHART,
    RATE_ENTRY,
    LEDGER_TRANSACTION,
    ADVANCE,
    ADVANCE_ADJUSTMENT,
    RECEIPT,
    DAIRY_PROFILE,
    APP_SETTINGS,
    AUDIT_HISTORY,
    RECYCLE_BIN,
    FEED_PRODUCT,
    FEED_STOCK_MOVEMENT,
    FEED_PURCHASE,
    FEED_ORDER,
    FEED_PAYMENT,
    DAIRY_EXPENSE,
    DAIRY_INCOME,
    SECURITY_EVENT,
    SALARY_SLIP;

    companion object {
        fun fromCode(code: String?): SyncEntityType {
            return entries.firstOrNull { it.name == code } ?: CUSTOMER
        }
    }
}

enum class ConflictResolutionChoice {
    KEEP_LOCAL,
    USE_REMOTE,
    CREATE_CORRECTION_OR_REVERSAL
}

data class SyncQueueItem(
    val queueId: Long,
    val operationId: String,
    val entityType: SyncEntityType,
    val localRecordId: String,
    val syncUuid: String,
    val operationType: String,
    val payloadJson: String,
    val recordVersion: Int,
    val clientUpdatedAt: Long,
    val isFinancialProtected: Boolean,
    val status: SyncRecordStatus,
    val retryCount: Int,
    val lastError: String?,
    val conflictLocalJson: String?,
    val conflictRemoteJson: String?,
    val conflictRemoteVersion: Int?,
    val conflictRemoteUpdatedAt: Long?,
    val conflictDetectedAt: Long?,
    val resolutionStrategy: ConflictResolutionChoice?,
    val resolvedAt: Long?,
    val createdAt: Long,
    val updatedAt: Long
)

data class SyncStatusSummary(
    val pendingCount: Int = 0,
    val syncedCount: Int = 0,
    val failedCount: Int = 0,
    val conflictCount: Int = 0,
    val lastSuccessfulSyncAt: Long? = null,
    val lastSyncAttemptAt: Long? = null,
    val currentSyncState: String = "IDLE",
    val lastSyncError: String? = null,
    val isSignedIn: Boolean = false,
    val signedInEmail: String? = null,
    val isOnline: Boolean = false,
    val autoSyncEnabled: Boolean = true
)

sealed interface SyncRunResult {
    data class Completed(
        val syncedCount: Int,
        val failedCount: Int,
        val conflictCount: Int,
        val skippedReason: String? = null
    ) : SyncRunResult

    data class AuthRequired(val message: String) : SyncRunResult
    data class Failed(val message: String) : SyncRunResult
}

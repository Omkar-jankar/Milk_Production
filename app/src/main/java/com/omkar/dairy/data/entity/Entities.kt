package com.omkar.dairy.data.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "owners",
    indices = [
        Index(value = ["mobileNumber"], unique = true),
        Index(value = ["ownerCode"]),
        Index(value = ["accountStatus"]),
        Index(value = ["firebaseUid"])
    ]
)
data class OwnerEntity(
    @PrimaryKey(autoGenerate = true)
    val ownerId: Long = 0L,
    val ownerName: String,
    val mobileNumber: String,
    val email: String? = null,
    val passwordHash: String,
    val recoveryKeyHash: String,
    val createdAt: Long,
    val updatedAt: Long,
    @ColumnInfo(defaultValue = "''")
    val ownerCode: String = "",
    @ColumnInfo(defaultValue = "''")
    val tenantDairyId: String = "",
    val alternateMobile: String? = null,
    val fullAddress: String? = null,
    @ColumnInfo(defaultValue = "''")
    val village: String = "",
    @ColumnInfo(defaultValue = "''")
    val taluka: String = "",
    @ColumnInfo(defaultValue = "''")
    val district: String = "",
    @ColumnInfo(defaultValue = "'Maharashtra'")
    val state: String = "Maharashtra",
    @ColumnInfo(defaultValue = "''")
    val registrationDate: String = "",
    @ColumnInfo(defaultValue = "'ACTIVE'")
    val accountStatus: String = "ACTIVE",
    val createdByAdminId: Long? = null,
    @ColumnInfo(defaultValue = "0")
    val failedLoginAttempts: Int = 0,
    val lockedUntilMillis: Long? = null,
    val lastLoginAt: Long? = null,
    @ColumnInfo(defaultValue = "1")
    val sessionVersion: Long = 1L,
    val firebaseUid: String? = null,
    val authEmail: String? = null
)

@Entity(
    tableName = "dairy_profiles",
    foreignKeys = [
        ForeignKey(
            entity = OwnerEntity::class,
            parentColumns = ["ownerId"],
            childColumns = ["ownerId"],
            onDelete = ForeignKey.RESTRICT
        )
    ],
    indices = [
        Index(value = ["ownerId"], unique = true)
    ]
)
data class DairyProfileEntity(
    @PrimaryKey(autoGenerate = true)
    val dairyId: Long = 0L,
    val ownerId: Long,
    val dairyName: String,
    val dairyCode: String? = null,
    val ownerName: String,
    val mobileNumber: String,
    val address: String,
    val village: String,
    val taluka: String,
    val district: String,
    val state: String,
    val logoPath: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
    @ColumnInfo(defaultValue = "1")
    val recordVersion: Int = 1,
    @ColumnInfo(defaultValue = "'PENDING'")
    val syncStatus: String = "PENDING",
    @ColumnInfo(defaultValue = "''")
    val syncUuid: String = "",
    @ColumnInfo(defaultValue = "''")
    val tenantDairyCode: String = "",
    @ColumnInfo(defaultValue = "''")
    val contactNumber: String = ""
)

@Entity(tableName = "app_settings")
data class AppSettingsEntity(
    @PrimaryKey
    val settingId: Long = 1L,
    val selectedLanguage: String = "mr",
    val themeMode: String = "LIGHT",
    val autoLockEnabled: Boolean = true,
    val autoLockTimeoutMinutes: Int = 5,
    val lastLocalBackupAt: Long? = null,
    val lastCloudBackupAt: Long? = null,
    val cloudBackupStatus: String? = null,
    val allowFutureCollectionDate: Boolean = false,
    val minFatLimit: Double? = null,
    val maxFatLimit: Double? = null,
    val minSnfLimit: Double? = null,
    val maxSnfLimit: Double? = null,
    val createdAt: Long,
    val updatedAt: Long,
    @ColumnInfo(defaultValue = "1")
    val recordVersion: Int = 1,
    @ColumnInfo(defaultValue = "'PENDING'")
    val syncStatus: String = "PENDING",
    @ColumnInfo(defaultValue = "''")
    val syncUuid: String = "",
    @ColumnInfo(defaultValue = "1")
    val variationAlertsEnabled: Boolean = true,
    @ColumnInfo(defaultValue = "10")
    val variationLookbackCount: Int = 10,
    @ColumnInfo(defaultValue = "3")
    val variationMinSamples: Int = 3,
    @ColumnInfo(defaultValue = "25.0")
    val qtyVariationPercent: Double = 25.0,
    @ColumnInfo(defaultValue = "0.5")
    val fatVariationTolerance: Double = 0.5,
    @ColumnInfo(defaultValue = "0.5")
    val snfVariationTolerance: Double = 0.5,
    @ColumnInfo(defaultValue = "'AUTO_DEDUCTION'")
    val advanceDeductionMode: String = "AUTO_DEDUCTION",
    @ColumnInfo(defaultValue = "'0.00'")
    val fixedAdvanceDeductionAmount: String = "0.00"
)

@Entity(
    tableName = "application_activities",
    indices = [
        Index(value = ["createdAt"]),
        Index(value = ["customerId"]),
        Index(value = ["collectionId"])
    ]
)
data class ApplicationActivityEntity(
    @PrimaryKey(autoGenerate = true)
    val activityId: Long = 0L,
    val action: String,
    val description: String,
    val createdAt: Long,
    val customerId: Long? = null,
    val collectionId: Long? = null,
    val previousValue: String? = null,
    val newValue: String? = null
)

/**
 * Legacy Phase 1 structural table retained for non-destructive Room migration compatibility.
 */
@Entity(
    tableName = "milk_producers",
    indices = [
        Index(value = ["producerCode"], unique = true),
        Index(value = ["isActive"])
    ]
)
data class MilkProducerEntity(
    @PrimaryKey(autoGenerate = true)
    val producerId: Long = 0L,
    val producerCode: String,
    val fullName: String,
    val mobileNumber: String? = null,
    val isActive: Boolean = true,
    val createdAt: Long,
    val updatedAt: Long
)

/**
 * Phase 3 Milk Collection record linked to CustomerEntity with snapshot identity,
 * active duplicate protection on (customerId, collectionDate, session, milkType),
 * Phase 4 rate fields, and Phase 9 soft-delete/reversal/sync tracking.
 */
@Entity(
    tableName = "milk_collections",
    foreignKeys = [
        ForeignKey(
            entity = CustomerEntity::class,
            parentColumns = ["customerId"],
            childColumns = ["customerId"],
            onDelete = ForeignKey.RESTRICT
        )
    ],
    indices = [
        Index(
            value = ["customerId", "collectionDate", "session", "milkType"],
            unique = false
        ),
        Index(value = ["collectionDate"]),
        Index(value = ["session"]),
        Index(value = ["milkType"]),
        Index(value = ["rateStatus"]),
        Index(value = ["customerId"]),
        Index(value = ["isDeleted"]),
        Index(value = ["isReversed"])
    ]
)
data class MilkCollectionEntity(
    @PrimaryKey(autoGenerate = true)
    val collectionId: Long = 0L,
    val customerId: Long,
    val customerCodeSnapshot: String,
    val customerNameSnapshot: String,
    val mobileNumberSnapshot: String,
    val collectionDate: String, // ISO YYYY-MM-DD
    val session: String,        // "MORNING" or "EVENING"
    val milkType: String,       // "COW" or "BUFFALO"
    val liters: Double,
    val fat: Double,
    val snf: Double,
    val ratePerLiter: String? = null, // Exact BigDecimal string when rate is resolved
    val totalAmount: String? = null,  // Exact BigDecimal string when rate is resolved
    val rateStatus: String,           // "PENDING" or "CALCULATED"
    val rateSourceId: String? = null,
    val calculationVersion: String? = null,
    val pendingReason: String? = null,
    val createdAt: Long,
    val modifiedAt: Long,
    @ColumnInfo(defaultValue = "0")
    val isDeleted: Boolean = false,
    val deletedAt: Long? = null,
    val deletedBy: String? = null,
    val deletionReason: String? = null,
    @ColumnInfo(defaultValue = "0")
    val isReversed: Boolean = false,
    val reversedReason: String? = null,
    val reversedAt: Long? = null,
    val correctedFromId: Long? = null,
    @ColumnInfo(defaultValue = "1")
    val recordVersion: Int = 1,
    @ColumnInfo(defaultValue = "'PENDING'")
    val syncStatus: String = "PENDING",
    @ColumnInfo(defaultValue = "''")
    val syncUuid: String = ""
)

@Entity(
    tableName = "customers",
    indices = [
        Index(value = ["customerCode"], unique = true),
        Index(value = ["normalizedMobileNumber"], unique = true),
        Index(value = ["status"]),
        Index(value = ["milkType"]),
        Index(value = ["isDeleted"]),
        Index(value = ["ownerId"]),
        Index(value = ["dairyId"])
    ]
)
data class CustomerEntity(
    @PrimaryKey(autoGenerate = true)
    val customerId: Long = 0L,
    val customerCode: String,
    val customerName: String,
    val mobileNumber: String,
    val normalizedMobileNumber: String,
    val village: String,
    val fullAddress: String? = null,
    val milkType: String, // "COW", "BUFFALO", "BOTH"
    val accountStartDate: String, // ISO YYYY-MM-DD
    val status: String, // "ACTIVE", "INACTIVE"
    val remarks: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
    @ColumnInfo(defaultValue = "0")
    val isDeleted: Boolean = false,
    val deletedAt: Long? = null,
    val deletedBy: String? = null,
    val deletionReason: String? = null,
    @ColumnInfo(defaultValue = "1")
    val recordVersion: Int = 1,
    @ColumnInfo(defaultValue = "'PENDING'")
    val syncStatus: String = "PENDING",
    @ColumnInfo(defaultValue = "''")
    val syncUuid: String = "",
    @ColumnInfo(defaultValue = "1")
    val ownerId: Long = 1L,
    @ColumnInfo(defaultValue = "1")
    val dairyId: Long = 1L
)

@Entity(tableName = "customer_sequences")
data class CustomerSequenceEntity(
    @PrimaryKey
    val seqId: Long = 1L,
    val lastNumber: Long = 0L
)

/**
 * Phase 4: Milk Type-separated Rate Chart header with versioning & historical locking.
 */
@Entity(
    tableName = "rate_charts",
    indices = [
        Index(value = ["milkType", "status"]),
        Index(value = ["milkType", "effectiveFrom"]),
        Index(value = ["milkType", "chartVersion"], unique = true),
        Index(value = ["isDeleted"])
    ]
)
data class RateChartEntity(
    @PrimaryKey(autoGenerate = true)
    val rateChartId: Long = 0L,
    val chartName: String,
    val milkType: String,           // "COW" or "BUFFALO"
    val effectiveFrom: String,      // ISO YYYY-MM-DD
    val effectiveTo: String? = null,// Nullable ISO YYYY-MM-DD
    val chartVersion: Int,
    val status: String,             // "DRAFT", "ACTIVE", "INACTIVE", "ARCHIVED"
    val isLockedUsed: Boolean = false,
    val parentChartId: Long? = null,
    val remarks: String? = null,
    val createdBy: String,
    val updatedBy: String,
    val createdAt: Long,
    val updatedAt: Long,
    @ColumnInfo(defaultValue = "0")
    val isDeleted: Boolean = false,
    val deletedAt: Long? = null,
    val deletedBy: String? = null,
    val deletionReason: String? = null,
    @ColumnInfo(defaultValue = "1")
    val recordVersion: Int = 1,
    @ColumnInfo(defaultValue = "'PENDING'")
    val syncStatus: String = "PENDING",
    @ColumnInfo(defaultValue = "''")
    val syncUuid: String = ""
)

/**
 * Phase 4: Configurable exact or slab-based Fat + SNF rate entry stored with exact decimal strings.
 */
@Entity(
    tableName = "rate_entries",
    foreignKeys = [
        ForeignKey(
            entity = RateChartEntity::class,
            parentColumns = ["rateChartId"],
            childColumns = ["rateChartId"],
            onDelete = ForeignKey.RESTRICT
        )
    ],
    indices = [
        Index(value = ["rateChartId"]),
        Index(value = ["milkType"]),
        Index(value = ["status"])
    ]
)
data class RateEntryEntity(
    @PrimaryKey(autoGenerate = true)
    val rateEntryId: Long = 0L,
    val rateChartId: Long,
    val milkType: String,       // "COW" or "BUFFALO"
    val entryMode: String,      // "EXACT" or "SLAB"
    val fatValue: String? = null,
    val snfValue: String? = null,
    val fatMin: String? = null,
    val fatMax: String? = null,
    val snfMin: String? = null,
    val snfMax: String? = null,
    val ratePerLiter: String,
    val effectiveFrom: String,  // ISO YYYY-MM-DD
    val remarks: String? = null,
    val status: String,         // "ACTIVE" or "INACTIVE"
    val createdBy: String,
    val updatedBy: String,
    val createdAt: Long,
    val updatedAt: Long,
    @ColumnInfo(defaultValue = "1")
    val recordVersion: Int = 1,
    @ColumnInfo(defaultValue = "'PENDING'")
    val syncStatus: String = "PENDING",
    @ColumnInfo(defaultValue = "''")
    val syncUuid: String = ""
)

/**
 * Phase 4: Immutable audit log for all rate chart changes and pending rate recalculations.
 */
@Entity(
    tableName = "rate_audits",
    indices = [
        Index(value = ["rateChartId"]),
        Index(value = ["rateEntryId"]),
        Index(value = ["collectionId"]),
        Index(value = ["createdAt"])
    ]
)
data class RateAuditEntity(
    @PrimaryKey(autoGenerate = true)
    val auditId: Long = 0L,
    val rateChartId: Long? = null,
    val rateEntryId: Long? = null,
    val collectionId: Long? = null,
    val milkType: String? = null,
    val action: String,
    val actorName: String,
    val oldValue: String? = null,
    val newValue: String? = null,
    val remarks: String? = null,
    val createdAt: Long
)

/**
 * Phase 5: Financial Ledger Transaction linked to CustomerEntity.
 * Stores all monetary values as exact decimal strings (scale 2).
 * Enforces unique (sourceType, sourceId) to prevent duplicate earning/payment ledger entries.
 */
@Entity(
    tableName = "customer_ledger_transactions",
    foreignKeys = [
        ForeignKey(
            entity = CustomerEntity::class,
            parentColumns = ["customerId"],
            childColumns = ["customerId"],
            onDelete = ForeignKey.RESTRICT
        )
    ],
    indices = [
        Index(value = ["customerId"]),
        Index(value = ["transactionDate"]),
        Index(value = ["transactionType"]),
        Index(value = ["status"]),
        Index(value = ["sourceType", "sourceId"], unique = true)
    ]
)
data class CustomerLedgerTransactionEntity(
    @PrimaryKey(autoGenerate = true)
    val transactionId: Long = 0L,
    val customerId: Long,
    val transactionDate: String, // ISO YYYY-MM-DD
    val transactionType: String, // MILK_EARNING, PAYMENT, ADVANCE_GIVEN, ADVANCE_ADJUSTMENT, ADVANCE_REPAYMENT, MANUAL_CREDIT_ADJUSTMENT, MANUAL_DEBIT_ADJUSTMENT, OPENING_BALANCE, ANIMAL_FEED_DUES, ANIMAL_FEED_ADJUSTMENT, REVERSAL
    val creditAmount: String = "0.00",
    val debitAmount: String = "0.00",
    val description: String,
    val sourceType: String? = null, // MILK_COLLECTION, PAYMENT, ADVANCE, ADVANCE_ADJUSTMENT, MANUAL_ADJUSTMENT, REVERSAL, ANIMAL_FEED
    val sourceId: Long? = null,
    val referenceNumber: String? = null,
    val paymentMode: String? = null,
    val paymentType: String? = null,
    val status: String = "POSTED", // POSTED, REVERSED, CORRECTED
    val reversedTransactionId: Long? = null,
    val remarks: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
    @ColumnInfo(defaultValue = "1")
    val recordVersion: Int = 1,
    @ColumnInfo(defaultValue = "'PENDING'")
    val syncStatus: String = "PENDING",
    @ColumnInfo(defaultValue = "''")
    val syncUuid: String = ""
)

/**
 * Phase 5: Customer Advance register kept separate from milk earnings and milk payments.
 */
@Entity(
    tableName = "customer_advances",
    foreignKeys = [
        ForeignKey(
            entity = CustomerEntity::class,
            parentColumns = ["customerId"],
            childColumns = ["customerId"],
            onDelete = ForeignKey.RESTRICT
        )
    ],
    indices = [
        Index(value = ["customerId"]),
        Index(value = ["advanceDate"]),
        Index(value = ["status"])
    ]
)
data class CustomerAdvanceEntity(
    @PrimaryKey(autoGenerate = true)
    val advanceId: Long = 0L,
    val customerId: Long,
    val advanceDate: String, // ISO YYYY-MM-DD
    val originalAmount: String,
    val remainingAmount: String,
    val purpose: String? = null,
    val paymentMode: String,
    val referenceNumber: String? = null,
    val status: String, // ACTIVE, PARTIALLY_ADJUSTED, FULLY_ADJUSTED, CLOSED
    val remarks: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
    @ColumnInfo(defaultValue = "1")
    val recordVersion: Int = 1,
    @ColumnInfo(defaultValue = "'PENDING'")
    val syncStatus: String = "PENDING",
    @ColumnInfo(defaultValue = "''")
    val syncUuid: String = ""
)

/**
 * Phase 5: Partial or full Advance Adjustment / Return history records.
 */
@Entity(
    tableName = "advance_adjustments",
    foreignKeys = [
        ForeignKey(
            entity = CustomerAdvanceEntity::class,
            parentColumns = ["advanceId"],
            childColumns = ["advanceId"],
            onDelete = ForeignKey.RESTRICT
        ),
        ForeignKey(
            entity = CustomerEntity::class,
            parentColumns = ["customerId"],
            childColumns = ["customerId"],
            onDelete = ForeignKey.RESTRICT
        )
    ],
    indices = [
        Index(value = ["advanceId"]),
        Index(value = ["customerId"]),
        Index(value = ["adjustmentDate"])
    ]
)
data class AdvanceAdjustmentEntity(
    @PrimaryKey(autoGenerate = true)
    val adjustmentId: Long = 0L,
    val advanceId: Long,
    val customerId: Long,
    val adjustmentDate: String, // ISO YYYY-MM-DD
    val adjustmentAmount: String,
    val adjustmentKind: String = "BILL_ADJUSTMENT", // BILL_ADJUSTMENT or CASH_RETURN
    val targetTransactionId: Long? = null,
    val remarks: String? = null,
    val createdAt: Long,
    @ColumnInfo(defaultValue = "1")
    val recordVersion: Int = 1,
    @ColumnInfo(defaultValue = "'PENDING'")
    val syncStatus: String = "PENDING",
    @ColumnInfo(defaultValue = "''")
    val syncUuid: String = ""
)

/**
 * Phase 5: Immutable Audit Trail for all financial ledger, payment, advance, and reversal actions.
 */
@Entity(
    tableName = "ledger_audits",
    indices = [
        Index(value = ["customerId"]),
        Index(value = ["transactionId"]),
        Index(value = ["advanceId"]),
        Index(value = ["createdAt"])
    ]
)
data class LedgerAuditEntity(
    @PrimaryKey(autoGenerate = true)
    val auditId: Long = 0L,
    val customerId: Long,
    val transactionId: Long? = null,
    val advanceId: Long? = null,
    val action: String,
    val actorName: String,
    val oldValue: String? = null,
    val newValue: String? = null,
    val remarks: String? = null,
    val createdAt: Long
)

/**
 * Phase 6: Metadata for generated PDF receipts & customer statements.
 * Enforces unique receipt numbers and links back to actual source records without duplicating ledger data.
 */
@Entity(
    tableName = "receipts",
    foreignKeys = [
        ForeignKey(
            entity = CustomerEntity::class,
            parentColumns = ["customerId"],
            childColumns = ["customerId"],
            onDelete = ForeignKey.RESTRICT
        )
    ],
    indices = [
        Index(value = ["receiptNumber"], unique = true),
        Index(value = ["customerId"]),
        Index(value = ["receiptType"]),
        Index(value = ["sourceTransactionId"]),
        Index(value = ["generatedAt"])
    ]
)
data class ReceiptEntity(
    @PrimaryKey(autoGenerate = true)
    val receiptId: Long = 0L,
    val receiptNumber: String,
    val receiptType: String, // MILK_COLLECTION, PAYMENT, ADVANCE, CUSTOMER_LEDGER_STATEMENT, MONTHLY_STATEMENT
    val customerId: Long,
    val sourceTransactionId: Long? = null,
    val periodStartDate: String? = null,
    val periodEndDate: String? = null,
    val amountText: String? = null,
    val rateStatusSnapshot: String? = null,
    val generatedAt: Long,
    val fileName: String,
    val fileUri: String? = null,
    val status: String, // GENERATED, SAVED, SHARED, REGENERATED
    @ColumnInfo(defaultValue = "1")
    val recordVersion: Int = 1,
    @ColumnInfo(defaultValue = "'PENDING'")
    val syncStatus: String = "PENDING",
    @ColumnInfo(defaultValue = "''")
    val syncUuid: String = ""
)

/**
 * Phase 6: Database-backed atomic counter per receipt prefix/year for unique restart-safe receipt numbers.
 */
@Entity(tableName = "receipt_sequences")
data class ReceiptSequenceEntity(
    @PrimaryKey
    val sequenceKey: String,
    val lastNumber: Long
)

/**
 * Phase 7: Immutable Audit Trail for Report & Analytics generation, PDF exports, and filter/settings updates.
 */
@Entity(
    tableName = "report_audits",
    indices = [
        Index(value = ["reportType"]),
        Index(value = ["createdAt"]),
        Index(value = ["customerId"])
    ]
)
data class ReportAuditEntity(
    @PrimaryKey(autoGenerate = true)
    val auditId: Long = 0L,
    val reportType: String,
    val action: String,
    val actorName: String,
    val dateRangeSummary: String,
    val customerId: Long? = null,
    val fileName: String? = null,
    val details: String? = null,
    val createdAt: Long
)

/**
 * Phase 8: Persistent Backup & Restore history record stored in Room.
 * Tracks local, Google Drive, and Firebase Cloud Storage backups with integrity checksums and statuses.
 */
@Entity(
    tableName = "backups",
    indices = [
        Index(value = ["createdAtMillis"]),
        Index(value = ["status"]),
        Index(value = ["location"])
    ]
)
data class BackupRecordEntity(
    @PrimaryKey
    val backupId: String,
    val createdAtMillis: Long,
    val backupDate: String,
    val backupTime: String,
    val location: String, // "LOCAL", "GOOGLE_DRIVE", "FIREBASE"
    val backupType: String, // "MANUAL", "AUTOMATIC", "PRE_RESTORE_SAFETY"
    val fileName: String,
    val localUriOrPath: String? = null,
    val remoteFileId: String? = null,
    val fileSizeBytes: Long,
    val formatVersion: Int,
    val schemaVersion: Int,
    val sha256Checksum: String,
    val status: String, // "PENDING", "IN_PROGRESS", "SUCCESSFUL", "FAILED"
    val errorDetails: String? = null,
    val recordCountSummary: String,
    val updatedAtMillis: Long
)

@Entity(
    tableName = "animal_feed_sales",
    foreignKeys = [
        ForeignKey(
            entity = CustomerEntity::class,
            parentColumns = ["customerId"],
            childColumns = ["customerId"],
            onDelete = ForeignKey.RESTRICT
        )
    ],
    indices = [
        Index(value = ["customerId"]),
        Index(value = ["saleDate"]),
        Index(value = ["isDeleted"])
    ]
)
data class AnimalFeedSaleEntity(
    @PrimaryKey(autoGenerate = true)
    val feedSaleId: Long = 0L,
    val customerId: Long,
    val customerCodeSnapshot: String,
    val customerNameSnapshot: String,
    val saleDate: String,
    val feedItemName: String,
    val quantity: Double,
    val unitLabel: String, // BAGS, KG
    val ratePerUnit: String,
    val totalAmount: String,
    val settlementMode: String, // DEDUCT_FROM_BILL, CREDIT_DUE, CASH_PAID
    val linkedDuesTxId: Long? = null,
    val linkedAdjustmentTxId: Long? = null,
    val remarks: String? = null,
    @ColumnInfo(defaultValue = "0")
    val isDeleted: Int = 0,
    val createdAt: Long,
    val updatedAt: Long
)

@Entity(
    tableName = "milk_sales",
    indices = [
        Index(value = ["saleDate"]),
        Index(value = ["isPaid"]),
        Index(value = ["isDeleted"]),
        Index(value = ["ownerId", "dairyId"])
    ]
)
data class MilkSaleEntity(
    @PrimaryKey(autoGenerate = true)
    val saleId: Long = 0L,
    val saleDate: String,
    val session: String, // MORNING, EVENING
    val milkType: String, // COW, BUFFALO
    val buyerType: String, // RETAIL, DAIRY_SANGH, HOTEL_SHOP
    val buyerName: String,
    val buyerMobile: String? = null,
    val liters: Double,
    val ratePerLiter: String,
    val totalAmount: String,
    val paymentMode: String,
    @ColumnInfo(defaultValue = "1")
    val isPaid: Int = 1,
    val remarks: String? = null,
    @ColumnInfo(defaultValue = "0")
    val isDeleted: Int = 0,
    val createdAt: Long,
    val updatedAt: Long,
    @ColumnInfo(defaultValue = "1")
    val ownerId: Long = 1L,
    @ColumnInfo(defaultValue = "1")
    val dairyId: Long = 1L
)

@Entity(
    tableName = "dairy_expenses",
    indices = [
        Index(value = ["expenseDate"]),
        Index(value = ["category"]),
        Index(value = ["isDeleted"]),
        Index(value = ["ownerId", "dairyId"]),
        Index(value = ["paymentStatus"]),
        Index(value = ["ownerId", "dairyId", "expenseDate"])
    ]
)
data class DairyExpenseEntity(
    @PrimaryKey(autoGenerate = true)
    val expenseId: Long = 0L,
    val expenseDate: String,
    val category: String,
    val title: String,
    val amount: String,
    val paymentMode: String,
    val paidTo: String? = null,
    val remarks: String? = null,
    @ColumnInfo(defaultValue = "0")
    val isDeleted: Int = 0,
    val createdAt: Long,
    val updatedAt: Long,
    @ColumnInfo(defaultValue = "1")
    val ownerId: Long = 1L,
    @ColumnInfo(defaultValue = "1")
    val dairyId: Long = 1L,
    @ColumnInfo(defaultValue = "''")
    val expenseNumber: String = "",
    val customCategoryId: Long? = null,
    val customCategoryName: String? = null,
    @ColumnInfo(defaultValue = "'PAID'")
    val paymentStatus: String = "PAID",
    val receiptAttachmentUri: String? = null,
    @ColumnInfo(defaultValue = "'Dairy Owner'")
    val createdBy: String = "Dairy Owner",
    @ColumnInfo(defaultValue = "'Dairy Owner'")
    val updatedBy: String = "Dairy Owner",
    val deletedAt: Long? = null,
    val deletedBy: String? = null,
    val deletionReason: String? = null,
    val duplicateGuardKey: String? = null,
    @ColumnInfo(defaultValue = "1")
    val recordVersion: Int = 1,
    @ColumnInfo(defaultValue = "'PENDING'")
    val syncStatus: String = "PENDING",
    @ColumnInfo(defaultValue = "''")
    val syncUuid: String = ""
)

@Entity(
    tableName = "salary_slips",
    foreignKeys = [
        ForeignKey(
            entity = CustomerEntity::class,
            parentColumns = ["customerId"],
            childColumns = ["customerId"],
            onDelete = ForeignKey.RESTRICT
        )
    ],
    indices = [
        Index(value = ["customerId"]),
        Index(value = ["ownerId", "dairyId"]),
        Index(value = ["milkType"]),
        Index(value = ["periodStartDate", "periodEndDate"]),
        Index(
            value = ["ownerId", "dairyId", "customerId", "periodStartDate", "periodEndDate", "milkType"],
            unique = true
        )
    ]
)
data class SalarySlipEntity(
    @PrimaryKey(autoGenerate = true)
    val salarySlipId: Long = 0L,
    val ownerId: Long,
    val dairyId: Long,
    val customerId: Long,
    val slipNumber: String,
    val periodStartDate: String,
    val periodEndDate: String,
    val milkType: String, // Strictly "COW" or "BUFFALO"
    val totalEntries: Int,
    val totalLiters: Double,
    val avgFat: Double,
    val avgSnf: Double,
    val ratePerLiterText: String,
    val milkAmountText: String,
    val openingBalanceText: String,
    val deductionsText: String,
    val advancesAdjustedText: String,
    val netPayableText: String,
    val closingDueText: String,
    val remarks: String? = null,
    @ColumnInfo(defaultValue = "0")
    val isManuallyEdited: Boolean = false,
    val modifiedBy: String? = null,
    val modifiedAt: Long? = null,
    @ColumnInfo(defaultValue = "1")
    val recordVersion: Int = 1,
    @ColumnInfo(defaultValue = "'PENDING'")
    val syncStatus: String = "PENDING",
    @ColumnInfo(defaultValue = "''")
    val syncUuid: String = "",
    val createdAt: Long,
    val updatedAt: Long
)

/**
 * Non-destructive v18 table persisting generated/edited 10-day milk bills,
 * advance deduction mode/breakdown snapshots, editable feed/advance overrides,
 * and preserved version history (SUPERSEDED vs FINALIZED).
 */
@Entity(
    tableName = "ten_day_bills",
    foreignKeys = [
        ForeignKey(
            entity = CustomerEntity::class,
            parentColumns = ["customerId"],
            childColumns = ["customerId"],
            onDelete = ForeignKey.RESTRICT
        )
    ],
    indices = [
        Index(value = ["ownerId", "dairyId"]),
        Index(value = ["customerId"]),
        Index(value = ["periodStartDate", "periodEndDate"]),
        Index(value = ["customerId", "periodStartDate", "periodEndDate", "billVersion"], unique = true),
        Index(value = ["status"])
    ]
)
data class TenDayBillEntity(
    @PrimaryKey(autoGenerate = true)
    val billId: Long = 0L,
    val ownerId: Long,
    val dairyId: Long,
    val customerId: Long,
    val billNumber: String,
    val periodStartDate: String,
    val periodEndDate: String,
    val billVersion: Int = 1,
    val status: String = "FINALIZED", // FINALIZED or SUPERSEDED
    val advanceDeductionMode: String = "AUTO_DEDUCTION",
    val milkAmountText: String,
    val openingAdvanceBalanceText: String,
    val previousAdvanceDeductionsText: String,
    val defaultAdvanceDeductionText: String,
    val appliedAdvanceDeductionText: String,
    val remainingAdvanceBalanceText: String,
    val defaultFeedDeductionText: String,
    val appliedFeedDeductionText: String,
    val otherAdjustmentsText: String,
    val finalPayableText: String,
    @ColumnInfo(defaultValue = "0")
    val isEdited: Boolean = false,
    val editReason: String? = null,
    val linkedAdvanceAdjId: Long? = null,
    val linkedAdvanceTxId: Long? = null,
    val linkedFeedAdjTxId: Long? = null,
    val createdBy: String = "",
    val modifiedBy: String = "",
    val createdAt: Long,
    val updatedAt: Long,
    @ColumnInfo(defaultValue = "1")
    val recordVersion: Int = 1,
    @ColumnInfo(defaultValue = "'PENDING'")
    val syncStatus: String = "PENDING",
    @ColumnInfo(defaultValue = "''")
    val syncUuid: String = ""
)



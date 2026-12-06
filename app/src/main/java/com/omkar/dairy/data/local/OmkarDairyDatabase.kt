package com.omkar.dairy.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.omkar.dairy.data.dao.AdvanceAdjustmentDao
import com.omkar.dairy.data.dao.AnimalFeedSaleDao
import com.omkar.dairy.data.dao.AppSettingsDao
import com.omkar.dairy.data.dao.ApplicationActivityDao
import com.omkar.dairy.data.dao.AuditHistoryDao
import com.omkar.dairy.data.dao.BackupDao
import com.omkar.dairy.data.dao.CustomerAdvanceDao
import com.omkar.dairy.data.dao.CustomerDao
import com.omkar.dairy.data.dao.CustomerLedgerDao
import com.omkar.dairy.data.dao.DairyExpenseDao
import com.omkar.dairy.data.dao.DairyProfileDao
import com.omkar.dairy.data.dao.DashboardStatsDao
import com.omkar.dairy.data.dao.LedgerAuditDao
import com.omkar.dairy.data.dao.MilkCollectionDao
import com.omkar.dairy.data.dao.MilkSaleDao
import com.omkar.dairy.data.dao.OwnerDao
import com.omkar.dairy.data.dao.RateAuditDao
import com.omkar.dairy.data.dao.RateChartDao
import com.omkar.dairy.data.dao.RateEntryDao
import com.omkar.dairy.data.dao.ReceiptDao
import com.omkar.dairy.data.dao.ReceiptSequenceDao
import com.omkar.dairy.data.dao.RecycleBinDao
import com.omkar.dairy.data.dao.ReportAuditDao
import com.omkar.dairy.data.dao.ReportDao
import com.omkar.dairy.data.dao.SyncQueueDao
import com.omkar.dairy.data.entity.AdvanceAdjustmentEntity
import com.omkar.dairy.data.entity.AnimalFeedSaleEntity
import com.omkar.dairy.data.entity.AppSettingsEntity
import com.omkar.dairy.data.entity.ApplicationActivityEntity
import com.omkar.dairy.data.entity.AuditHistoryEntity
import com.omkar.dairy.data.entity.BackupRecordEntity
import com.omkar.dairy.data.entity.CustomerAdvanceEntity
import com.omkar.dairy.data.entity.CustomerEntity
import com.omkar.dairy.data.entity.CustomerLedgerTransactionEntity
import com.omkar.dairy.data.entity.CustomerSequenceEntity
import com.omkar.dairy.data.entity.DairyExpenseEntity
import com.omkar.dairy.data.entity.DairyProfileEntity
import com.omkar.dairy.data.entity.LedgerAuditEntity
import com.omkar.dairy.data.entity.MilkCollectionEntity
import com.omkar.dairy.data.entity.MilkProducerEntity
import com.omkar.dairy.data.entity.MilkSaleEntity
import com.omkar.dairy.data.entity.OwnerEntity
import com.omkar.dairy.data.entity.RateAuditEntity
import com.omkar.dairy.data.entity.RateChartEntity
import com.omkar.dairy.data.entity.RateEntryEntity
import com.omkar.dairy.data.entity.ReceiptEntity
import com.omkar.dairy.data.entity.ReceiptSequenceEntity
import com.omkar.dairy.data.entity.RecycleBinEntity
import com.omkar.dairy.data.entity.ReportAuditEntity
import com.omkar.dairy.data.entity.SyncQueueEntity

@Database(
    entities = [
        OwnerEntity::class,
        DairyProfileEntity::class,
        AppSettingsEntity::class,
        ApplicationActivityEntity::class,
        MilkProducerEntity::class,
        MilkCollectionEntity::class,
        CustomerEntity::class,
        CustomerSequenceEntity::class,
        RateChartEntity::class,
        RateEntryEntity::class,
        RateAuditEntity::class,
        CustomerLedgerTransactionEntity::class,
        CustomerAdvanceEntity::class,
        AdvanceAdjustmentEntity::class,
        LedgerAuditEntity::class,
        ReceiptEntity::class,
        ReceiptSequenceEntity::class,
        ReportAuditEntity::class,
        BackupRecordEntity::class,
        AuditHistoryEntity::class,
        RecycleBinEntity::class,
        SyncQueueEntity::class,
        AnimalFeedSaleEntity::class,
        MilkSaleEntity::class,
        DairyExpenseEntity::class
    ],
    version = 10,
    exportSchema = false
)
abstract class OmkarDairyDatabase : RoomDatabase() {
    abstract fun ownerDao(): OwnerDao
    abstract fun dairyProfileDao(): DairyProfileDao
    abstract fun appSettingsDao(): AppSettingsDao
    abstract fun applicationActivityDao(): ApplicationActivityDao
    abstract fun dashboardStatsDao(): DashboardStatsDao
    abstract fun customerDao(): CustomerDao
    abstract fun milkCollectionDao(): MilkCollectionDao
    abstract fun rateChartDao(): RateChartDao
    abstract fun rateEntryDao(): RateEntryDao
    abstract fun rateAuditDao(): RateAuditDao
    abstract fun customerLedgerDao(): CustomerLedgerDao
    abstract fun customerAdvanceDao(): CustomerAdvanceDao
    abstract fun advanceAdjustmentDao(): AdvanceAdjustmentDao
    abstract fun ledgerAuditDao(): LedgerAuditDao
    abstract fun receiptDao(): ReceiptDao
    abstract fun receiptSequenceDao(): ReceiptSequenceDao
    abstract fun reportDao(): ReportDao
    abstract fun reportAuditDao(): ReportAuditDao
    abstract fun backupDao(): BackupDao
    abstract fun auditHistoryDao(): AuditHistoryDao
    abstract fun recycleBinDao(): RecycleBinDao
    abstract fun syncQueueDao(): SyncQueueDao
    abstract fun animalFeedSaleDao(): AnimalFeedSaleDao
    abstract fun milkSaleDao(): MilkSaleDao
    abstract fun dairyExpenseDao(): DairyExpenseDao

    companion object {
        const val DATABASE_NAME = "omkar_dairy.db"

        /**
         * Phase 1 (v1) -> Phase 2 (v2) non-destructive migration.
         * Preserves all existing Owner, DairyProfile, AppSettings, and Activity records.
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `customers` (
                        `customerId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `customerCode` TEXT NOT NULL,
                        `customerName` TEXT NOT NULL,
                        `mobileNumber` TEXT NOT NULL,
                        `normalizedMobileNumber` TEXT NOT NULL,
                        `village` TEXT NOT NULL,
                        `fullAddress` TEXT,
                        `milkType` TEXT NOT NULL,
                        `accountStartDate` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `remarks` TEXT,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_customers_customerCode` ON `customers` (`customerCode`)"
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_customers_normalizedMobileNumber` ON `customers` (`normalizedMobileNumber`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_customers_status` ON `customers` (`status`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_customers_milkType` ON `customers` (`milkType`)"
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `customer_sequences` (
                        `seqId` INTEGER NOT NULL,
                        `lastNumber` INTEGER NOT NULL,
                        PRIMARY KEY(`seqId`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "ALTER TABLE `application_activities` ADD COLUMN `customerId` INTEGER DEFAULT NULL"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_application_activities_customerId` ON `application_activities` (`customerId`)"
                )
            }
        }

        /**
         * Phase 2 (v2) -> Phase 3 (v3) non-destructive migration.
         * Preserves all existing Owner, DairyProfile, AppSettings, Customer, and Activity records.
         * Upgrades the unused Phase 1 milk_collections placeholder schema to Phase 3 schema.
         */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DROP TABLE IF EXISTS `milk_collections`")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `milk_collections` (
                        `collectionId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `customerId` INTEGER NOT NULL,
                        `customerCodeSnapshot` TEXT NOT NULL,
                        `customerNameSnapshot` TEXT NOT NULL,
                        `mobileNumberSnapshot` TEXT NOT NULL,
                        `collectionDate` TEXT NOT NULL,
                        `session` TEXT NOT NULL,
                        `milkType` TEXT NOT NULL,
                        `liters` REAL NOT NULL,
                        `fat` REAL NOT NULL,
                        `snf` REAL NOT NULL,
                        `ratePerLiter` TEXT,
                        `totalAmount` TEXT,
                        `rateStatus` TEXT NOT NULL,
                        `rateSourceId` TEXT,
                        `calculationVersion` TEXT,
                        `createdAt` INTEGER NOT NULL,
                        `modifiedAt` INTEGER NOT NULL,
                        FOREIGN KEY(`customerId`) REFERENCES `customers`(`customerId`) ON UPDATE NO ACTION ON DELETE RESTRICT
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_milk_collections_customerId_collectionDate_session_milkType` ON `milk_collections` (`customerId`, `collectionDate`, `session`, `milkType`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_milk_collections_collectionDate` ON `milk_collections` (`collectionDate`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_milk_collections_session` ON `milk_collections` (`session`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_milk_collections_milkType` ON `milk_collections` (`milkType`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_milk_collections_rateStatus` ON `milk_collections` (`rateStatus`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_milk_collections_customerId` ON `milk_collections` (`customerId`)"
                )

                db.execSQL(
                    "ALTER TABLE `app_settings` ADD COLUMN `allowFutureCollectionDate` INTEGER NOT NULL DEFAULT 0"
                )
                db.execSQL(
                    "ALTER TABLE `app_settings` ADD COLUMN `minFatLimit` REAL DEFAULT NULL"
                )
                db.execSQL(
                    "ALTER TABLE `app_settings` ADD COLUMN `maxFatLimit` REAL DEFAULT NULL"
                )
                db.execSQL(
                    "ALTER TABLE `app_settings` ADD COLUMN `minSnfLimit` REAL DEFAULT NULL"
                )
                db.execSQL(
                    "ALTER TABLE `app_settings` ADD COLUMN `maxSnfLimit` REAL DEFAULT NULL"
                )

                db.execSQL(
                    "ALTER TABLE `application_activities` ADD COLUMN `collectionId` INTEGER DEFAULT NULL"
                )
                db.execSQL(
                    "ALTER TABLE `application_activities` ADD COLUMN `previousValue` TEXT DEFAULT NULL"
                )
                db.execSQL(
                    "ALTER TABLE `application_activities` ADD COLUMN `newValue` TEXT DEFAULT NULL"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_application_activities_collectionId` ON `application_activities` (`collectionId`)"
                )
            }
        }

        /**
         * Phase 3 (v3) -> Phase 4 (v4) non-destructive migration.
         * Preserves all Phase 1, 2, and 3 data (including all MilkCollection records)
         * and adds RateChart, RateEntry, RateAudit tables plus milk_collections.pendingReason.
         */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `milk_collections` ADD COLUMN `pendingReason` TEXT DEFAULT NULL"
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `rate_charts` (
                        `rateChartId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `chartName` TEXT NOT NULL,
                        `milkType` TEXT NOT NULL,
                        `effectiveFrom` TEXT NOT NULL,
                        `effectiveTo` TEXT,
                        `chartVersion` INTEGER NOT NULL,
                        `status` TEXT NOT NULL,
                        `isLockedUsed` INTEGER NOT NULL DEFAULT 0,
                        `parentChartId` INTEGER,
                        `remarks` TEXT,
                        `createdBy` TEXT NOT NULL,
                        `updatedBy` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_rate_charts_milkType_status` ON `rate_charts` (`milkType`, `status`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_rate_charts_milkType_effectiveFrom` ON `rate_charts` (`milkType`, `effectiveFrom`)"
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_rate_charts_milkType_chartVersion` ON `rate_charts` (`milkType`, `chartVersion`)"
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `rate_entries` (
                        `rateEntryId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `rateChartId` INTEGER NOT NULL,
                        `milkType` TEXT NOT NULL,
                        `entryMode` TEXT NOT NULL,
                        `fatValue` TEXT,
                        `snfValue` TEXT,
                        `fatMin` TEXT,
                        `fatMax` TEXT,
                        `snfMin` TEXT,
                        `snfMax` TEXT,
                        `ratePerLiter` TEXT NOT NULL,
                        `effectiveFrom` TEXT NOT NULL,
                        `remarks` TEXT,
                        `status` TEXT NOT NULL,
                        `createdBy` TEXT NOT NULL,
                        `updatedBy` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        FOREIGN KEY(`rateChartId`) REFERENCES `rate_charts`(`rateChartId`) ON UPDATE NO ACTION ON DELETE RESTRICT
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_rate_entries_rateChartId` ON `rate_entries` (`rateChartId`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_rate_entries_milkType` ON `rate_entries` (`milkType`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_rate_entries_status` ON `rate_entries` (`status`)"
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `rate_audits` (
                        `auditId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `rateChartId` INTEGER,
                        `rateEntryId` INTEGER,
                        `collectionId` INTEGER,
                        `milkType` TEXT,
                        `action` TEXT NOT NULL,
                        `actorName` TEXT NOT NULL,
                        `oldValue` TEXT,
                        `newValue` TEXT,
                        `remarks` TEXT,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_rate_audits_rateChartId` ON `rate_audits` (`rateChartId`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_rate_audits_rateEntryId` ON `rate_audits` (`rateEntryId`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_rate_audits_collectionId` ON `rate_audits` (`collectionId`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_rate_audits_createdAt` ON `rate_audits` (`createdAt`)"
                )
            }
        }

        /**
         * Phase 4 (v4) -> Phase 5 (v5) non-destructive migration.
         * Preserves all Phase 1-4 data and adds customer_ledger_transactions,
         * customer_advances, advance_adjustments, and ledger_audits tables, plus
         * safely backfills previously confirmed milk collections into customer ledgers.
         */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `customer_ledger_transactions` (
                        `transactionId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `customerId` INTEGER NOT NULL,
                        `transactionDate` TEXT NOT NULL,
                        `transactionType` TEXT NOT NULL,
                        `creditAmount` TEXT NOT NULL,
                        `debitAmount` TEXT NOT NULL,
                        `description` TEXT NOT NULL,
                        `sourceType` TEXT,
                        `sourceId` INTEGER,
                        `referenceNumber` TEXT,
                        `paymentMode` TEXT,
                        `paymentType` TEXT,
                        `status` TEXT NOT NULL,
                        `reversedTransactionId` INTEGER,
                        `remarks` TEXT,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        FOREIGN KEY(`customerId`) REFERENCES `customers`(`customerId`) ON UPDATE NO ACTION ON DELETE RESTRICT
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_customer_ledger_transactions_customerId` ON `customer_ledger_transactions` (`customerId`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_customer_ledger_transactions_transactionDate` ON `customer_ledger_transactions` (`transactionDate`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_customer_ledger_transactions_transactionType` ON `customer_ledger_transactions` (`transactionType`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_customer_ledger_transactions_status` ON `customer_ledger_transactions` (`status`)"
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_customer_ledger_transactions_sourceType_sourceId` ON `customer_ledger_transactions` (`sourceType`, `sourceId`)"
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `customer_advances` (
                        `advanceId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `customerId` INTEGER NOT NULL,
                        `advanceDate` TEXT NOT NULL,
                        `originalAmount` TEXT NOT NULL,
                        `remainingAmount` TEXT NOT NULL,
                        `purpose` TEXT,
                        `paymentMode` TEXT NOT NULL,
                        `referenceNumber` TEXT,
                        `status` TEXT NOT NULL,
                        `remarks` TEXT,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        FOREIGN KEY(`customerId`) REFERENCES `customers`(`customerId`) ON UPDATE NO ACTION ON DELETE RESTRICT
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_customer_advances_customerId` ON `customer_advances` (`customerId`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_customer_advances_advanceDate` ON `customer_advances` (`advanceDate`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_customer_advances_status` ON `customer_advances` (`status`)"
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `advance_adjustments` (
                        `adjustmentId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `advanceId` INTEGER NOT NULL,
                        `customerId` INTEGER NOT NULL,
                        `adjustmentDate` TEXT NOT NULL,
                        `adjustmentAmount` TEXT NOT NULL,
                        `adjustmentKind` TEXT NOT NULL,
                        `targetTransactionId` INTEGER,
                        `remarks` TEXT,
                        `createdAt` INTEGER NOT NULL,
                        FOREIGN KEY(`advanceId`) REFERENCES `customer_advances`(`advanceId`) ON UPDATE NO ACTION ON DELETE RESTRICT,
                        FOREIGN KEY(`customerId`) REFERENCES `customers`(`customerId`) ON UPDATE NO ACTION ON DELETE RESTRICT
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_advance_adjustments_advanceId` ON `advance_adjustments` (`advanceId`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_advance_adjustments_customerId` ON `advance_adjustments` (`customerId`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_advance_adjustments_adjustmentDate` ON `advance_adjustments` (`adjustmentDate`)"
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `ledger_audits` (
                        `auditId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `customerId` INTEGER NOT NULL,
                        `transactionId` INTEGER,
                        `advanceId` INTEGER,
                        `action` TEXT NOT NULL,
                        `actorName` TEXT NOT NULL,
                        `oldValue` TEXT,
                        `newValue` TEXT,
                        `remarks` TEXT,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_ledger_audits_customerId` ON `ledger_audits` (`customerId`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_ledger_audits_transactionId` ON `ledger_audits` (`transactionId`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_ledger_audits_advanceId` ON `ledger_audits` (`advanceId`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_ledger_audits_createdAt` ON `ledger_audits` (`createdAt`)"
                )

                // Backfill existing confirmed CALCULATED milk collections safely without duplicates
                db.execSQL(
                    """
                    INSERT OR IGNORE INTO `customer_ledger_transactions` (
                        `customerId`, `transactionDate`, `transactionType`, `creditAmount`, `debitAmount`,
                        `description`, `sourceType`, `sourceId`, `referenceNumber`, `paymentMode`, `paymentType`,
                        `status`, `reversedTransactionId`, `remarks`, `createdAt`, `updatedAt`
                    )
                    SELECT
                        `customerId`,
                        `collectionDate`,
                        'MILK_EARNING',
                        `totalAmount`,
                        '0.00',
                        'Milk (' || `milkType` || ' ' || `session` || '): ' || printf('%.2f', `liters`) || 'L @ ₹' || COALESCE(`ratePerLiter`, '0.00'),
                        'MILK_COLLECTION',
                        `collectionId`,
                        `rateSourceId`,
                        NULL,
                        NULL,
                        'POSTED',
                        NULL,
                        `calculationVersion`,
                        `createdAt`,
                        `modifiedAt`
                    FROM `milk_collections`
                    WHERE `rateStatus` = 'CALCULATED' AND `totalAmount` IS NOT NULL
                    """.trimIndent()
                )
            }
        }

        /**
         * Phase 5 (v5) -> Phase 6 (v6) non-destructive migration.
         * Preserves all Phase 1-5 records and adds receipts and receipt_sequences tables.
         */
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `receipts` (
                        `receiptId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `receiptNumber` TEXT NOT NULL,
                        `receiptType` TEXT NOT NULL,
                        `customerId` INTEGER NOT NULL,
                        `sourceTransactionId` INTEGER,
                        `periodStartDate` TEXT,
                        `periodEndDate` TEXT,
                        `amountText` TEXT,
                        `rateStatusSnapshot` TEXT,
                        `generatedAt` INTEGER NOT NULL,
                        `fileName` TEXT NOT NULL,
                        `fileUri` TEXT,
                        `status` TEXT NOT NULL,
                        FOREIGN KEY(`customerId`) REFERENCES `customers`(`customerId`) ON UPDATE NO ACTION ON DELETE RESTRICT
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_receipts_receiptNumber` ON `receipts` (`receiptNumber`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_receipts_customerId` ON `receipts` (`customerId`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_receipts_receiptType` ON `receipts` (`receiptType`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_receipts_sourceTransactionId` ON `receipts` (`sourceTransactionId`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_receipts_generatedAt` ON `receipts` (`generatedAt`)"
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `receipt_sequences` (
                        `sequenceKey` TEXT NOT NULL,
                        `lastNumber` INTEGER NOT NULL,
                        PRIMARY KEY(`sequenceKey`)
                    )
                    """.trimIndent()
                )
            }
        }

        /**
         * Phase 6 (v6) -> Phase 7 (v7) non-destructive migration.
         * Preserves all Phase 1-6 records and adds report_audits table.
         */
        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `report_audits` (
                        `auditId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `reportType` TEXT NOT NULL,
                        `action` TEXT NOT NULL,
                        `actorName` TEXT NOT NULL,
                        `dateRangeSummary` TEXT NOT NULL,
                        `customerId` INTEGER,
                        `fileName` TEXT,
                        `details` TEXT,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_report_audits_reportType` ON `report_audits` (`reportType`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_report_audits_createdAt` ON `report_audits` (`createdAt`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_report_audits_customerId` ON `report_audits` (`customerId`)"
                )
            }
        }

        /**
         * Phase 7 (v7) -> Phase 8 (v8) non-destructive migration.
         * Preserves all Phase 1-7 records and adds backups table for backup/restore history.
         */
        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `backups` (
                        `backupId` TEXT NOT NULL,
                        `createdAtMillis` INTEGER NOT NULL,
                        `backupDate` TEXT NOT NULL,
                        `backupTime` TEXT NOT NULL,
                        `location` TEXT NOT NULL,
                        `backupType` TEXT NOT NULL,
                        `fileName` TEXT NOT NULL,
                        `localUriOrPath` TEXT,
                        `remoteFileId` TEXT,
                        `fileSizeBytes` INTEGER NOT NULL,
                        `formatVersion` INTEGER NOT NULL,
                        `schemaVersion` INTEGER NOT NULL,
                        `sha256Checksum` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `errorDetails` TEXT,
                        `recordCountSummary` TEXT NOT NULL,
                        `updatedAtMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`backupId`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_backups_createdAtMillis` ON `backups` (`createdAtMillis`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_backups_status` ON `backups` (`status`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_backups_location` ON `backups` (`location`)"
                )
            }
        }

        /**
         * Phase 8 (v8) -> Phase 9 (v9) non-destructive migration.
         * Preserves all Phase 1-8 records and adds Audit History, Recycle Bin, Sync Queue,
         * soft-delete columns, reversal links, and deterministic sync UUID seeding.
         */
        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // 1. Add sync tracking columns to dairy_profiles & app_settings
                db.execSQL("ALTER TABLE `dairy_profiles` ADD COLUMN `recordVersion` INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE `dairy_profiles` ADD COLUMN `syncStatus` TEXT NOT NULL DEFAULT 'PENDING'")
                db.execSQL("ALTER TABLE `dairy_profiles` ADD COLUMN `syncUuid` TEXT NOT NULL DEFAULT ''")
                db.execSQL("UPDATE `dairy_profiles` SET `syncUuid` = 'DAIRY_' || `dairyId` WHERE `syncUuid` = ''")

                db.execSQL("ALTER TABLE `app_settings` ADD COLUMN `recordVersion` INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE `app_settings` ADD COLUMN `syncStatus` TEXT NOT NULL DEFAULT 'PENDING'")
                db.execSQL("ALTER TABLE `app_settings` ADD COLUMN `syncUuid` TEXT NOT NULL DEFAULT ''")
                db.execSQL("UPDATE `app_settings` SET `syncUuid` = 'SETTINGS_' || `settingId` WHERE `syncUuid` = ''")

                // 2. Add soft delete + sync tracking to customers
                db.execSQL("ALTER TABLE `customers` ADD COLUMN `isDeleted` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `customers` ADD COLUMN `deletedAt` INTEGER DEFAULT NULL")
                db.execSQL("ALTER TABLE `customers` ADD COLUMN `deletedBy` TEXT DEFAULT NULL")
                db.execSQL("ALTER TABLE `customers` ADD COLUMN `deletionReason` TEXT DEFAULT NULL")
                db.execSQL("ALTER TABLE `customers` ADD COLUMN `recordVersion` INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE `customers` ADD COLUMN `syncStatus` TEXT NOT NULL DEFAULT 'PENDING'")
                db.execSQL("ALTER TABLE `customers` ADD COLUMN `syncUuid` TEXT NOT NULL DEFAULT ''")
                db.execSQL("UPDATE `customers` SET `syncUuid` = 'CUST_' || `customerId` WHERE `syncUuid` = ''")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_customers_isDeleted` ON `customers` (`isDeleted`)")

                // 3. Add soft delete + reversal + sync tracking to milk_collections
                // Replace unique slot index with non-unique index (active uniqueness enforced in DAO/Repo)
                db.execSQL("DROP INDEX IF EXISTS `index_milk_collections_customerId_collectionDate_session_milkType`")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_milk_collections_customerId_collectionDate_session_milkType` ON `milk_collections` (`customerId`, `collectionDate`, `session`, `milkType`)")
                db.execSQL("ALTER TABLE `milk_collections` ADD COLUMN `isDeleted` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `milk_collections` ADD COLUMN `deletedAt` INTEGER DEFAULT NULL")
                db.execSQL("ALTER TABLE `milk_collections` ADD COLUMN `deletedBy` TEXT DEFAULT NULL")
                db.execSQL("ALTER TABLE `milk_collections` ADD COLUMN `deletionReason` TEXT DEFAULT NULL")
                db.execSQL("ALTER TABLE `milk_collections` ADD COLUMN `isReversed` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `milk_collections` ADD COLUMN `reversedReason` TEXT DEFAULT NULL")
                db.execSQL("ALTER TABLE `milk_collections` ADD COLUMN `reversedAt` INTEGER DEFAULT NULL")
                db.execSQL("ALTER TABLE `milk_collections` ADD COLUMN `correctedFromId` INTEGER DEFAULT NULL")
                db.execSQL("ALTER TABLE `milk_collections` ADD COLUMN `recordVersion` INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE `milk_collections` ADD COLUMN `syncStatus` TEXT NOT NULL DEFAULT 'PENDING'")
                db.execSQL("ALTER TABLE `milk_collections` ADD COLUMN `syncUuid` TEXT NOT NULL DEFAULT ''")
                db.execSQL("UPDATE `milk_collections` SET `syncUuid` = 'COL_' || `collectionId` WHERE `syncUuid` = ''")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_milk_collections_isDeleted` ON `milk_collections` (`isDeleted`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_milk_collections_isReversed` ON `milk_collections` (`isReversed`)")

                // 4. Add soft delete + sync tracking to rate_charts and sync tracking to rate_entries
                db.execSQL("ALTER TABLE `rate_charts` ADD COLUMN `isDeleted` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `rate_charts` ADD COLUMN `deletedAt` INTEGER DEFAULT NULL")
                db.execSQL("ALTER TABLE `rate_charts` ADD COLUMN `deletedBy` TEXT DEFAULT NULL")
                db.execSQL("ALTER TABLE `rate_charts` ADD COLUMN `deletionReason` TEXT DEFAULT NULL")
                db.execSQL("ALTER TABLE `rate_charts` ADD COLUMN `recordVersion` INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE `rate_charts` ADD COLUMN `syncStatus` TEXT NOT NULL DEFAULT 'PENDING'")
                db.execSQL("ALTER TABLE `rate_charts` ADD COLUMN `syncUuid` TEXT NOT NULL DEFAULT ''")
                db.execSQL("UPDATE `rate_charts` SET `syncUuid` = 'RCHART_' || `rateChartId` WHERE `syncUuid` = ''")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_rate_charts_isDeleted` ON `rate_charts` (`isDeleted`)")

                db.execSQL("ALTER TABLE `rate_entries` ADD COLUMN `recordVersion` INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE `rate_entries` ADD COLUMN `syncStatus` TEXT NOT NULL DEFAULT 'PENDING'")
                db.execSQL("ALTER TABLE `rate_entries` ADD COLUMN `syncUuid` TEXT NOT NULL DEFAULT ''")
                db.execSQL("UPDATE `rate_entries` SET `syncUuid` = 'RENTRY_' || `rateEntryId` WHERE `syncUuid` = ''")

                // 5. Add sync tracking to financial ledger, advances, adjustments, receipts
                db.execSQL("ALTER TABLE `customer_ledger_transactions` ADD COLUMN `recordVersion` INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE `customer_ledger_transactions` ADD COLUMN `syncStatus` TEXT NOT NULL DEFAULT 'PENDING'")
                db.execSQL("ALTER TABLE `customer_ledger_transactions` ADD COLUMN `syncUuid` TEXT NOT NULL DEFAULT ''")
                db.execSQL("UPDATE `customer_ledger_transactions` SET `syncUuid` = 'TX_' || `transactionId` WHERE `syncUuid` = ''")

                db.execSQL("ALTER TABLE `customer_advances` ADD COLUMN `recordVersion` INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE `customer_advances` ADD COLUMN `syncStatus` TEXT NOT NULL DEFAULT 'PENDING'")
                db.execSQL("ALTER TABLE `customer_advances` ADD COLUMN `syncUuid` TEXT NOT NULL DEFAULT ''")
                db.execSQL("UPDATE `customer_advances` SET `syncUuid` = 'ADV_' || `advanceId` WHERE `syncUuid` = ''")

                db.execSQL("ALTER TABLE `advance_adjustments` ADD COLUMN `recordVersion` INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE `advance_adjustments` ADD COLUMN `syncStatus` TEXT NOT NULL DEFAULT 'PENDING'")
                db.execSQL("ALTER TABLE `advance_adjustments` ADD COLUMN `syncUuid` TEXT NOT NULL DEFAULT ''")
                db.execSQL("UPDATE `advance_adjustments` SET `syncUuid` = 'ADJ_' || `adjustmentId` WHERE `syncUuid` = ''")

                db.execSQL("ALTER TABLE `receipts` ADD COLUMN `recordVersion` INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE `receipts` ADD COLUMN `syncStatus` TEXT NOT NULL DEFAULT 'PENDING'")
                db.execSQL("ALTER TABLE `receipts` ADD COLUMN `syncUuid` TEXT NOT NULL DEFAULT ''")
                db.execSQL("UPDATE `receipts` SET `syncUuid` = 'RCPT_' || `receiptId` WHERE `syncUuid` = ''")

                // 6. Create Phase 9 tables
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `audit_history` (
                        `auditId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `auditUuid` TEXT NOT NULL,
                        `moduleName` TEXT NOT NULL,
                        `recordId` TEXT NOT NULL,
                        `recordTitle` TEXT,
                        `actionType` TEXT NOT NULL,
                        `actionDate` TEXT NOT NULL,
                        `actionTime` TEXT NOT NULL,
                        `performedBy` TEXT NOT NULL,
                        `previousValue` TEXT,
                        `newValue` TEXT,
                        `diffSummary` TEXT,
                        `reasonOrRemark` TEXT,
                        `customerId` INTEGER,
                        `customerCodeSnapshot` TEXT,
                        `syncStatus` TEXT NOT NULL DEFAULT 'PENDING',
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_audit_history_auditUuid` ON `audit_history` (`auditUuid`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_audit_history_moduleName` ON `audit_history` (`moduleName`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_audit_history_actionType` ON `audit_history` (`actionType`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_audit_history_actionDate` ON `audit_history` (`actionDate`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_audit_history_recordId` ON `audit_history` (`recordId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_audit_history_customerId` ON `audit_history` (`customerId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_audit_history_createdAt` ON `audit_history` (`createdAt`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `recycle_bin` (
                        `recycleId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `recycleUuid` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `entityTable` TEXT NOT NULL,
                        `originalRecordId` INTEGER NOT NULL,
                        `recordCodeOrKey` TEXT NOT NULL,
                        `displayTitle` TEXT NOT NULL,
                        `displaySubtitle` TEXT NOT NULL,
                        `snapshotJson` TEXT NOT NULL,
                        `deletedAt` INTEGER NOT NULL,
                        `deletedDate` TEXT NOT NULL,
                        `deletedTime` TEXT NOT NULL,
                        `deletedBy` TEXT NOT NULL,
                        `deletionReason` TEXT,
                        `status` TEXT NOT NULL,
                        `restoredAt` INTEGER,
                        `restoredBy` TEXT,
                        `permanentlyDeletedAt` INTEGER,
                        `syncStatus` TEXT NOT NULL DEFAULT 'PENDING'
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_recycle_bin_recycleUuid` ON `recycle_bin` (`recycleUuid`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_recycle_bin_category` ON `recycle_bin` (`category`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_recycle_bin_entityTable_originalRecordId` ON `recycle_bin` (`entityTable`, `originalRecordId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_recycle_bin_status` ON `recycle_bin` (`status`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_recycle_bin_deletedAt` ON `recycle_bin` (`deletedAt`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `sync_queue` (
                        `queueId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `operationId` TEXT NOT NULL,
                        `entityType` TEXT NOT NULL,
                        `localRecordId` TEXT NOT NULL,
                        `syncUuid` TEXT NOT NULL,
                        `operationType` TEXT NOT NULL,
                        `payloadJson` TEXT NOT NULL,
                        `recordVersion` INTEGER NOT NULL,
                        `clientUpdatedAt` INTEGER NOT NULL,
                        `isFinancialProtected` INTEGER NOT NULL DEFAULT 0,
                        `status` TEXT NOT NULL,
                        `retryCount` INTEGER NOT NULL DEFAULT 0,
                        `lastError` TEXT,
                        `conflictLocalJson` TEXT,
                        `conflictRemoteJson` TEXT,
                        `conflictRemoteVersion` INTEGER,
                        `conflictRemoteUpdatedAt` INTEGER,
                        `conflictDetectedAt` INTEGER,
                        `resolutionStrategy` TEXT,
                        `resolvedAt` INTEGER,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_sync_queue_operationId` ON `sync_queue` (`operationId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_sync_queue_entityType_localRecordId` ON `sync_queue` (`entityType`, `localRecordId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_sync_queue_syncUuid` ON `sync_queue` (`syncUuid`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_sync_queue_status` ON `sync_queue` (`status`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_sync_queue_updatedAt` ON `sync_queue` (`updatedAt`)")

                // 7. Non-destructively backfill existing Phase 1-8 audit trails into audit_history
                db.execSQL(
                    """
                    INSERT OR IGNORE INTO `audit_history` (
                        `auditUuid`, `moduleName`, `recordId`, `recordTitle`, `actionType`,
                        `actionDate`, `actionTime`, `performedBy`, `previousValue`, `newValue`,
                        `diffSummary`, `reasonOrRemark`, `customerId`, `customerCodeSnapshot`,
                        `syncStatus`, `createdAt`
                    )
                    SELECT
                        'LEGACY_ACT_' || a.`activityId`,
                        CASE
                            WHEN a.`action` LIKE 'CUSTOMER%' THEN 'CUSTOMER'
                            WHEN a.`action` LIKE 'COLLECTION%' THEN 'MILK_COLLECTION'
                            WHEN a.`action` LIKE 'RATE%' THEN 'RATE_CHART'
                            WHEN a.`action` LIKE 'PAYMENT%' THEN 'PAYMENT'
                            WHEN a.`action` LIKE 'ADVANCE%' THEN 'ADVANCE'
                            WHEN a.`action` LIKE 'RECEIPT%' THEN 'RECEIPT'
                            WHEN a.`action` LIKE '%BACKUP%' OR a.`action` LIKE '%RESTORE%' THEN 'BACKUP'
                            ELSE 'SETTINGS'
                        END,
                        COALESCE(CAST(a.`collectionId` AS TEXT), CAST(a.`customerId` AS TEXT), CAST(a.`activityId` AS TEXT)),
                        a.`description`,
                        a.`action`,
                        strftime('%Y-%m-%d', a.`createdAt` / 1000, 'unixepoch', 'localtime'),
                        strftime('%H:%M:%S', a.`createdAt` / 1000, 'unixepoch', 'localtime'),
                        COALESCE((SELECT o.`ownerName` FROM `owners` o ORDER BY o.`ownerId` ASC LIMIT 1), 'Dairy Owner'),
                        a.`previousValue`,
                        a.`newValue`,
                        a.`description`,
                        NULL,
                        a.`customerId`,
                        NULL,
                        'PENDING',
                        a.`createdAt`
                    FROM `application_activities` a
                    WHERE a.`action` NOT IN ('OWNER_LOGIN', 'OWNER_LOGOUT', 'AUTO_LOCK', 'PASSWORD_CHANGED', 'PASSWORD_RESET', 'RECOVERY_KEY_ROTATED')
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `animal_feed_sales` (
                        `feedSaleId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `customerId` INTEGER NOT NULL,
                        `customerCodeSnapshot` TEXT NOT NULL,
                        `customerNameSnapshot` TEXT NOT NULL,
                        `saleDate` TEXT NOT NULL,
                        `feedItemName` TEXT NOT NULL,
                        `quantity` REAL NOT NULL,
                        `unitLabel` TEXT NOT NULL,
                        `ratePerUnit` TEXT NOT NULL,
                        `totalAmount` TEXT NOT NULL,
                        `settlementMode` TEXT NOT NULL,
                        `linkedDuesTxId` INTEGER,
                        `linkedAdjustmentTxId` INTEGER,
                        `remarks` TEXT,
                        `isDeleted` INTEGER NOT NULL DEFAULT 0,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        FOREIGN KEY(`customerId`) REFERENCES `customers`(`customerId`) ON UPDATE NO ACTION ON DELETE RESTRICT
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_animal_feed_sales_customerId` ON `animal_feed_sales` (`customerId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_animal_feed_sales_saleDate` ON `animal_feed_sales` (`saleDate`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_animal_feed_sales_isDeleted` ON `animal_feed_sales` (`isDeleted`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `milk_sales` (
                        `saleId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `saleDate` TEXT NOT NULL,
                        `session` TEXT NOT NULL,
                        `milkType` TEXT NOT NULL,
                        `buyerType` TEXT NOT NULL,
                        `buyerName` TEXT NOT NULL,
                        `buyerMobile` TEXT,
                        `liters` REAL NOT NULL,
                        `ratePerLiter` TEXT NOT NULL,
                        `totalAmount` TEXT NOT NULL,
                        `paymentMode` TEXT NOT NULL,
                        `isPaid` INTEGER NOT NULL DEFAULT 1,
                        `remarks` TEXT,
                        `isDeleted` INTEGER NOT NULL DEFAULT 0,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_milk_sales_saleDate` ON `milk_sales` (`saleDate`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_milk_sales_isPaid` ON `milk_sales` (`isPaid`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_milk_sales_isDeleted` ON `milk_sales` (`isDeleted`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `dairy_expenses` (
                        `expenseId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `expenseDate` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `amount` TEXT NOT NULL,
                        `paymentMode` TEXT NOT NULL,
                        `paidTo` TEXT,
                        `remarks` TEXT,
                        `isDeleted` INTEGER NOT NULL DEFAULT 0,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_dairy_expenses_expenseDate` ON `dairy_expenses` (`expenseDate`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_dairy_expenses_category` ON `dairy_expenses` (`category`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_dairy_expenses_isDeleted` ON `dairy_expenses` (`isDeleted`)")
            }
        }

        val MIGRATIONS: Array<Migration> = arrayOf(
            MIGRATION_1_2,
            MIGRATION_2_3,
            MIGRATION_3_4,
            MIGRATION_4_5,
            MIGRATION_5_6,
            MIGRATION_6_7,
            MIGRATION_7_8,
            MIGRATION_8_9,
            MIGRATION_9_10
        )

        @Volatile
        private var INSTANCE: OmkarDairyDatabase? = null

        fun getInstance(context: Context): OmkarDairyDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    OmkarDairyDatabase::class.java,
                    DATABASE_NAME
                )
                    .addMigrations(*MIGRATIONS)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}

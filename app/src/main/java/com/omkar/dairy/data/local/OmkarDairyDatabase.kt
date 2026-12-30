package com.omkar.dairy.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.omkar.dairy.data.dao.AdminAccountDao
import com.omkar.dairy.data.dao.AdminAuditLogDao
import com.omkar.dairy.data.dao.AdvanceAdjustmentDao
import com.omkar.dairy.data.dao.AnimalFeedDao
import com.omkar.dairy.data.dao.AnimalFeedSaleDao
import com.omkar.dairy.data.dao.AppSettingsDao
import com.omkar.dairy.data.dao.ApplicationActivityDao
import com.omkar.dairy.data.dao.AuditHistoryDao
import com.omkar.dairy.data.dao.BackupDao
import com.omkar.dairy.data.dao.CustomerAdvanceDao
import com.omkar.dairy.data.dao.CustomerAuditLogDao
import com.omkar.dairy.data.dao.CustomerAuthMappingDao
import com.omkar.dairy.data.dao.CustomerDao
import com.omkar.dairy.data.dao.CustomerLedgerDao
import com.omkar.dairy.data.dao.CustomerOtpChallengeDao
import com.omkar.dairy.data.dao.DairyExpenseDao
import com.omkar.dairy.data.dao.DairyFinanceDao
import com.omkar.dairy.data.dao.DairyProfileDao
import com.omkar.dairy.data.dao.DashboardStatsDao
import com.omkar.dairy.data.dao.GlobalMobileRegistryDao
import com.omkar.dairy.data.dao.LedgerAuditDao
import com.omkar.dairy.data.dao.MilkCollectionDao
import com.omkar.dairy.data.dao.MilkSaleDao
import com.omkar.dairy.data.dao.OwnerAuthMappingDao
import com.omkar.dairy.data.dao.OwnerDao
import com.omkar.dairy.data.dao.OwnerOtpChallengeDao
import com.omkar.dairy.data.dao.OwnerSequenceDao
import com.omkar.dairy.data.dao.OwnerSubscriptionDao
import com.omkar.dairy.data.dao.Phase15SecurityDao
import com.omkar.dairy.data.dao.RateAuditDao
import com.omkar.dairy.data.dao.RateChartDao
import com.omkar.dairy.data.dao.RateEntryDao
import com.omkar.dairy.data.dao.ReceiptDao
import com.omkar.dairy.data.dao.ReceiptSequenceDao
import com.omkar.dairy.data.dao.RecycleBinDao
import com.omkar.dairy.data.dao.ReportAuditDao
import com.omkar.dairy.data.dao.ReportDao
import com.omkar.dairy.data.dao.SalarySlipDao
import com.omkar.dairy.data.dao.SyncQueueDao
import com.omkar.dairy.data.dao.TenDayBillDao
import com.omkar.dairy.data.dao.TenantSyncDao
import com.omkar.dairy.data.entity.AdminAccountEntity
import com.omkar.dairy.data.entity.AdminAuditLogEntity
import com.omkar.dairy.data.entity.AdvanceAdjustmentEntity
import com.omkar.dairy.data.entity.AnimalFeedSaleEntity
import com.omkar.dairy.data.entity.AppSettingsEntity
import com.omkar.dairy.data.entity.ApplicationActivityEntity
import com.omkar.dairy.data.entity.AuditHistoryEntity
import com.omkar.dairy.data.entity.AuthSessionEntity
import com.omkar.dairy.data.entity.BackupRecordEntity
import com.omkar.dairy.data.entity.CustomerAdvanceEntity
import com.omkar.dairy.data.entity.CustomerAuditLogEntity
import com.omkar.dairy.data.entity.CustomerAuthMappingEntity
import com.omkar.dairy.data.entity.CustomerEntity
import com.omkar.dairy.data.entity.CustomerLedgerTransactionEntity
import com.omkar.dairy.data.entity.CustomerOtpChallengeEntity
import com.omkar.dairy.data.entity.CustomExpenseCategoryEntity
import com.omkar.dairy.data.entity.CustomerSequenceEntity
import com.omkar.dairy.data.entity.DairyExpenseEntity
import com.omkar.dairy.data.entity.DairyIncomeEntity
import com.omkar.dairy.data.entity.DairyProfileEntity
import com.omkar.dairy.data.entity.FinanceSequenceEntity
import com.omkar.dairy.data.entity.FeedCustomerPaymentEntity
import com.omkar.dairy.data.entity.FeedOrderEntity
import com.omkar.dairy.data.entity.FeedOrderItemEntity
import com.omkar.dairy.data.entity.FeedProductEntity
import com.omkar.dairy.data.entity.FeedPurchaseEntity
import com.omkar.dairy.data.entity.FeedPurchaseItemEntity
import com.omkar.dairy.data.entity.FeedSequenceEntity
import com.omkar.dairy.data.entity.FeedStockMovementEntity
import com.omkar.dairy.data.entity.GlobalMobileRegistryEntity
import com.omkar.dairy.data.entity.LedgerAuditEntity
import com.omkar.dairy.data.entity.MilkCollectionEntity
import com.omkar.dairy.data.entity.MilkProducerEntity
import com.omkar.dairy.data.entity.MilkSaleEntity
import com.omkar.dairy.data.entity.OwnerAuthMappingEntity
import com.omkar.dairy.data.entity.OwnerEntity
import com.omkar.dairy.data.entity.OwnerOtpChallengeEntity
import com.omkar.dairy.data.entity.OwnerSequenceEntity
import com.omkar.dairy.data.entity.OwnerSubscriptionEntity
import com.omkar.dairy.data.entity.RateAuditEntity
import com.omkar.dairy.data.entity.RateChartEntity
import com.omkar.dairy.data.entity.RateEntryEntity
import com.omkar.dairy.data.entity.RateLimitBucketEntity
import com.omkar.dairy.data.entity.ReceiptEntity
import com.omkar.dairy.data.entity.ReceiptSequenceEntity
import com.omkar.dairy.data.entity.RecycleBinEntity
import com.omkar.dairy.data.entity.RegisteredDeviceEntity
import com.omkar.dairy.data.entity.ReportAuditEntity
import com.omkar.dairy.data.entity.RestoreHistoryEntity
import com.omkar.dairy.data.entity.SalarySlipEntity
import com.omkar.dairy.data.entity.SyncQueueEntity
import com.omkar.dairy.data.entity.TenDayBillEntity

@Database(
    entities = [
        AdminAccountEntity::class,
        OwnerEntity::class,
        OwnerSequenceEntity::class,
        OwnerSubscriptionEntity::class,
        OwnerAuthMappingEntity::class,
        OwnerOtpChallengeEntity::class,
        AdminAuditLogEntity::class,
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
        DairyExpenseEntity::class,
        GlobalMobileRegistryEntity::class,
        CustomerAuthMappingEntity::class,
        CustomerOtpChallengeEntity::class,
        CustomerAuditLogEntity::class,
        FeedProductEntity::class,
        FeedStockMovementEntity::class,
        FeedPurchaseEntity::class,
        FeedPurchaseItemEntity::class,
        FeedOrderEntity::class,
        FeedOrderItemEntity::class,
        FeedCustomerPaymentEntity::class,
        FeedSequenceEntity::class,
        CustomExpenseCategoryEntity::class,
        DairyIncomeEntity::class,
        FinanceSequenceEntity::class,
        AuthSessionEntity::class,
        RegisteredDeviceEntity::class,
        RateLimitBucketEntity::class,
        RestoreHistoryEntity::class,
        SalarySlipEntity::class,
        TenDayBillEntity::class
    ],
    version = 18,
    exportSchema = false
)
abstract class OmkarDairyDatabase : RoomDatabase() {
    abstract fun adminAccountDao(): AdminAccountDao
    abstract fun ownerSequenceDao(): OwnerSequenceDao
    abstract fun ownerSubscriptionDao(): OwnerSubscriptionDao
    abstract fun ownerAuthMappingDao(): OwnerAuthMappingDao
    abstract fun ownerOtpChallengeDao(): OwnerOtpChallengeDao
    abstract fun adminAuditLogDao(): AdminAuditLogDao
    abstract fun ownerDao(): OwnerDao
    abstract fun dairyProfileDao(): DairyProfileDao
    abstract fun appSettingsDao(): AppSettingsDao
    abstract fun applicationActivityDao(): ApplicationActivityDao
    abstract fun dashboardStatsDao(): DashboardStatsDao
    abstract fun customerDao(): CustomerDao
    abstract fun globalMobileRegistryDao(): GlobalMobileRegistryDao
    abstract fun customerAuthMappingDao(): CustomerAuthMappingDao
    abstract fun customerOtpChallengeDao(): CustomerOtpChallengeDao
    abstract fun customerAuditLogDao(): CustomerAuditLogDao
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
    abstract fun animalFeedDao(): AnimalFeedDao
    abstract fun milkSaleDao(): MilkSaleDao
    abstract fun dairyExpenseDao(): DairyExpenseDao
    abstract fun dairyFinanceDao(): DairyFinanceDao
    abstract fun phase15SecurityDao(): Phase15SecurityDao
    abstract fun salarySlipDao(): SalarySlipDao
    abstract fun tenDayBillDao(): TenDayBillDao
    abstract fun tenantSyncDao(): TenantSyncDao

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

        val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // 1. Global Admin singleton table
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `admin_accounts` (
                        `adminId` INTEGER NOT NULL,
                        `singletonGuard` INTEGER NOT NULL DEFAULT 1,
                        `adminCode` TEXT NOT NULL,
                        `adminName` TEXT NOT NULL,
                        `mobileNumber` TEXT NOT NULL,
                        `email` TEXT,
                        `passwordHash` TEXT NOT NULL,
                        `failedAttempts` INTEGER NOT NULL DEFAULT 0,
                        `lockedUntilMillis` INTEGER,
                        `lastLoginAt` INTEGER,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`adminId`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_admin_accounts_singletonGuard` ON `admin_accounts` (`singletonGuard`)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_admin_accounts_adminCode` ON `admin_accounts` (`adminCode`)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_admin_accounts_mobileNumber` ON `admin_accounts` (`mobileNumber`)")

                // 2. Extend owners table non-destructively
                db.execSQL("ALTER TABLE `owners` ADD COLUMN `ownerCode` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `owners` ADD COLUMN `tenantDairyId` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `owners` ADD COLUMN `alternateMobile` TEXT DEFAULT NULL")
                db.execSQL("ALTER TABLE `owners` ADD COLUMN `fullAddress` TEXT DEFAULT NULL")
                db.execSQL("ALTER TABLE `owners` ADD COLUMN `village` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `owners` ADD COLUMN `taluka` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `owners` ADD COLUMN `district` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `owners` ADD COLUMN `state` TEXT NOT NULL DEFAULT 'Maharashtra'")
                db.execSQL("ALTER TABLE `owners` ADD COLUMN `registrationDate` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `owners` ADD COLUMN `accountStatus` TEXT NOT NULL DEFAULT 'ACTIVE'")
                db.execSQL("ALTER TABLE `owners` ADD COLUMN `createdByAdminId` INTEGER DEFAULT NULL")
                db.execSQL("ALTER TABLE `owners` ADD COLUMN `failedLoginAttempts` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `owners` ADD COLUMN `lockedUntilMillis` INTEGER DEFAULT NULL")
                db.execSQL("ALTER TABLE `owners` ADD COLUMN `lastLoginAt` INTEGER DEFAULT NULL")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_owners_ownerCode` ON `owners` (`ownerCode`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_owners_accountStatus` ON `owners` (`accountStatus`)")

                // 3. Upgrade dairy_profiles to autoincrement PK + tenantDairyCode & contactNumber
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `dairy_profiles_new` (
                        `dairyId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `ownerId` INTEGER NOT NULL,
                        `dairyName` TEXT NOT NULL,
                        `dairyCode` TEXT,
                        `ownerName` TEXT NOT NULL,
                        `mobileNumber` TEXT NOT NULL,
                        `address` TEXT NOT NULL,
                        `village` TEXT NOT NULL,
                        `taluka` TEXT NOT NULL,
                        `district` TEXT NOT NULL,
                        `state` TEXT NOT NULL,
                        `logoPath` TEXT,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        `recordVersion` INTEGER NOT NULL DEFAULT 1,
                        `syncStatus` TEXT NOT NULL DEFAULT 'PENDING',
                        `syncUuid` TEXT NOT NULL DEFAULT '',
                        `tenantDairyCode` TEXT NOT NULL DEFAULT '',
                        `contactNumber` TEXT NOT NULL DEFAULT '',
                        FOREIGN KEY(`ownerId`) REFERENCES `owners`(`ownerId`) ON UPDATE NO ACTION ON DELETE RESTRICT
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT INTO `dairy_profiles_new` (
                        `dairyId`, `ownerId`, `dairyName`, `dairyCode`, `ownerName`, `mobileNumber`,
                        `address`, `village`, `taluka`, `district`, `state`, `logoPath`,
                        `createdAt`, `updatedAt`, `recordVersion`, `syncStatus`, `syncUuid`,
                        `tenantDairyCode`, `contactNumber`
                    )
                    SELECT
                        `dairyId`, `ownerId`, `dairyName`, `dairyCode`, `ownerName`, `mobileNumber`,
                        `address`, `village`, `taluka`, `district`, `state`, `logoPath`,
                        `createdAt`, `updatedAt`, `recordVersion`, `syncStatus`, `syncUuid`,
                        'DRY-' || printf('%05d', `dairyId`),
                        `mobileNumber`
                    FROM `dairy_profiles`
                    """.trimIndent()
                )
                db.execSQL("DROP TABLE `dairy_profiles`")
                db.execSQL("ALTER TABLE `dairy_profiles_new` RENAME TO `dairy_profiles`")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_dairy_profiles_ownerId` ON `dairy_profiles` (`ownerId`)")

                // 4. Link customers to ownerId & dairyId non-destructively
                db.execSQL("ALTER TABLE `customers` ADD COLUMN `ownerId` INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE `customers` ADD COLUMN `dairyId` INTEGER NOT NULL DEFAULT 1")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_customers_ownerId` ON `customers` (`ownerId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_customers_dairyId` ON `customers` (`dairyId`)")

                // 5. Create Phase 11 supporting tables
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `owner_sequences` (
                        `seqId` INTEGER NOT NULL,
                        `lastNumber` INTEGER NOT NULL,
                        PRIMARY KEY(`seqId`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `owner_subscriptions` (
                        `subscriptionId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `ownerId` INTEGER NOT NULL,
                        `planType` TEXT NOT NULL,
                        `validFrom` TEXT NOT NULL,
                        `validTill` TEXT,
                        `paymentStatus` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        FOREIGN KEY(`ownerId`) REFERENCES `owners`(`ownerId`) ON UPDATE NO ACTION ON DELETE RESTRICT
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_owner_subscriptions_ownerId` ON `owner_subscriptions` (`ownerId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_owner_subscriptions_paymentStatus` ON `owner_subscriptions` (`paymentStatus`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `owner_auth_mappings` (
                        `mappingId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `ownerId` INTEGER NOT NULL,
                        `ownerCode` TEXT NOT NULL,
                        `dairyId` INTEGER NOT NULL,
                        `tenantDairyId` TEXT NOT NULL,
                        `mobileNumber` TEXT NOT NULL,
                        `accountStatus` TEXT NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        FOREIGN KEY(`ownerId`) REFERENCES `owners`(`ownerId`) ON UPDATE NO ACTION ON DELETE RESTRICT
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_owner_auth_mappings_ownerId` ON `owner_auth_mappings` (`ownerId`)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_owner_auth_mappings_mobileNumber` ON `owner_auth_mappings` (`mobileNumber`)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_owner_auth_mappings_ownerCode` ON `owner_auth_mappings` (`ownerCode`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_owner_auth_mappings_tenantDairyId` ON `owner_auth_mappings` (`tenantDairyId`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `owner_otp_challenges` (
                        `challengeId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `ownerId` INTEGER NOT NULL,
                        `mobileNumber` TEXT NOT NULL,
                        `otpHash` TEXT NOT NULL,
                        `createdAtMillis` INTEGER NOT NULL,
                        `expiresAtMillis` INTEGER NOT NULL,
                        `attemptsRemaining` INTEGER NOT NULL DEFAULT 5,
                        `resendCount` INTEGER NOT NULL DEFAULT 1,
                        `isVerified` INTEGER NOT NULL DEFAULT 0,
                        `isConsumed` INTEGER NOT NULL DEFAULT 0,
                        FOREIGN KEY(`ownerId`) REFERENCES `owners`(`ownerId`) ON UPDATE NO ACTION ON DELETE RESTRICT
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_owner_otp_challenges_ownerId` ON `owner_otp_challenges` (`ownerId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_owner_otp_challenges_mobileNumber` ON `owner_otp_challenges` (`mobileNumber`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `admin_audit_logs` (
                        `auditId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `adminId` INTEGER NOT NULL,
                        `actorCode` TEXT NOT NULL,
                        `action` TEXT NOT NULL,
                        `targetOwnerId` INTEGER,
                        `targetOwnerCode` TEXT,
                        `details` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_admin_audit_logs_adminId` ON `admin_audit_logs` (`adminId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_admin_audit_logs_targetOwnerId` ON `admin_audit_logs` (`targetOwnerId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_admin_audit_logs_createdAt` ON `admin_audit_logs` (`createdAt`)")

                // 6. Backfill pre-existing Owners, Customers, Sequences & Auth Mappings cleanly
                db.execSQL(
                    """
                    UPDATE `owners`
                    SET
                        `ownerCode` = CASE WHEN `ownerCode` = '' THEN 'OWN-' || printf('%05d', `ownerId`) ELSE `ownerCode` END,
                        `tenantDairyId` = CASE WHEN `tenantDairyId` = '' THEN 'DRY-' || printf('%05d', COALESCE((SELECT dp.`dairyId` FROM `dairy_profiles` dp WHERE dp.`ownerId` = `owners`.`ownerId` LIMIT 1), `ownerId`)) ELSE `tenantDairyId` END,
                        `registrationDate` = CASE WHEN `registrationDate` = '' THEN strftime('%Y-%m-%d', `createdAt` / 1000, 'unixepoch', 'localtime') ELSE `registrationDate` END,
                        `village` = CASE WHEN `village` = '' THEN COALESCE((SELECT dp.`village` FROM `dairy_profiles` dp WHERE dp.`ownerId` = `owners`.`ownerId` LIMIT 1), '') ELSE `village` END,
                        `taluka` = CASE WHEN `taluka` = '' THEN COALESCE((SELECT dp.`taluka` FROM `dairy_profiles` dp WHERE dp.`ownerId` = `owners`.`ownerId` LIMIT 1), '') ELSE `taluka` END,
                        `district` = CASE WHEN `district` = '' THEN COALESCE((SELECT dp.`district` FROM `dairy_profiles` dp WHERE dp.`ownerId` = `owners`.`ownerId` LIMIT 1), '') ELSE `district` END,
                        `fullAddress` = COALESCE(`fullAddress`, (SELECT dp.`address` FROM `dairy_profiles` dp WHERE dp.`ownerId` = `owners`.`ownerId` LIMIT 1))
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT OR REPLACE INTO `owner_sequences` (`seqId`, `lastNumber`)
                    VALUES (1, COALESCE((SELECT MAX(`ownerId`) FROM `owners`), 0))
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT OR IGNORE INTO `owner_auth_mappings` (
                        `ownerId`, `ownerCode`, `dairyId`, `tenantDairyId`, `mobileNumber`, `accountStatus`, `updatedAt`
                    )
                    SELECT
                        o.`ownerId`,
                        o.`ownerCode`,
                        COALESCE((SELECT dp.`dairyId` FROM `dairy_profiles` dp WHERE dp.`ownerId` = o.`ownerId` LIMIT 1), o.`ownerId`),
                        o.`tenantDairyId`,
                        o.`mobileNumber`,
                        o.`accountStatus`,
                        o.`updatedAt`
                    FROM `owners` o
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    UPDATE `customers`
                    SET
                        `ownerId` = COALESCE((SELECT o.`ownerId` FROM `owners` o ORDER BY o.`ownerId` ASC LIMIT 1), 1),
                        `dairyId` = COALESCE((SELECT dp.`dairyId` FROM `dairy_profiles` dp ORDER BY dp.`dairyId` ASC LIMIT 1), 1)
                    """.trimIndent()
                )
            }
        }

        /**
         * Phase 11 (v11) -> Phase 12 (v12) non-destructive migration.
         * Adds global cross-role mobile registry, customer auth mappings, customer OTP challenges,
         * and customer auth audit logs while preserving 100% of existing Admin, Owner, Customer,
         * Collection, Ledger, Rate, and Receipt data.
         */
        val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // 1. Global mobile uniqueness registry across ADMIN, OWNER, CUSTOMER
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `global_mobile_registry` (
                        `normalizedMobile` TEXT NOT NULL,
                        `ownerRole` TEXT NOT NULL,
                        `actorId` INTEGER NOT NULL,
                        `ownerId` INTEGER,
                        `dairyId` INTEGER,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`normalizedMobile`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_global_mobile_registry_ownerRole_actorId` ON `global_mobile_registry` (`ownerRole`, `actorId`)")

                // 2. Customer Auth Mappings linked 1-to-1 with existing customers
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `customer_auth_mappings` (
                        `mappingId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `customerId` INTEGER NOT NULL,
                        `ownerId` INTEGER NOT NULL,
                        `dairyId` INTEGER NOT NULL,
                        `customerCode` TEXT NOT NULL,
                        `dairyNameSnapshot` TEXT NOT NULL,
                        `normalizedMobileNumber` TEXT NOT NULL,
                        `passwordHash` TEXT NOT NULL,
                        `accountStatus` TEXT NOT NULL,
                        `loginEnabled` INTEGER NOT NULL DEFAULT 1,
                        `failedLoginAttempts` INTEGER NOT NULL DEFAULT 0,
                        `lockedUntilMillis` INTEGER,
                        `lastLoginAt` INTEGER,
                        `sessionVersion` INTEGER NOT NULL DEFAULT 1,
                        `authUid` TEXT,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        FOREIGN KEY(`customerId`) REFERENCES `customers`(`customerId`) ON UPDATE NO ACTION ON DELETE RESTRICT
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_customer_auth_mappings_customerId` ON `customer_auth_mappings` (`customerId`)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_customer_auth_mappings_normalizedMobileNumber` ON `customer_auth_mappings` (`normalizedMobileNumber`)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_customer_auth_mappings_customerCode` ON `customer_auth_mappings` (`customerCode`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_customer_auth_mappings_ownerId` ON `customer_auth_mappings` (`ownerId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_customer_auth_mappings_dairyId` ON `customer_auth_mappings` (`dairyId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_customer_auth_mappings_accountStatus` ON `customer_auth_mappings` (`accountStatus`)")

                // 3. Customer OTP Challenges
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `customer_otp_challenges` (
                        `challengeId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `customerId` INTEGER NOT NULL,
                        `mobileNumber` TEXT NOT NULL,
                        `otpHash` TEXT NOT NULL,
                        `createdAtMillis` INTEGER NOT NULL,
                        `expiresAtMillis` INTEGER NOT NULL,
                        `attemptsRemaining` INTEGER NOT NULL DEFAULT 5,
                        `resendCount` INTEGER NOT NULL DEFAULT 1,
                        `isVerified` INTEGER NOT NULL DEFAULT 0,
                        `isConsumed` INTEGER NOT NULL DEFAULT 0,
                        FOREIGN KEY(`customerId`) REFERENCES `customers`(`customerId`) ON UPDATE NO ACTION ON DELETE RESTRICT
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_customer_otp_challenges_customerId` ON `customer_otp_challenges` (`customerId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_customer_otp_challenges_mobileNumber` ON `customer_otp_challenges` (`mobileNumber`)")

                // 4. Customer Auth Audit Logs
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `customer_audit_logs` (
                        `auditId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `customerId` INTEGER NOT NULL,
                        `customerCode` TEXT NOT NULL,
                        `ownerId` INTEGER NOT NULL,
                        `dairyId` INTEGER NOT NULL,
                        `actorRole` TEXT NOT NULL,
                        `actorId` INTEGER NOT NULL,
                        `action` TEXT NOT NULL,
                        `details` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_customer_audit_logs_customerId` ON `customer_audit_logs` (`customerId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_customer_audit_logs_ownerId` ON `customer_audit_logs` (`ownerId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_customer_audit_logs_createdAt` ON `customer_audit_logs` (`createdAt`)")

                // 5. Safely backfill global_mobile_registry from existing Admin, Owners, and active Customers
                // Uses INSERT OR IGNORE so historical conflicts never delete or corrupt any existing account.
                db.execSQL(
                    """
                    INSERT OR IGNORE INTO `global_mobile_registry` (
                        `normalizedMobile`, `ownerRole`, `actorId`, `ownerId`, `dairyId`, `updatedAt`
                    )
                    SELECT `mobileNumber`, 'ADMIN', `adminId`, NULL, NULL, `updatedAt`
                    FROM `admin_accounts`
                    WHERE LENGTH(`mobileNumber`) = 10
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT OR IGNORE INTO `global_mobile_registry` (
                        `normalizedMobile`, `ownerRole`, `actorId`, `ownerId`, `dairyId`, `updatedAt`
                    )
                    SELECT
                        o.`mobileNumber`,
                        'OWNER',
                        o.`ownerId`,
                        o.`ownerId`,
                        (SELECT dp.`dairyId` FROM `dairy_profiles` dp WHERE dp.`ownerId` = o.`ownerId` LIMIT 1),
                        o.`updatedAt`
                    FROM `owners` o
                    WHERE LENGTH(o.`mobileNumber`) = 10
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT OR IGNORE INTO `global_mobile_registry` (
                        `normalizedMobile`, `ownerRole`, `actorId`, `ownerId`, `dairyId`, `updatedAt`
                    )
                    SELECT
                        c.`normalizedMobileNumber`,
                        'CUSTOMER',
                        c.`customerId`,
                        c.`ownerId`,
                        c.`dairyId`,
                        c.`updatedAt`
                    FROM `customers` c
                    WHERE c.`isDeleted` = 0 AND LENGTH(c.`normalizedMobileNumber`) = 10
                    """.trimIndent()
                )

                // Record non-destructive diagnostic note if any legacy customer mobile already belonged to Admin/Owner
                db.execSQL(
                    """
                    INSERT INTO `customer_audit_logs` (
                        `customerId`, `customerCode`, `ownerId`, `dairyId`, `actorRole`, `actorId`, `action`, `details`, `createdAt`
                    )
                    SELECT
                        c.`customerId`,
                        c.`customerCode`,
                        c.`ownerId`,
                        c.`dairyId`,
                        'SYSTEM',
                        0,
                        'MIGRATION_11_12_MOBILE_CONFLICT',
                        'Historical mobile collision detected during v12 migration; account preserved without enabling customer login until mobile is updated.',
                        c.`updatedAt`
                    FROM `customers` c
                    INNER JOIN `global_mobile_registry` g ON g.`normalizedMobile` = c.`normalizedMobileNumber`
                    WHERE c.`isDeleted` = 0
                      AND (g.`ownerRole` != 'CUSTOMER' OR g.`actorId` != c.`customerId`)
                    """.trimIndent()
                )
            }
        }

        /**
         * Phase 12 (v12) -> Phase 13 (v13) non-destructive migration.
         * Adds complete Animal Feed (पशुखाद्य) Inventory, Purchase, Customer Order,
         * Payment, Stock Movement, and Sequence tables while preserving all Phase 1-12 records.
         */
        val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `feed_products` (
                        `productId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `ownerId` INTEGER NOT NULL,
                        `dairyId` INTEGER NOT NULL,
                        `productCode` TEXT NOT NULL,
                        `productName` TEXT NOT NULL,
                        `normalizedName` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `unit` TEXT NOT NULL,
                        `purchasePrice` TEXT NOT NULL,
                        `sellingPrice` TEXT NOT NULL,
                        `stockQuantity` REAL NOT NULL,
                        `lowStockThreshold` REAL NOT NULL,
                        `isActive` INTEGER NOT NULL DEFAULT 1,
                        `supplierName` TEXT,
                        `remarks` TEXT,
                        `isDeleted` INTEGER NOT NULL DEFAULT 0,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_feed_products_ownerId_dairyId` ON `feed_products` (`ownerId`, `dairyId`)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_feed_products_ownerId_productCode` ON `feed_products` (`ownerId`, `productCode`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_feed_products_ownerId_normalizedName` ON `feed_products` (`ownerId`, `normalizedName`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_feed_products_isActive` ON `feed_products` (`isActive`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_feed_products_isDeleted` ON `feed_products` (`isDeleted`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `feed_stock_movements` (
                        `movementId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `ownerId` INTEGER NOT NULL,
                        `dairyId` INTEGER NOT NULL,
                        `productId` INTEGER NOT NULL,
                        `productNameSnapshot` TEXT NOT NULL,
                        `unitSnapshot` TEXT NOT NULL,
                        `movementType` TEXT NOT NULL,
                        `quantityDelta` REAL NOT NULL,
                        `stockAfter` REAL NOT NULL,
                        `unitCost` TEXT,
                        `referenceType` TEXT,
                        `referenceId` INTEGER,
                        `remarks` TEXT,
                        `actorName` TEXT NOT NULL,
                        `movementDate` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        FOREIGN KEY(`productId`) REFERENCES `feed_products`(`productId`) ON UPDATE NO ACTION ON DELETE RESTRICT
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_feed_stock_movements_ownerId_dairyId` ON `feed_stock_movements` (`ownerId`, `dairyId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_feed_stock_movements_productId` ON `feed_stock_movements` (`productId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_feed_stock_movements_movementDate` ON `feed_stock_movements` (`movementDate`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_feed_stock_movements_createdAt` ON `feed_stock_movements` (`createdAt`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `feed_purchases` (
                        `purchaseId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `ownerId` INTEGER NOT NULL,
                        `dairyId` INTEGER NOT NULL,
                        `purchaseNumber` TEXT NOT NULL,
                        `purchaseDate` TEXT NOT NULL,
                        `supplierName` TEXT NOT NULL,
                        `supplierMobile` TEXT,
                        `invoiceNumber` TEXT,
                        `totalAmount` TEXT NOT NULL,
                        `paidAmount` TEXT NOT NULL,
                        `pendingAmount` TEXT NOT NULL,
                        `paymentMode` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `remarks` TEXT,
                        `isDeleted` INTEGER NOT NULL DEFAULT 0,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_feed_purchases_ownerId_dairyId` ON `feed_purchases` (`ownerId`, `dairyId`)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_feed_purchases_ownerId_purchaseNumber` ON `feed_purchases` (`ownerId`, `purchaseNumber`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_feed_purchases_purchaseDate` ON `feed_purchases` (`purchaseDate`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_feed_purchases_status` ON `feed_purchases` (`status`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_feed_purchases_isDeleted` ON `feed_purchases` (`isDeleted`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `feed_purchase_items` (
                        `itemId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `purchaseId` INTEGER NOT NULL,
                        `productId` INTEGER NOT NULL,
                        `productNameSnapshot` TEXT NOT NULL,
                        `unitSnapshot` TEXT NOT NULL,
                        `quantity` REAL NOT NULL,
                        `unitCost` TEXT NOT NULL,
                        `lineTotal` TEXT NOT NULL,
                        FOREIGN KEY(`purchaseId`) REFERENCES `feed_purchases`(`purchaseId`) ON UPDATE NO ACTION ON DELETE RESTRICT,
                        FOREIGN KEY(`productId`) REFERENCES `feed_products`(`productId`) ON UPDATE NO ACTION ON DELETE RESTRICT
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_feed_purchase_items_purchaseId` ON `feed_purchase_items` (`purchaseId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_feed_purchase_items_productId` ON `feed_purchase_items` (`productId`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `feed_orders` (
                        `orderId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `ownerId` INTEGER NOT NULL,
                        `dairyId` INTEGER NOT NULL,
                        `orderNumber` TEXT NOT NULL,
                        `customerId` INTEGER NOT NULL,
                        `customerCodeSnapshot` TEXT NOT NULL,
                        `customerNameSnapshot` TEXT NOT NULL,
                        `customerMobileSnapshot` TEXT NOT NULL,
                        `saleDate` TEXT NOT NULL,
                        `totalAmount` TEXT NOT NULL,
                        `paidAtSaleAmount` TEXT NOT NULL,
                        `paidLaterAmount` TEXT NOT NULL,
                        `billDeductedAmount` TEXT NOT NULL,
                        `pendingDueAmount` TEXT NOT NULL,
                        `settlementMode` TEXT NOT NULL,
                        `linkedDuesTxId` INTEGER,
                        `linkedAdjustmentTxId` INTEGER,
                        `status` TEXT NOT NULL,
                        `remarks` TEXT,
                        `isDeleted` INTEGER NOT NULL DEFAULT 0,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        FOREIGN KEY(`customerId`) REFERENCES `customers`(`customerId`) ON UPDATE NO ACTION ON DELETE RESTRICT
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_feed_orders_ownerId_dairyId` ON `feed_orders` (`ownerId`, `dairyId`)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_feed_orders_ownerId_orderNumber` ON `feed_orders` (`ownerId`, `orderNumber`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_feed_orders_customerId` ON `feed_orders` (`customerId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_feed_orders_saleDate` ON `feed_orders` (`saleDate`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_feed_orders_status` ON `feed_orders` (`status`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_feed_orders_isDeleted` ON `feed_orders` (`isDeleted`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `feed_order_items` (
                        `itemId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `orderId` INTEGER NOT NULL,
                        `productId` INTEGER NOT NULL,
                        `productNameSnapshot` TEXT NOT NULL,
                        `unitSnapshot` TEXT NOT NULL,
                        `quantity` REAL NOT NULL,
                        `unitPrice` TEXT NOT NULL,
                        `lineTotal` TEXT NOT NULL,
                        FOREIGN KEY(`orderId`) REFERENCES `feed_orders`(`orderId`) ON UPDATE NO ACTION ON DELETE RESTRICT,
                        FOREIGN KEY(`productId`) REFERENCES `feed_products`(`productId`) ON UPDATE NO ACTION ON DELETE RESTRICT
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_feed_order_items_orderId` ON `feed_order_items` (`orderId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_feed_order_items_productId` ON `feed_order_items` (`productId`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `feed_customer_payments` (
                        `paymentId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `ownerId` INTEGER NOT NULL,
                        `dairyId` INTEGER NOT NULL,
                        `paymentNumber` TEXT NOT NULL,
                        `customerId` INTEGER NOT NULL,
                        `customerCodeSnapshot` TEXT NOT NULL,
                        `customerNameSnapshot` TEXT NOT NULL,
                        `paymentDate` TEXT NOT NULL,
                        `amount` TEXT NOT NULL,
                        `paymentMode` TEXT NOT NULL,
                        `referenceNumber` TEXT,
                        `targetOrderId` INTEGER,
                        `allocatedOrdersJson` TEXT,
                        `remarks` TEXT,
                        `status` TEXT NOT NULL,
                        `reversedAt` INTEGER,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        FOREIGN KEY(`customerId`) REFERENCES `customers`(`customerId`) ON UPDATE NO ACTION ON DELETE RESTRICT
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_feed_customer_payments_ownerId_dairyId` ON `feed_customer_payments` (`ownerId`, `dairyId`)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_feed_customer_payments_ownerId_paymentNumber` ON `feed_customer_payments` (`ownerId`, `paymentNumber`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_feed_customer_payments_customerId` ON `feed_customer_payments` (`customerId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_feed_customer_payments_paymentDate` ON `feed_customer_payments` (`paymentDate`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_feed_customer_payments_status` ON `feed_customer_payments` (`status`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `feed_sequences` (
                        `sequenceKey` TEXT NOT NULL,
                        `lastNumber` INTEGER NOT NULL,
                        PRIMARY KEY(`sequenceKey`)
                    )
                    """.trimIndent()
                )
            }
        }

        /**
         * Phase 13 (v13) -> Phase 14 (v14) non-destructive migration.
         * Extends `dairy_expenses` and `milk_sales` with tenant isolation and Phase 14 metadata,
         * and adds `dairy_custom_expense_categories`, `dairy_incomes`, and `finance_sequences`.
         */
        val MIGRATION_13_14 = object : Migration(13, 14) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // 1. Extend milk_sales with tenant isolation columns
                db.execSQL("ALTER TABLE `milk_sales` ADD COLUMN `ownerId` INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE `milk_sales` ADD COLUMN `dairyId` INTEGER NOT NULL DEFAULT 1")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_milk_sales_ownerId_dairyId` ON `milk_sales` (`ownerId`, `dairyId`)")
                db.execSQL(
                    """
                    UPDATE `milk_sales`
                    SET
                        `ownerId` = COALESCE((SELECT o.`ownerId` FROM `owners` o ORDER BY o.`ownerId` ASC LIMIT 1), 1),
                        `dairyId` = COALESCE((SELECT dp.`dairyId` FROM `dairy_profiles` dp ORDER BY dp.`dairyId` ASC LIMIT 1), 1)
                    """.trimIndent()
                )

                // 2. Extend dairy_expenses non-destructively with Phase 14 tracking fields
                db.execSQL("ALTER TABLE `dairy_expenses` ADD COLUMN `ownerId` INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE `dairy_expenses` ADD COLUMN `dairyId` INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE `dairy_expenses` ADD COLUMN `expenseNumber` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `dairy_expenses` ADD COLUMN `customCategoryId` INTEGER")
                db.execSQL("ALTER TABLE `dairy_expenses` ADD COLUMN `customCategoryName` TEXT")
                db.execSQL("ALTER TABLE `dairy_expenses` ADD COLUMN `paymentStatus` TEXT NOT NULL DEFAULT 'PAID'")
                db.execSQL("ALTER TABLE `dairy_expenses` ADD COLUMN `receiptAttachmentUri` TEXT")
                db.execSQL("ALTER TABLE `dairy_expenses` ADD COLUMN `createdBy` TEXT NOT NULL DEFAULT 'Dairy Owner'")
                db.execSQL("ALTER TABLE `dairy_expenses` ADD COLUMN `updatedBy` TEXT NOT NULL DEFAULT 'Dairy Owner'")
                db.execSQL("ALTER TABLE `dairy_expenses` ADD COLUMN `deletedAt` INTEGER")
                db.execSQL("ALTER TABLE `dairy_expenses` ADD COLUMN `deletedBy` TEXT")
                db.execSQL("ALTER TABLE `dairy_expenses` ADD COLUMN `deletionReason` TEXT")
                db.execSQL("ALTER TABLE `dairy_expenses` ADD COLUMN `duplicateGuardKey` TEXT")
                db.execSQL("ALTER TABLE `dairy_expenses` ADD COLUMN `recordVersion` INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE `dairy_expenses` ADD COLUMN `syncStatus` TEXT NOT NULL DEFAULT 'PENDING'")
                db.execSQL("ALTER TABLE `dairy_expenses` ADD COLUMN `syncUuid` TEXT NOT NULL DEFAULT ''")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_dairy_expenses_ownerId_dairyId` ON `dairy_expenses` (`ownerId`, `dairyId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_dairy_expenses_paymentStatus` ON `dairy_expenses` (`paymentStatus`)")
                db.execSQL(
                    """
                    UPDATE `dairy_expenses`
                    SET
                        `ownerId` = COALESCE((SELECT o.`ownerId` FROM `owners` o ORDER BY o.`ownerId` ASC LIMIT 1), 1),
                        `dairyId` = COALESCE((SELECT dp.`dairyId` FROM `dairy_profiles` dp ORDER BY dp.`dairyId` ASC LIMIT 1), 1),
                        `expenseNumber` = CASE WHEN `expenseNumber` = '' THEN 'EXP-' || printf('%05d', `expenseId`) ELSE `expenseNumber` END,
                        `syncUuid` = CASE WHEN `syncUuid` = '' THEN 'EXP-' || `expenseId` ELSE `syncUuid` END
                    """.trimIndent()
                )

                // 3. Create dairy_custom_expense_categories
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `dairy_custom_expense_categories` (
                        `categoryId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `ownerId` INTEGER NOT NULL,
                        `dairyId` INTEGER NOT NULL,
                        `categoryName` TEXT NOT NULL,
                        `normalizedName` TEXT NOT NULL,
                        `description` TEXT,
                        `isActive` INTEGER NOT NULL DEFAULT 1,
                        `isDeleted` INTEGER NOT NULL DEFAULT 0,
                        `createdBy` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        `syncUuid` TEXT NOT NULL DEFAULT ''
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_dairy_custom_expense_categories_ownerId_dairyId` ON `dairy_custom_expense_categories` (`ownerId`, `dairyId`)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_dairy_custom_expense_categories_ownerId_dairyId_normalizedName` ON `dairy_custom_expense_categories` (`ownerId`, `dairyId`, `normalizedName`)")

                // 4. Create dairy_incomes
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `dairy_incomes` (
                        `incomeId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `ownerId` INTEGER NOT NULL,
                        `dairyId` INTEGER NOT NULL,
                        `incomeNumber` TEXT NOT NULL,
                        `incomeTitle` TEXT NOT NULL,
                        `incomeCategory` TEXT NOT NULL,
                        `amount` TEXT NOT NULL,
                        `incomeDate` TEXT NOT NULL,
                        `paymentMode` TEXT NOT NULL,
                        `receivedFrom` TEXT,
                        `description` TEXT,
                        `referenceNumber` TEXT,
                        `receiptAttachmentUri` TEXT,
                        `createdBy` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedBy` TEXT NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        `transactionStatus` TEXT NOT NULL DEFAULT 'POSTED',
                        `isDeleted` INTEGER NOT NULL DEFAULT 0,
                        `deletedAt` INTEGER,
                        `deletedBy` TEXT,
                        `deletionReason` TEXT,
                        `duplicateGuardKey` TEXT,
                        `recordVersion` INTEGER NOT NULL DEFAULT 1,
                        `syncStatus` TEXT NOT NULL DEFAULT 'PENDING',
                        `syncUuid` TEXT NOT NULL DEFAULT ''
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_dairy_incomes_ownerId_dairyId` ON `dairy_incomes` (`ownerId`, `dairyId`)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_dairy_incomes_ownerId_incomeNumber` ON `dairy_incomes` (`ownerId`, `incomeNumber`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_dairy_incomes_incomeDate` ON `dairy_incomes` (`incomeDate`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_dairy_incomes_incomeCategory` ON `dairy_incomes` (`incomeCategory`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_dairy_incomes_isDeleted` ON `dairy_incomes` (`isDeleted`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_dairy_incomes_transactionStatus` ON `dairy_incomes` (`transactionStatus`)")

                // 5. Create finance_sequences
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `finance_sequences` (
                        `sequenceKey` TEXT NOT NULL,
                        `lastNumber` INTEGER NOT NULL,
                        PRIMARY KEY(`sequenceKey`)
                    )
                    """.trimIndent()
                )
            }
        }

        /**
         * Phase 14 (v14) -> Phase 15 (v15) non-destructive migration.
         * Adds sessionVersion tracking, auth_sessions, registered_devices, rate_limit_buckets,
         * restore_history, and Phase 15 reporting composite indexes.
         */
        val MIGRATION_14_15 = object : Migration(14, 15) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `admin_accounts` ADD COLUMN `sessionVersion` INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE `owners` ADD COLUMN `sessionVersion` INTEGER NOT NULL DEFAULT 1")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `auth_sessions` (
                        `sessionId` TEXT NOT NULL,
                        `actorRole` TEXT NOT NULL,
                        `actorId` INTEGER NOT NULL,
                        `ownerId` INTEGER,
                        `dairyId` INTEGER,
                        `actorLabel` TEXT NOT NULL,
                        `deviceId` TEXT NOT NULL,
                        `deviceName` TEXT NOT NULL,
                        `sessionVersion` INTEGER NOT NULL DEFAULT 1,
                        `createdAtMillis` INTEGER NOT NULL,
                        `lastActiveAtMillis` INTEGER NOT NULL,
                        `expiresAtMillis` INTEGER NOT NULL,
                        `isCurrentDevice` INTEGER NOT NULL DEFAULT 0,
                        `isRevoked` INTEGER NOT NULL DEFAULT 0,
                        `revokedAtMillis` INTEGER,
                        `revokedReason` TEXT,
                        `suspiciousFlag` INTEGER NOT NULL DEFAULT 0,
                        `suspiciousReason` TEXT,
                        PRIMARY KEY(`sessionId`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_auth_sessions_actorRole_actorId` ON `auth_sessions` (`actorRole`, `actorId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_auth_sessions_ownerId_dairyId` ON `auth_sessions` (`ownerId`, `dairyId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_auth_sessions_deviceId` ON `auth_sessions` (`deviceId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_auth_sessions_isRevoked` ON `auth_sessions` (`isRevoked`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_auth_sessions_lastActiveAtMillis` ON `auth_sessions` (`lastActiveAtMillis`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `registered_devices` (
                        `deviceId` TEXT NOT NULL,
                        `actorRole` TEXT NOT NULL,
                        `actorId` INTEGER NOT NULL,
                        `ownerId` INTEGER,
                        `dairyId` INTEGER,
                        `deviceName` TEXT NOT NULL,
                        `deviceModel` TEXT NOT NULL,
                        `osVersion` TEXT NOT NULL,
                        `isTrusted` INTEGER NOT NULL DEFAULT 1,
                        `firstSeenAtMillis` INTEGER NOT NULL,
                        `lastSeenAtMillis` INTEGER NOT NULL,
                        `loginCount` INTEGER NOT NULL DEFAULT 1,
                        PRIMARY KEY(`deviceId`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_registered_devices_actorRole_actorId` ON `registered_devices` (`actorRole`, `actorId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_registered_devices_ownerId_dairyId` ON `registered_devices` (`ownerId`, `dairyId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_registered_devices_lastSeenAtMillis` ON `registered_devices` (`lastSeenAtMillis`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `rate_limit_buckets` (
                        `bucketKey` TEXT NOT NULL,
                        `scopeType` TEXT NOT NULL,
                        `actorRole` TEXT NOT NULL,
                        `identifierHash` TEXT NOT NULL,
                        `dairyId` INTEGER,
                        `attemptCount` INTEGER NOT NULL DEFAULT 0,
                        `windowStartMillis` INTEGER NOT NULL,
                        `lockedUntilMillis` INTEGER,
                        `lockoutEscalationLevel` INTEGER NOT NULL DEFAULT 0,
                        `updatedAtMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`bucketKey`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_rate_limit_buckets_scopeType_actorRole` ON `rate_limit_buckets` (`scopeType`, `actorRole`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_rate_limit_buckets_lockedUntilMillis` ON `rate_limit_buckets` (`lockedUntilMillis`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `restore_history` (
                        `restoreId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `backupId` TEXT,
                        `sourceLocation` TEXT NOT NULL,
                        `fileName` TEXT NOT NULL,
                        `formatVersion` INTEGER NOT NULL DEFAULT 1,
                        `schemaVersion` INTEGER NOT NULL DEFAULT 15,
                        `status` TEXT NOT NULL,
                        `restoredRecordCount` INTEGER NOT NULL DEFAULT 0,
                        `summaryText` TEXT NOT NULL,
                        `errorDetails` TEXT,
                        `performedBy` TEXT NOT NULL,
                        `ownerId` INTEGER,
                        `dairyId` INTEGER,
                        `restoredAtMillis` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_restore_history_restoredAtMillis` ON `restore_history` (`restoredAtMillis`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_restore_history_ownerId_dairyId` ON `restore_history` (`ownerId`, `dairyId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_restore_history_status` ON `restore_history` (`status`)")

                db.execSQL("CREATE INDEX IF NOT EXISTS `index_dairy_expenses_ownerId_dairyId_expenseDate` ON `dairy_expenses` (`ownerId`, `dairyId`, `expenseDate`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_feed_orders_ownerId_dairyId_saleDate` ON `feed_orders` (`ownerId`, `dairyId`, `saleDate`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_dairy_incomes_ownerId_dairyId_incomeDate` ON `dairy_incomes` (`ownerId`, `dairyId`, `incomeDate`)")
            }
        }

        /**
         * v15 -> v16 non-destructive migration.
         * Adds Milk Variation Alert settings columns to app_settings and creates salary_slips
         * for Cow/Buffalo separated editable salary slips synced with the customer portal.
         */
        val MIGRATION_15_16 = object : Migration(15, 16) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `app_settings` ADD COLUMN `variationAlertsEnabled` INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE `app_settings` ADD COLUMN `variationLookbackCount` INTEGER NOT NULL DEFAULT 10")
                db.execSQL("ALTER TABLE `app_settings` ADD COLUMN `variationMinSamples` INTEGER NOT NULL DEFAULT 3")
                db.execSQL("ALTER TABLE `app_settings` ADD COLUMN `qtyVariationPercent` REAL NOT NULL DEFAULT 25.0")
                db.execSQL("ALTER TABLE `app_settings` ADD COLUMN `fatVariationTolerance` REAL NOT NULL DEFAULT 0.5")
                db.execSQL("ALTER TABLE `app_settings` ADD COLUMN `snfVariationTolerance` REAL NOT NULL DEFAULT 0.5")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `salary_slips` (
                        `salarySlipId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `ownerId` INTEGER NOT NULL,
                        `dairyId` INTEGER NOT NULL,
                        `customerId` INTEGER NOT NULL,
                        `slipNumber` TEXT NOT NULL,
                        `periodStartDate` TEXT NOT NULL,
                        `periodEndDate` TEXT NOT NULL,
                        `milkType` TEXT NOT NULL,
                        `totalEntries` INTEGER NOT NULL,
                        `totalLiters` REAL NOT NULL,
                        `avgFat` REAL NOT NULL,
                        `avgSnf` REAL NOT NULL,
                        `ratePerLiterText` TEXT NOT NULL,
                        `milkAmountText` TEXT NOT NULL,
                        `openingBalanceText` TEXT NOT NULL,
                        `deductionsText` TEXT NOT NULL,
                        `advancesAdjustedText` TEXT NOT NULL,
                        `netPayableText` TEXT NOT NULL,
                        `closingDueText` TEXT NOT NULL,
                        `remarks` TEXT,
                        `isManuallyEdited` INTEGER NOT NULL DEFAULT 0,
                        `modifiedBy` TEXT,
                        `modifiedAt` INTEGER,
                        `recordVersion` INTEGER NOT NULL DEFAULT 1,
                        `syncStatus` TEXT NOT NULL DEFAULT 'PENDING',
                        `syncUuid` TEXT NOT NULL DEFAULT '',
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        FOREIGN KEY(`customerId`) REFERENCES `customers`(`customerId`) ON UPDATE NO ACTION ON DELETE RESTRICT
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_salary_slips_customerId` ON `salary_slips` (`customerId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_salary_slips_ownerId_dairyId` ON `salary_slips` (`ownerId`, `dairyId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_salary_slips_milkType` ON `salary_slips` (`milkType`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_salary_slips_periodStartDate_periodEndDate` ON `salary_slips` (`periodStartDate`, `periodEndDate`)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_salary_slips_ownerId_dairyId_customerId_periodStartDate_periodEndDate_milkType` ON `salary_slips` (`ownerId`, `dairyId`, `customerId`, `periodStartDate`, `periodEndDate`, `milkType`)")
            }
        }

        /**
         * v16 -> v17 non-destructive migration.
         * Phase 17 Multi-Device Owner Login & Bidirectional Cloud Sync:
         * - Links local owners and owner_auth_mappings to cloud Firebase Auth UID / synthetic authEmail
         *   (never stores plaintext passwords or password hashes in Firestore).
         * - Adds recordVersion, syncStatus, and syncUuid to Animal Feed tables for idempotent pull/push sync.
         */
        val MIGRATION_16_17 = object : Migration(16, 17) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `owners` ADD COLUMN `firebaseUid` TEXT")
                db.execSQL("ALTER TABLE `owners` ADD COLUMN `authEmail` TEXT")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_owners_firebaseUid` ON `owners` (`firebaseUid`)")

                db.execSQL("ALTER TABLE `owner_auth_mappings` ADD COLUMN `firebaseUid` TEXT")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_owner_auth_mappings_firebaseUid` ON `owner_auth_mappings` (`firebaseUid`)")

                val feedTables = listOf(
                    "feed_products",
                    "feed_stock_movements",
                    "feed_purchases",
                    "feed_orders",
                    "feed_customer_payments"
                )
                for (table in feedTables) {
                    db.execSQL("ALTER TABLE `$table` ADD COLUMN `recordVersion` INTEGER NOT NULL DEFAULT 1")
                    db.execSQL("ALTER TABLE `$table` ADD COLUMN `syncStatus` TEXT NOT NULL DEFAULT 'PENDING'")
                    db.execSQL("ALTER TABLE `$table` ADD COLUMN `syncUuid` TEXT NOT NULL DEFAULT ''")
                }
            }
        }

        /**
         * v17 -> v18 non-destructive migration.
         * Adds:
         * - AppSettings advanceDeductionMode & fixedAdvanceDeductionAmount
         * - Feed purchase paymentStatus (backfilled from totalAmount/paidAmount/pendingAmount)
         * - Feed purchase item weightPerBagKg (default 0.0)
         * - Feed order paymentMethod (default 'CASH')
         * - ten_day_bills table preserving finalized & superseded 10-day bill snapshots
         */
        val MIGRATION_17_18 = object : Migration(17, 18) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `app_settings` ADD COLUMN `advanceDeductionMode` TEXT NOT NULL DEFAULT 'AUTO_DEDUCTION'")
                db.execSQL("ALTER TABLE `app_settings` ADD COLUMN `fixedAdvanceDeductionAmount` TEXT NOT NULL DEFAULT '0.00'")

                db.execSQL("ALTER TABLE `feed_purchases` ADD COLUMN `paymentStatus` TEXT NOT NULL DEFAULT 'UNPAID'")
                db.execSQL(
                    """
                    UPDATE `feed_purchases`
                    SET `paymentStatus` = CASE
                        WHEN CAST(`paidAmount` AS REAL) <= 0 THEN 'UNPAID'
                        WHEN CAST(`pendingAmount` AS REAL) <= 0 THEN 'PAID'
                        ELSE 'PARTIALLY_PAID'
                    END
                    """.trimIndent()
                )
                db.execSQL("ALTER TABLE `feed_purchase_items` ADD COLUMN `weightPerBagKg` REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE `feed_orders` ADD COLUMN `paymentMethod` TEXT NOT NULL DEFAULT 'CASH'")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `ten_day_bills` (
                        `billId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `ownerId` INTEGER NOT NULL,
                        `dairyId` INTEGER NOT NULL,
                        `customerId` INTEGER NOT NULL,
                        `billNumber` TEXT NOT NULL,
                        `periodStartDate` TEXT NOT NULL,
                        `periodEndDate` TEXT NOT NULL,
                        `billVersion` INTEGER NOT NULL DEFAULT 1,
                        `status` TEXT NOT NULL DEFAULT 'FINALIZED',
                        `advanceDeductionMode` TEXT NOT NULL DEFAULT 'AUTO_DEDUCTION',
                        `milkAmountText` TEXT NOT NULL,
                        `openingAdvanceBalanceText` TEXT NOT NULL,
                        `previousAdvanceDeductionsText` TEXT NOT NULL,
                        `defaultAdvanceDeductionText` TEXT NOT NULL,
                        `appliedAdvanceDeductionText` TEXT NOT NULL,
                        `remainingAdvanceBalanceText` TEXT NOT NULL,
                        `defaultFeedDeductionText` TEXT NOT NULL,
                        `appliedFeedDeductionText` TEXT NOT NULL,
                        `otherAdjustmentsText` TEXT NOT NULL,
                        `finalPayableText` TEXT NOT NULL,
                        `isEdited` INTEGER NOT NULL DEFAULT 0,
                        `editReason` TEXT,
                        `linkedAdvanceAdjId` INTEGER,
                        `linkedAdvanceTxId` INTEGER,
                        `linkedFeedAdjTxId` INTEGER,
                        `createdBy` TEXT NOT NULL DEFAULT '',
                        `modifiedBy` TEXT NOT NULL DEFAULT '',
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        `recordVersion` INTEGER NOT NULL DEFAULT 1,
                        `syncStatus` TEXT NOT NULL DEFAULT 'PENDING',
                        `syncUuid` TEXT NOT NULL DEFAULT '',
                        FOREIGN KEY(`customerId`) REFERENCES `customers`(`customerId`) ON UPDATE NO ACTION ON DELETE RESTRICT
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_ten_day_bills_ownerId_dairyId` ON `ten_day_bills` (`ownerId`, `dairyId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_ten_day_bills_customerId` ON `ten_day_bills` (`customerId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_ten_day_bills_periodStartDate_periodEndDate` ON `ten_day_bills` (`periodStartDate`, `periodEndDate`)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_ten_day_bills_customerId_periodStartDate_periodEndDate_billVersion` ON `ten_day_bills` (`customerId`, `periodStartDate`, `periodEndDate`, `billVersion`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_ten_day_bills_status` ON `ten_day_bills` (`status`)")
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
            MIGRATION_9_10,
            MIGRATION_10_11,
            MIGRATION_11_12,
            MIGRATION_12_13,
            MIGRATION_13_14,
            MIGRATION_14_15,
            MIGRATION_15_16,
            MIGRATION_16_17,
            MIGRATION_17_18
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

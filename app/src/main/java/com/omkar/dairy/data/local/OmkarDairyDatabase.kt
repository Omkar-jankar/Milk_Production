package com.omkar.dairy.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.omkar.dairy.data.dao.AppSettingsDao
import com.omkar.dairy.data.dao.ApplicationActivityDao
import com.omkar.dairy.data.dao.CustomerDao
import com.omkar.dairy.data.dao.DairyProfileDao
import com.omkar.dairy.data.dao.DashboardStatsDao
import com.omkar.dairy.data.dao.MilkCollectionDao
import com.omkar.dairy.data.dao.OwnerDao
import com.omkar.dairy.data.entity.AppSettingsEntity
import com.omkar.dairy.data.entity.ApplicationActivityEntity
import com.omkar.dairy.data.entity.CustomerEntity
import com.omkar.dairy.data.entity.CustomerSequenceEntity
import com.omkar.dairy.data.entity.DairyProfileEntity
import com.omkar.dairy.data.entity.MilkCollectionEntity
import com.omkar.dairy.data.entity.MilkProducerEntity
import com.omkar.dairy.data.entity.OwnerEntity

@Database(
    entities = [
        OwnerEntity::class,
        DairyProfileEntity::class,
        AppSettingsEntity::class,
        ApplicationActivityEntity::class,
        MilkProducerEntity::class,
        MilkCollectionEntity::class,
        CustomerEntity::class,
        CustomerSequenceEntity::class
    ],
    version = 3,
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

        val MIGRATIONS: Array<Migration> = arrayOf(MIGRATION_1_2, MIGRATION_2_3)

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

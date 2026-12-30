package com.omkar.dairy

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.omkar.dairy.data.local.OmkarDairyDatabase
import com.omkar.dairy.data.repository.CustomerRepositoryImpl
import com.omkar.dairy.data.repository.DashboardRepositoryImpl
import com.omkar.dairy.data.repository.MilkCollectionRepositoryImpl
import com.omkar.dairy.domain.model.CollectionError
import com.omkar.dairy.domain.model.CollectionResult
import com.omkar.dairy.domain.model.CollectionSession
import com.omkar.dairy.domain.model.CustomerResult
import com.omkar.dairy.domain.model.CustomerStatus
import com.omkar.dairy.domain.model.MilkType
import com.omkar.dairy.domain.model.RateStatus
import com.omkar.dairy.domain.rate.RateLookupRequest
import com.omkar.dairy.domain.rate.RateLookupResult
import com.omkar.dairy.domain.rate.RateProvider
import com.omkar.dairy.domain.rate.UnconfiguredRateProvider
import com.omkar.dairy.utils.DateTimeFormatterUtil
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.math.BigDecimal

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OmkarDairyCollectionRobolectricTest {

    private lateinit var context: Context
    private lateinit var database: OmkarDairyDatabase
    private lateinit var customerRepository: CustomerRepositoryImpl
    private lateinit var collectionRepository: MilkCollectionRepositoryImpl
    private lateinit var dashboardRepository: DashboardRepositoryImpl

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, OmkarDairyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        customerRepository = CustomerRepositoryImpl(database)
        collectionRepository = MilkCollectionRepositoryImpl(database, UnconfiguredRateProvider())
        dashboardRepository = DashboardRepositoryImpl(database)
    }

    @After
    fun teardown() {
        database.close()
    }

    @Test
    fun `save pending collection prevents duplicates enforces milk type and updates dashboard summary`() = runBlocking {
        val today = DateTimeFormatterUtil.todayIsoDate()
        val cowCustomer = (customerRepository.createCustomer(
            customerName = "Suresh Deshmukh",
            mobileNumber = "9876500001",
            village = "Baramati",
            fullAddress = null,
            milkType = MilkType.COW,
            accountStartDate = today,
            status = CustomerStatus.ACTIVE,
            remarks = null
        ) as CustomerResult.Success).data

        // Cow customer cannot submit Buffalo milk
        val blockedMilkType = collectionRepository.saveCollection(
            customerId = cowCustomer.customerId,
            collectionDate = today,
            session = CollectionSession.MORNING,
            milkType = MilkType.BUFFALO,
            liters = 8.0,
            fat = 6.0,
            snf = 9.0
        )
        assertEquals(CollectionError.MILK_TYPE_NOT_ALLOWED, (blockedMilkType as CollectionResult.Failure).error)

        // Without configured rate, strict validation blocks save with RATE_NOT_AVAILABLE
        val missingRate = collectionRepository.saveCollection(
            customerId = cowCustomer.customerId,
            collectionDate = today,
            session = CollectionSession.MORNING,
            milkType = MilkType.COW,
            liters = 12.5,
            fat = 4.3,
            snf = 8.5
        )
        assertEquals(CollectionError.RATE_NOT_AVAILABLE, (missingRate as CollectionResult.Failure).error)

        // Use a configured rate provider for duplicate, dashboard summary, and edit-audit verification
        val configuredRepo = MilkCollectionRepositoryImpl(
            database,
            object : RateProvider {
                override suspend fun lookupRate(request: RateLookupRequest): RateLookupResult =
                    RateLookupResult.Calculated(
                        ratePerLiter = BigDecimal("40.00"),
                        rateSourceId = "TEST_CHART",
                        calculationVersion = "1.0"
                    )
            }
        )
        val saved = (configuredRepo.saveCollection(
            customerId = cowCustomer.customerId,
            collectionDate = today,
            session = CollectionSession.MORNING,
            milkType = MilkType.COW,
            liters = 12.5,
            fat = 4.3,
            snf = 8.5
        ) as CollectionResult.Success).data

        assertEquals(RateStatus.CALCULATED, saved.rateStatus)
        assertEquals(BigDecimal("40.00"), saved.ratePerLiter)
        assertEquals(BigDecimal("500.00"), saved.totalAmount)
        assertEquals(cowCustomer.customerCode, saved.customerCodeSnapshot)

        // Duplicate (same customer, date, session, milkType) rejected
        val duplicate = configuredRepo.saveCollection(
            customerId = cowCustomer.customerId,
            collectionDate = today,
            session = CollectionSession.MORNING,
            milkType = MilkType.COW,
            liters = 5.0,
            fat = 4.0,
            snf = 8.2
        )
        assertEquals(CollectionError.DUPLICATE_ENTRY, (duplicate as CollectionResult.Failure).error)

        // Evening entry for same customer succeeds
        val eveningSaved = configuredRepo.saveCollection(
            customerId = cowCustomer.customerId,
            collectionDate = today,
            session = CollectionSession.EVENING,
            milkType = MilkType.COW,
            liters = 7.5,
            fat = 4.4,
            snf = 8.6
        )
        assertTrue(eveningSaved is CollectionResult.Success)

        // Dashboard reflects live totals (20.0 L cow = 12.5 morning + 7.5 evening)
        val dash = dashboardRepository.observeTodaySummary().first()
        assertEquals(20.0, dash.cowMilkLiters, 0.001)
        assertEquals(12.5, dash.morningLiters, 0.001)
        assertEquals(7.5, dash.eveningLiters, 0.001)

        // Edit collection logs Old -> New audit trail cleanly
        val updated = (configuredRepo.updateCollection(
            collectionId = saved.collectionId,
            customerId = cowCustomer.customerId,
            collectionDate = today,
            session = CollectionSession.MORNING,
            milkType = MilkType.COW,
            liters = 15.0,
            fat = 4.5,
            snf = 8.7
        ) as CollectionResult.Success).data
        assertEquals(15.0, updated.liters, 0.001)

        val auditLogs = collectionRepository.observeCollectionActivities(saved.collectionId).first()
        assertEquals(2, auditLogs.size) // 1 created + 1 updated
        assertTrue(auditLogs.first().previousValue?.contains("12.50L") == true)
        assertTrue(auditLogs.first().newValue?.contains("15.00L") == true)
    }

    @Test
    fun `configured rate provider stores exact big decimal rate and total amount`() = runBlocking {
        val fixedRateProvider = object : RateProvider {
            override suspend fun lookupRate(request: RateLookupRequest): RateLookupResult {
                return RateLookupResult.Calculated(
                    ratePerLiter = BigDecimal("42.50"),
                    rateSourceId = "RATE_CHART_V1",
                    calculationVersion = "1.0"
                )
            }
        }
        val repoWithRates = MilkCollectionRepositoryImpl(database, fixedRateProvider)
        val today = DateTimeFormatterUtil.todayIsoDate()
        val customer = (customerRepository.createCustomer(
            customerName = "Mahesh Shinde",
            mobileNumber = "9876500002",
            village = "Indapur",
            fullAddress = null,
            milkType = MilkType.BOTH,
            accountStartDate = today,
            status = CustomerStatus.ACTIVE,
            remarks = null
        ) as CustomerResult.Success).data

        val saved = (repoWithRates.saveCollection(
            customerId = customer.customerId,
            collectionDate = today,
            session = CollectionSession.MORNING,
            milkType = MilkType.BUFFALO,
            liters = 10.0,
            fat = 6.2,
            snf = 9.1
        ) as CollectionResult.Success).data

        assertEquals(RateStatus.CALCULATED, saved.rateStatus)
        assertEquals(BigDecimal("42.50"), saved.ratePerLiter)
        assertEquals(BigDecimal("425.00"), saved.totalAmount)
        assertEquals("RATE_CHART_V1", saved.rateSourceId)
    }

    @Test
    fun `migration 2 to 3 preserves customers and settings while upgrading milk collections`() {
        val dbName = "migration_2_3_omkar.db"
        context.deleteDatabase(dbName)
        val v2Helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(2) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL("CREATE TABLE IF NOT EXISTS customers (customerId INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, customerCode TEXT NOT NULL, customerName TEXT NOT NULL, mobileNumber TEXT NOT NULL, normalizedMobileNumber TEXT NOT NULL, village TEXT NOT NULL, fullAddress TEXT, milkType TEXT NOT NULL, accountStartDate TEXT NOT NULL, status TEXT NOT NULL, remarks TEXT, createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS app_settings (settingId INTEGER NOT NULL PRIMARY KEY, selectedLanguage TEXT NOT NULL, themeMode TEXT NOT NULL, autoLockEnabled INTEGER NOT NULL, autoLockTimeoutMinutes INTEGER NOT NULL, lastLocalBackupAt INTEGER, lastCloudBackupAt INTEGER, cloudBackupStatus TEXT, createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS application_activities (activityId INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, action TEXT NOT NULL, description TEXT NOT NULL, createdAt INTEGER NOT NULL, customerId INTEGER)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS milk_collections (collectionId INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, producerId INTEGER NOT NULL, dairyId INTEGER NOT NULL, milkType TEXT NOT NULL, shift TEXT NOT NULL, collectionDate TEXT NOT NULL, liters REAL NOT NULL, fat REAL NOT NULL, snf REAL NOT NULL, ratePerLiter REAL NOT NULL, totalAmount REAL NOT NULL, createdAt INTEGER NOT NULL)")
                        db.execSQL("INSERT INTO customers (customerCode, customerName, mobileNumber, normalizedMobileNumber, village, milkType, accountStartDate, status, createdAt, updatedAt) VALUES ('CUST-00001', 'Ramesh', '9876543210', '9876543210', 'Shirur', 'COW', '2026-11-24', 'ACTIVE', 100, 100)")
                        db.execSQL("INSERT INTO app_settings (settingId, selectedLanguage, themeMode, autoLockEnabled, autoLockTimeoutMinutes, createdAt, updatedAt) VALUES (1, 'mr', 'LIGHT', 1, 5, 100, 100)")
                    }
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
                }).build()
        )
        val db = v2Helper.writableDatabase
        OmkarDairyDatabase.MIGRATION_2_3.migrate(db)

        val custCursor = db.query("SELECT customerName FROM customers WHERE customerCode = 'CUST-00001'")
        assertTrue(custCursor.moveToFirst())
        assertEquals("Ramesh", custCursor.getString(0))
        custCursor.close()

        val settingsCursor = db.query("SELECT allowFutureCollectionDate FROM app_settings WHERE settingId = 1")
        assertTrue(settingsCursor.moveToFirst())
        assertEquals(0, settingsCursor.getInt(0))
        settingsCursor.close()

        db.close()
        context.deleteDatabase(dbName)
    }
}

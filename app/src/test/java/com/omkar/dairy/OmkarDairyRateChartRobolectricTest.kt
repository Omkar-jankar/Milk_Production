package com.omkar.dairy

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.omkar.dairy.data.local.OmkarDairyDatabase
import com.omkar.dairy.data.rate.RoomRateProvider
import com.omkar.dairy.data.repository.CustomerRepositoryImpl
import com.omkar.dairy.data.repository.MilkCollectionRepositoryImpl
import com.omkar.dairy.data.repository.RateRepositoryImpl
import com.omkar.dairy.domain.model.CollectionResult
import com.omkar.dairy.domain.model.CollectionSession
import com.omkar.dairy.domain.model.CustomerResult
import com.omkar.dairy.domain.model.CustomerStatus
import com.omkar.dairy.domain.model.MilkType
import com.omkar.dairy.domain.model.RateChartStatus
import com.omkar.dairy.domain.model.RateEntryMode
import com.omkar.dairy.domain.model.RateEntryStatus
import com.omkar.dairy.domain.model.RateError
import com.omkar.dairy.domain.model.RateResult
import com.omkar.dairy.domain.model.RateStatus
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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
class OmkarDairyRateChartRobolectricTest {

    private lateinit var context: Context
    private lateinit var database: OmkarDairyDatabase
    private lateinit var rateProvider: RoomRateProvider
    private lateinit var rateRepository: RateRepositoryImpl
    private lateinit var customerRepository: CustomerRepositoryImpl
    private lateinit var collectionRepository: MilkCollectionRepositoryImpl

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, OmkarDairyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        rateProvider = RoomRateProvider(database)
        rateRepository = RateRepositoryImpl(database, rateProvider)
        customerRepository = CustomerRepositoryImpl(database)
        collectionRepository = MilkCollectionRepositoryImpl(database, rateProvider)
    }

    @After
    fun teardown() {
        database.close()
    }

    @Test
    fun `auto calculation versioning locking and pending recalculation work end to end offline`() = runBlocking {
        val customer = (customerRepository.createCustomer(
            customerName = "Vikas Jadhav",
            mobileNumber = "9876511111",
            village = "Phaltan",
            fullAddress = null,
            milkType = MilkType.BOTH,
            accountStartDate = "2026-11-01",
            status = CustomerStatus.ACTIVE,
            remarks = null
        ) as CustomerResult.Success).data

        // 1. Save BEFORE rate chart exists -> rejected with RATE_NOT_AVAILABLE; insert legacy PENDING row for recalc test
        val blockedBefore = collectionRepository.saveCollection(
            customerId = customer.customerId,
            collectionDate = "2026-11-20",
            session = CollectionSession.MORNING,
            milkType = MilkType.COW,
            liters = 10.0,
            fat = 4.2,
            snf = 8.5
        )
        assertEquals(CollectionResult.Failure(com.omkar.dairy.domain.model.CollectionError.RATE_NOT_AVAILABLE), blockedBefore)
        val pendingColId = database.milkCollectionDao().insert(
            com.omkar.dairy.data.entity.MilkCollectionEntity(
                customerId = customer.customerId,
                customerCodeSnapshot = customer.customerCode,
                customerNameSnapshot = customer.customerName,
                mobileNumberSnapshot = customer.mobileNumber,
                collectionDate = "2026-11-20",
                session = CollectionSession.MORNING.name,
                milkType = MilkType.COW.name,
                liters = 10.0,
                fat = 4.2,
                snf = 8.5,
                rateStatus = RateStatus.PENDING.name,
                pendingReason = "NO_ACTIVE_CHART",
                createdAt = System.currentTimeMillis(),
                modifiedAt = System.currentTimeMillis()
            )
        )
        val pendingCol = collectionRepository.getCollectionById(pendingColId)!!
        assertEquals(RateStatus.PENDING, pendingCol.rateStatus)
        assertNull(pendingCol.ratePerLiter)

        // 2. Create Cow rate chart, add exact entry, activate it
        val cowChart = (rateRepository.createRateChart(
            chartName = "Cow Winter Rate",
            milkType = MilkType.COW,
            effectiveFrom = "2026-11-01",
            effectiveTo = null,
            remarks = "Season 1"
        ) as RateResult.Success).data

        val entry = (rateRepository.addRateEntry(
            rateChartId = cowChart.rateChartId,
            entryMode = RateEntryMode.EXACT,
            fatRaw = "4.2",
            snfRaw = "8.5",
            fatMinRaw = "",
            fatMaxRaw = "",
            snfMinRaw = "",
            snfMaxRaw = "",
            rateRaw = "39.50",
            effectiveFrom = "2026-11-01",
            remarks = null,
            status = RateEntryStatus.ACTIVE
        ) as RateResult.Success).data
        assertEquals(BigDecimal("39.50"), entry.ratePerLiter)

        val activated = (rateRepository.activateRateChart(cowChart.rateChartId) as RateResult.Success).data
        assertEquals(RateChartStatus.ACTIVE, activated.status)

        // 3. New Cow collection auto-calculates & locks the chart
        val calculatedCol = (collectionRepository.saveCollection(
            customerId = customer.customerId,
            collectionDate = "2026-11-21",
            session = CollectionSession.MORNING,
            milkType = MilkType.COW,
            liters = 10.0,
            fat = 4.2,
            snf = 8.5
        ) as CollectionResult.Success).data
        assertEquals(RateStatus.CALCULATED, calculatedCol.rateStatus)
        assertEquals(BigDecimal("39.50"), calculatedCol.ratePerLiter)
        assertEquals(BigDecimal("395.00"), calculatedCol.totalAmount)

        val lockedChart = rateRepository.getChartById(cowChart.rateChartId)!!
        assertTrue(lockedChart.isLockedUsed)

        // 4. Editing locked chart directly is blocked
        val blockedEdit = rateRepository.updateRateEntry(
            rateEntryId = entry.rateEntryId,
            entryMode = RateEntryMode.EXACT,
            fatRaw = "4.2",
            snfRaw = "8.5",
            fatMinRaw = "",
            fatMaxRaw = "",
            snfMinRaw = "",
            snfMaxRaw = "",
            rateRaw = "41.00",
            effectiveFrom = "2026-11-01",
            remarks = null,
            status = RateEntryStatus.ACTIVE
        )
        assertEquals(RateError.CHART_LOCKED_REQUIRES_NEW_VERSION, (blockedEdit as RateResult.Failure).error)

        // 5. Pending collection from step 1 is now eligible for recalculation (explicit confirmation path)
        val pendingEvals = rateRepository.observePendingEvaluations().first()
        assertEquals(1, pendingEvals.size)
        assertTrue(pendingEvals.first().isRecalculable)

        val preview = (rateRepository.buildRecalculationPreview(listOf(pendingCol.collectionId)) as RateResult.Success).data
        assertEquals(1, preview.size)
        assertEquals(BigDecimal("395.00"), preview.first().newTotalAmount)

        val recalculated = (rateRepository.recalculatePendingCollections(listOf(pendingCol.collectionId)) as RateResult.Success).data
        assertEquals(1, recalculated.size)
        assertEquals(RateStatus.CALCULATED, recalculated.first().rateStatus)
        assertEquals(BigDecimal("39.50"), recalculated.first().ratePerLiter)
        assertEquals(BigDecimal("395.00"), recalculated.first().totalAmount)

        // 6. Create v2 effective 2026-11-25, update rate to 42.00, activate v2 -> v1 auto-closes 2026-11-24
        val v2 = (rateRepository.createNewChartVersion(
            sourceChartId = cowChart.rateChartId,
            newEffectiveFrom = "2026-11-25",
            newChartName = "Cow Winter Rate",
            remarks = "Hike"
        ) as RateResult.Success).data
        assertEquals(2, v2.chartVersion)

        val v2Entries = rateRepository.observeEntriesForChart(v2.rateChartId).first()
        assertEquals(1, v2Entries.size)
        rateRepository.updateRateEntry(
            rateEntryId = v2Entries.first().rateEntryId,
            entryMode = RateEntryMode.EXACT,
            fatRaw = "4.2",
            snfRaw = "8.5",
            fatMinRaw = "",
            fatMaxRaw = "",
            snfMinRaw = "",
            snfMaxRaw = "",
            rateRaw = "42.00",
            effectiveFrom = "2026-11-25",
            remarks = "Revised",
            status = RateEntryStatus.ACTIVE
        )
        rateRepository.activateRateChart(v2.rateChartId)

        val v1After = rateRepository.getChartById(cowChart.rateChartId)!!
        assertEquals("2026-11-24", v1After.effectiveTo)

        // Earlier collection remains untouched at 395.00
        val unchangedOld = collectionRepository.getCollectionById(calculatedCol.collectionId)!!
        assertEquals(BigDecimal("395.00"), unchangedOld.totalAmount)

        // New collection on 2026-11-25 uses v2 (42.00)
        val v2Col = (collectionRepository.saveCollection(
            customerId = customer.customerId,
            collectionDate = "2026-11-25",
            session = CollectionSession.MORNING,
            milkType = MilkType.COW,
            liters = 10.0,
            fat = 4.2,
            snf = 8.5
        ) as CollectionResult.Success).data
        assertEquals(BigDecimal("42.00"), v2Col.ratePerLiter)
        assertEquals(BigDecimal("420.00"), v2Col.totalAmount)

        // Buffalo collection on same date does NOT use Cow rate chart -> rejected
        val buffaloCol = collectionRepository.saveCollection(
            customerId = customer.customerId,
            collectionDate = "2026-11-25",
            session = CollectionSession.MORNING,
            milkType = MilkType.BUFFALO,
            liters = 5.0,
            fat = 4.2,
            snf = 8.5
        )
        assertEquals(CollectionResult.Failure(com.omkar.dairy.domain.model.CollectionError.RATE_NOT_AVAILABLE), buffaloCol)
    }

    @Test
    fun `migration 3 to 4 preserves existing collections and adds rate chart tables`() {
        val dbName = "migration_3_4_omkar.db"
        context.deleteDatabase(dbName)
        val v3Helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(3) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL("CREATE TABLE IF NOT EXISTS milk_collections (collectionId INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, customerId INTEGER NOT NULL, customerCodeSnapshot TEXT NOT NULL, customerNameSnapshot TEXT NOT NULL, mobileNumberSnapshot TEXT NOT NULL, collectionDate TEXT NOT NULL, session TEXT NOT NULL, milkType TEXT NOT NULL, liters REAL NOT NULL, fat REAL NOT NULL, snf REAL NOT NULL, ratePerLiter TEXT, totalAmount TEXT, rateStatus TEXT NOT NULL, rateSourceId TEXT, calculationVersion TEXT, createdAt INTEGER NOT NULL, modifiedAt INTEGER NOT NULL)")
                        db.execSQL("INSERT INTO milk_collections (customerId, customerCodeSnapshot, customerNameSnapshot, mobileNumberSnapshot, collectionDate, session, milkType, liters, fat, snf, rateStatus, createdAt, modifiedAt) VALUES (1, 'CUST-00001', 'Ramesh', '9876543210', '2026-11-24', 'MORNING', 'COW', 10.0, 4.2, 8.5, 'PENDING', 100, 100)")
                    }
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
                }).build()
        )
        val db = v3Helper.writableDatabase
        OmkarDairyDatabase.MIGRATION_3_4.migrate(db)

        val colCursor = db.query("SELECT customerNameSnapshot, pendingReason FROM milk_collections WHERE customerCodeSnapshot = 'CUST-00001'")
        assertTrue(colCursor.moveToFirst())
        assertEquals("Ramesh", colCursor.getString(0))
        assertNull(colCursor.getString(1))
        colCursor.close()

        val tableCursor = db.query("SELECT name FROM sqlite_master WHERE type='table' AND name IN ('rate_charts','rate_entries','rate_audits')")
        assertEquals(3, tableCursor.count)
        tableCursor.close()

        db.close()
        context.deleteDatabase(dbName)
    }
}

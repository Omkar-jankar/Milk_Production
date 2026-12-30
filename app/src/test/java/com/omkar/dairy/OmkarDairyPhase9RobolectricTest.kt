package com.omkar.dairy

import android.app.Application
import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToNode
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.testing.WorkManagerTestInitHelper
import com.omkar.dairy.data.entity.AppSettingsEntity
import com.omkar.dairy.data.entity.DairyProfileEntity
import com.omkar.dairy.data.entity.OwnerEntity
import com.omkar.dairy.data.entity.SyncQueueEntity
import com.omkar.dairy.data.local.OmkarDairyDatabase
import com.omkar.dairy.data.rate.RoomRateProvider
import com.omkar.dairy.data.repository.AuditRepositoryImpl
import com.omkar.dairy.data.repository.CustomerRepositoryImpl
import com.omkar.dairy.data.repository.MilkCollectionRepositoryImpl
import com.omkar.dairy.data.repository.RateRepositoryImpl
import com.omkar.dairy.data.repository.RecycleBinRepositoryImpl
import com.omkar.dairy.data.repository.SettingsRepositoryImpl
import com.omkar.dairy.data.repository.SyncRepositoryImpl
import com.omkar.dairy.data.sync.ConflictResolutionService
import com.omkar.dairy.data.sync.FirestoreSyncService
import com.omkar.dairy.data.sync.SyncPreferences
import com.omkar.dairy.domain.model.AppLanguage
import com.omkar.dairy.domain.model.AuditActionType
import com.omkar.dairy.domain.model.AuditFilterQuery
import com.omkar.dairy.domain.model.AuditModule
import com.omkar.dairy.domain.model.CollectionError
import com.omkar.dairy.domain.model.CollectionResult
import com.omkar.dairy.domain.model.CollectionSession
import com.omkar.dairy.domain.model.ConflictResolutionChoice
import com.omkar.dairy.domain.model.CustomerError
import com.omkar.dairy.domain.model.CustomerResult
import com.omkar.dairy.domain.model.CustomerStatus
import com.omkar.dairy.domain.model.MilkType
import com.omkar.dairy.domain.model.RateEntryMode
import com.omkar.dairy.domain.model.RateEntryStatus
import com.omkar.dairy.domain.model.RateError
import com.omkar.dairy.domain.model.RateResult
import com.omkar.dairy.domain.model.RateStatus
import com.omkar.dairy.domain.model.RecycleBinCategory
import com.omkar.dairy.domain.model.RecycleBinResult
import com.omkar.dairy.domain.model.RecycleBinStatus
import com.omkar.dairy.domain.model.SyncEntityType
import com.omkar.dairy.domain.model.SyncRecordStatus
import com.omkar.dairy.domain.model.ThemeMode
import com.omkar.dairy.presentation.audit.AuditHistoryScreen
import com.omkar.dairy.presentation.audit.AuditViewModel
import com.omkar.dairy.presentation.components.ProvideAppLocale
import com.omkar.dairy.presentation.recyclebin.RecycleBinScreen
import com.omkar.dairy.presentation.recyclebin.RecycleBinViewModel
import com.omkar.dairy.presentation.sync.SyncStatusScreen
import com.omkar.dairy.presentation.sync.SyncViewModel
import com.omkar.dairy.presentation.theme.OmkarDairyTheme
import com.omkar.dairy.utils.ConnectivityMonitor
import com.omkar.dairy.utils.DateTimeFormatterUtil
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class OmkarDairyPhase9RobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var database: OmkarDairyDatabase
    private lateinit var customerRepo: CustomerRepositoryImpl
    private lateinit var rateRepo: RateRepositoryImpl
    private lateinit var collectionRepo: MilkCollectionRepositoryImpl
    private lateinit var settingsRepo: SettingsRepositoryImpl
    private lateinit var auditRepo: AuditRepositoryImpl
    private lateinit var recycleBinRepo: RecycleBinRepositoryImpl
    private lateinit var conflictService: ConflictResolutionService
    private lateinit var syncRepo: SyncRepositoryImpl

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        WorkManagerTestInitHelper.initializeTestWorkManager(
            context,
            Configuration.Builder().build()
        )
        database = Room.inMemoryDatabaseBuilder(context, OmkarDairyDatabase::class.java)
            .allowMainThreadQueries()
            .build()

        val rateProvider = RoomRateProvider(database)
        customerRepo = CustomerRepositoryImpl(database, context)
        rateRepo = RateRepositoryImpl(database, rateProvider, context)
        collectionRepo = MilkCollectionRepositoryImpl(database, rateProvider, context)
        settingsRepo = SettingsRepositoryImpl(database, context)
        auditRepo = AuditRepositoryImpl(database)
        recycleBinRepo = RecycleBinRepositoryImpl(database, context)
        conflictService = ConflictResolutionService(database)

        val syncPrefs = SyncPreferences(context)
        val connMonitor = ConnectivityMonitor(context)
        val firestoreSync = FirestoreSyncService(context, database, syncPrefs, connMonitor)
        syncRepo = SyncRepositoryImpl(
            context = context,
            database = database,
            syncPreferences = syncPrefs,
            connectivityMonitor = connMonitor,
            firestoreSyncService = firestoreSync,
            conflictResolutionService = conflictService
        )

        runBlocking {
            val now = 1_700_000_000_000L
            database.ownerDao().insertOwner(
                OwnerEntity(
                    ownerId = 1L,
                    ownerName = "Omkar Patil",
                    mobileNumber = "9822001122",
                    email = "omkar@dairy.in",
                    passwordHash = "secret_pw_hash",
                    recoveryKeyHash = "secret_rk_hash",
                    createdAt = now,
                    updatedAt = now
                )
            )
            database.dairyProfileDao().upsertDairyProfile(
                DairyProfileEntity(
                    dairyId = 1L,
                    ownerId = 1L,
                    dairyName = "Omkar Dairy",
                    dairyCode = "OMK01",
                    ownerName = "Omkar Patil",
                    mobileNumber = "9822001122",
                    address = "Main Road",
                    village = "Islampur",
                    taluka = "Walwa",
                    district = "Sangli",
                    state = "Maharashtra",
                    createdAt = now,
                    updatedAt = now
                )
            )
            database.appSettingsDao().upsertSettings(
                AppSettingsEntity(settingId = 1L, createdAt = now, updatedAt = now)
            )
        }
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun migration_8_to_9_preserves_existing_records_and_backfills_audit_history() {
        val dbFile = context.getDatabasePath("migration_v8_test.db")
        if (dbFile.exists()) dbFile.delete()

        val v8Callback = object : SupportSQLiteOpenHelper.Callback(8) {
            override fun onCreate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS owners (ownerId INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, ownerName TEXT NOT NULL, mobileNumber TEXT NOT NULL, email TEXT, passwordHash TEXT NOT NULL, recoveryKeyHash TEXT NOT NULL, createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS dairy_profiles (dairyId INTEGER NOT NULL PRIMARY KEY, ownerId INTEGER NOT NULL, dairyName TEXT NOT NULL, dairyCode TEXT, ownerName TEXT NOT NULL, mobileNumber TEXT NOT NULL, address TEXT NOT NULL, village TEXT NOT NULL, taluka TEXT NOT NULL, district TEXT NOT NULL, state TEXT NOT NULL, logoPath TEXT, createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS app_settings (settingId INTEGER NOT NULL PRIMARY KEY, selectedLanguage TEXT NOT NULL, themeMode TEXT NOT NULL, autoLockEnabled INTEGER NOT NULL, autoLockTimeoutMinutes INTEGER NOT NULL, lastLocalBackupAt INTEGER, lastCloudBackupAt INTEGER, cloudBackupStatus TEXT, allowFutureCollectionDate INTEGER NOT NULL DEFAULT 0, minFatLimit REAL, maxFatLimit REAL, minSnfLimit REAL, maxSnfLimit REAL, createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS customers (customerId INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, customerCode TEXT NOT NULL, customerName TEXT NOT NULL, mobileNumber TEXT NOT NULL, normalizedMobileNumber TEXT NOT NULL, village TEXT NOT NULL, fullAddress TEXT, milkType TEXT NOT NULL, accountStartDate TEXT NOT NULL, status TEXT NOT NULL, remarks TEXT, createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS milk_collections (collectionId INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, customerId INTEGER NOT NULL, customerCodeSnapshot TEXT NOT NULL, customerNameSnapshot TEXT NOT NULL, mobileNumberSnapshot TEXT NOT NULL, collectionDate TEXT NOT NULL, session TEXT NOT NULL, milkType TEXT NOT NULL, liters REAL NOT NULL, fat REAL NOT NULL, snf REAL NOT NULL, ratePerLiter TEXT, totalAmount TEXT, rateStatus TEXT NOT NULL, rateSourceId TEXT, calculationVersion TEXT, pendingReason TEXT, createdAt INTEGER NOT NULL, modifiedAt INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS rate_charts (rateChartId INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, chartName TEXT NOT NULL, milkType TEXT NOT NULL, effectiveFrom TEXT NOT NULL, effectiveTo TEXT, chartVersion INTEGER NOT NULL, status TEXT NOT NULL, isLockedUsed INTEGER NOT NULL, parentChartId INTEGER, remarks TEXT, createdBy TEXT NOT NULL, updatedBy TEXT NOT NULL, createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS rate_entries (rateEntryId INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, rateChartId INTEGER NOT NULL, milkType TEXT NOT NULL, entryMode TEXT NOT NULL, fatValue TEXT, snfValue TEXT, fatMin TEXT, fatMax TEXT, snfMin TEXT, snfMax TEXT, ratePerLiter TEXT NOT NULL, effectiveFrom TEXT NOT NULL, remarks TEXT, status TEXT NOT NULL, createdBy TEXT NOT NULL, updatedBy TEXT NOT NULL, createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS customer_ledger_transactions (transactionId INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, customerId INTEGER NOT NULL, transactionDate TEXT NOT NULL, transactionType TEXT NOT NULL, creditAmount TEXT NOT NULL, debitAmount TEXT NOT NULL, description TEXT NOT NULL, sourceType TEXT, sourceId INTEGER, referenceNumber TEXT, paymentMode TEXT, paymentType TEXT, status TEXT NOT NULL, reversedTransactionId INTEGER, remarks TEXT, createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS customer_advances (advanceId INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, customerId INTEGER NOT NULL, advanceDate TEXT NOT NULL, originalAmount TEXT NOT NULL, remainingAmount TEXT NOT NULL, purpose TEXT NOT NULL, paymentMode TEXT NOT NULL, referenceNumber TEXT, status TEXT NOT NULL, remarks TEXT, createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS advance_adjustments (adjustmentId INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, advanceId INTEGER NOT NULL, customerId INTEGER NOT NULL, adjustmentDate TEXT NOT NULL, adjustmentAmount TEXT NOT NULL, adjustmentKind TEXT NOT NULL, targetTransactionId INTEGER, remarks TEXT, createdAt INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS receipts (receiptId INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, receiptNumber TEXT NOT NULL, receiptType TEXT NOT NULL, customerId INTEGER NOT NULL, sourceTransactionId INTEGER, periodStartDate TEXT, periodEndDate TEXT, amountText TEXT NOT NULL, rateStatusSnapshot TEXT NOT NULL, generatedAt INTEGER NOT NULL, fileName TEXT NOT NULL, status TEXT NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS application_activities (activityId INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, action TEXT NOT NULL, description TEXT NOT NULL, createdAt INTEGER NOT NULL, customerId INTEGER, collectionId INTEGER, previousValue TEXT, newValue TEXT)")

                db.execSQL("INSERT INTO owners (ownerId, ownerName, mobileNumber, email, passwordHash, recoveryKeyHash, createdAt, updatedAt) VALUES (1, 'Omkar Owner', '9822001122', NULL, 'h', 'rk', 1700000000000, 1700000000000)")
                db.execSQL("INSERT INTO customers (customerId, customerCode, customerName, mobileNumber, normalizedMobileNumber, village, milkType, accountStartDate, status, createdAt, updatedAt) VALUES (10, 'CUST-00010', 'Suresh Kadam', '9876501234', '9876501234', 'Ashta', 'COW', '2026-01-01', 'ACTIVE', 1700000000000, 1700000000000)")
                db.execSQL("INSERT INTO milk_collections (collectionId, customerId, customerCodeSnapshot, customerNameSnapshot, mobileNumberSnapshot, collectionDate, session, milkType, liters, fat, snf, ratePerLiter, totalAmount, rateStatus, createdAt, modifiedAt) VALUES (55, 10, 'CUST-00010', 'Suresh Kadam', '9876501234', '2026-03-01', 'MORNING', 'COW', 12.0, 4.2, 8.6, '38.00', '456.00', 'CALCULATED', 1700000000000, 1700000000000)")
                db.execSQL("INSERT INTO application_activities (activityId, action, description, createdAt, customerId) VALUES (1, 'CUSTOMER_CREATED', 'Customer registered: CUST-00010', 1700000000000, 10)")
                db.execSQL("INSERT INTO application_activities (activityId, action, description, createdAt) VALUES (2, 'OWNER_LOGIN', 'Owner logged in', 1700000001000)")
            }

            override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }

        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbFile.name)
                .callback(v8Callback)
                .build()
        )
        helper.writableDatabase.close()
        helper.close()

        val reopenHelper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbFile.name)
                .callback(object : SupportSQLiteOpenHelper.Callback(9) {
                    override fun onCreate(db: SupportSQLiteDatabase) = Unit
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                        OmkarDairyDatabase.MIGRATIONS.first {
                            it.startVersion == oldVersion && it.endVersion == newVersion
                        }.migrate(db)
                    }
                })
                .build()
        )
        val upgraded = reopenHelper.writableDatabase

        upgraded.query("SELECT customerName, isDeleted, recordVersion, syncStatus, syncUuid FROM customers WHERE customerId = 10").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("Suresh Kadam", c.getString(0))
            assertEquals(0, c.getInt(1))
            assertEquals(1, c.getInt(2))
            assertEquals("PENDING", c.getString(3))
            assertEquals("CUST_10", c.getString(4))
        }

        upgraded.query("SELECT totalAmount, isReversed, isDeleted, syncUuid FROM milk_collections WHERE collectionId = 55").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("456.00", c.getString(0))
            assertEquals(0, c.getInt(1))
            assertEquals(0, c.getInt(2))
            assertEquals("COL_55", c.getString(3))
        }

        upgraded.query("SELECT actionType, performedBy FROM audit_history").use { c ->
            assertEquals(1, c.count) // OWNER_LOGIN excluded; CUSTOMER_CREATED preserved
            assertTrue(c.moveToFirst())
            assertEquals("CUSTOMER_CREATED", c.getString(0))
            assertEquals("Omkar Owner", c.getString(1))
        }

        listOf("audit_history", "recycle_bin", "sync_queue").forEach { table ->
            upgraded.query("SELECT name FROM sqlite_master WHERE type='table' AND name='$table'").use { c ->
                assertTrue("Expected table $table to exist", c.moveToFirst())
            }
        }

        reopenHelper.close()
        dbFile.delete()
    }

    @Test
    fun customer_crud_soft_delete_restore_perm_delete_and_dependency_checks_work_cleanly() = runBlocking {
        // Customer A: no collections/ledger deps
        val custARes = customerRepo.createCustomer(
            customerName = "Ramesh Shinde",
            mobileNumber = "9876543210",
            village = "Walwa",
            fullAddress = null,
            milkType = MilkType.COW,
            accountStartDate = "2026-03-01",
            status = CustomerStatus.ACTIVE,
            remarks = "Morning regular"
        )
        assertTrue(custARes is CustomerResult.Success)
        val custA = (custARes as CustomerResult.Success).data

        // Customer B: has a milk collection -> soft-delete must be blocked
        val custB = (customerRepo.createCustomer(
            customerName = "Sunita Pawar",
            mobileNumber = "9811223344",
            village = "Ashta",
            fullAddress = null,
            milkType = MilkType.BUFFALO,
            accountStartDate = "2026-03-01",
            status = CustomerStatus.ACTIVE,
            remarks = null
        ) as CustomerResult.Success).data

        val today = DateTimeFormatterUtil.todayIsoDate()
        val bufChart = (rateRepo.createRateChart("Buffalo Dep Test", MilkType.BUFFALO, "2026-01-01", null, null) as RateResult.Success).data
        rateRepo.addRateEntry(
            rateChartId = bufChart.rateChartId,
            entryMode = RateEntryMode.EXACT,
            fatRaw = "6.5",
            snfRaw = "9.0",
            fatMinRaw = "",
            fatMaxRaw = "",
            snfMinRaw = "",
            snfMaxRaw = "",
            rateRaw = "58.00",
            effectiveFrom = "2026-01-01",
            remarks = null,
            status = RateEntryStatus.ACTIVE
        )
        rateRepo.activateRateChart(bufChart.rateChartId)
        val colRes = collectionRepo.saveCollection(
            customerId = custB.customerId,
            collectionDate = today,
            session = CollectionSession.MORNING,
            milkType = MilkType.BUFFALO,
            liters = 8.0,
            fat = 6.5,
            snf = 9.0
        )
        assertTrue(colRes is CollectionResult.Success)

        val blockedDelete = customerRepo.softDeleteCustomer(custB.customerId, "Testing dependency guard")
        assertTrue(blockedDelete is CustomerResult.Failure)
        assertEquals(CustomerError.CANNOT_DELETE_HAS_DEPENDENCIES, (blockedDelete as CustomerResult.Failure).error)

        // Soft-delete Customer A (empty reason rejected, valid reason moves to recycle bin)
        val missingReason = customerRepo.softDeleteCustomer(custA.customerId, "   ")
        assertEquals(CustomerError.REASON_REQUIRED, (missingReason as CustomerResult.Failure).error)

        val softDelRes = customerRepo.softDeleteCustomer(custA.customerId, "Duplicate entry created by mistake")
        assertTrue(softDelRes is CustomerResult.Success)

        val binItems = recycleBinRepo.observeActiveItems(RecycleBinCategory.ALL, "").first()
        assertEquals(1, binItems.size)
        val binItem = binItems[0]
        assertEquals(custA.customerId, binItem.originalRecordId)
        assertEquals("Omkar Patil", binItem.deletedBy)
        assertEquals("Duplicate entry created by mistake", binItem.deletionReason)

        // Customer A excluded from active observation
        val activeCustomers = customerRepo.observeActiveCustomersForCollection().first()
        assertFalse(activeCustomers.any { it.customerId == custA.customerId })

        // Restore Customer A from Recycle Bin
        val restoreRes = recycleBinRepo.restoreRecord(binItem.recycleId)
        assertTrue(restoreRes is RecycleBinResult.Success)
        val restoredCustomer = customerRepo.getCustomerById(custA.customerId)
        assertNotNull(restoredCustomer)
        assertEquals(0, database.recycleBinDao().observeActiveCount().first())

        // Soft-delete Customer A again and permanently delete
        assertTrue(customerRepo.softDeleteCustomer(custA.customerId, "Confirmed unused") is CustomerResult.Success)
        val binItem2 = recycleBinRepo.observeActiveItems(RecycleBinCategory.CUSTOMER, "Ramesh").first().single()
        val permRes = recycleBinRepo.permanentDeleteRecord(binItem2.recycleId)
        assertTrue(permRes is RecycleBinResult.Success)
        assertNull(customerRepo.getCustomerById(custA.customerId))
        assertEquals(RecycleBinStatus.PERMANENTLY_DELETED.name, database.recycleBinDao().getById(binItem2.recycleId)?.status)

        // Verify immutable audit trail preserved even after permanent delete
        val audits = auditRepo.observeAudits(AuditFilterQuery()).first()
        assertTrue(audits.any { it.actionType == AuditActionType.CUSTOMER_CREATED.name && it.recordId == custA.customerId.toString() })
        assertTrue(audits.any { it.actionType == AuditActionType.CUSTOMER_DELETED.name && it.recordId == custA.customerId.toString() })
        assertTrue(audits.any { it.actionType == AuditActionType.RECORD_RESTORED_FROM_RECYCLE_BIN.name })
        assertTrue(audits.any { it.actionType == AuditActionType.RECORD_PERMANENTLY_DELETED.name })
        assertTrue(audits.all { it.performedBy == "Omkar Patil" })
    }

    @Test
    fun pending_collection_soft_deletes_and_confirmed_collection_reverses_and_corrects_safely() = runBlocking {
        val customer = (customerRepo.createCustomer(
            customerName = "Ganesh More",
            mobileNumber = "9766554433",
            village = "Islampur",
            fullAddress = null,
            milkType = MilkType.COW,
            accountStartDate = "2026-03-01",
            status = CustomerStatus.ACTIVE,
            remarks = null
        ) as CustomerResult.Success).data

        val today = DateTimeFormatterUtil.todayIsoDate()

        // 1. No active rate chart yet -> save blocked with RATE_NOT_AVAILABLE; insert legacy PENDING row for soft-delete/restore check
        val blockedPending = collectionRepo.saveCollection(
            customerId = customer.customerId,
            collectionDate = today,
            session = CollectionSession.EVENING,
            milkType = MilkType.COW,
            liters = 10.0,
            fat = 4.2,
            snf = 8.6
        )
        assertEquals(CollectionResult.Failure(CollectionError.RATE_NOT_AVAILABLE), blockedPending)
        val pendingColId = database.milkCollectionDao().insert(
            com.omkar.dairy.data.entity.MilkCollectionEntity(
                customerId = customer.customerId,
                customerCodeSnapshot = customer.customerCode,
                customerNameSnapshot = customer.customerName,
                mobileNumberSnapshot = customer.mobileNumber,
                collectionDate = today,
                session = CollectionSession.EVENING.name,
                milkType = MilkType.COW.name,
                liters = 10.0,
                fat = 4.2,
                snf = 8.6,
                rateStatus = RateStatus.PENDING.name,
                pendingReason = "NO_ACTIVE_CHART",
                createdAt = System.currentTimeMillis(),
                modifiedAt = System.currentTimeMillis()
            )
        )
        val pendingCol = collectionRepo.getCollectionById(pendingColId)!!
        assertEquals(RateStatus.PENDING, pendingCol.rateStatus)

        assertTrue(collectionRepo.softDeletePendingCollection(pendingCol.collectionId, "Entered wrong shift") is CollectionResult.Success)
        val binCol = recycleBinRepo.observeActiveItems(RecycleBinCategory.MILK_COLLECTION, "").first().single()
        assertTrue(recycleBinRepo.restoreRecord(binCol.recycleId) is RecycleBinResult.Success)
        assertNotNull(collectionRepo.getCollectionById(pendingCol.collectionId))

        // 2. Create and activate Cow Rate Chart -> save confirmed CALCULATED morning collection
        val chart = (rateRepo.createRateChart("Cow Standard", MilkType.COW, "2026-01-01", null, null) as RateResult.Success).data
        assertTrue(
            rateRepo.addRateEntry(
                rateChartId = chart.rateChartId,
                entryMode = RateEntryMode.EXACT,
                fatRaw = "4.2",
                snfRaw = "8.6",
                fatMinRaw = "",
                fatMaxRaw = "",
                snfMinRaw = "",
                snfMaxRaw = "",
                rateRaw = "40.00",
                effectiveFrom = "2026-01-01",
                remarks = null,
                status = RateEntryStatus.ACTIVE
            ) is RateResult.Success
        )
        assertTrue(rateRepo.activateRateChart(chart.rateChartId) is RateResult.Success)

        val confirmedCol = (collectionRepo.saveCollection(
            customerId = customer.customerId,
            collectionDate = today,
            session = CollectionSession.MORNING,
            milkType = MilkType.COW,
            liters = 10.0,
            fat = 4.2,
            snf = 8.6
        ) as CollectionResult.Success).data
        assertEquals(RateStatus.CALCULATED, confirmedCol.rateStatus)
        assertEquals("400.00", confirmedCol.totalAmount?.toPlainString())

        // Confirmed collection CANNOT be soft-deleted
        val delConfirmed = collectionRepo.softDeletePendingCollection(confirmedCol.collectionId, "Try delete")
        assertTrue(delConfirmed is CollectionResult.Failure)
        assertEquals(CollectionError.CANNOT_DELETE_CONFIRMED_COLLECTION, (delConfirmed as CollectionResult.Failure).error)

        // Reverse and enter corrected liters = 12.5 -> 500.00
        val revRes = collectionRepo.reverseOrCorrectCollection(
            collectionId = confirmedCol.collectionId,
            reason = "Scale reading was 12.5L",
            correctedLiters = 12.5,
            correctedFat = 4.2,
            correctedSnf = 8.6
        )
        assertTrue(revRes is CollectionResult.Success)
        val correctedCol = (revRes as CollectionResult.Success).data
        assertEquals(confirmedCol.collectionId, correctedCol.correctedFromId)
        assertEquals(12.5, correctedCol.liters, 0.001)
        assertEquals("500.00", correctedCol.totalAmount?.toPlainString())

        val reloadedOriginal = collectionRepo.getCollectionById(confirmedCol.collectionId)!!
        assertTrue(reloadedOriginal.isReversed)
        assertEquals("Scale reading was 12.5L", reloadedOriginal.reversedReason)

        // Double reversal blocked
        val doubleRev = collectionRepo.reverseOrCorrectCollection(confirmedCol.collectionId, "Again", null, null, null)
        assertEquals(CollectionError.ALREADY_REVERSED, (doubleRev as CollectionResult.Failure).error)

        // Ledger has original (REVERSED), REVERSAL debit 400.00, and new corrected MILK_EARNING credit 500.00
        val ledgerRows = database.customerLedgerDao().observeTransactionsForCustomer(customer.customerId).first()
        assertEquals(3, ledgerRows.size)
        assertTrue(ledgerRows.any { it.sourceId == confirmedCol.collectionId && it.status == "REVERSED" })
        assertTrue(ledgerRows.any { it.transactionType == "REVERSAL" && it.debitAmount == "400.00" })
        assertTrue(ledgerRows.any { it.sourceId == correctedCol.collectionId && it.creditAmount == "500.00" && it.status == "POSTED" })

        val revAudits = auditRepo.observeAudits(
            AuditFilterQuery(
                moduleFilter = AuditModule.MILK_COLLECTION,
                actionFilter = AuditActionType.MILK_COLLECTION_CORRECTED_OR_REVERSED
            )
        ).first()
        assertEquals(1, revAudits.size)
    }

    @Test
    fun rate_chart_soft_delete_and_settings_audit_enforce_safety_rules() = runBlocking {
        val draftChart = (rateRepo.createRateChart("Draft Cow", MilkType.COW, "2026-04-01", null, null) as RateResult.Success).data
        rateRepo.addRateEntry(
            rateChartId = draftChart.rateChartId,
            entryMode = RateEntryMode.EXACT,
            fatRaw = "4.0",
            snfRaw = "8.5",
            fatMinRaw = "",
            fatMaxRaw = "",
            snfMinRaw = "",
            snfMaxRaw = "",
            rateRaw = "36.00",
            effectiveFrom = "2026-04-01",
            remarks = null,
            status = RateEntryStatus.ACTIVE
        )

        // Activate -> cannot delete ACTIVE chart
        assertTrue(rateRepo.activateRateChart(draftChart.rateChartId) is RateResult.Success)
        val delActive = rateRepo.softDeleteUnusedChart(draftChart.rateChartId, "Remove active")
        assertEquals(RateError.CANNOT_DELETE_USED_OR_ACTIVE_CHART, (delActive as RateResult.Failure).error)

        // Deactivate (never used in collections -> INACTIVE) -> soft-delete succeeds
        assertTrue(rateRepo.deactivateRateChart(draftChart.rateChartId) is RateResult.Success)
        assertTrue(rateRepo.softDeleteUnusedChart(draftChart.rateChartId, "Replaced by Q2 chart") is RateResult.Success)
        assertEquals(1, recycleBinRepo.observeActiveItems(RecycleBinCategory.RATE_CHART, "").first().size)

        // Settings update creates audit + sync entry
        settingsRepo.updateCollectionRules(
            allowFutureCollectionDate = true,
            minFatLimit = 2.5,
            maxFatLimit = 10.0,
            minSnfLimit = 7.0,
            maxSnfLimit = 11.0
        )
        settingsRepo.updateLanguage(AppLanguage.ENGLISH)
        val settingsAudits = auditRepo.observeAudits(
            AuditFilterQuery(
                moduleFilter = AuditModule.SETTINGS,
                actionFilter = AuditActionType.IMPORTANT_SETTINGS_UPDATED
            )
        ).first()
        assertEquals(2, settingsAudits.size)
    }

    @Test
    fun sync_queue_coalescing_retry_and_conflict_resolution_protect_financial_records() = runBlocking {
        // 1. Create and immediately update customer -> coalesced into a single active CREATE queue row
        val cust = (customerRepo.createCustomer(
            customerName = "Vijay Desai",
            mobileNumber = "9000112233",
            village = "Kasegaon",
            fullAddress = null,
            milkType = MilkType.COW,
            accountStartDate = "2026-03-01",
            status = CustomerStatus.ACTIVE,
            remarks = null
        ) as CustomerResult.Success).data
        customerRepo.updateCustomer(
            customerId = cust.customerId,
            customerName = "Vijay S Desai",
            mobileNumber = "9000112233",
            village = "Kasegaon Updated",
            fullAddress = null,
            milkType = MilkType.COW,
            accountStartDate = "2026-03-01",
            status = CustomerStatus.ACTIVE,
            remarks = null
        )

        val customerQueueRows = database.syncQueueDao().getPendingOrFailedItems()
            .filter { it.entityType == SyncEntityType.CUSTOMER.name && it.localRecordId == cust.customerId.toString() }
        assertEquals(1, customerQueueRows.size)
        assertEquals("CREATE", customerQueueRows[0].operationType)

        // 2. Simulate FAILED item -> retry resets to PENDING (sync attempt with no signed-in user returns AuthRequired after marking PENDING)
        database.syncQueueDao().update(customerQueueRows[0].copy(status = SyncRecordStatus.FAILED.name, lastError = "Timeout"))
        syncRepo.retryFailedSync()
        assertEquals(SyncRecordStatus.PENDING.name, database.syncQueueDao().getById(customerQueueRows[0].queueId)?.status)

        // 3. Non-financial CUSTOMER conflict: USE_REMOTE applies remote payload cleanly
        val custConflictId = database.syncQueueDao().insert(
            SyncQueueEntity(
                operationId = "OP_CONFLICT_CUST_1",
                entityType = SyncEntityType.CUSTOMER.name,
                localRecordId = cust.customerId.toString(),
                syncUuid = "CUST_${cust.customerId}",
                operationType = "UPDATE",
                payloadJson = """{"customerName":"Vijay S Desai","village":"Kasegaon Updated"}""",
                recordVersion = 2,
                clientUpdatedAt = 1_700_000_005_000L,
                isFinancialProtected = false,
                status = SyncRecordStatus.CONFLICT.name,
                conflictLocalJson = """{"customerName":"Vijay S Desai","village":"Kasegaon Updated"}""",
                conflictRemoteJson = """{"customerName":"Vijay Cloud","village":"Pune"}""",
                conflictRemoteVersion = 3,
                conflictRemoteUpdatedAt = 1_700_000_006_000L,
                conflictDetectedAt = 1_700_000_007_000L,
                createdAt = 1_700_000_005_000L,
                updatedAt = 1_700_000_007_000L
            )
        )
        assertTrue(conflictService.resolveConflict(custConflictId, ConflictResolutionChoice.USE_REMOTE, "Cloud profile newer").isSuccess)
        val afterRemote = customerRepo.getCustomerById(cust.customerId)!!
        assertEquals("Vijay Cloud", afterRemote.customerName)
        assertEquals("Pune", afterRemote.village)

        // 4. Financial-protected MILK_COLLECTION conflict: USE_REMOTE must be blocked, CREATE_CORRECTION_OR_REVERSAL succeeds
        val colConflictId = database.syncQueueDao().insert(
            SyncQueueEntity(
                operationId = "OP_CONFLICT_COL_1",
                entityType = SyncEntityType.MILK_COLLECTION.name,
                localRecordId = "999",
                syncUuid = "COL_999",
                operationType = "UPDATE",
                payloadJson = """{"collectionId":999,"totalAmount":"500.00"}""",
                recordVersion = 2,
                clientUpdatedAt = 1_700_000_010_000L,
                isFinancialProtected = true,
                status = SyncRecordStatus.CONFLICT.name,
                conflictLocalJson = """{"totalAmount":"500.00"}""",
                conflictRemoteJson = """{"totalAmount":"450.00"}""",
                conflictRemoteVersion = 4,
                conflictRemoteUpdatedAt = 1_700_000_011_000L,
                conflictDetectedAt = 1_700_000_012_000L,
                createdAt = 1_700_000_010_000L,
                updatedAt = 1_700_000_012_000L
            )
        )
        val blockedRemote = conflictService.resolveConflict(colConflictId, ConflictResolutionChoice.USE_REMOTE, "Try blind overwrite")
        assertTrue(blockedRemote.isFailure)

        val safeResolution = conflictService.resolveConflict(colConflictId, ConflictResolutionChoice.CREATE_CORRECTION_OR_REVERSAL, "Verified local slip")
        assertTrue(safeResolution.isSuccess)
        assertEquals(SyncRecordStatus.SYNCED.name, database.syncQueueDao().getById(colConflictId)?.status)

        val conflictAudits = auditRepo.observeAudits(
            AuditFilterQuery(
                moduleFilter = AuditModule.SYNC,
                actionFilter = AuditActionType.CONFLICT_RESOLVED
            )
        ).first()
        assertEquals(2, conflictAudits.size)
    }

    @Test
    fun phase9_compose_screens_render_key_controls_cleanly() {
        val auditVm = AuditViewModel(auditRepo)
        composeRule.setContent {
            ProvideAppLocale(AppLanguage.ENGLISH) {
                OmkarDairyTheme(themeMode = ThemeMode.LIGHT, language = AppLanguage.ENGLISH) {
                    AuditHistoryScreen(viewModel = auditVm, onBack = {})
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("audit_history_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("audit_search_input").assertIsDisplayed()
    }

    @Test
    fun phase9_recycle_bin_screen_renders_cleanly() {
        val binVm = RecycleBinViewModel(recycleBinRepo)

        composeRule.setContent {
            ProvideAppLocale(AppLanguage.MARATHI) {
                OmkarDairyTheme(themeMode = ThemeMode.LIGHT, language = AppLanguage.MARATHI) {
                    RecycleBinScreen(viewModel = binVm, onBack = {})
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("recycle_bin_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("recycle_bin_search_input").assertIsDisplayed()
    }

    @Test
    fun phase9_sync_status_screen_renders_cleanly() {
        val syncVm = SyncViewModel(syncRepo)

        composeRule.setContent {
            ProvideAppLocale(AppLanguage.ENGLISH) {
                OmkarDairyTheme(themeMode = ThemeMode.LIGHT, language = AppLanguage.ENGLISH) {
                    SyncStatusScreen(viewModel = syncVm, languageCode = "en", onBack = {})
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sync_status_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("sync_connect_google_button").assertIsDisplayed()
        composeRule.onNodeWithTag("sync_status_screen").performScrollToNode(hasTestTag("sync_now_button"))
        composeRule.onNodeWithTag("sync_auto_toggle").assertIsDisplayed()
        composeRule.onNodeWithTag("sync_now_button").assertIsDisplayed()
    }
}

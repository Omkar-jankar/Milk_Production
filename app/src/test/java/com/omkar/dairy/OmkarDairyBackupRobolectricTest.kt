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
import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import com.omkar.dairy.data.backup.BackupPreferences
import com.omkar.dairy.data.backup.BackupScheduler
import com.omkar.dairy.data.backup.BackupSnapshotSerializer
import com.omkar.dairy.data.backup.FirebaseBackupService
import com.omkar.dairy.data.backup.GoogleDriveBackupService
import com.omkar.dairy.data.backup.LocalBackupService
import com.omkar.dairy.data.entity.AppSettingsEntity
import com.omkar.dairy.data.entity.CustomerAdvanceEntity
import com.omkar.dairy.data.entity.CustomerEntity
import com.omkar.dairy.data.entity.CustomerLedgerTransactionEntity
import com.omkar.dairy.data.entity.CustomerSequenceEntity
import com.omkar.dairy.data.entity.DairyProfileEntity
import com.omkar.dairy.data.entity.MilkCollectionEntity
import com.omkar.dairy.data.entity.OwnerEntity
import com.omkar.dairy.data.entity.RateChartEntity
import com.omkar.dairy.data.entity.RateEntryEntity
import com.omkar.dairy.data.entity.ReceiptEntity
import com.omkar.dairy.data.entity.ReceiptSequenceEntity
import com.omkar.dairy.data.local.KeystoreCryptoManager
import com.omkar.dairy.data.local.OmkarDairyDatabase
import com.omkar.dairy.data.repository.BackupRepositoryImpl
import com.omkar.dairy.domain.model.AppLanguage
import com.omkar.dairy.domain.model.BackupError
import com.omkar.dairy.domain.model.BackupFrequency
import com.omkar.dairy.domain.model.BackupLocation
import com.omkar.dairy.domain.model.BackupResult
import com.omkar.dairy.domain.model.BackupStatus
import com.omkar.dairy.domain.model.BackupType
import com.omkar.dairy.domain.model.ThemeMode
import com.omkar.dairy.presentation.backup.BackupDashboardScreen
import com.omkar.dairy.presentation.backup.BackupHistoryScreen
import com.omkar.dairy.presentation.backup.BackupRestoreScreen
import com.omkar.dairy.presentation.backup.BackupSettingsScreen
import com.omkar.dairy.presentation.backup.BackupViewModel
import com.omkar.dairy.presentation.components.ProvideAppLocale
import com.omkar.dairy.presentation.theme.OmkarDairyTheme
import com.omkar.dairy.utils.ConnectivityMonitor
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
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class OmkarDairyBackupRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var database: OmkarDairyDatabase
    private lateinit var cryptoManager: KeystoreCryptoManager
    private lateinit var backupPreferences: BackupPreferences
    private lateinit var localBackupService: LocalBackupService
    private lateinit var repository: BackupRepositoryImpl
    private lateinit var connectivityMonitor: ConnectivityMonitor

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
        cryptoManager = KeystoreCryptoManager()
        backupPreferences = BackupPreferences(context, cryptoManager)
        localBackupService = LocalBackupService(context)
        connectivityMonitor = ConnectivityMonitor(context)
        repository = BackupRepositoryImpl(
            context = context,
            database = database,
            backupPreferences = backupPreferences,
            localBackupService = localBackupService,
            googleDriveBackupService = GoogleDriveBackupService(context),
            firebaseBackupService = FirebaseBackupService(context),
            connectivityMonitor = connectivityMonitor
        )
        localBackupService.getInternalBackupDir().listFiles()?.forEach { it.delete() }
    }

    @After
    fun tearDown() {
        database.close()
        localBackupService.getInternalBackupDir().listFiles()?.forEach { it.delete() }
    }

    private suspend fun seedRepresentativeData() {
        val now = 1_700_000_000_000L
        database.ownerDao().insertOwner(
            OwnerEntity(
                ownerId = 1L,
                ownerName = "Omkar Patil",
                mobileNumber = "9822001122",
                email = "omkar@dairy.in",
                passwordHash = "h",
                recoveryKeyHash = "rkh",
                createdAt = now,
                updatedAt = now
            )
        )
        database.dairyProfileDao().upsertDairyProfile(
            DairyProfileEntity(
                dairyId = 1L,
                ownerId = 1L,
                dairyName = "Omkar Dudh Sankalan",
                dairyCode = "OMK01",
                ownerName = "Omkar Patil",
                mobileNumber = "9822001122",
                address = "Main Road, Islampur",
                village = "Islampur",
                taluka = "Walwa",
                district = "Sangli",
                state = "Maharashtra",
                logoPath = null,
                createdAt = now,
                updatedAt = now
            )
        )
        database.appSettingsDao().upsertSettings(
            AppSettingsEntity(settingId = 1L, createdAt = now, updatedAt = now)
        )
        database.customerDao().upsertSequence(CustomerSequenceEntity(seqId = 1L, lastNumber = 1L))
        database.customerDao().insertCustomer(
            CustomerEntity(
                customerId = 11L,
                customerCode = "C001",
                customerName = "Suresh Kadam",
                mobileNumber = "9876501234",
                normalizedMobileNumber = "9876501234",
                village = "Ashta",
                milkType = "COW",
                accountStartDate = "2026-01-01",
                status = "ACTIVE",
                createdAt = now,
                updatedAt = now
            )
        )
        database.rateChartDao().insertChart(
            RateChartEntity(
                rateChartId = 2L,
                chartName = "Cow Active Chart",
                milkType = "COW",
                effectiveFrom = "2026-01-01",
                chartVersion = 1,
                status = "ACTIVE",
                createdBy = "Omkar Patil",
                updatedBy = "Omkar Patil",
                createdAt = now,
                updatedAt = now
            )
        )
        database.rateEntryDao().insertEntries(
            listOf(
                RateEntryEntity(
                    rateEntryId = 20L,
                    rateChartId = 2L,
                    milkType = "COW",
                    entryMode = "EXACT",
                    fatValue = "4.2",
                    snfValue = "8.6",
                    ratePerLiter = "38.00",
                    effectiveFrom = "2026-01-01",
                    status = "ACTIVE",
                    createdBy = "Omkar Patil",
                    updatedBy = "Omkar Patil",
                    createdAt = now,
                    updatedAt = now
                )
            )
        )
        database.milkCollectionDao().insert(
            MilkCollectionEntity(
                collectionId = 101L,
                customerId = 11L,
                customerCodeSnapshot = "C001",
                customerNameSnapshot = "Suresh Kadam",
                mobileNumberSnapshot = "9876501234",
                collectionDate = "2026-03-01",
                session = "MORNING",
                milkType = "COW",
                liters = 15.0,
                fat = 4.2,
                snf = 8.6,
                ratePerLiter = "38.00",
                totalAmount = "570.00",
                rateStatus = "CALCULATED",
                rateSourceId = "CHART:2",
                createdAt = now + 1000L,
                modifiedAt = now + 1000L
            )
        )
        database.customerLedgerDao().insert(
            CustomerLedgerTransactionEntity(
                transactionId = 201L,
                customerId = 11L,
                transactionDate = "2026-03-01",
                transactionType = "MILK_EARNING",
                creditAmount = "570.00",
                debitAmount = "0.00",
                description = "Morning Cow Milk",
                sourceType = "MILK_COLLECTION",
                sourceId = 101L,
                createdAt = now + 1000L,
                updatedAt = now + 1000L
            )
        )
        database.customerAdvanceDao().insert(
            CustomerAdvanceEntity(
                advanceId = 301L,
                customerId = 11L,
                advanceDate = "2026-03-01",
                originalAmount = "200.00",
                remainingAmount = "200.00",
                purpose = "Feed",
                paymentMode = "CASH",
                status = "ACTIVE",
                createdAt = now + 2000L,
                updatedAt = now + 2000L
            )
        )
        database.receiptSequenceDao().upsert(ReceiptSequenceEntity("COL", 1L))
        database.receiptDao().insert(
            ReceiptEntity(
                receiptId = 401L,
                receiptNumber = "COL-2026-0001",
                receiptType = "MILK_COLLECTION",
                customerId = 11L,
                sourceTransactionId = 101L,
                amountText = "570.00",
                rateStatusSnapshot = "CALCULATED",
                generatedAt = now + 3000L,
                fileName = "col_401.pdf",
                status = "GENERATED"
            )
        )
    }

    @Test
    fun migration_7_to_8_preserves_existing_records_and_creates_backups_table() {
        val dbFile = context.getDatabasePath("migration_v7_test.db")
        if (dbFile.exists()) dbFile.delete()

        val v7Callback = object : SupportSQLiteOpenHelper.Callback(7) {
            override fun onCreate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS owners (ownerId INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, ownerName TEXT NOT NULL, mobileNumber TEXT NOT NULL, email TEXT, passwordHash TEXT NOT NULL, recoveryKeyHash TEXT NOT NULL, createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL)"
                )
                db.execSQL(
                    "INSERT INTO owners (ownerId, ownerName, mobileNumber, email, passwordHash, recoveryKeyHash, createdAt, updatedAt) VALUES (1, 'Legacy Owner', '9999999999', NULL, 'ph', 'rkh', 1000, 1000)"
                )
            }
            override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbFile.name)
                .callback(v7Callback)
                .build()
        )
        helper.writableDatabase.close()
        helper.close()

        val reopenHelper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbFile.name)
                .callback(object : SupportSQLiteOpenHelper.Callback(8) {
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
        upgraded.query("SELECT ownerName FROM owners WHERE ownerId = 1").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("Legacy Owner", c.getString(0))
        }
        upgraded.query("SELECT name FROM sqlite_master WHERE type='table' AND name='backups'").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("backups", c.getString(0))
        }
        reopenHelper.close()
        dbFile.delete()
    }

    @Test
    fun full_export_encrypt_wipe_restore_preserves_keys_creates_safety_backup_and_blocks_duplicates() = runBlocking {
        seedRepresentativeData()
        val passphrase = "OmkarDairySafePass#2026"
        assertTrue(repository.saveRecoveryPassphrase(passphrase, "Dairy year") is BackupResult.Success)

        val backupRes = repository.createLocalBackup(BackupType.MANUAL)
        assertTrue(backupRes is BackupResult.Success)
        val record = (backupRes as BackupResult.Success).data
        assertEquals(BackupLocation.LOCAL, record.location)
        assertEquals(BackupStatus.SUCCESSFUL, record.status)
        assertNotNull(record.localUriOrPath)
        val archiveFile = File(record.localUriOrPath!!)
        assertTrue(archiveFile.exists())

        val encryptedBytes = archiveFile.readBytes()
        assertFalse(String(encryptedBytes, Charsets.UTF_8).contains("Suresh Kadam"))

        // Mutate live database to simulate accidental loss/change before restore (respecting child-before-parent FKs)
        val sqlDb = database.openHelper.writableDatabase
        sqlDb.execSQL("DELETE FROM receipts")
        sqlDb.execSQL("DELETE FROM customer_advances")
        sqlDb.execSQL("DELETE FROM customer_ledger_transactions")
        sqlDb.execSQL("DELETE FROM milk_collections")
        sqlDb.execSQL("DELETE FROM customers")
        assertNull(database.customerDao().getCustomerById(11L))

        // Execute atomic restore
        val restoreRes = repository.restoreFromBackupBytes(
            rawBytes = encryptedBytes,
            sourceLocation = BackupLocation.LOCAL,
            sourceFileName = record.fileName,
            passphrase = passphrase,
            allowDuplicateRestore = false
        )
        assertTrue("Restore failed: $restoreRes", restoreRes is BackupResult.Success)
        val summary = (restoreRes as BackupResult.Success).data
        assertNotNull(summary.safetyBackupId)
        assertTrue(summary.totalRecordsRestored >= 9)

        // Verify ALL restored records match original PKs, FKs, codes, and receipt numbers
        val restoredCustomer = database.customerDao().getCustomerById(11L)
        assertNotNull(restoredCustomer)
        assertEquals("C001", restoredCustomer!!.customerCode)
        assertEquals("Suresh Kadam", restoredCustomer.customerName)

        val restoredCollection = database.milkCollectionDao().getById(101L)
        assertNotNull(restoredCollection)
        assertEquals(15.0, restoredCollection!!.liters, 0.001)
        assertEquals("570.00", restoredCollection.totalAmount)
        assertEquals("CHART:2", restoredCollection.rateSourceId)

        val restoredReceipt = database.receiptDao().getById(401L)
        assertNotNull(restoredReceipt)
        assertEquals("COL-2026-0001", restoredReceipt!!.receiptNumber)

        // Verify PRE_RESTORE_SAFETY backup record exists in BackupDao and file exists on disk
        val allHistory = database.backupDao().observeAllBackups().first()
        val safetyRecord = allHistory.firstOrNull { it.backupType == BackupType.PRE_RESTORE_SAFETY.name }
        assertNotNull(safetyRecord)
        assertEquals(BackupStatus.SUCCESSFUL.name, safetyRecord!!.status)
        assertTrue(File(safetyRecord.localUriOrPath!!).exists())

        // Verify duplicate restore guard rejects second restore unless explicitly overridden
        val dupRes = repository.restoreFromBackupBytes(
            rawBytes = encryptedBytes,
            sourceLocation = BackupLocation.LOCAL,
            sourceFileName = record.fileName,
            passphrase = passphrase,
            allowDuplicateRestore = false
        )
        assertTrue(dupRes is BackupResult.Error)
        assertEquals(BackupError.DUPLICATE_RESTORE, (dupRes as BackupResult.Error).error)

        val overrideRes = repository.restoreFromBackupBytes(
            rawBytes = encryptedBytes,
            sourceLocation = BackupLocation.LOCAL,
            sourceFileName = record.fileName,
            passphrase = passphrase,
            allowDuplicateRestore = true
        )
        assertTrue(overrideRes is BackupResult.Success)
    }

    @Test
    fun restore_rollback_keeps_existing_database_untouched_on_sql_failure() = runBlocking {
        seedRepresentativeData()
        val snapshot = BackupSnapshotSerializer.exportSnapshot(database, System.currentTimeMillis())
        val parsed = (BackupSnapshotSerializer.parseAndValidateSnapshot(snapshot.jsonString) as BackupResult.Success).data

        // Corrupt a row's NOT NULL column inside parsed snapshot AFTER validation so SQLite insert aborts mid-transaction
        val corruptedTables = parsed.tables.toMutableMap()
        val badRows = corruptedTables["milk_collections"].orEmpty().map { row ->
            org.json.JSONObject(row.toString()).apply { remove("collectionDate") }
        }
        corruptedTables["milk_collections"] = badRows
        val faultySnapshot = parsed.copy(tables = corruptedTables)

        val atomicRes = BackupSnapshotSerializer.restoreSnapshotAtomically(database, faultySnapshot)
        assertTrue(atomicRes is BackupResult.Error)
        assertEquals(BackupError.INTEGRITY_FAILED, (atomicRes as BackupResult.Error).error)

        // Existing data MUST remain 100% intact because transaction rolled back
        assertNotNull(database.customerDao().getCustomerById(11L))
        assertNotNull(database.milkCollectionDao().getById(101L))
        assertNotNull(database.receiptDao().getById(401L))
    }

    @Test
    fun offline_cloud_backup_records_pending_status_and_preserves_local_archive() = runBlocking {
        seedRepresentativeData()
        repository.saveRecoveryPassphrase("OfflinePass#99", null)

        val fbRes = repository.backupToFirebase(BackupType.MANUAL)
        assertTrue(fbRes is BackupResult.Error)
        assertEquals(BackupError.NETWORK_UNAVAILABLE, (fbRes as BackupResult.Error).error)

        val driveRes = repository.backupToGoogleDrive("dummy_token", BackupType.MANUAL)
        assertTrue(driveRes is BackupResult.Error)
        assertEquals(BackupError.NETWORK_UNAVAILABLE, (driveRes as BackupResult.Error).error)

        val pending = database.backupDao().observePendingBackups().first()
        assertEquals(2, pending.size)
        assertTrue(pending.all { it.status == BackupStatus.PENDING.name })
        assertTrue(pending.all { !it.localUriOrPath.isNullOrBlank() && File(it.localUriOrPath).exists() })
    }

    @Test
    fun workmanager_schedules_all_frequencies_with_constraints_without_duplicates() {
        val wm = WorkManager.getInstance(context)

        BackupScheduler.applySchedule(
            context = context,
            autoBackupEnabled = true,
            frequency = BackupFrequency.DAILY,
            wifiOnly = true,
            requiresCloudNetwork = true
        )
        var infos = wm.getWorkInfosForUniqueWork(BackupScheduler.AUTO_BACKUP_WORK_NAME).get()
        assertEquals(1, infos.size)
        assertEquals(WorkInfo.State.ENQUEUED, infos[0].state)
        assertEquals(NetworkType.UNMETERED, infos[0].constraints.requiredNetworkType)
        assertTrue(infos[0].constraints.requiresBatteryNotLow())

        BackupScheduler.applySchedule(
            context = context,
            autoBackupEnabled = true,
            frequency = BackupFrequency.EVERY_10_DAYS,
            wifiOnly = false,
            requiresCloudNetwork = true
        )
        infos = wm.getWorkInfosForUniqueWork(BackupScheduler.AUTO_BACKUP_WORK_NAME).get()
        assertEquals(1, infos.size)
        assertEquals(NetworkType.CONNECTED, infos[0].constraints.requiredNetworkType)

        BackupScheduler.applySchedule(
            context = context,
            autoBackupEnabled = true,
            frequency = BackupFrequency.MONTHLY,
            wifiOnly = false,
            requiresCloudNetwork = false
        )
        infos = wm.getWorkInfosForUniqueWork(BackupScheduler.AUTO_BACKUP_WORK_NAME).get()
        assertEquals(1, infos.size)
        assertEquals(NetworkType.NOT_REQUIRED, infos[0].constraints.requiredNetworkType)

        BackupScheduler.applySchedule(
            context = context,
            autoBackupEnabled = true,
            frequency = BackupFrequency.YEARLY,
            wifiOnly = true,
            requiresCloudNetwork = true
        )
        infos = wm.getWorkInfosForUniqueWork(BackupScheduler.AUTO_BACKUP_WORK_NAME).get()
        assertEquals(1, infos.size)

        BackupScheduler.applySchedule(
            context = context,
            autoBackupEnabled = true,
            frequency = BackupFrequency.MANUAL_ONLY,
            wifiOnly = true,
            requiresCloudNetwork = true
        )
        infos = wm.getWorkInfosForUniqueWork(BackupScheduler.AUTO_BACKUP_WORK_NAME).get()
        assertTrue(infos.isEmpty() || infos[0].state == WorkInfo.State.CANCELLED)
    }

    @Test
    fun backup_screens_render_key_controls_and_status_cards() {
        val viewModel = BackupViewModel(repository, connectivityMonitor)

        composeRule.setContent {
            ProvideAppLocale(AppLanguage.ENGLISH) {
                OmkarDairyTheme(themeMode = ThemeMode.LIGHT, language = AppLanguage.ENGLISH) {
                    BackupDashboardScreen(
                        viewModel = viewModel,
                        languageCode = "en",
                        onBack = {},
                        onOpenRestore = {},
                        onOpenHistory = {},
                        onOpenSettings = {}
                    )
                }
            }
        }
        composeRule.onNodeWithTag("backup_status_summary_card").assertIsDisplayed()
        composeRule.onNodeWithTag("backup_dashboard_screen")
            .performScrollToNode(hasTestTag("backup_now_button"))
        composeRule.onNodeWithTag("backup_now_button").assertIsDisplayed()
        composeRule.onNodeWithTag("backup_dashboard_screen")
            .performScrollToNode(hasTestTag("backup_restore_nav_button"))
        composeRule.onNodeWithTag("backup_restore_nav_button").assertIsDisplayed()
        composeRule.onNodeWithTag("backup_dashboard_screen")
            .performScrollToNode(hasTestTag("backup_google_drive_button"))
        composeRule.onNodeWithTag("backup_google_drive_button").assertIsDisplayed()
        composeRule.onNodeWithTag("backup_dashboard_screen")
            .performScrollToNode(hasTestTag("backup_firebase_button"))
        composeRule.onNodeWithTag("backup_firebase_button").assertIsDisplayed()
        composeRule.onNodeWithTag("backup_dashboard_screen")
            .performScrollToNode(hasTestTag("backup_local_button"))
        composeRule.onNodeWithTag("backup_local_button").assertIsDisplayed()
    }

    @Test
    fun backup_settings_screen_renders_auto_and_frequency_controls() {
        val viewModel = BackupViewModel(repository, connectivityMonitor)

        composeRule.setContent {
            ProvideAppLocale(AppLanguage.MARATHI) {
                OmkarDairyTheme(themeMode = ThemeMode.LIGHT, language = AppLanguage.MARATHI) {
                    BackupSettingsScreen(
                        viewModel = viewModel,
                        languageCode = "mr",
                        onBack = {}
                    )
                }
            }
        }
        composeRule.onNodeWithTag("backup_settings_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("backup_settings_auto_switch").assertIsDisplayed()
        composeRule.onNodeWithTag("backup_freq_EVERY_10_DAYS").assertIsDisplayed()
    }

    @Test
    fun backup_history_screen_renders_filters() {
        val viewModel = BackupViewModel(repository, connectivityMonitor)

        composeRule.setContent {
            ProvideAppLocale(AppLanguage.ENGLISH) {
                OmkarDairyTheme(themeMode = ThemeMode.LIGHT, language = AppLanguage.ENGLISH) {
                    BackupHistoryScreen(
                        viewModel = viewModel,
                        languageCode = "en",
                        onBack = {}
                    )
                }
            }
        }
        composeRule.onNodeWithTag("backup_history_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("history_filter_all").assertIsDisplayed()
        composeRule.onNodeWithTag("history_filter_attention").assertIsDisplayed()
    }

    @Test
    fun backup_restore_screen_displays_saf_and_cloud_sources() {
        val viewModel = BackupViewModel(repository, connectivityMonitor)

        composeRule.setContent {
            ProvideAppLocale(AppLanguage.ENGLISH) {
                OmkarDairyTheme(themeMode = ThemeMode.LIGHT, language = AppLanguage.ENGLISH) {
                    BackupRestoreScreen(
                        viewModel = viewModel,
                        languageCode = "en",
                        onBack = {}
                    )
                }
            }
        }
        composeRule.onNodeWithTag("backup_restore_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("restore_pick_saf_file_button").assertIsDisplayed()
        composeRule.onNodeWithTag("restore_refresh_drive_button").assertIsDisplayed()
    }
}

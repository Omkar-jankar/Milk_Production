package com.omkar.dairy

import android.content.Context
import android.content.ContextWrapper
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.omkar.dairy.data.backup.BackupEncryptionService
import com.omkar.dairy.data.backup.BackupPreferences
import com.omkar.dairy.data.backup.BackupSnapshotSerializer
import com.omkar.dairy.data.backup.FirebaseBackupService
import com.omkar.dairy.data.backup.GoogleDriveBackupService
import com.omkar.dairy.data.backup.LocalBackupService
import com.omkar.dairy.data.entity.AdvanceAdjustmentEntity
import com.omkar.dairy.data.entity.AppSettingsEntity
import com.omkar.dairy.data.entity.CustomerAdvanceEntity
import com.omkar.dairy.data.entity.CustomerEntity
import com.omkar.dairy.data.entity.CustomerLedgerTransactionEntity
import com.omkar.dairy.data.entity.DairyExpenseEntity
import com.omkar.dairy.data.entity.DairyIncomeEntity
import com.omkar.dairy.data.entity.DairyProfileEntity
import com.omkar.dairy.data.entity.FeedCustomerPaymentEntity
import com.omkar.dairy.data.entity.FeedOrderEntity
import com.omkar.dairy.data.entity.FeedOrderItemEntity
import com.omkar.dairy.data.entity.FeedProductEntity
import com.omkar.dairy.data.entity.FeedPurchaseEntity
import com.omkar.dairy.data.entity.FeedPurchaseItemEntity
import com.omkar.dairy.data.entity.FeedStockMovementEntity
import com.omkar.dairy.data.entity.MilkCollectionEntity
import com.omkar.dairy.data.entity.OwnerEntity
import com.omkar.dairy.data.entity.RateChartEntity
import com.omkar.dairy.data.entity.RateEntryEntity
import com.omkar.dairy.data.entity.ReceiptEntity
import com.omkar.dairy.data.entity.SalarySlipEntity
import com.omkar.dairy.data.entity.SyncQueueEntity
import com.omkar.dairy.data.local.KeystoreCryptoManager
import com.omkar.dairy.data.local.OmkarDairyDatabase
import com.omkar.dairy.data.local.SessionPreferences
import com.omkar.dairy.data.local.SessionState
import com.omkar.dairy.data.repository.BackupRepositoryImpl
import com.omkar.dairy.data.sync.FirestoreSyncService
import com.omkar.dairy.data.sync.RemoteTenantRecord
import com.omkar.dairy.data.sync.SyncPreferences
import com.omkar.dairy.data.sync.SyncQueueEnqueuer
import com.omkar.dairy.data.sync.TenantCloudSyncTransport
import com.omkar.dairy.data.sync.TenantPushRequest
import com.omkar.dairy.data.sync.TenantPushResult
import com.omkar.dairy.data.sync.TenantRecordApplier
import com.omkar.dairy.domain.model.BackupError
import com.omkar.dairy.domain.model.BackupLocation
import com.omkar.dairy.domain.model.BackupResult
import com.omkar.dairy.domain.model.BackupScopeMode
import com.omkar.dairy.domain.model.BackupType
import com.omkar.dairy.domain.model.SessionRole
import com.omkar.dairy.domain.model.SyncEntityType
import com.omkar.dairy.domain.model.SyncRecordStatus
import com.omkar.dairy.domain.model.SyncRunResult
import com.omkar.dairy.utils.ConnectivityMonitor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetworkCapabilities
import java.io.File
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase17DDataIntegrityTest {

    private lateinit var baseContext: Context
    private lateinit var tempRoot: File
    private val activeDbs = mutableListOf<OmkarDairyDatabase>()
    private val activeScopes = mutableListOf<CoroutineScope>()

    @Before
    fun setUp() {
        baseContext = ApplicationProvider.getApplicationContext()
        tempRoot = File(baseContext.cacheDir, "phase17d_${UUID.randomUUID().toString().take(8)}").apply {
            mkdirs()
        }
        setOnline(baseContext, true)
    }

    @After
    fun tearDown() {
        activeDbs.forEach { runCatching { it.close() } }
        activeDbs.clear()
        activeScopes.forEach { it.cancel() }
        activeScopes.clear()
        tempRoot.deleteRecursively()
    }

    private data class TestNode(
        val context: Context,
        val db: OmkarDairyDatabase,
        val sessionPrefs: SessionPreferences,
        val syncPrefs: SyncPreferences,
        val backupPrefs: BackupPreferences,
        val backupRepo: BackupRepositoryImpl,
        val transport: ControllableTenantTransport,
        val syncService: FirestoreSyncService
    )

    private data class FinancialTotals(
        val cowLiters: Double,
        val cowAmount: BigDecimal,
        val buffaloLiters: Double,
        val buffaloAmount: BigDecimal,
        val totalMilkAmount: BigDecimal,
        val paymentTotal: BigDecimal,
        val advanceRemaining: BigDecimal,
        val feedPendingDue: BigDecimal,
        val incomeTotal: BigDecimal,
        val expenseTotal: BigDecimal,
        val customerOutstanding: BigDecimal,
        val netProfitLoss: BigDecimal
    )

    private fun newNode(
        label: String,
        sharedTransport: ControllableTenantTransport = ControllableTenantTransport()
    ): TestNode {
        val dir = File(tempRoot, "${label}_${UUID.randomUUID().toString().take(6)}").apply { mkdirs() }
        val isolatedCtx = object : ContextWrapper(baseContext) {
            override fun getFilesDir(): File = dir
            override fun getApplicationContext(): Context = this
        }
        val db = Room.inMemoryDatabaseBuilder(baseContext, OmkarDairyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        activeDbs.add(db)
        val crypto = KeystoreCryptoManager()
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        activeScopes.add(scope)
        val sessionDs = PreferenceDataStoreFactory.create(scope = scope) {
            File(dir, "session.preferences_pb")
        }
        val syncDs = PreferenceDataStoreFactory.create(scope = scope) {
            File(dir, "sync.preferences_pb")
        }
        val sessionPrefs = SessionPreferences(isolatedCtx, crypto, sessionDs)
        val syncPrefs = SyncPreferences(isolatedCtx, syncDs)
        val backupPrefs = BackupPreferences(isolatedCtx, crypto, sessionPrefs)
        val localBackupService = LocalBackupService(isolatedCtx)
        val connectivity = ConnectivityMonitor(baseContext)
        val backupRepo = BackupRepositoryImpl(
            context = isolatedCtx,
            database = db,
            backupPreferences = backupPrefs,
            localBackupService = localBackupService,
            googleDriveBackupService = GoogleDriveBackupService(isolatedCtx),
            firebaseBackupService = FirebaseBackupService(baseContext),
            connectivityMonitor = connectivity,
            sessionPreferences = null
        )
        val syncService = FirestoreSyncService(
            context = isolatedCtx,
            database = db,
            syncPreferences = syncPrefs,
            connectivityMonitor = connectivity,
            sessionPreferences = sessionPrefs,
            ownerCloudAuthGateway = null,
            tenantTransport = sharedTransport,
            pendingRevocationStore = null
        )
        return TestNode(
            context = isolatedCtx,
            db = db,
            sessionPrefs = sessionPrefs,
            syncPrefs = syncPrefs,
            backupPrefs = backupPrefs,
            backupRepo = backupRepo,
            transport = sharedTransport,
            syncService = syncService
        )
    }

    private fun setOnline(context: Context, online: Boolean) {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network: Network? = cm.activeNetwork
        if (network != null) {
            val caps = ShadowNetworkCapabilities.newInstance()
            if (online) {
                shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                shadowOf(caps).addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            }
            shadowOf(cm).setNetworkCapabilities(network, caps)
        }
    }

    private suspend fun seedActiveOwnerSession(
        node: TestNode,
        ownerId: Long = 1L,
        dairyId: Long = 1L,
        ownerUid: String = "uid_owner_1",
        tenantDairyId: String = "DAIRY_TENANT_1",
        sessionId: String = "sess_${UUID.randomUUID().toString().take(8)}"
    ) {
        val now = System.currentTimeMillis()
        val deviceId = node.sessionPrefs.getOrCreateInstallationDeviceId()
        node.db.phase15SecurityDao().upsertDevice(
            com.omkar.dairy.data.entity.RegisteredDeviceEntity(
                deviceId = deviceId,
                actorRole = SessionRole.OWNER.name,
                actorId = ownerId,
                ownerId = ownerId,
                dairyId = dairyId,
                deviceName = "Test Phone",
                deviceModel = "Pixel",
                osVersion = "16",
                isTrusted = true,
                firstSeenAtMillis = now,
                lastSeenAtMillis = now,
                loginCount = 1
            )
        )
        node.db.phase15SecurityDao().upsertSession(
            com.omkar.dairy.data.entity.AuthSessionEntity(
                sessionId = sessionId,
                actorRole = SessionRole.OWNER.name,
                actorId = ownerId,
                ownerId = ownerId,
                dairyId = dairyId,
                actorLabel = "Ramesh Patil",
                deviceId = deviceId,
                deviceName = "Test Phone",
                sessionVersion = 1,
                createdAtMillis = now,
                lastActiveAtMillis = now,
                expiresAtMillis = now + 86_400_000L,
                isCurrentDevice = true,
                isRevoked = false
            )
        )
        node.sessionPrefs.startOwnerSession(
            ownerId = ownerId,
            dairyId = dairyId,
            nowMillis = now,
            sessionVersion = 1L,
            sessionId = sessionId,
            tenantDairyId = tenantDairyId,
            ownerFirebaseUid = ownerUid,
            cloudVerifiedAtMillis = now
        )
    }

    private suspend fun seedFullTenantDataset(db: OmkarDairyDatabase, ownerId: Long = 1L, dairyId: Long = 1L) {
        val now = 1_735_000_000_000L
        db.ownerDao().insertOwner(
            OwnerEntity(
                ownerId = ownerId,
                ownerName = "Ramesh Patil",
                mobileNumber = "9876543210",
                email = "ramesh@dairy.in",
                passwordHash = "hashed_pw_never_in_owner_backup",
                recoveryKeyHash = "hashed_recovery_never_in_owner_backup",
                accountStatus = "ACTIVE",
                sessionVersion = 1,
                createdAt = now,
                updatedAt = now
            )
        )
        db.dairyProfileDao().upsertDairyProfile(
            DairyProfileEntity(
                dairyId = dairyId,
                ownerId = ownerId,
                dairyName = "Omkar Dudh",
                dairyCode = "OMK01",
                ownerName = "Ramesh Patil",
                mobileNumber = "9876543210",
                address = "Main Road",
                village = "Islampur",
                taluka = "Walwa",
                district = "Sangli",
                state = "Maharashtra",
                createdAt = now,
                updatedAt = now,
                syncUuid = "DAIRY_$dairyId",
                tenantDairyCode = "DAIRY_TENANT_1"
            )
        )
        db.appSettingsDao().upsertSettings(
            AppSettingsEntity(settingId = 1L, createdAt = now, updatedAt = now)
        )
        db.customerDao().insertCustomer(
            CustomerEntity(
                customerId = 12L,
                ownerId = ownerId,
                dairyId = dairyId,
                customerCode = "CUST-00012",
                customerName = "Suresh Kadam",
                mobileNumber = "9876501234",
                normalizedMobileNumber = "9876501234",
                village = "Ashta",
                milkType = "COW",
                accountStartDate = "2026-01-01",
                status = "ACTIVE",
                createdAt = now,
                updatedAt = now,
                syncUuid = "CUST_UUID_12"
            )
        )
        db.rateChartDao().insertChart(
            RateChartEntity(
                rateChartId = 2L,
                chartName = "Cow Standard",
                milkType = "COW",
                effectiveFrom = "2026-01-01",
                chartVersion = 1,
                status = "ACTIVE",
                createdBy = "Ramesh Patil",
                updatedBy = "Ramesh Patil",
                createdAt = now,
                updatedAt = now,
                syncUuid = "CHART_COW_1"
            )
        )
        db.rateEntryDao().insertEntries(
            listOf(
                RateEntryEntity(
                    rateEntryId = 20L,
                    rateChartId = 2L,
                    milkType = "COW",
                    entryMode = "EXACT",
                    fatValue = "4.0",
                    snfValue = "8.5",
                    ratePerLiter = "38.00",
                    effectiveFrom = "2026-01-01",
                    status = "ACTIVE",
                    createdBy = "Ramesh Patil",
                    updatedBy = "Ramesh Patil",
                    createdAt = now,
                    updatedAt = now,
                    syncUuid = "RATE_COW_1"
                )
            )
        )
        // Cow collection: 10.0 L * 38.00 = 380.00
        db.milkCollectionDao().insert(
            MilkCollectionEntity(
                collectionId = 101L,
                customerId = 12L,
                customerCodeSnapshot = "CUST-00012",
                customerNameSnapshot = "Suresh Kadam",
                mobileNumberSnapshot = "9876501234",
                collectionDate = "2026-03-01",
                session = "MORNING",
                milkType = "COW",
                liters = 10.0,
                fat = 4.0,
                snf = 8.5,
                ratePerLiter = "38.00",
                totalAmount = "380.00",
                rateStatus = "CALCULATED",
                createdAt = now,
                modifiedAt = now,
                syncUuid = "COL_COW_101"
            )
        )
        // Buffalo collection: 8.5 L * 60.00 = 510.00
        db.milkCollectionDao().insert(
            MilkCollectionEntity(
                collectionId = 102L,
                customerId = 12L,
                customerCodeSnapshot = "CUST-00012",
                customerNameSnapshot = "Suresh Kadam",
                mobileNumberSnapshot = "9876501234",
                collectionDate = "2026-03-01",
                session = "EVENING",
                milkType = "BUFFALO",
                liters = 8.5,
                fat = 6.5,
                snf = 9.0,
                ratePerLiter = "60.00",
                totalAmount = "510.00",
                rateStatus = "CALCULATED",
                createdAt = now + 1000L,
                modifiedAt = now + 1000L,
                syncUuid = "COL_BUF_102"
            )
        )
        // Ledger: Milk credits (890.00) + Payment debit (300.00) + Advance debit (100.00) => Outstanding = 490.00
        db.customerLedgerDao().insert(
            CustomerLedgerTransactionEntity(
                transactionId = 201L,
                customerId = 12L,
                transactionDate = "2026-03-01",
                transactionType = "MILK_EARNING",
                creditAmount = "380.00",
                debitAmount = "0.00",
                description = "Cow Milk",
                sourceType = "MILK_COLLECTION",
                sourceId = 101L,
                createdAt = now,
                updatedAt = now,
                syncUuid = "LED_MILK_201"
            )
        )
        db.customerLedgerDao().insert(
            CustomerLedgerTransactionEntity(
                transactionId = 202L,
                customerId = 12L,
                transactionDate = "2026-03-01",
                transactionType = "MILK_EARNING",
                creditAmount = "510.00",
                debitAmount = "0.00",
                description = "Buffalo Milk",
                sourceType = "MILK_COLLECTION",
                sourceId = 102L,
                createdAt = now + 100L,
                updatedAt = now + 100L,
                syncUuid = "LED_MILK_202"
            )
        )
        db.customerLedgerDao().insert(
            CustomerLedgerTransactionEntity(
                transactionId = 203L,
                customerId = 12L,
                transactionDate = "2026-03-02",
                transactionType = "PAYMENT",
                creditAmount = "0.00",
                debitAmount = "300.00",
                description = "Cash payment",
                paymentMode = "CASH",
                createdAt = now + 200L,
                updatedAt = now + 200L,
                syncUuid = "LED_PAY_203"
            )
        )
        db.customerAdvanceDao().insert(
            CustomerAdvanceEntity(
                advanceId = 301L,
                customerId = 12L,
                advanceDate = "2026-03-02",
                originalAmount = "500.00",
                remainingAmount = "350.00",
                purpose = "Cattle",
                paymentMode = "CASH",
                status = "ACTIVE",
                createdAt = now + 300L,
                updatedAt = now + 300L,
                syncUuid = "ADV_301"
            )
        )
        db.advanceAdjustmentDao().insert(
            AdvanceAdjustmentEntity(
                adjustmentId = 311L,
                advanceId = 301L,
                customerId = 12L,
                adjustmentDate = "2026-03-03",
                adjustmentAmount = "150.00",
                adjustmentKind = "BILL_ADJUSTMENT",
                targetTransactionId = 203L,
                remarks = "Bill adjust",
                createdAt = now + 400L,
                syncUuid = "ADJ_311"
            )
        )
        db.receiptDao().insert(
            ReceiptEntity(
                receiptId = 401L,
                receiptNumber = "COL-2026-00009",
                receiptType = "MILK_COLLECTION",
                customerId = 12L,
                sourceTransactionId = 201L,
                amountText = "380.00",
                rateStatusSnapshot = "CALCULATED",
                generatedAt = now + 500L,
                fileName = "col_401.pdf",
                status = "GENERATED",
                syncUuid = "RCPT_401"
            )
        )
        db.salarySlipDao().insert(
            SalarySlipEntity(
                salarySlipId = 501L,
                ownerId = ownerId,
                dairyId = dairyId,
                customerId = 12L,
                slipNumber = "SLIP-2026-0001",
                periodStartDate = "2026-03-01",
                periodEndDate = "2026-03-10",
                milkType = "COW",
                totalEntries = 1,
                totalLiters = 10.0,
                avgFat = 4.0,
                avgSnf = 8.5,
                ratePerLiterText = "38.00",
                milkAmountText = "380.00",
                openingBalanceText = "0.00",
                deductionsText = "0.00",
                advancesAdjustedText = "0.00",
                netPayableText = "380.00",
                closingDueText = "0.00",
                createdAt = now + 600L,
                updatedAt = now + 600L,
                syncUuid = "SLIP_501"
            )
        )
        db.tenantSyncDao().insertFeedProduct(
            FeedProductEntity(
                productId = 601L,
                ownerId = ownerId,
                dairyId = dairyId,
                productCode = "FEED-P-0007",
                productName = "Sugras Gold",
                normalizedName = "sugras gold",
                category = "CATTLE_FEED",
                unit = "BAG",
                purchasePrice = "1100.00",
                sellingPrice = "1250.00",
                stockQuantity = 10.0,
                lowStockThreshold = 2.0,
                createdAt = now,
                updatedAt = now,
                syncUuid = "FPROD_601"
            )
        )
        db.tenantSyncDao().insertFeedPurchase(
            FeedPurchaseEntity(
                purchaseId = 611L,
                ownerId = ownerId,
                dairyId = dairyId,
                purchaseNumber = "FPUR-2026-00005",
                purchaseDate = "2026-03-01",
                supplierName = "Agri Feed Co",
                totalAmount = "2200.00",
                paidAmount = "2200.00",
                pendingAmount = "0.00",
                paymentMode = "CASH",
                status = "COMPLETED",
                createdAt = now,
                updatedAt = now,
                syncUuid = "FPUR_611"
            )
        )
        db.tenantSyncDao().insertFeedPurchaseItems(
            listOf(
                FeedPurchaseItemEntity(
                    itemId = 612L,
                    purchaseId = 611L,
                    productId = 601L,
                    productNameSnapshot = "Sugras Gold",
                    unitSnapshot = "BAG",
                    quantity = 2.0,
                    unitCost = "1100.00",
                    lineTotal = "2200.00"
                )
            )
        )
        db.tenantSyncDao().insertFeedOrder(
            FeedOrderEntity(
                orderId = 621L,
                ownerId = ownerId,
                dairyId = dairyId,
                orderNumber = "FORD-2026-00008",
                customerId = 12L,
                customerCodeSnapshot = "CUST-00012",
                customerNameSnapshot = "Suresh Kadam",
                customerMobileSnapshot = "9876501234",
                saleDate = "2026-03-02",
                totalAmount = "1250.00",
                paidAtSaleAmount = "500.00",
                paidLaterAmount = "250.00",
                billDeductedAmount = "0.00",
                pendingDueAmount = "500.00",
                settlementMode = "PARTIAL",
                status = "OPEN",
                createdAt = now,
                updatedAt = now,
                syncUuid = "FORD_621"
            )
        )
        db.tenantSyncDao().insertFeedOrderItems(
            listOf(
                FeedOrderItemEntity(
                    itemId = 622L,
                    orderId = 621L,
                    productId = 601L,
                    productNameSnapshot = "Sugras Gold",
                    unitSnapshot = "BAG",
                    quantity = 1.0,
                    unitPrice = "1250.00",
                    lineTotal = "1250.00"
                )
            )
        )
        db.tenantSyncDao().insertFeedPayment(
            FeedCustomerPaymentEntity(
                paymentId = 631L,
                ownerId = ownerId,
                dairyId = dairyId,
                paymentNumber = "FPAY-2026-00004",
                customerId = 12L,
                customerCodeSnapshot = "CUST-00012",
                customerNameSnapshot = "Suresh Kadam",
                paymentDate = "2026-03-03",
                amount = "250.00",
                paymentMode = "UPI",
                status = "POSTED",
                createdAt = now,
                updatedAt = now,
                syncUuid = "FPAY_631"
            )
        )
        db.tenantSyncDao().insertFeedMovement(
            FeedStockMovementEntity(
                movementId = 641L,
                ownerId = ownerId,
                dairyId = dairyId,
                productId = 601L,
                productNameSnapshot = "Sugras Gold",
                unitSnapshot = "BAG",
                movementType = "PURCHASE_IN",
                quantityDelta = 2.0,
                stockAfter = 10.0,
                actorName = "Ramesh Patil",
                movementDate = "2026-03-01",
                createdAt = now,
                syncUuid = "FMOV_641"
            )
        )
        db.tenantSyncDao().insertDairyExpense(
            DairyExpenseEntity(
                expenseId = 701L,
                expenseDate = "2026-03-02",
                category = "TRANSPORT",
                title = "Diesel",
                amount = "450.00",
                paymentMode = "CASH",
                isDeleted = 0,
                createdAt = now,
                updatedAt = now,
                ownerId = ownerId,
                dairyId = dairyId,
                expenseNumber = "EXP-2026-00011",
                paymentStatus = "PAID",
                createdBy = "Ramesh Patil",
                updatedBy = "Ramesh Patil",
                syncUuid = "EXP_701"
            )
        )
        db.tenantSyncDao().insertDairyIncome(
            DairyIncomeEntity(
                incomeId = 711L,
                ownerId = ownerId,
                dairyId = dairyId,
                incomeNumber = "INC-2026-00006",
                incomeTitle = "Local Milk Sale",
                incomeCategory = "RETAIL",
                amount = "1800.00",
                incomeDate = "2026-03-02",
                paymentMode = "CASH",
                createdBy = "Ramesh Patil",
                createdAt = now,
                updatedBy = "Ramesh Patil",
                updatedAt = now,
                transactionStatus = "POSTED",
                isDeleted = 0,
                syncUuid = "INC_711"
            )
        )
    }

    private fun computeTotals(db: OmkarDairyDatabase): FinancialTotals {
        val raw = db.openHelper.readableDatabase
        var cowL = 0.0
        var bufL = 0.0
        var cowAmt = BigDecimal.ZERO
        var bufAmt = BigDecimal.ZERO
        raw.query("SELECT milkType, liters, totalAmount FROM milk_collections WHERE isDeleted = 0 AND isReversed = 0").use { c ->
            while (c.moveToNext()) {
                val type = c.getString(0)
                val liters = c.getDouble(1)
                val amt = c.getString(2)?.let { BigDecimal(it) } ?: BigDecimal.ZERO
                if (type == "COW") {
                    cowL += liters
                    cowAmt = cowAmt.add(amt)
                } else {
                    bufL += liters
                    bufAmt = bufAmt.add(amt)
                }
            }
        }
        var paymentTotal = BigDecimal.ZERO
        var credits = BigDecimal.ZERO
        var debits = BigDecimal.ZERO
        raw.query("SELECT transactionType, creditAmount, debitAmount FROM customer_ledger_transactions WHERE status = 'POSTED'").use { c ->
            while (c.moveToNext()) {
                val txType = c.getString(0)
                val cr = BigDecimal(c.getString(1) ?: "0")
                val dr = BigDecimal(c.getString(2) ?: "0")
                credits = credits.add(cr)
                debits = debits.add(dr)
                if (txType == "PAYMENT") paymentTotal = paymentTotal.add(dr)
            }
        }
        var advRemaining = BigDecimal.ZERO
        raw.query("SELECT remainingAmount FROM customer_advances WHERE status = 'ACTIVE'").use { c ->
            while (c.moveToNext()) advRemaining = advRemaining.add(BigDecimal(c.getString(0) ?: "0"))
        }
        var feedDue = BigDecimal.ZERO
        raw.query("SELECT pendingDueAmount FROM feed_orders WHERE isDeleted = 0").use { c ->
            while (c.moveToNext()) feedDue = feedDue.add(BigDecimal(c.getString(0) ?: "0"))
        }
        var incomeTotal = BigDecimal.ZERO
        raw.query("SELECT amount FROM dairy_incomes WHERE isDeleted = 0").use { c ->
            while (c.moveToNext()) incomeTotal = incomeTotal.add(BigDecimal(c.getString(0) ?: "0"))
        }
        var expenseTotal = BigDecimal.ZERO
        raw.query("SELECT amount FROM dairy_expenses WHERE isDeleted = 0").use { c ->
            while (c.moveToNext()) expenseTotal = expenseTotal.add(BigDecimal(c.getString(0) ?: "0"))
        }
        val milkTotal = cowAmt.add(bufAmt)
        val scale = { v: BigDecimal -> v.setScale(2, RoundingMode.HALF_UP) }
        return FinancialTotals(
            cowLiters = cowL,
            cowAmount = scale(cowAmt),
            buffaloLiters = bufL,
            buffaloAmount = scale(bufAmt),
            totalMilkAmount = scale(milkTotal),
            paymentTotal = scale(paymentTotal),
            advanceRemaining = scale(advRemaining),
            feedPendingDue = scale(feedDue),
            incomeTotal = scale(incomeTotal),
            expenseTotal = scale(expenseTotal),
            customerOutstanding = scale(credits.subtract(debits)),
            netProfitLoss = scale(incomeTotal.subtract(milkTotal).subtract(expenseTotal))
        )
    }

    @Test
    fun `owner backup includes all tenant entities uses schema v17 and exposes zero credentials`() = runBlocking {
        val node = newNode("backup_complete")
        seedFullTenantDataset(node.db)

        val res = BackupSnapshotSerializer.exportOwnerSnapshot(
            database = node.db,
            ownerId = 1L,
            dairyId = 1L,
            exportedAtMillis = 1_735_000_010_000L
        )
        assertTrue(res is BackupResult.Success)
        val exported = (res as BackupResult.Success).data
        assertEquals(17, BackupEncryptionService.CURRENT_DB_SCHEMA_VERSION)
        assertEquals(17, exported.schemaVersion)
        assertEquals(BackupScopeMode.OWNER_TENANT.name, exported.backupScope)

        val root = JSONObject(exported.jsonString)
        val tables = root.getJSONObject("tables")
        val requiredNonEmptyTables = listOf(
            "dairy_profiles",
            "customers",
            "milk_collections",
            "customer_ledger_transactions",
            "customer_advances",
            "advance_adjustments",
            "receipts",
            "salary_slips",
            "feed_products",
            "feed_purchases",
            "feed_purchase_items",
            "feed_orders",
            "feed_order_items",
            "feed_customer_payments",
            "feed_stock_movements",
            "dairy_expenses",
            "dairy_incomes"
        )
        for (tbl in requiredNonEmptyTables) {
            assertTrue("Expected $tbl to have >= 1 row", tables.getJSONArray(tbl).length() >= 1)
        }

        // Strict credential / auth table exclusion check on OWNER_TENANT export
        val forbiddenText = exported.jsonString
        assertTrue(!tables.has("admin_accounts"))
        assertTrue(!tables.has("owners"))
        assertTrue(!tables.has("owner_auth_mappings"))
        assertTrue(!tables.has("customer_auth_mappings"))
        assertTrue(!forbiddenText.contains("passwordHash"))
        assertTrue(!forbiddenText.contains("passwordSalt"))
        assertTrue(!forbiddenText.contains("recoveryKeyHash"))
        assertTrue(!forbiddenText.contains("hashed_pw_never_in_owner_backup"))
    }

    @Test
    fun `restore rejects invalid corrupted incomplete and future schema without mutating live data`() = runBlocking {
        val node = newNode("restore_safety")
        seedFullTenantDataset(node.db)
        val beforeTotals = computeTotals(node.db)
        val passphrase = "StrongBackupPass#17"
        node.backupPrefs.saveRecoveryPassphrase(passphrase, "hint")

        // 1. Corrupted bytes rejected
        val corruptRes = node.backupRepo.restoreFromBackupBytes(
            rawBytes = "not a valid encrypted backup".toByteArray(),
            sourceLocation = BackupLocation.LOCAL,
            sourceFileName = "corrupt.omkarbak",
            passphrase = passphrase
        )
        assertTrue(corruptRes is BackupResult.Error)
        assertEquals(BackupError.CORRUPTED_FILE, (corruptRes as BackupResult.Error).error)

        // 2. Future schema version (18 > 17) rejected
        val validExport = (BackupSnapshotSerializer.exportOwnerSnapshot(node.db, 1L, 1L, 1_735_000_020_000L) as BackupResult.Success).data
        val futureJson = JSONObject(validExport.jsonString).put("schemaVersion", 18).toString()
        val futureEnc = (BackupEncryptionService.encryptBackup(
            plaintextJson = futureJson,
            passphrase = passphrase,
            backupId = "BAK_FUTURE",
            createdAtMillis = 1_735_000_020_000L,
            schemaVersion = 18,
            recordCountSummary = validExport.recordCountSummary,
            backupScope = BackupScopeMode.OWNER_TENANT.name,
            ownerId = 1L,
            dairyId = 1L
        ) as BackupResult.Success).data.first
        val futureRes = node.backupRepo.restoreFromBackupBytes(
            rawBytes = futureEnc,
            sourceLocation = BackupLocation.LOCAL,
            sourceFileName = "future_v18.omkarbak",
            passphrase = passphrase
        )
        assertTrue(futureRes is BackupResult.Error)
        assertEquals(BackupError.UNSUPPORTED_VERSION, (futureRes as BackupResult.Error).error)

        // 3. Incomplete snapshot (orphan milk_collection referencing nonexistent customerId=9999) rejected
        val incompleteRoot = JSONObject(validExport.jsonString)
        val orphanCol = JSONObject(incompleteRoot.getJSONObject("tables").getJSONArray("milk_collections").getJSONObject(0).toString())
            .put("collectionId", 999L)
            .put("customerId", 9999L)
        incompleteRoot.getJSONObject("tables").getJSONArray("milk_collections").put(orphanCol)
        val incompleteParse = BackupSnapshotSerializer.parseAndValidateSnapshot(
            jsonString = incompleteRoot.toString(),
            expectedOwnerId = 1L,
            expectedDairyId = 1L,
            requireOwnerTenantScope = true
        )
        assertTrue(incompleteParse is BackupResult.Error)
        assertEquals(BackupError.INTEGRITY_FAILED, (incompleteParse as BackupResult.Error).error)

        // Live database remains 100% untouched after every rejected restore attempt
        assertEquals(beforeTotals, computeTotals(node.db))
    }

    @Test
    fun `older schema v16 owner backup restores cleanly into v17 db and resyncs all sequences`() = runBlocking {
        val nodeA = newNode("src_v16")
        seedFullTenantDataset(nodeA.db)
        val beforeTotals = computeTotals(nodeA.db)

        // Craft a genuine schema v16 snapshot by removing v17-only feed sync columns
        val export = (BackupSnapshotSerializer.exportOwnerSnapshot(nodeA.db, 1L, 1L, 1_735_000_030_000L) as BackupResult.Success).data
        val v16Root = JSONObject(export.jsonString).put("schemaVersion", 16)
        val tables = v16Root.getJSONObject("tables")
        for (feedTbl in listOf("feed_products", "feed_stock_movements", "feed_purchases", "feed_orders", "feed_customer_payments")) {
            val arr = tables.getJSONArray(feedTbl)
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                obj.remove("recordVersion")
                obj.remove("syncStatus")
                obj.remove("syncUuid")
            }
        }
        val parsed = (BackupSnapshotSerializer.parseAndValidateSnapshot(
            jsonString = v16Root.toString(),
            expectedOwnerId = 1L,
            expectedDairyId = 1L,
            requireOwnerTenantScope = true
        ) as BackupResult.Success).data

        // Simulate fresh Device B with owner row present and ALL sequence tables empty
        val nodeB = newNode("dst_v17")
        nodeB.db.ownerDao().insertOwner(
            OwnerEntity(
                ownerId = 1L,
                ownerName = "Ramesh Patil",
                mobileNumber = "9876543210",
                passwordHash = "h",
                recoveryKeyHash = "r",
                createdAt = 1_735_000_000_000L,
                updatedAt = 1_735_000_000_000L
            )
        )
        val restoreRes = BackupSnapshotSerializer.restoreOwnerSnapshotAtomically(
            database = nodeB.db,
            snapshot = parsed,
            expectedOwnerId = 1L,
            expectedDairyId = 1L
        )
        assertTrue("Expected v16->v17 restore success, got $restoreRes", restoreRes is BackupResult.Success)
        assertEquals(beforeTotals, computeTotals(nodeB.db))

        // Verify ALL sequence counters were raised above restored document numbers
        assertTrue((nodeB.db.customerDao().getSequence()?.lastNumber ?: 0L) >= 12L)
        assertTrue((nodeB.db.receiptSequenceDao().getSequence("COL-2026")?.lastNumber ?: 0L) >= 9L)
        assertTrue((nodeB.db.animalFeedDao().getSequence("1_FEED-P")?.lastNumber ?: 0L) >= 7L)
        assertTrue((nodeB.db.animalFeedDao().getSequence("1_FPUR-2026")?.lastNumber ?: 0L) >= 5L)
        assertTrue((nodeB.db.animalFeedDao().getSequence("1_FORD-2026")?.lastNumber ?: 0L) >= 8L)
        assertTrue((nodeB.db.animalFeedDao().getSequence("1_FPAY-2026")?.lastNumber ?: 0L) >= 4L)
        assertTrue((nodeB.db.dairyFinanceDao().getSequence("EXP_1_2026")?.lastNumber ?: 0L) >= 11L)
        assertTrue((nodeB.db.dairyFinanceDao().getSequence("INC_1_2026")?.lastNumber ?: 0L) >= 6L)

        // Repeat restore idempotently preserves identical financial totals with zero duplicates
        val secondRestore = BackupSnapshotSerializer.restoreOwnerSnapshotAtomically(
            database = nodeB.db,
            snapshot = parsed,
            expectedOwnerId = 1L,
            expectedDairyId = 1L
        )
        assertTrue(secondRestore is BackupResult.Success)
        assertEquals(beforeTotals, computeTotals(nodeB.db))
        assertEquals(2, nodeB.db.milkCollectionDao().getById(101L)?.let { 1 }?.plus(nodeB.db.milkCollectionDao().getById(102L)?.let { 1 } ?: 0))
    }

    @Test
    fun `stuck SYNCING queue items after app termination are recovered and synced on restart`() = runBlocking {
        val shared = ControllableTenantTransport()
        val node = newNode("stuck_syncing", shared)
        seedFullTenantDataset(node.db)
        seedActiveOwnerSession(node)

        val now = System.currentTimeMillis()
        val staleTs = now - FirestoreSyncService.STUCK_SYNCING_RECOVERY_MILLIS - 60_000L
        val freshTs = now - 5_000L

        val custPayload = JSONObject()
            .put("customerId", 12L)
            .put("customerCode", "CUST-00012")
            .put("customerName", "Suresh Kadam")
            .put("mobileNumber", "9876501234")
            .put("normalizedMobileNumber", "9876501234")
            .put("village", "Ashta")
            .put("milkType", "COW")
            .put("accountStartDate", "2026-01-01")
            .put("status", "ACTIVE")
            .put("isDeleted", false)
            .put("recordVersion", 1)
            .put("syncUuid", "CUST_UUID_12")
            .put("updatedAt", staleTs)
            .toString()

        val staleQueueId = node.db.syncQueueDao().insert(
            SyncQueueEntity(
                operationId = "op_stale_syncing",
                entityType = SyncEntityType.CUSTOMER.name,
                localRecordId = "12",
                syncUuid = "CUST_UUID_12",
                operationType = "CREATE",
                payloadJson = custPayload,
                recordVersion = 1,
                clientUpdatedAt = staleTs,
                status = SyncRecordStatus.SYNCING.name,
                createdAt = staleTs,
                updatedAt = staleTs
            )
        )
        val freshQueueId = node.db.syncQueueDao().insert(
            SyncQueueEntity(
                operationId = "op_fresh_syncing",
                entityType = SyncEntityType.DAIRY_EXPENSE.name,
                localRecordId = "701",
                syncUuid = "EXP_701",
                operationType = "CREATE",
                payloadJson = JSONObject().put("expenseNumber", "EXP-2026-00011").put("syncUuid", "EXP_701").toString(),
                recordVersion = 1,
                clientUpdatedAt = freshTs,
                status = SyncRecordStatus.SYNCING.name,
                createdAt = freshTs,
                updatedAt = freshTs
            )
        )

        val runRes = node.syncService.syncPendingQueue(includeFailed = true)
        assertTrue(runRes is SyncRunResult.Completed)
        val completed = runRes as SyncRunResult.Completed
        assertTrue(completed.syncedCount >= 1)
        assertEquals(SyncRecordStatus.SYNCED.name, node.db.syncQueueDao().getById(staleQueueId)?.status)
        // Fresh in-flight SYNCING row must NOT be disturbed
        assertEquals(SyncRecordStatus.SYNCING.name, node.db.syncQueueDao().getById(freshQueueId)?.status)
    }

    @Test
    fun `remote apply failure clamps lastPulledAt cursor and retries without permanently skipping record`() = runBlocking {
        val shared = ControllableTenantTransport()
        val nodeB = newNode("cursor_clamp", shared)
        seedFullTenantDataset(nodeB.db)
        seedActiveOwnerSession(nodeB, ownerId = 1L, dairyId = 1L, tenantDairyId = "DAIRY_TENANT_1")

        // Install a real SQLite trigger simulating a transient DB abort for one specific expense title
        nodeB.db.openHelper.writableDatabase.execSQL(
            """
            CREATE TRIGGER IF NOT EXISTS fail_transient_expense
            BEFORE INSERT ON dairy_expenses
            WHEN NEW.title = 'TRANSIENT_FAIL_ITEM'
            BEGIN
                SELECT RAISE(ABORT, 'simulated transient write failure');
            END;
            """.trimIndent()
        )

        val baseTs = 1_735_100_000_000L
        shared.seed(
            listOf(
                remoteRecord(
                    tenantDairyId = "DAIRY_TENANT_1",
                    entityType = SyncEntityType.DAIRY_EXPENSE.name,
                    syncUuid = "EXP_OK_1",
                    payload = JSONObject()
                        .put("expenseNumber", "EXP-2026-00020")
                        .put("expenseDate", "2026-03-04")
                        .put("category", "OTHER")
                        .put("title", "OK Item 1")
                        .put("amount", "100.00")
                        .put("paymentMode", "CASH")
                        .put("isDeleted", 0)
                        .put("updatedAt", baseTs + 1000L),
                    updatedAtMillis = baseTs + 1000L
                ),
                remoteRecord(
                    tenantDairyId = "DAIRY_TENANT_1",
                    entityType = SyncEntityType.DAIRY_EXPENSE.name,
                    syncUuid = "EXP_FAIL_2",
                    payload = JSONObject()
                        .put("expenseNumber", "EXP-2026-00021")
                        .put("expenseDate", "2026-03-04")
                        .put("category", "OTHER")
                        .put("title", "TRANSIENT_FAIL_ITEM")
                        .put("amount", "200.00")
                        .put("paymentMode", "CASH")
                        .put("isDeleted", 0)
                        .put("updatedAt", baseTs + 2000L),
                    updatedAtMillis = baseTs + 2000L
                ),
                remoteRecord(
                    tenantDairyId = "DAIRY_TENANT_1",
                    entityType = SyncEntityType.DAIRY_EXPENSE.name,
                    syncUuid = "EXP_OK_3",
                    payload = JSONObject()
                        .put("expenseNumber", "EXP-2026-00022")
                        .put("expenseDate", "2026-03-04")
                        .put("category", "OTHER")
                        .put("title", "OK Item 3")
                        .put("amount", "300.00")
                        .put("paymentMode", "CASH")
                        .put("isDeleted", 0)
                        .put("updatedAt", baseTs + 3000L),
                    updatedAtMillis = baseTs + 3000L
                )
            )
        )

        val firstRun = nodeB.syncService.syncPendingQueue(includeFailed = true) as SyncRunResult.Completed
        assertEquals(1, firstRun.failedCount)
        assertEquals(2, firstRun.syncedCount)
        // Cursor must NOT advance to or past failed record timestamp (baseTs + 2000L)
        assertEquals(baseTs + 1000L, nodeB.syncPrefs.getLastPulledAt("DAIRY_TENANT_1"))
        assertNull(nodeB.db.tenantSyncDao().getDairyExpenseByKey("EXP_FAIL_2", 1L, "EXP-2026-00021"))

        // Remove transient fault and re-sync: failed record is re-pulled & applied, cursor advances to baseTs + 3000L
        nodeB.db.openHelper.writableDatabase.execSQL("DROP TRIGGER IF EXISTS fail_transient_expense")
        val secondRun = nodeB.syncService.syncPendingQueue(includeFailed = true) as SyncRunResult.Completed
        assertEquals(0, secondRun.failedCount)
        assertEquals(baseTs + 3000L, nodeB.syncPrefs.getLastPulledAt("DAIRY_TENANT_1"))
        assertNotNull(nodeB.db.tenantSyncDao().getDairyExpenseByKey("EXP_FAIL_2", 1L, "EXP-2026-00021"))
    }

    @Test
    fun `offline create retry after transient failure and multi device repeated sync preserve exact financial totals`() = runBlocking {
        val shared = ControllableTenantTransport()
        val deviceA = newNode("dev_a", shared)
        val deviceB = newNode("dev_b", shared)
        seedFullTenantDataset(deviceA.db)
        seedActiveOwnerSession(deviceA, tenantDairyId = "DAIRY_TENANT_1")
        seedActiveOwnerSession(deviceB, tenantDairyId = "DAIRY_TENANT_1")
        deviceB.db.ownerDao().insertOwner(
            OwnerEntity(
                ownerId = 1L,
                ownerName = "Ramesh Patil",
                mobileNumber = "9876543210",
                passwordHash = "h",
                recoveryKeyHash = "r",
                createdAt = 1_735_000_000_000L,
                updatedAt = 1_735_000_000_000L
            )
        )

        val expectedTotals = computeTotals(deviceA.db)

        // Enqueue offline while disconnected
        setOnline(baseContext, false)
        val cust = deviceA.db.customerDao().getCustomerById(12L)!!
        SyncQueueEnqueuer.enqueueCustomer(deviceA.db, cust, "CREATE")
        SyncQueueEnqueuer.enqueueMilkCollection(deviceA.db, deviceA.db.milkCollectionDao().getById(101L)!!, "CREATE")
        SyncQueueEnqueuer.enqueueMilkCollection(deviceA.db, deviceA.db.milkCollectionDao().getById(102L)!!, "CREATE")
        SyncQueueEnqueuer.enqueueLedgerTransaction(deviceA.db, deviceA.db.customerLedgerDao().getById(201L)!!, "CREATE")
        SyncQueueEnqueuer.enqueueLedgerTransaction(deviceA.db, deviceA.db.customerLedgerDao().getById(202L)!!, "CREATE")
        SyncQueueEnqueuer.enqueueLedgerTransaction(deviceA.db, deviceA.db.customerLedgerDao().getById(203L)!!, "CREATE")
        SyncQueueEnqueuer.enqueueAdvance(deviceA.db, deviceA.db.customerAdvanceDao().getById(301L)!!, "CREATE")
        SyncQueueEnqueuer.enqueueFeedProduct(deviceA.db, deviceA.db.tenantSyncDao().getFeedProductById(601L)!!, "CREATE")
        SyncQueueEnqueuer.enqueueFeedOrder(
            deviceA.db,
            deviceA.db.tenantSyncDao().getFeedOrderById(621L)!!,
            emptyList(),
            "CREATE"
        )
        SyncQueueEnqueuer.enqueueDairyExpense(deviceA.db, deviceA.db.tenantSyncDao().getDairyExpenseById(701L)!!, "CREATE")
        SyncQueueEnqueuer.enqueueDairyIncome(deviceA.db, deviceA.db.tenantSyncDao().getDairyIncomeById(711L)!!, "CREATE")

        val offlineRes = deviceA.syncService.syncPendingQueue(includeFailed = true) as SyncRunResult.Completed
        assertEquals(0, offlineRes.syncedCount)
        assertTrue(deviceA.db.syncQueueDao().getPendingOrFailedItems().isNotEmpty())

        // Reconnect with temporary cloud push failure -> items become FAILED and stay recoverable
        setOnline(baseContext, true)
        shared.failNextPushes = 2
        val partialRes = deviceA.syncService.syncPendingQueue(includeFailed = true) as SyncRunResult.Completed
        assertEquals(2, partialRes.failedCount)

        // Retry succeeds completely
        val pushRes = deviceA.syncService.syncPendingQueue(includeFailed = true) as SyncRunResult.Completed
        assertEquals(0, pushRes.failedCount)
        assertTrue(deviceA.db.syncQueueDao().getPendingOrFailedItems().isEmpty())

        // Device B pulls 3 times repeatedly: zero duplicates and exact financial parity
        repeat(3) {
            val pullRes = deviceB.syncService.syncPendingQueue(includeFailed = true) as SyncRunResult.Completed
            assertEquals(0, pullRes.failedCount)
        }
        assertEquals(expectedTotals, computeTotals(deviceB.db))

        // Verify stale remote v1 never overwrites newer v2 on Device B, and cross-tenant record is rejected
        val localCust = deviceB.db.customerDao().getCustomerById(1L) ?: deviceB.db.tenantSyncDao().getCustomerBySyncUuid("CUST_UUID_12")!!
        deviceB.db.customerDao().updateCustomer(localCust.copy(customerName = "Updated V2", recordVersion = 2, syncStatus = SyncRecordStatus.SYNCED.name))
        val staleSummary = TenantRecordApplier(deviceB.db).applyRemoteBatch(
            expectedTenantDairyId = "DAIRY_TENANT_1",
            ownerId = 1L,
            dairyId = 1L,
            records = listOf(
                remoteRecord(
                    tenantDairyId = "DAIRY_TENANT_1",
                    entityType = SyncEntityType.CUSTOMER.name,
                    syncUuid = "CUST_UUID_12",
                    recordVersion = 1,
                    payload = JSONObject()
                        .put("customerCode", "CUST-00012")
                        .put("customerName", "Stale V1 Name")
                        .put("mobileNumber", "9876501234")
                        .put("syncUuid", "CUST_UUID_12")
                ),
                remoteRecord(
                    tenantDairyId = "OTHER_TENANT_999",
                    entityType = SyncEntityType.DAIRY_EXPENSE.name,
                    syncUuid = "EXP_FOREIGN",
                    recordVersion = 1,
                    payload = JSONObject()
                        .put("expenseNumber", "EXP-2026-99999")
                        .put("title", "Cross Tenant Leak")
                        .put("amount", "9999.00")
                )
            )
        )
        assertEquals(0, staleSummary.appliedCount)
        assertEquals(2, staleSummary.skippedCount)
        assertEquals("Updated V2", deviceB.db.tenantSyncDao().getCustomerBySyncUuid("CUST_UUID_12")?.customerName)
        assertNull(deviceB.db.tenantSyncDao().getDairyExpenseByKey("EXP_FOREIGN", 1L, "EXP-2026-99999"))
    }

    @Test
    fun `applier preserves reversedTransactionId targetTransactionId and soft delete metadata on insert`() = runBlocking {
        val node = newNode("field_preserve")
        seedFullTenantDataset(node.db)
        val applier = TenantRecordApplier(node.db)

        val summary = applier.applyRemoteBatch(
            expectedTenantDairyId = "DAIRY_TENANT_1",
            ownerId = 1L,
            dairyId = 1L,
            records = listOf(
                remoteRecord(
                    tenantDairyId = "DAIRY_TENANT_1",
                    entityType = SyncEntityType.LEDGER_TRANSACTION.name,
                    syncUuid = "LED_REV_901",
                    payload = JSONObject()
                        .put("customerSyncUuid", "CUST_UUID_12")
                        .put("transactionDate", "2026-03-04")
                        .put("transactionType", "REVERSAL")
                        .put("creditAmount", "300.00")
                        .put("debitAmount", "0.00")
                        .put("description", "Reversal")
                        .put("status", "REVERSED")
                        .put("reversedTransactionId", 203L)
                ),
                remoteRecord(
                    tenantDairyId = "DAIRY_TENANT_1",
                    entityType = SyncEntityType.ADVANCE_ADJUSTMENT.name,
                    syncUuid = "ADJ_REMOTE_902",
                    payload = JSONObject()
                        .put("customerSyncUuid", "CUST_UUID_12")
                        .put("advanceSyncUuid", "ADV_301")
                        .put("adjustmentDate", "2026-03-04")
                        .put("adjustmentAmount", "50.00")
                        .put("adjustmentKind", "BILL_ADJUSTMENT")
                        .put("targetTransactionId", 203L)
                ),
                remoteRecord(
                    tenantDairyId = "DAIRY_TENANT_1",
                    entityType = SyncEntityType.DAIRY_EXPENSE.name,
                    syncUuid = "EXP_DEL_903",
                    deleted = true,
                    payload = JSONObject()
                        .put("expenseNumber", "EXP-2026-00903")
                        .put("expenseDate", "2026-03-04")
                        .put("category", "OTHER")
                        .put("title", "Deleted Expense")
                        .put("amount", "123.00")
                        .put("isDeleted", 1)
                        .put("deletedAt", 1_735_000_999_000L)
                        .put("deletedBy", "Owner")
                        .put("deletionReason", "Duplicate entry")
                ),
                remoteRecord(
                    tenantDairyId = "DAIRY_TENANT_1",
                    entityType = SyncEntityType.DAIRY_INCOME.name,
                    syncUuid = "INC_DEL_904",
                    deleted = true,
                    payload = JSONObject()
                        .put("incomeNumber", "INC-2026-00904")
                        .put("incomeDate", "2026-03-04")
                        .put("incomeCategory", "OTHER")
                        .put("incomeTitle", "Deleted Income")
                        .put("amount", "456.00")
                        .put("isDeleted", 1)
                        .put("deletedAt", 1_735_000_999_000L)
                        .put("deletedBy", "Owner")
                        .put("deletionReason", "Entered wrong amount")
                )
            )
        )
        assertEquals(4, summary.appliedCount)
        assertEquals(0, summary.failedCount)

        assertEquals(203L, node.db.tenantSyncDao().getLedgerTxBySyncUuid("LED_REV_901")?.reversedTransactionId)
        assertEquals(203L, node.db.tenantSyncDao().getAdvanceAdjustmentBySyncUuid("ADJ_REMOTE_902")?.targetTransactionId)
        val delExp = node.db.tenantSyncDao().getDairyExpenseByKey("EXP_DEL_903", 1L, "EXP-2026-00903")
        assertNotNull(delExp)
        assertEquals(1, delExp?.isDeleted)
        assertEquals(1_735_000_999_000L, delExp?.deletedAt)
        assertEquals("Owner", delExp?.deletedBy)
        assertEquals("Duplicate entry", delExp?.deletionReason)

        val delInc = node.db.tenantSyncDao().getDairyIncomeByKey("INC_DEL_904", 1L, "INC-2026-00904")
        assertNotNull(delInc)
        assertEquals(1, delInc?.isDeleted)
        assertEquals(1_735_000_999_000L, delInc?.deletedAt)
        assertEquals("Owner", delInc?.deletedBy)
        assertEquals("Entered wrong amount", delInc?.deletionReason)
    }

    private fun remoteRecord(
        tenantDairyId: String,
        entityType: String,
        syncUuid: String,
        payload: JSONObject,
        recordVersion: Int = 1,
        deleted: Boolean = false,
        updatedAtMillis: Long = System.currentTimeMillis()
    ) = RemoteTenantRecord(
        recordKey = "${entityType}_$syncUuid",
        tenantDairyId = tenantDairyId,
        ownerUid = "uid_owner_1",
        entityType = entityType,
        localRecordId = 0L,
        syncUuid = syncUuid,
        recordVersion = recordVersion,
        deleted = deleted,
        financialProtected = false,
        checksumSha256 = SyncQueueEnqueuer.sha256Hex(payload.toString()),
        payloadJson = payload.toString(),
        lastOperationId = "op_$syncUuid",
        updatedAtMillis = updatedAtMillis
    )

    private class ControllableTenantTransport : TenantCloudSyncTransport {
        private val records = linkedMapOf<String, RemoteTenantRecord>()
        private val ops = linkedSetOf<String>()
        private val clock = AtomicLong(System.currentTimeMillis())
        var failNextPushes: Int = 0

        fun seed(items: List<RemoteTenantRecord>) {
            items.forEach { rec ->
                records["${rec.tenantDairyId}/${rec.recordKey}"] = rec
                clock.updateAndGet { maxOf(it, rec.updatedAtMillis) }
            }
        }

        override suspend fun pushRecord(request: TenantPushRequest): TenantPushResult {
            if (failNextPushes > 0) {
                failNextPushes--
                return TenantPushResult.Failed("Temporary network timeout")
            }
            val opKey = "${request.tenantDairyId}/${request.operationId}"
            if (ops.contains(opKey)) return TenantPushResult.AlreadyApplied
            val key = "${request.tenantDairyId}/${request.recordKey}"
            val existing = records[key]
            if (existing != null &&
                (existing.recordVersion > request.recordVersion ||
                    (existing.recordVersion == request.recordVersion &&
                        existing.checksumSha256 != request.checksumSha256 &&
                        request.operationType != "CONFLICT_RESOLVED"))
            ) {
                return TenantPushResult.Conflict(existing)
            }
            val ts = clock.incrementAndGet()
            records[key] = RemoteTenantRecord(
                recordKey = request.recordKey,
                tenantDairyId = request.tenantDairyId,
                ownerUid = request.ownerUid,
                entityType = request.entityType.name,
                localRecordId = request.localRecordId,
                syncUuid = request.syncUuid,
                recordVersion = request.recordVersion,
                deleted = request.deleted,
                financialProtected = request.financialProtected,
                checksumSha256 = request.checksumSha256,
                payloadJson = request.payloadJson,
                lastOperationId = request.operationId,
                updatedAtMillis = ts
            )
            ops.add(opKey)
            return TenantPushResult.Committed
        }

        override suspend fun pullRecords(
            tenantDairyId: String,
            sinceUpdatedAtMillis: Long
        ): Result<List<RemoteTenantRecord>> {
            val list = records.values.filter {
                it.tenantDairyId == tenantDairyId && it.updatedAtMillis >= sinceUpdatedAtMillis
            }
            return Result.success(list)
        }
    }
}

package com.omkar.dairy

import android.content.Context
import android.content.ContextWrapper
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.omkar.dairy.data.entity.AppSettingsEntity
import com.omkar.dairy.data.entity.CustomerAdvanceEntity
import com.omkar.dairy.data.entity.CustomerEntity
import com.omkar.dairy.data.entity.CustomerLedgerTransactionEntity
import com.omkar.dairy.data.entity.DairyExpenseEntity
import com.omkar.dairy.data.entity.DairyIncomeEntity
import com.omkar.dairy.data.entity.DairyProfileEntity
import com.omkar.dairy.data.entity.FeedOrderEntity
import com.omkar.dairy.data.entity.FeedOrderItemEntity
import com.omkar.dairy.data.entity.FeedProductEntity
import com.omkar.dairy.data.entity.MilkCollectionEntity
import com.omkar.dairy.data.entity.OwnerEntity
import com.omkar.dairy.data.entity.RateChartEntity
import com.omkar.dairy.data.entity.SyncQueueEntity
import com.omkar.dairy.data.local.KeystoreCryptoManager
import com.omkar.dairy.data.local.OmkarDairyDatabase
import com.omkar.dairy.data.local.SessionPreferences
import com.omkar.dairy.data.sync.ConflictResolutionService
import com.omkar.dairy.data.sync.FirestoreSyncService
import com.omkar.dairy.data.sync.RemoteTenantRecord
import com.omkar.dairy.data.sync.SyncPreferences
import com.omkar.dairy.data.sync.SyncQueueEnqueuer
import com.omkar.dairy.data.sync.TenantCloudSyncTransport
import com.omkar.dairy.data.sync.TenantPushRequest
import com.omkar.dairy.data.sync.TenantPushResult
import com.omkar.dairy.data.sync.TenantRecordApplier
import com.omkar.dairy.domain.model.AuditActionType
import com.omkar.dairy.domain.model.AuditModule
import com.omkar.dairy.domain.model.ConflictResolutionChoice
import com.omkar.dairy.domain.model.SyncEntityType
import com.omkar.dairy.domain.model.SyncRecordStatus
import com.omkar.dairy.domain.model.SyncRunResult
import com.omkar.dairy.utils.ConnectivityMonitor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase17EConflictResolutionTest {

    private lateinit var baseContext: Context
    private lateinit var tempRoot: File
    private val activeDbs = mutableListOf<OmkarDairyDatabase>()
    private val activeScopes = mutableListOf<CoroutineScope>()

    private val tenantId = "DRY-17E-TEST"
    private val ownerUid = "uid-owner-17e"

    @Before
    fun setUp() {
        baseContext = ApplicationProvider.getApplicationContext()
        tempRoot = File(baseContext.cacheDir, "phase17e_${UUID.randomUUID().toString().take(8)}").apply {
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

    private data class DeviceNode(
        val dir: File,
        val context: Context,
        val db: OmkarDairyDatabase,
        val sessionPrefs: SessionPreferences,
        val syncPrefs: SyncPreferences,
        val syncService: FirestoreSyncService,
        val conflictService: ConflictResolutionService,
        val ownerId: Long,
        val dairyId: Long
    )

    private class InMemoryCloudTransport : TenantCloudSyncTransport {
        val records = linkedMapOf<String, RemoteTenantRecord>()
        val committedOps = mutableSetOf<String>()
        private val clock = AtomicLong(1_760_000_000_000L)

        override suspend fun pushRecord(request: TenantPushRequest): TenantPushResult {
            if (request.operationId in committedOps) {
                return TenantPushResult.AlreadyApplied
            }
            val existing = records[request.recordKey]
            if (existing != null) {
                val hasVersionConflict = existing.recordVersion > request.recordVersion ||
                    (existing.recordVersion == request.recordVersion &&
                        existing.checksumSha256.isNotEmpty() &&
                        existing.checksumSha256 != request.checksumSha256 &&
                        existing.lastOperationId != request.operationId)
                if (hasVersionConflict) {
                    return TenantPushResult.Conflict(existing)
                }
            }
            val effectiveProtected = (existing?.financialProtected == true) || request.financialProtected
            val ts = clock.addAndGet(1_000L)
            records[request.recordKey] = RemoteTenantRecord(
                recordKey = request.recordKey,
                tenantDairyId = request.tenantDairyId,
                ownerUid = request.ownerUid,
                entityType = request.entityType.name,
                localRecordId = request.localRecordId,
                syncUuid = request.syncUuid,
                recordVersion = request.recordVersion,
                deleted = request.deleted,
                financialProtected = effectiveProtected,
                checksumSha256 = request.checksumSha256,
                payloadJson = request.payloadJson,
                lastOperationId = request.operationId,
                updatedAtMillis = ts
            )
            committedOps.add(request.operationId)
            return TenantPushResult.Committed
        }

        override suspend fun pullRecords(
            tenantDairyId: String,
            sinceUpdatedAtMillis: Long
        ): Result<List<RemoteTenantRecord>> {
            val filtered = records.values.filter {
                it.tenantDairyId == tenantDairyId && it.updatedAtMillis >= sinceUpdatedAtMillis
            }
            return Result.success(filtered)
        }
    }

    private suspend fun newDevice(
        label: String,
        transport: InMemoryCloudTransport,
        dbFileName: String? = null
    ): DeviceNode {
        val dir = File(tempRoot, "${label}_${UUID.randomUUID().toString().take(6)}").apply { mkdirs() }
        val isolatedCtx = object : ContextWrapper(baseContext) {
            override fun getFilesDir(): File = dir
            override fun getApplicationContext(): Context = this
        }
        val db = if (dbFileName != null) {
            Room.databaseBuilder(baseContext, OmkarDairyDatabase::class.java, dbFileName)
                .allowMainThreadQueries()
                .build()
        } else {
            Room.inMemoryDatabaseBuilder(baseContext, OmkarDairyDatabase::class.java)
                .allowMainThreadQueries()
                .build()
        }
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
        val now = System.currentTimeMillis()
        val ownerId = db.ownerDao().getOwner()?.ownerId ?: db.ownerDao().insertOwner(
            OwnerEntity(
                ownerCode = "OWN-17E",
                tenantDairyId = tenantId,
                ownerName = "Omkar Owner",
                mobileNumber = "9876543210",
                fullAddress = "Pune",
                village = "Pune",
                taluka = "Haveli",
                district = "Pune",
                state = "Maharashtra",
                registrationDate = "2026-01-01",
                accountStatus = "ACTIVE",
                passwordHash = "hash-test",
                recoveryKeyHash = "recovery-test",
                firebaseUid = ownerUid,
                createdAt = now,
                updatedAt = now
            )
        )
        val dairyId = db.dairyProfileDao().getDairyProfile()?.dairyId ?: db.dairyProfileDao().upsertDairyProfile(
            DairyProfileEntity(
                ownerId = ownerId,
                dairyName = "Omkar Dairy",
                ownerName = "Omkar Owner",
                mobileNumber = "9876543210",
                address = "Pune",
                village = "Pune",
                taluka = "Haveli",
                district = "Pune",
                state = "Maharashtra",
                tenantDairyCode = tenantId,
                syncUuid = "DAIRY-17E",
                syncStatus = SyncRecordStatus.SYNCED.name,
                createdAt = now,
                updatedAt = now
            )
        )
        if (db.appSettingsDao().getSettings() == null) {
            db.appSettingsDao().upsertSettings(
                AppSettingsEntity(
                    settingId = 1L,
                    selectedLanguage = "en",
                    syncUuid = "SETTINGS-17E",
                    syncStatus = SyncRecordStatus.SYNCED.name,
                    createdAt = now,
                    updatedAt = now
                )
            )
        }
        sessionPrefs.startOwnerSession(
            ownerId = ownerId,
            dairyId = dairyId,
            nowMillis = now,
            sessionVersion = 1L,
            sessionId = "SES-$label",
            tenantDairyId = tenantId,
            ownerFirebaseUid = ownerUid
        )
        val syncService = FirestoreSyncService(
            context = isolatedCtx,
            database = db,
            syncPreferences = syncPrefs,
            connectivityMonitor = ConnectivityMonitor(baseContext),
            sessionPreferences = sessionPrefs,
            ownerCloudAuthGateway = null,
            tenantTransport = transport,
            pendingRevocationStore = null
        )
        return DeviceNode(
            dir = dir,
            context = isolatedCtx,
            db = db,
            sessionPrefs = sessionPrefs,
            syncPrefs = syncPrefs,
            syncService = syncService,
            conflictService = ConflictResolutionService(db),
            ownerId = ownerId,
            dairyId = dairyId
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

    @Test
    fun `keep local resolves and pushes conflict for all financial and master entity types`() = runBlocking {
        val cloud = InMemoryCloudTransport()
        val deviceA = newDevice("A", cloud)
        val deviceB = newDevice("B", cloud)

        val now = 1_760_000_000_000L
        // Seed shared baseline on A and sync to cloud & B
        val custA = CustomerEntity(
            customerCode = "CUST-1001",
            customerName = "Ramesh Patil",
            mobileNumber = "9000001001",
            normalizedMobileNumber = "9000001001",
            village = "Baramati",
            milkType = "COW",
            accountStartDate = "2026-12-01",
            status = "ACTIVE",
            createdAt = now,
            updatedAt = now,
            recordVersion = 1,
            syncStatus = SyncRecordStatus.PENDING.name,
            syncUuid = "CUST-UUID-1001",
            ownerId = deviceA.ownerId,
            dairyId = deviceA.dairyId
        )
        val custAId = deviceA.db.tenantSyncDao().insertCustomer(custA)
        SyncQueueEnqueuer.enqueueCustomer(deviceA.db, custA.copy(customerId = custAId), "CREATE")

        val colA = MilkCollectionEntity(
            customerId = custAId,
            customerCodeSnapshot = "CUST-1001",
            customerNameSnapshot = "Ramesh Patil",
            mobileNumberSnapshot = "9000001001",
            collectionDate = "2026-12-10",
            session = "MORNING",
            milkType = "COW",
            liters = 10.0,
            fat = 4.2,
            snf = 8.5,
            ratePerLiter = "40.00",
            totalAmount = "400.00",
            rateStatus = "CALCULATED",
            createdAt = now,
            modifiedAt = now,
            recordVersion = 1,
            syncStatus = SyncRecordStatus.PENDING.name,
            syncUuid = "COL-UUID-1001"
        )
        val colAId = deviceA.db.tenantSyncDao().insertMilkCollection(colA)
        SyncQueueEnqueuer.enqueueMilkCollection(deviceA.db, colA.copy(collectionId = colAId), "CREATE")

        val txA = CustomerLedgerTransactionEntity(
            customerId = custAId,
            transactionDate = "2026-12-10",
            transactionType = "PAYMENT_PAID",
            creditAmount = "0.00",
            debitAmount = "200.00",
            description = "Cash payment",
            paymentMode = "CASH",
            status = "POSTED",
            createdAt = now,
            updatedAt = now,
            recordVersion = 1,
            syncStatus = SyncRecordStatus.PENDING.name,
            syncUuid = "TX-UUID-1001"
        )
        val txAId = deviceA.db.tenantSyncDao().insertLedgerTx(txA)
        SyncQueueEnqueuer.enqueueLedgerTransaction(deviceA.db, txA.copy(transactionId = txAId), "CREATE")

        val advA = CustomerAdvanceEntity(
            customerId = custAId,
            advanceDate = "2026-12-10",
            originalAmount = "1000.00",
            remainingAmount = "1000.00",
            paymentMode = "CASH",
            status = "ACTIVE",
            createdAt = now,
            updatedAt = now,
            recordVersion = 1,
            syncStatus = SyncRecordStatus.PENDING.name,
            syncUuid = "ADV-UUID-1001"
        )
        val advAId = deviceA.db.tenantSyncDao().insertAdvance(advA)
        SyncQueueEnqueuer.enqueueAdvance(deviceA.db, advA.copy(advanceId = advAId), "CREATE")

        val prodA = FeedProductEntity(
            ownerId = deviceA.ownerId,
            dairyId = deviceA.dairyId,
            productCode = "FP-001",
            productName = "Cattle Pellets",
            normalizedName = "cattle pellets",
            category = "CATTLE_FEED",
            unit = "BAG",
            purchasePrice = "1100.00",
            sellingPrice = "1300.00",
            stockQuantity = 10.0,
            lowStockThreshold = 5.0,
            createdAt = now,
            updatedAt = now,
            recordVersion = 1,
            syncStatus = SyncRecordStatus.PENDING.name,
            syncUuid = "FP-UUID-1001"
        )
        val prodAId = deviceA.db.tenantSyncDao().insertFeedProduct(prodA)
        SyncQueueEnqueuer.enqueueFeedProduct(deviceA.db, prodA.copy(productId = prodAId), "CREATE")

        val orderA = FeedOrderEntity(
            ownerId = deviceA.ownerId,
            dairyId = deviceA.dairyId,
            orderNumber = "ORD-1001",
            customerId = custAId,
            customerCodeSnapshot = "CUST-1001",
            customerNameSnapshot = "Ramesh Patil",
            customerMobileSnapshot = "9000001001",
            saleDate = "2026-12-10",
            totalAmount = "1300.00",
            paidAtSaleAmount = "300.00",
            paidLaterAmount = "0.00",
            billDeductedAmount = "0.00",
            pendingDueAmount = "1000.00",
            settlementMode = "PARTIAL",
            status = "COMPLETED",
            createdAt = now,
            updatedAt = now,
            recordVersion = 1,
            syncStatus = SyncRecordStatus.PENDING.name,
            syncUuid = "ORD-UUID-1001"
        )
        val orderAId = deviceA.db.tenantSyncDao().insertFeedOrder(orderA)
        val orderItemsA = listOf(
            FeedOrderItemEntity(
                orderId = orderAId,
                productId = prodAId,
                productNameSnapshot = "Cattle Pellets",
                unitSnapshot = "BAG",
                quantity = 1.0,
                unitPrice = "1300.00",
                lineTotal = "1300.00"
            )
        )
        deviceA.db.tenantSyncDao().insertFeedOrderItems(orderItemsA)
        SyncQueueEnqueuer.enqueueFeedOrder(deviceA.db, orderA.copy(orderId = orderAId), orderItemsA, "CREATE")

        val expA = DairyExpenseEntity(
            ownerId = deviceA.ownerId,
            dairyId = deviceA.dairyId,
            expenseNumber = "EXP-1001",
            expenseDate = "2026-12-10",
            category = "TRANSPORT",
            title = "Fuel",
            amount = "500.00",
            paymentMode = "CASH",
            paymentStatus = "PAID",
            createdBy = "Owner",
            updatedBy = "Owner",
            createdAt = now,
            updatedAt = now,
            recordVersion = 1,
            syncStatus = SyncRecordStatus.PENDING.name,
            syncUuid = "EXP-UUID-1001"
        )
        val expAId = deviceA.db.tenantSyncDao().insertDairyExpense(expA)
        SyncQueueEnqueuer.enqueueDairyExpense(deviceA.db, expA.copy(expenseId = expAId), "CREATE")

        val incA = DairyIncomeEntity(
            ownerId = deviceA.ownerId,
            dairyId = deviceA.dairyId,
            incomeNumber = "INC-1001",
            incomeTitle = "Bulk Sale",
            incomeCategory = "MILK_SALE",
            amount = "2500.00",
            incomeDate = "2026-12-10",
            paymentMode = "UPI",
            transactionStatus = "POSTED",
            createdBy = "Owner",
            updatedBy = "Owner",
            createdAt = now,
            updatedAt = now,
            recordVersion = 1,
            syncStatus = SyncRecordStatus.PENDING.name,
            syncUuid = "INC-UUID-1001"
        )
        val incAId = deviceA.db.tenantSyncDao().insertDairyIncome(incA)
        SyncQueueEnqueuer.enqueueDairyIncome(deviceA.db, incA.copy(incomeId = incAId), "CREATE")

        assertTrue(deviceA.syncService.syncPendingQueue() is SyncRunResult.Completed)
        assertTrue(deviceB.syncService.syncPendingQueue() is SyncRunResult.Completed)

        // Simultaneous edits on Device B (pushed first at v2) and Device A (offline at v2)
        val bSync = deviceB.db.tenantSyncDao()
        bSync.getCustomerBySyncUuid("CUST-UUID-1001")!!.let {
            val u = it.copy(village = "Satara", recordVersion = 2, syncStatus = SyncRecordStatus.PENDING.name)
            bSync.updateCustomer(u); SyncQueueEnqueuer.enqueueCustomer(deviceB.db, u, "UPDATE")
        }
        bSync.getMilkCollectionBySyncUuid("COL-UUID-1001")!!.let {
            val u = it.copy(liters = 11.0, totalAmount = "440.00", recordVersion = 2, syncStatus = SyncRecordStatus.PENDING.name)
            bSync.updateMilkCollection(u); SyncQueueEnqueuer.enqueueMilkCollection(deviceB.db, u, "UPDATE")
        }
        bSync.getLedgerTxBySyncUuid("TX-UUID-1001")!!.let {
            val u = it.copy(debitAmount = "250.00", recordVersion = 2, syncStatus = SyncRecordStatus.PENDING.name)
            bSync.updateLedgerTx(u); SyncQueueEnqueuer.enqueueLedgerTransaction(deviceB.db, u, "UPDATE")
        }
        bSync.getAdvanceBySyncUuid("ADV-UUID-1001")!!.let {
            val u = it.copy(remainingAmount = "700.00", recordVersion = 2, syncStatus = SyncRecordStatus.PENDING.name)
            bSync.updateAdvance(u); SyncQueueEnqueuer.enqueueAdvance(deviceB.db, u, "UPDATE")
        }
        bSync.getFeedOrderByKey("ORD-UUID-1001", deviceB.ownerId, "ORD-1001")!!.let {
            val u = it.copy(paidLaterAmount = "200.00", pendingDueAmount = "800.00", recordVersion = 2, syncStatus = SyncRecordStatus.PENDING.name)
            val items = deviceB.db.animalFeedDao().getOrderItems(it.orderId)
            bSync.updateFeedOrder(u); SyncQueueEnqueuer.enqueueFeedOrder(deviceB.db, u, items, "UPDATE")
        }
        bSync.getDairyExpenseByKey("EXP-UUID-1001", deviceB.ownerId, "EXP-1001")!!.let {
            val u = it.copy(amount = "550.00", recordVersion = 2, syncStatus = SyncRecordStatus.PENDING.name)
            bSync.updateDairyExpense(u); SyncQueueEnqueuer.enqueueDairyExpense(deviceB.db, u, "UPDATE")
        }
        bSync.getDairyIncomeByKey("INC-UUID-1001", deviceB.ownerId, "INC-1001")!!.let {
            val u = it.copy(amount = "2600.00", recordVersion = 2, syncStatus = SyncRecordStatus.PENDING.name)
            bSync.updateDairyIncome(u); SyncQueueEnqueuer.enqueueDairyIncome(deviceB.db, u, "UPDATE")
        }
        val pushB = deviceB.syncService.syncPendingQueue() as SyncRunResult.Completed
        assertEquals(0, pushB.conflictCount)

        // Device A edits the exact same 7 records offline to v2 with different values
        val aSync = deviceA.db.tenantSyncDao()
        aSync.getCustomerBySyncUuid("CUST-UUID-1001")!!.let {
            val u = it.copy(village = "Kolhapur", recordVersion = 2, syncStatus = SyncRecordStatus.PENDING.name)
            aSync.updateCustomer(u); SyncQueueEnqueuer.enqueueCustomer(deviceA.db, u, "UPDATE")
        }
        aSync.getMilkCollectionBySyncUuid("COL-UUID-1001")!!.let {
            val u = it.copy(liters = 12.0, totalAmount = "480.00", recordVersion = 2, syncStatus = SyncRecordStatus.PENDING.name)
            aSync.updateMilkCollection(u); SyncQueueEnqueuer.enqueueMilkCollection(deviceA.db, u, "UPDATE")
        }
        aSync.getLedgerTxBySyncUuid("TX-UUID-1001")!!.let {
            val u = it.copy(debitAmount = "300.00", recordVersion = 2, syncStatus = SyncRecordStatus.PENDING.name)
            aSync.updateLedgerTx(u); SyncQueueEnqueuer.enqueueLedgerTransaction(deviceA.db, u, "UPDATE")
        }
        aSync.getAdvanceBySyncUuid("ADV-UUID-1001")!!.let {
            val u = it.copy(remainingAmount = "600.00", recordVersion = 2, syncStatus = SyncRecordStatus.PENDING.name)
            aSync.updateAdvance(u); SyncQueueEnqueuer.enqueueAdvance(deviceA.db, u, "UPDATE")
        }
        aSync.getFeedOrderByKey("ORD-UUID-1001", deviceA.ownerId, "ORD-1001")!!.let {
            val u = it.copy(paidLaterAmount = "400.00", pendingDueAmount = "600.00", recordVersion = 2, syncStatus = SyncRecordStatus.PENDING.name)
            val items = deviceA.db.animalFeedDao().getOrderItems(it.orderId)
            aSync.updateFeedOrder(u); SyncQueueEnqueuer.enqueueFeedOrder(deviceA.db, u, items, "UPDATE")
        }
        aSync.getDairyExpenseByKey("EXP-UUID-1001", deviceA.ownerId, "EXP-1001")!!.let {
            val u = it.copy(amount = "625.50", recordVersion = 2, syncStatus = SyncRecordStatus.PENDING.name)
            aSync.updateDairyExpense(u); SyncQueueEnqueuer.enqueueDairyExpense(deviceA.db, u, "UPDATE")
        }
        aSync.getDairyIncomeByKey("INC-UUID-1001", deviceA.ownerId, "INC-1001")!!.let {
            val u = it.copy(amount = "2750.25", recordVersion = 2, syncStatus = SyncRecordStatus.PENDING.name)
            aSync.updateDairyIncome(u); SyncQueueEnqueuer.enqueueDairyIncome(deviceA.db, u, "UPDATE")
        }

        // Sync A -> ALL 7 conflicts detected, none silently overwritten
        deviceA.syncService.syncPendingQueue()
        val conflicts = deviceA.db.syncQueueDao().getConflictItems()
        assertEquals(7, conflicts.size)

        // USE_REMOTE must be blocked on ALL 6 financial-protected records
        for (c in conflicts) {
            if (c.entityType != SyncEntityType.CUSTOMER.name) {
                assertTrue(
                    "USE_REMOTE should fail for ${c.entityType}",
                    deviceA.conflictService.resolveConflict(c.queueId, ConflictResolutionChoice.USE_REMOTE, "Attempt").isFailure
                )
            }
        }

        // Resolve ALL 7 via KEEP_LOCAL -> every entity must bump to v3 and push CONFLICT_RESOLVED
        for (c in conflicts) {
            val res = deviceA.conflictService.resolveConflict(c.queueId, ConflictResolutionChoice.KEEP_LOCAL, "Owner verified local")
            assertTrue("KEEP_LOCAL failed for ${c.entityType}: ${res.exceptionOrNull()}", res.isSuccess)
        }
        assertEquals(0, deviceA.db.syncQueueDao().getConflictItems().size)

        // Push resolved v3 mutations from A, then pull onto B
        val pushResolvedA = deviceA.syncService.syncPendingQueue() as SyncRunResult.Completed
        assertEquals(0, pushResolvedA.failedCount)
        assertEquals(0, pushResolvedA.conflictCount)
        val pullB = deviceB.syncService.syncPendingQueue() as SyncRunResult.Completed
        assertEquals(0, pullB.failedCount)
        assertEquals(0, pullB.conflictCount)

        // Exact BigDecimal financial consistency verified across BOTH devices at v3!
        assertEquals("Kolhapur", bSync.getCustomerBySyncUuid("CUST-UUID-1001")?.village)
        assertEquals(3, bSync.getCustomerBySyncUuid("CUST-UUID-1001")?.recordVersion)
        assertEquals(0, BigDecimal("480.00").compareTo(BigDecimal(bSync.getMilkCollectionBySyncUuid("COL-UUID-1001")!!.totalAmount)))
        assertEquals(3, bSync.getMilkCollectionBySyncUuid("COL-UUID-1001")?.recordVersion)
        assertEquals(0, BigDecimal("300.00").compareTo(BigDecimal(bSync.getLedgerTxBySyncUuid("TX-UUID-1001")!!.debitAmount)))
        assertEquals(3, bSync.getLedgerTxBySyncUuid("TX-UUID-1001")?.recordVersion)
        assertEquals(0, BigDecimal("600.00").compareTo(BigDecimal(bSync.getAdvanceBySyncUuid("ADV-UUID-1001")!!.remainingAmount)))
        assertEquals(3, bSync.getAdvanceBySyncUuid("ADV-UUID-1001")?.recordVersion)
        assertEquals(0, BigDecimal("600.00").compareTo(BigDecimal(bSync.getFeedOrderByKey("ORD-UUID-1001", deviceB.ownerId, "ORD-1001")!!.pendingDueAmount)))
        assertEquals(3, bSync.getFeedOrderByKey("ORD-UUID-1001", deviceB.ownerId, "ORD-1001")?.recordVersion)
        assertEquals(0, BigDecimal("625.50").compareTo(BigDecimal(bSync.getDairyExpenseByKey("EXP-UUID-1001", deviceB.ownerId, "EXP-1001")!!.amount)))
        assertEquals(3, bSync.getDairyExpenseByKey("EXP-UUID-1001", deviceB.ownerId, "EXP-1001")?.recordVersion)
        assertEquals(0, BigDecimal("2750.25").compareTo(BigDecimal(bSync.getDairyIncomeByKey("INC-UUID-1001", deviceB.ownerId, "INC-1001")!!.amount)))
        assertEquals(3, bSync.getDairyIncomeByKey("INC-UUID-1001", deviceB.ownerId, "INC-1001")?.recordVersion)
    }

    @Test
    fun `pull conflict is persisted deduplicated across repeated syncs and survives restart`() = runBlocking {
        val dbName = "phase17e_restart_${UUID.randomUUID().toString().take(6)}.db"
        baseContext.deleteDatabase(dbName)
        val cloud = InMemoryCloudTransport()
        val node1 = newDevice("Restart1", cloud, dbFileName = dbName)

        val cust = CustomerEntity(
            customerCode = "CUST-R1",
            customerName = "Local Unsynced Name",
            mobileNumber = "9000002001",
            normalizedMobileNumber = "9000002001",
            village = "Nashik",
            milkType = "COW",
            accountStartDate = "2026-12-01",
            status = "ACTIVE",
            createdAt = 1000L,
            updatedAt = 1000L,
            recordVersion = 2,
            syncStatus = SyncRecordStatus.PENDING.name,
            syncUuid = "CUST-R1-UUID",
            ownerId = node1.ownerId,
            dairyId = node1.dairyId
        )
        val localCustId = node1.db.tenantSyncDao().insertCustomer(cust)
        val applier = TenantRecordApplier(node1.db)

        val remoteConflict = RemoteTenantRecord(
            recordKey = "CUSTOMER_CUST-R1-UUID",
            tenantDairyId = tenantId,
            ownerUid = ownerUid,
            entityType = SyncEntityType.CUSTOMER.name,
            localRecordId = localCustId,
            syncUuid = "CUST-R1-UUID",
            recordVersion = 2, // equal-version concurrent offline edit!
            deleted = false,
            financialProtected = false,
            checksumSha256 = SyncQueueEnqueuer.sha256Hex("remote-v2"),
            payloadJson = JSONObject().apply {
                put("customerCode", "CUST-R1")
                put("customerName", "Remote Concurrent Name")
                put("mobileNumber", "9000002001")
                put("village", "Nagpur")
                put("passwordHash", "secret-should-be-scrubbed")
                put("authToken", "tok-123")
            }.toString(),
            lastOperationId = "OP_REMOTE_OTHER_DEV",
            updatedAtMillis = 1_760_000_050_000L
        )

        // Apply twice -> conflict persisted once (deduplicated!), sensitive keys scrubbed!
        val first = applier.applyRemoteBatch(tenantId, node1.ownerId, node1.dairyId, listOf(remoteConflict))
        val second = applier.applyRemoteBatch(tenantId, node1.ownerId, node1.dairyId, listOf(remoteConflict))
        assertEquals(1, first.conflictCount)
        assertEquals(1, second.conflictCount)
        assertEquals(1, node1.db.syncQueueDao().getConflictItems().size)
        assertEquals("Local Unsynced Name", node1.db.customerDao().getCustomerById(localCustId)?.customerName)
        assertEquals(SyncRecordStatus.CONFLICT.name, node1.db.customerDao().getCustomerById(localCustId)?.syncStatus)

        val savedRemote = node1.db.syncQueueDao().getConflictItems().first().conflictRemoteJson.orEmpty()
        assertFalse(savedRemote.contains("secret-should-be-scrubbed"))
        assertFalse(savedRemote.contains("tok-123"))

        // Simulate app restart by closing DB and reopening from disk
        node1.db.close()
        activeDbs.remove(node1.db)
        val node2 = newDevice("Restart2", cloud, dbFileName = dbName)
        val afterRestart = node2.db.syncQueueDao().getConflictItems()
        assertEquals(1, afterRestart.size)
        assertEquals("Local Unsynced Name", node2.db.customerDao().getCustomerById(localCustId)?.customerName)

        // Repeated sync while offline/online keeps conflict intact (does not discard it)
        node2.db.syncQueueDao().markAllFailedAsPending(System.currentTimeMillis())
        assertEquals(1, node2.db.syncQueueDao().getConflictItems().size)

        // Clean up disk DB
        node2.db.close()
        activeDbs.remove(node2.db)
        baseContext.deleteDatabase(dbName)
        Unit
    }

    @Test
    fun `soft delete versus update conflict and remote soft delete metadata preserved`() = runBlocking {
        val cloud = InMemoryCloudTransport()
        val device = newDevice("SoftDel", cloud)

        // 1. CUSTOMER: local SYNCED active v2 vs remote soft-deleted v2 -> detected as CONFLICT
        val cust = CustomerEntity(
            customerCode = "CUST-SD1",
            customerName = "Sunita More",
            mobileNumber = "9000003001",
            normalizedMobileNumber = "9000003001",
            village = "Solapur",
            milkType = "BUFFALO",
            accountStartDate = "2026-12-01",
            status = "ACTIVE",
            isDeleted = false,
            createdAt = 1000L,
            updatedAt = 1000L,
            recordVersion = 2,
            syncStatus = SyncRecordStatus.SYNCED.name,
            syncUuid = "CUST-SD1-UUID",
            ownerId = device.ownerId,
            dairyId = device.dairyId
        )
        val custId = device.db.tenantSyncDao().insertCustomer(cust)
        val remoteDeleted = RemoteTenantRecord(
            recordKey = "CUSTOMER_CUST-SD1-UUID",
            tenantDairyId = tenantId,
            ownerUid = ownerUid,
            entityType = SyncEntityType.CUSTOMER.name,
            localRecordId = custId,
            syncUuid = "CUST-SD1-UUID",
            recordVersion = 2,
            deleted = true,
            financialProtected = false,
            checksumSha256 = SyncQueueEnqueuer.sha256Hex("sd-remote"),
            payloadJson = JSONObject().apply {
                put("customerCode", "CUST-SD1")
                put("customerName", "Sunita More")
                put("mobileNumber", "9000003001")
                put("village", "Solapur")
                put("isDeleted", true)
                put("deletedAt", 1_760_000_099_000L)
                put("deletedBy", "Device B")
                put("deletionReason", "Moved away")
            }.toString(),
            lastOperationId = "OP_SD_REMOTE",
            updatedAtMillis = 1_760_000_099_000L
        )
        val summary = TenantRecordApplier(device.db).applyRemoteBatch(
            tenantId, device.ownerId, device.dairyId, listOf(remoteDeleted)
        )
        assertEquals(1, summary.conflictCount)
        assertFalse(device.db.customerDao().getCustomerById(custId)!!.isDeleted)

        val conflictItem = device.db.syncQueueDao().getConflictItems().single()
        // Accepting remote preserves full soft-delete metadata
        assertTrue(device.conflictService.resolveConflict(conflictItem.queueId, ConflictResolutionChoice.USE_REMOTE, "Confirmed moved").isSuccess)
        val afterUseRemote = device.db.customerDao().getCustomerById(custId)!!
        assertTrue(afterUseRemote.isDeleted)
        assertEquals(1_760_000_099_000L, afterUseRemote.deletedAt)
        assertEquals("Device B", afterUseRemote.deletedBy)
        assertEquals("Moved away", afterUseRemote.deletionReason)

        // 2. RATE_CHART: USE_REMOTE respects isDeleted and refuses overwrite when isLockedUsed == true
        val chart = RateChartEntity(
            chartName = "Cow Chart 1",
            milkType = "COW",
            effectiveFrom = "2026-12-01",
            chartVersion = 1,
            status = "ACTIVE",
            isLockedUsed = true,
            createdBy = "Owner",
            updatedBy = "Owner",
            createdAt = 1000L,
            updatedAt = 1000L,
            recordVersion = 2,
            syncStatus = SyncRecordStatus.PENDING.name,
            syncUuid = "RCHART-LOCK-1"
        )
        val chartId = device.db.rateChartDao().insertChart(chart)
        val chartConflictId = device.db.syncQueueDao().insert(
            SyncQueueEntity(
                operationId = "OP_RCHART_LOCK_CONFLICT",
                entityType = SyncEntityType.RATE_CHART.name,
                localRecordId = chartId.toString(),
                syncUuid = "RCHART-LOCK-1",
                operationType = "UPDATE",
                payloadJson = "{}",
                recordVersion = 2,
                clientUpdatedAt = 1000L,
                isFinancialProtected = false, // intentionally false to verify defense-in-depth!
                status = SyncRecordStatus.CONFLICT.name,
                conflictLocalJson = """{"chartName":"Cow Chart 1"}""",
                conflictRemoteJson = """{"chartName":"Tampered","isDeleted":true}""",
                conflictRemoteVersion = 3,
                conflictDetectedAt = 2000L,
                createdAt = 1000L,
                updatedAt = 2000L
            )
        )
        assertTrue(device.conflictService.resolveConflict(chartConflictId, ConflictResolutionChoice.USE_REMOTE, "Try overwrite").isFailure)
        assertFalse(device.db.rateChartDao().getChartById(chartId)!!.isDeleted)
    }

    @Test
    fun `equal version CONFLICT_RESOLVED push race is blocked and missing KEEP_LOCAL fails cleanly`() = runBlocking {
        val cloud = InMemoryCloudTransport()
        val device = newDevice("Race", cloud)

        // Pre-populate cloud with v3 from another device's CONFLICT_RESOLVED
        cloud.pushRecord(
            TenantPushRequest(
                tenantDairyId = tenantId,
                ownerUid = ownerUid,
                recordKey = "CUSTOMER_RACE-UUID",
                operationId = "OP_B_RESOLVED_V3",
                entityType = SyncEntityType.CUSTOMER,
                localRecordId = 1L,
                syncUuid = "RACE-UUID",
                operationType = "CONFLICT_RESOLVED",
                recordVersion = 3,
                deleted = false,
                financialProtected = false,
                checksumSha256 = SyncQueueEnqueuer.sha256Hex("device-b-v3"),
                payloadJson = """{"customerName":"Device B Winner"}"""
            )
        )
        // Device A attempts CONFLICT_RESOLVED also at v3 with different checksum -> MUST CONFLICT, not overwrite!
        val pushResult = cloud.pushRecord(
            TenantPushRequest(
                tenantDairyId = tenantId,
                ownerUid = ownerUid,
                recordKey = "CUSTOMER_RACE-UUID",
                operationId = "OP_A_RESOLVED_V3",
                entityType = SyncEntityType.CUSTOMER,
                localRecordId = 1L,
                syncUuid = "RACE-UUID",
                operationType = "CONFLICT_RESOLVED",
                recordVersion = 3,
                deleted = false,
                financialProtected = false,
                checksumSha256 = SyncQueueEnqueuer.sha256Hex("device-a-v3"),
                payloadJson = """{"customerName":"Device A Loser"}"""
            )
        )
        assertTrue(pushResult is TenantPushResult.Conflict)
        assertTrue(cloud.records["CUSTOMER_RACE-UUID"]!!.payloadJson.contains("Device B Winner"))

        // Idempotent retry of already-committed operation returns AlreadyApplied
        val retryRes = cloud.pushRecord(
            TenantPushRequest(
                tenantDairyId = tenantId,
                ownerUid = ownerUid,
                recordKey = "CUSTOMER_RACE-UUID",
                operationId = "OP_B_RESOLVED_V3",
                entityType = SyncEntityType.CUSTOMER,
                localRecordId = 1L,
                syncUuid = "RACE-UUID",
                operationType = "CONFLICT_RESOLVED",
                recordVersion = 3,
                deleted = false,
                financialProtected = false,
                checksumSha256 = SyncQueueEnqueuer.sha256Hex("device-b-v3"),
                payloadJson = """{"customerName":"Device B Winner"}"""
            )
        )
        assertEquals(TenantPushResult.AlreadyApplied, retryRes)

        // KEEP_LOCAL for missing local record MUST fail rather than falsely marking SYNCED
        val missingConflictId = device.db.syncQueueDao().insert(
            SyncQueueEntity(
                operationId = "OP_MISSING_CUST_CONFLICT",
                entityType = SyncEntityType.CUSTOMER.name,
                localRecordId = "99999",
                syncUuid = "CUST_MISSING_99999",
                operationType = "UPDATE",
                payloadJson = """{"customerName":"Ghost"}""",
                recordVersion = 2,
                clientUpdatedAt = 1000L,
                isFinancialProtected = false,
                status = SyncRecordStatus.CONFLICT.name,
                conflictLocalJson = """{"customerName":"Ghost"}""",
                conflictRemoteJson = """{"customerName":"Remote"}""",
                conflictRemoteVersion = 3,
                conflictDetectedAt = 2000L,
                createdAt = 1000L,
                updatedAt = 2000L
            )
        )
        assertTrue(device.conflictService.resolveConflict(missingConflictId, ConflictResolutionChoice.KEEP_LOCAL, "Try keep missing").isFailure)
        assertEquals(SyncRecordStatus.CONFLICT.name, device.db.syncQueueDao().getById(missingConflictId)?.status)

        // Verify Audit log sanitization on conflict resolution
        val validCustId = device.db.tenantSyncDao().insertCustomer(
            CustomerEntity(
                customerCode = "CUST-AUD",
                customerName = "Audit Cust",
                mobileNumber = "9000004001",
                normalizedMobileNumber = "9000004001",
                village = "Pune",
                milkType = "COW",
                accountStartDate = "2026-12-01",
                status = "ACTIVE",
                createdAt = 1000L,
                updatedAt = 1000L,
                recordVersion = 2,
                syncStatus = SyncRecordStatus.CONFLICT.name,
                syncUuid = "CUST-AUD-UUID",
                ownerId = device.ownerId,
                dairyId = device.dairyId
            )
        )
        val audConflictId = device.db.syncQueueDao().insert(
            SyncQueueEntity(
                operationId = "OP_AUD_CONFLICT",
                entityType = SyncEntityType.CUSTOMER.name,
                localRecordId = validCustId.toString(),
                syncUuid = "CUST-AUD-UUID",
                operationType = "UPDATE",
                payloadJson = """{"customerName":"Audit Cust"}""",
                recordVersion = 2,
                clientUpdatedAt = 1000L,
                isFinancialProtected = false,
                status = SyncRecordStatus.CONFLICT.name,
                conflictLocalJson = """{"customerName":"Audit Cust","password":"leak-local"}""",
                conflictRemoteJson = """{"customerName":"Remote Cust","recoveryKey":"leak-remote"}""",
                conflictRemoteVersion = 3,
                conflictDetectedAt = 2000L,
                createdAt = 1000L,
                updatedAt = 2000L
            )
        )
        assertTrue(device.conflictService.resolveConflict(audConflictId, ConflictResolutionChoice.KEEP_LOCAL, "Clean audit").isSuccess)
        val auditRows = device.db.auditHistoryDao().observeAllAudits(20).first()
            .filter { it.moduleName == AuditModule.SYNC.name && it.actionType == AuditActionType.CONFLICT_RESOLVED.name }
        assertEquals(1, auditRows.size)
        assertFalse(auditRows[0].previousValue.orEmpty().contains("leak-remote"))
        assertFalse(auditRows[0].newValue.orEmpty().contains("leak-local"))
        assertNotNull(auditRows[0].diffSummary)
        assertNull(device.db.syncQueueDao().findConflictForRecord(SyncEntityType.CUSTOMER.name, validCustId.toString()))
    }
}

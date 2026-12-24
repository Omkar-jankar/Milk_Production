package com.omkar.dairy

import android.content.Context
import android.content.ContextWrapper
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import com.omkar.dairy.data.entity.ApplicationActivityEntity
import com.omkar.dairy.data.entity.AuthSessionEntity
import com.omkar.dairy.data.entity.CustomerEntity
import com.omkar.dairy.data.entity.CustomerLedgerTransactionEntity
import com.omkar.dairy.data.entity.DairyExpenseEntity
import com.omkar.dairy.data.entity.DairyIncomeEntity
import com.omkar.dairy.data.entity.DairyProfileEntity
import com.omkar.dairy.data.entity.MilkCollectionEntity
import com.omkar.dairy.data.entity.MilkSaleEntity
import com.omkar.dairy.data.entity.OwnerEntity
import com.omkar.dairy.data.entity.RegisteredDeviceEntity
import com.omkar.dairy.data.local.KeystoreCryptoManager
import com.omkar.dairy.data.local.OmkarDairyDatabase
import com.omkar.dairy.data.local.SessionPreferences
import com.omkar.dairy.data.owner.CloudOwnerDeviceRecord
import com.omkar.dairy.data.owner.CloudOwnerProfile
import com.omkar.dairy.data.owner.CloudOwnerSessionRecord
import com.omkar.dairy.data.owner.OwnerCloudAuthGateway
import com.omkar.dairy.data.owner.OwnerCloudProvisionResult
import com.omkar.dairy.data.owner.OwnerCloudSignInResult
import com.omkar.dairy.data.owner.OwnerCloudStatusCheck
import com.omkar.dairy.domain.model.AccountStatus
import com.omkar.dairy.data.repository.DairyFinanceRepositoryImpl
import com.omkar.dairy.data.sync.FirestoreSyncService
import com.omkar.dairy.data.sync.RemoteTenantRecord
import com.omkar.dairy.data.sync.SyncPreferences
import com.omkar.dairy.data.sync.TenantCloudSyncTransport
import com.omkar.dairy.data.sync.TenantPushRequest
import com.omkar.dairy.data.sync.TenantPushResult
import com.omkar.dairy.data.sync.TenantRecordApplier
import com.omkar.dairy.domain.model.CollectionSession
import com.omkar.dairy.domain.model.MilkCollection
import com.omkar.dairy.domain.model.MilkType
import com.omkar.dairy.domain.model.RateStatus
import com.omkar.dairy.domain.model.SessionRole
import com.omkar.dairy.domain.model.SyncEntityType
import com.omkar.dairy.domain.model.SyncRecordStatus
import com.omkar.dairy.presentation.customerportal.computeCustomerDateMilkSummary
import com.omkar.dairy.utils.ConnectivityMonitor
import com.omkar.dairy.utils.DateTimeFormatterUtil
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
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
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.system.measureNanoTime

/**
 * Phase 17F synthetic-only performance, query-plan, Spark quota, and concurrency benchmarks.
 * Uses zero production data and zero live Firebase calls.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase17FPerformanceBenchmarkTest {

    private lateinit var baseContext: Context
    private lateinit var tempRoot: File
    private val activeDbs = mutableListOf<OmkarDairyDatabase>()
    private val activeScopes = mutableListOf<CoroutineScope>()

    @Before
    fun setUp() {
        baseContext = ApplicationProvider.getApplicationContext()
        tempRoot = File(baseContext.cacheDir, "phase17f_${UUID.randomUUID().toString().take(8)}").apply {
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

    private fun newDb(): OmkarDairyDatabase {
        return Room.inMemoryDatabaseBuilder(baseContext, OmkarDairyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
            .also { activeDbs.add(it) }
    }

    private fun newScope(): CoroutineScope =
        CoroutineScope(SupervisorJob() + Dispatchers.IO).also { activeScopes.add(it) }

    private fun newSyncPrefs(label: String): SyncPreferences {
        val file = File(tempRoot, "sync_${label}_${UUID.randomUUID().toString().take(6)}.preferences_pb")
        val ds = PreferenceDataStoreFactory.create(scope = newScope(), produceFile = { file })
        return SyncPreferences(baseContext, dataStoreOverride = ds)
    }

    private fun newSessionPrefs(label: String): SessionPreferences {
        val file = File(tempRoot, "sess_${label}_${UUID.randomUUID().toString().take(6)}.preferences_pb")
        val ds = PreferenceDataStoreFactory.create(scope = newScope(), produceFile = { file })
        val crypto = KeystoreCryptoManager()
        return SessionPreferences(baseContext, crypto, dataStoreOverride = ds)
    }

    private fun setOnline(context: Context, online: Boolean) {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val shadowCm = shadowOf(cm)
        val caps = ShadowNetworkCapabilities.newInstance()
        if (online) {
            shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            shadowOf(caps).addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
        }
        val activeNetwork: Network? = cm.activeNetwork
        if (activeNetwork != null) {
            shadowCm.setNetworkCapabilities(activeNetwork, caps)
        }
    }

    private suspend fun seedOwner(db: OmkarDairyDatabase, ownerId: Long = 1L, dairyCode: String = "DRY-17F-01"): Long {
        val now = System.currentTimeMillis()
        val existingOwner = db.ownerDao().getOwnerById(ownerId)
        if (existingOwner == null) {
            db.ownerDao().insertOwner(
                OwnerEntity(
                    ownerId = ownerId,
                    ownerCode = "OWN-${ownerId.toString().padStart(3, '0')}",
                    ownerName = "Synthetic Owner $ownerId",
                    mobileNumber = "90000${ownerId.toString().padStart(5, '0')}",
                    passwordHash = "synthetic-hash",
                    recoveryKeyHash = "synthetic-recovery",
                    firebaseUid = "uid-owner-$ownerId",
                    tenantDairyId = dairyCode,
                    accountStatus = AccountStatus.ACTIVE.name,
                    sessionVersion = 1L,
                    createdAt = now,
                    updatedAt = now
                )
            )
        }
        return db.dairyProfileDao().upsertDairyProfile(
            DairyProfileEntity(
                dairyId = ownerId,
                ownerId = ownerId,
                dairyName = "Synthetic Dairy $ownerId",
                dairyCode = dairyCode,
                tenantDairyCode = dairyCode,
                ownerName = "Synthetic Owner $ownerId",
                mobileNumber = "90000${ownerId.toString().padStart(5, '0')}",
                address = "Line 1",
                village = "Village $ownerId",
                taluka = "Taluka",
                district = "Pune",
                state = "Maharashtra",
                createdAt = now,
                updatedAt = now
            )
        )
    }

    private suspend fun seedLargeDataset(
        db: OmkarDairyDatabase,
        ownerId: Long = 1L,
        dairyId: Long = 1L,
        customerCount: Int = 1_000,
        collectionsPerCustomer: Int = 3
    ): ExpectedTotals {
        val now = System.currentTimeMillis()
        val today = DateTimeFormatterUtil.todayIsoDate()
        val monthPrefix = today.take(7)
        val prevMonthDate = "2025-05-15"
        var totalIncome = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)
        var totalExpenses = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)
        var totalPendingExpenses = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)
        var pendingExpenseCount = 0
        var totalLiters = 0.0
        val customerIds = mutableListOf<Long>()

        db.withTransaction {
            val custDao = db.customerDao()
            for (i in 1..customerCount) {
                val code = "C${i.toString().padStart(4, '0')}"
                val village = "Village${i % 15}"
                val milkType = if (i % 2 == 0) "COW" else "BUFFALO"
                val id = custDao.insertCustomer(
                    CustomerEntity(
                        customerCode = code,
                        customerName = "Farmer $i $village",
                        mobileNumber = "98${i.toString().padStart(8, '0')}",
                        normalizedMobileNumber = "98${i.toString().padStart(8, '0')}",
                        village = village,
                        milkType = milkType,
                        accountStartDate = "2025-01-01",
                        status = if (i % 10 == 0) "INACTIVE" else "ACTIVE",
                        createdAt = now - i * 1000L,
                        updatedAt = now - i * 1000L,
                        syncUuid = "cust-$ownerId-$i",
                        ownerId = ownerId,
                        dairyId = dairyId
                    )
                )
                customerIds.add(id)
            }

            val collDao = db.milkCollectionDao()
            val ledgerDao = db.customerLedgerDao()
            for ((idx, cid) in customerIds.withIndex()) {
                val i = idx + 1
                val code = "C${i.toString().padStart(4, '0')}"
                for (c in 0 until collectionsPerCustomer) {
                    val isToday = (c == 0 && i <= 200)
                    val date = when {
                        isToday -> today
                        c == 1 -> "$monthPrefix-${((i % 20) + 1).toString().padStart(2, '0')}"
                        else -> prevMonthDate
                    }
                    val liters = 5.0 + ((i + c) % 10) * 0.5
                    val rate = if (i % 2 == 0) "36.00" else "52.00"
                    val amt = BigDecimal(liters.toString()).multiply(BigDecimal(rate)).setScale(2, RoundingMode.HALF_UP)
                    totalLiters += liters
                    val collId = collDao.insert(
                        MilkCollectionEntity(
                            customerId = cid,
                            customerCodeSnapshot = code,
                            customerNameSnapshot = "Farmer $i",
                            mobileNumberSnapshot = "98${i.toString().padStart(8, '0')}",
                            collectionDate = date,
                            session = if (c % 2 == 0) "MORNING" else "EVENING",
                            milkType = if (i % 2 == 0) "COW" else "BUFFALO",
                            liters = liters,
                            fat = 4.2,
                            snf = 8.5,
                            ratePerLiter = rate,
                            totalAmount = amt.toPlainString(),
                            rateStatus = "CALCULATED",
                            createdAt = now - (i * 10L + c),
                            modifiedAt = now - (i * 10L + c),
                            syncUuid = "mc-$ownerId-$i-$c"
                        )
                    )
                    if (c == 0) {
                        ledgerDao.insert(
                            CustomerLedgerTransactionEntity(
                                customerId = cid,
                                transactionDate = date,
                                transactionType = "MILK_COLLECTION",
                                creditAmount = amt.toPlainString(),
                                debitAmount = "0.00",
                                description = "Milk $date",
                                sourceType = "MILK_COLLECTION",
                                sourceId = collId,
                                status = "POSTED",
                                createdAt = now - i,
                                updatedAt = now - i,
                                syncUuid = "ltx-$ownerId-$i"
                            )
                        )
                    }
                }
            }

            // Milk sales, incomes, expenses
            val msDao = db.milkSaleDao()
            for (s in 1..150) {
                val date = when {
                    s <= 10 -> today
                    s <= 60 -> "$monthPrefix-05"
                    else -> prevMonthDate
                }
                val amt = BigDecimal("500.00").add(BigDecimal(s))
                if (date == today || date.startsWith(monthPrefix)) {
                    totalIncome = totalIncome.add(amt)
                }
                msDao.insert(
                    MilkSaleEntity(
                        saleDate = date,
                        session = if (s % 2 == 0) "MORNING" else "EVENING",
                        milkType = "COW",
                        buyerType = "RETAIL",
                        buyerName = "Buyer $s",
                        liters = 10.0,
                        ratePerLiter = "50.00",
                        totalAmount = amt.toPlainString(),
                        paymentMode = "CASH",
                        isPaid = 1,
                        createdAt = now,
                        updatedAt = now,
                        ownerId = ownerId,
                        dairyId = dairyId
                    )
                )
            }

            val finDao = db.dairyFinanceDao()
            for (inc in 1..250) {
                val date = when {
                    inc <= 10 -> today
                    inc <= 80 -> "$monthPrefix-07"
                    else -> prevMonthDate
                }
                val amt = BigDecimal("125.50")
                if (date == today || date.startsWith(monthPrefix)) {
                    totalIncome = totalIncome.add(amt)
                }
                finDao.insertIncome(
                    DairyIncomeEntity(
                        ownerId = ownerId,
                        dairyId = dairyId,
                        incomeNumber = "INC-$ownerId-${inc.toString().padStart(4, '0')}",
                        incomeTitle = "Income $inc",
                        incomeCategory = "OTHER_DAIRY_INCOME",
                        amount = amt.toPlainString(),
                        incomeDate = date,
                        paymentMode = "CASH",
                        createdBy = "Owner",
                        createdAt = now,
                        updatedBy = "Owner",
                        updatedAt = now,
                        syncUuid = "inc-$ownerId-$inc"
                    )
                )
            }

            val expDao = db.dairyExpenseDao()
            for (e in 1..400) {
                val date = when {
                    e <= 15 -> today
                    e <= 120 -> "$monthPrefix-06"
                    else -> prevMonthDate
                }
                val isPending = e % 4 == 0
                val amt = BigDecimal("210.25")
                if (date == today || date.startsWith(monthPrefix)) {
                    totalExpenses = totalExpenses.add(amt)
                }
                if (isPending) {
                    totalPendingExpenses = totalPendingExpenses.add(amt)
                    pendingExpenseCount++
                }
                expDao.insert(
                    DairyExpenseEntity(
                        ownerId = ownerId,
                        dairyId = dairyId,
                        expenseNumber = "EXP-$ownerId-${e.toString().padStart(4, '0')}",
                        expenseDate = date,
                        category = "ELECTRICITY",
                        title = "Expense $e",
                        amount = amt.toPlainString(),
                        paymentMode = "CASH",
                        paymentStatus = if (isPending) "PENDING" else "PAID",
                        createdAt = now,
                        updatedAt = now,
                        syncUuid = "exp-$ownerId-$e"
                    )
                )
            }
        }
        return ExpectedTotals(
            customerCount = customerCount,
            collectionCount = customerCount * collectionsPerCustomer,
            totalLiters = totalLiters,
            monthIncome = totalIncome.setScale(2, RoundingMode.HALF_UP),
            monthExpenses = totalExpenses.setScale(2, RoundingMode.HALF_UP),
            pendingExpenses = totalPendingExpenses.setScale(2, RoundingMode.HALF_UP),
            pendingExpenseCount = pendingExpenseCount
        )
    }

    private data class ExpectedTotals(
        val customerCount: Int,
        val collectionCount: Int,
        val totalLiters: Double,
        val monthIncome: BigDecimal,
        val monthExpenses: BigDecimal,
        val pendingExpenses: BigDecimal,
        val pendingExpenseCount: Int
    )

    @Test
    fun benchmark_queryPlans_largeDataset_and_dashboardFinance(): Unit = runBlocking {
        val db = newDb()
        val dairyId = seedOwner(db)
        val expected = seedLargeDataset(db, ownerId = 1L, dairyId = dairyId, customerCount = 1_000, collectionsPerCustomer = 3)
        val today = DateTimeFormatterUtil.todayIsoDate()

        // 1. Inspect EXPLAIN QUERY PLAN for critical queries
        val sqlite = db.openHelper.readableDatabase
        val plans = listOf(
            "cust_search" to "SELECT * FROM customers WHERE isDeleted = 0 AND (customerName LIKE '%Farmer 9%' OR customerCode LIKE '%9%' OR mobileNumber LIKE '%9%') ORDER BY customerName COLLATE NOCASE ASC LIMIT 30",
            "mc_today" to "SELECT SUM(liters) FROM milk_collections WHERE isDeleted = 0 AND isReversed = 0 AND collectionDate = '$today'",
            "mc_cust" to "SELECT * FROM milk_collections WHERE customerId = 1 AND isDeleted = 0 ORDER BY collectionDate DESC",
            "ltx_cust" to "SELECT * FROM customer_ledger_transactions WHERE customerId = 1 ORDER BY transactionDate ASC",
            "exp_dairy_date" to "SELECT * FROM dairy_expenses WHERE dairyId = 1 AND isDeleted = 0 AND expenseDate >= '2025-01-01' AND expenseDate <= '2026-12-31'",
            "inc_dairy_date" to "SELECT * FROM dairy_incomes WHERE dairyId = 1 AND isDeleted = 0 AND incomeDate >= '2025-01-01' AND incomeDate <= '2026-12-31'",
            "sync_pending" to "SELECT * FROM sync_queue WHERE status IN ('PENDING', 'FAILED') ORDER BY isFinancialProtected DESC, createdAt ASC"
        )
        plans.forEach { (label, sql) ->
            val details = mutableListOf<String>()
            sqlite.query("EXPLAIN QUERY PLAN $sql").use { cursor ->
                while (cursor.moveToNext()) {
                    details.add(cursor.getString(3))
                }
            }
            println("PHASE17F_QPLAN [$label]: ${details.joinToString(" | ")}")
        }

        // 2. CustomerDao search/filter/count latency on 1,000 customers
        val custSearchMs = measureNanoTime {
            repeat(10) {
                val res = db.customerDao().observeFilteredCustomers(
                    query = "Farmer 50",
                    statusFilter = "ALL",
                    milkTypeFilter = "ALL",
                    sortBy = "NAME_ASC",
                    limit = 30
                ).first()
                assertTrue(res.isNotEmpty())
            }
        } / 1_000_000.0
        println("PHASE17F_METRIC customer_search_10x_1000rows_ms=$custSearchMs")

        // 3. ReportDao aggregates on 3,000 milk collections
        val reportMs = measureNanoTime {
            val agg = db.reportDao().observeCollectionAggregates(
                startDate = "2020-01-01",
                endDate = "2030-12-31"
            ).first()
            assertEquals(expected.collectionCount, agg.totalCount)
            assertEquals(expected.totalLiters, agg.totalLiters, 0.001)
            val daily = db.reportDao().observeDailyGroupedCollections("2020-01-01", "2030-12-31").first()
            assertTrue(daily.isNotEmpty())
            val monthly = db.reportDao().observeMonthlyGroupedCollections("2020-01-01", "2030-12-31").first()
            assertTrue(monthly.isNotEmpty())
        } / 1_000_000.0
        println("PHASE17F_METRIC report_aggregates_3000mc_ms=$reportMs")

        // 4. DairyFinanceRepositoryImpl.observeDashboardFinanceSummary() latency & spurious recomputation check
        val sessPrefs = newSessionPrefs("fin")
        sessPrefs.startOwnerSession(
            ownerId = 1L,
            dairyId = dairyId,
            nowMillis = System.currentTimeMillis(),
            sessionVersion = 1L,
            sessionId = "sess-fin-1",
            ownerFirebaseUid = "uid-owner-1",
            tenantDairyId = "DRY-17F-01"
        )
        val financeRepo = DairyFinanceRepositoryImpl(db, sessPrefs, baseContext)

        val emissions = AtomicInteger(0)
        var lastSummary: com.omkar.dairy.domain.model.DairyFinanceDashboardSummary? = null
        val job = launch(Dispatchers.IO) {
            financeRepo.observeDashboardFinanceSummary().collect { summary ->
                lastSummary = summary
                emissions.incrementAndGet()
            }
        }
        val firstEmitMs = measureNanoTime {
            withTimeout(10_000L) {
                while (emissions.get() < 1) delay(5)
            }
        } / 1_000_000.0
        val afterFirst = emissions.get()
        assertEquals(expected.monthIncome, lastSummary!!.monthIncome)
        assertEquals(expected.monthExpenses, lastSummary!!.monthExpenses)
        assertEquals(expected.pendingExpenses, lastSummary!!.pendingExpensesAmount)
        assertEquals(expected.pendingExpenseCount, lastSummary!!.pendingExpensesCount)

        // Insert 5 unrelated ApplicationActivityEntity rows and see if dashboard finance recomputes!
        repeat(5) { idx ->
            db.applicationActivityDao().insertActivity(
                ApplicationActivityEntity(
                    action = "NON_FIN_ACTION_$idx",
                    description = "Unrelated event $idx",
                    createdAt = System.currentTimeMillis()
                )
            )
            delay(40)
        }
        delay(200)
        val spuriousEmits = emissions.get() - afterFirst
        job.cancel()
        println("PHASE17F_METRIC finance_dashboard_first_emit_ms=$firstEmitMs spurious_emits_on_5_activities=$spuriousEmits monthIncome=${lastSummary!!.monthIncome} monthExpenses=${lastSummary!!.monthExpenses} pendingExp=${lastSummary!!.pendingExpensesAmount}")
    }

    @Test
    fun benchmark_tenantRecordApplier_300records_and_totals(): Unit = runBlocking {
        val db = newDb()
        val dairyId = seedOwner(db, ownerId = 1L, dairyCode = "DRY-17F-BATCH")
        val now = System.currentTimeMillis()
        val batch = mutableListOf<RemoteTenantRecord>()
        var expectedTotal = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)

        for (i in 1..100) {
            val custUuid = "b-cust-$i"
            val code = "BC${i.toString().padStart(3, '0')}"
            val custJson = JSONObject()
                .put("customerCode", code)
                .put("customerName", "Batch Farmer $i")
                .put("mobileNumber", "97${i.toString().padStart(8, '0')}")
                .put("normalizedMobileNumber", "97${i.toString().padStart(8, '0')}")
                .put("village", "V${i % 5}")
                .put("milkType", "COW")
                .put("accountStartDate", "2025-01-01")
                .put("status", "ACTIVE")
                .put("updatedAt", now)
            batch.add(
                RemoteTenantRecord(
                    recordKey = "CUSTOMER_$custUuid",
                    tenantDairyId = "DRY-17F-BATCH",
                    ownerUid = "uid-owner-1",
                    entityType = SyncEntityType.CUSTOMER.name,
                    localRecordId = i.toLong(),
                    syncUuid = custUuid,
                    recordVersion = 1,
                    deleted = false,
                    financialProtected = false,
                    checksumSha256 = "chk-$i",
                    payloadJson = custJson.toString(),
                    lastOperationId = "op-c-$i",
                    updatedAtMillis = now + i
                )
            )
            val amt = BigDecimal("360.00").add(BigDecimal(i).multiply(BigDecimal("1.50"))).setScale(2, RoundingMode.HALF_UP)
            expectedTotal = expectedTotal.add(amt)
            val mcUuid = "b-mc-$i"
            val mcJson = JSONObject()
                .put("customerSyncUuid", custUuid)
                .put("customerCodeSnapshot", code)
                .put("customerNameSnapshot", "Batch Farmer $i")
                .put("collectionDate", "2025-06-01")
                .put("session", "MORNING")
                .put("milkType", "COW")
                .put("liters", 10.0)
                .put("fat", 4.0)
                .put("snf", 8.5)
                .put("ratePerLiter", "36.00")
                .put("totalAmount", amt.toPlainString())
                .put("rateStatus", "CALCULATED")
                .put("modifiedAt", now)
            batch.add(
                RemoteTenantRecord(
                    recordKey = "MILK_COLLECTION_$mcUuid",
                    tenantDairyId = "DRY-17F-BATCH",
                    ownerUid = "uid-owner-1",
                    entityType = SyncEntityType.MILK_COLLECTION.name,
                    localRecordId = i.toLong(),
                    syncUuid = mcUuid,
                    recordVersion = 1,
                    deleted = false,
                    financialProtected = true,
                    checksumSha256 = "chk-mc-$i",
                    payloadJson = mcJson.toString(),
                    lastOperationId = "op-mc-$i",
                    updatedAtMillis = now + 200 + i
                )
            )
            val ltxUuid = "b-ltx-$i"
            val ltxJson = JSONObject()
                .put("customerSyncUuid", custUuid)
                .put("customerCodeSnapshot", code)
                .put("transactionDate", "2025-06-01")
                .put("transactionType", "MILK_COLLECTION")
                .put("creditAmount", amt.toPlainString())
                .put("debitAmount", "0.00")
                .put("description", "Milk Credit $i")
                .put("sourceType", "MILK_COLLECTION")
                .put("sourceSyncUuid", mcUuid)
                .put("status", "POSTED")
                .put("updatedAt", now)
            batch.add(
                RemoteTenantRecord(
                    recordKey = "LEDGER_TRANSACTION_$ltxUuid",
                    tenantDairyId = "DRY-17F-BATCH",
                    ownerUid = "uid-owner-1",
                    entityType = SyncEntityType.LEDGER_TRANSACTION.name,
                    localRecordId = i.toLong(),
                    syncUuid = ltxUuid,
                    recordVersion = 1,
                    deleted = false,
                    financialProtected = true,
                    checksumSha256 = "chk-ltx-$i",
                    payloadJson = ltxJson.toString(),
                    lastOperationId = "op-ltx-$i",
                    updatedAtMillis = now + 400 + i
                )
            )
        }

        val applier = TenantRecordApplier(db)
        val applyMs = measureNanoTime {
            val summary = applier.applyRemoteBatch("DRY-17F-BATCH", 1L, dairyId, batch)
            assertEquals(300, summary.appliedCount)
            assertEquals(0, summary.failedCount)
            assertEquals(0, summary.conflictCount)
        } / 1_000_000.0

        val actualCredits = db.customerLedgerDao().observeAllTransactions().first()
            .fold(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)) { acc, tx ->
                acc.add(BigDecimal(tx.creditAmount))
            }
        assertEquals(expectedTotal, actualCredits)
        println("PHASE17F_METRIC applier_300records_ms=$applyMs exact_credit_total=$actualCredits")
    }

    @Test
    fun benchmark_multiOwner_concurrentSync_and_sparkQuota(): Unit = runBlocking {
        // Simulate 12 Owners in shared fake cloud registry (multi-tenant isolation + scale)
        val profiles = ConcurrentHashMap<String, CloudOwnerProfile>()
        val devices = ConcurrentHashMap<String, CloudOwnerDeviceRecord>()
        val sessions = ConcurrentHashMap<String, CloudOwnerSessionRecord>()
        val now = System.currentTimeMillis()
        for (o in 1..12) {
            val uid = "uid-owner-$o"
            val tid = "DRY-17F-${o.toString().padStart(2, '0')}"
            profiles[uid] = CloudOwnerProfile(
                ownerUid = uid,
                ownerCode = "OWN-${o.toString().padStart(3, '0')}",
                tenantDairyId = tid,
                dairyName = "Dairy $o",
                ownerName = "Owner $o",
                mobileNumber = "91000${o.toString().padStart(5, '0')}",
                authEmail = "owner$o@example.invalid",
                accountStatus = AccountStatus.ACTIVE,
                sessionVersion = 1L,
                updatedAtMillis = now
            )
            for (d in 1..2) {
                devices["dev-$o-$d"] = CloudOwnerDeviceRecord(
                    deviceId = "dev-$o-$d",
                    ownerUid = uid,
                    tenantDairyId = tid,
                    deviceName = "Device $d",
                    deviceModel = "Pixel",
                    osVersion = "16",
                    isTrusted = true,
                    firstSeenAtMillis = now,
                    lastSeenAtMillis = now,
                    loginCount = 1
                )
                sessions["sess-$o-$d"] = CloudOwnerSessionRecord(
                    sessionId = "sess-$o-$d",
                    ownerUid = uid,
                    tenantDairyId = tid,
                    deviceId = "dev-$o-$d",
                    deviceName = "Device $d",
                    sessionVersion = 1L,
                    createdAtMillis = now,
                    lastActiveAtMillis = now,
                    expiresAtMillis = now + 86_400_000L,
                    isRevoked = false
                )
            }
        }

        val statusCalls = AtomicInteger(0)
        val fetchDevicesCalls = AtomicInteger(0)
        val fetchSessionsCalls = AtomicInteger(0)
        val pullCalls = AtomicInteger(0)
        val pushCalls = AtomicInteger(0)

        val gateway = object : OwnerCloudAuthGateway {
            override suspend fun provisionOwnerAccount(profile: CloudOwnerProfile, initialPassword: String): OwnerCloudProvisionResult =
                OwnerCloudProvisionResult.Provisioned(profile.ownerUid, profile.authEmail, profile)
            override suspend fun syncOwnerProfileByAdmin(profile: CloudOwnerProfile, previousMobileNumber: String?): Result<Unit> =
                Result.success(Unit)
            override suspend fun updateOwnerStatusByAdmin(ownerUid: String, ownerCode: String, tenantDairyId: String, mobileNumber: String, newStatus: AccountStatus, reason: String?): Result<Unit> =
                Result.success(Unit)
            override suspend fun recordAdminPasswordResetNotice(ownerUid: String, tenantDairyId: String, ownerEmail: String?, newSessionVersion: Long?): Result<Unit> =
                Result.success(Unit)
            override suspend fun signInOwner(identifier: String, password: String): OwnerCloudSignInResult =
                OwnerCloudSignInResult.InvalidCredentials
            override suspend fun registerDeviceAndSession(device: CloudOwnerDeviceRecord, session: CloudOwnerSessionRecord): Result<Unit> =
                Result.success(Unit)
            override suspend fun revokeDeviceSession(tenantDairyId: String, ownerUid: String, sessionId: String, reason: String): Result<Unit> =
                Result.success(Unit)
            override suspend fun updateDeviceTrust(tenantDairyId: String, deviceId: String, trusted: Boolean): Result<Unit> =
                Result.success(Unit)
            override suspend fun fetchDevices(tenantDairyId: String): List<CloudOwnerDeviceRecord> {
                fetchDevicesCalls.incrementAndGet()
                delay(20)
                return devices.values.filter { it.tenantDairyId == tenantDairyId }
            }
            override suspend fun fetchSessions(tenantDairyId: String): List<CloudOwnerSessionRecord> {
                fetchSessionsCalls.incrementAndGet()
                delay(20)
                return sessions.values.filter { it.tenantDairyId == tenantDairyId }
            }
            override suspend fun checkOwnerAndSessionStatus(ownerUid: String, tenantDairyId: String, sessionId: String?, localSessionVersion: Long?): OwnerCloudStatusCheck {
                statusCalls.incrementAndGet()
                delay(25)
                val p = profiles[ownerUid] ?: return OwnerCloudStatusCheck.NotFound
                return OwnerCloudStatusCheck.Active(p, isCurrentSessionRevoked = false)
            }
            override suspend fun signOutOwner() {}
            override fun currentOwnerFirebaseUid(): String? = "uid-owner-1"
            override fun isConfigured(): Boolean = true
        }

        val transport = object : TenantCloudSyncTransport {
            override suspend fun pushRecord(request: TenantPushRequest): TenantPushResult {
                pushCalls.incrementAndGet()
                delay(10)
                return TenantPushResult.Committed
            }
            override suspend fun pullRecords(tenantDairyId: String, sinceUpdatedAtMillis: Long): Result<List<RemoteTenantRecord>> {
                pullCalls.incrementAndGet()
                delay(40)
                return Result.success(emptyList())
            }
        }

        val db = newDb()
        val dairyId = seedOwner(db, ownerId = 1L, dairyCode = "DRY-17F-01")
        db.phase15SecurityDao().upsertDevice(
            RegisteredDeviceEntity(
                deviceId = "dev-1-1",
                actorRole = SessionRole.OWNER.name,
                actorId = 1L,
                ownerId = 1L,
                dairyId = dairyId,
                deviceName = "Device 1",
                deviceModel = "Pixel",
                osVersion = "16",
                isTrusted = true,
                firstSeenAtMillis = now,
                lastSeenAtMillis = now,
                loginCount = 1
            )
        )
        db.phase15SecurityDao().upsertSession(
            AuthSessionEntity(
                sessionId = "sess-1-1",
                actorRole = SessionRole.OWNER.name,
                actorId = 1L,
                ownerId = 1L,
                dairyId = dairyId,
                actorLabel = "Synthetic Owner 1",
                deviceId = "dev-1-1",
                deviceName = "Device 1",
                sessionVersion = 1L,
                createdAtMillis = now,
                lastActiveAtMillis = now,
                expiresAtMillis = now + 86_400_000L,
                isCurrentDevice = true,
                isRevoked = false
            )
        )
        val sessPrefs = newSessionPrefs("sync")
        val syncPrefs = newSyncPrefs("sync")
        sessPrefs.startOwnerSession(
            ownerId = 1L,
            dairyId = dairyId,
            nowMillis = now,
            sessionVersion = 1L,
            sessionId = "sess-1-1",
            ownerFirebaseUid = "uid-owner-1",
            tenantDairyId = "DRY-17F-01"
        )
        sessPrefs.recordCloudVerification("uid-owner-1", now)

        val service = FirestoreSyncService(
            context = baseContext,
            database = db,
            syncPreferences = syncPrefs,
            connectivityMonitor = ConnectivityMonitor(baseContext),
            sessionPreferences = sessPrefs,
            ownerCloudAuthGateway = gateway,
            tenantTransport = transport
        )

        // Fire 3 concurrent syncPendingQueue() calls
        val concResults = listOf(
            async(Dispatchers.IO) { service.syncPendingQueue(true) },
            async(Dispatchers.IO) { service.syncPendingQueue(true) },
            async(Dispatchers.IO) { service.syncPendingQueue(true) }
        ).awaitAll()
        val concStatus = statusCalls.get()
        val concPull = pullCalls.get()
        val concDev = fetchDevicesCalls.get()
        val concSess = fetchSessionsCalls.get()

        // Fire 5 sequential syncPendingQueue() calls inside the same minute
        statusCalls.set(0); pullCalls.set(0); fetchDevicesCalls.set(0); fetchSessionsCalls.set(0)
        val seqResults = (1..5).map { service.syncPendingQueue(true) }
        println(
            "PHASE17F_METRIC sync_3concurrent status=$concStatus pull=$concPull fetchDevices=$concDev fetchSessions=$concSess " +
                "| sync_5sequential status=${statusCalls.get()} pull=${pullCalls.get()} fetchDevices=${fetchDevicesCalls.get()} fetchSessions=${fetchSessionsCalls.get()} " +
                "| concSample=${concResults.firstOrNull()} seqSample=${seqResults.lastOrNull()}"
        )
    }

    @Test
    fun benchmark_customerPortal_dateMilkSummary(): Unit {
        val today = "2026-06-15"
        val items = (1..1_000).map { i ->
            MilkCollection(
                collectionId = i.toLong(),
                customerId = 1L,
                customerCodeSnapshot = "C0001",
                customerNameSnapshot = "Farmer 1",
                mobileNumberSnapshot = "9800000001",
                collectionDate = if (i % 5 == 0) today else "2026-06-${((i % 28) + 1).toString().padStart(2, '0')}",
                session = if (i % 2 == 0) CollectionSession.MORNING else CollectionSession.EVENING,
                milkType = if (i % 3 == 0) MilkType.BUFFALO else MilkType.COW,
                liters = 4.5,
                fat = 4.2,
                snf = 8.5,
                ratePerLiter = BigDecimal("40.00"),
                totalAmount = BigDecimal("180.00"),
                rateStatus = RateStatus.CALCULATED,
                rateSourceId = null,
                calculationVersion = "v1",
                pendingReason = null,
                createdAt = i.toLong(),
                modifiedAt = i.toLong(),
                isDeleted = false,
                isReversed = false,
                reversedReason = null,
                reversedAt = null
            )
        }
        var totalLiters = 0.0
        val ms = measureNanoTime {
            repeat(50) {
                val res = computeCustomerDateMilkSummary(items, today, today)
                totalLiters = res.totalMilkLiters
            }
        } / 1_000_000.0
        assertTrue(totalLiters > 0.0)
        println("PHASE17F_METRIC customer_date_summary_50x_1000rows_ms=$ms totalLiters=$totalLiters")
    }

    @Test
    fun chunkedApplier_isolatesSingleBadRecordInsideLargeChunk(): Unit = runBlocking {
        val db = newDb()
        val dairyId = seedOwner(db, ownerId = 1L, dairyCode = "DRY-17F-FALLBACK")
        val now = System.currentTimeMillis()
        val records = mutableListOf<RemoteTenantRecord>()
        for (i in 1..60) {
            val custUuid = "fb-cust-$i"
            // Record #30 deliberately passes a valid JSON object that violates NOT NULL / unique constraint?
            // Even cleaner: insert customer #30 with an empty customerCode (SKIPPED) vs a milk collection
            // referencing a valid customer after inserting a duplicate unique constraint via direct trigger/SQL!
            val json = JSONObject()
                .put("customerCode", "FB${i.toString().padStart(3, '0')}")
                .put("customerName", "Fallback Farmer $i")
                .put("mobileNumber", "96${i.toString().padStart(8, '0')}")
                .put("normalizedMobileNumber", "96${i.toString().padStart(8, '0')}")
                .put("village", "V1")
                .put("milkType", "COW")
                .put("accountStartDate", "2025-01-01")
                .put("status", "ACTIVE")
                .put("updatedAt", now)
            records.add(
                RemoteTenantRecord(
                    recordKey = "CUSTOMER_$custUuid",
                    tenantDairyId = "DRY-17F-FALLBACK",
                    ownerUid = "uid-owner-1",
                    entityType = SyncEntityType.CUSTOMER.name,
                    localRecordId = i.toLong(),
                    syncUuid = custUuid,
                    recordVersion = 1,
                    deleted = false,
                    financialProtected = false,
                    checksumSha256 = "chk-$i",
                    payloadJson = json.toString(),
                    lastOperationId = "op-fb-$i",
                    updatedAtMillis = now + i * 10L
                )
            )
        }
        // Trigger a deterministic SQLite error ONLY on record #30 (customerCode = 'FB030') so the
        // chunk transaction rolls back and per-record fallback must isolate #30 while applying 59 valid rows.
        db.openHelper.writableDatabase.execSQL(
            """
            CREATE TRIGGER trg_fail_fb030
            BEFORE INSERT ON customers
            WHEN NEW.customerCode = 'FB030'
            BEGIN
                SELECT RAISE(ABORT, 'synthetic chunk failure');
            END;
            """.trimIndent()
        )

        val summary = TenantRecordApplier(db).applyRemoteBatch("DRY-17F-FALLBACK", 1L, dairyId, records)
        assertEquals(59, summary.appliedCount)
        assertEquals(1, summary.failedCount)
        assertEquals(now + 300L, summary.earliestFailedUpdatedAtMillis)
        assertEquals(59, db.customerDao().observeTotalCustomerCount().first())
        println("PHASE17F_METRIC chunk_fallback_applied=${summary.appliedCount} failed=${summary.failedCount} earliestFailedDelta=${summary.earliestFailedUpdatedAtMillis!! - now}")
    }
}

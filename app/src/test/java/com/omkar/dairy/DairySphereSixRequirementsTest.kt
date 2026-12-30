package com.omkar.dairy

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.omkar.dairy.data.local.KeystoreCryptoManager
import com.omkar.dairy.data.local.OmkarDairyDatabase
import com.omkar.dairy.data.local.SessionPreferences
import com.omkar.dairy.data.rate.RoomRateProvider
import com.omkar.dairy.data.repository.AdminRepositoryImpl
import com.omkar.dairy.data.repository.AdvanceRepositoryImpl
import com.omkar.dairy.data.repository.AnimalFeedRepositoryImpl
import com.omkar.dairy.data.repository.CustomerAuthRepositoryImpl
import com.omkar.dairy.data.repository.CustomerLedgerRepositoryImpl
import com.omkar.dairy.data.repository.CustomerRepositoryImpl
import com.omkar.dairy.data.repository.MilkCollectionRepositoryImpl
import com.omkar.dairy.data.repository.OwnerRepositoryImpl
import com.omkar.dairy.data.repository.RateRepositoryImpl
import com.omkar.dairy.data.repository.ReceiptRepositoryImpl
import com.omkar.dairy.data.repository.RecycleBinRepositoryImpl
import com.omkar.dairy.data.repository.SettingsRepositoryImpl
import com.omkar.dairy.domain.model.AccountStatus
import com.omkar.dairy.domain.model.AdvanceDeductionMode
import com.omkar.dairy.domain.model.AppLanguage
import com.omkar.dairy.domain.model.AuditActionType
import com.omkar.dairy.domain.model.CollectionResult
import com.omkar.dairy.domain.model.CollectionSession
import com.omkar.dairy.domain.model.CustomerRegistrationRequest
import com.omkar.dairy.domain.model.CustomerStatus
import com.omkar.dairy.domain.model.DomainResult
import com.omkar.dairy.domain.model.FeedCategory
import com.omkar.dairy.domain.model.FeedError
import com.omkar.dairy.domain.model.FeedPurchaseLineInput
import com.omkar.dairy.domain.model.FeedPurchasePaymentStatus
import com.omkar.dairy.domain.model.FeedResult
import com.omkar.dairy.domain.model.FeedSaleLineInput
import com.omkar.dairy.domain.model.FeedSettlementMode
import com.omkar.dairy.domain.model.FeedUnit
import com.omkar.dairy.domain.model.LedgerResult
import com.omkar.dairy.domain.model.MilkType
import com.omkar.dairy.domain.model.OwnerRegistrationRequest
import com.omkar.dairy.domain.model.PaymentMode
import com.omkar.dairy.domain.model.RateAdjustmentDirection
import com.omkar.dairy.domain.model.RateAdjustmentType
import com.omkar.dairy.domain.model.RateResult
import com.omkar.dairy.domain.model.ReceiptResult
import com.omkar.dairy.domain.model.RecycleBinCategory
import com.omkar.dairy.domain.model.RecycleBinResult
import com.omkar.dairy.domain.model.SubscriptionPaymentStatus
import com.omkar.dairy.domain.model.SubscriptionPlanType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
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
import org.robolectric.annotation.Config
import java.io.File
import java.math.BigDecimal

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [36],
    shadows = [ShadowPdfDocument::class, ShadowPdfDocumentPage::class]
)
class DairySphereSixRequirementsTest {

    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var context: Context
    private lateinit var database: OmkarDairyDatabase
    private lateinit var sessionPreferences: SessionPreferences
    private lateinit var adminRepository: AdminRepositoryImpl
    private lateinit var ownerRepository: OwnerRepositoryImpl
    private lateinit var customerRepository: CustomerRepositoryImpl
    private lateinit var customerAuthRepository: CustomerAuthRepositoryImpl
    private lateinit var rateRepository: RateRepositoryImpl
    private lateinit var collectionRepository: MilkCollectionRepositoryImpl
    private lateinit var ledgerRepository: CustomerLedgerRepositoryImpl
    private lateinit var advanceRepository: AdvanceRepositoryImpl
    private lateinit var receiptRepository: ReceiptRepositoryImpl
    private lateinit var recycleBinRepository: RecycleBinRepositoryImpl
    private lateinit var settingsRepository: SettingsRepositoryImpl
    private lateinit var animalFeedRepository: AnimalFeedRepositoryImpl

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, OmkarDairyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        sessionPreferences = SessionPreferences(context, KeystoreCryptoManager())
        val rateProvider = RoomRateProvider(database)
        receiptRepository = ReceiptRepositoryImpl(context, database)
        val testAdminVerifier = TestAdminCloudAuthVerifier()
        adminRepository = AdminRepositoryImpl(database, sessionPreferences, context, testAdminVerifier)
        ownerRepository = OwnerRepositoryImpl(database, sessionPreferences, testAdminVerifier)
        customerRepository = CustomerRepositoryImpl(database, context, sessionPreferences)
        customerAuthRepository = CustomerAuthRepositoryImpl(database, sessionPreferences, receiptRepository, context)
        rateRepository = RateRepositoryImpl(database, rateProvider, context)
        collectionRepository = MilkCollectionRepositoryImpl(
            database = database,
            rateProvider = rateProvider,
            context = context,
            receiptRepositoryProvider = { receiptRepository },
            sessionPreferences = sessionPreferences
        )
        ledgerRepository = CustomerLedgerRepositoryImpl(database, context, sessionPreferences)
        advanceRepository = AdvanceRepositoryImpl(database, context, sessionPreferences)
        recycleBinRepository = RecycleBinRepositoryImpl(database, context)
        settingsRepository = SettingsRepositoryImpl(database, context)
        animalFeedRepository = AnimalFeedRepositoryImpl(database, sessionPreferences, receiptRepository, context)
    }

    @After
    fun teardown() {
        database.close()
        File(context.filesDir, "receipts").deleteRecursively()
        File(context.filesDir, "reports").deleteRecursively()
        Dispatchers.resetMain()
    }

    private fun sampleOwnerRequest() = OwnerRegistrationRequest(
        ownerName = "Owner One",
        mobileNumber = "9822222222",
        alternateMobile = null,
        email = null,
        fullAddress = "Market Yard",
        village = "Baramati",
        taluka = "Baramati",
        district = "Pune",
        state = "Maharashtra",
        dairyName = "Omkar Dairy Test",
        dairyCode = null,
        dairyContactNumber = "9822222222",
        password = "OwnerPass1",
        initialStatus = AccountStatus.ACTIVE,
        planType = SubscriptionPlanType.YEARLY,
        validFrom = "2026-01-01",
        validTill = "2026-12-31",
        paymentStatus = SubscriptionPaymentStatus.PAID
    )

    private suspend fun setupOwner(): Unit {
        TestAdminSeeder.seedAndLoginGlobalAdmin(database, sessionPreferences, "Admin", "8623010275", null, "AdminSecret1")
        adminRepository.registerOwner(sampleOwnerRequest())
        adminRepository.logoutAdmin()
        assertTrue(ownerRepository.login("9822222222", "OwnerPass1") is DomainResult.Success)
    }

    private suspend fun addCustomer(
        name: String,
        mobile: String,
        milkType: MilkType = MilkType.COW,
        status: CustomerStatus = CustomerStatus.ACTIVE
    ): Long {
        val created = (customerAuthRepository.registerCustomerWithLogin(
            CustomerRegistrationRequest(
                customerName = name,
                mobileNumber = mobile,
                fullAddress = "Baramati Road",
                village = "Baramati",
                milkType = milkType,
                password = "CustPass1",
                status = status,
                accountStartDate = "2026-12-01",
                remarks = null
            )
        ) as DomainResult.Success).data
        return created.customer.customerId
    }

    private suspend fun setupCowChart(
        name: String = "Cow v1",
        effectiveFrom: String = "2026-12-01",
        fat: BigDecimal = BigDecimal("4.0"),
        snf: BigDecimal = BigDecimal("8.5"),
        rate: BigDecimal = BigDecimal("40.00")
    ): Long {
        val chart = (rateRepository.createRateChart(
            chartName = name,
            milkType = MilkType.COW,
            effectiveFrom = effectiveFrom,
            effectiveTo = null,
            remarks = "Initial"
        ) as RateResult.Success).data
        assertTrue(rateRepository.upsertMatrixCell(chart.rateChartId, fat, snf, rate) is RateResult.Success)
        assertTrue(rateRepository.activateRateChart(chart.rateChartId) is RateResult.Success)
        return chart.rateChartId
    }

    @Test
    fun `migration 17 to 18 preserves existing rows and backfills feed purchase paymentStatus`() {
        val tempFile = File(context.cacheDir, "mig_17_18_test.db")
        if (tempFile.exists()) tempFile.delete()
        val sqLiteDb = SQLiteDatabase.openOrCreateDatabase(tempFile, null)
        sqLiteDb.execSQL("CREATE TABLE `app_settings` (`id` INTEGER NOT NULL PRIMARY KEY)")
        sqLiteDb.execSQL("INSERT INTO `app_settings` (`id`) VALUES (1)")
        sqLiteDb.execSQL(
            """
            CREATE TABLE `feed_purchases` (
                `purchaseId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `paidAmount` TEXT NOT NULL,
                `pendingAmount` TEXT NOT NULL
            )
            """.trimIndent()
        )
        sqLiteDb.execSQL("INSERT INTO `feed_purchases` (`paidAmount`, `pendingAmount`) VALUES ('0.00', '1000.00')")
        sqLiteDb.execSQL("INSERT INTO `feed_purchases` (`paidAmount`, `pendingAmount`) VALUES ('400.00', '600.00')")
        sqLiteDb.execSQL("INSERT INTO `feed_purchases` (`paidAmount`, `pendingAmount`) VALUES ('1000.00', '0.00')")
        sqLiteDb.execSQL("CREATE TABLE `feed_purchase_items` (`itemId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL)")
        sqLiteDb.execSQL("INSERT INTO `feed_purchase_items` DEFAULT VALUES")
        sqLiteDb.execSQL("CREATE TABLE `feed_orders` (`orderId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL)")
        sqLiteDb.execSQL("INSERT INTO `feed_orders` DEFAULT VALUES")
        sqLiteDb.close()

        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(tempFile.absolutePath)
            .callback(object : SupportSQLiteOpenHelper.Callback(17) {
                override fun onCreate(db: SupportSQLiteDatabase) {}
                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
            })
            .build()
        val helper = FrameworkSQLiteOpenHelperFactory().create(config)
        val db = helper.writableDatabase
        OmkarDairyDatabase.MIGRATION_17_18.migrate(db)

        db.query("SELECT `advanceDeductionMode`, `fixedAdvanceDeductionAmount` FROM `app_settings` WHERE `id` = 1").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("AUTO_DEDUCTION", c.getString(0))
            assertEquals("0.00", c.getString(1))
        }
        val statuses = mutableListOf<String>()
        db.query("SELECT `paymentStatus` FROM `feed_purchases` ORDER BY `purchaseId` ASC").use { c ->
            while (c.moveToNext()) statuses.add(c.getString(0))
        }
        assertEquals(listOf("UNPAID", "PARTIALLY_PAID", "PAID"), statuses)

        db.query("SELECT `weightPerBagKg` FROM `feed_purchase_items`").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals(0.0, c.getDouble(0), 0.0001)
        }
        db.query("SELECT `paymentMethod` FROM `feed_orders`").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("CASH", c.getString(0))
        }
        db.query("SELECT name FROM sqlite_master WHERE type='table' AND name='ten_day_bills'").use { c ->
            assertTrue(c.moveToFirst())
        }
        helper.close()
        tempFile.delete()
    }

    @Test
    fun `req1 rate adjustment creates new version closes predecessor and preserves historical collections`() = runBlocking {
        setupOwner()
        val custId = addCustomer("Ramesh Shinde", "9711111101")
        val chartV1Id = setupCowChart("Cow Chart v1", "2026-12-01", rate = BigDecimal("40.00"))

        val oldCol = (collectionRepository.saveCollection(
            customerId = custId,
            collectionDate = "2026-12-02",
            session = CollectionSession.MORNING,
            milkType = MilkType.COW,
            liters = 10.0,
            fat = 4.0,
            snf = 8.5
        ) as CollectionResult.Success).data
        assertEquals(BigDecimal("40.00"), oldCol.ratePerLiter)
        assertEquals(BigDecimal("400.00"), oldCol.totalAmount)

        // Increase by fixed ₹2.50 effective 2026-12-05
        val chartV2 = (rateRepository.adjustRateChartRates(
            sourceChartId = chartV1Id,
            direction = RateAdjustmentDirection.INCREASE,
            adjustmentType = RateAdjustmentType.FIXED_AMOUNT,
            adjustmentValue = BigDecimal("2.50"),
            effectiveFrom = "2026-12-05",
            newChartName = "Cow Chart v2",
            remarks = "Winter increase",
            activateImmediately = true
        ) as RateResult.Success).data

        assertEquals(2, chartV2.chartVersion)
        val v1Reloaded = rateRepository.getChartById(chartV1Id)!!
        assertEquals("2026-12-04", v1Reloaded.effectiveTo)

        // Historical collection untouched
        val oldColAfter = collectionRepository.getCollectionById(oldCol.collectionId)!!
        assertEquals(BigDecimal("40.00"), oldColAfter.ratePerLiter)
        assertEquals(BigDecimal("400.00"), oldColAfter.totalAmount)

        // Future collection uses new ₹42.50 rate
        val newCol = (collectionRepository.saveCollection(
            customerId = custId,
            collectionDate = "2026-12-06",
            session = CollectionSession.MORNING,
            milkType = MilkType.COW,
            liters = 10.0,
            fat = 4.0,
            snf = 8.5
        ) as CollectionResult.Success).data
        assertEquals(BigDecimal("42.50"), newCol.ratePerLiter)
        assertEquals(BigDecimal("425.00"), newCol.totalAmount)

        // Percentage decrease by 10% effective 2026-12-10
        val chartV3 = (rateRepository.adjustRateChartRates(
            sourceChartId = chartV2.rateChartId,
            direction = RateAdjustmentDirection.DECREASE,
            adjustmentType = RateAdjustmentType.PERCENTAGE,
            adjustmentValue = BigDecimal("10"),
            effectiveFrom = "2026-12-10",
            remarks = "Seasonal dip",
            activateImmediately = true
        ) as RateResult.Success).data
        assertEquals(3, chartV3.chartVersion)
        val decCol = (collectionRepository.saveCollection(
            customerId = custId,
            collectionDate = "2026-12-11",
            session = CollectionSession.MORNING,
            milkType = MilkType.COW,
            liters = 10.0,
            fat = 4.0,
            snf = 8.5
        ) as CollectionResult.Success).data
        assertEquals(BigDecimal("38.25"), decCol.ratePerLiter)

        val audits = rateRepository.observeAuditsForChart(chartV2.rateChartId).first()
        assertTrue(audits.isNotEmpty())
        assertTrue(audits.any { (it.remarks ?: "").contains("Winter increase") || (it.newValue ?: "").contains("42.50") })
    }

    @Test
    fun `req2 attendance counts only active customers with valid entries and builds datewise report`() = runBlocking {
        setupOwner()
        setupCowChart()
        val bufChart = (rateRepository.createRateChart(
            chartName = "Buffalo v1",
            milkType = MilkType.BUFFALO,
            effectiveFrom = "2026-12-01",
            effectiveTo = null,
            remarks = "Initial Buffalo"
        ) as RateResult.Success).data
        assertTrue(rateRepository.upsertMatrixCell(bufChart.rateChartId, BigDecimal("4.0"), BigDecimal("8.5"), BigDecimal("52.00")) is RateResult.Success)
        assertTrue(rateRepository.activateRateChart(bufChart.rateChartId) is RateResult.Success)
        val c1 = addCustomer("Active Present", "9711111111", MilkType.COW, CustomerStatus.ACTIVE)
        val c2 = addCustomer("Active Absent", "9711111112", MilkType.BUFFALO, CustomerStatus.ACTIVE)
        addCustomer("Inactive Ignored", "9711111113", MilkType.COW, CustomerStatus.INACTIVE)
        val cSuspended = addCustomer("Deleted Ignored", "9711111114", MilkType.COW, CustomerStatus.ACTIVE)
        val suspEntity = database.customerDao().getCustomerById(cSuspended)!!
        database.customerDao().updateCustomer(suspEntity.copy(isDeleted = true))

        collectionRepository.saveCollection(c1, "2026-12-03", CollectionSession.MORNING, MilkType.COW, 5.0, 4.0, 8.5)
        val colEvg = (collectionRepository.saveCollection(c2, "2026-12-03", CollectionSession.EVENING, MilkType.BUFFALO, 4.0, 4.0, 8.5) as CollectionResult.Success).data
        // Soft-delete c2's entry so c2 must count as ABSENT
        assertTrue(collectionRepository.softDeleteCollection(colEvg.collectionId, "Wrong entry") is CollectionResult.Success)

        val daySummary = collectionRepository.getAttendanceForDate("2026-12-03")
        assertEquals(2, daySummary.totalActiveCustomers)
        assertEquals(1, daySummary.presentCustomers)
        assertEquals(1, daySummary.absentCustomers)
        assertEquals(1, daySummary.morningPresentCount)
        assertEquals(1, daySummary.morningAbsentCount)
        assertEquals(0, daySummary.eveningPresentCount)
        assertEquals(2, daySummary.eveningAbsentCount)

        // No fake entries created for absent customer
        val c2Entries = database.milkCollectionDao().getValidCollectionsForDate("2026-12-03")
            .filter { it.customerId == c2 }
        assertTrue(c2Entries.isEmpty())

        val report = collectionRepository.getAttendanceReport("2026-12-02", "2026-12-03")
        assertEquals(2, report.dailyRows.size)
        val dec03 = report.dailyRows.first { it.dateIso == "2026-12-03" }
        assertEquals(1, dec03.presentCount)
        assertEquals(1, dec03.absentCount)
    }

    @Test
    fun `req3 bulk delete soft deletes to recycle bin excludes from totals and restores duplicate free`() = runBlocking {
        setupOwner()
        setupCowChart()
        val cid = addCustomer("Ganesh Pawar", "9711111121")

        val col1 = (collectionRepository.saveCollection(cid, "2026-12-01", CollectionSession.MORNING, MilkType.COW, 10.0, 4.0, 8.5) as CollectionResult.Success).data
        val col2 = (collectionRepository.saveCollection(cid, "2026-12-02", CollectionSession.MORNING, MilkType.COW, 10.0, 4.0, 8.5) as CollectionResult.Success).data
        collectionRepository.saveCollection(cid, "2026-12-03", CollectionSession.MORNING, MilkType.COW, 10.0, 4.0, 8.5)

        val delRes = collectionRepository.softDeleteCollectionsBulk(listOf(col1.collectionId, col2.collectionId), "Duplicate import")
        assertTrue(delRes is CollectionResult.Success)
        assertEquals(2, (delRes as CollectionResult.Success).data)

        // Totals and 10-day slip exclude deleted records
        val slip = receiptRepository.getTenDayMilkSlipData(cid, "2026-12-01", "2026-12-10")!!
        assertEquals(10.0, slip.totals.combinedLiters, 0.001)
        assertEquals(BigDecimal("400.00"), slip.totals.combinedAmount)

        // Audit history recorded bulk delete
        val audits = database.auditHistoryDao().observeAllAudits(50).first()
        assertTrue(audits.any { it.actionType == AuditActionType.MILK_COLLECTION_BULK_DELETED.name })

        // Recycle Bin holds both and restores cleanly
        val binItems = recycleBinRepository.observeActiveItems(RecycleBinCategory.ALL, "").first()
        val colBinItems = binItems.filter { it.originalRecordId == col1.collectionId || it.originalRecordId == col2.collectionId }
        assertEquals(2, colBinItems.size)
        val restoreRes = recycleBinRepository.restoreRecord(colBinItems.first().recycleId)
        assertTrue(restoreRes is RecycleBinResult.Success)

        val slipAfterRestore = receiptRepository.getTenDayMilkSlipData(cid, "2026-12-01", "2026-12-10")!!
        assertEquals(20.0, slipAfterRestore.totals.combinedLiters, 0.001)
    }

    @Test
    fun `req4 req6 advance deduction modes editable 10 day bill supersession cash feed exclusion and audit`() = runBlocking {
        setupOwner()
        setupCowChart()
        val cid = addCustomer("Vijay More", "9711111131")

        // Give ₹1000 milk collections (25 L @ ₹40)
        collectionRepository.saveCollection(cid, "2026-12-02", CollectionSession.MORNING, MilkType.COW, 25.0, 4.0, 8.5)
        // Give ₹600 advance
        val adv = advanceRepository.giveAdvance(cid, "2026-12-01", BigDecimal("600.00"), PaymentMode.CASH, "Feed", null, "Advance")
        assertTrue(adv is LedgerResult.Success)

        // Feed product + 1 BILL_DEDUCTION sale (₹200) + 1 CASH_PAID sale (₹150)
        val prod = (animalFeedRepository.saveProduct(
            productName = "Cattle Pellets",
            category = FeedCategory.CATTLE_FEED,
            unit = FeedUnit.BAGS,
            purchasePrice = BigDecimal("150.00"),
            sellingPrice = BigDecimal("200.00"),
            openingStock = 20.0,
            lowStockThreshold = 2.0
        ) as FeedResult.Success).data
        assertTrue(
            animalFeedRepository.createSaleOrder(
                customerId = cid,
                saleDate = "2026-12-04",
                items = listOf(FeedSaleLineInput(prod.productId, 1.0, BigDecimal("200.00"))),
                settlementMode = FeedSettlementMode.DEDUCT_FROM_BILL,
                paidAtSaleAmount = BigDecimal.ZERO,
                remarks = "Bill deducted feed"
            ) is FeedResult.Success
        )
        assertTrue(
            animalFeedRepository.createSaleOrder(
                customerId = cid,
                saleDate = "2026-12-05",
                items = listOf(FeedSaleLineInput(prod.productId, 1.0, BigDecimal("150.00"))),
                settlementMode = FeedSettlementMode.CASH_PAID,
                paidAtSaleAmount = BigDecimal("150.00"),
                remarks = "Cash feed",
                paymentMethod = PaymentMode.UPI
            ) is FeedResult.Success
        )

        // Before bill is generated: finalizedBill is null
        val slipBefore = receiptRepository.getTenDayMilkSlipData(cid, "2026-12-01", "2026-12-10")!!
        assertNull(slipBefore.finalizedBill)
        assertNotNull(slipBefore.billPreview)
        // Default feed deduction includes only ₹200 BILL_DEDUCTION, excludes ₹150 CASH_PAID
        assertEquals(BigDecimal("200.00"), slipBefore.billPreview!!.defaultFeedDeduction)
        assertEquals(BigDecimal("150.00"), slipBefore.billPreview!!.cashPaidFeedExcluded)

        // Test NO_DEDUCTION mode setting
        settingsRepository.updateAdvanceDeductionSettings(AdvanceDeductionMode.NO_DEDUCTION, "0.00")
        val previewNoDed = receiptRepository.getTenDayBillPreview(cid, "2026-12-01", "2026-12-10")!!
        assertEquals(BigDecimal("0.00"), previewNoDed.defaultAdvanceDeduction)

        // Test FIXED_DEDUCTION mode capped at remaining advance balance
        settingsRepository.updateAdvanceDeductionSettings(AdvanceDeductionMode.FIXED_DEDUCTION, "999.00")
        val previewFixed = receiptRepository.getTenDayBillPreview(cid, "2026-12-01", "2026-12-10")!!
        assertEquals(BigDecimal("600.00"), previewFixed.defaultAdvanceDeduction)

        // Generate Bill v1 with Fixed advance ₹300 and Feed ₹200
        val billV1 = (receiptRepository.generateOrUpdateTenDayBill(
            customerId = cid,
            startDate = "2026-12-01",
            endDate = "2026-12-10",
            mode = AdvanceDeductionMode.FIXED_DEDUCTION,
            appliedAdvanceDeduction = BigDecimal("300.00"),
            appliedFeedDeduction = BigDecimal("200.00"),
            reason = "Initial bill",
            language = AppLanguage.ENGLISH
        ) as ReceiptResult.Success).data
        assertEquals(1, billV1.billVersion)
        assertEquals("FINALIZED", billV1.status)
        assertEquals(BigDecimal("1000.00"), billV1.milkAmount)
        assertEquals(BigDecimal("600.00"), billV1.openingAdvanceBalance)
        assertEquals(BigDecimal("300.00"), billV1.appliedAdvanceDeduction)
        assertEquals(BigDecimal("300.00"), billV1.remainingAdvanceBalance)
        assertEquals(BigDecimal("500.00"), billV1.finalPayable)

        // Edit Bill -> v2 (advance ₹450, feed ₹100) — must supersede v1 and NOT double-deduct
        val billV2 = (receiptRepository.generateOrUpdateTenDayBill(
            customerId = cid,
            startDate = "2026-12-01",
            endDate = "2026-12-10",
            mode = AdvanceDeductionMode.FIXED_DEDUCTION,
            appliedAdvanceDeduction = BigDecimal("450.00"),
            appliedFeedDeduction = BigDecimal("100.00"),
            reason = "Farmer requested adjustment",
            language = AppLanguage.ENGLISH
        ) as ReceiptResult.Success).data
        assertEquals(2, billV2.billVersion)
        assertTrue(billV2.isEdited)
        assertEquals(BigDecimal("600.00"), billV2.openingAdvanceBalance)
        assertEquals(BigDecimal("450.00"), billV2.appliedAdvanceDeduction)
        assertEquals(BigDecimal("150.00"), billV2.remainingAdvanceBalance)
        assertEquals(BigDecimal("450.00"), billV2.finalPayable)

        val bills = receiptRepository.getBillsForPeriod(cid, "2026-12-01", "2026-12-10")
        assertEquals(2, bills.size)
        assertTrue(bills.any { it.billVersion == 1 && it.status == "SUPERSEDED" })
        assertTrue(bills.any { it.billVersion == 2 && it.status == "FINALIZED" })

        val advAfter = advanceRepository.observeAdvancesForCustomer(cid).first().first()
        assertEquals(BigDecimal("150.00"), advAfter.remainingAmount)

        // Audit logs capture generate & edit
        val audits = database.auditHistoryDao().observeAllAudits(50).first()
        assertTrue(audits.any { it.actionType == AuditActionType.TEN_DAY_BILL_GENERATED.name })
        assertTrue(audits.any { it.actionType == AuditActionType.TEN_DAY_BILL_EDITED.name })
    }

    @Test
    fun `req5 feed purchase weightPerBagKg supplier summary paymentStatus and sale oversell guard`() = runBlocking {
        setupOwner()
        val cid = addCustomer("Kiran Deshmukh", "9711111141")
        val prod = (animalFeedRepository.saveProduct(
            productName = "Sarki Pend",
            category = FeedCategory.CATTLE_FEED,
            unit = FeedUnit.BAGS,
            purchasePrice = BigDecimal("1000.00"),
            sellingPrice = BigDecimal("1200.00"),
            openingStock = 0.0,
            lowStockThreshold = 2.0,
            supplierName = "Sahyadri Feeds"
        ) as FeedResult.Success).data

        // Partially paid purchase of 10 bags @ 50kg each
        val purchase = (animalFeedRepository.createPurchase(
            purchaseDate = "2026-12-03",
            supplierName = "Sahyadri Feeds",
            supplierMobile = "9800000001",
            invoiceNumber = "INV-101",
            items = listOf(FeedPurchaseLineInput(prod.productId, 10.0, BigDecimal("1000.00"), weightPerBagKg = 50.0)),
            paidAmount = BigDecimal("4000.00"),
            paymentMode = PaymentMode.UPI,
            remarks = "Partial payment"
        ) as FeedResult.Success).data
        assertEquals(FeedPurchasePaymentStatus.PARTIALLY_PAID, purchase.paymentStatus)
        assertEquals(50.0, purchase.items.first().weightPerBagKg, 0.001)

        // Pay remaining ₹6000 -> becomes PAID
        val paidPurchase = (animalFeedRepository.recordPurchasePayment(
            purchaseId = purchase.purchaseId,
            paymentAmount = BigDecimal("6000.00"),
            paymentMode = PaymentMode.BANK_TRANSFER,
            paymentDate = "2026-12-04",
            remarks = "Final settlement"
        ) as FeedResult.Success).data
        assertEquals(FeedPurchasePaymentStatus.PAID, paidPurchase.paymentStatus)

        // Oversell blocked (stock = 10, try selling 12)
        val oversell = animalFeedRepository.createSaleOrder(
            customerId = cid,
            saleDate = "2026-12-05",
            items = listOf(FeedSaleLineInput(prod.productId, 12.0, BigDecimal("1200.00"))),
            settlementMode = FeedSettlementMode.CASH_PAID,
            paidAtSaleAmount = BigDecimal("14400.00"),
            remarks = "Too much",
            paymentMethod = PaymentMode.CASH
        )
        assertEquals(FeedError.INSUFFICIENT_STOCK, (oversell as FeedResult.Failure).error)

        // Valid CASH_PAID sale via UPI of 3 bags -> stock becomes 7
        val sale = (animalFeedRepository.createSaleOrder(
            customerId = cid,
            saleDate = "2026-12-05",
            items = listOf(FeedSaleLineInput(prod.productId, 3.0, BigDecimal("1200.00"))),
            settlementMode = FeedSettlementMode.CASH_PAID,
            paidAtSaleAmount = BigDecimal("3600.00"),
            remarks = "Cash UPI",
            paymentMethod = PaymentMode.UPI
        ) as FeedResult.Success).data
        assertEquals(PaymentMode.UPI, sale.paymentMethod)
        assertEquals(FeedSettlementMode.CASH_PAID, sale.settlementMode)

        val stats = animalFeedRepository.observeDashboardStats("2026-12-05", "2026-12").first()
        assertEquals(10.0, stats.totalPurchasedQty, 0.001)
        assertEquals(3.0, stats.totalSoldQty, 0.001)
        assertEquals(7.0, stats.totalAvailableStockQty, 0.001)
        assertEquals(1, stats.supplierSummaries.size)
        assertEquals("Sahyadri Feeds", stats.supplierSummaries.first().supplierName)
        assertEquals(BigDecimal("0.00"), stats.supplierSummaries.first().outstandingAmount)
        assertFalse(stats.supplierSummaries.isEmpty())
    }
}

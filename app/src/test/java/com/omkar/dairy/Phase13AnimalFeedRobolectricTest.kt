package com.omkar.dairy

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.omkar.dairy.data.backup.BackupSnapshotSerializer
import com.omkar.dairy.data.local.KeystoreCryptoManager
import com.omkar.dairy.data.local.OmkarDairyDatabase
import com.omkar.dairy.data.local.SessionPreferences
import com.omkar.dairy.data.rate.RoomRateProvider
import com.omkar.dairy.data.repository.AdminRepositoryImpl
import com.omkar.dairy.data.repository.AnimalFeedRepositoryImpl
import com.omkar.dairy.data.repository.CustomerAuthRepositoryImpl
import com.omkar.dairy.data.repository.CustomerLedgerRepositoryImpl
import com.omkar.dairy.data.repository.CustomerRepositoryImpl
import com.omkar.dairy.data.repository.MilkCollectionRepositoryImpl
import com.omkar.dairy.data.repository.OwnerRepositoryImpl
import com.omkar.dairy.data.repository.RateRepositoryImpl
import com.omkar.dairy.data.repository.ReceiptRepositoryImpl
import com.omkar.dairy.domain.model.AccountStatus
import com.omkar.dairy.domain.model.AppLanguage
import com.omkar.dairy.domain.model.BackupResult
import com.omkar.dairy.domain.model.CollectionSession
import com.omkar.dairy.domain.model.CustomerRegistrationRequest
import com.omkar.dairy.domain.model.CustomerStatus
import com.omkar.dairy.domain.model.DomainResult
import com.omkar.dairy.domain.model.FeedCategory
import com.omkar.dairy.domain.model.FeedError
import com.omkar.dairy.domain.model.FeedMovementType
import com.omkar.dairy.domain.model.FeedOrderStatus
import com.omkar.dairy.domain.model.FeedPaymentStatus
import com.omkar.dairy.domain.model.FeedPurchaseLineInput
import com.omkar.dairy.domain.model.FeedPurchaseStatus
import com.omkar.dairy.domain.model.FeedReportFilter
import com.omkar.dairy.domain.model.FeedReportType
import com.omkar.dairy.domain.model.FeedResult
import com.omkar.dairy.domain.model.FeedSaleLineInput
import com.omkar.dairy.domain.model.FeedSettlementMode
import com.omkar.dairy.domain.model.FeedUnit
import com.omkar.dairy.domain.model.MilkType
import com.omkar.dairy.domain.model.OwnerRegistrationRequest
import com.omkar.dairy.domain.model.PaymentMode
import com.omkar.dairy.domain.model.RateEntryMode
import com.omkar.dairy.domain.model.RateEntryStatus
import com.omkar.dairy.domain.model.RateResult
import com.omkar.dairy.domain.model.ReceiptResult
import com.omkar.dairy.domain.model.ReceiptType
import com.omkar.dairy.domain.model.ShareChannel
import com.omkar.dairy.domain.model.SubscriptionPaymentStatus
import com.omkar.dairy.domain.model.SubscriptionPlanType
import com.omkar.dairy.domain.model.TenDayDeductionKind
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
class Phase13AnimalFeedRobolectricTest {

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
    private lateinit var receiptRepository: ReceiptRepositoryImpl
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
        collectionRepository = MilkCollectionRepositoryImpl(database, rateProvider, context)
        ledgerRepository = CustomerLedgerRepositoryImpl(database, context)
        animalFeedRepository = AnimalFeedRepositoryImpl(database, sessionPreferences, receiptRepository, context)
    }

    @After
    fun teardown() {
        database.close()
        File(context.filesDir, "receipts").deleteRecursively()
        File(context.filesDir, "reports").deleteRecursively()
        Dispatchers.resetMain()
    }

    private fun sampleOwnerRequest(
        name: String,
        mobile: String,
        dairyName: String,
        password: String = "OwnerPass1"
    ) = OwnerRegistrationRequest(
        ownerName = name,
        mobileNumber = mobile,
        alternateMobile = null,
        email = null,
        fullAddress = "Plot 12, Market Yard",
        village = "Baramati",
        taluka = "Baramati",
        district = "Pune",
        state = "Maharashtra",
        dairyName = dairyName,
        dairyCode = null,
        dairyContactNumber = mobile,
        password = password,
        initialStatus = AccountStatus.ACTIVE,
        planType = SubscriptionPlanType.YEARLY,
        validFrom = "2026-01-01",
        validTill = "2026-12-31",
        paymentStatus = SubscriptionPaymentStatus.PAID
    )

    private fun sampleCustomerRequest(
        name: String,
        mobile: String,
        password: String = "CustPass1"
    ) = CustomerRegistrationRequest(
        customerName = name,
        mobileNumber = mobile,
        fullAddress = "Near Mandir, Baramati",
        village = "Baramati",
        milkType = MilkType.COW,
        password = password,
        status = CustomerStatus.ACTIVE,
        accountStartDate = "2026-12-01",
        remarks = null
    )

    private suspend fun setupOwnerAndCustomer(): Long {
        TestAdminSeeder.seedAndLoginGlobalAdmin(database, sessionPreferences, "Admin", "8623010275", null, "AdminSecret1")
        adminRepository.registerOwner(sampleOwnerRequest("Owner One", "9811111111", "Omkar Dairy One"))
        adminRepository.logoutAdmin()
        assertTrue(ownerRepository.login("9811111111", "OwnerPass1") is DomainResult.Success)
        val created = (customerAuthRepository.registerCustomerWithLogin(
            sampleCustomerRequest("Suresh Patil", "9711111111")
        ) as DomainResult.Success).data
        return created.customer.customerId
    }

    @Test
    fun `product CRUD duplicate detection active toggle and dependency protection`() = runBlocking {
        setupOwnerAndCustomer()

        val p1 = (animalFeedRepository.saveProduct(
            productName = "Indraneel Gold",
            category = FeedCategory.CATTLE_FEED,
            unit = FeedUnit.BAGS,
            purchasePrice = BigDecimal("1150.00"),
            sellingPrice = BigDecimal("1250.00"),
            openingStock = 20.0,
            lowStockThreshold = 5.0,
            supplierName = "Indraneel Agro",
            remarks = "50kg bag"
        ) as FeedResult.Success).data
        assertEquals("FEED-P-0001", p1.productCode)
        assertEquals(20.0, p1.stockQuantity, 0.001)

        // Opening stock generates an ADJUSTMENT_IN stock movement
        val movements = animalFeedRepository.observeStockMovements(p1.productId).first()
        assertEquals(1, movements.size)
        assertEquals(FeedMovementType.ADJUSTMENT_IN, movements.first().movementType)

        // Normalized duplicate name rejected
        val dup = animalFeedRepository.saveProduct(
            productName = "  indraneel   gold  ",
            category = FeedCategory.CATTLE_FEED,
            unit = FeedUnit.BAGS,
            purchasePrice = BigDecimal("1100.00"),
            sellingPrice = BigDecimal("1200.00"),
            openingStock = 5.0,
            lowStockThreshold = 2.0
        )
        assertEquals(FeedError.DUPLICATE_PRODUCT_NAME, (dup as FeedResult.Failure).error)

        // Product with opening stock movement cannot be deleted (dependency guard)
        val delProtected = animalFeedRepository.deleteProductIfUnused(p1.productId)
        assertEquals(FeedError.PRODUCT_HAS_DEPENDENCIES, (delProtected as FeedResult.Failure).error)

        // Unused zero-opening-stock product can be created and deleted cleanly
        val unused = (animalFeedRepository.saveProduct(
            productName = "Mineral Mix Temp",
            category = FeedCategory.SUPPLEMENTS,
            unit = FeedUnit.PACKET,
            purchasePrice = BigDecimal("80.00"),
            sellingPrice = BigDecimal("100.00"),
            openingStock = 0.0,
            lowStockThreshold = 3.0
        ) as FeedResult.Success).data
        assertTrue(animalFeedRepository.deleteProductIfUnused(unused.productId) is FeedResult.Success)
        assertFalse(animalFeedRepository.observeProducts().first().any { it.productId == unused.productId })

        // Deactivate product -> blocked from new sales or purchases
        assertTrue(animalFeedRepository.toggleProductActive(p1.productId, false) is FeedResult.Success)
        val inactiveCheck = animalFeedRepository.createPurchase(
            purchaseDate = "2026-12-05",
            supplierName = "Supplier A",
            items = listOf(FeedPurchaseLineInput(p1.productId, 5.0, BigDecimal("1150.00")))
        )
        assertEquals(FeedError.PRODUCT_INACTIVE, (inactiveCheck as FeedResult.Failure).error)
    }

    @Test
    fun `stock adjustments enforce positive quantities and insufficient stock protection`() = runBlocking {
        setupOwnerAndCustomer()

        val p1 = (animalFeedRepository.saveProduct(
            productName = "Makka Bharda",
            category = FeedCategory.FODDER,
            unit = FeedUnit.KG,
            purchasePrice = BigDecimal("28.00"),
            sellingPrice = BigDecimal("34.00"),
            openingStock = 50.0,
            lowStockThreshold = 15.0
        ) as FeedResult.Success).data

        // Valid stock IN
        val added = (animalFeedRepository.adjustStock(
            productId = p1.productId,
            movementType = FeedMovementType.RETURN_IN,
            quantity = 10.0,
            movementDate = "2026-12-05",
            remarks = "Customer return"
        ) as FeedResult.Success).data
        assertEquals(60.0, added.stockQuantity, 0.001)

        // Exceeding ADJUSTMENT_OUT blocked
        val overOut = animalFeedRepository.adjustStock(
            productId = p1.productId,
            movementType = FeedMovementType.ADJUSTMENT_OUT,
            quantity = 75.0,
            movementDate = "2026-12-05",
            remarks = "Spoilage"
        )
        assertEquals(FeedError.INSUFFICIENT_STOCK, (overOut as FeedResult.Failure).error)

        // Valid ADJUSTMENT_OUT reduces stock to low stock threshold
        val out = (animalFeedRepository.adjustStock(
            productId = p1.productId,
            movementType = FeedMovementType.ADJUSTMENT_OUT,
            quantity = 48.0,
            movementDate = "2026-12-05",
            remarks = "Damaged bag"
        ) as FeedResult.Success).data
        assertEquals(12.0, out.stockQuantity, 0.001)
        assertTrue(out.isLowStock)
    }

    @Test
    fun `feed purchases update stock weighted average cost supplier payable and cancellation reversal`() = runBlocking {
        val customerId = setupOwnerAndCustomer()

        val prod = (animalFeedRepository.saveProduct(
            productName = "Godrej Bypass",
            category = FeedCategory.CATTLE_FEED,
            unit = FeedUnit.BAGS,
            purchasePrice = BigDecimal("1000.00"),
            sellingPrice = BigDecimal("1300.00"),
            openingStock = 10.0,
            lowStockThreshold = 5.0
        ) as FeedResult.Success).data

        // Purchase 10 bags @ 1200 -> total 12000, paid 5000, pending 7000; avg cost = (10*1000 + 10*1200)/20 = 1100.00
        val purchase1 = (animalFeedRepository.createPurchase(
            purchaseDate = "2026-12-04",
            supplierName = "Sahyadri Feeds",
            supplierMobile = "9822334455",
            invoiceNumber = "INV-101",
            items = listOf(FeedPurchaseLineInput(prod.productId, 10.0, BigDecimal("1200.00"))),
            paidAmount = BigDecimal("5000.00"),
            paymentMode = PaymentMode.UPI,
            remarks = "First stock"
        ) as FeedResult.Success).data

        assertEquals(BigDecimal("12000.00"), purchase1.totalAmount)
        assertEquals(BigDecimal("5000.00"), purchase1.paidAmount)
        assertEquals(BigDecimal("7000.00"), purchase1.pendingAmount)

        val updatedProd = animalFeedRepository.observeProducts().first().first { it.productId == prod.productId }
        assertEquals(20.0, updatedProd.stockQuantity, 0.001)
        assertEquals(BigDecimal("1100.00"), updatedProd.purchasePrice)

        // Overpaying purchase rejected
        val overpay = animalFeedRepository.recordPurchasePayment(
            purchaseId = purchase1.purchaseId,
            paymentAmount = BigDecimal("7500.00"),
            paymentMode = PaymentMode.CASH
        )
        assertEquals(FeedError.PAID_EXCEEDS_TOTAL, (overpay as FeedResult.Failure).error)

        // Valid supplier partial payment updates pending payable
        val paidPurchase = (animalFeedRepository.recordPurchasePayment(
            purchaseId = purchase1.purchaseId,
            paymentAmount = BigDecimal("3000.00"),
            paymentMode = PaymentMode.BANK_TRANSFER
        ) as FeedResult.Success).data
        assertEquals(BigDecimal("8000.00"), paidPurchase.paidAmount)
        assertEquals(BigDecimal("4000.00"), paidPurchase.pendingAmount)

        // Sell 12 bags -> stock becomes 8 (< 10 purchased in purchase1) -> cancelling purchase1 must be blocked
        assertTrue(
            animalFeedRepository.createSaleOrder(
                customerId = customerId,
                saleDate = "2026-12-05",
                items = listOf(FeedSaleLineInput(prod.productId, 12.0, BigDecimal("1300.00"))),
                settlementMode = FeedSettlementMode.CASH_PAID
            ) is FeedResult.Success
        )
        val blockedCancel = animalFeedRepository.cancelPurchase(purchase1.purchaseId, "Mistake")
        assertEquals(FeedError.PURCHASE_STOCK_ALREADY_CONSUMED, (blockedCancel as FeedResult.Failure).error)

        // Second purchase of 5 bags with unconsumed stock can be cancelled cleanly
        val purchase2 = (animalFeedRepository.createPurchase(
            purchaseDate = "2026-12-06",
            supplierName = "Sahyadri Feeds",
            items = listOf(FeedPurchaseLineInput(prod.productId, 5.0, BigDecimal("1220.00"))),
            paidAmount = BigDecimal.ZERO
        ) as FeedResult.Success).data
        assertEquals(13.0, animalFeedRepository.observeProducts().first().first().stockQuantity, 0.001)

        assertTrue(animalFeedRepository.cancelPurchase(purchase2.purchaseId, "Duplicate invoice") is FeedResult.Success)
        assertEquals(8.0, animalFeedRepository.observeProducts().first().first().stockQuantity, 0.001)
        val cancelledPur = animalFeedRepository.observePurchases().first().first { it.purchaseId == purchase2.purchaseId }
        assertEquals(FeedPurchaseStatus.CANCELLED, cancelledPur.status)
        assertEquals(BigDecimal("0.00"), cancelledPur.pendingAmount)
    }

    @Test
    fun `customer feed sales cash credit bill deduction ten day slip and cancellation guards`() = runBlocking {
        val customerId = setupOwnerAndCustomer()

        // Setup active rate chart + milk collection for 10-day slip verification
        val chart = (rateRepository.createRateChart(
            chartName = "Cow Standard",
            milkType = MilkType.COW,
            effectiveFrom = "2026-12-01",
            effectiveTo = null,
            remarks = null
        ) as RateResult.Success).data
        rateRepository.addRateEntry(
            rateChartId = chart.rateChartId,
            entryMode = RateEntryMode.EXACT,
            fatRaw = "4.0",
            snfRaw = "8.5",
            fatMinRaw = "",
            fatMaxRaw = "",
            snfMinRaw = "",
            snfMaxRaw = "",
            rateRaw = "40.00",
            effectiveFrom = "2026-12-01",
            remarks = null,
            status = RateEntryStatus.ACTIVE
        )
        rateRepository.activateRateChart(chart.rateChartId)
        collectionRepository.saveCollection(
            customerId = customerId,
            collectionDate = "2026-12-02",
            session = CollectionSession.MORNING,
            milkType = MilkType.COW,
            liters = 100.0,
            fat = 4.0,
            snf = 8.5
        ) // Milk credit = 4000.00

        val feed1 = (animalFeedRepository.saveProduct(
            productName = "Sugras Feed",
            category = FeedCategory.CATTLE_FEED,
            unit = FeedUnit.BAGS,
            purchasePrice = BigDecimal("1100.00"),
            sellingPrice = BigDecimal("1200.00"),
            openingStock = 20.0,
            lowStockThreshold = 4.0
        ) as FeedResult.Success).data
        val feed2 = (animalFeedRepository.saveProduct(
            productName = "Calci Boost",
            category = FeedCategory.SUPPLEMENTS,
            unit = FeedUnit.PACKET,
            purchasePrice = BigDecimal("200.00"),
            sellingPrice = BigDecimal("250.00"),
            openingStock = 30.0,
            lowStockThreshold = 5.0
        ) as FeedResult.Success).data

        // Multi-item sale with CREDIT_DUE (total 2*1200 + 2*250 = 2900, paid at sale 400 -> due 2500)
        val creditOrder = (animalFeedRepository.createSaleOrder(
            customerId = customerId,
            saleDate = "2026-12-03",
            items = listOf(
                FeedSaleLineInput(feed1.productId, 2.0, BigDecimal("1200.00")),
                FeedSaleLineInput(feed2.productId, 2.0, BigDecimal("250.00"))
            ),
            settlementMode = FeedSettlementMode.CREDIT_DUE,
            paidAtSaleAmount = BigDecimal("400.00")
        ) as FeedResult.Success).data
        assertEquals(BigDecimal("2900.00"), creditOrder.totalAmount)
        assertEquals(BigDecimal("400.00"), creditOrder.paidAtSaleAmount)
        assertEquals(BigDecimal("2500.00"), creditOrder.pendingDueAmount)
        assertNotNull(creditOrder.linkedDuesTxId)

        // Direct DEDUCT_FROM_BILL sale of 1 bag (1200) -> links BOTH dues + adjustment
        val billOrder = (animalFeedRepository.createSaleOrder(
            customerId = customerId,
            saleDate = "2026-12-04",
            items = listOf(FeedSaleLineInput(feed1.productId, 1.0, BigDecimal("1200.00"))),
            settlementMode = FeedSettlementMode.DEDUCT_FROM_BILL
        ) as FeedResult.Success).data
        assertEquals(BigDecimal("1200.00"), billOrder.billDeductedAmount)
        assertEquals(BigDecimal("0.00"), billOrder.pendingDueAmount)
        assertNotNull(billOrder.linkedAdjustmentTxId)

        // 10-day milk slip sees feed dues (2500 + 1200) and deduction (1200)
        val slipBeforeConvert = receiptRepository.getTenDayMilkSlipData(customerId, "2026-12-01", "2026-12-10")!!
        val feedRow = slipBeforeConvert.deductionRows.first { it.kind == TenDayDeductionKind.FEED }
        assertEquals(BigDecimal("1200.00"), feedRow.deducted)
        assertEquals(BigDecimal("2500.00"), feedRow.remainingBalance)

        // Convert creditOrder to DEDUCT_FROM_BILL later -> total bill deducted becomes 3700
        val converted = (animalFeedRepository.deductOrderFromMilkBill(creditOrder.orderId) as FeedResult.Success).data
        assertEquals(FeedSettlementMode.DEDUCT_FROM_BILL, converted.settlementMode)
        assertEquals(BigDecimal("2500.00"), converted.billDeductedAmount)
        assertEquals(BigDecimal("0.00"), converted.pendingDueAmount)

        val slipAfterConvert = receiptRepository.getTenDayMilkSlipData(customerId, "2026-12-01", "2026-12-10")!!
        val feedRowAfter = slipAfterConvert.deductionRows.first { it.kind == TenDayDeductionKind.FEED }
        assertEquals(BigDecimal("3700.00"), feedRowAfter.deducted)
        assertEquals(BigDecimal("0.00"), feedRowAfter.remainingBalance)

        // Cancel billOrder -> restores 1.0 bag stock and reverses linked ledger transactions
        assertTrue(animalFeedRepository.cancelSaleOrder(billOrder.orderId, "Customer cancelled") is FeedResult.Success)
        val prodAfterCancel = animalFeedRepository.observeProducts().first().first { it.productId == feed1.productId }
        assertEquals(18.0, prodAfterCancel.stockQuantity, 0.001)
        val cancelledOrd = animalFeedRepository.observeOrders().first().first { it.orderId == billOrder.orderId }
        assertEquals(FeedOrderStatus.CANCELLED, cancelledOrd.status)

        // Order with later feed payment blocks direct cancellation
        val openOrd = (animalFeedRepository.createSaleOrder(
            customerId = customerId,
            saleDate = "2026-12-06",
            items = listOf(FeedSaleLineInput(feed1.productId, 1.0, BigDecimal("1200.00"))),
            settlementMode = FeedSettlementMode.CREDIT_DUE
        ) as FeedResult.Success).data
        assertTrue(
            animalFeedRepository.recordCustomerFeedPayment(
                customerId = customerId,
                paymentDate = "2026-12-07",
                amount = BigDecimal("200.00"),
                paymentMode = PaymentMode.CASH,
                targetOrderId = openOrd.orderId
            ) is FeedResult.Success
        )
        assertEquals(
            FeedError.ORDER_HAS_LATER_PAYMENTS,
            (animalFeedRepository.cancelSaleOrder(openOrd.orderId, "Try cancel") as FeedResult.Failure).error
        )
    }

    @Test
    fun `customer feed payments FIFO and targeted order allocation plus reversal`() = runBlocking {
        val customerId = setupOwnerAndCustomer()

        val feed = (animalFeedRepository.saveProduct(
            productName = "Dairy Ration",
            category = FeedCategory.CATTLE_FEED,
            unit = FeedUnit.BAGS,
            purchasePrice = BigDecimal("900.00"),
            sellingPrice = BigDecimal("1000.00"),
            openingStock = 50.0,
            lowStockThreshold = 5.0
        ) as FeedResult.Success).data

        val ord1 = (animalFeedRepository.createSaleOrder(
            customerId = customerId,
            saleDate = "2026-12-02",
            items = listOf(FeedSaleLineInput(feed.productId, 0.5, BigDecimal("1000.00"))),
            settlementMode = FeedSettlementMode.CREDIT_DUE
        ) as FeedResult.Success).data // 500 due

        val ord2 = (animalFeedRepository.createSaleOrder(
            customerId = customerId,
            saleDate = "2026-12-04",
            items = listOf(FeedSaleLineInput(feed.productId, 0.7, BigDecimal("1000.00"))),
            settlementMode = FeedSettlementMode.CREDIT_DUE
        ) as FeedResult.Success).data // 700 due

        // FIFO payment of 800 settles ord1 (500) + partial ord2 (300)
        val fifoPay = (animalFeedRepository.recordCustomerFeedPayment(
            customerId = customerId,
            paymentDate = "2026-12-05",
            amount = BigDecimal("800.00"),
            paymentMode = PaymentMode.UPI,
            referenceNumber = "UPI-800"
        ) as FeedResult.Success).data
        assertTrue(fifoPay.paymentNumber.startsWith("FPAY-") && fifoPay.paymentNumber.endsWith("-00001"))

        val ordersAfterFifo = animalFeedRepository.observeOrders().first().associateBy { it.orderId }
        assertEquals(BigDecimal("0.00"), ordersAfterFifo[ord1.orderId]!!.pendingDueAmount)
        assertEquals(BigDecimal("400.00"), ordersAfterFifo[ord2.orderId]!!.pendingDueAmount)

        // Reverse FIFO payment -> restores dues back to 500 and 700
        assertTrue(animalFeedRepository.reverseCustomerFeedPayment(fifoPay.paymentId, "UPI failed") is FeedResult.Success)
        val payAfterReverse = animalFeedRepository.observeCustomerFeedPayments(customerId).first().first()
        assertEquals(FeedPaymentStatus.REVERSED, payAfterReverse.status)

        val ordersAfterReverse = animalFeedRepository.observeOrders().first().associateBy { it.orderId }
        assertEquals(BigDecimal("500.00"), ordersAfterReverse[ord1.orderId]!!.pendingDueAmount)
        assertEquals(BigDecimal("700.00"), ordersAfterReverse[ord2.orderId]!!.pendingDueAmount)

        // Targeted payment strictly on ord2 for 700 leaves ord1 intact (500) and ord2 settled (0)
        assertTrue(
            animalFeedRepository.recordCustomerFeedPayment(
                customerId = customerId,
                paymentDate = "2026-12-06",
                amount = BigDecimal("700.00"),
                paymentMode = PaymentMode.CASH,
                targetOrderId = ord2.orderId
            ) is FeedResult.Success
        )
        val ordersAfterTargeted = animalFeedRepository.observeOrders().first().associateBy { it.orderId }
        assertEquals(BigDecimal("500.00"), ordersAfterTargeted[ord1.orderId]!!.pendingDueAmount)
        assertEquals(BigDecimal("0.00"), ordersAfterTargeted[ord2.orderId]!!.pendingDueAmount)
    }

    @Test
    fun `multi tenant isolation and read only customer portal feed ledger`() = runBlocking {
        TestAdminSeeder.seedAndLoginGlobalAdmin(database, sessionPreferences, "Admin", "8623010275", null, "AdminSecret1")
        adminRepository.registerOwner(sampleOwnerRequest("Owner One", "9811111111", "Dairy One"))
        adminRepository.registerOwner(sampleOwnerRequest("Owner Two", "9822222222", "Dairy Two"))
        adminRepository.logoutAdmin()

        // Owner 1 creates product + customer + credit feed sale
        assertTrue(ownerRepository.login("9811111111", "OwnerPass1") is DomainResult.Success)
        val c1 = (customerAuthRepository.registerCustomerWithLogin(
            sampleCustomerRequest("Owner1 Farmer", "9711111111")
        ) as DomainResult.Success).data.customer
        val p1 = (animalFeedRepository.saveProduct(
            productName = "Owner1 Pelleted Feed",
            category = FeedCategory.CATTLE_FEED,
            unit = FeedUnit.BAGS,
            purchasePrice = BigDecimal("950.00"),
            sellingPrice = BigDecimal("1100.00"),
            openingStock = 15.0,
            lowStockThreshold = 3.0
        ) as FeedResult.Success).data
        val o1 = (animalFeedRepository.createSaleOrder(
            customerId = c1.customerId,
            saleDate = "2026-12-05",
            items = listOf(FeedSaleLineInput(p1.productId, 2.0, BigDecimal("1100.00"))),
            settlementMode = FeedSettlementMode.CREDIT_DUE
        ) as FeedResult.Success).data
        ownerRepository.logout()

        // Owner 2 logs in: sees zero Owner 1 products/orders and CANNOT mutate Owner 1 entities
        assertTrue(ownerRepository.login("9822222222", "OwnerPass1") is DomainResult.Success)
        assertTrue(animalFeedRepository.observeProducts().first().isEmpty())
        assertTrue(animalFeedRepository.observeOrders().first().isEmpty())
        assertEquals(
            FeedError.UNAUTHORIZED_ACCESS,
            (animalFeedRepository.adjustStock(p1.productId, FeedMovementType.ADJUSTMENT_IN, 5.0) as FeedResult.Failure).error
        )
        assertEquals(
            FeedError.UNAUTHORIZED_ACCESS,
            (animalFeedRepository.cancelSaleOrder(o1.orderId, "Cross tenant") as FeedResult.Failure).error
        )
        ownerRepository.logout()

        // Customer 1 logs in -> read-only access to own feed ledger ONLY; writes blocked
        assertTrue(customerAuthRepository.loginCustomer("9711111111", "CustPass1") is DomainResult.Success)
        val myLedgerViaFeedRepo = animalFeedRepository.observeMyCustomerFeedLedgerDetail().first()!!
        val myLedgerViaPortalRepo = customerAuthRepository.observeMyFeedLedgerDetail().first()!!
        assertEquals(c1.customerId, myLedgerViaFeedRepo.summary.customerId)
        assertEquals(BigDecimal("2200.00"), myLedgerViaFeedRepo.summary.outstandingDueAmount)
        assertEquals(1, myLedgerViaPortalRepo.orders.size)
        assertEquals(
            FeedError.UNAUTHORIZED_ACCESS,
            (animalFeedRepository.saveProduct(
                productName = "Rogue",
                category = FeedCategory.OTHER,
                unit = FeedUnit.KG,
                purchasePrice = BigDecimal("10.00"),
                sellingPrice = BigDecimal("12.00"),
                openingStock = 1.0,
                lowStockThreshold = 1.0
            ) as FeedResult.Failure).error
        )
    }

    @Test
    fun `pdf receipt and all five feed report exports generate non empty valid files`() = runBlocking {
        val customerId = setupOwnerAndCustomer()

        val prod = (animalFeedRepository.saveProduct(
            productName = "Nandini Gold",
            category = FeedCategory.CATTLE_FEED,
            unit = FeedUnit.BAGS,
            purchasePrice = BigDecimal("1050.00"),
            sellingPrice = BigDecimal("1200.00"),
            openingStock = 12.0,
            lowStockThreshold = 5.0
        ) as FeedResult.Success).data

        animalFeedRepository.createPurchase(
            purchaseDate = "2026-12-03",
            supplierName = "Nandini Mill",
            items = listOf(FeedPurchaseLineInput(prod.productId, 8.0, BigDecimal("1050.00"))),
            paidAmount = BigDecimal("4000.00")
        )
        val order = (animalFeedRepository.createSaleOrder(
            customerId = customerId,
            saleDate = "2026-12-05",
            items = listOf(FeedSaleLineInput(prod.productId, 3.0, BigDecimal("1200.00"))),
            settlementMode = FeedSettlementMode.CREDIT_DUE,
            paidAtSaleAmount = BigDecimal("600.00")
        ) as FeedResult.Success).data
        val payment = (animalFeedRepository.recordCustomerFeedPayment(
            customerId = customerId,
            paymentDate = "2026-12-06",
            amount = BigDecimal("1000.00"),
            paymentMode = PaymentMode.UPI
        ) as FeedResult.Success).data

        // Sale receipt (Marathi) & share draft
        val saleReceipt = (animalFeedRepository.generateSaleOrderReceipt(order.orderId, AppLanguage.MARATHI) as FeedResult.Success).data
        assertEquals(ReceiptType.ANIMAL_FEED_SALE, saleReceipt.receiptType)
        assertTrue(saleReceipt.receiptNumber.startsWith("OMK-FEED-"))
        val salePdf = File(android.net.Uri.parse(saleReceipt.fileUri!!).path!!)
        assertTrue(salePdf.exists() && salePdf.length() > 100L)
        assertTrue(salePdf.readBytes().copyOfRange(0, 4).toString(Charsets.US_ASCII) == "%PDF")

        val saleShare = receiptRepository.buildShareDraftForReceipt(saleReceipt.receiptId, ShareChannel.WHATSAPP)
        assertNotNull(saleShare)
        assertTrue(saleShare!!.englishMessage.contains(order.orderNumber))

        // Feed payment receipt (English) & regenerateReceipt switch
        val payReceipt = (animalFeedRepository.generateFeedPaymentReceipt(payment.paymentId, AppLanguage.ENGLISH) as FeedResult.Success).data
        assertEquals(ReceiptType.ANIMAL_FEED_PAYMENT, payReceipt.receiptType)
        assertTrue(payReceipt.receiptNumber.startsWith("OMK-FPAY-"))
        val payPdf = File(android.net.Uri.parse(payReceipt.fileUri!!).path!!)
        assertTrue(payPdf.exists() && payPdf.length() > 100L)

        val regen = receiptRepository.regenerateReceipt(payReceipt.receiptId, AppLanguage.MARATHI)
        assertTrue(regen is ReceiptResult.Success)

        // All 5 FeedReportType PDFs
        FeedReportType.entries.forEach { reportType ->
            val exportRes = animalFeedRepository.exportFeedReportPdf(
                filter = FeedReportFilter(
                    reportType = reportType,
                    startDate = "2026-12-01",
                    endDate = "2026-12-31"
                ),
                language = AppLanguage.MARATHI
            )
            assertTrue("Report export failed for $reportType", exportRes is FeedResult.Success)
            val file = (exportRes as FeedResult.Success).data
            assertTrue("PDF empty for $reportType", file.exists() && file.length() > 100L)
            assertTrue(file.readBytes().copyOfRange(0, 4).toString(Charsets.US_ASCII) == "%PDF")
        }
    }

    @Test
    fun `migration 12 to 13 preserves v12 data and v13 backup restore preserves all feed tables`() = runBlocking {
        // Part A: Migration v12 -> v13 preserves v12 data and creates all 8 new Phase 13 feed tables
        val dbName = "migration_v12_v13_test.db"
        context.deleteDatabase(dbName)

        val v12Helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(12) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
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
                                `updatedAt` INTEGER NOT NULL,
                                `isDeleted` INTEGER NOT NULL DEFAULT 0,
                                `deletedAt` INTEGER,
                                `deletedBy` TEXT,
                                `deletionReason` TEXT,
                                `recordVersion` INTEGER NOT NULL DEFAULT 1,
                                `syncStatus` TEXT NOT NULL DEFAULT 'PENDING',
                                `syncUuid` TEXT NOT NULL DEFAULT '',
                                `ownerId` INTEGER NOT NULL DEFAULT 1,
                                `dairyId` INTEGER NOT NULL DEFAULT 1
                            )
                            """.trimIndent()
                        )
                        db.execSQL(
                            "INSERT INTO `customers` (`customerId`, `customerCode`, `customerName`, `mobileNumber`, `normalizedMobileNumber`, `village`, `milkType`, `accountStartDate`, `status`, `createdAt`, `updatedAt`, `ownerId`, `dairyId`) VALUES (5, 'CUST-00005', 'V12 Farmer', '9700000005', '9700000005', 'Baramati', 'COW', '2026-01-01', 'ACTIVE', 1700000000000, 1700000000000, 1, 1)"
                        )
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
                })
                .build()
        )
        val rawDb = v12Helper.writableDatabase
        OmkarDairyDatabase.MIGRATION_12_13.migrate(rawDb)

        rawDb.query("SELECT customerName FROM customers WHERE customerId = 5").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("V12 Farmer", c.getString(0))
        }
        val expectedFeedTables = listOf(
            "feed_products",
            "feed_stock_movements",
            "feed_purchases",
            "feed_purchase_items",
            "feed_orders",
            "feed_order_items",
            "feed_customer_payments",
            "feed_sequences"
        )
        expectedFeedTables.forEach { table ->
            rawDb.query("SELECT name FROM sqlite_master WHERE type='table' AND name='$table'").use { c ->
                assertTrue("Missing table $table after MIGRATION_12_13", c.moveToFirst())
            }
        }
        rawDb.close()
        context.deleteDatabase(dbName)

        // Part B: v13 Backup & Restore preserves all feed products, purchases, orders, payments, movements, sequences
        val customerId = setupOwnerAndCustomer()
        val prod = (animalFeedRepository.saveProduct(
            productName = "Backup Pelleted Feed",
            category = FeedCategory.CATTLE_FEED,
            unit = FeedUnit.BAGS,
            purchasePrice = BigDecimal("1000.00"),
            sellingPrice = BigDecimal("1150.00"),
            openingStock = 10.0,
            lowStockThreshold = 2.0
        ) as FeedResult.Success).data
        animalFeedRepository.createPurchase(
            purchaseDate = "2026-12-03",
            supplierName = "Backup Supplier",
            items = listOf(FeedPurchaseLineInput(prod.productId, 5.0, BigDecimal("1000.00")))
        )
        val ord = (animalFeedRepository.createSaleOrder(
            customerId = customerId,
            saleDate = "2026-12-04",
            items = listOf(FeedSaleLineInput(prod.productId, 3.0, BigDecimal("1150.00"))),
            settlementMode = FeedSettlementMode.CREDIT_DUE
        ) as FeedResult.Success).data
        animalFeedRepository.recordCustomerFeedPayment(
            customerId = customerId,
            paymentDate = "2026-12-05",
            amount = BigDecimal("450.00"),
            paymentMode = PaymentMode.CASH
        )

        val exported = BackupSnapshotSerializer.exportSnapshot(database, System.currentTimeMillis())
        assertTrue(exported.schemaVersion >= 13)
        val parsed = (BackupSnapshotSerializer.parseAndValidateSnapshot(exported.jsonString) as BackupResult.Success).data

        // Wipe Phase 13 feed tables manually before restore
        val writable = database.openHelper.writableDatabase
        writable.execSQL("DELETE FROM feed_customer_payments")
        writable.execSQL("DELETE FROM feed_order_items")
        writable.execSQL("DELETE FROM feed_orders")
        writable.execSQL("DELETE FROM feed_purchase_items")
        writable.execSQL("DELETE FROM feed_purchases")
        writable.execSQL("DELETE FROM feed_stock_movements")
        writable.execSQL("DELETE FROM feed_products")
        writable.execSQL("DELETE FROM feed_sequences")
        assertTrue(animalFeedRepository.observeProducts().first().isEmpty())

        val restoreRes = BackupSnapshotSerializer.restoreSnapshotAtomically(database, parsed)
        assertTrue("Restore failed: $restoreRes", restoreRes is BackupResult.Success)

        val restoredProducts = animalFeedRepository.observeProducts().first()
        assertEquals(1, restoredProducts.size)
        assertEquals(12.0, restoredProducts.first().stockQuantity, 0.001)
        val restoredOrder = animalFeedRepository.observeOrders().first().first { it.orderId == ord.orderId }
        assertEquals(BigDecimal("3000.00"), restoredOrder.pendingDueAmount)
        assertEquals(1, animalFeedRepository.observePurchases().first().size)
        assertEquals(1, animalFeedRepository.observeCustomerFeedPayments(customerId).first().size)
        assertEquals(3, animalFeedRepository.observeStockMovements(prod.productId).first().size)
    }
}

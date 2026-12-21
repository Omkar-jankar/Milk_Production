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
import com.omkar.dairy.data.repository.CustomerRepositoryImpl
import com.omkar.dairy.data.repository.DairyFinanceRepositoryImpl
import com.omkar.dairy.data.repository.MilkCollectionRepositoryImpl
import com.omkar.dairy.data.repository.OperationsRepositoryImpl
import com.omkar.dairy.data.repository.OwnerRepositoryImpl
import com.omkar.dairy.data.repository.RateRepositoryImpl
import com.omkar.dairy.data.repository.ReceiptRepositoryImpl
import com.omkar.dairy.domain.model.AccountStatus
import com.omkar.dairy.domain.model.AuditModule
import com.omkar.dairy.domain.model.BackupResult
import com.omkar.dairy.domain.model.CollectionSession
import com.omkar.dairy.domain.model.CustomerRegistrationRequest
import com.omkar.dairy.domain.model.CustomerStatus
import com.omkar.dairy.domain.model.DomainResult
import com.omkar.dairy.domain.model.ExpenseCategory
import com.omkar.dairy.domain.model.ExpenseCreateUpdateInput
import com.omkar.dairy.domain.model.ExpensePaymentStatus
import com.omkar.dairy.domain.model.FeedCategory
import com.omkar.dairy.domain.model.FeedResult
import com.omkar.dairy.domain.model.FeedSaleLineInput
import com.omkar.dairy.domain.model.FeedSettlementMode
import com.omkar.dairy.domain.model.FeedUnit
import com.omkar.dairy.domain.model.FinanceDatePreset
import com.omkar.dairy.domain.model.FinanceError
import com.omkar.dairy.domain.model.FinanceReportFilter
import com.omkar.dairy.domain.model.FinanceReportType
import com.omkar.dairy.domain.model.FinanceResult
import com.omkar.dairy.domain.model.FinanceTransactionStatus
import com.omkar.dairy.domain.model.IncomeCategory
import com.omkar.dairy.domain.model.IncomeCreateUpdateInput
import com.omkar.dairy.domain.model.MilkSaleBuyerType
import com.omkar.dairy.domain.model.MilkType
import com.omkar.dairy.domain.model.OwnerRegistrationRequest
import com.omkar.dairy.domain.model.PaymentMode
import com.omkar.dairy.domain.model.ProfitLossPeriodMode
import com.omkar.dairy.domain.model.SubscriptionPaymentStatus
import com.omkar.dairy.domain.model.SubscriptionPlanType
import com.omkar.dairy.utils.DateTimeFormatterUtil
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
class Phase14FinanceProfitLossRobolectricTest {

    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var context: Context
    private lateinit var database: OmkarDairyDatabase
    private lateinit var sessionPreferences: SessionPreferences
    private lateinit var adminRepository: AdminRepositoryImpl
    private lateinit var ownerRepository: OwnerRepositoryImpl
    private lateinit var customerRepository: CustomerRepositoryImpl
    private lateinit var customerAuthRepository: CustomerAuthRepositoryImpl
    private lateinit var receiptRepository: ReceiptRepositoryImpl
    private lateinit var rateRepository: RateRepositoryImpl
    private lateinit var collectionRepository: MilkCollectionRepositoryImpl
    private lateinit var animalFeedRepository: AnimalFeedRepositoryImpl
    private lateinit var operationsRepository: OperationsRepositoryImpl
    private lateinit var financeRepository: DairyFinanceRepositoryImpl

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
        animalFeedRepository = AnimalFeedRepositoryImpl(database, sessionPreferences, receiptRepository, context)
        operationsRepository = OperationsRepositoryImpl(database, context, sessionPreferences)
        financeRepository = DairyFinanceRepositoryImpl(database, sessionPreferences, context)
    }

    @After
    fun teardown() {
        database.close()
        File(context.filesDir, "receipts").deleteRecursively()
        File(context.filesDir, "reports").deleteRecursively()
        File(context.filesDir, "finance_exports").deleteRecursively()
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
        accountStartDate = "2026-01-01",
        remarks = null
    )

    private suspend fun setupSingleOwner(): Long {
        TestAdminSeeder.seedAndLoginGlobalAdmin(database, sessionPreferences, "Admin", "8623010275", null, "AdminSecret1")
        val ownerReg = (adminRepository.registerOwner(
            sampleOwnerRequest("Owner One", "9811111111", "Omkar Dairy One")
        ) as DomainResult.Success).data
        adminRepository.logoutAdmin()
        assertTrue(ownerRepository.login("9811111111", "OwnerPass1") is DomainResult.Success)
        return ownerReg.dairyProfile!!.dairyId
    }

    private suspend fun setupTwoOwners(): Pair<Long, Long> {
        TestAdminSeeder.seedAndLoginGlobalAdmin(database, sessionPreferences, "Admin", "8623010275", null, "AdminSecret1")
        val o1 = (adminRepository.registerOwner(
            sampleOwnerRequest("Owner One", "9811111111", "Omkar Dairy One")
        ) as DomainResult.Success).data
        val o2 = (adminRepository.registerOwner(
            sampleOwnerRequest("Owner Two", "9822222222", "Sahyadri Dairy Two")
        ) as DomainResult.Success).data
        adminRepository.logoutAdmin()
        return Pair(o1.dairyProfile!!.dairyId, o2.dairyProfile!!.dairyId)
    }

    @Test
    fun `01_add dairy expense auto generates EXP sequence and audit log`() = runBlocking<Unit> {
        val dairyId = setupSingleOwner()
        val created = (financeRepository.createExpense(
            ExpenseCreateUpdateInput(
                expenseTitle = "MSEDCL Power Bill",
                category = ExpenseCategory.ELECTRICITY,
                amount = BigDecimal("2450.50"),
                expenseDate = "2026-12-05",
                paymentMode = PaymentMode.UPI,
                paymentStatus = ExpensePaymentStatus.PAID,
                paidTo = "MSEDCL Baramati",
                remarks = "November chilling unit power"
            )
        ) as FinanceResult.Success).data

        assertTrue(created.expenseNumber.startsWith("EXP-2026-"))
        assertEquals("EXP-2026-00001", created.expenseNumber)
        assertEquals(dairyId, created.dairyId)
        assertEquals(BigDecimal("2450.50"), created.amount)
        assertEquals(ExpensePaymentStatus.PAID, created.paymentStatus)

        val audits = database.auditHistoryDao().observeFilteredAudits(
            startDate = "2000-01-01",
            endDate = "2099-12-31",
            moduleFilter = AuditModule.EXPENSE.name,
            actionFilter = "ALL",
            recordIdFilter = created.expenseId.toString(),
            query = "",
            limit = 50
        ).first()
        assertTrue(audits.isNotEmpty())
    }

    @Test
    fun `02_edit dairy expense updates fields and preserves audit trail`() = runBlocking<Unit> {
        setupSingleOwner()
        val created = (financeRepository.createExpense(
            ExpenseCreateUpdateInput(
                expenseTitle = "Staff Salary",
                category = ExpenseCategory.SALARY,
                amount = BigDecimal("8000.00"),
                expenseDate = "2026-12-01",
                paymentMode = PaymentMode.BANK_TRANSFER,
                paymentStatus = ExpensePaymentStatus.PENDING,
                paidTo = "Ramesh Helper"
            )
        ) as FinanceResult.Success).data

        val updated = (financeRepository.updateExpense(
            expenseId = created.expenseId,
            input = ExpenseCreateUpdateInput(
                expenseTitle = "Staff Salary + Bonus",
                category = ExpenseCategory.SALARY,
                amount = BigDecimal("8500.00"),
                expenseDate = "2026-12-02",
                paymentMode = PaymentMode.CHEQUE,
                paymentStatus = ExpensePaymentStatus.PAID,
                paidTo = "Ramesh Helper",
                remarks = "Chq #1045"
            )
        ) as FinanceResult.Success).data

        assertEquals(created.expenseNumber, updated.expenseNumber)
        assertEquals("Staff Salary + Bonus", updated.title)
        assertEquals(BigDecimal("8500.00"), updated.amount)
        assertEquals(PaymentMode.CHEQUE, updated.paymentMode)
        assertEquals(ExpensePaymentStatus.PAID, updated.paymentStatus)
        val audits = database.auditHistoryDao().observeFilteredAudits(
            startDate = "2000-01-01",
            endDate = "2099-12-31",
            moduleFilter = AuditModule.EXPENSE.name,
            actionFilter = "ALL",
            recordIdFilter = created.expenseId.toString(),
            query = "",
            limit = 50
        ).first()
        assertTrue(audits.size >= 2)
    }

    @Test
    fun `03_soft delete and restore expense excludes deleted from P&L until restored`() = runBlocking<Unit> {
        setupSingleOwner()
        val exp = (financeRepository.createExpense(
            ExpenseCreateUpdateInput(
                expenseTitle = "Cooler Pump Repair",
                category = ExpenseCategory.EQUIPMENT,
                amount = BigDecimal("1800.00"),
                expenseDate = "2026-12-04",
                paymentMode = PaymentMode.CASH,
                paymentStatus = ExpensePaymentStatus.PAID,
                paidTo = "Patel Engineering"
            )
        ) as FinanceResult.Success).data

        assertTrue(financeRepository.softDeleteExpense(exp.expenseId, "Duplicate invoice") is FinanceResult.Success)
        assertTrue(financeRepository.observeActiveExpenses().first().isEmpty())
        assertEquals(1, financeRepository.observeDeletedExpenses().first().size)

        val plWhileDeleted = (financeRepository.getProfitLossStatement(
            startDate = "2026-12-01",
            endDate = "2026-12-31",
            periodMode = ProfitLossPeriodMode.MONTHLY
        ) as FinanceResult.Success).data
        assertEquals(BigDecimal("0.00"), plWhileDeleted.totalExpenses)

        val restored = (financeRepository.restoreExpense(exp.expenseId) as FinanceResult.Success).data
        assertFalse(restored.isDeleted)
        assertEquals(1, financeRepository.observeActiveExpenses().first().size)

        val plAfterRestore = (financeRepository.getProfitLossStatement(
            startDate = "2026-12-01",
            endDate = "2026-12-31",
            periodMode = ProfitLossPeriodMode.MONTHLY
        ) as FinanceResult.Success).data
        assertEquals(BigDecimal("1800.00"), plAfterRestore.totalExpenses)
    }

    @Test
    fun `04_duplicate expense submission within window is blocked`() = runBlocking<Unit> {
        setupSingleOwner()
        val input = ExpenseCreateUpdateInput(
            expenseTitle = "Diesel for Milk Van",
            category = ExpenseCategory.VEHICLE_DIESEL,
            amount = BigDecimal("2100.00"),
            expenseDate = "2026-12-05",
            paymentMode = PaymentMode.CASH,
            paymentStatus = ExpensePaymentStatus.PAID,
            paidTo = "HP Pump"
        )
        assertTrue(financeRepository.createExpense(input) is FinanceResult.Success)
        val second = financeRepository.createExpense(input)
        assertTrue(second is FinanceResult.Failure)
        assertEquals(FinanceError.DUPLICATE_ENTRY, (second as FinanceResult.Failure).error)
    }

    @Test
    fun `05_custom expense categories enforce uniqueness and deactivate cleanly`() = runBlocking<Unit> {
        setupSingleOwner()
        val cat = (financeRepository.saveCustomCategory("Chilling Ammonia", "Plant coolant") as FinanceResult.Success).data
        assertEquals("Chilling Ammonia", cat.categoryName)

        // Normalized duplicate rejected
        val dup = financeRepository.saveCustomCategory("  chilling   ammonia ", "Duplicate")
        assertEquals(FinanceError.DUPLICATE_CATEGORY, (dup as FinanceResult.Failure).error)

        // Expense using custom category saves cleanly
        val exp = (financeRepository.createExpense(
            ExpenseCreateUpdateInput(
                expenseTitle = "Ammonia Cylinder Refill",
                category = ExpenseCategory.CUSTOM,
                customCategoryName = cat.categoryName,
                amount = BigDecimal("950.00"),
                expenseDate = "2026-12-05",
                paymentMode = PaymentMode.CASH,
                paymentStatus = ExpensePaymentStatus.PAID
            )
        ) as FinanceResult.Success).data
        assertEquals(ExpenseCategory.CUSTOM, exp.category)
        assertEquals("Chilling Ammonia", exp.customCategoryName)

        assertTrue(financeRepository.deactivateCustomCategory(cat.categoryId) is FinanceResult.Success)
        assertTrue(financeRepository.observeCustomCategories().first().isEmpty())
    }

    @Test
    fun `06_pending vs paid expenses and markExpensePaid updates P&L split`() = runBlocking<Unit> {
        setupSingleOwner()
        val paidExp = (financeRepository.createExpense(
            ExpenseCreateUpdateInput(
                expenseTitle = "Milk Cans",
                category = ExpenseCategory.PACKAGING_EXPENSES,
                amount = BigDecimal("1000.00"),
                expenseDate = "2026-12-05",
                paymentMode = PaymentMode.CASH,
                paymentStatus = ExpensePaymentStatus.PAID
            )
        ) as FinanceResult.Success).data
        val pendingExp = (financeRepository.createExpense(
            ExpenseCreateUpdateInput(
                expenseTitle = "Dairy Shed Rent",
                category = ExpenseCategory.RENT,
                amount = BigDecimal("5000.00"),
                expenseDate = "2026-12-05",
                paymentMode = PaymentMode.BANK_TRANSFER,
                paymentStatus = ExpensePaymentStatus.PENDING
            )
        ) as FinanceResult.Success).data

        val plBefore = (financeRepository.getProfitLossStatement(
            startDate = "2026-12-01",
            endDate = "2026-12-31",
            periodMode = ProfitLossPeriodMode.MONTHLY
        ) as FinanceResult.Success).data
        assertEquals(BigDecimal("1000.00"), plBefore.paidExpensesTotal)
        assertEquals(BigDecimal("5000.00"), plBefore.pendingExpensesTotal)
        assertEquals(BigDecimal("6000.00"), plBefore.totalExpenses)

        val marked = (financeRepository.markExpensePaid(pendingExp.expenseId, PaymentMode.CHEQUE) as FinanceResult.Success).data
        assertEquals(ExpensePaymentStatus.PAID, marked.paymentStatus)
        assertEquals(PaymentMode.CHEQUE, marked.paymentMode)

        val plAfter = (financeRepository.getProfitLossStatement(
            startDate = "2026-12-01",
            endDate = "2026-12-31",
            periodMode = ProfitLossPeriodMode.MONTHLY
        ) as FinanceResult.Success).data
        assertEquals(BigDecimal("6000.00"), plAfter.paidExpensesTotal)
        assertEquals(BigDecimal("0.00"), plAfter.pendingExpensesTotal)
        assertEquals(paidExp.dairyId, marked.dairyId)
    }

    @Test
    fun `07_manual income validation duplicate rejection soft delete restore and reversal`() = runBlocking<Unit> {
        setupSingleOwner()

        val invalid = financeRepository.createIncome(
            IncomeCreateUpdateInput(
                incomeTitle = "",
                incomeCategory = IncomeCategory.ADDITIONAL_INCOME,
                amount = BigDecimal("-50.00"),
                incomeDate = "2026-12-05",
                paymentMode = PaymentMode.CASH
            )
        )
        assertEquals(FinanceError.VALIDATION_ERROR, (invalid as FinanceResult.Failure).error)

        val validInput = IncomeCreateUpdateInput(
            incomeTitle = "Ghee Counter Sale",
            incomeCategory = IncomeCategory.OTHER_DAIRY_INCOME,
            amount = BigDecimal("1400.00"),
            incomeDate = "2026-12-05",
            paymentMode = PaymentMode.UPI,
            receivedFrom = "Walk-in Customer",
            referenceNumber = "UPI-88991"
        )
        val created = (financeRepository.createIncome(validInput) as FinanceResult.Success).data
        assertEquals("INC-2026-00001", created.incomeNumber)

        val dup = financeRepository.createIncome(validInput)
        assertEquals(FinanceError.DUPLICATE_ENTRY, (dup as FinanceResult.Failure).error)

        assertTrue(financeRepository.softDeleteIncome(created.incomeId, "Wrong entry") is FinanceResult.Success)
        assertTrue(financeRepository.observeActiveIncomes().first().isEmpty())
        assertTrue(financeRepository.restoreIncome(created.incomeId) is FinanceResult.Success)
        assertEquals(1, financeRepository.observeActiveIncomes().first().size)

        val reversed = (financeRepository.reverseIncome(created.incomeId, "Returned item") as FinanceResult.Success).data
        assertEquals(FinanceTransactionStatus.REVERSED, reversed.transactionStatus)
        val pl = (financeRepository.getProfitLossStatement(
            "2026-12-01", "2026-12-31", ProfitLossPeriodMode.MONTHLY
        ) as FinanceResult.Success).data
        assertEquals(BigDecimal("0.00"), pl.totalRecognizedIncome)
    }

    @Test
    fun `08_zero double counting between feed sales credit recovery milk sales and manual income`() = runBlocking<Unit> {
        setupSingleOwner()
        val customerId = (customerAuthRepository.registerCustomerWithLogin(
            sampleCustomerRequest("Vilas Jadhav", "9711111111")
        ) as DomainResult.Success).data.customer.customerId

        // 1) Milk Sale: 50L * Rs 40 = Rs 2000 (Cash Paid)
        operationsRepository.createMilkSale(
            saleDate = "2026-12-05",
            session = CollectionSession.MORNING,
            milkType = MilkType.COW,
            buyerType = MilkSaleBuyerType.RETAIL,
            buyerName = "Hotel Sahyadri",
            buyerMobile = "9900000001",
            liters = 50.0,
            ratePerLiter = BigDecimal("40.00"),
            paymentMode = PaymentMode.CASH,
            isPaid = true,
            remarks = "Morning supply"
        )

        // 2) Animal Feed Sale Order (CREDIT_DUE): 1 bag * Rs 1000 = Rs 1000
        val feedProd = (animalFeedRepository.saveProduct(
            productName = "Sugras Gold",
            category = FeedCategory.CATTLE_FEED,
            unit = FeedUnit.BAGS,
            purchasePrice = BigDecimal("850.00"),
            sellingPrice = BigDecimal("1000.00"),
            openingStock = 20.0,
            lowStockThreshold = 5.0
        ) as FeedResult.Success).data
        animalFeedRepository.createSaleOrder(
            customerId = customerId,
            saleDate = "2026-12-05",
            items = listOf(FeedSaleLineInput(feedProd.productId, 1.0, BigDecimal("1000.00"))),
            settlementMode = FeedSettlementMode.CREDIT_DUE
        )

        // 3) Customer later pays Rs 600 toward that credit feed order!
        //    CRITICAL: Must NOT inflate totalRecognizedIncome beyond Rs 1000 feed sale!
        animalFeedRepository.recordCustomerFeedPayment(
            customerId = customerId,
            paymentDate = "2026-12-06",
            amount = BigDecimal("600.00"),
            paymentMode = PaymentMode.UPI
        )

        // 4) Manual Dairy Income: Rs 500
        financeRepository.createIncome(
            IncomeCreateUpdateInput(
                incomeTitle = "Paneer Bulk Sale",
                incomeCategory = IncomeCategory.OTHER_DAIRY_INCOME,
                amount = BigDecimal("500.00"),
                incomeDate = "2026-12-06",
                paymentMode = PaymentMode.CASH,
                receivedFrom = "Sweet Mart"
            )
        )

        val pl = (financeRepository.getProfitLossStatement(
            startDate = "2026-12-01",
            endDate = "2026-12-31",
            periodMode = ProfitLossPeriodMode.MONTHLY
        ) as FinanceResult.Success).data

        // Total Recognized Income = 2000 (Milk) + 1000 (Feed Order) + 500 (Manual) = 3500.00 (NEVER 4100!)
        assertEquals(BigDecimal("2000.00"), pl.milkSalesTotal)
        assertEquals(BigDecimal("1000.00"), pl.feedSalesTotal)
        assertEquals(BigDecimal("500.00"), pl.manualOtherIncomeTotal)
        assertEquals(BigDecimal("3500.00"), pl.totalRecognizedIncome)

        // Cash Collected = 2000 (Milk paid) + 600 (Feed credit recovered) + 500 (Manual) = 3100.00
        assertEquals(BigDecimal("3100.00"), pl.totalCashCollected)
        // Customer Outstanding Receivable = 1000 - 600 = 400.00
        assertEquals(BigDecimal("400.00"), pl.totalCustomerOutstanding)
        // Reference collection tracker accurately shows 600.00 separately
        assertEquals(BigDecimal("600.00"), pl.feedPaymentsCollectedReferenceTotal)
    }

    @Test
    fun `09_profit and loss computes Net Profit and Net Loss across Daily Monthly Yearly and Custom periods`() = runBlocking<Unit> {
        setupSingleOwner()

        // Profitable day: 2026-12-10 (+3000 income, -1200 expense => +1800 profit)
        financeRepository.createIncome(
            IncomeCreateUpdateInput(
                incomeTitle = "Bulk Milk Supply",
                incomeCategory = IncomeCategory.MILK_SALES_INCOME,
                amount = BigDecimal("3000.00"),
                incomeDate = "2026-12-10",
                paymentMode = PaymentMode.BANK_TRANSFER
            )
        )
        financeRepository.createExpense(
            ExpenseCreateUpdateInput(
                expenseTitle = "Ice Blocks",
                category = ExpenseCategory.OTHER,
                amount = BigDecimal("1200.00"),
                expenseDate = "2026-12-10",
                paymentMode = PaymentMode.CASH,
                paymentStatus = ExpensePaymentStatus.PAID
            )
        )

        // Loss day: 2026-12-12 (+400 income, -2400 expense => -2000 loss)
        financeRepository.createIncome(
            IncomeCreateUpdateInput(
                incomeTitle = "Curd Sale",
                incomeCategory = IncomeCategory.ADDITIONAL_INCOME,
                amount = BigDecimal("400.00"),
                incomeDate = "2026-12-12",
                paymentMode = PaymentMode.CASH
            )
        )
        financeRepository.createExpense(
            ExpenseCreateUpdateInput(
                expenseTitle = "Vet Doctor Visit",
                category = ExpenseCategory.MEDICAL_VETERINARY,
                amount = BigDecimal("2400.00"),
                expenseDate = "2026-12-12",
                paymentMode = PaymentMode.CASH,
                paymentStatus = ExpensePaymentStatus.PAID
            )
        )

        val dayProfit = (financeRepository.getProfitLossStatement(
            "2026-12-10", "2026-12-10", ProfitLossPeriodMode.DAILY
        ) as FinanceResult.Success).data
        assertTrue(dayProfit.isProfit)
        assertEquals(BigDecimal("1800.00"), dayProfit.netProfitOrLoss)

        val dayLoss = (financeRepository.getProfitLossStatement(
            "2026-12-12", "2026-12-12", ProfitLossPeriodMode.CUSTOM
        ) as FinanceResult.Success).data
        assertFalse(dayLoss.isProfit)
        assertEquals(BigDecimal("-2000.00"), dayLoss.netProfitOrLoss)

        val monthOverall = (financeRepository.getProfitLossStatement(
            "2026-12-01", "2026-12-31", ProfitLossPeriodMode.MONTHLY
        ) as FinanceResult.Success).data
        assertEquals(BigDecimal("3400.00"), monthOverall.totalRecognizedIncome)
        assertEquals(BigDecimal("3600.00"), monthOverall.totalExpenses)
        assertEquals(BigDecimal("-200.00"), monthOverall.netProfitOrLoss)
        assertFalse(monthOverall.isProfit)
    }

    @Test
    fun `10_receipt attachment uri is persisted on both expense and income records`() = runBlocking<Unit> {
        setupSingleOwner()
        val expUri = "content://com.android.providers.media.documents/document/image%3A910"
        val incUri = "content://com.android.providers.media.documents/document/document%3A911"

        val exp = (financeRepository.createExpense(
            ExpenseCreateUpdateInput(
                expenseTitle = "Milk Testing Acid",
                category = ExpenseCategory.EQUIPMENT,
                amount = BigDecimal("420.00"),
                expenseDate = "2026-12-05",
                paymentMode = PaymentMode.CASH,
                paymentStatus = ExpensePaymentStatus.PAID,
                receiptAttachmentUri = expUri
            )
        ) as FinanceResult.Success).data
        assertEquals(expUri, exp.receiptAttachmentUri)

        val inc = (financeRepository.createIncome(
            IncomeCreateUpdateInput(
                incomeTitle = "Govt Subsidy",
                incomeCategory = IncomeCategory.ADDITIONAL_INCOME,
                amount = BigDecimal("2500.00"),
                incomeDate = "2026-12-05",
                paymentMode = PaymentMode.BANK_TRANSFER,
                receiptAttachmentUri = incUri
            )
        ) as FinanceResult.Success).data
        assertEquals(incUri, inc.receiptAttachmentUri)
    }

    @Test
    fun `11_dashboard finance summary reflects today and current month net profit and pending dues`() = runBlocking<Unit> {
        setupSingleOwner()
        val today = DateTimeFormatterUtil.todayIsoDate()

        financeRepository.createIncome(
            IncomeCreateUpdateInput(
                incomeTitle = "Today Milk Sale",
                incomeCategory = IncomeCategory.MILK_SALES_INCOME,
                amount = BigDecimal("1500.00"),
                incomeDate = today,
                paymentMode = PaymentMode.CASH
            )
        )
        financeRepository.createExpense(
            ExpenseCreateUpdateInput(
                expenseTitle = "Today Transport",
                category = ExpenseCategory.MILK_TRANSPORTATION,
                amount = BigDecimal("500.00"),
                expenseDate = today,
                paymentMode = PaymentMode.CASH,
                paymentStatus = ExpensePaymentStatus.PENDING
            )
        )

        val summary = financeRepository.observeDashboardFinanceSummary().first()
        assertEquals(today, summary.todayDate)
        assertEquals(BigDecimal("1500.00"), summary.todayIncome)
        assertEquals(BigDecimal("500.00"), summary.todayExpenses)
        assertEquals(BigDecimal("1000.00"), summary.todayNetProfitLoss)
        assertEquals(BigDecimal("500.00"), summary.pendingExpensesAmount)
        assertEquals(1, summary.pendingExpensesCount)
    }

    @Test
    fun `12_multi tenant owner isolation prevents reading or mutating another dairy records`() = runBlocking<Unit> {
        val (dairy1Id, dairy2Id) = setupTwoOwners()

        // Owner 1 creates an expense and income
        assertTrue(ownerRepository.login("9811111111", "OwnerPass1") is DomainResult.Success)
        val exp1 = (financeRepository.createExpense(
            ExpenseCreateUpdateInput(
                expenseTitle = "Owner1 Expense",
                category = ExpenseCategory.ELECTRICITY,
                amount = BigDecimal("1100.00"),
                expenseDate = "2026-12-05",
                paymentMode = PaymentMode.CASH,
                paymentStatus = ExpensePaymentStatus.PAID
            )
        ) as FinanceResult.Success).data
        ownerRepository.logout()

        // Owner 2 logs in -> cannot see Dairy 1, cannot filter Dairy 1, cannot edit/delete Dairy 1 expense
        assertTrue(ownerRepository.login("9822222222", "OwnerPass1") is DomainResult.Success)
        assertTrue(financeRepository.observeActiveExpenses().first().isEmpty())
        val crossFilter = financeRepository.getExpenses(dairyIdFilter = dairy1Id)
        assertEquals(FinanceError.CROSS_TENANT_DENIED, (crossFilter as FinanceResult.Failure).error)

        val crossMutate = financeRepository.markExpensePaid(exp1.expenseId, PaymentMode.CASH)
        assertEquals(FinanceError.CROSS_TENANT_DENIED, (crossMutate as FinanceResult.Failure).error)

        val crossSoftDelete = financeRepository.softDeleteExpense(exp1.expenseId)
        assertEquals(FinanceError.CROSS_TENANT_DENIED, (crossSoftDelete as FinanceResult.Failure).error)

        assertTrue(dairy1Id != dairy2Id)
    }

    @Test
    fun `13_admin gets read only cross dairy financial overview and is blocked from mutations`() = runBlocking<Unit> {
        val (dairy1Id, dairy2Id) = setupTwoOwners()

        assertTrue(ownerRepository.login("9811111111", "OwnerPass1") is DomainResult.Success)
        financeRepository.createIncome(
            IncomeCreateUpdateInput(
                incomeTitle = "D1 Sale",
                incomeCategory = IncomeCategory.MILK_SALES_INCOME,
                amount = BigDecimal("2000.00"),
                incomeDate = "2026-12-05",
                paymentMode = PaymentMode.CASH
            )
        )
        ownerRepository.logout()

        assertTrue(ownerRepository.login("9822222222", "OwnerPass1") is DomainResult.Success)
        financeRepository.createExpense(
            ExpenseCreateUpdateInput(
                expenseTitle = "D2 Rent",
                category = ExpenseCategory.RENT,
                amount = BigDecimal("800.00"),
                expenseDate = "2026-12-05",
                paymentMode = PaymentMode.BANK_TRANSFER,
                paymentStatus = ExpensePaymentStatus.PAID
            )
        )
        ownerRepository.logout()

        assertTrue(adminRepository.loginAdmin("ADM-001", "AdminSecret1") is DomainResult.Success)
        val allOverview = (financeRepository.getAdminFinancialOverview("2026-12-01", "2026-12-31", null) as FinanceResult.Success).data
        assertEquals(2, allOverview.dairyRows.size)
        assertEquals(BigDecimal("2000.00"), allOverview.combinedIncome)
        assertEquals(BigDecimal("800.00"), allOverview.combinedExpenses)
        assertEquals(BigDecimal("1200.00"), allOverview.combinedNetProfitOrLoss)

        val d2Only = (financeRepository.getAdminFinancialOverview("2026-12-01", "2026-12-31", dairy2Id) as FinanceResult.Success).data
        assertEquals(1, d2Only.dairyRows.size)
        assertEquals(BigDecimal("-800.00"), d2Only.combinedNetProfitOrLoss)

        // Admin writes strictly blocked
        val blockedExpense = financeRepository.createExpense(
            ExpenseCreateUpdateInput(
                expenseTitle = "Admin Try",
                category = ExpenseCategory.OTHER,
                amount = BigDecimal("100.00"),
                expenseDate = "2026-12-05",
                paymentMode = PaymentMode.CASH,
                paymentStatus = ExpensePaymentStatus.PAID
            )
        )
        assertEquals(FinanceError.UNAUTHORIZED_ACCESS, (blockedExpense as FinanceResult.Failure).error)
        assertTrue(dairy1Id != dairy2Id)
    }

    @Test
    fun `14_customer role is strictly blocked from all finance reads and writes`() = runBlocking<Unit> {
        setupSingleOwner()
        customerAuthRepository.registerCustomerWithLogin(sampleCustomerRequest("Mahesh Kale", "9711111111"))
        ownerRepository.logout()
        assertTrue(customerAuthRepository.loginCustomer("9711111111", "CustPass1") is DomainResult.Success)

        val readRes = financeRepository.getExpenses()
        assertEquals(FinanceError.UNAUTHORIZED_ACCESS, (readRes as FinanceResult.Failure).error)

        val plRes = financeRepository.getProfitLossStatement("2026-12-01", "2026-12-31", ProfitLossPeriodMode.MONTHLY)
        assertEquals(FinanceError.UNAUTHORIZED_ACCESS, (plRes as FinanceResult.Failure).error)

        val adminRes = financeRepository.getAdminFinancialOverview("2026-12-01", "2026-12-31", null)
        assertEquals(FinanceError.UNAUTHORIZED_ACCESS, (adminRes as FinanceResult.Failure).error)

        val writeExp = financeRepository.createExpense(
            ExpenseCreateUpdateInput(
                expenseTitle = "Cust Hack",
                category = ExpenseCategory.OTHER,
                amount = BigDecimal("50.00"),
                expenseDate = "2026-12-05",
                paymentMode = PaymentMode.CASH,
                paymentStatus = ExpensePaymentStatus.PAID
            )
        )
        assertEquals(FinanceError.UNAUTHORIZED_ACCESS, (writeExp as FinanceResult.Failure).error)
        assertTrue(financeRepository.observeActiveExpenses().first().isEmpty())
    }

    @Test
    fun `15_room MIGRATION_13_14 upgrades v13 dairy_expenses and creates v14 finance tables cleanly`() = runBlocking<Unit> {
        val dbName = "omkar_v13_to_v14_migration_test.db"
        context.deleteDatabase(dbName)
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(13) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL("CREATE TABLE IF NOT EXISTS `owners` (`ownerId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `ownerName` TEXT NOT NULL)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `dairy_profiles` (`dairyId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `ownerId` INTEGER NOT NULL, `dairyName` TEXT NOT NULL)")
                        db.execSQL("INSERT INTO `owners` (`ownerId`, `ownerName`) VALUES (1, 'Owner One')")
                        db.execSQL("INSERT INTO `dairy_profiles` (`dairyId`, `ownerId`, `dairyName`) VALUES (1, 1, 'Omkar Dairy')")
                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS `dairy_expenses` (
                                `expenseId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                                `expenseDate` TEXT NOT NULL,
                                `category` TEXT NOT NULL,
                                `title` TEXT NOT NULL,
                                `amount` TEXT NOT NULL,
                                `paymentMode` TEXT NOT NULL,
                                `paidTo` TEXT,
                                `remarks` TEXT,
                                `isDeleted` INTEGER NOT NULL DEFAULT 0,
                                `createdAt` INTEGER NOT NULL,
                                `updatedAt` INTEGER NOT NULL
                            )
                            """.trimIndent()
                        )
                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS `milk_sales` (
                                `saleId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                                `saleDate` TEXT NOT NULL,
                                `session` TEXT NOT NULL,
                                `milkType` TEXT NOT NULL,
                                `buyerType` TEXT NOT NULL,
                                `buyerName` TEXT NOT NULL,
                                `buyerMobile` TEXT,
                                `liters` REAL NOT NULL,
                                `ratePerLiter` TEXT NOT NULL,
                                `totalAmount` TEXT NOT NULL,
                                `paymentMode` TEXT NOT NULL,
                                `isPaid` INTEGER NOT NULL,
                                `remarks` TEXT,
                                `createdAt` INTEGER NOT NULL,
                                `updatedAt` INTEGER NOT NULL
                            )
                            """.trimIndent()
                        )
                        db.execSQL(
                            "INSERT INTO `dairy_expenses` (`expenseId`, `expenseDate`, `category`, `title`, `amount`, `paymentMode`, `isDeleted`, `createdAt`, `updatedAt`) VALUES (7, '2026-11-20', 'ELECTRICITY', 'Legacy Power Bill', '900.00', 'CASH', 0, 1700000000000, 1700000000000)"
                        )
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
                })
                .build()
        )
        val rawDb = helper.writableDatabase
        OmkarDairyDatabase.MIGRATION_13_14.migrate(rawDb)

        rawDb.query("SELECT title, expenseNumber, paymentStatus, dairyId, isDeleted FROM dairy_expenses WHERE expenseId = 7").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("Legacy Power Bill", c.getString(0))
            assertTrue(c.getString(1).startsWith("EXP-"))
            assertEquals("PAID", c.getString(2))
            assertEquals(1L, c.getLong(3))
            assertEquals(0, c.getInt(4))
        }
        listOf("dairy_custom_expense_categories", "dairy_incomes", "finance_sequences").forEach { table ->
            rawDb.query("SELECT name FROM sqlite_master WHERE type='table' AND name='$table'").use { c ->
                assertTrue("Missing table $table", c.moveToFirst())
            }
        }
        rawDb.close()
        context.deleteDatabase(dbName)
    }

    @Test
    fun `16_backup v14 export and atomic restore preserves categories expenses incomes and sequences`() = runBlocking<Unit> {
        setupSingleOwner()
        financeRepository.saveCustomCategory("Packaging Foil", "Aluminium seals")
        val exp = (financeRepository.createExpense(
            ExpenseCreateUpdateInput(
                expenseTitle = "Foil Rolls",
                category = ExpenseCategory.CUSTOM,
                customCategoryName = "Packaging Foil",
                amount = BigDecimal("750.00"),
                expenseDate = "2026-12-05",
                paymentMode = PaymentMode.UPI,
                paymentStatus = ExpensePaymentStatus.PAID
            )
        ) as FinanceResult.Success).data
        val inc = (financeRepository.createIncome(
            IncomeCreateUpdateInput(
                incomeTitle = "Direct Ghee",
                incomeCategory = IncomeCategory.OTHER_DAIRY_INCOME,
                amount = BigDecimal("2200.00"),
                incomeDate = "2026-12-05",
                paymentMode = PaymentMode.CASH
            )
        ) as FinanceResult.Success).data

        val exported = BackupSnapshotSerializer.exportSnapshot(database, System.currentTimeMillis())
        assertTrue(exported.schemaVersion >= 14)
        val parsed = (BackupSnapshotSerializer.parseAndValidateSnapshot(exported.jsonString) as BackupResult.Success).data

        val writable = database.openHelper.writableDatabase
        writable.execSQL("DELETE FROM dairy_incomes")
        writable.execSQL("DELETE FROM dairy_expenses")
        writable.execSQL("DELETE FROM dairy_custom_expense_categories")
        writable.execSQL("DELETE FROM finance_sequences")
        assertTrue(financeRepository.observeActiveExpenses().first().isEmpty())

        val restoreRes = BackupSnapshotSerializer.restoreSnapshotAtomically(database, parsed)
        assertTrue("Restore failed: $restoreRes", restoreRes is BackupResult.Success)

        val restoredExpenses = financeRepository.observeActiveExpenses().first()
        assertEquals(1, restoredExpenses.size)
        assertEquals(exp.expenseNumber, restoredExpenses.first().expenseNumber)
        val restoredIncomes = financeRepository.observeActiveIncomes().first()
        assertEquals(1, restoredIncomes.size)
        assertEquals(inc.incomeNumber, restoredIncomes.first().incomeNumber)
        assertEquals(1, financeRepository.observeCustomCategories().first().size)
    }

    @Test
    fun `17_pdf and excel utf8 bom csv export generates non empty files for finance reports`() = runBlocking<Unit> {
        setupSingleOwner()
        financeRepository.createExpense(
            ExpenseCreateUpdateInput(
                expenseTitle = "Transport Diesel",
                category = ExpenseCategory.VEHICLE_DIESEL,
                amount = BigDecimal("1850.00"),
                expenseDate = "2026-12-05",
                paymentMode = PaymentMode.CASH,
                paymentStatus = ExpensePaymentStatus.PAID,
                paidTo = "Bharat Pump"
            )
        )
        financeRepository.createIncome(
            IncomeCreateUpdateInput(
                incomeTitle = "Retail Milk",
                incomeCategory = IncomeCategory.MILK_SALES_INCOME,
                amount = BigDecimal("3100.00"),
                incomeDate = "2026-12-05",
                paymentMode = PaymentMode.UPI,
                receivedFrom = "Daily Booth"
            )
        )

        listOf(
            FinanceReportType.PROFIT_LOSS_REPORT,
            FinanceReportType.CATEGORY_WISE_EXPENSE,
            FinanceReportType.INCOME_REPORT,
            FinanceReportType.PAYMENT_MODE_REPORT
        ).forEach { reportType ->
            val exported = (financeRepository.exportFinanceReportPdfAndCsv(
                filter = FinanceReportFilter(
                    reportType = reportType,
                    preset = FinanceDatePreset.CUSTOM,
                    startDate = "2026-12-01",
                    endDate = "2026-12-31"
                ),
                isMarathi = true
            ) as FinanceResult.Success).data

            val pdfFile = File(exported.filePath)
            assertTrue("Missing PDF for $reportType", pdfFile.exists() && pdfFile.length() > 0L)
            assertNotNull(exported.csvFilePath)
            val csvFile = File(exported.csvFilePath!!)
            assertTrue("Missing CSV for $reportType", csvFile.exists() && csvFile.length() > 0L)
            val csvText = csvFile.readText(Charsets.UTF_8)
            assertTrue("Expected UTF-8 BOM in CSV", csvText.startsWith("\uFEFF"))
        }
    }

    @Test
    fun `18_marathi and english localization resolves phase 14 strings and exports`() = runBlocking<Unit> {
        val mrConf = android.content.res.Configuration(context.resources.configuration).apply {
            setLocale(java.util.Locale("mr"))
        }
        val enConf = android.content.res.Configuration(context.resources.configuration).apply {
            setLocale(java.util.Locale("en"))
        }
        val mrCtx = context.createConfigurationContext(mrConf)
        val enCtx = context.createConfigurationContext(enConf)

        val mrTitle = mrCtx.getString(com.example.R.string.p14_finance_hub_title)
        val enTitle = enCtx.getString(com.example.R.string.p14_finance_hub_title)
        assertTrue(mrTitle.isNotBlank() && enTitle.isNotBlank())
        assertTrue(mrTitle != enTitle)
        assertTrue(enCtx.getString(com.example.R.string.p14_pl_net_profit).contains("Profit", ignoreCase = true))
        assertTrue(mrCtx.getString(com.example.R.string.p14_pl_net_profit).contains("नफा"))

        setupSingleOwner()
        financeRepository.createIncome(
            IncomeCreateUpdateInput(
                incomeTitle = "Bilingual Sale",
                incomeCategory = IncomeCategory.MILK_SALES_INCOME,
                amount = BigDecimal("1200.00"),
                incomeDate = "2026-12-05",
                paymentMode = PaymentMode.CASH
            )
        )
        val enExport = (financeRepository.exportFinanceReportPdfAndCsv(
            FinanceReportFilter(
                reportType = FinanceReportType.PROFIT_LOSS_REPORT,
                preset = FinanceDatePreset.CUSTOM,
                startDate = "2026-12-01",
                endDate = "2026-12-31"
            ),
            isMarathi = false
        ) as FinanceResult.Success).data
        assertTrue(File(enExport.filePath).exists())
        assertTrue(File(enExport.csvFilePath!!).exists())
    }
}

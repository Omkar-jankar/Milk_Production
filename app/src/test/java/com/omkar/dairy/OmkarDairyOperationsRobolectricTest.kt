package com.omkar.dairy

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.R
import com.omkar.dairy.data.local.KeystoreCryptoManager
import com.omkar.dairy.data.local.OmkarDairyDatabase
import com.omkar.dairy.data.local.SessionPreferences
import com.omkar.dairy.data.repository.CustomerLedgerRepositoryImpl
import com.omkar.dairy.data.repository.CustomerRepositoryImpl
import com.omkar.dairy.data.repository.DairyProfileRepositoryImpl
import com.omkar.dairy.data.repository.OperationsRepositoryImpl
import com.omkar.dairy.data.repository.OwnerRepositoryImpl
import com.omkar.dairy.data.repository.ReceiptRepositoryImpl
import com.omkar.dairy.domain.model.CollectionSession
import com.omkar.dairy.domain.model.CustomerResult
import com.omkar.dairy.domain.model.CustomerStatus
import com.omkar.dairy.domain.model.DomainResult
import com.omkar.dairy.domain.model.ExpenseCategory
import com.omkar.dairy.domain.model.FeedSettlementMode
import com.omkar.dairy.domain.model.FeedUnit
import com.omkar.dairy.domain.model.LedgerTransactionStatus
import com.omkar.dairy.domain.model.LedgerTransactionType
import com.omkar.dairy.domain.model.MilkSaleBuyerType
import com.omkar.dairy.domain.model.MilkType
import com.omkar.dairy.domain.model.PaymentMode
import com.omkar.dairy.domain.model.TenDayDeductionKind
import com.omkar.dairy.presentation.auth.AuthViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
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

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OmkarDairyOperationsRobolectricTest {

    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var context: Context
    private lateinit var database: OmkarDairyDatabase
    private lateinit var operationsRepository: OperationsRepositoryImpl
    private lateinit var customerRepository: CustomerRepositoryImpl
    private lateinit var ledgerRepository: CustomerLedgerRepositoryImpl
    private lateinit var receiptRepository: ReceiptRepositoryImpl
    private lateinit var ownerRepository: OwnerRepositoryImpl
    private lateinit var dairyProfileRepository: DairyProfileRepositoryImpl

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, OmkarDairyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        operationsRepository = OperationsRepositoryImpl(database)
        customerRepository = CustomerRepositoryImpl(database)
        ledgerRepository = CustomerLedgerRepositoryImpl(database)
        receiptRepository = ReceiptRepositoryImpl(context, database)
        ownerRepository = OwnerRepositoryImpl(database, SessionPreferences(context, KeystoreCryptoManager()))
        dairyProfileRepository = DairyProfileRepositoryImpl(context, database)
    }

    @After
    fun teardown() {
        database.close()
        Dispatchers.resetMain()
    }

    @Test
    fun `forgot password sets recovery-key-only validation message when recovery key is wrong`() = runBlocking {
        val sessionPrefs = SessionPreferences(context, KeystoreCryptoManager())
        val adminRepo = com.omkar.dairy.data.repository.AdminRepositoryImpl(database, sessionPrefs, context, TestAdminCloudAuthVerifier())
        TestAdminSeeder.seedAndLoginGlobalAdmin(database, sessionPrefs, "Admin", "9000000001", null, "AdminPass1")
        val regRes = adminRepo.registerOwner(
            com.omkar.dairy.domain.model.OwnerRegistrationRequest(
                ownerName = "Omkar Jankar",
                mobileNumber = "8623010275",
                alternateMobile = null,
                email = null,
                fullAddress = "Shirur",
                village = "Shirur",
                taluka = "Shirur",
                district = "Pune",
                state = "Maharashtra",
                dairyName = "Omkar Dairy",
                dairyCode = "OMK-01",
                dairyContactNumber = "8623010275",
                password = "DairyPassword1",
                initialStatus = com.omkar.dairy.domain.model.AccountStatus.ACTIVE,
                planType = com.omkar.dairy.domain.model.SubscriptionPlanType.MONTHLY,
                validFrom = "2026-12-01",
                validTill = "2026-12-31",
                paymentStatus = com.omkar.dairy.domain.model.SubscriptionPaymentStatus.PAID
            )
        )
        assertTrue(regRes is DomainResult.Success)
        adminRepo.logoutAdmin()

        val vm = AuthViewModel(ownerRepository, dairyProfileRepository)
        vm.toggleRecoveryMode(true)
        vm.onForgotMobileChange("8623010275")
        vm.onForgotRecoveryKeyChange("AAAA-BBBB-CCCC-DDDD")
        vm.onForgotNewPasswordChange("NewPassword12")
        vm.onForgotConfirmPasswordChange("NewPassword12")
        vm.submitPasswordReset()

        val state = withTimeout(5_000) {
            vm.forgotState.first {
                !it.isLoading && (it.recoveryKeyError != null || it.mobileError != null || it.formError != null)
            }
        }
        assertNull(state.mobileError)
        assertNull(state.formError)
        assertEquals(R.string.err_recovery_verification_failed, state.recoveryKeyError)
    }

    @Test
    fun `animal feed sale integrates with ledger 10-day slip and deletion reverses linked entries`() = runBlocking {
        val customer = (customerRepository.createCustomer(
            customerName = "Chandrakant Bhosle",
            mobileNumber = "9876543210",
            village = "Samarth",
            fullAddress = null,
            milkType = MilkType.COW,
            accountStartDate = "2026-12-01",
            status = CustomerStatus.ACTIVE,
            remarks = null
        ) as CustomerResult.Success).data

        val createdId = operationsRepository.createAnimalFeedSale(
            customerId = customer.customerId,
            saleDate = "2026-12-05",
            feedItemName = "Hira",
            quantity = 2.0,
            unit = FeedUnit.BAGS,
            ratePerUnit = BigDecimal("1700.00"),
            settlementMode = FeedSettlementMode.DEDUCT_FROM_BILL,
            remarks = "December cycle"
        ).getOrThrow()

        val sales = operationsRepository.observeAnimalFeedSales().first()
        assertEquals(1, sales.size)
        assertEquals(BigDecimal("3400.00"), sales.first().totalAmount)

        val txs = ledgerRepository.observeCustomerTransactionsWithBalance(customer.customerId).first()
            .map { it.transaction }
        assertTrue(txs.any { it.transactionType == LedgerTransactionType.ANIMAL_FEED_DUES && it.debitAmount == BigDecimal("3400.00") })
        assertTrue(txs.any { it.transactionType == LedgerTransactionType.ANIMAL_FEED_ADJUSTMENT && it.debitAmount == BigDecimal("3400.00") })

        val slip = receiptRepository.getTenDayMilkSlipData(customer.customerId, "2026-12-01", "2026-12-10")
        assertNotNull(slip)
        assertEquals(1, slip!!.feedTransactions.size)
        val feedRow = slip.deductionRows.first { it.kind == TenDayDeductionKind.FEED }
        assertEquals(BigDecimal("3400.00"), feedRow.deducted)

        operationsRepository.deleteAnimalFeedSale(createdId).getOrThrow()
        assertTrue(operationsRepository.observeAnimalFeedSales().first().isEmpty())
        val afterDelete = database.customerLedgerDao().observeTransactionsForCustomer(customer.customerId).first()
        assertTrue(afterDelete.all { it.status == LedgerTransactionStatus.REVERSED.name })
    }

    @Test
    fun `milk sales and dairy expenses support create update and soft delete`() = runBlocking {
        val saleId = operationsRepository.createMilkSale(
            saleDate = "2026-12-06",
            session = CollectionSession.MORNING,
            milkType = MilkType.COW,
            buyerType = MilkSaleBuyerType.RETAIL,
            buyerName = "Ganesh Hotel",
            buyerMobile = "9876500000",
            liters = 25.0,
            ratePerLiter = BigDecimal("52.00"),
            paymentMode = PaymentMode.UPI,
            isPaid = false,
            remarks = "Morning supply"
        ).getOrThrow()

        var milkSales = operationsRepository.observeMilkSales().first()
        assertEquals(1, milkSales.size)
        assertEquals(BigDecimal("1300.00"), milkSales.first().totalAmount)
        assertEquals(false, milkSales.first().isPaid)

        operationsRepository.markMilkSalePaid(saleId, PaymentMode.CASH).getOrThrow()
        milkSales = operationsRepository.observeMilkSales().first()
        assertEquals(true, milkSales.first().isPaid)
        assertEquals(PaymentMode.CASH, milkSales.first().paymentMode)

        operationsRepository.deleteMilkSale(saleId).getOrThrow()
        assertTrue(operationsRepository.observeMilkSales().first().isEmpty())

        val expenseId = operationsRepository.createDairyExpense(
            expenseDate = "2026-12-06",
            category = ExpenseCategory.ELECTRICITY,
            title = "MSEB Bill",
            amount = BigDecimal("1850.00"),
            paymentMode = PaymentMode.UPI,
            paidTo = "MSEDCL",
            remarks = "Nov bill"
        ).getOrThrow()

        val expenses = operationsRepository.observeDairyExpenses().first()
        assertEquals(1, expenses.size)
        assertEquals(BigDecimal("1850.00"), expenses.first().amount)

        operationsRepository.deleteDairyExpense(expenseId).getOrThrow()
        assertTrue(operationsRepository.observeDairyExpenses().first().isEmpty())
    }
}

package com.omkar.dairy

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.omkar.dairy.data.entity.AuthSessionEntity
import com.omkar.dairy.data.entity.CustomerLedgerTransactionEntity
import com.omkar.dairy.data.local.KeystoreCryptoManager
import com.omkar.dairy.data.local.OmkarDairyDatabase
import com.omkar.dairy.data.local.SessionPreferences
import com.omkar.dairy.data.rate.RoomRateProvider
import com.omkar.dairy.data.repository.AdminRepositoryImpl
import com.omkar.dairy.data.repository.AdvanceRepositoryImpl
import com.omkar.dairy.data.repository.CustomerAuthRepositoryImpl
import com.omkar.dairy.data.repository.CustomerLedgerRepositoryImpl
import com.omkar.dairy.data.repository.MilkCollectionRepositoryImpl
import com.omkar.dairy.data.repository.OwnerRepositoryImpl
import com.omkar.dairy.data.repository.RateRepositoryImpl
import com.omkar.dairy.data.repository.ReceiptRepositoryImpl
import com.omkar.dairy.data.repository.toDomain
import com.omkar.dairy.data.repository.toLedgerCustomerDomain
import com.omkar.dairy.domain.model.AccountStatus
import com.omkar.dairy.domain.model.AdvanceAdjustmentKind
import com.omkar.dairy.domain.model.AdvanceDeductionMode
import com.omkar.dairy.domain.model.CollectionSession
import com.omkar.dairy.domain.model.CustomerRegistrationRequest
import com.omkar.dairy.domain.model.CustomerStatus
import com.omkar.dairy.domain.model.DomainResult
import com.omkar.dairy.domain.model.LedgerResult
import com.omkar.dairy.domain.model.LedgerTransactionStatus
import com.omkar.dairy.domain.model.LedgerTransactionType
import com.omkar.dairy.domain.model.MilkType
import com.omkar.dairy.domain.model.OwnerRegistrationRequest
import com.omkar.dairy.domain.model.PaymentMode
import com.omkar.dairy.domain.model.RateAdjustmentDirection
import com.omkar.dairy.domain.model.RateAdjustmentType
import com.omkar.dairy.domain.model.RateError
import com.omkar.dairy.domain.model.RateResult
import com.omkar.dairy.domain.model.ReceiptError
import com.omkar.dairy.domain.model.ReceiptResult
import com.omkar.dairy.domain.model.SessionRole
import com.omkar.dairy.domain.model.SubscriptionPaymentStatus
import com.omkar.dairy.domain.model.SubscriptionPlanType
import com.omkar.dairy.domain.usecase.ReportCalculator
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
@Config(sdk = [36])
class SecurityAndFinancialIntegrityFixesTest {

    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var context: Context
    private lateinit var database: OmkarDairyDatabase
    private lateinit var sessionPreferences: SessionPreferences
    private lateinit var adminRepository: AdminRepositoryImpl
    private lateinit var ownerRepository: OwnerRepositoryImpl
    private lateinit var customerAuthRepository: CustomerAuthRepositoryImpl
    private lateinit var rateRepository: RateRepositoryImpl
    private lateinit var collectionRepository: MilkCollectionRepositoryImpl
    private lateinit var ledgerRepository: CustomerLedgerRepositoryImpl
    private lateinit var advanceRepository: AdvanceRepositoryImpl
    private lateinit var receiptRepository: ReceiptRepositoryImpl

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, OmkarDairyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        sessionPreferences = SessionPreferences(context, KeystoreCryptoManager())
        val rateProvider = RoomRateProvider(database)
        val testAdminVerifier = TestAdminCloudAuthVerifier()
        adminRepository = AdminRepositoryImpl(database, sessionPreferences, context, testAdminVerifier)
        ownerRepository = OwnerRepositoryImpl(database, sessionPreferences, testAdminVerifier)
        receiptRepository = ReceiptRepositoryImpl(context, database, sessionPreferences = sessionPreferences)
        customerAuthRepository = CustomerAuthRepositoryImpl(database, sessionPreferences, receiptRepository, context)
        rateRepository = RateRepositoryImpl(database, rateProvider, context, sessionPreferences)
        collectionRepository = MilkCollectionRepositoryImpl(
            database = database,
            rateProvider = rateProvider,
            context = context,
            receiptRepositoryProvider = { receiptRepository },
            sessionPreferences = sessionPreferences
        )
        ledgerRepository = CustomerLedgerRepositoryImpl(database, context, sessionPreferences)
        advanceRepository = AdvanceRepositoryImpl(database, context, sessionPreferences)
    }

    @After
    fun teardown() {
        database.close()
        File(context.filesDir, "receipts").deleteRecursively()
        File(context.filesDir, "reports").deleteRecursively()
        Dispatchers.resetMain()
    }

    private fun ownerReq(name: String, mobile: String, dairy: String) = OwnerRegistrationRequest(
        ownerName = name,
        mobileNumber = mobile,
        alternateMobile = null,
        email = null,
        fullAddress = "Market Yard",
        village = "Baramati",
        taluka = "Baramati",
        district = "Pune",
        state = "Maharashtra",
        dairyName = dairy,
        dairyCode = null,
        dairyContactNumber = mobile,
        password = "OwnerPass1",
        initialStatus = AccountStatus.ACTIVE,
        planType = SubscriptionPlanType.YEARLY,
        validFrom = "2026-01-01",
        validTill = "2026-12-31",
        paymentStatus = SubscriptionPaymentStatus.PAID
    )

    private suspend fun seedAdminAndTwoOwners(): Pair<Long, Long> {
        TestAdminSeeder.seedAndLoginGlobalAdmin(database, sessionPreferences, "Admin", "8623010275", null, "AdminSecret1")
        assertTrue(adminRepository.registerOwner(ownerReq("Owner One", "9822222221", "Dairy One")) is DomainResult.Success)
        assertTrue(adminRepository.registerOwner(ownerReq("Owner Two", "9822222222", "Dairy Two")) is DomainResult.Success)
        adminRepository.logoutAdmin()
        assertTrue(ownerRepository.login("9822222221", "OwnerPass1") is DomainResult.Success)
        val owner1 = database.ownerDao().getOwnerByMobile("9822222221")!!
        val owner2 = database.ownerDao().getOwnerByMobile("9822222222")!!
        return owner1.ownerId to owner2.ownerId
    }

    private suspend fun addCustomerForCurrentOwner(name: String, mobile: String): Long {
        val created = (customerAuthRepository.registerCustomerWithLogin(
            CustomerRegistrationRequest(
                customerName = name,
                mobileNumber = mobile,
                fullAddress = "Baramati Road",
                village = "Baramati",
                milkType = MilkType.COW,
                password = "CustPass1",
                status = CustomerStatus.ACTIVE,
                accountStartDate = "2026-04-01",
                remarks = null
            )
        ) as DomainResult.Success).data
        return created.customer.customerId
    }

    private suspend fun setupCowChart(effectiveFrom: String = "2026-04-01"): Long {
        val chart = (rateRepository.createRateChart(
            chartName = "Cow Chart",
            milkType = MilkType.COW,
            effectiveFrom = effectiveFrom,
            effectiveTo = null,
            remarks = "Initial"
        ) as RateResult.Success).data
        assertTrue(rateRepository.upsertMatrixCell(chart.rateChartId, BigDecimal("4.0"), BigDecimal("8.5"), BigDecimal("40.00")) is RateResult.Success)
        assertTrue(rateRepository.activateRateChart(chart.rateChartId) is RateResult.Success)
        return chart.rateChartId
    }

    @Test
    fun `fix1 rate adjustment enforces auth expired inactive customer owner and admin sessions`() = runBlocking {
        seedAdminAndTwoOwners()
        val chartId = setupCowChart("2026-04-01")
        val validOwnerSession = sessionPreferences.getSessionState()

        // Valid Owner succeeds
        val ownerOk = rateRepository.adjustRateChartRates(
            sourceChartId = chartId,
            direction = RateAdjustmentDirection.INCREASE,
            adjustmentType = RateAdjustmentType.FIXED_AMOUNT,
            adjustmentValue = BigDecimal("2.00"),
            effectiveFrom = "2026-05-01",
            newChartName = "Cow v2",
            remarks = "Owner increase",
            activateImmediately = false
        )
        assertTrue(ownerOk is RateResult.Success)

        // Unauthenticated session denied
        sessionPreferences.clearSession()
        val unauth = rateRepository.adjustRateChartRates(
            chartId, RateAdjustmentDirection.INCREASE, RateAdjustmentType.FIXED_AMOUNT,
            BigDecimal("1.00"), "2026-06-01", null, null, false
        )
        assertEquals(RateResult.Failure(RateError.SESSION_EXPIRED), unauth)

        // Customer role denied
        sessionPreferences.startCustomerSession(customerId = 1L, ownerId = validOwnerSession.ownerId!!, dairyId = validOwnerSession.dairyId ?: 1L, sessionVersion = 1L)
        val custDenied = rateRepository.adjustRateChartRates(
            chartId, RateAdjustmentDirection.INCREASE, RateAdjustmentType.FIXED_AMOUNT,
            BigDecimal("1.00"), "2026-06-01", null, null, false
        )
        assertEquals(RateResult.Failure(RateError.UNAUTHORIZED_ACCESS), custDenied)

        // Expired tracked Owner session denied
        val ownerEntity = database.ownerDao().getOwnerById(validOwnerSession.ownerId)!!
        database.phase15SecurityDao().upsertSession(
            AuthSessionEntity(
                sessionId = "exp-sess-rate",
                actorRole = SessionRole.OWNER.name,
                actorId = ownerEntity.ownerId,
                ownerId = ownerEntity.ownerId,
                dairyId = validOwnerSession.dairyId,
                actorLabel = ownerEntity.ownerName,
                deviceId = validOwnerSession.deviceId ?: sessionPreferences.getOrCreateInstallationDeviceId(),
                deviceName = "Test Device",
                sessionVersion = ownerEntity.sessionVersion,
                createdAtMillis = System.currentTimeMillis() - 10_000L,
                lastActiveAtMillis = System.currentTimeMillis() - 10_000L,
                expiresAtMillis = System.currentTimeMillis() - 1_000L,
                isRevoked = false
            )
        )
        sessionPreferences.startOwnerSession(
            ownerId = ownerEntity.ownerId,
            dairyId = validOwnerSession.dairyId,
            sessionVersion = ownerEntity.sessionVersion,
            sessionId = "exp-sess-rate",
            tenantDairyId = ownerEntity.tenantDairyId,
            ownerFirebaseUid = ownerEntity.firebaseUid
        )
        val expiredDenied = rateRepository.adjustRateChartRates(
            chartId, RateAdjustmentDirection.INCREASE, RateAdjustmentType.FIXED_AMOUNT,
            BigDecimal("1.00"), "2026-06-01", null, null, false
        )
        assertEquals(RateResult.Failure(RateError.SESSION_EXPIRED), expiredDenied)

        // Inactive/suspended Owner denied
        database.ownerDao().updateOwner(ownerEntity.copy(accountStatus = AccountStatus.SUSPENDED.name))
        sessionPreferences.startOwnerSession(
            ownerId = ownerEntity.ownerId,
            dairyId = validOwnerSession.dairyId,
            sessionVersion = ownerEntity.sessionVersion,
            sessionId = validOwnerSession.sessionId ?: "fresh-owner-sess",
            tenantDairyId = ownerEntity.tenantDairyId,
            ownerFirebaseUid = ownerEntity.firebaseUid
        )
        val suspendedDenied = rateRepository.adjustRateChartRates(
            chartId, RateAdjustmentDirection.INCREASE, RateAdjustmentType.FIXED_AMOUNT,
            BigDecimal("1.00"), "2026-06-01", null, null, false
        )
        assertEquals(RateResult.Failure(RateError.UNAUTHORIZED_ACCESS), suspendedDenied)
        database.ownerDao().updateOwner(ownerEntity.copy(accountStatus = AccountStatus.ACTIVE.name))

        // Valid Global Admin succeeds
        val admin = database.adminAccountDao().getAdmin()!!
        sessionPreferences.startAdminSession(adminId = admin.adminId, sessionVersion = admin.sessionVersion)
        val adminOk = rateRepository.adjustRateChartRates(
            chartId, RateAdjustmentDirection.INCREASE, RateAdjustmentType.FIXED_AMOUNT,
            BigDecimal("3.00"), "2026-06-01", "Admin v3", "Global Admin adjustment", false
        )
        assertTrue(adminOk is RateResult.Success)
    }

    @Test
    fun `fix1 ten day bill enforces session role tenant isolation and specific receipt errors`() = runBlocking {
        seedAdminAndTwoOwners()
        setupCowChart("2026-04-01")
        val c1 = addCustomerForCurrentOwner("Ramesh", "9000000001")
        val owner1Session = sessionPreferences.getSessionState()

        collectionRepository.saveCollection(c1, "2026-04-12", CollectionSession.MORNING, MilkType.COW, 20.0, 4.0, 8.5)
        advanceRepository.giveAdvance(c1, "2026-04-01", BigDecimal("500.00"), PaymentMode.CASH, null, null, null)

        // Specific error: NO_DEDUCTION mode with non-zero advance
        val badMode = receiptRepository.generateOrUpdateTenDayBill(
            c1, "2026-04-11", "2026-04-20", AdvanceDeductionMode.NO_DEDUCTION,
            BigDecimal("50.00"), BigDecimal.ZERO, "invalid mode"
        )
        assertEquals(ReceiptResult.Failure(ReceiptError.INVALID_DEDUCTION_MODE), badMode)

        // Specific error: advance exceeds balance
        val overAdv = receiptRepository.generateOrUpdateTenDayBill(
            c1, "2026-04-11", "2026-04-20", AdvanceDeductionMode.FIXED_DEDUCTION,
            BigDecimal("900.00"), BigDecimal.ZERO, "too high"
        )
        assertEquals(ReceiptResult.Failure(ReceiptError.INSUFFICIENT_ADVANCE_BALANCE), overAdv)

        // Specific error: feed exceeds max allowed
        val overFeed = receiptRepository.generateOrUpdateTenDayBill(
            c1, "2026-04-11", "2026-04-20", AdvanceDeductionMode.NO_DEDUCTION,
            BigDecimal.ZERO, BigDecimal("100.00"), "too much feed"
        )
        assertEquals(ReceiptResult.Failure(ReceiptError.INSUFFICIENT_FEED_BALANCE), overFeed)

        // Unauthenticated denied
        sessionPreferences.clearSession()
        val unauth = receiptRepository.generateOrUpdateTenDayBill(
            c1, "2026-04-11", "2026-04-20", AdvanceDeductionMode.NO_DEDUCTION,
            BigDecimal.ZERO, BigDecimal.ZERO, null
        )
        assertEquals(ReceiptResult.Failure(ReceiptError.SESSION_EXPIRED), unauth)

        // Customer denied
        sessionPreferences.startCustomerSession(customerId = c1, ownerId = owner1Session.ownerId!!, dairyId = owner1Session.dairyId ?: 1L, sessionVersion = 1L)
        val custDenied = receiptRepository.generateOrUpdateTenDayBill(
            c1, "2026-04-11", "2026-04-20", AdvanceDeductionMode.NO_DEDUCTION,
            BigDecimal.ZERO, BigDecimal.ZERO, null
        )
        assertEquals(ReceiptResult.Failure(ReceiptError.UNAUTHORIZED_ACCESS), custDenied)

        // Unauthorized tenant (Owner 2 trying to bill Owner 1's customer) denied
        assertTrue(ownerRepository.login("9822222222", "OwnerPass1") is DomainResult.Success)
        val crossTenant = receiptRepository.generateOrUpdateTenDayBill(
            c1, "2026-04-11", "2026-04-20", AdvanceDeductionMode.FIXED_DEDUCTION,
            BigDecimal("100.00"), BigDecimal.ZERO, "cross tenant"
        )
        assertEquals(ReceiptResult.Failure(ReceiptError.UNAUTHORIZED_ACCESS), crossTenant)

        // Expired tracked Owner 1 session denied
        val o1 = database.ownerDao().getOwnerById(owner1Session.ownerId)!!
        database.phase15SecurityDao().upsertSession(
            AuthSessionEntity(
                sessionId = "exp-sess-bill",
                actorRole = SessionRole.OWNER.name,
                actorId = o1.ownerId,
                ownerId = o1.ownerId,
                dairyId = owner1Session.dairyId,
                actorLabel = o1.ownerName,
                deviceId = owner1Session.deviceId ?: sessionPreferences.getOrCreateInstallationDeviceId(),
                deviceName = "Test Device",
                sessionVersion = o1.sessionVersion,
                createdAtMillis = System.currentTimeMillis() - 10_000L,
                lastActiveAtMillis = System.currentTimeMillis() - 10_000L,
                expiresAtMillis = System.currentTimeMillis() - 1_000L,
                isRevoked = false
            )
        )
        sessionPreferences.startOwnerSession(
            ownerId = o1.ownerId,
            dairyId = owner1Session.dairyId,
            sessionVersion = o1.sessionVersion,
            sessionId = "exp-sess-bill",
            tenantDairyId = o1.tenantDairyId,
            ownerFirebaseUid = o1.firebaseUid
        )
        val expiredDenied = receiptRepository.generateOrUpdateTenDayBill(
            c1, "2026-04-11", "2026-04-20", AdvanceDeductionMode.FIXED_DEDUCTION,
            BigDecimal("100.00"), BigDecimal.ZERO, "expired"
        )
        assertEquals(ReceiptResult.Failure(ReceiptError.SESSION_EXPIRED), expiredDenied)

        // Inactive Owner 1 denied
        database.ownerDao().updateOwner(o1.copy(accountStatus = AccountStatus.INACTIVE.name))
        sessionPreferences.startOwnerSession(
            ownerId = o1.ownerId,
            dairyId = owner1Session.dairyId,
            sessionVersion = o1.sessionVersion,
            sessionId = owner1Session.sessionId ?: "fresh-bill-owner",
            tenantDairyId = o1.tenantDairyId,
            ownerFirebaseUid = o1.firebaseUid
        )
        val inactiveDenied = receiptRepository.generateOrUpdateTenDayBill(
            c1, "2026-04-11", "2026-04-20", AdvanceDeductionMode.FIXED_DEDUCTION,
            BigDecimal("100.00"), BigDecimal.ZERO, "inactive"
        )
        assertEquals(ReceiptResult.Failure(ReceiptError.UNAUTHORIZED_ACCESS), inactiveDenied)
        database.ownerDao().updateOwner(o1.copy(accountStatus = AccountStatus.ACTIVE.name))

        // Valid Owner 1 succeeds, then blank edit reason returns EDIT_REASON_REQUIRED
        val v1 = receiptRepository.generateOrUpdateTenDayBill(
            c1, "2026-04-11", "2026-04-20", AdvanceDeductionMode.FIXED_DEDUCTION,
            BigDecimal("100.00"), BigDecimal.ZERO, "initial bill"
        )
        assertTrue(v1 is ReceiptResult.Success)
        val noReasonEdit = receiptRepository.generateOrUpdateTenDayBill(
            c1, "2026-04-11", "2026-04-20", AdvanceDeductionMode.FIXED_DEDUCTION,
            BigDecimal("150.00"), BigDecimal.ZERO, "   "
        )
        assertEquals(ReceiptResult.Failure(ReceiptError.EDIT_REASON_REQUIRED), noReasonEdit)

        // Global Admin succeeds on Owner 1's customer
        val admin = database.adminAccountDao().getAdmin()!!
        sessionPreferences.startAdminSession(adminId = admin.adminId, sessionVersion = admin.sessionVersion)
        val adminV2 = receiptRepository.generateOrUpdateTenDayBill(
            c1, "2026-04-11", "2026-04-20", AdvanceDeductionMode.FIXED_DEDUCTION,
            BigDecimal("150.00"), BigDecimal.ZERO, "admin override"
        )
        assertTrue(adminV2 is ReceiptResult.Success)
    }

    @Test
    fun `fix2 superseded advance adjustments are marked reversed preserved and restored exactly once`() = runBlocking {
        seedAdminAndTwoOwners()
        setupCowChart("2026-04-01")
        val c1 = addCustomerForCurrentOwner("Suresh", "9000000002")
        collectionRepository.saveCollection(c1, "2026-04-12", CollectionSession.MORNING, MilkType.COW, 25.0, 4.0, 8.5)
        val advId = (advanceRepository.giveAdvance(c1, "2026-04-01", BigDecimal("1000.00"), PaymentMode.CASH, null, null, null)
            as LedgerResult.Success).data.advanceId

        // v1 deducts 200 -> remaining 800
        val v1 = (receiptRepository.generateOrUpdateTenDayBill(
            c1, "2026-04-11", "2026-04-20", AdvanceDeductionMode.FIXED_DEDUCTION,
            BigDecimal("200.00"), BigDecimal.ZERO, "v1"
        ) as ReceiptResult.Success).data
        assertEquals(BigDecimal("800.00"), BigDecimal(database.customerAdvanceDao().getById(advId)!!.remainingAmount))

        // v2 supersedes v1 with 350 -> remaining restored to 1000 once, then -350 = 650
        receiptRepository.generateOrUpdateTenDayBill(
            c1, "2026-04-11", "2026-04-20", AdvanceDeductionMode.FIXED_DEDUCTION,
            BigDecimal("350.00"), BigDecimal.ZERO, "adjust to 350"
        )
        assertEquals("SUPERSEDED", database.tenDayBillDao().getBillById(v1.billId)!!.status)
        assertEquals(LedgerTransactionStatus.REVERSED.name, database.customerLedgerDao().getById(v1.linkedAdvanceTxId!!)!!.status)
        assertEquals(BigDecimal("650.00"), BigDecimal(database.customerAdvanceDao().getById(advId)!!.remainingAmount))

        // v3 supersedes v2 with 100 -> remaining = 900 exactly
        val v3 = (receiptRepository.generateOrUpdateTenDayBill(
            c1, "2026-04-11", "2026-04-20", AdvanceDeductionMode.FIXED_DEDUCTION,
            BigDecimal("100.00"), BigDecimal.ZERO, "reduce to 100"
        ) as ReceiptResult.Success).data
        assertEquals(BigDecimal("900.00"), BigDecimal(database.customerAdvanceDao().getById(advId)!!.remainingAmount))

        // Historical adjustment rows preserved (none deleted): 2 REVERSED + 1 active BILL_ADJUSTMENT
        val allAdjRows = database.advanceAdjustmentDao().observeAdjustmentsForCustomer(c1).first()
        assertEquals(3, allAdjRows.size)
        assertEquals(2, allAdjRows.count { it.adjustmentKind == AdvanceAdjustmentKind.REVERSED.name })
        val activeAdjRows = database.advanceAdjustmentDao().getActiveAdjustmentsForCustomer(c1)
        assertEquals(1, activeAdjRows.size)
        assertEquals(v3.linkedAdvanceTxId, activeAdjRows.single().targetTransactionId)

        // Domain mapping marks reversed rows with isReversed = true
        val domainAdjs = advanceRepository.observeAdjustmentsForCustomer(c1).first()
        assertEquals(3, domainAdjs.size)
        assertEquals(2, domainAdjs.count { it.isReversed })
        assertEquals(1, domainAdjs.count { !it.isReversed })

        // Report excludes reversed adjustments
        val custDomain = database.customerDao().getCustomerById(c1)!!.toLedgerCustomerDomain()
        val advDomain = database.customerAdvanceDao().observeAdvancesForCustomer(c1).first()
            .map { it.toDomain(custDomain.customerName, custDomain.customerCode) }
        val txDomain = database.customerLedgerDao().getTransactionsForCustomer(c1).map { it.toDomain() }
        val report = ReportCalculator.computeAdvanceReport(
            startDate = "2026-04-01",
            endDate = "2026-04-30",
            advances = advDomain,
            adjustments = domainAdjs,
            allTransactions = txDomain,
            customersById = mapOf(c1 to custDomain)
        )
        assertEquals(1, report.adjustmentHistory.size)
        assertEquals(BigDecimal("100.00"), report.totalAdvanceAdjusted)

        // Attempting manual reversal on v1's already-reversed tx must not double-restore
        val dupRev = ledgerRepository.reverseTransaction(v1.linkedAdvanceTxId!!, "duplicate attempt")
        assertTrue(dupRev is LedgerResult.Failure)
        assertEquals(BigDecimal("900.00"), BigDecimal(database.customerAdvanceDao().getById(advId)!!.remainingAmount))
    }

    @Test
    fun `fix3 preview excludes future dated and reversed advance transactions while preventing over deduction`() = runBlocking {
        seedAdminAndTwoOwners()
        setupCowChart("2026-04-01")
        val c1 = addCustomerForCurrentOwner("Mahesh", "9000000003")
        collectionRepository.saveCollection(c1, "2026-04-12", CollectionSession.MORNING, MilkType.COW, 25.0, 4.0, 8.5)
        advanceRepository.giveAdvance(c1, "2026-04-01", BigDecimal("1000.00"), PaymentMode.CASH, null, null, null)

        val now = System.currentTimeMillis()
        database.customerLedgerDao().insert(
            CustomerLedgerTransactionEntity(
                customerId = c1, transactionDate = "2026-04-05",
                transactionType = LedgerTransactionType.ADVANCE_ADJUSTMENT.name,
                creditAmount = "0.00", debitAmount = "100.00", description = "before",
                status = LedgerTransactionStatus.POSTED.name, createdAt = now, updatedAt = now
            )
        )
        database.customerLedgerDao().insert(
            CustomerLedgerTransactionEntity(
                customerId = c1, transactionDate = "2026-04-12",
                transactionType = LedgerTransactionType.ADVANCE_ADJUSTMENT.name,
                creditAmount = "0.00", debitAmount = "150.00", description = "in-period adj",
                status = LedgerTransactionStatus.POSTED.name, createdAt = now + 1, updatedAt = now + 1
            )
        )
        database.customerLedgerDao().insert(
            CustomerLedgerTransactionEntity(
                customerId = c1, transactionDate = "2026-04-15",
                transactionType = LedgerTransactionType.ADVANCE_REPAYMENT.name,
                creditAmount = "50.00", debitAmount = "0.00", description = "in-period repay",
                status = LedgerTransactionStatus.POSTED.name, createdAt = now + 2, updatedAt = now + 2
            )
        )
        database.customerLedgerDao().insert(
            CustomerLedgerTransactionEntity(
                customerId = c1, transactionDate = "2026-04-16",
                transactionType = LedgerTransactionType.ADVANCE_ADJUSTMENT.name,
                creditAmount = "0.00", debitAmount = "999.00", description = "reversed",
                status = LedgerTransactionStatus.REVERSED.name, createdAt = now + 3, updatedAt = now + 3
            )
        )
        database.customerLedgerDao().insert(
            CustomerLedgerTransactionEntity(
                customerId = c1, transactionDate = "2026-04-25",
                transactionType = LedgerTransactionType.ADVANCE_ADJUSTMENT.name,
                creditAmount = "0.00", debitAmount = "400.00", description = "future",
                status = LedgerTransactionStatus.POSTED.name, createdAt = now + 4, updatedAt = now + 4
            )
        )

        val preview = receiptRepository.getTenDayBillPreview(c1, "2026-04-11", "2026-04-20")
        assertNotNull(preview)
        assertEquals(BigDecimal("1000.00"), preview!!.openingAdvanceBalance)
        assertEquals(BigDecimal("300.00"), preview.previousAdvanceDeductions)
        assertEquals(BigDecimal("700.00"), preview.remainingAdvanceBeforeBill)

        // Live balance across all dates is 1000 - (300 + 400) = 300.00 -> 500 must fail
        val overLive = receiptRepository.generateOrUpdateTenDayBill(
            c1, "2026-04-11", "2026-04-20", AdvanceDeductionMode.FIXED_DEDUCTION,
            BigDecimal("500.00"), BigDecimal.ZERO, "try over live"
        )
        assertEquals(ReceiptResult.Failure(ReceiptError.INSUFFICIENT_ADVANCE_BALANCE), overLive)

        // Deducting 250 succeeds (<= 300 live balance) and preserves chronological snapshot
        val okBill = receiptRepository.generateOrUpdateTenDayBill(
            c1, "2026-04-11", "2026-04-20", AdvanceDeductionMode.FIXED_DEDUCTION,
            BigDecimal("250.00"), BigDecimal.ZERO, "safe older bill"
        )
        assertTrue(okBill is ReceiptResult.Success)
        val saved = (okBill as ReceiptResult.Success).data
        assertEquals(BigDecimal("300.00"), saved.previousAdvanceDeductions)
        assertEquals(BigDecimal("450.00"), saved.remainingAdvanceBalance)
        assertFalse(saved.status.isBlank())
    }
}

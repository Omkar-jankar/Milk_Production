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
import com.omkar.dairy.domain.model.AppLanguage
import com.omkar.dairy.domain.model.AppSettings
import com.omkar.dairy.domain.model.AuditModule
import com.omkar.dairy.domain.model.AuthError
import com.omkar.dairy.domain.model.AuthSessionDecision
import com.omkar.dairy.domain.model.BackupResult
import com.omkar.dairy.domain.model.CollectionResult
import com.omkar.dairy.domain.model.CollectionSession
import com.omkar.dairy.domain.model.CustomerRegistrationRequest
import com.omkar.dairy.domain.model.CustomerStatus
import com.omkar.dairy.domain.model.DomainResult
import com.omkar.dairy.domain.model.LedgerTransactionStatus
import com.omkar.dairy.domain.model.LedgerTransactionType
import com.omkar.dairy.domain.model.MilkType
import com.omkar.dairy.domain.model.OwnerRegistrationRequest
import com.omkar.dairy.domain.model.RateEntryMode
import com.omkar.dairy.domain.model.RateEntryStatus
import com.omkar.dairy.domain.model.RateResult
import com.omkar.dairy.domain.model.RateStatus
import com.omkar.dairy.domain.model.ReceiptError
import com.omkar.dairy.domain.model.ReceiptResult
import com.omkar.dairy.domain.model.RecycleBinCategory
import com.omkar.dairy.domain.model.RecycleBinError
import com.omkar.dairy.domain.model.RecycleBinResult
import com.omkar.dairy.domain.model.SubscriptionPaymentStatus
import com.omkar.dairy.domain.model.SubscriptionPlanType
import com.omkar.dairy.domain.model.SyncEntityType
import com.omkar.dairy.domain.model.UnifiedLoginOutcome
import com.omkar.dairy.domain.usecase.MilkVariationEvaluator
import com.omkar.dairy.domain.usecase.VariationStatus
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
class Phase16UnifiedAndSlipsRobolectricTest {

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
    private lateinit var recycleBinRepository: RecycleBinRepositoryImpl
    private lateinit var settingsRepository: SettingsRepositoryImpl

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
        val testAdminVerifier = TestAdminCloudAuthVerifier().apply {
            loginCredentialsHandler = { userId, password ->
                if (userId.equals("ADM-001", ignoreCase = true) && password == "AdminSecret1") {
                    com.omkar.dairy.data.admin.AdminCredentialLoginResult.Verified(
                        com.omkar.dairy.data.admin.AdminCloudIdentity(
                            uid = "test_global_admin_uid",
                            email = "admin@example.com",
                            adminName = "Super Admin",
                            mobileNumber = "8623010275",
                            adminCode = "ADM-001"
                        )
                    )
                } else {
                    com.omkar.dairy.data.admin.AdminCredentialLoginResult.InvalidCredentials
                }
            }
        }
        adminRepository = AdminRepositoryImpl(database, sessionPreferences, context, testAdminVerifier)
        ownerRepository = OwnerRepositoryImpl(database, sessionPreferences, testAdminVerifier)
        customerRepository = CustomerRepositoryImpl(database, context, sessionPreferences)
        customerAuthRepository = CustomerAuthRepositoryImpl(database, sessionPreferences, receiptRepository, context)
        rateRepository = RateRepositoryImpl(database, rateProvider, context)
        collectionRepository = MilkCollectionRepositoryImpl(database, rateProvider, context)
        ledgerRepository = CustomerLedgerRepositoryImpl(database, context)
        recycleBinRepository = RecycleBinRepositoryImpl(database, context)
        settingsRepository = SettingsRepositoryImpl(database)
    }

    @After
    fun teardown() {
        database.close()
        File(context.filesDir, "receipts").deleteRecursively()
        Dispatchers.resetMain()
    }

    private fun sampleOwnerRequest(
        name: String = "Arvind Owner",
        mobile: String = "9811111111",
        dairyName: String = "Arvind Dudh Sangh",
        password: String = "OwnerPass1",
        status: AccountStatus = AccountStatus.ACTIVE
    ) = OwnerRegistrationRequest(
        ownerName = name,
        mobileNumber = mobile,
        alternateMobile = null,
        email = null,
        fullAddress = "At Palsavade, Tal Indapur",
        village = "Palsavade",
        taluka = "Indapur",
        district = "Pune",
        state = "Maharashtra",
        dairyName = dairyName,
        dairyCode = null,
        dairyContactNumber = mobile,
        password = password,
        initialStatus = status,
        planType = SubscriptionPlanType.YEARLY,
        validFrom = "2026-01-01",
        validTill = "2026-12-31",
        paymentStatus = SubscriptionPaymentStatus.PAID
    )

    private fun sampleCustomerRequest(
        name: String = "Jindas Jankar",
        mobile: String = "9711111111",
        address: String = "At-Palsavade, palasavade jankar",
        village: String = "Palsavade",
        milkType: MilkType = MilkType.BOTH,
        password: String = "CustPass1",
        status: CustomerStatus = CustomerStatus.ACTIVE
    ) = CustomerRegistrationRequest(
        customerName = name,
        mobileNumber = mobile,
        fullAddress = address,
        village = village,
        milkType = milkType,
        password = password,
        status = status,
        accountStartDate = "2026-12-01",
        remarks = null
    )

    @Test
    fun `unified login authenticates admin owner and customer by user id and mobile with role routing`() = runBlocking {
        TestAdminSeeder.seedAndLoginGlobalAdmin(database, sessionPreferences, "Super Admin", "8623010275", null, "AdminSecret1")
        val ownerCreated = (adminRepository.registerOwner(
            sampleOwnerRequest(name = "Owner Active", mobile = "9811111111")
        ) as DomainResult.Success).data
        val inactiveOwner = (adminRepository.registerOwner(
            sampleOwnerRequest(name = "Owner Inactive", mobile = "9822222222", status = AccountStatus.INACTIVE)
        ) as DomainResult.Success).data
        adminRepository.logoutAdmin()

        // Blank or invalid User ID rejected cleanly
        val blankRes = ownerRepository.loginUnified("   ", "AdminSecret1")
        assertEquals(AuthError.INVALID_INPUT, (blankRes as DomainResult.Failure).error)

        // Admin login via User ID ADM-001
        val adminLogin = ownerRepository.loginUnified("ADM-001", "AdminSecret1")
        assertEquals(UnifiedLoginOutcome.AdminDashboard, (adminLogin as DomainResult.Success).data)
        assertEquals(AuthSessionDecision.AdminAuthenticated, ownerRepository.evaluateStartupRoute())
        adminRepository.logoutAdmin()
        assertEquals(AuthSessionDecision.NeedsLogin(false), ownerRepository.evaluateStartupRoute())

        // Owner login via generated User ID (OWN-00001)
        val ownerCode = ownerCreated.owner.ownerCode
        val ownerLogin = ownerRepository.loginUnified(ownerCode, "OwnerPass1")
        assertEquals(UnifiedLoginOutcome.OwnerDashboard, (ownerLogin as DomainResult.Success).data)
        assertEquals(AuthSessionDecision.Authenticated, ownerRepository.evaluateStartupRoute())

        // Register a customer while logged in as Owner
        val custCreated = (customerAuthRepository.registerCustomerWithLogin(
            sampleCustomerRequest(name = "Jindas Jankar", mobile = "9711111111")
        ) as DomainResult.Success).data
        ownerRepository.logout()

        // Inactive Owner blocked
        val inactiveOwnerLogin = ownerRepository.loginUnified(inactiveOwner.owner.ownerCode, "OwnerPass1")
        assertEquals(AuthError.ACCOUNT_INACTIVE, (inactiveOwnerLogin as DomainResult.Failure).error)

        // Wrong password rejected for customer
        val wrongCustPw = ownerRepository.loginUnified(custCreated.customer.customerCode, "WrongPass1")
        assertEquals(AuthError.INVALID_CREDENTIALS, (wrongCustPw as DomainResult.Failure).error)

        // Customer login via User ID CUST-00001
        val custLogin = ownerRepository.loginUnified(custCreated.customer.customerCode, "CustPass1")
        assertEquals(UnifiedLoginOutcome.CustomerDashboard, (custLogin as DomainResult.Success).data)
        assertEquals(AuthSessionDecision.CustomerAuthenticated, ownerRepository.evaluateStartupRoute())
        customerAuthRepository.logoutCustomer()
        assertEquals(AuthSessionDecision.NeedsLogin(false), ownerRepository.evaluateStartupRoute())

        // Mobile number fallback also works on unified login
        val custMobileLogin = ownerRepository.loginUnified("9711111111", "CustPass1")
        assertEquals(UnifiedLoginOutcome.CustomerDashboard, (custMobileLogin as DomainResult.Success).data)
    }

    @Test
    fun `milk variation evaluator detects high low normal and isolates cow vs buffalo baselines`() = runBlocking {
        TestAdminSeeder.seedAndLoginGlobalAdmin(database, sessionPreferences, "Admin", "8623010275", null, "AdminSecret1")
        adminRepository.registerOwner(sampleOwnerRequest())
        adminRepository.logoutAdmin()
        ownerRepository.loginUnified("OWN-00001", "OwnerPass1")

        val cust = (customerAuthRepository.registerCustomerWithLogin(
            sampleCustomerRequest(milkType = MilkType.BOTH)
        ) as DomainResult.Success).data.customer

        val settings = AppSettings(
            variationAlertsEnabled = true,
            variationLookbackCount = 10,
            variationMinSamples = 3,
            qtyVariationPercent = 25.0,
            fatVariationTolerance = 0.5,
            snfVariationTolerance = 0.5
        )

        // Seed active Cow and Buffalo rate charts so baseline collections save cleanly under strict rate validation
        val cowChart = (rateRepository.createRateChart("Cow Var", MilkType.COW, "2026-12-01", null, null) as RateResult.Success).data
        rateRepository.addRateEntry(cowChart.rateChartId, RateEntryMode.EXACT, "4.0", "8.5", "", "", "", "", "40.00", "2026-12-01", null, RateEntryStatus.ACTIVE)
        rateRepository.activateRateChart(cowChart.rateChartId)
        val bufChart = (rateRepository.createRateChart("Buf Var", MilkType.BUFFALO, "2026-12-01", null, null) as RateResult.Success).data
        rateRepository.addRateEntry(bufChart.rateChartId, RateEntryMode.EXACT, "7.5", "9.2", "", "", "", "", "60.00", "2026-12-01", null, RateEntryStatus.ACTIVE)
        rateRepository.activateRateChart(bufChart.rateChartId)

        // Only 2 COW entries -> alert suppressed (< variationMinSamples)
        collectionRepository.saveCollection(cust.customerId, "2026-12-01", CollectionSession.MORNING, MilkType.COW, 10.0, 4.0, 8.5)
        collectionRepository.saveCollection(cust.customerId, "2026-12-02", CollectionSession.MORNING, MilkType.COW, 10.0, 4.0, 8.5)
        val suppressedHistory = collectionRepository.getRecentValidCollectionsForVariation(cust.customerId, MilkType.COW)
        val suppressedSummary = MilkVariationEvaluator.evaluate(suppressedHistory, MilkType.COW, 20.0, 6.0, 9.5, settings)
        assertFalse(suppressedSummary.isEvaluated)
        assertTrue(suppressedSummary.isSuppressedInsufficientHistory)
        assertEquals(2, suppressedSummary.sampleCount)

        // Add 3rd COW entry and 3 BUFFALO entries (much higher values) to verify zero cross-contamination
        collectionRepository.saveCollection(cust.customerId, "2026-12-03", CollectionSession.MORNING, MilkType.COW, 10.0, 4.0, 8.5)
        collectionRepository.saveCollection(cust.customerId, "2026-12-01", CollectionSession.EVENING, MilkType.BUFFALO, 4.0, 7.5, 9.2)
        collectionRepository.saveCollection(cust.customerId, "2026-12-02", CollectionSession.EVENING, MilkType.BUFFALO, 4.0, 7.5, 9.2)
        collectionRepository.saveCollection(cust.customerId, "2026-12-03", CollectionSession.EVENING, MilkType.BUFFALO, 4.0, 7.5, 9.2)

        val cowRecent = collectionRepository.getRecentValidCollectionsForVariation(cust.customerId, MilkType.COW)
        assertEquals(3, cowRecent.size)
        assertTrue(cowRecent.all { it.milkType == MilkType.COW })

        // High quantity/fat/snf against COW baseline (~10 L, 4.0, 8.5)
        val highSummary = MilkVariationEvaluator.evaluate(cowRecent, MilkType.COW, 15.0, 4.9, 9.3, settings)
        assertTrue(highSummary.isEvaluated)
        assertEquals(VariationStatus.HIGH, highSummary.quantity?.status)
        assertEquals(VariationStatus.HIGH, highSummary.fat?.status)
        assertEquals(VariationStatus.HIGH, highSummary.snf?.status)

        // Low quantity/fat/snf against COW baseline
        val lowSummary = MilkVariationEvaluator.evaluate(cowRecent, MilkType.COW, 6.0, 3.2, 7.8, settings)
        assertEquals(VariationStatus.LOW, lowSummary.quantity?.status)
        assertEquals(VariationStatus.LOW, lowSummary.fat?.status)
        assertEquals(VariationStatus.LOW, lowSummary.snf?.status)

        // Normal within tolerance
        val normalSummary = MilkVariationEvaluator.evaluate(cowRecent, MilkType.COW, 10.5, 4.1, 8.6, settings)
        assertEquals(VariationStatus.NORMAL, normalSummary.quantity?.status)
        assertEquals(VariationStatus.NORMAL, normalSummary.fat?.status)
        assertEquals(VariationStatus.NORMAL, normalSummary.snf?.status)
        assertFalse(normalSummary.hasAnyAlert)

        // Buffalo baseline remains separate (4.0 L, 7.5, 9.2)
        val bufRecent = collectionRepository.getRecentValidCollectionsForVariation(cust.customerId, MilkType.BUFFALO)
        val bufNormal = MilkVariationEvaluator.evaluate(bufRecent, MilkType.BUFFALO, 4.2, 7.6, 9.1, settings)
        assertTrue(bufNormal.isEvaluated)
        assertEquals(VariationStatus.NORMAL, bufNormal.quantity?.status)
    }

    @Test
    fun `delete confirmation soft deletes pending and calculated entries voids ledger and restores cleanly`() = runBlocking {
        TestAdminSeeder.seedAndLoginGlobalAdmin(database, sessionPreferences, "Admin", "8623010275", null, "AdminSecret1")
        adminRepository.registerOwner(sampleOwnerRequest())
        adminRepository.logoutAdmin()
        ownerRepository.loginUnified("OWN-00001", "OwnerPass1")

        val cust = (customerAuthRepository.registerCustomerWithLogin(
            sampleCustomerRequest(milkType = MilkType.BOTH)
        ) as DomainResult.Success).data.customer

        // Configure rate chart for COW only (so BUFFALO stays PENDING)
        val cowChart = (rateRepository.createRateChart("Cow Rate", MilkType.COW, "2026-12-01", null, null) as RateResult.Success).data
        rateRepository.addRateEntry(
            rateChartId = cowChart.rateChartId,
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
        rateRepository.activateRateChart(cowChart.rateChartId)

        val calculated = (collectionRepository.saveCollection(
            cust.customerId, "2026-12-05", CollectionSession.MORNING, MilkType.COW, 10.0, 4.0, 8.5
        ) as CollectionResult.Success).data
        assertEquals(RateStatus.CALCULATED, calculated.rateStatus)

        val blockedPending = collectionRepository.saveCollection(
            cust.customerId, "2026-12-05", CollectionSession.EVENING, MilkType.BUFFALO, 5.0, 6.5, 9.0
        )
        assertEquals(CollectionResult.Failure(com.omkar.dairy.domain.model.CollectionError.RATE_NOT_AVAILABLE), blockedPending)
        val pendingColId = database.milkCollectionDao().insert(
            com.omkar.dairy.data.entity.MilkCollectionEntity(
                customerId = cust.customerId,
                customerCodeSnapshot = cust.customerCode,
                customerNameSnapshot = cust.customerName,
                mobileNumberSnapshot = cust.mobileNumber,
                collectionDate = "2026-12-05",
                session = CollectionSession.EVENING.name,
                milkType = MilkType.BUFFALO.name,
                liters = 5.0,
                fat = 6.5,
                snf = 9.0,
                rateStatus = RateStatus.PENDING.name,
                pendingReason = "NO_ACTIVE_CHART",
                createdAt = System.currentTimeMillis(),
                modifiedAt = System.currentTimeMillis()
            )
        )
        val pending = collectionRepository.getCollectionById(pendingColId)!!
        assertEquals(RateStatus.PENDING, pending.rateStatus)

        // Ledger has Rs 400 payable before deletion
        val beforeLedger = ledgerRepository.observeCustomerFinancialSummary(cust.customerId).first()
        assertEquals(0, BigDecimal("400.00").compareTo(beforeLedger?.totalMilkAmount))

        // Delete both CALCULATED and PENDING entries via unified softDeleteCollection
        assertTrue(collectionRepository.softDeleteCollection(calculated.collectionId, "Wrong entry") is CollectionResult.Success)
        assertTrue(collectionRepository.softDeleteCollection(pending.collectionId, "Test pending delete") is CollectionResult.Success)

        // Verify CALCULATED entry's linked MILK_EARNING ledger transaction was voided cleanly
        val afterDeleteLedger = ledgerRepository.observeCustomerFinancialSummary(cust.customerId).first()
        assertEquals(0, BigDecimal.ZERO.compareTo(afterDeleteLedger?.totalMilkAmount))
        val voidedTx = database.customerLedgerDao().findBySource("MILK_COLLECTION", calculated.collectionId)
        assertEquals(LedgerTransactionStatus.REVERSED.name, voidedTx?.status)

        // Verify both appear in Recycle Bin
        val binItems = recycleBinRepository.observeActiveItems(RecycleBinCategory.MILK_COLLECTION, "").first()
        assertEquals(2, binItems.size)

        // Restore both from Recycle Bin
        val calcBinItem = binItems.first { it.originalRecordId == calculated.collectionId }
        val pendBinItem = binItems.first { it.originalRecordId == pending.collectionId }
        assertTrue(recycleBinRepository.restoreRecord(calcBinItem.recycleId) is RecycleBinResult.Success)
        assertTrue(recycleBinRepository.restoreRecord(pendBinItem.recycleId) is RecycleBinResult.Success)

        // Restoring CALCULATED re-posts exactly one active MILK_EARNING transaction (no duplicates)
        val afterRestoreLedger = ledgerRepository.observeCustomerFinancialSummary(cust.customerId).first()
        assertEquals(0, BigDecimal("400.00").compareTo(afterRestoreLedger?.totalMilkAmount))
        val activeEarningCount = database.customerLedgerDao().observeTransactionsForCustomer(cust.customerId).first()
            .count {
                it.transactionType == LedgerTransactionType.MILK_EARNING.name &&
                    it.status == LedgerTransactionStatus.POSTED.name
            }
        assertEquals(1, activeEarningCount)

        // Duplicate restore is safely rejected
        val dupRestore = recycleBinRepository.restoreRecord(calcBinItem.recycleId)
        assertEquals(RecycleBinError.ALREADY_RESTORED_OR_REMOVED, (dupRestore as RecycleBinResult.Failure).error)
    }

    @Test
    fun `ten day receipt separates cow and buffalo and edited salary slips sync readonly to customer portal`() = runBlocking {
        TestAdminSeeder.seedAndLoginGlobalAdmin(database, sessionPreferences, "Admin", "8623010275", null, "AdminSecret1")
        adminRepository.registerOwner(sampleOwnerRequest(dairyName = "Arvind Dudh Sangh"))
        adminRepository.logoutAdmin()
        ownerRepository.loginUnified("OWN-00001", "OwnerPass1")

        val custBoth = (customerAuthRepository.registerCustomerWithLogin(
            sampleCustomerRequest(name = "Jindas Jankar", mobile = "9711111111", milkType = MilkType.BOTH)
        ) as DomainResult.Success).data.customer
        val custOther = (customerAuthRepository.registerCustomerWithLogin(
            sampleCustomerRequest(name = "Other Customer", mobile = "9722222222", milkType = MilkType.COW)
        ) as DomainResult.Success).data.customer

        val cowChart = (rateRepository.createRateChart("Cow Rate", MilkType.COW, "2026-12-01", null, null) as RateResult.Success).data
        rateRepository.addRateEntry(cowChart.rateChartId, RateEntryMode.EXACT, "3.2", "8.0", "", "", "", "", "30.00", "2026-12-01", null, RateEntryStatus.ACTIVE)
        rateRepository.activateRateChart(cowChart.rateChartId)

        val bufChart = (rateRepository.createRateChart("Buf Rate", MilkType.BUFFALO, "2026-12-01", null, null) as RateResult.Success).data
        rateRepository.addRateEntry(bufChart.rateChartId, RateEntryMode.EXACT, "5.5", "8.2", "", "", "", "", "48.00", "2026-12-01", null, RateEntryStatus.ACTIVE)
        rateRepository.activateRateChart(bufChart.rateChartId)

        // Save both COW and BUFFALO entries in 1-10 Dec 2026 for custBoth
        collectionRepository.saveCollection(custBoth.customerId, "2026-12-01", CollectionSession.MORNING, MilkType.COW, 5.0, 3.2, 8.0)
        collectionRepository.saveCollection(custBoth.customerId, "2026-12-02", CollectionSession.MORNING, MilkType.COW, 6.0, 3.2, 8.0)
        collectionRepository.saveCollection(custBoth.customerId, "2026-12-03", CollectionSession.EVENING, MilkType.BUFFALO, 4.0, 5.5, 8.2)
        collectionRepository.saveCollection(custBoth.customerId, "2026-12-04", CollectionSession.EVENING, MilkType.BUFFALO, 5.0, 5.5, 8.2)

        // Save an entry for custOther to confirm strict tenant/customer isolation
        collectionRepository.saveCollection(custOther.customerId, "2026-12-01", CollectionSession.MORNING, MilkType.COW, 12.0, 3.2, 8.0)

        // 1. 10-day receipt separates Cow & Buffalo tables cleanly
        val tenDaySlip = receiptRepository.getTenDayMilkSlipData(custBoth.customerId, "2026-12-01", "2026-12-10")!!
        assertEquals(2, tenDaySlip.cowDailyRows.size)
        assertEquals(2, tenDaySlip.buffaloDailyRows.size)
        assertEquals(11.0, tenDaySlip.cowTotals!!.combinedLiters, 0.001)
        assertEquals(9.0, tenDaySlip.buffaloTotals!!.combinedLiters, 0.001)

        val tenDayPdf = receiptRepository.generateTenDayMilkSlipReceipt(custBoth.customerId, "2026-12-01", "2026-12-10", AppLanguage.ENGLISH)
        assertTrue(tenDayPdf is ReceiptResult.Success)
        assertTrue(File((tenDayPdf as ReceiptResult.Success).data.fileUri!!).exists())

        // 2. Salary slips are built as TWO completely separate records (COW & BUFFALO)
        val slips = receiptRepository.getOrBuildSalarySlipsForPeriod(custBoth.customerId, "2026-12-01", "2026-12-10")
        assertEquals(2, slips.size)
        assertEquals(setOf(MilkType.COW, MilkType.BUFFALO), slips.map { it.milkType }.toSet())

        // 3. Invalid negative values rejected when editing salary slip
        val invalidEdit = receiptRepository.saveEditedSalarySlip(
            customerId = custBoth.customerId,
            startDate = "2026-12-01",
            endDate = "2026-12-10",
            milkType = MilkType.COW,
            totalLiters = -5.0,
            avgFat = 3.2,
            avgSnf = 8.0,
            ratePerLiter = BigDecimal("30.00"),
            milkAmount = BigDecimal("330.00"),
            deductions = BigDecimal.ZERO,
            advancesAdjusted = BigDecimal.ZERO,
            netPayable = BigDecimal("330.00"),
            remarks = "Invalid"
        )
        assertEquals(ReceiptError.INVALID_SALARY_SLIP_DATA, (invalidEdit as ReceiptResult.Failure).error)

        // 4. Valid Owner edit on COW salary slip persists, writes audit history, enqueues sync, leaves BUFFALO untouched
        val editedCow = (receiptRepository.saveEditedSalarySlip(
            customerId = custBoth.customerId,
            startDate = "2026-12-01",
            endDate = "2026-12-10",
            milkType = MilkType.COW,
            totalLiters = 12.0,
            avgFat = 3.4,
            avgSnf = 8.2,
            ratePerLiter = BigDecimal("32.00"),
            milkAmount = BigDecimal("384.00"),
            deductions = BigDecimal("20.00"),
            advancesAdjusted = BigDecimal("10.00"),
            netPayable = BigDecimal("354.00"),
            remarks = "Quality bonus added"
        ) as ReceiptResult.Success).data
        assertTrue(editedCow.isManuallyEdited)
        assertEquals(MilkType.COW, editedCow.milkType)
        assertEquals(1, editedCow.recordVersion)
        assertEquals("Quality bonus added", editedCow.remarks)

        val editedCowV2 = (receiptRepository.saveEditedSalarySlip(
            customerId = custBoth.customerId,
            startDate = "2026-12-01",
            endDate = "2026-12-10",
            milkType = MilkType.COW,
            totalLiters = 12.0,
            avgFat = 3.4,
            avgSnf = 8.2,
            ratePerLiter = BigDecimal("32.00"),
            milkAmount = BigDecimal("384.00"),
            deductions = BigDecimal("20.00"),
            advancesAdjusted = BigDecimal("10.00"),
            netPayable = BigDecimal("354.00"),
            remarks = "Quality bonus added v2"
        ) as ReceiptResult.Success).data
        assertEquals(2, editedCowV2.recordVersion)

        val auditLogs = database.auditHistoryDao().observeAllAudits(20).first()
        assertTrue(auditLogs.any { it.moduleName == AuditModule.RECEIPT.name && it.customerId == custBoth.customerId })

        val syncItems = database.syncQueueDao().getPendingOrFailedItems()
        assertTrue(
            syncItems.any {
                it.entityType == SyncEntityType.SALARY_SLIP.name &&
                    it.localRecordId == editedCow.salarySlipId.toString()
            }
        )

        val cowSlipPdf = receiptRepository.generateSalarySlipReceipt(custBoth.customerId, "2026-12-01", "2026-12-10", MilkType.COW, AppLanguage.ENGLISH)
        assertTrue(cowSlipPdf is ReceiptResult.Success)

        // Also save an edited slip for custOther to confirm customer portal scoping
        receiptRepository.saveEditedSalarySlip(
            customerId = custOther.customerId,
            startDate = "2026-12-01",
            endDate = "2026-12-10",
            milkType = MilkType.COW,
            totalLiters = 12.0,
            avgFat = 3.2,
            avgSnf = 8.0,
            ratePerLiter = BigDecimal("30.00"),
            milkAmount = BigDecimal("360.00"),
            deductions = BigDecimal.ZERO,
            advancesAdjusted = BigDecimal.ZERO,
            netPayable = BigDecimal("360.00"),
            remarks = "Other customer"
        )

        // 5. Log in as custBoth on Customer Portal -> observeMySalarySlips reflects edited COW slip read-only and NOT custOther's slip
        ownerRepository.logout()
        assertEquals(
            UnifiedLoginOutcome.CustomerDashboard,
            (ownerRepository.loginUnified(custBoth.customerCode, "CustPass1") as DomainResult.Success).data
        )
        val portalSlips = customerAuthRepository.observeMySalarySlips().first()
        assertEquals(1, portalSlips.size)
        assertEquals(custBoth.customerId, portalSlips[0].customerId)
        assertEquals(MilkType.COW, portalSlips[0].milkType)
        assertEquals(0, BigDecimal("354.00").compareTo(portalSlips[0].netPayable))
        assertTrue(portalSlips[0].isManuallyEdited)
    }

    @Test
    fun `migration 15 to 16 upgrades settings and adds salary_slips and backup round trip preserves both`() = runBlocking {
        // Part A: Migration 15 -> 16
        val dbName = "migration_15_16_test.db"
        context.deleteDatabase(dbName)
        val v15Helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(15) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS `app_settings` (
                                `settingId` INTEGER PRIMARY KEY NOT NULL,
                                `languageCode` TEXT NOT NULL,
                                `themeMode` TEXT NOT NULL,
                                `autoLockEnabled` INTEGER NOT NULL,
                                `autoLockTimeoutMinutes` INTEGER NOT NULL,
                                `allowFutureCollectionDate` INTEGER NOT NULL,
                                `minFatLimit` REAL,
                                `maxFatLimit` REAL,
                                `minSnfLimit` REAL,
                                `maxSnfLimit` REAL,
                                `backupFrequency` TEXT NOT NULL DEFAULT 'MANUAL',
                                `lastLocalDatabaseUpdateMillis` INTEGER NOT NULL,
                                `lastCloudBackupSyncMillis` INTEGER,
                                `updatedAt` INTEGER NOT NULL
                            )
                            """.trimIndent()
                        )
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
                                `updatedAt` INTEGER NOT NULL
                            )
                            """.trimIndent()
                        )
                        db.execSQL("INSERT INTO `app_settings` VALUES (1, 'mr', 'LIGHT', 1, 5, 0, NULL, NULL, NULL, NULL, 'MANUAL', 1000, NULL, 1000)")
                        db.execSQL("INSERT INTO `customers` VALUES (1, 'CUST-00001', 'Jindas', '9711111111', '9711111111', 'Palsavade', 'At Palsavade', 'BOTH', '2026-12-01', 'ACTIVE', NULL, 1000, 1000)")
                    }
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
                }).build()
        )
        val rawDb = v15Helper.writableDatabase
        OmkarDairyDatabase.MIGRATION_15_16.migrate(rawDb)

        rawDb.query("SELECT variationAlertsEnabled, variationLookbackCount, variationMinSamples, qtyVariationPercent, fatVariationTolerance, snfVariationTolerance FROM app_settings WHERE settingId = 1").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals(1, c.getInt(0))
            assertEquals(10, c.getInt(1))
            assertEquals(3, c.getInt(2))
            assertEquals(25.0, c.getDouble(3), 0.001)
            assertEquals(0.5, c.getDouble(4), 0.001)
            assertEquals(0.5, c.getDouble(5), 0.001)
        }
        rawDb.query("SELECT name FROM sqlite_master WHERE type='table' AND name='salary_slips'").use { c ->
            assertTrue(c.moveToFirst())
        }
        rawDb.close()
        context.deleteDatabase(dbName)

        // Part B: Backup & Restore round-trip for v16 tables (app_settings + salary_slips)
        TestAdminSeeder.seedAndLoginGlobalAdmin(database, sessionPreferences, "Admin", "8623010275", null, "AdminSecret1")
        adminRepository.registerOwner(sampleOwnerRequest())
        adminRepository.logoutAdmin()
        ownerRepository.loginUnified("OWN-00001", "OwnerPass1")

        settingsRepository.updateCollectionRules(
            allowFutureCollectionDate = false,
            minFatLimit = 2.0,
            maxFatLimit = 10.0,
            minSnfLimit = 7.0,
            maxSnfLimit = 10.0,
            variationAlertsEnabled = true,
            variationLookbackCount = 12,
            variationMinSamples = 4,
            qtyVariationPercent = 30.0,
            fatVariationTolerance = 0.6,
            snfVariationTolerance = 0.4
        )
        val cust = (customerAuthRepository.registerCustomerWithLogin(sampleCustomerRequest()) as DomainResult.Success).data.customer
        val slip = (receiptRepository.saveEditedSalarySlip(
            customerId = cust.customerId,
            startDate = "2026-12-01",
            endDate = "2026-12-10",
            milkType = MilkType.BUFFALO,
            totalLiters = 15.0,
            avgFat = 6.0,
            avgSnf = 8.8,
            ratePerLiter = BigDecimal("50.00"),
            milkAmount = BigDecimal("750.00"),
            deductions = BigDecimal.ZERO,
            advancesAdjusted = BigDecimal.ZERO,
            netPayable = BigDecimal("750.00"),
            remarks = "Backup test slip"
        ) as ReceiptResult.Success).data

        val exported = BackupSnapshotSerializer.exportSnapshot(database, System.currentTimeMillis())
        assertEquals(com.omkar.dairy.data.backup.BackupEncryptionService.CURRENT_DB_SCHEMA_VERSION, exported.schemaVersion)
        val parsed = (BackupSnapshotSerializer.parseAndValidateSnapshot(exported.jsonString) as BackupResult.Success).data
        assertTrue(BackupSnapshotSerializer.restoreSnapshotAtomically(database, parsed) is BackupResult.Success)

        val restoredSettings = settingsRepository.observeSettings().first()
        assertEquals(12, restoredSettings.variationLookbackCount)
        assertEquals(4, restoredSettings.variationMinSamples)
        assertEquals(30.0, restoredSettings.qtyVariationPercent, 0.001)

        val restoredSlip = database.salarySlipDao().getByUniqueKey(
            ownerId = slip.ownerId,
            dairyId = slip.dairyId,
            customerId = cust.customerId,
            startDate = "2026-12-01",
            endDate = "2026-12-10",
            milkType = MilkType.BUFFALO.name
        )
        assertNotNull(restoredSlip)
        assertEquals("Backup test slip", restoredSlip!!.remarks)
        assertTrue(restoredSlip.isManuallyEdited)
    }
}

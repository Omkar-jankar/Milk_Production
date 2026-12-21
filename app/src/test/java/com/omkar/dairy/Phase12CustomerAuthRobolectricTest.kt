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
import com.omkar.dairy.data.local.PasswordHasher
import com.omkar.dairy.data.local.SessionPreferences
import com.omkar.dairy.data.rate.RoomRateProvider
import com.omkar.dairy.data.repository.AdminRepositoryImpl
import com.omkar.dairy.data.repository.AdvanceRepositoryImpl
import com.omkar.dairy.data.repository.CustomerAuthRepositoryImpl
import com.omkar.dairy.data.repository.CustomerLedgerRepositoryImpl
import com.omkar.dairy.data.repository.CustomerRepositoryImpl
import com.omkar.dairy.data.repository.MilkCollectionRepositoryImpl
import com.omkar.dairy.data.repository.OwnerRepositoryImpl
import com.omkar.dairy.data.repository.PaymentRepositoryImpl
import com.omkar.dairy.data.repository.RateRepositoryImpl
import com.omkar.dairy.data.repository.ReceiptRepositoryImpl
import com.omkar.dairy.domain.model.AccountStatus
import com.omkar.dairy.domain.model.AuthError
import com.omkar.dairy.domain.model.AuthSessionDecision
import com.omkar.dairy.domain.model.BackupResult
import com.omkar.dairy.domain.model.CollectionResult
import com.omkar.dairy.domain.model.CollectionSession
import com.omkar.dairy.domain.model.CustomerError
import com.omkar.dairy.domain.model.CustomerFilterQuery
import com.omkar.dairy.domain.model.CustomerRegistrationRequest
import com.omkar.dairy.domain.model.CustomerResult
import com.omkar.dairy.domain.model.CustomerStatus
import com.omkar.dairy.domain.model.DomainResult
import com.omkar.dairy.domain.model.LedgerResult
import com.omkar.dairy.domain.model.MilkType
import com.omkar.dairy.domain.model.OwnerRegistrationRequest
import com.omkar.dairy.domain.model.PaymentMode
import com.omkar.dairy.domain.model.PaymentType
import com.omkar.dairy.domain.model.RateEntryMode
import com.omkar.dairy.domain.model.RateEntryStatus
import com.omkar.dairy.domain.model.RateResult
import com.omkar.dairy.domain.model.SessionRole
import com.omkar.dairy.domain.model.SubscriptionPaymentStatus
import com.omkar.dairy.domain.model.SubscriptionPlanType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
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
class Phase12CustomerAuthRobolectricTest {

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
    private lateinit var paymentRepository: PaymentRepositoryImpl
    private lateinit var advanceRepository: AdvanceRepositoryImpl
    private lateinit var ledgerRepository: CustomerLedgerRepositoryImpl

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, OmkarDairyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        sessionPreferences = SessionPreferences(context, KeystoreCryptoManager())
        val rateProvider = RoomRateProvider(database)
        val receiptRepository = ReceiptRepositoryImpl(context, database)
        val testAdminVerifier = TestAdminCloudAuthVerifier()
        adminRepository = AdminRepositoryImpl(database, sessionPreferences, context, testAdminVerifier)
        ownerRepository = OwnerRepositoryImpl(database, sessionPreferences, testAdminVerifier)
        customerRepository = CustomerRepositoryImpl(database, context, sessionPreferences)
        customerAuthRepository = CustomerAuthRepositoryImpl(database, sessionPreferences, receiptRepository, context)
        rateRepository = RateRepositoryImpl(database, rateProvider, context)
        collectionRepository = MilkCollectionRepositoryImpl(database, rateProvider, context)
        paymentRepository = PaymentRepositoryImpl(database, context)
        advanceRepository = AdvanceRepositoryImpl(database, context)
        ledgerRepository = CustomerLedgerRepositoryImpl(database, context)
    }

    @After
    fun teardown() {
        database.close()
        Dispatchers.resetMain()
    }

    private fun sampleOwnerRequest(
        name: String,
        mobile: String,
        dairyName: String,
        password: String = "OwnerPass1",
        status: AccountStatus = AccountStatus.ACTIVE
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
        initialStatus = status,
        planType = SubscriptionPlanType.YEARLY,
        validFrom = "2026-01-01",
        validTill = "2026-12-31",
        paymentStatus = SubscriptionPaymentStatus.PAID
    )

    private fun sampleCustomerRequest(
        name: String = "Ramesh Patil",
        mobile: String = "9711111111",
        address: String = "Near Gram Panchayat, Baramati",
        village: String = "Baramati",
        milkType: MilkType = MilkType.COW,
        password: String = "CustPass1",
        status: CustomerStatus = CustomerStatus.ACTIVE,
        startDate: String = "2026-12-01"
    ) = CustomerRegistrationRequest(
        customerName = name,
        mobileNumber = mobile,
        fullAddress = address,
        village = village,
        milkType = milkType,
        password = password,
        status = status,
        accountStartDate = startDate,
        remarks = "Morning route"
    )

    @Test
    fun `owner registers customers with tenant binding validation hashed password and audit log`() = runBlocking {
        TestAdminSeeder.seedAndLoginGlobalAdmin(database, sessionPreferences, "Admin", "8623010275", null, "AdminSecret1")
        val owner1 = (adminRepository.registerOwner(
            sampleOwnerRequest("Owner One", "9811111111", "Omkar Dairy One")
        ) as DomainResult.Success).data
        adminRepository.logoutAdmin()

        // Unauthenticated registration rejected (no self-registration)
        assertEquals(
            AuthError.UNAUTHORIZED_ACCESS,
            (customerAuthRepository.registerCustomerWithLogin(sampleCustomerRequest()) as DomainResult.Failure).error
        )

        // Login as Owner 1
        assertTrue(ownerRepository.login("9811111111", "OwnerPass1") is DomainResult.Success)

        // Required field validation checks
        assertEquals(
            AuthError.INVALID_INPUT,
            (customerAuthRepository.registerCustomerWithLogin(sampleCustomerRequest(name = "A")) as DomainResult.Failure).error
        )
        assertEquals(
            AuthError.INVALID_INPUT,
            (customerAuthRepository.registerCustomerWithLogin(sampleCustomerRequest(mobile = "5876543210")) as DomainResult.Failure).error
        )
        assertEquals(
            AuthError.INVALID_ADDRESS,
            (customerAuthRepository.registerCustomerWithLogin(sampleCustomerRequest(address = "   ")) as DomainResult.Failure).error
        )
        assertEquals(
            AuthError.INVALID_INPUT,
            (customerAuthRepository.registerCustomerWithLogin(sampleCustomerRequest(village = "")) as DomainResult.Failure).error
        )
        assertEquals(
            AuthError.INVALID_INPUT,
            (customerAuthRepository.registerCustomerWithLogin(sampleCustomerRequest(password = "weak")) as DomainResult.Failure).error
        )

        // Register two valid customers under Owner 1
        val c1 = (customerAuthRepository.registerCustomerWithLogin(
            sampleCustomerRequest(name = "Ramesh Patil", mobile = "9711111111", milkType = MilkType.COW)
        ) as DomainResult.Success).data
        val c2 = (customerAuthRepository.registerCustomerWithLogin(
            sampleCustomerRequest(name = "Mahesh Shinde", mobile = "9722222222", milkType = MilkType.BUFFALO)
        ) as DomainResult.Success).data

        assertEquals("CUST-00001", c1.customer.customerCode)
        assertEquals("CUST-00002", c2.customer.customerCode)
        assertEquals(owner1.owner.ownerId, c1.authAccount!!.ownerId)
        assertEquals(owner1.dairyProfile!!.dairyId, c1.authAccount!!.dairyId)
        assertEquals("Omkar Dairy One", c1.authAccount!!.dairyName)
        assertTrue(c1.authAccount!!.loginEnabled)
        assertTrue(c1.customer.createdAt > 0L)

        // Password stored hashed, never plaintext
        val storedMapping = database.customerAuthMappingDao().getByCustomerId(c1.customer.customerId)!!
        assertNotEquals("CustPass1", storedMapping.passwordHash)
        assertTrue(PasswordHasher.verifySecret("CustPass1", storedMapping.passwordHash))

        // Audit logs recorded cleanly with no secrets
        val audits = database.customerAuditLogDao().observeForCustomer(c1.customer.customerId, 20).first()
        assertTrue(audits.any { it.action == "CUSTOMER_REGISTERED_WITH_LOGIN" })
        assertFalse(audits.any { it.details.contains("CustPass1") })
    }

    @Test
    fun `global cross role mobile uniqueness blocks collisions across admin owner customers and races`() = runBlocking {
        TestAdminSeeder.seedAndLoginGlobalAdmin(database, sessionPreferences, "Admin", "8623010275", null, "AdminSecret1")
        adminRepository.registerOwner(sampleOwnerRequest("Owner One", "9811111111", "Dairy One"))
        adminRepository.registerOwner(sampleOwnerRequest("Owner Two", "9822222222", "Dairy Two"))
        adminRepository.logoutAdmin()

        // Owner 1 logs in and registers a customer
        ownerRepository.login("9811111111", "OwnerPass1")

        // Customer cannot use Admin mobile (+91 normalized)
        assertEquals(
            AuthError.DUPLICATE_GLOBAL_MOBILE,
            (customerAuthRepository.registerCustomerWithLogin(sampleCustomerRequest(mobile = "+91 86230-10275")) as DomainResult.Failure).error
        )
        // Customer cannot use Owner 1 or Owner 2 mobile
        assertEquals(
            AuthError.DUPLICATE_GLOBAL_MOBILE,
            (customerAuthRepository.registerCustomerWithLogin(sampleCustomerRequest(mobile = "9811111111")) as DomainResult.Failure).error
        )
        assertEquals(
            AuthError.DUPLICATE_GLOBAL_MOBILE,
            (customerAuthRepository.registerCustomerWithLogin(sampleCustomerRequest(mobile = "09822222222")) as DomainResult.Failure).error
        )

        // New mobile succeeds
        assertTrue(
            customerAuthRepository.registerCustomerWithLogin(
                sampleCustomerRequest(name = "Producer One", mobile = "9711111111")
            ) is DomainResult.Success
        )

        // Duplicate customer mobile under same dairy rejected
        assertEquals(
            AuthError.DUPLICATE_GLOBAL_MOBILE,
            (customerAuthRepository.registerCustomerWithLogin(
                sampleCustomerRequest(name = "Duplicate Same", mobile = "+919711111111")
            ) as DomainResult.Failure).error
        )

        // Concurrent duplicate registration race attempts only create 1 account
        val concurrentResults = listOf(
            async(Dispatchers.IO) {
                customerAuthRepository.registerCustomerWithLogin(
                    sampleCustomerRequest(name = "Race A", mobile = "9799999991")
                )
            },
            async(Dispatchers.IO) {
                customerAuthRepository.registerCustomerWithLogin(
                    sampleCustomerRequest(name = "Race B", mobile = "09799999991")
                )
            }
        ).awaitAll()
        assertEquals(1, concurrentResults.count { it is DomainResult.Success })
        assertEquals(1, concurrentResults.count { it is DomainResult.Failure })

        // Switch to Owner 2: cannot register customer with Owner 1 customer's mobile
        ownerRepository.logout()
        ownerRepository.login("9822222222", "OwnerPass1")
        assertEquals(
            AuthError.DUPLICATE_GLOBAL_MOBILE,
            (customerAuthRepository.registerCustomerWithLogin(
                sampleCustomerRequest(name = "Cross Dairy Dup", mobile = "9711111111")
            ) as DomainResult.Failure).error
        )

        // Admin cannot register a new Owner using Customer's registered mobile
        ownerRepository.logout()
        adminRepository.loginAdmin("ADM-001", "AdminSecret1")
        assertEquals(
            AuthError.DUPLICATE_GLOBAL_MOBILE,
            (adminRepository.registerOwner(
                sampleOwnerRequest("Owner Three", "9711111111", "Dairy Three")
            ) as DomainResult.Failure).error
        )
    }

    @Test
    fun `customer login enforces active state lockout session invalidation and owner controls`() = runBlocking {
        TestAdminSeeder.seedAndLoginGlobalAdmin(database, sessionPreferences, "Admin", "8623010275", null, "AdminSecret1")
        val o1 = (adminRepository.registerOwner(sampleOwnerRequest("Owner One", "9811111111", "Dairy One")) as DomainResult.Success).data
        val o2 = (adminRepository.registerOwner(sampleOwnerRequest("Owner Two", "9822222222", "Dairy Two")) as DomainResult.Success).data
        adminRepository.logoutAdmin()

        ownerRepository.login("9811111111", "OwnerPass1")
        val custActive = (customerAuthRepository.registerCustomerWithLogin(
            sampleCustomerRequest(name = "Active Cust", mobile = "9711111111", status = CustomerStatus.ACTIVE)
        ) as DomainResult.Success).data.customer
        customerAuthRepository.registerCustomerWithLogin(
            sampleCustomerRequest(name = "Inactive Cust", mobile = "9722222222", status = CustomerStatus.INACTIVE)
        )
        ownerRepository.logout()

        // Unregistered customer rejected
        assertEquals(
            AuthError.CUSTOMER_NOT_FOUND,
            (customerAuthRepository.loginCustomer("9798989898", "CustPass1") as DomainResult.Failure).error
        )

        // Inactive customer rejected
        assertEquals(
            AuthError.ACCOUNT_INACTIVE,
            (customerAuthRepository.loginCustomer("9722222222", "CustPass1") as DomainResult.Failure).error
        )

        // Active customer logs in cleanly
        val loginRes = customerAuthRepository.loginCustomer("+91 97111-11111", "CustPass1")
        assertTrue(loginRes is DomainResult.Success)
        val session = sessionPreferences.getSessionState()
        assertEquals(SessionRole.CUSTOMER, session.role)
        assertEquals(custActive.customerId, session.customerId)
        assertEquals(o1.owner.ownerId, session.ownerId)
        assertEquals(o1.dairyProfile!!.dairyId, session.dairyId)
        assertEquals(AuthSessionDecision.CustomerAuthenticated, ownerRepository.evaluateStartupRoute())
        assertNotNull(database.customerAuthMappingDao().getByCustomerId(custActive.customerId)?.lastLoginAt)

        // Owner 2 cannot reset Customer 1 password (tenant guard)
        customerAuthRepository.logoutCustomer()
        ownerRepository.login("9822222222", "OwnerPass1")
        assertEquals(
            AuthError.UNAUTHORIZED_ACCESS,
            (customerAuthRepository.resetCustomerPasswordByOwner(custActive.customerId, "NewPass99") as DomainResult.Failure).error
        )
        ownerRepository.logout()

        // Owner 1 resets customer password -> bumps sessionVersion, then customer logs out/stale session invalidated
        customerAuthRepository.loginCustomer("9711111111", "CustPass1")
        val oldSessionDecision = ownerRepository.evaluateStartupRoute()
        assertEquals(AuthSessionDecision.CustomerAuthenticated, oldSessionDecision)

        // Simulate owner reset password from Owner session
        customerAuthRepository.logoutCustomer()
        ownerRepository.login("9811111111", "OwnerPass1")
        assertTrue(customerAuthRepository.resetCustomerPasswordByOwner(custActive.customerId, "OwnerReset9") is DomainResult.Success)
        // Also verify deactivation blocks customer login
        assertTrue(customerRepository.setCustomerStatus(custActive.customerId, CustomerStatus.INACTIVE) is CustomerResult.Success)
        ownerRepository.logout()
        assertEquals(
            AuthError.ACCOUNT_INACTIVE,
            (customerAuthRepository.loginCustomer("9711111111", "OwnerReset9") as DomainResult.Failure).error
        )

        // Reactivate customer, then trigger 5-attempt lockout with wrong password
        ownerRepository.login("9811111111", "OwnerPass1")
        assertTrue(customerRepository.setCustomerStatus(custActive.customerId, CustomerStatus.ACTIVE) is CustomerResult.Success)
        ownerRepository.logout()

        repeat(4) {
            assertEquals(
                AuthError.INVALID_CREDENTIALS,
                (customerAuthRepository.loginCustomer("9711111111", "WrongPass1") as DomainResult.Failure).error
            )
        }
        assertEquals(
            AuthError.ACCOUNT_LOCKED,
            (customerAuthRepository.loginCustomer("9711111111", "WrongPass1") as DomainResult.Failure).error
        )
        // Valid password also rejected during lockout window
        assertEquals(
            AuthError.ACCOUNT_LOCKED,
            (customerAuthRepository.loginCustomer("9711111111", "OwnerReset9") as DomainResult.Failure).error
        )

        // Suspending Owner blocks active customers under that Dairy
        adminRepository.loginAdmin("ADM-001", "AdminSecret1")
        adminRepository.setOwnerAccountStatus(o1.owner.ownerId, AccountStatus.SUSPENDED, "Billing")
        adminRepository.logoutAdmin()

        val cust2Login = customerAuthRepository.loginCustomer("9711111111", "OwnerReset9")
        assertEquals(AuthError.ACCOUNT_INACTIVE, (cust2Login as DomainResult.Failure).error)
        assertNotEquals(o1.owner.ownerId, o2.owner.ownerId)
    }

    @Test
    fun `customer otp forgot password enforces hashing expiry retry limit resend limit and single use`() = runBlocking {
        TestAdminSeeder.seedAndLoginGlobalAdmin(database, sessionPreferences, "Admin", "8623010275", null, "AdminSecret1")
        adminRepository.registerOwner(sampleOwnerRequest("Owner One", "9811111111", "Dairy One"))
        adminRepository.logoutAdmin()

        ownerRepository.login("9811111111", "OwnerPass1")
        customerAuthRepository.registerCustomerWithLogin(
            sampleCustomerRequest(name = "Otp Farmer", mobile = "9733333333", password = "OldCustPass1")
        )
        ownerRepository.logout()

        // Unregistered mobile fails
        assertEquals(
            AuthError.CUSTOMER_NOT_FOUND,
            (customerAuthRepository.requestCustomerOtp("9799999000") as DomainResult.Failure).error
        )

        // Request OTP
        val dispatch1 = (customerAuthRepository.requestCustomerOtp("9733333333") as DomainResult.Success).data
        assertEquals(6, dispatch1.localChannelOtpCode.length)

        // OTP must never be stored in plaintext
        val challengeEntity = database.customerOtpChallengeDao().getLatestActiveChallenge("9733333333")!!
        assertNotEquals(dispatch1.localChannelOtpCode, challengeEntity.otpHash)
        assertTrue(PasswordHasher.verifySecret(dispatch1.localChannelOtpCode, challengeEntity.otpHash))

        // Cannot reset before verifying OTP
        assertEquals(
            AuthError.OTP_NOT_VERIFIED,
            (customerAuthRepository.completeCustomerOtpReset("9733333333", dispatch1.localChannelOtpCode, "NewCustPass9") as DomainResult.Failure).error
        )

        // 5 wrong OTP attempts exhaust retry limit
        val wrongOtp = if (dispatch1.localChannelOtpCode == "000000") "111111" else "000000"
        repeat(4) {
            assertEquals(
                AuthError.OTP_INVALID,
                (customerAuthRepository.verifyCustomerOtp("9733333333", wrongOtp) as DomainResult.Failure).error
            )
        }
        assertEquals(
            AuthError.OTP_RETRY_LIMIT_EXCEEDED,
            (customerAuthRepository.verifyCustomerOtp("9733333333", wrongOtp) as DomainResult.Failure).error
        )

        // Resend limit (3 resends within window, 4th rejected)
        val dispatch2 = (customerAuthRepository.requestCustomerOtp("9733333333") as DomainResult.Success).data
        assertEquals(1, dispatch2.resendCount)
        val dispatch3 = (customerAuthRepository.requestCustomerOtp("9733333333") as DomainResult.Success).data
        assertEquals(2, dispatch3.resendCount)
        val dispatch4 = (customerAuthRepository.requestCustomerOtp("9733333333") as DomainResult.Success).data
        assertEquals(3, dispatch4.resendCount)
        assertEquals(
            AuthError.OTP_RESEND_LIMIT_EXCEEDED,
            (customerAuthRepository.requestCustomerOtp("9733333333") as DomainResult.Failure).error
        )

        // Backdate expiration -> expired OTP rejected
        val currentChallenge = database.customerOtpChallengeDao().getLatestActiveChallenge("9733333333")!!
        database.customerOtpChallengeDao().updateChallenge(
            currentChallenge.copy(expiresAtMillis = System.currentTimeMillis() - 10_000L)
        )
        assertEquals(
            AuthError.OTP_EXPIRED,
            (customerAuthRepository.verifyCustomerOtp("9733333333", dispatch4.localChannelOtpCode) as DomainResult.Failure).error
        )

        // Request fresh OTP (window expired so counter resets) -> verify -> complete password reset
        val freshDispatch = (customerAuthRepository.requestCustomerOtp("9733333333") as DomainResult.Success).data
        assertTrue(customerAuthRepository.verifyCustomerOtp("9733333333", freshDispatch.localChannelOtpCode) is DomainResult.Success)
        assertTrue(
            customerAuthRepository.completeCustomerOtpReset(
                "9733333333",
                freshDispatch.localChannelOtpCode,
                "NewCustPass9"
            ) is DomainResult.Success
        )

        // Single-use: reusing consumed OTP fails
        assertEquals(
            AuthError.OTP_EXPIRED,
            (customerAuthRepository.completeCustomerOtpReset(
                "9733333333",
                freshDispatch.localChannelOtpCode,
                "AnotherPass9"
            ) as DomainResult.Failure).error
        )

        // Old password fails, new password succeeds
        assertEquals(
            AuthError.INVALID_CREDENTIALS,
            (customerAuthRepository.loginCustomer("9733333333", "OldCustPass1") as DomainResult.Failure).error
        )
        assertTrue(customerAuthRepository.loginCustomer("9733333333", "NewCustPass9") is DomainResult.Success)
    }

    @Test
    fun `legacy existing customer enables login without duplication and preserves milk ledger payments advances`() = runBlocking {
        TestAdminSeeder.seedAndLoginGlobalAdmin(database, sessionPreferences, "Admin", "8623010275", null, "AdminSecret1")
        val o1 = (adminRepository.registerOwner(sampleOwnerRequest("Owner One", "9811111111", "Heritage Dairy")) as DomainResult.Success).data
        adminRepository.logoutAdmin()

        ownerRepository.login("9811111111", "OwnerPass1")

        // Create pre-existing style legacy customer (without portal password initially)
        val legacyCustomer = (customerRepository.createCustomer(
            customerName = "Legacy Farmer",
            mobileNumber = "9744444444",
            village = "Indapur",
            fullAddress = "Ward 2, Indapur",
            milkType = MilkType.COW,
            accountStartDate = "2026-11-01",
            status = CustomerStatus.ACTIVE,
            remarks = "Legacy member"
        ) as CustomerResult.Success).data

        // Record Rate Chart + Cow Collection + Payment + Advance BEFORE enabling login
        val cowChart = (rateRepository.createRateChart(
            chartName = "Cow Nov",
            milkType = MilkType.COW,
            effectiveFrom = "2026-11-01",
            effectiveTo = null,
            remarks = null
        ) as RateResult.Success).data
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
            effectiveFrom = "2026-11-01",
            remarks = null,
            status = RateEntryStatus.ACTIVE
        )
        rateRepository.activateRateChart(cowChart.rateChartId)

        val collectionRes = collectionRepository.saveCollection(
            customerId = legacyCustomer.customerId,
            collectionDate = "2026-11-05",
            session = CollectionSession.MORNING,
            milkType = MilkType.COW,
            liters = 10.0,
            fat = 4.0,
            snf = 8.5
        )
        assertTrue(collectionRes is CollectionResult.Success)

        val paymentRes = paymentRepository.recordPayment(
            customerId = legacyCustomer.customerId,
            paymentDate = "2026-11-06",
            amount = BigDecimal("150.00"),
            paymentType = PaymentType.REGULAR_PAYMENT,
            paymentMode = PaymentMode.CASH,
            referenceNumber = null,
            remarks = "Cash paid",
            confirmOverpayment = false
        )
        assertTrue(paymentRes is LedgerResult.Success)

        val advRes = advanceRepository.giveAdvance(
            customerId = legacyCustomer.customerId,
            advanceDate = "2026-11-07",
            amount = BigDecimal("500.00"),
            paymentMode = PaymentMode.CASH,
            purpose = "Cattle feed",
            referenceNumber = null,
            remarks = null
        )
        assertTrue(advRes is LedgerResult.Success)

        // Customer cannot log in before Owner enables portal login
        ownerRepository.logout()
        assertEquals(
            AuthError.CUSTOMER_LOGIN_DISABLED,
            (customerAuthRepository.loginCustomer("9744444444", "LegacyPass1") as DomainResult.Failure).error
        )

        // Owner enables login for existing customer WITHOUT duplicating customer record
        ownerRepository.login("9811111111", "OwnerPass1")
        val enabledRes = customerAuthRepository.enableLoginForExistingCustomer(
            customerId = legacyCustomer.customerId,
            password = "LegacyPass1"
        )
        assertTrue(enabledRes is DomainResult.Success)
        assertEquals(1, database.customerDao().countCustomersForOwner(o1.owner.ownerId))
        assertEquals(legacyCustomer.customerId, (enabledRes as DomainResult.Success).data.customerId)
        ownerRepository.logout()

        // Customer signs in and reads 100% preserved historical data
        assertTrue(customerAuthRepository.loginCustomer("9744444444", "LegacyPass1") is DomainResult.Success)
        val portalProfile = customerAuthRepository.observeMyPortalProfile().first()!!
        assertEquals(legacyCustomer.customerCode, portalProfile.customer.customerCode)
        assertEquals("Heritage Dairy", portalProfile.dairyProfile?.dairyName)

        val myCollections = customerAuthRepository.observeMyMilkCollections().first()
        assertEquals(1, myCollections.size)
        assertEquals(BigDecimal("400.00"), myCollections.first().totalAmount)

        val myPayments = customerAuthRepository.observeMyPayments().first()
        assertEquals(1, myPayments.size)
        assertEquals(BigDecimal("150.00"), myPayments.first().debitAmount)

        val mySummary = customerAuthRepository.observeMyFinancialSummary().first()!!
        assertEquals(BigDecimal("250.00"), mySummary.outstandingPayableBalance)
        assertEquals(BigDecimal("500.00"), mySummary.remainingAdvanceBalance)

        val myAdvances = customerAuthRepository.observeMyAdvances().first()
        assertEquals(1, myAdvances.size)

        val stmt = customerAuthRepository.getMyMonthlyStatement(11, 2026) as DomainResult.Success
        assertEquals(10.0, stmt.data.totalMilkLiters, 0.001)
        val slip = customerAuthRepository.getMyTenDaySlip("2026-11-01", "2026-11-10") as DomainResult.Success
        assertEquals(1, slip.data.dailyRows.size)
    }

    @Test
    fun `customer type filtering and three role RBAC strictly isolate multi dairy and customer data`() = runBlocking {
        TestAdminSeeder.seedAndLoginGlobalAdmin(database, sessionPreferences, "Admin", "8623010275", null, "AdminSecret1")
        val o1 = (adminRepository.registerOwner(sampleOwnerRequest("Owner One", "9811111111", "Dairy One")) as DomainResult.Success).data
        val o2 = (adminRepository.registerOwner(sampleOwnerRequest("Owner Two", "9822222222", "Dairy Two")) as DomainResult.Success).data
        adminRepository.logoutAdmin()

        // Owner 1 registers COW, BUFFALO, and BOTH customers + sample collections
        ownerRepository.login("9811111111", "OwnerPass1")
        val cowCust = (customerAuthRepository.registerCustomerWithLogin(
            sampleCustomerRequest(name = "Cow Only", mobile = "9751111111", milkType = MilkType.COW)
        ) as DomainResult.Success).data.customer
        val bufCust = (customerAuthRepository.registerCustomerWithLogin(
            sampleCustomerRequest(name = "Buffalo Only", mobile = "9752222222", milkType = MilkType.BUFFALO)
        ) as DomainResult.Success).data.customer
        val bothCust = (customerAuthRepository.registerCustomerWithLogin(
            sampleCustomerRequest(name = "Both Types", mobile = "9753333333", milkType = MilkType.BOTH)
        ) as DomainResult.Success).data.customer

        collectionRepository.saveCollection(cowCust.customerId, "2026-12-02", CollectionSession.MORNING, MilkType.COW, 8.0, 4.0, 8.5)
        collectionRepository.saveCollection(bufCust.customerId, "2026-12-02", CollectionSession.EVENING, MilkType.BUFFALO, 6.0, 6.5, 9.0)
        collectionRepository.saveCollection(bothCust.customerId, "2026-12-02", CollectionSession.MORNING, MilkType.COW, 5.0, 4.0, 8.5)
        collectionRepository.saveCollection(bothCust.customerId, "2026-12-02", CollectionSession.EVENING, MilkType.BUFFALO, 4.0, 6.5, 9.0)
        ownerRepository.logout()

        // Owner 2 registers a separate customer in Dairy Two
        ownerRepository.login("9822222222", "OwnerPass1")
        val otherDairyCust = (customerAuthRepository.registerCustomerWithLogin(
            sampleCustomerRequest(name = "Dairy2 Farmer", mobile = "9754444444", milkType = MilkType.COW)
        ) as DomainResult.Success).data.customer
        collectionRepository.saveCollection(otherDairyCust.customerId, "2026-12-02", CollectionSession.MORNING, MilkType.COW, 12.0, 4.1, 8.5)

        // Owner 2 sees only their 1 customer and CANNOT touch Owner 1's customers
        val o2List = customerRepository.observeCustomers(CustomerFilterQuery()).first()
        assertEquals(listOf(otherDairyCust.customerId), o2List.map { it.customerId })
        assertEquals(
            CustomerError.UNAUTHORIZED_ACCESS,
            (customerRepository.setCustomerStatus(cowCust.customerId, CustomerStatus.INACTIVE) as CustomerResult.Failure).error
        )
        ownerRepository.logout()

        // Log in as Cow Customer -> sees ONLY own Cow collections, zero other customer/dairy data, mutations blocked
        assertTrue(customerAuthRepository.loginCustomer("9751111111", "CustPass1") is DomainResult.Success)
        val cowView = customerAuthRepository.observeMyMilkCollections().first()
        assertEquals(1, cowView.size)
        assertTrue(cowView.all { it.customerId == cowCust.customerId && it.milkType == MilkType.COW })
        assertFalse(cowView.any { it.customerId == bufCust.customerId || it.customerId == otherDairyCust.customerId })

        // Customer cannot mutate customer records or access Admin directory
        assertEquals(
            CustomerError.UNAUTHORIZED_ACCESS,
            (customerRepository.createCustomer("Rogue", "9760000001", "V", "Addr", MilkType.COW, "2026-12-01", CustomerStatus.ACTIVE, null) as CustomerResult.Failure).error
        )
        assertEquals(
            AuthError.UNAUTHORIZED_ACCESS,
            (customerAuthRepository.registerCustomerWithLogin(sampleCustomerRequest(mobile = "9760000002")) as DomainResult.Failure).error
        )
        assertTrue(adminRepository.observeAllOwners().first().isEmpty())
        assertTrue(adminRepository.observeCustomersForOwner(o1.owner.ownerId).first().isEmpty())
        customerAuthRepository.logoutCustomer()

        // Log in as Buffalo Customer -> sees ONLY Buffalo
        assertTrue(customerAuthRepository.loginCustomer("9752222222", "CustPass1") is DomainResult.Success)
        val bufView = customerAuthRepository.observeMyMilkCollections().first()
        assertEquals(1, bufView.size)
        assertTrue(bufView.all { it.customerId == bufCust.customerId && it.milkType == MilkType.BUFFALO })
        customerAuthRepository.logoutCustomer()

        // Log in as Both Customer -> sees BOTH Cow and Buffalo
        assertTrue(customerAuthRepository.loginCustomer("9753333333", "CustPass1") is DomainResult.Success)
        val bothView = customerAuthRepository.observeMyMilkCollections().first()
        assertEquals(2, bothView.size)
        assertTrue(bothView.any { it.milkType == MilkType.COW })
        assertTrue(bothView.any { it.milkType == MilkType.BUFFALO })
        customerAuthRepository.logoutCustomer()

        // Log in as Global Admin -> inspects Customers across ALL dairies
        assertTrue(adminRepository.loginAdmin("ADM-001", "AdminSecret1") is DomainResult.Success)
        assertEquals(3, adminRepository.observeCustomersForOwner(o1.owner.ownerId).first().size)
        assertEquals(1, adminRepository.observeCustomersForOwner(o2.owner.ownerId).first().size)
    }

    @Test
    fun `migration 11 to 12 preserves v11 data and backfills global mobile registry safely`() {
        val dbName = "migration_v11_v12_test.db"
        context.deleteDatabase(dbName)

        val v11Helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(11) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS `admin_accounts` (
                                `adminId` INTEGER NOT NULL,
                                `singletonGuard` INTEGER NOT NULL DEFAULT 1,
                                `adminCode` TEXT NOT NULL,
                                `adminName` TEXT NOT NULL,
                                `mobileNumber` TEXT NOT NULL,
                                `email` TEXT,
                                `passwordHash` TEXT NOT NULL,
                                `failedAttempts` INTEGER NOT NULL DEFAULT 0,
                                `lockedUntilMillis` INTEGER,
                                `lastLoginAt` INTEGER,
                                `createdAt` INTEGER NOT NULL,
                                `updatedAt` INTEGER NOT NULL,
                                PRIMARY KEY(`adminId`)
                            )
                            """.trimIndent()
                        )
                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS `owners` (
                                `ownerId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                                `ownerName` TEXT NOT NULL,
                                `mobileNumber` TEXT NOT NULL,
                                `email` TEXT,
                                `passwordHash` TEXT NOT NULL,
                                `recoveryKeyHash` TEXT NOT NULL,
                                `createdAt` INTEGER NOT NULL,
                                `updatedAt` INTEGER NOT NULL,
                                `ownerCode` TEXT NOT NULL DEFAULT '',
                                `tenantDairyId` TEXT NOT NULL DEFAULT '',
                                `alternateMobile` TEXT DEFAULT NULL,
                                `fullAddress` TEXT DEFAULT NULL,
                                `village` TEXT NOT NULL DEFAULT '',
                                `taluka` TEXT NOT NULL DEFAULT '',
                                `district` TEXT NOT NULL DEFAULT '',
                                `state` TEXT NOT NULL DEFAULT 'Maharashtra',
                                `registrationDate` TEXT NOT NULL DEFAULT '',
                                `accountStatus` TEXT NOT NULL DEFAULT 'ACTIVE',
                                `createdByAdminId` INTEGER DEFAULT NULL,
                                `failedLoginAttempts` INTEGER NOT NULL DEFAULT 0,
                                `lockedUntilMillis` INTEGER DEFAULT NULL,
                                `lastLoginAt` INTEGER DEFAULT NULL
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
                            """
                            CREATE TABLE IF NOT EXISTS `dairy_profiles` (
                                `dairyId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                                `ownerId` INTEGER NOT NULL,
                                `dairyName` TEXT NOT NULL
                            )
                            """.trimIndent()
                        )
                        db.execSQL(
                            "INSERT INTO `admin_accounts` VALUES (1, 1, 'ADM-001', 'Omkar Admin', '8623010275', NULL, 'ahash', 0, NULL, NULL, 1700000000000, 1700000000000)"
                        )
                        db.execSQL(
                            "INSERT INTO `owners` (`ownerId`, `ownerName`, `mobileNumber`, `passwordHash`, `recoveryKeyHash`, `createdAt`, `updatedAt`, `ownerCode`, `tenantDairyId`) VALUES (1, 'Owner One', '9811111111', 'ohash', 'rk', 1700000000000, 1700000000000, 'OWN-00001', 'DRY-00001')"
                        )
                        db.execSQL("INSERT INTO `dairy_profiles` VALUES (1, 1, 'Omkar Milk Dairy')")
                        db.execSQL(
                            "INSERT INTO `customers` (`customerId`, `customerCode`, `customerName`, `mobileNumber`, `normalizedMobileNumber`, `village`, `milkType`, `accountStartDate`, `status`, `createdAt`, `updatedAt`, `ownerId`, `dairyId`) VALUES (10, 'CUST-00010', 'Existing Farmer', '9700000010', '9700000010', 'Shirur', 'COW', '2026-01-01', 'ACTIVE', 1700000000000, 1700000000000, 1, 1)"
                        )
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
                })
                .build()
        )

        val db = v11Helper.writableDatabase
        OmkarDairyDatabase.MIGRATION_11_12.migrate(db)

        // Verify v11 rows preserved
        db.query("SELECT customerName, ownerId, dairyId FROM customers WHERE customerId = 10").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("Existing Farmer", c.getString(0))
            assertEquals(1L, c.getLong(1))
            assertEquals(1L, c.getLong(2))
        }

        // Verify global_mobile_registry backfilled across all 3 roles
        db.query("SELECT ownerRole, actorId FROM global_mobile_registry WHERE normalizedMobile = '8623010275'").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("ADMIN", c.getString(0))
        }
        db.query("SELECT ownerRole, actorId FROM global_mobile_registry WHERE normalizedMobile = '9811111111'").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("OWNER", c.getString(0))
        }
        db.query("SELECT ownerRole, actorId FROM global_mobile_registry WHERE normalizedMobile = '9700000010'").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("CUSTOMER", c.getString(0))
            assertEquals(10L, c.getLong(1))
        }

        db.close()
        context.deleteDatabase(dbName)
    }

    @Test
    fun `v12 backup and restore preserves customer auth mappings global registry and audit logs`() = runBlocking {
        TestAdminSeeder.seedAndLoginGlobalAdmin(database, sessionPreferences, "Admin", "8623010275", null, "AdminSecret1")
        adminRepository.registerOwner(sampleOwnerRequest("Owner One", "9811111111", "Dairy One"))
        adminRepository.logoutAdmin()

        ownerRepository.login("9811111111", "OwnerPass1")
        val created = (customerAuthRepository.registerCustomerWithLogin(
            sampleCustomerRequest(name = "Backup Cust", mobile = "9788888888", milkType = MilkType.BOTH)
        ) as DomainResult.Success).data
        ownerRepository.logout()

        // Generate an OTP challenge too so restore verifies FK cleanup on customer_otp_challenges
        customerAuthRepository.requestCustomerOtp("9788888888")

        val exported = BackupSnapshotSerializer.exportSnapshot(database, System.currentTimeMillis())
        assertTrue(exported.schemaVersion >= 12)
        val parsed = (BackupSnapshotSerializer.parseAndValidateSnapshot(exported.jsonString) as BackupResult.Success).data
        val restored = BackupSnapshotSerializer.restoreSnapshotAtomically(database, parsed)
        assertTrue(restored is BackupResult.Success)

        val restoredMapping = database.customerAuthMappingDao().getByCustomerId(created.customer.customerId)
        assertNotNull(restoredMapping)
        assertEquals("9788888888", restoredMapping!!.normalizedMobileNumber)
        assertNotNull(database.globalMobileRegistryDao().getByMobile("9788888888"))
        assertTrue(
            database.customerAuditLogDao().observeForCustomer(created.customer.customerId, 10).first().isNotEmpty()
        )
    }
}

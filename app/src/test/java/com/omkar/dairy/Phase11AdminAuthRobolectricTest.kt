package com.omkar.dairy

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.omkar.dairy.data.backup.BackupSnapshotSerializer
import com.omkar.dairy.data.entity.AdminAccountEntity
import com.omkar.dairy.data.local.KeystoreCryptoManager
import com.omkar.dairy.data.local.OmkarDairyDatabase
import com.omkar.dairy.data.local.PasswordHasher
import com.omkar.dairy.data.local.SessionPreferences
import com.omkar.dairy.data.repository.AdminRepositoryImpl
import com.omkar.dairy.data.repository.CustomerLedgerRepositoryImpl
import com.omkar.dairy.data.repository.CustomerRepositoryImpl
import com.omkar.dairy.data.repository.DairyProfileRepositoryImpl
import com.omkar.dairy.data.repository.OwnerRepositoryImpl
import com.omkar.dairy.domain.model.AccountStatus
import com.omkar.dairy.domain.model.AuthError
import com.omkar.dairy.domain.model.AuthSessionDecision
import com.omkar.dairy.domain.model.BackupResult
import com.omkar.dairy.domain.model.CustomerFilterQuery
import com.omkar.dairy.domain.model.CustomerResult
import com.omkar.dairy.domain.model.CustomerStatus
import com.omkar.dairy.domain.model.DomainResult
import com.omkar.dairy.domain.model.ManualAdjustmentType
import com.omkar.dairy.domain.model.MilkType
import com.omkar.dairy.domain.model.OwnerRegistrationRequest
import com.omkar.dairy.domain.model.OwnerUpdateRequest
import com.omkar.dairy.domain.model.SessionRole
import com.omkar.dairy.domain.model.SubscriptionPaymentStatus
import com.omkar.dairy.domain.model.SubscriptionPlanType
import com.omkar.dairy.presentation.auth.AuthViewModel
import com.omkar.dairy.presentation.auth.OtpRecoveryStep
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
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
class Phase11AdminAuthRobolectricTest {

    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var context: Context
    private lateinit var database: OmkarDairyDatabase
    private lateinit var sessionPreferences: SessionPreferences
    private lateinit var testAdminVerifier: TestAdminCloudAuthVerifier
    private lateinit var adminRepository: AdminRepositoryImpl
    private lateinit var ownerRepository: OwnerRepositoryImpl
    private lateinit var dairyProfileRepository: DairyProfileRepositoryImpl
    private lateinit var customerRepository: CustomerRepositoryImpl
    private lateinit var ledgerRepository: CustomerLedgerRepositoryImpl

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, OmkarDairyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        sessionPreferences = SessionPreferences(context, KeystoreCryptoManager())
        testAdminVerifier = TestAdminCloudAuthVerifier(initialProvisioned = false)
        adminRepository = AdminRepositoryImpl(database, sessionPreferences, context, testAdminVerifier)
        ownerRepository = OwnerRepositoryImpl(database, sessionPreferences, testAdminVerifier)
        dairyProfileRepository = DairyProfileRepositoryImpl(context, database, sessionPreferences)
        customerRepository = CustomerRepositoryImpl(database, context, sessionPreferences)
        ledgerRepository = CustomerLedgerRepositoryImpl(database)
    }

    @After
    fun teardown() {
        database.close()
        Dispatchers.resetMain()
    }

    private fun sampleOwnerRequest(
        name: String = "Suresh Patil",
        mobile: String = "9811111111",
        dairyName: String = "Suresh Milk Dairy",
        password: String = "OwnerPass1",
        status: AccountStatus = AccountStatus.ACTIVE
    ) = OwnerRegistrationRequest(
        ownerName = name,
        mobileNumber = mobile,
        alternateMobile = "9811111112",
        email = "owner@dairy.in",
        fullAddress = "Plot 12, Market Yard",
        village = "Baramati",
        taluka = "Baramati",
        district = "Pune",
        state = "Maharashtra",
        dairyName = dairyName,
        dairyCode = "BRM-01",
        dairyContactNumber = mobile,
        password = password,
        initialStatus = status,
        planType = SubscriptionPlanType.YEARLY,
        validFrom = "2026-01-01",
        validTill = "2026-12-31",
        paymentStatus = SubscriptionPaymentStatus.PAID
    )

    @Test
    fun `global admin singleton enforces single account and lockout protection`() = runBlocking {
        assertFalse(adminRepository.isAdminInitialized())

        // Public client-side Admin creation is permanently blocked
        val blockedClientRes = adminRepository.initializeGlobalAdmin(
            adminName = "Omkar Jankar",
            mobileNumber = "8623010275",
            email = "omkar@admin.in",
            password = "AdminSecret1"
        )
        assertTrue(blockedClientRes is DomainResult.Failure)
        assertEquals(AuthError.FORBIDDEN_SELF_REGISTRATION, (blockedClientRes as DomainResult.Failure).error)
        assertFalse(adminRepository.isAdminInitialized())

        // Simulate trusted server-side provisioning in isolated test database
        val initRes = TestAdminSeeder.seedAndLoginGlobalAdmin(
            database = database,
            sessionPreferences = sessionPreferences,
            adminName = "Omkar Jankar",
            mobileNumber = "8623010275",
            email = "omkar@admin.in",
            password = "AdminSecret1"
        )
        assertTrue(initRes is DomainResult.Success)
        testAdminVerifier.setProvisioned(true)
        assertTrue(adminRepository.isAdminInitialized())
        assertEquals("ADM-001", (initRes as DomainResult.Success).data.adminCode)
        assertEquals(AuthSessionDecision.AdminAuthenticated, ownerRepository.evaluateStartupRoute())

        // Password stored hashed, never plaintext
        val storedAdmin = database.adminAccountDao().getAdmin()!!
        assertNotEquals("AdminSecret1", storedAdmin.passwordHash)
        assertTrue(PasswordHasher.verifySecret("AdminSecret1", storedAdmin.passwordHash))

        // Attempting to create a second Admin account via client API or seeder must be rejected
        val secondClientRes = adminRepository.initializeGlobalAdmin(
            adminName = "Rogue Admin",
            mobileNumber = "9999999999",
            email = null,
            password = "AdminSecret2"
        )
        assertTrue(secondClientRes is DomainResult.Failure)
        assertEquals(AuthError.FORBIDDEN_SELF_REGISTRATION, (secondClientRes as DomainResult.Failure).error)

        val secondSeedRes = TestAdminSeeder.seedAndLoginGlobalAdmin(
            database = database,
            sessionPreferences = sessionPreferences,
            adminName = "Rogue Admin",
            mobileNumber = "9999999999",
            email = null,
            password = "AdminSecret2"
        )
        assertTrue(secondSeedRes is DomainResult.Failure)
        assertEquals(AuthError.DUPLICATE_ADMIN, (secondSeedRes as DomainResult.Failure).error)

        // Direct DB singletonGuard unique index also prevents second admin insertion
        var dbConstraintThrown = false
        try {
            database.adminAccountDao().insertAdmin(
                AdminAccountEntity(
                    adminId = 2L,
                    singletonGuard = 1,
                    adminCode = "ADM-002",
                    adminName = "Second",
                    mobileNumber = "9000000002",
                    passwordHash = "hash",
                    createdAt = 100L,
                    updatedAt = 100L
                )
            )
        } catch (_: Throwable) {
            dbConstraintThrown = true
        }
        assertTrue(dbConstraintThrown)

        // Admin logout clears session and triggers lockout after 5 bad attempts
        adminRepository.logoutAdmin()
        assertTrue(ownerRepository.evaluateStartupRoute() is AuthSessionDecision.NeedsLogin)

        repeat(4) {
            val bad = adminRepository.loginAdmin("ADM-001", "WrongPass1")
            assertEquals(AuthError.INVALID_CREDENTIALS, (bad as DomainResult.Failure).error)
        }
        val fifth = adminRepository.loginAdmin("ADM-001", "WrongPass1")
        assertEquals(AuthError.ACCOUNT_LOCKED, (fifth as DomainResult.Failure).error)

        // Even with valid password, locked admin is denied during lockout window
        val lockedGood = adminRepository.loginAdmin("8623010275", "AdminSecret1")
        assertEquals(AuthError.ACCOUNT_LOCKED, (lockedGood as DomainResult.Failure).error)
    }

    @Test
    fun `unauthorized or owner session is strictly blocked from all admin operations`() = runBlocking {
        TestAdminSeeder.seedAndLoginGlobalAdmin(database, sessionPreferences, "Admin", "8623010275", null, "AdminSecret1")
        val ownerRec = (adminRepository.registerOwner(sampleOwnerRequest()) as DomainResult.Success).data
        adminRepository.logoutAdmin()

        // Unauthenticated caller blocked
        assertEquals(
            AuthError.UNAUTHORIZED_ADMIN_ACCESS,
            (adminRepository.registerOwner(sampleOwnerRequest(mobile = "9822222222")) as DomainResult.Failure).error
        )
        assertEquals(
            AuthError.UNAUTHORIZED_ADMIN_ACCESS,
            (adminRepository.getOwnerFullRecord(ownerRec.owner.ownerId) as DomainResult.Failure).error
        )
        assertTrue(adminRepository.observeAllOwners().first().isEmpty())

        // Owner session cannot perform admin mutations or read admin directory
        assertTrue(ownerRepository.login("9811111111", "OwnerPass1") is DomainResult.Success)
        assertEquals(SessionRole.OWNER, sessionPreferences.getSessionState().role)

        assertEquals(
            AuthError.UNAUTHORIZED_ADMIN_ACCESS,
            (adminRepository.setOwnerAccountStatus(ownerRec.owner.ownerId, AccountStatus.SUSPENDED, "hack") as DomainResult.Failure).error
        )
        assertEquals(
            AuthError.UNAUTHORIZED_ADMIN_ACCESS,
            (adminRepository.resetOwnerPasswordByAdmin(ownerRec.owner.ownerId, "NewPass99") as DomainResult.Failure).error
        )
        assertEquals(
            AuthError.UNAUTHORIZED_ADMIN_ACCESS,
            (adminRepository.deleteOwnerIfNoDependencies(ownerRec.owner.ownerId, "hack") as DomainResult.Failure).error
        )
        assertTrue(adminRepository.observeAllOwners().first().isEmpty())
        assertTrue(adminRepository.observeAdminAuditLogs().first().isEmpty())
    }

    @Test
    fun `admin registers multiple owners prevents duplicate mobile edits details and isolates owner data`() = runBlocking {
        TestAdminSeeder.seedAndLoginGlobalAdmin(database, sessionPreferences, "Admin", "8623010275", null, "AdminSecret1")

        val owner1 = (adminRepository.registerOwner(
            sampleOwnerRequest(name = "Owner One", mobile = "9811111111", dairyName = "Dairy One")
        ) as DomainResult.Success).data
        val owner2 = (adminRepository.registerOwner(
            sampleOwnerRequest(name = "Owner Two", mobile = "9822222222", dairyName = "Dairy Two")
        ) as DomainResult.Success).data

        assertEquals("OWN-00001", owner1.owner.ownerCode)
        assertEquals("DRY-00001", owner1.owner.tenantDairyId)
        assertEquals("OWN-00002", owner2.owner.ownerCode)
        assertEquals("DRY-00002", owner2.owner.tenantDairyId)

        // Duplicate mobile rejected
        val dup = adminRepository.registerOwner(sampleOwnerRequest(name = "Dup", mobile = "9811111111"))
        assertEquals(AuthError.DUPLICATE_MOBILE, (dup as DomainResult.Failure).error)

        // Edit Owner 1 details + subscription
        val updated = adminRepository.updateOwner(
            OwnerUpdateRequest(
                ownerId = owner1.owner.ownerId,
                ownerName = "Owner One Updated",
                mobileNumber = "9811111111",
                alternateMobile = null,
                email = "updated@dairy.in",
                fullAddress = "New Market Road",
                village = "Indapur",
                taluka = "Indapur",
                district = "Pune",
                state = "Maharashtra",
                dairyName = "Dairy One Gold",
                dairyCode = "D1-GOLD",
                dairyContactNumber = "9811111199",
                accountStatus = AccountStatus.ACTIVE,
                planType = SubscriptionPlanType.LIFETIME,
                validFrom = "2026-01-01",
                validTill = null,
                paymentStatus = SubscriptionPaymentStatus.NOT_APPLICABLE
            )
        )
        assertTrue(updated is DomainResult.Success)
        assertEquals("Dairy One Gold", (updated as DomainResult.Success).data.dairyProfile?.dairyName)
        assertEquals(SubscriptionPlanType.LIFETIME, updated.data.subscription?.planType)
        assertNull(updated.data.subscription?.validTill)

        adminRepository.logoutAdmin()

        // Owner 1 logs in and creates a producer -> isolated strictly to Owner 1
        assertTrue(ownerRepository.login("9811111111", "OwnerPass1") is DomainResult.Success)
        assertEquals("Dairy One Gold", dairyProfileRepository.getDairyProfile()?.dairyName)
        val c1 = (customerRepository.createCustomer(
            customerName = "Producer One",
            mobileNumber = "9700000001",
            village = "Indapur",
            fullAddress = null,
            milkType = MilkType.COW,
            accountStartDate = "2026-12-01",
            status = CustomerStatus.ACTIVE,
            remarks = null
        ) as CustomerResult.Success).data
        assertEquals(1, customerRepository.observeCustomers(CustomerFilterQuery()).first().size)
        ownerRepository.logout()

        // Owner 2 logs in -> sees only Dairy Two and zero customers from Owner 1!
        assertTrue(ownerRepository.login("9822222222", "OwnerPass1") is DomainResult.Success)
        assertEquals("Dairy Two", dairyProfileRepository.getDairyProfile()?.dairyName)
        assertEquals(0, customerRepository.observeCustomers(CustomerFilterQuery()).first().size)
        val c2 = (customerRepository.createCustomer(
            customerName = "Producer Two",
            mobileNumber = "9700000002",
            village = "Baramati",
            fullAddress = null,
            milkType = MilkType.BUFFALO,
            accountStartDate = "2026-12-01",
            status = CustomerStatus.ACTIVE,
            remarks = null
        ) as CustomerResult.Success).data
        assertEquals(1, customerRepository.observeCustomers(CustomerFilterQuery()).first().size)
        assertNotEquals(c1.customerId, c2.customerId)
    }

    @Test
    fun `owner login rejects unregistered inactive suspended locked accounts and supports safe deletion`() = runBlocking {
        TestAdminSeeder.seedAndLoginGlobalAdmin(database, sessionPreferences, "Admin", "8623010275", null, "AdminSecret1")
        val inactiveOwner = (adminRepository.registerOwner(
            sampleOwnerRequest(name = "Inactive", mobile = "9833333333", status = AccountStatus.INACTIVE)
        ) as DomainResult.Success).data
        val suspendedOwner = (adminRepository.registerOwner(
            sampleOwnerRequest(name = "Suspended", mobile = "9844444444", status = AccountStatus.SUSPENDED)
        ) as DomainResult.Success).data
        val activeOwner = (adminRepository.registerOwner(
            sampleOwnerRequest(name = "Active", mobile = "9855555555", status = AccountStatus.ACTIVE)
        ) as DomainResult.Success).data
        adminRepository.logoutAdmin()

        // Unregistered denied
        assertEquals(AuthError.OWNER_NOT_FOUND, (ownerRepository.login("9999999999", "AnyPass1") as DomainResult.Failure).error)
        // Inactive & Suspended denied
        assertEquals(AuthError.ACCOUNT_INACTIVE, (ownerRepository.login("9833333333", "OwnerPass1") as DomainResult.Failure).error)
        assertEquals(AuthError.ACCOUNT_SUSPENDED, (ownerRepository.login("9844444444", "OwnerPass1") as DomainResult.Failure).error)

        // Wrong password 5 times locks active owner
        repeat(4) {
            assertEquals(AuthError.INVALID_CREDENTIALS, (ownerRepository.login("9855555555", "BadPass9") as DomainResult.Failure).error)
        }
        assertEquals(AuthError.ACCOUNT_LOCKED, (ownerRepository.login("9855555555", "BadPass9") as DomainResult.Failure).error)

        // Admin resets password -> unlocks owner and lets them log in with new password
        adminRepository.loginAdmin("ADM-001", "AdminSecret1")
        assertTrue(adminRepository.resetOwnerPasswordByAdmin(activeOwner.owner.ownerId, "AdminReset1") is DomainResult.Success)
        adminRepository.logoutAdmin()

        assertTrue(ownerRepository.login("9855555555", "AdminReset1") is DomainResult.Success)
        val cust = (customerRepository.createCustomer(
            customerName = "Linked Farmer",
            mobileNumber = "9700000099",
            village = "Baramati",
            fullAddress = null,
            milkType = MilkType.COW,
            accountStartDate = "2026-12-01",
            status = CustomerStatus.ACTIVE,
            remarks = null
        ) as CustomerResult.Success).data
        ledgerRepository.recordManualAdjustment(
            customerId = cust.customerId,
            adjustmentDate = "2026-12-05",
            adjustmentType = ManualAdjustmentType.CREDIT_PAYABLE,
            amount = BigDecimal("500.00"),
            reason = "Opening adjustment",
            remarks = "Opening"
        )
        ownerRepository.logout()

        // Admin cannot delete activeOwner because they have linked customer & ledger data
        adminRepository.loginAdmin("ADM-001", "AdminSecret1")
        val blockedDelete = adminRepository.deleteOwnerIfNoDependencies(activeOwner.owner.ownerId, "Attempt delete")
        assertEquals(AuthError.CANNOT_DELETE_HAS_DEPENDENCIES, (blockedDelete as DomainResult.Failure).error)

        // Owner with zero dependencies (inactiveOwner) CAN be deleted safely
        val cleanDelete = adminRepository.deleteOwnerIfNoDependencies(inactiveOwner.owner.ownerId, "Created by mistake")
        assertTrue(cleanDelete is DomainResult.Success)
        assertEquals(
            AuthError.OWNER_NOT_FOUND,
            (adminRepository.getOwnerFullRecord(inactiveOwner.owner.ownerId) as DomainResult.Failure).error
        )
        assertNotNull(database.adminAuditLogDao().observeRecentLogs(20).first().firstOrNull { it.action == "OWNER_DELETED" })
        // Suppress unused warning
        assertTrue(suspendedOwner.owner.ownerId > 0L)
    }

    @Test
    fun `otp forgot password stores hashed otp enforces expiry and retry limits and resets password`() = runBlocking {
        TestAdminSeeder.seedAndLoginGlobalAdmin(database, sessionPreferences, "Admin", "8623010275", null, "AdminSecret1")
        adminRepository.registerOwner(sampleOwnerRequest(mobile = "9866666666", password = "OldPassword1"))
        adminRepository.logoutAdmin()

        // 1. Request OTP via ViewModel -> transitions ENTER_MOBILE -> VERIFY_OTP
        val vm = AuthViewModel(ownerRepository, dairyProfileRepository)
        vm.onForgotMobileChange("9866666666")
        vm.requestOtp()
        val afterReq = withTimeout(5_000) {
            vm.forgotState.first { !it.isLoading && it.otpStep == OtpRecoveryStep.VERIFY_OTP }
        }
        val otpCode = afterReq.localChannelOtpCode!!
        assertEquals(6, otpCode.length)

        // Verify OTP in Room is salted PBKDF2 hash, NEVER plaintext
        val storedChallenge = database.ownerOtpChallengeDao().getLatestActiveChallenge("9866666666")!!
        assertNotEquals(otpCode, storedChallenge.otpHash)
        assertTrue(PasswordHasher.verifySecret(otpCode, storedChallenge.otpHash))

        // 2. Expiry enforcement
        database.ownerOtpChallengeDao().updateChallenge(
            storedChallenge.copy(expiresAtMillis = System.currentTimeMillis() - 10_000L)
        )
        assertEquals(
            AuthError.OTP_EXPIRED,
            (ownerRepository.verifyPasswordResetOtp("9866666666", otpCode) as DomainResult.Failure).error
        )

        // 3. Resend OTP and verify 5 wrong attempts triggers OTP_RETRY_LIMIT_EXCEEDED
        val dispatch2 = (ownerRepository.requestPasswordResetOtp("9866666666") as DomainResult.Success).data
        repeat(4) {
            assertEquals(
                AuthError.OTP_INVALID,
                (ownerRepository.verifyPasswordResetOtp("9866666666", "000000") as DomainResult.Failure).error
            )
        }
        assertEquals(
            AuthError.OTP_RETRY_LIMIT_EXCEEDED,
            (ownerRepository.verifyPasswordResetOtp("9866666666", "000000") as DomainResult.Failure).error
        )
        assertEquals(
            AuthError.OTP_RETRY_LIMIT_EXCEEDED,
            (ownerRepository.verifyPasswordResetOtp("9866666666", dispatch2.localChannelOtpCode) as DomainResult.Failure).error
        )

        // 4. Fresh OTP -> complete UI flow through ViewModel
        vm.requestOtp()
        val readyState = withTimeout(5_000) {
            vm.forgotState.first { !it.isLoading && it.localChannelOtpCode != null && it.localChannelOtpCode != otpCode }
        }
        val freshOtp = readyState.localChannelOtpCode!!

        // Cannot complete reset before OTP verification
        assertEquals(
            AuthError.OTP_NOT_VERIFIED,
            (ownerRepository.completeOtpPasswordReset("9866666666", freshOtp, "NewPass99") as DomainResult.Failure).error
        )

        vm.onForgotOtpChange(freshOtp)
        vm.verifyOtp()
        withTimeout(5_000) {
            vm.forgotState.first { !it.isLoading && it.otpStep == OtpRecoveryStep.SET_NEW_PASSWORD }
        }
        vm.onForgotNewPasswordChange("NewPassword9")
        vm.onForgotConfirmPasswordChange("NewPassword9")
        vm.submitOtpNewPassword()
        withTimeout(5_000) {
            vm.forgotState.first { !it.isLoading && it.otpResetCompleted }
        }

        // Challenge is consumed (cannot be reused)
        assertEquals(
            AuthError.OTP_EXPIRED,
            (ownerRepository.completeOtpPasswordReset("9866666666", freshOtp, "AnotherPass1") as DomainResult.Failure).error
        )

        // Old password rejected, new password works
        assertTrue(ownerRepository.login("9866666666", "OldPassword1") is DomainResult.Failure)
        assertTrue(ownerRepository.login("9866666666", "NewPassword9") is DomainResult.Success)
    }

    @Test
    fun `v11 backup and restore preserves admin owners subscriptions and customers`() = runBlocking {
        TestAdminSeeder.seedAndLoginGlobalAdmin(database, sessionPreferences, "Admin", "8623010275", null, "AdminSecret1")
        val o1 = (adminRepository.registerOwner(sampleOwnerRequest(mobile = "9877777777")) as DomainResult.Success).data
        adminRepository.logoutAdmin()

        ownerRepository.login("9877777777", "OwnerPass1")
        customerRepository.createCustomer(
            customerName = "Backup Producer",
            mobileNumber = "9700000111",
            village = "Baramati",
            fullAddress = null,
            milkType = MilkType.COW,
            accountStartDate = "2026-12-01",
            status = CustomerStatus.ACTIVE,
            remarks = null
        )
        // Generate an OTP challenge too so restore verifies FK cleanup on owner_otp_challenges
        ownerRepository.requestPasswordResetOtp("9877777777")

        val exported = BackupSnapshotSerializer.exportSnapshot(database, System.currentTimeMillis())
        assertTrue(exported.schemaVersion >= 11)
        val parsed = (BackupSnapshotSerializer.parseAndValidateSnapshot(exported.jsonString) as BackupResult.Success).data
        val restored = BackupSnapshotSerializer.restoreSnapshotAtomically(database, parsed)
        assertTrue(restored is BackupResult.Success)

        assertNotNull(database.adminAccountDao().getAdmin())
        assertEquals(o1.owner.ownerCode, database.ownerDao().getOwnerById(o1.owner.ownerId)?.ownerCode)
        assertNotNull(database.ownerSubscriptionDao().getByOwnerId(o1.owner.ownerId))
        assertEquals(1, database.customerDao().countCustomersForOwner(o1.owner.ownerId))
    }

    @Test
    fun `migration 10 to 11 preserves pre existing v10 data and backfills tenant identifiers`() {
        val dbName = "migration_v10_v11_test.db"
        context.deleteDatabase(dbName)

        val v10Helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(10) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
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
                                `updatedAt` INTEGER NOT NULL
                            )
                            """.trimIndent()
                        )
                        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_owners_mobileNumber` ON `owners` (`mobileNumber`)")

                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS `dairy_profiles` (
                                `dairyId` INTEGER NOT NULL,
                                `ownerId` INTEGER NOT NULL,
                                `dairyName` TEXT NOT NULL,
                                `dairyCode` TEXT,
                                `ownerName` TEXT NOT NULL,
                                `mobileNumber` TEXT NOT NULL,
                                `address` TEXT NOT NULL,
                                `village` TEXT NOT NULL,
                                `taluka` TEXT NOT NULL,
                                `district` TEXT NOT NULL,
                                `state` TEXT NOT NULL,
                                `logoPath` TEXT,
                                `createdAt` INTEGER NOT NULL,
                                `updatedAt` INTEGER NOT NULL,
                                `recordVersion` INTEGER NOT NULL DEFAULT 1,
                                `syncStatus` TEXT NOT NULL DEFAULT 'PENDING',
                                `syncUuid` TEXT NOT NULL DEFAULT '',
                                PRIMARY KEY(`dairyId`),
                                FOREIGN KEY(`ownerId`) REFERENCES `owners`(`ownerId`) ON UPDATE NO ACTION ON DELETE RESTRICT
                            )
                            """.trimIndent()
                        )
                        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_dairy_profiles_ownerId` ON `dairy_profiles` (`ownerId`)")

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
                                `syncUuid` TEXT NOT NULL DEFAULT ''
                            )
                            """.trimIndent()
                        )
                        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_customers_customerCode` ON `customers` (`customerCode`)")
                        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_customers_normalizedMobileNumber` ON `customers` (`normalizedMobileNumber`)")

                        // Seed pre-existing v10 records
                        db.execSQL(
                            "INSERT INTO `owners` (`ownerId`, `ownerName`, `mobileNumber`, `email`, `passwordHash`, `recoveryKeyHash`, `createdAt`, `updatedAt`) VALUES (1, 'Legacy Owner', '9800000001', 'legacy@dairy.in', 'pwhash', 'rkhash', 1700000000000, 1700000000000)"
                        )
                        db.execSQL(
                            "INSERT INTO `dairy_profiles` (`dairyId`, `ownerId`, `dairyName`, `dairyCode`, `ownerName`, `mobileNumber`, `address`, `village`, `taluka`, `district`, `state`, `logoPath`, `createdAt`, `updatedAt`, `recordVersion`, `syncStatus`, `syncUuid`) VALUES (1, 1, 'Legacy Milk Center', 'LEG-01', 'Legacy Owner', '9800000001', 'Old Bazaar', 'Shirur', 'Shirur', 'Pune', 'Maharashtra', NULL, 1700000000000, 1700000000000, 1, 'PENDING', 'uuid-1')"
                        )
                        db.execSQL(
                            "INSERT INTO `customers` (`customerId`, `customerCode`, `customerName`, `mobileNumber`, `normalizedMobileNumber`, `village`, `milkType`, `accountStartDate`, `status`, `createdAt`, `updatedAt`) VALUES (10, 'CUST-00010', 'Legacy Farmer', '9700000010', '9700000010', 'Shirur', 'COW', '2026-01-01', 'ACTIVE', 1700000000000, 1700000000000)"
                        )
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
                })
                .build()
        )

        val db = v10Helper.writableDatabase
        OmkarDairyDatabase.MIGRATION_10_11.migrate(db)

        // Verify legacy owner preserved and backfilled cleanly
        db.query("SELECT ownerCode, tenantDairyId, accountStatus, village, district FROM owners WHERE ownerId = 1").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("OWN-00001", c.getString(0))
            assertEquals("DRY-00001", c.getString(1))
            assertEquals("ACTIVE", c.getString(2))
            assertEquals("Shirur", c.getString(3))
            assertEquals("Pune", c.getString(4))
        }

        // Verify dairy profile preserved and backfilled cleanly
        db.query("SELECT dairyName, tenantDairyCode, contactNumber FROM dairy_profiles WHERE dairyId = 1").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("Legacy Milk Center", c.getString(0))
            assertEquals("DRY-00001", c.getString(1))
            assertEquals("9800000001", c.getString(2))
        }

        // Verify customer linked to ownerId=1 and dairyId=1
        db.query("SELECT customerName, ownerId, dairyId FROM customers WHERE customerId = 10").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("Legacy Farmer", c.getString(0))
            assertEquals(1L, c.getLong(1))
            assertEquals(1L, c.getLong(2))
        }

        // Verify auth mapping & sequence created cleanly
        db.query("SELECT ownerCode, tenantDairyId, mobileNumber, accountStatus FROM owner_auth_mappings WHERE ownerId = 1").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("OWN-00001", c.getString(0))
            assertEquals("DRY-00001", c.getString(1))
            assertEquals("9800000001", c.getString(2))
            assertEquals("ACTIVE", c.getString(3))
        }

        db.query("SELECT lastNumber FROM owner_sequences WHERE seqId = 1").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals(1L, c.getLong(0))
        }

        db.close()
        context.deleteDatabase(dbName)
    }
}

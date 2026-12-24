package com.omkar.dairy

import android.content.Context
import android.content.ContextWrapper
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.omkar.dairy.data.admin.AdminCloudIdentity
import com.omkar.dairy.data.admin.AdminCredentialLoginResult
import com.omkar.dairy.data.admin.FirebaseAdminCloudAuthVerifier
import com.omkar.dairy.data.backup.BackupPreferences
import com.omkar.dairy.data.backup.FirebaseBackupService
import com.omkar.dairy.data.backup.GoogleDriveBackupService
import com.omkar.dairy.data.backup.LocalBackupService
import com.omkar.dairy.data.entity.AuthSessionEntity
import com.omkar.dairy.data.entity.DairyProfileEntity
import com.omkar.dairy.data.entity.OwnerEntity
import com.omkar.dairy.data.entity.RegisteredDeviceEntity
import com.omkar.dairy.data.local.KeystoreCryptoManager
import com.omkar.dairy.data.local.OmkarDairyDatabase
import com.omkar.dairy.data.local.SessionPreferences
import com.omkar.dairy.data.owner.CloudErrorCategory
import com.omkar.dairy.data.owner.CloudOwnerDeviceRecord
import com.omkar.dairy.data.owner.CloudOwnerProfile
import com.omkar.dairy.data.owner.CloudOwnerSessionRecord
import com.omkar.dairy.data.owner.CloudRevocationOutcome
import com.omkar.dairy.data.owner.OwnerCloudAuthGateway
import com.omkar.dairy.data.owner.OwnerCloudProvisionResult
import com.omkar.dairy.data.owner.OwnerCloudSignInResult
import com.omkar.dairy.data.owner.OwnerCloudStatusCheck
import com.omkar.dairy.data.owner.PendingSessionRevocationStore
import com.omkar.dairy.data.rate.RoomRateProvider
import com.omkar.dairy.data.repository.AdminRepositoryImpl
import com.omkar.dairy.data.repository.AdvanceRepositoryImpl
import com.omkar.dairy.data.repository.AnimalFeedRepositoryImpl
import com.omkar.dairy.data.repository.BackupRepositoryImpl
import com.omkar.dairy.data.repository.CustomerLedgerRepositoryImpl
import com.omkar.dairy.data.repository.CustomerRepositoryImpl
import com.omkar.dairy.data.repository.DairyFinanceRepositoryImpl
import com.omkar.dairy.data.repository.MilkCollectionRepositoryImpl
import com.omkar.dairy.data.repository.OwnerRepositoryImpl
import com.omkar.dairy.data.repository.PaymentRepositoryImpl
import com.omkar.dairy.data.repository.SecurityRepositoryImpl
import com.omkar.dairy.data.security.SecurityCoordinator
import com.omkar.dairy.data.sync.FirestoreSyncService
import com.omkar.dairy.data.sync.RemoteTenantRecord
import com.omkar.dairy.data.sync.SyncPreferences
import com.omkar.dairy.data.sync.TenantCloudSyncTransport
import com.omkar.dairy.data.sync.TenantPushRequest
import com.omkar.dairy.data.sync.TenantPushResult
import com.omkar.dairy.domain.model.AccountStatus
import com.omkar.dairy.domain.model.AuditActionType
import com.omkar.dairy.domain.model.AuthSessionDecision
import com.omkar.dairy.domain.model.BackupError
import com.omkar.dairy.domain.model.BackupResult
import com.omkar.dairy.domain.model.BackupType
import com.omkar.dairy.domain.model.CollectionError
import com.omkar.dairy.domain.model.CollectionResult
import com.omkar.dairy.domain.model.CollectionSession
import com.omkar.dairy.domain.model.CustomerError
import com.omkar.dairy.domain.model.CustomerResult
import com.omkar.dairy.domain.model.CustomerStatus
import com.omkar.dairy.domain.model.DomainResult
import com.omkar.dairy.domain.model.ExpenseCategory
import com.omkar.dairy.domain.model.ExpenseCreateUpdateInput
import com.omkar.dairy.domain.model.FeedCategory
import com.omkar.dairy.domain.model.FeedError
import com.omkar.dairy.domain.model.FeedResult
import com.omkar.dairy.domain.model.FeedUnit
import com.omkar.dairy.domain.model.FinanceError
import com.omkar.dairy.domain.model.FinanceResult
import com.omkar.dairy.domain.model.LedgerError
import com.omkar.dairy.domain.model.LedgerResult
import com.omkar.dairy.domain.model.MilkType
import com.omkar.dairy.domain.model.OwnerRegistrationRequest
import com.omkar.dairy.domain.model.PaymentMode
import com.omkar.dairy.domain.model.PaymentType
import com.omkar.dairy.domain.model.SecurityError
import com.omkar.dairy.domain.model.SecurityResult
import com.omkar.dairy.domain.model.SessionRole
import com.omkar.dairy.domain.model.SubscriptionPaymentStatus
import com.omkar.dairy.domain.model.SubscriptionPlanType
import com.omkar.dairy.domain.model.SyncRunResult
import com.omkar.dairy.domain.model.UnifiedLoginOutcome
import com.omkar.dairy.utils.ConnectivityMonitor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetworkCapabilities
import java.io.File
import java.math.BigDecimal
import java.util.UUID

/**
 * Phase 17C multi-device session security hardening verification suite.
 * Covers local session validation, revocation queue persistence/idempotency,
 * sensitive repository gating, tenant isolation, clock-skew tolerance,
 * audit logging (non-PII & deduplicated), Admin Auth integrity, and ledger totals.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase17CSessionSecurityTest {

    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var baseContext: Context
    private lateinit var tempRoot: File
    private lateinit var fakeCloud: Fake17CCloud
    private lateinit var fakeTransport: Fake17CTransport
    private val activeDbs = mutableListOf<OmkarDairyDatabase>()

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        SecurityCoordinator.clearAuditDedupCacheForTesting()
        baseContext = ApplicationProvider.getApplicationContext()
        tempRoot = File(baseContext.cacheDir, "phase17c_${UUID.randomUUID().toString().take(8)}").apply {
            mkdirs()
        }
        fakeCloud = Fake17CCloud()
        fakeTransport = Fake17CTransport()
        setOnline(baseContext, true)
    }

    @After
    fun tearDown() {
        activeDbs.forEach { runCatching { it.close() } }
        activeDbs.clear()
        tempRoot.deleteRecursively()
        SecurityCoordinator.clearAuditDedupCacheForTesting()
        Dispatchers.resetMain()
    }

    private fun setOnline(context: Context, online: Boolean) {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val shadowCm = shadowOf(cm)
        val network: Network? = cm.activeNetwork
        if (network != null) {
            val caps = ShadowNetworkCapabilities.newInstance()
            if (online) {
                shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                shadowOf(caps).addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            }
            shadowCm.setNetworkCapabilities(network, caps)
        }
    }

    private fun newNode(label: String): TestNode {
        val dir = File(tempRoot, "${label}_${UUID.randomUUID().toString().take(6)}").apply { mkdirs() }
        val isolatedCtx = object : ContextWrapper(baseContext) {
            override fun getFilesDir(): File = dir
            override fun getApplicationContext(): Context = this
        }
        val db = Room.inMemoryDatabaseBuilder(baseContext, OmkarDairyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        activeDbs.add(db)
        val crypto = KeystoreCryptoManager()
        val dsScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        val revFile = File(dir, "pending_revocations.preferences_pb")
        val sessionDs = PreferenceDataStoreFactory.create(scope = dsScope) {
            File(dir, "session.preferences_pb")
        }
        val syncDs = PreferenceDataStoreFactory.create(scope = dsScope) {
            File(dir, "sync.preferences_pb")
        }
        val revDs = PreferenceDataStoreFactory.create(scope = dsScope) { revFile }
        val sessionPrefs = SessionPreferences(isolatedCtx, crypto, sessionDs)
        val syncPrefs = SyncPreferences(isolatedCtx, syncDs)
        val pendingRevStore = PendingSessionRevocationStore(isolatedCtx, revDs)
        val backupPrefs = BackupPreferences(isolatedCtx, crypto, sessionPrefs)
        val connectivity = ConnectivityMonitor(baseContext)
        val adminVerifier = TestAdminCloudAuthVerifier().apply {
            loginCredentialsHandler = { userId, password ->
                if (userId.equals("ADM-001", ignoreCase = true) && password == "AdminSecret1") {
                    AdminCredentialLoginResult.Verified(
                        AdminCloudIdentity(
                            uid = FirebaseAdminCloudAuthVerifier.EXISTING_GLOBAL_ADMIN_UID,
                            email = "omkarjankar0102@gmail.com",
                            adminName = "Global Admin",
                            mobileNumber = "8623010275",
                            adminCode = "ADM-001"
                        )
                    )
                } else {
                    AdminCredentialLoginResult.InvalidCredentials
                }
            }
        }
        val gateway = Fake17CGateway(fakeCloud)
        val adminRepo = AdminRepositoryImpl(db, sessionPrefs, isolatedCtx, adminVerifier, gateway)
        val ownerRepo = OwnerRepositoryImpl(db, sessionPrefs, adminVerifier, isolatedCtx, gateway, pendingRevStore)
        val securityRepo = SecurityRepositoryImpl(db, sessionPrefs, backupPrefs, FirebaseBackupService(baseContext), gateway, pendingRevStore)
        val customerRepo = CustomerRepositoryImpl(db, isolatedCtx, sessionPrefs)
        val rateProvider = RoomRateProvider(db)
        val collectionRepo = MilkCollectionRepositoryImpl(db, rateProvider, isolatedCtx, null, sessionPrefs)
        val ledgerRepo = CustomerLedgerRepositoryImpl(db, isolatedCtx, sessionPrefs)
        val paymentRepo = PaymentRepositoryImpl(db, isolatedCtx, sessionPrefs)
        val advanceRepo = AdvanceRepositoryImpl(db, isolatedCtx, sessionPrefs)
        val feedRepo = AnimalFeedRepositoryImpl(db, sessionPrefs, null, isolatedCtx)
        val financeRepo = DairyFinanceRepositoryImpl(db, sessionPrefs, isolatedCtx)
        val backupRepo = BackupRepositoryImpl(
            context = isolatedCtx,
            database = db,
            backupPreferences = backupPrefs,
            localBackupService = LocalBackupService(isolatedCtx),
            googleDriveBackupService = GoogleDriveBackupService(isolatedCtx),
            firebaseBackupService = FirebaseBackupService(baseContext),
            connectivityMonitor = connectivity,
            sessionPreferences = sessionPrefs
        )
        val syncService = FirestoreSyncService(
            context = isolatedCtx,
            database = db,
            syncPreferences = syncPrefs,
            connectivityMonitor = connectivity,
            sessionPreferences = sessionPrefs,
            ownerCloudAuthGateway = gateway,
            tenantTransport = fakeTransport,
            pendingRevocationStore = pendingRevStore
        )
        return TestNode(
            context = isolatedCtx,
            dataStoreScope = dsScope,
            revocationFile = revFile,
            db = db,
            sessionPrefs = sessionPrefs,
            pendingRevStore = pendingRevStore,
            adminRepo = adminRepo,
            ownerRepo = ownerRepo,
            securityRepo = securityRepo,
            customerRepo = customerRepo,
            collectionRepo = collectionRepo,
            ledgerRepo = ledgerRepo,
            paymentRepo = paymentRepo,
            advanceRepo = advanceRepo,
            feedRepo = feedRepo,
            financeRepo = financeRepo,
            backupRepo = backupRepo,
            syncService = syncService,
            gateway = gateway
        )
    }

    private suspend fun provisionAndLoginOwner(
        adminNode: TestNode,
        deviceNodes: List<TestNode>,
        name: String = "Ramesh Patil",
        mobile: String = "9876543210",
        dairyName: String = "Omkar Dairy",
        password: String = "OwnerPass@123"
    ): String {
        val adminLogin = adminNode.ownerRepo.loginUnified("ADM-001", "AdminSecret1")
        assertTrue(adminLogin is DomainResult.Success && adminLogin.data is UnifiedLoginOutcome.AdminDashboard)
        val reg = adminNode.adminRepo.registerOwner(
            OwnerRegistrationRequest(
                ownerName = name,
                mobileNumber = mobile,
                alternateMobile = null,
                email = null,
                fullAddress = "Main Road",
                village = "Palsavade",
                taluka = "Baramati",
                district = "Pune",
                state = "Maharashtra",
                dairyName = dairyName,
                dairyCode = "OD-${mobile.takeLast(3)}",
                dairyContactNumber = mobile,
                password = password,
                initialStatus = AccountStatus.ACTIVE,
                planType = SubscriptionPlanType.MONTHLY,
                validFrom = "2026-12-01",
                validTill = "2027-12-01",
                paymentStatus = SubscriptionPaymentStatus.PAID
            )
        )
        assertTrue("Expected owner registration success: $reg", reg is DomainResult.Success)
        val ownerCode = (reg as DomainResult.Success).data.owner.ownerCode
        for (node in deviceNodes) {
            val login = node.ownerRepo.loginUnified(ownerCode, password)
            assertTrue("Expected owner login success on device: $login", login is DomainResult.Success)
        }
        return ownerCode
    }

    @Test
    fun `online and offline logout on Device A keeps Device B active, retries queue, and audits without duplicates or PII`() = runBlocking {
        val admin = newNode("admin")
        val devA = newNode("devA")
        val devB = newNode("devB")
        val devC = newNode("devC")
        val ownerCode = provisionAndLoginOwner(admin, listOf(devA, devB, devC))

        val sessionA = devA.sessionPrefs.getSessionState()
        val sessionB = devB.sessionPrefs.getSessionState()
        val sessionC = devC.sessionPrefs.getSessionState()
        assertTrue(sessionA.isLoggedIn && sessionB.isLoggedIn && sessionC.isLoggedIn)

        // Device A logs out ONLINE -> Device B & C remain authenticated
        devA.ownerRepo.logout(lockedByInactivity = false)
        assertFalse(devA.sessionPrefs.getSessionState().isLoggedIn)
        assertTrue(fakeCloud.sessions[sessionA.sessionId]?.isRevoked == true)
        assertFalse(fakeCloud.sessions[sessionB.sessionId]?.isRevoked == true)
        assertEquals(AuthSessionDecision.Authenticated, devB.ownerRepo.evaluateStartupRoute())
        assertEquals(AuthSessionDecision.Authenticated, devC.ownerRepo.evaluateStartupRoute())

        // Device C logs out OFFLINE (simulated transient cloud failure) -> queued locally, immediate local logout
        devC.gateway.revocationOutcomeOverride = CloudRevocationOutcome.Failed(
            category = CloudErrorCategory.OFFLINE_OR_TRANSIENT,
            retryable = true,
            diagnosticCode = "SIMULATED_OFFLINE"
        )
        devC.ownerRepo.logout(lockedByInactivity = false)
        assertFalse(devC.sessionPrefs.getSessionState().isLoggedIn)
        assertFalse(fakeCloud.sessions[sessionC.sessionId]?.isRevoked == true)
        val pendingAfterLogout = devC.pendingRevStore.getAllPending()
        assertEquals(1, pendingAfterLogout.size)
        assertEquals(sessionC.sessionId, pendingAfterLogout.first().sessionId)

        // Confirm retry queue entry contains NO password, email, or secret token
        val rawQueueJson = devC.revocationFile.readText()
        assertFalse(rawQueueJson.contains("OwnerPass@123"))
        assertFalse(rawQueueJson.contains("@owners.dairysphere.app"))
        assertFalse(rawQueueJson.contains("9876543210"))

        // Confirm SESSION_REVOCATION_QUEUED audit event recorded
        val queuedAudits = devC.db.auditHistoryDao().observeAllAudits(50).first()
        assertTrue(queuedAudits.any { it.actionType == AuditActionType.SESSION_REVOCATION_QUEUED.name })
        assertFalse(queuedAudits.any { (it.diffSummary ?: "").contains("OwnerPass@123") })

        // Duplicate enqueue is idempotent (still 1 entry)
        devC.pendingRevStore.enqueue(
            tenantDairyId = pendingAfterLogout.first().tenantDairyId,
            ownerUid = pendingAfterLogout.first().ownerUid,
            sessionId = pendingAfterLogout.first().sessionId,
            reason = "Duplicate logout attempt",
            diagnosticCode = "SIMULATED_OFFLINE"
        )
        assertEquals(1, devC.pendingRevStore.getAllPending().size)

        // Reconnect: Device C logs back in or triggers retry; first attempt fails transiently -> logs RETRY_FAILED
        devC.gateway.revocationOutcomeOverride = CloudRevocationOutcome.Failed(
            category = CloudErrorCategory.OFFLINE_OR_TRANSIENT,
            retryable = true,
            diagnosticCode = "NET_TIMEOUT"
        )
        val failSummary = devC.pendingRevStore.processDueRevocations(
            gateway = devC.gateway,
            tenantDairyId = sessionC.tenantDairyId!!,
            ownerUid = sessionC.ownerFirebaseUid!!,
            nowMillis = System.currentTimeMillis() + 1_000L
        )
        assertEquals(1, failSummary.stillPendingCount)
        assertEquals(1, failSummary.failedEntries.size)
        assertEquals(sessionC.sessionId, failSummary.failedEntries.first().first)

        // Retry succeeds -> old Device C session revoked in cloud, queue drained, Device B still active
        devC.gateway.revocationOutcomeOverride = null
        val okSummary = devC.pendingRevStore.processDueRevocations(
            gateway = devC.gateway,
            tenantDairyId = sessionC.tenantDairyId!!,
            ownerUid = sessionC.ownerFirebaseUid!!,
            nowMillis = System.currentTimeMillis() + 120_000L
        )
        assertEquals(1, okSummary.revokedCount)
        assertTrue(devC.pendingRevStore.getAllPending().isEmpty())
        assertTrue(fakeCloud.sessions[sessionC.sessionId]?.isRevoked == true)
        assertFalse(fakeCloud.sessions[sessionB.sessionId]?.isRevoked == true)
        assertEquals(AuthSessionDecision.Authenticated, devB.ownerRepo.evaluateStartupRoute())
        assertTrue(ownerCode.isNotBlank())
    }

    @Test
    fun `retry queue survives app restart backed by the same DataStore file`() = runBlocking {
        val node = newNode("restart")
        node.pendingRevStore.enqueue(
            tenantDairyId = "dairy_own_99999",
            ownerUid = "owner_uid_99999",
            sessionId = "sess_restart_1",
            reason = "Offline logout",
            diagnosticCode = "OFFLINE",
            nowMillis = 1_700_000_000_000L
        )

        // Simulate process restart by cancelling the old DataStore scope and opening a new store on the exact same file
        node.dataStoreScope.cancel()
        kotlinx.coroutines.delay(100L)
        val restartScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        try {
            val reopenedDs = PreferenceDataStoreFactory.create(scope = restartScope) { node.revocationFile }
            val reopenedStore = PendingSessionRevocationStore(node.context, reopenedDs)

            val items = reopenedStore.getAllPending()
            assertEquals(1, items.size)
            assertEquals("sess_restart_1", items.first().sessionId)
            assertEquals("dairy_own_99999", items.first().tenantDairyId)
        } finally {
            restartScope.cancel()
        }
    }

    @Test
    fun `revoked local session is blocked from sensitive operations, cloud sync, and audited`() = runBlocking {
        val admin = newNode("admin2")
        val dev = newNode("devRevoked")
        provisionAndLoginOwner(admin, listOf(dev))

        val session = dev.sessionPrefs.getSessionState()
        assertNotNull(session.sessionId)
        // Revoke local tracked AuthSessionEntity directly (simulating remote/local revocation)
        dev.db.phase15SecurityDao().revokeSessionById(
            session.sessionId!!,
            System.currentTimeMillis(),
            "Revoked remotely"
        )

        // Every sensitive Owner operation must fail cleanly
        val custRes = dev.customerRepo.createCustomer(
            "Suresh", "9999988888", "Baramati", null, MilkType.COW, "2026-12-01", CustomerStatus.ACTIVE, null
        )
        assertEquals(CustomerResult.Failure(CustomerError.UNAUTHORIZED_ACCESS), custRes)

        val collRes = dev.collectionRepo.saveCollection(
            1L, "2026-12-01", CollectionSession.MORNING, MilkType.COW, 5.0, 4.0, 8.5
        )
        assertEquals(CollectionResult.Failure(CollectionError.UNAUTHORIZED_ACCESS), collRes)

        val payRes = dev.paymentRepo.recordPayment(
            1L, "2026-12-01", BigDecimal("100.00"), PaymentType.REGULAR_PAYMENT, PaymentMode.CASH, null, null, false
        )
        assertEquals(LedgerResult.Failure(LedgerError.UNAUTHORIZED_ACCESS), payRes)

        val advRes = dev.advanceRepo.giveAdvance(
            1L, "2026-12-01", BigDecimal("200.00"), PaymentMode.CASH, "Seed", null, null
        )
        assertEquals(LedgerResult.Failure(LedgerError.UNAUTHORIZED_ACCESS), advRes)

        val feedRes = dev.feedRepo.saveProduct(
            null, "Cattle Feed", FeedCategory.CATTLE_FEED, FeedUnit.BAGS,
            BigDecimal("1000"), BigDecimal("1200"), 10.0, 2.0, true, null, null
        )
        assertEquals(FeedResult.Failure(FeedError.UNAUTHORIZED_ACCESS), feedRes)

        val expRes = dev.financeRepo.createExpense(
            ExpenseCreateUpdateInput(
                expenseTitle = "Diesel",
                category = ExpenseCategory.VEHICLE_DIESEL,
                amount = BigDecimal("500"),
                expenseDate = "2026-12-01",
                paymentMode = PaymentMode.CASH
            )
        )
        assertTrue(expRes is FinanceResult.Failure && expRes.error == FinanceError.UNAUTHORIZED_ACCESS)

        val backupRes = dev.backupRepo.createLocalBackup(BackupType.MANUAL, null, "StrongPass!1") {}
        assertTrue(backupRes is BackupResult.Error && backupRes.error == BackupError.ACCESS_DENIED)

        val secRes = dev.securityRepo.revokeAllOtherSessions()
        assertEquals(SecurityResult.Failure(SecurityError.UNAUTHORIZED), secRes)

        // Cloud sync must also reject revoked local session and clear it
        val syncRes = dev.syncService.syncPendingQueue()
        assertTrue("Expected AuthRequired on revoked session, got $syncRes", syncRes is SyncRunResult.AuthRequired)
        assertFalse(dev.sessionPrefs.getSessionState().isLoggedIn)

        val audits = dev.db.auditHistoryDao().observeAllAudits(50).first()
        assertTrue(audits.any { it.actionType == AuditActionType.STALE_SESSION_BLOCKED.name })
    }

    @Test
    fun `stale cleared session cannot restore auth, updateSessionVersion is ignored after logout, and switching UID clears verification`() = runBlocking {
        val node = newNode("restore")
        val now = System.currentTimeMillis()
        node.db.ownerDao().insertOwner(
            OwnerEntity(
                ownerId = 1L,
                ownerName = "Owner One",
                mobileNumber = "9876543210",
                passwordHash = "hash",
                recoveryKeyHash = "rhash",
                createdAt = now,
                updatedAt = now,
                ownerCode = "OWN-00001",
                tenantDairyId = "dairy_own_00001",
                firebaseUid = "uid_one",
                accountStatus = AccountStatus.ACTIVE.name,
                sessionVersion = 2L
            )
        )
        node.sessionPrefs.startOwnerSession(
            ownerId = 1L,
            dairyId = 1L,
            nowMillis = now,
            sessionVersion = 2L,
            sessionId = "sess_one",
            tenantDairyId = "dairy_own_00001",
            ownerFirebaseUid = "uid_one",
            cloudVerifiedAtMillis = now
        )
        node.sessionPrefs.clearSession()
        // Attempt to revive logged-out session via updateSessionVersion must be a no-op
        node.sessionPrefs.updateSessionVersion(3L)
        assertFalse(node.sessionPrefs.getSessionState().isLoggedIn)
        assertEquals(AuthSessionDecision.NeedsLogin(false), node.ownerRepo.evaluateStartupRoute())

        // Switching Owner UID without cloudVerifiedAtMillis must clear previous UID's verification timestamp
        node.sessionPrefs.startOwnerSession(
            ownerId = 1L,
            dairyId = 1L,
            nowMillis = now,
            sessionVersion = 2L,
            sessionId = "sess_two",
            tenantDairyId = "dairy_own_00002",
            ownerFirebaseUid = "uid_two"
        )
        val switched = node.sessionPrefs.getSessionState()
        assertEquals(0L, switched.lastCloudVerifiedAtMillis)
        assertNull(switched.lastCloudVerifiedUid)
    }

    @Test
    fun `tenant A session cannot validate or access tenant B owner data`() = runBlocking {
        val node = newNode("tenantIso")
        val now = System.currentTimeMillis()
        node.db.ownerDao().insertOwner(
            OwnerEntity(
                ownerId = 1L,
                ownerName = "Tenant A",
                mobileNumber = "9876543210",
                passwordHash = "h",
                recoveryKeyHash = "r",
                createdAt = now,
                updatedAt = now,
                ownerCode = "OWN-00001",
                tenantDairyId = "dairy_own_00001",
                firebaseUid = "uid_a",
                accountStatus = AccountStatus.ACTIVE.name,
                sessionVersion = 1L
            )
        )
        node.db.dairyProfileDao().upsertDairyProfile(
            DairyProfileEntity(
                dairyId = 1L,
                ownerId = 1L,
                dairyName = "Dairy A",
                ownerName = "Tenant A",
                mobileNumber = "9876543210",
                address = "Main Road",
                village = "Palsavade",
                taluka = "Baramati",
                district = "Pune",
                state = "Maharashtra",
                createdAt = now,
                updatedAt = now
            )
        )
        // Session claims Tenant B while Owner record belongs to Tenant A
        node.sessionPrefs.startOwnerSession(
            ownerId = 1L,
            dairyId = 1L,
            nowMillis = now,
            sessionVersion = 1L,
            sessionId = "sess_mismatch",
            tenantDairyId = "dairy_own_00002",
            ownerFirebaseUid = "uid_a"
        )
        val check = SecurityCoordinator.validateCurrentOwnerSession(
            database = node.db,
            sessionPreferences = node.sessionPrefs,
            featureName = "tenant_test",
            recordAuditOnFailure = true
        )
        assertTrue(check is SecurityCoordinator.LocalSessionValidationResult.Invalid)
        assertEquals(
            "TENANT_DAIRY_MISMATCH",
            (check as SecurityCoordinator.LocalSessionValidationResult.Invalid).reasonCode
        )
    }

    @Test
    fun `clock skew within tolerance succeeds, excessive expiry blocks, and milk plus ledger totals remain unchanged`() = runBlocking {
        val admin = newNode("admin3")
        val dev = newNode("devValid")
        provisionAndLoginOwner(admin, listOf(dev))

        val session = dev.sessionPrefs.getSessionState()
        val tracked = dev.db.phase15SecurityDao().getSessionById(session.sessionId!!)!!
        val now = System.currentTimeMillis()
        // Moderate forward clock skew (2 min ahead, within 5-min tolerance) -> still valid
        dev.db.phase15SecurityDao().upsertSession(tracked.copy(createdAtMillis = now + 120_000L))
        assertTrue(
            SecurityCoordinator.validateCurrentOwnerSession(
                dev.db, dev.sessionPrefs, "skew_ok", recordAuditOnFailure = false, nowMillis = now
            ) is SecurityCoordinator.LocalSessionValidationResult.Valid
        )

        // Legitimate Owner creates customer + records milk collection + verifies ledger total is preserved
        val custRes = dev.customerRepo.createCustomer(
            "Mahesh", "9811122233", "Palsavade", null, MilkType.COW, "2026-12-01", CustomerStatus.ACTIVE, null
        )
        assertTrue("Expected customer creation success: $custRes", custRes is CustomerResult.Success)
        val custId = (custRes as CustomerResult.Success).data.customerId
        val collRes = dev.collectionRepo.saveCollection(
            custId, "2026-12-01", CollectionSession.MORNING, MilkType.COW, 10.0, 4.0, 8.5
        )
        assertTrue("Expected milk collection success: $collRes", collRes is CollectionResult.Success)
        val savedCollections = dev.db.milkCollectionDao().observeCollectionsForCustomer(custId).first()
        assertEquals(1, savedCollections.size)
        assertEquals(10.0, savedCollections.first().liters, 0.0001)
        val payRes = dev.paymentRepo.recordPayment(
            custId, "2026-12-01", BigDecimal("250.00"), PaymentType.REGULAR_PAYMENT, PaymentMode.CASH, null, "Cash", true
        )
        assertTrue("Expected payment success: $payRes", payRes is LedgerResult.Success)
        val txCount = dev.db.customerLedgerDao().observeTransactionsForCustomer(custId).first()
        assertEquals(1, txCount.size)
        assertEquals("250.00", txCount.first().debitAmount)

        // Strict expiry (10s past expiry) -> blocked with OWNER_SESSION_REAUTH_REQUIRED
        dev.db.phase15SecurityDao().upsertSession(tracked.copy(expiresAtMillis = now - 10_000L))
        val expiredCheck = SecurityCoordinator.validateCurrentOwnerSession(
            dev.db, dev.sessionPrefs, "skew_expired", recordAuditOnFailure = true, nowMillis = now
        )
        assertTrue(expiredCheck is SecurityCoordinator.LocalSessionValidationResult.Invalid)
        assertEquals(
            AuditActionType.OWNER_SESSION_REAUTH_REQUIRED,
            (expiredCheck as SecurityCoordinator.LocalSessionValidationResult.Invalid).auditAction
        )
    }

    @Test
    fun `Admin authentication remains completely unaffected by Owner session hardening`() = runBlocking {
        val adminNode = newNode("adminCheck")
        val login = adminNode.ownerRepo.loginUnified("ADM-001", "AdminSecret1")
        assertTrue(login is DomainResult.Success && login.data is UnifiedLoginOutcome.AdminDashboard)
        assertEquals(SessionRole.ADMIN, adminNode.sessionPrefs.getSessionState().role)
        assertEquals(AuthSessionDecision.AdminAuthenticated, adminNode.ownerRepo.evaluateStartupRoute())
    }

    @Test
    fun `duplicate audit events are suppressed inside sliding dedup window`() = runBlocking {
        val node = newNode("dedup")
        val t0 = System.currentTimeMillis()
        SecurityCoordinator.recordSecurityEventSafe(
            database = node.db,
            action = AuditActionType.SESSION_VALIDATION_FAILED,
            recordId = "same_key_1",
            recordTitle = "test",
            diffSummary = "Repeated failure",
            nowMillis = t0
        )
        SecurityCoordinator.recordSecurityEventSafe(
            database = node.db,
            action = AuditActionType.SESSION_VALIDATION_FAILED,
            recordId = "same_key_1",
            recordTitle = "test",
            diffSummary = "Repeated failure",
            nowMillis = t0 + 1_000L
        )
        val audits = node.db.auditHistoryDao().observeAllAudits(50).first()
        assertEquals(1, audits.count { it.recordId == "same_key_1" })
    }

    private fun assertNull(value: Any?) = org.junit.Assert.assertNull(value)

    private data class TestNode(
        val context: Context,
        val dataStoreScope: CoroutineScope,
        val revocationFile: File,
        val db: OmkarDairyDatabase,
        val sessionPrefs: SessionPreferences,
        val pendingRevStore: PendingSessionRevocationStore,
        val adminRepo: AdminRepositoryImpl,
        val ownerRepo: OwnerRepositoryImpl,
        val securityRepo: SecurityRepositoryImpl,
        val customerRepo: CustomerRepositoryImpl,
        val collectionRepo: MilkCollectionRepositoryImpl,
        val ledgerRepo: CustomerLedgerRepositoryImpl,
        val paymentRepo: PaymentRepositoryImpl,
        val advanceRepo: AdvanceRepositoryImpl,
        val feedRepo: AnimalFeedRepositoryImpl,
        val financeRepo: DairyFinanceRepositoryImpl,
        val backupRepo: BackupRepositoryImpl,
        val syncService: FirestoreSyncService,
        val gateway: Fake17CGateway
    )

    private class Fake17CCloud {
        val profilesByUid = linkedMapOf<String, CloudOwnerProfile>()
        val passwordsByUid = linkedMapOf<String, String>()
        val devices = linkedMapOf<String, CloudOwnerDeviceRecord>()
        val sessions = linkedMapOf<String, CloudOwnerSessionRecord>()
    }

    private class Fake17CGateway(private val cloud: Fake17CCloud) : OwnerCloudAuthGateway {
        private var signedInUid: String? = null
        var revocationOutcomeOverride: CloudRevocationOutcome? = null

        override suspend fun provisionOwnerAccount(
            profile: CloudOwnerProfile,
            initialPassword: String
        ): OwnerCloudProvisionResult {
            val uid = "uid_${profile.ownerCode.lowercase()}"
            val stored = profile.copy(ownerUid = uid)
            cloud.profilesByUid[uid] = stored
            cloud.passwordsByUid[uid] = initialPassword
            return OwnerCloudProvisionResult.Provisioned(
                firebaseUid = uid,
                authEmail = profile.authEmail,
                profile = stored
            )
        }

        override suspend fun syncOwnerProfileByAdmin(
            profile: CloudOwnerProfile,
            previousMobileNumber: String?
        ): Result<Unit> {
            cloud.profilesByUid[profile.ownerUid] = profile
            return Result.success(Unit)
        }

        override suspend fun updateOwnerStatusByAdmin(
            ownerUid: String,
            ownerCode: String,
            tenantDairyId: String,
            mobileNumber: String,
            newStatus: AccountStatus,
            reason: String?
        ): Result<Unit> {
            cloud.profilesByUid[ownerUid]?.let {
                cloud.profilesByUid[ownerUid] = it.copy(accountStatus = newStatus)
            }
            return Result.success(Unit)
        }

        override suspend fun recordAdminPasswordResetNotice(
            ownerUid: String,
            tenantDairyId: String,
            ownerEmail: String?,
            newSessionVersion: Long?
        ): Result<Unit> = Result.success(Unit)

        override suspend fun signInOwner(identifier: String, password: String): OwnerCloudSignInResult {
            val normalized = identifier.trim()
            val profile = cloud.profilesByUid.values.firstOrNull {
                it.ownerCode.equals(normalized, ignoreCase = true) ||
                    it.mobileNumber == normalized
            } ?: return OwnerCloudSignInResult.NotFound
            if (cloud.passwordsByUid[profile.ownerUid] != password) {
                return OwnerCloudSignInResult.InvalidCredentials
            }
            signedInUid = profile.ownerUid
            return OwnerCloudSignInResult.Authenticated(profile)
        }

        override suspend fun registerDeviceAndSession(
            device: CloudOwnerDeviceRecord,
            session: CloudOwnerSessionRecord
        ): Result<Unit> {
            cloud.devices[device.deviceId] = device
            cloud.sessions[session.sessionId] = session
            return Result.success(Unit)
        }

        override suspend fun revokeDeviceSession(
            tenantDairyId: String,
            ownerUid: String,
            sessionId: String,
            reason: String
        ): Result<Unit> = when (val o = revokeDeviceSessionClassified(tenantDairyId, ownerUid, sessionId, reason)) {
            CloudRevocationOutcome.Revoked, CloudRevocationOutcome.AlreadyRevoked -> Result.success(Unit)
            is CloudRevocationOutcome.Failed -> Result.failure(IllegalStateException(o.diagnosticCode))
        }

        override suspend fun revokeDeviceSessionClassified(
            tenantDairyId: String,
            ownerUid: String,
            sessionId: String,
            reason: String
        ): CloudRevocationOutcome {
            revocationOutcomeOverride?.let { return it }
            val existing = cloud.sessions[sessionId] ?: return CloudRevocationOutcome.AlreadyRevoked
            if (existing.isRevoked) return CloudRevocationOutcome.AlreadyRevoked
            cloud.sessions[sessionId] = existing.copy(
                isRevoked = true,
                revokedAtMillis = System.currentTimeMillis(),
                revokedReason = reason
            )
            return CloudRevocationOutcome.Revoked
        }

        override suspend fun updateDeviceTrust(
            tenantDairyId: String,
            deviceId: String,
            trusted: Boolean
        ): Result<Unit> = Result.success(Unit)

        override suspend fun fetchDevices(tenantDairyId: String): List<CloudOwnerDeviceRecord> =
            cloud.devices.values.filter { it.tenantDairyId == tenantDairyId }

        override suspend fun fetchSessions(tenantDairyId: String): List<CloudOwnerSessionRecord> =
            cloud.sessions.values.filter { it.tenantDairyId == tenantDairyId }

        override suspend fun checkOwnerAndSessionStatus(
            ownerUid: String,
            tenantDairyId: String,
            sessionId: String?,
            localSessionVersion: Long?
        ): OwnerCloudStatusCheck {
            val profile = cloud.profilesByUid[ownerUid] ?: return OwnerCloudStatusCheck.NotFound
            if (profile.accountStatus != AccountStatus.ACTIVE) {
                return OwnerCloudStatusCheck.Blocked(profile.accountStatus)
            }
            if (localSessionVersion != null && localSessionVersion > 0L && profile.sessionVersion > localSessionVersion) {
                return OwnerCloudStatusCheck.SessionVersionStale(profile.sessionVersion, localSessionVersion)
            }
            val revoked = sessionId != null && cloud.sessions[sessionId]?.isRevoked == true
            return if (revoked) OwnerCloudStatusCheck.SessionRevoked
            else OwnerCloudStatusCheck.Active(profile, isCurrentSessionRevoked = false)
        }

        override suspend fun signOutOwner() {
            signedInUid = null
        }

        override fun currentOwnerFirebaseUid(): String? = signedInUid

        override fun isConfigured(): Boolean = true
    }

    private class Fake17CTransport : TenantCloudSyncTransport {
        override suspend fun pushRecord(request: TenantPushRequest): TenantPushResult = TenantPushResult.Committed
        override suspend fun pullRecords(
            tenantDairyId: String,
            sinceUpdatedAtMillis: Long
        ): Result<List<RemoteTenantRecord>> = Result.success(emptyList())
    }
}

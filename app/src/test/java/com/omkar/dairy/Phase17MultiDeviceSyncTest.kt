package com.omkar.dairy

import android.content.Context
import android.content.ContextWrapper
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.omkar.dairy.data.backup.BackupPreferences
import com.omkar.dairy.data.backup.FirebaseBackupService
import com.omkar.dairy.data.entity.CustomerEntity
import com.omkar.dairy.data.entity.DairyExpenseEntity
import com.omkar.dairy.data.local.KeystoreCryptoManager
import com.omkar.dairy.data.local.OmkarDairyDatabase
import com.omkar.dairy.data.local.OWNER_OFFLINE_GRACE_MILLIS
import com.omkar.dairy.data.local.SessionPreferences
import com.omkar.dairy.data.owner.CloudErrorCategory
import com.omkar.dairy.data.owner.CloudOwnerDeviceRecord
import com.omkar.dairy.data.owner.CloudOwnerProfile
import com.omkar.dairy.data.owner.CloudOwnerSessionRecord
import com.omkar.dairy.data.owner.CloudRevocationOutcome
import com.omkar.dairy.data.owner.OwnerCloudAuthGateway
import com.omkar.dairy.data.owner.OwnerCloudIdentifierUtil
import com.omkar.dairy.data.owner.OwnerCloudProvisionResult
import com.omkar.dairy.data.owner.OwnerCloudSignInResult
import com.omkar.dairy.data.owner.OwnerCloudStatusCheck
import com.omkar.dairy.data.owner.PendingSessionRevocationStore
import com.omkar.dairy.data.repository.AdminRepositoryImpl
import com.omkar.dairy.data.repository.OwnerRepositoryImpl
import com.omkar.dairy.data.repository.SecurityRepositoryImpl
import com.omkar.dairy.data.security.SecurityCoordinator
import com.omkar.dairy.data.sync.FirestoreSyncService
import com.omkar.dairy.data.sync.RemoteTenantRecord
import com.omkar.dairy.data.sync.SyncPreferences
import com.omkar.dairy.data.sync.SyncQueueEnqueuer
import com.omkar.dairy.data.sync.TenantCloudSyncTransport
import com.omkar.dairy.data.sync.TenantPushRequest
import com.omkar.dairy.data.sync.TenantPushResult
import com.omkar.dairy.data.sync.TenantRecordApplier
import com.omkar.dairy.domain.model.AccountStatus
import com.omkar.dairy.domain.model.AuthError
import com.omkar.dairy.domain.model.AuthSessionDecision
import com.omkar.dairy.domain.model.DomainResult
import com.omkar.dairy.domain.model.OwnerRegistrationRequest
import com.omkar.dairy.domain.model.OwnerUpdateRequest
import com.omkar.dairy.domain.model.SecurityResult
import com.omkar.dairy.domain.model.SessionRole
import com.omkar.dairy.domain.model.SubscriptionPaymentStatus
import com.omkar.dairy.domain.model.SubscriptionPlanType
import com.omkar.dairy.domain.model.SyncEntityType
import com.omkar.dairy.domain.model.SyncRecordStatus
import com.omkar.dairy.domain.model.SyncRunResult
import com.omkar.dairy.domain.model.UnifiedLoginOutcome
import com.omkar.dairy.utils.ConnectivityMonitor
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.json.JSONArray
import org.json.JSONObject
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetworkCapabilities
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase17MultiDeviceSyncTest {

    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var baseContext: Context
    private lateinit var tempRoot: File
    private lateinit var fakeCloud: FakeSharedOwnerCloud
    private lateinit var fakeTransport: FakeTenantCloudTransport
    private val activeDbs = mutableListOf<OmkarDairyDatabase>()

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        baseContext = ApplicationProvider.getApplicationContext()
        tempRoot = File(baseContext.cacheDir, "phase17_${UUID.randomUUID().toString().take(8)}").apply {
            mkdirs()
        }
        fakeCloud = FakeSharedOwnerCloud()
        fakeTransport = FakeTenantCloudTransport()
        setOnline(baseContext, true)
    }

    @After
    fun tearDown() {
        activeDbs.forEach { runCatching { it.close() } }
        activeDbs.clear()
        tempRoot.deleteRecursively()
        Dispatchers.resetMain()
    }

    private fun newDeviceNode(label: String): DeviceNode {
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
        val sessionDs = PreferenceDataStoreFactory.create(scope = dsScope) {
            File(dir, "session.preferences_pb")
        }
        val syncDs = PreferenceDataStoreFactory.create(scope = dsScope) {
            File(dir, "sync.preferences_pb")
        }
        val revDs = PreferenceDataStoreFactory.create(scope = dsScope) {
            File(dir, "pending_revocations.preferences_pb")
        }
        val sessionPrefs = SessionPreferences(isolatedCtx, crypto, sessionDs)
        val syncPrefs = SyncPreferences(isolatedCtx, syncDs)
        val pendingRevocationStore = PendingSessionRevocationStore(isolatedCtx, revDs)
        val backupPrefs = BackupPreferences(isolatedCtx, crypto, sessionPrefs)
        val connectivity = ConnectivityMonitor(baseContext)
        val adminVerifier = TestAdminCloudAuthVerifier().apply {
            loginCredentialsHandler = { userId, password ->
                if (userId.equals("ADM-001", ignoreCase = true) && password == "AdminSecret1") {
                    com.omkar.dairy.data.admin.AdminCredentialLoginResult.Verified(
                        com.omkar.dairy.data.admin.AdminCloudIdentity(
                            uid = com.omkar.dairy.data.admin.FirebaseAdminCloudAuthVerifier.EXISTING_GLOBAL_ADMIN_UID,
                            email = "omkarjankar0102@gmail.com",
                            adminName = "Global Admin",
                            mobileNumber = "8623010275",
                            adminCode = "ADM-001"
                        )
                    )
                } else {
                    com.omkar.dairy.data.admin.AdminCredentialLoginResult.InvalidCredentials
                }
            }
        }
        val gateway = FakeGatewayHandle(fakeCloud)
        val adminRepo = AdminRepositoryImpl(
            database = db,
            sessionPreferences = sessionPrefs,
            context = isolatedCtx,
            adminCloudAuthVerifier = adminVerifier,
            ownerCloudAuthGateway = gateway
        )
        val ownerRepo = OwnerRepositoryImpl(
            database = db,
            sessionPreferences = sessionPrefs,
            adminCloudAuthVerifier = adminVerifier,
            context = isolatedCtx,
            ownerCloudAuthGateway = gateway,
            pendingRevocationStore = pendingRevocationStore
        )
        val securityRepo = SecurityRepositoryImpl(
            database = db,
            sessionPreferences = sessionPrefs,
            backupPreferences = backupPrefs,
            firebaseBackupService = FirebaseBackupService(baseContext),
            ownerCloudAuthGateway = gateway,
            pendingRevocationStore = pendingRevocationStore
        )
        val syncService = FirestoreSyncService(
            context = isolatedCtx,
            database = db,
            syncPreferences = syncPrefs,
            connectivityMonitor = connectivity,
            sessionPreferences = sessionPrefs,
            ownerCloudAuthGateway = gateway,
            tenantTransport = fakeTransport,
            pendingRevocationStore = pendingRevocationStore
        )
        return DeviceNode(
            label = label,
            context = isolatedCtx,
            database = db,
            sessionPrefs = sessionPrefs,
            syncPrefs = syncPrefs,
            pendingRevocationStore = pendingRevocationStore,
            adminRepo = adminRepo,
            ownerRepo = ownerRepo,
            securityRepo = securityRepo,
            syncService = syncService,
            gateway = gateway
        )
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

    private fun sampleOwnerRequest(
        name: String = "Ramesh Patil",
        mobile: String = "9876543210",
        dairyName: String = "Omkar Dairy",
        password: String = "OwnerPass@123",
        status: AccountStatus = AccountStatus.ACTIVE
    ) = OwnerRegistrationRequest(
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
        dairyCode = "OD01",
        dairyContactNumber = mobile,
        password = password,
        initialStatus = status,
        planType = SubscriptionPlanType.MONTHLY,
        validFrom = "2026-12-01",
        validTill = "2027-12-01",
        paymentStatus = SubscriptionPaymentStatus.PAID
    )

    @Test
    fun `admin email is rejected by owner cloud auth and never touches admin login`() = runBlocking {
        assertTrue(OwnerCloudIdentifierUtil.isAdminEmailLike("omkarjankar0102@gmail.com"))
        assertFalse(OwnerCloudIdentifierUtil.isAdminEmailLike("own-00001@owners.dairysphere.app"))
        assertFalse(OwnerCloudIdentifierUtil.isAdminEmailLike("OWN-00001"))

        val device = newDeviceNode("admin_check")
        val signInRes = device.gateway.signInOwner("omkarjankar0102@gmail.com", "AdminSecret1")
        assertEquals(OwnerCloudSignInResult.NotFound, signInRes)
        assertEquals(0, fakeCloud.signInAttempts)
    }

    @Test
    fun `admin creates owner keeping admin session and cloud profile has zero passwords`() = runBlocking {
        val deviceA = newDeviceNode("deviceA")
        TestAdminSeeder.seedAndLoginGlobalAdmin(
            deviceA.database,
            deviceA.sessionPrefs,
            "Global Admin",
            "8623010275",
            "omkarjankar0102@gmail.com",
            "AdminSecret1"
        )
        val created = deviceA.adminRepo.registerOwner(sampleOwnerRequest())
        assertTrue("Expected success but got $created", created is DomainResult.Success)
        val fullRecord = (created as DomainResult.Success).data

        // Admin session stays intact after provisioning an Owner
        val adminSession = deviceA.sessionPrefs.getSessionState()
        assertTrue(adminSession.isLoggedIn)
        assertEquals(SessionRole.ADMIN, adminSession.role)

        // Verify cloud profile is mapped properly with no password/hash fields
        val storedProfile = fakeCloud.profilesByUid.values.single()
        assertEquals(fullRecord.owner.ownerCode, storedProfile.ownerCode)
        assertEquals(fullRecord.owner.tenantDairyId, storedProfile.tenantDairyId)
        assertTrue(storedProfile.authEmail.endsWith("@owners.dairysphere.app"))
        assertFalse(storedProfile.toString().contains("OwnerPass@123"))
        assertFalse(storedProfile.toString().contains("passwordHash", ignoreCase = true))

        val localOwner = deviceA.database.ownerDao().getOwnerById(fullRecord.owner.ownerId)
        assertNotNull(localOwner?.firebaseUid)
        assertEquals(storedProfile.ownerUid, localOwner?.firebaseUid)
        assertEquals(storedProfile.authEmail, localOwner?.authEmail)
    }

    @Test
    fun `simultaneous multi device login and single device logout and revocation`() = runBlocking {
        val deviceA = newDeviceNode("devA")
        val deviceB = newDeviceNode("devB")

        TestAdminSeeder.seedAndLoginGlobalAdmin(
            deviceA.database,
            deviceA.sessionPrefs,
            "Global Admin",
            "8623010275",
            "omkarjankar0102@gmail.com",
            "AdminSecret1"
        )
        val ownerRes = deviceA.adminRepo.registerOwner(sampleOwnerRequest()) as DomainResult.Success
        val ownerCode = ownerRes.data.owner.ownerCode
        deviceA.adminRepo.logoutAdmin()

        // Login on Device A using ownerCode
        val loginA = deviceA.ownerRepo.loginUnified(ownerCode, "OwnerPass@123")
        assertTrue("Device A login failed: $loginA", loginA is DomainResult.Success)
        assertTrue((loginA as DomainResult.Success).data is UnifiedLoginOutcome.OwnerDashboard)
        val sessionA = deviceA.sessionPrefs.getSessionState()
        assertTrue(sessionA.isLoggedIn)
        assertEquals(SessionRole.OWNER, sessionA.role)
        assertNotNull(sessionA.tenantDairyId)
        assertNotNull(sessionA.ownerFirebaseUid)

        // Fresh install Device B logs in simultaneously using mobileNumber
        val loginB = deviceB.ownerRepo.loginUnified("9876543210", "OwnerPass@123")
        assertTrue("Device B login failed: $loginB", loginB is DomainResult.Success)
        val sessionB = deviceB.sessionPrefs.getSessionState()
        assertTrue(sessionB.isLoggedIn)
        assertEquals(sessionA.tenantDairyId, sessionB.tenantDairyId)
        assertEquals(sessionA.ownerFirebaseUid, sessionB.ownerFirebaseUid)
        assertTrue(sessionA.sessionId != sessionB.sessionId)
        assertTrue(sessionA.deviceId != sessionB.deviceId)

        // Re-login on Device B must NOT duplicate local Owner row
        deviceB.ownerRepo.logout()
        val reloginB = deviceB.ownerRepo.loginUnified(ownerCode, "OwnerPass@123")
        assertTrue(reloginB is DomainResult.Success)
        assertEquals(1, deviceB.database.ownerDao().getOwnerCount())

        val activeSessionB = deviceB.sessionPrefs.getSessionState()
        // Re-login Device A so both A and B are active simultaneously
        assertTrue(deviceA.ownerRepo.loginUnified(ownerCode, "OwnerPass@123") is DomainResult.Success)
        val activeSessionA = deviceA.sessionPrefs.getSessionState()

        // Logout Device A -> must revoke ONLY Device A's session; Device B stays active
        deviceA.ownerRepo.logout()
        assertFalse(deviceA.sessionPrefs.getSessionState().isLoggedIn)
        assertTrue(fakeCloud.sessions[activeSessionA.sessionId]?.isRevoked == true)
        assertFalse(fakeCloud.sessions[activeSessionB.sessionId]?.isRevoked == true)
        assertEquals(AuthSessionDecision.Authenticated, deviceB.ownerRepo.evaluateStartupRoute())

        // Re-login Device A, sync Device B -> Device B sees Device A's session and revokes it remotely
        assertTrue(deviceA.ownerRepo.loginUnified(ownerCode, "OwnerPass@123") is DomainResult.Success)
        val newSessionAId = deviceA.sessionPrefs.getSessionState().sessionId!!
        val syncB = deviceB.syncService.syncPendingQueue()
        assertTrue(syncB is SyncRunResult.Completed)

        val revokeRes = deviceB.securityRepo.revokeSession(newSessionAId)
        assertTrue("Expected revoke success but got $revokeRes", revokeRes is SecurityResult.Success)
        assertTrue(fakeCloud.sessions[newSessionAId]?.isRevoked == true)
        // Device B remains logged in
        assertTrue(deviceB.sessionPrefs.getSessionState().isLoggedIn)
        // Device A is logged out when checking startup route / syncing
        assertTrue(deviceA.ownerRepo.evaluateStartupRoute() is AuthSessionDecision.NeedsLogin)
        assertFalse(deviceA.sessionPrefs.getSessionState().isLoggedIn)
    }

    @Test
    fun `inactive and suspended owners are blocked on login and revoked during sync`() = runBlocking {
        val deviceA = newDeviceNode("statusA")
        val deviceB = newDeviceNode("statusB")

        TestAdminSeeder.seedAndLoginGlobalAdmin(
            deviceA.database,
            deviceA.sessionPrefs,
            "Global Admin",
            "8623010275",
            "omkarjankar0102@gmail.com",
            "AdminSecret1"
        )
        val reg = deviceA.adminRepo.registerOwner(sampleOwnerRequest(mobile = "9111122222")) as DomainResult.Success
        val owner = reg.data.owner
        deviceA.adminRepo.logoutAdmin()

        assertTrue(deviceB.ownerRepo.loginUnified(owner.ownerCode, "OwnerPass@123") is DomainResult.Success)

        // Suspend in cloud
        fakeCloud.setStatus(owner.ownerCode, AccountStatus.SUSPENDED)
        // Fresh login must fail with ACCOUNT_SUSPENDED
        val blockedLogin = deviceA.ownerRepo.loginUnified(owner.ownerCode, "OwnerPass@123")
        assertTrue(blockedLogin is DomainResult.Failure)
        assertEquals(AuthError.ACCOUNT_SUSPENDED, (blockedLogin as DomainResult.Failure).error)

        // Existing session on Device B must be cleared on sync
        val syncB = deviceB.syncService.syncPendingQueue()
        assertTrue(syncB is SyncRunResult.AuthRequired)
        assertFalse(deviceB.sessionPrefs.getSessionState().isLoggedIn)

        // Inactive status also blocked on login
        fakeCloud.setStatus(owner.ownerCode, AccountStatus.INACTIVE)
        val inactiveLogin = deviceA.ownerRepo.loginUnified(owner.ownerCode, "OwnerPass@123")
        assertTrue(inactiveLogin is DomainResult.Failure)
        assertEquals(AuthError.ACCOUNT_INACTIVE, (inactiveLogin as DomainResult.Failure).error)
    }

    @Test
    fun `bidirectional sync covers all 18 entity types without duplicates`() = runBlocking {
        val deviceA = newDeviceNode("syncA")
        val deviceB = newDeviceNode("syncB")

        TestAdminSeeder.seedAndLoginGlobalAdmin(
            deviceA.database,
            deviceA.sessionPrefs,
            "Global Admin",
            "8623010275",
            "omkarjankar0102@gmail.com",
            "AdminSecret1"
        )
        val reg = deviceA.adminRepo.registerOwner(sampleOwnerRequest(mobile = "9222233333")) as DomainResult.Success
        val ownerCode = reg.data.owner.ownerCode
        val tenantId = reg.data.owner.tenantDairyId
        deviceA.adminRepo.logoutAdmin()

        assertTrue(deviceA.ownerRepo.loginUnified(ownerCode, "OwnerPass@123") is DomainResult.Success)
        assertTrue(deviceB.ownerRepo.loginUnified(ownerCode, "OwnerPass@123") is DomainResult.Success)
        val ownerUid = deviceA.sessionPrefs.getSessionState().ownerFirebaseUid!!

        val now = System.currentTimeMillis()
        // Seed all 18 entity types into cloud from "Device A"
        val seedRecords = listOf(
            remoteRec(tenantId, ownerUid, SyncEntityType.DAIRY_PROFILE, "PROF-1", now, JSONObject().apply {
                put("dairyName", "Synced Dairy")
                put("ownerName", "Ramesh Patil")
                put("mobileNumber", "9222233333")
                put("village", "Baramati")
                put("updatedAt", now)
            }, version = 2),
            remoteRec(tenantId, ownerUid, SyncEntityType.APP_SETTINGS, "SET-1", now + 1, JSONObject().apply {
                put("selectedLanguage", "mr")
                put("themeMode", "DARK")
                put("updatedAt", now + 1)
            }, version = 2),
            remoteRec(tenantId, ownerUid, SyncEntityType.CUSTOMER, "CUST-UUID-1", now + 2, JSONObject().apply {
                put("customerCode", "CUST-00001")
                put("customerName", "Suresh Shinde")
                put("mobileNumber", "9800011111")
                put("normalizedMobileNumber", "9800011111")
                put("village", "Palsavade")
                put("milkType", "COW")
                put("accountStartDate", "2026-12-01")
                put("status", "ACTIVE")
                put("updatedAt", now + 2)
            }),
            remoteRec(tenantId, ownerUid, SyncEntityType.RATE_CHART, "RC-UUID-1", now + 3, JSONObject().apply {
                put("chartName", "Cow Chart Dec")
                put("milkType", "COW")
                put("chartVersion", 1)
                put("effectiveFrom", "2026-12-01")
                put("status", "ACTIVE")
                put("updatedAt", now + 3)
            }),
            remoteRec(tenantId, ownerUid, SyncEntityType.RATE_ENTRY, "RE-UUID-1", now + 4, JSONObject().apply {
                put("rateChartSyncUuid", "RC-UUID-1")
                put("milkType", "COW")
                put("entryMode", "EXACT")
                put("fatValue", "4.0")
                put("snfValue", "8.5")
                put("ratePerLiter", "42.00")
                put("effectiveFrom", "2026-12-01")
                put("updatedAt", now + 4)
            }),
            remoteRec(tenantId, ownerUid, SyncEntityType.MILK_COLLECTION, "MC-UUID-1", now + 5, JSONObject().apply {
                put("customerSyncUuid", "CUST-UUID-1")
                put("customerCodeSnapshot", "CUST-00001")
                put("customerNameSnapshot", "Suresh Shinde")
                put("mobileNumberSnapshot", "9800011111")
                put("collectionDate", "2026-12-10")
                put("session", "MORNING")
                put("milkType", "COW")
                put("liters", 12.5)
                put("fat", 4.0)
                put("snf", 8.5)
                put("ratePerLiter", "42.00")
                put("totalAmount", "525.00")
                put("rateStatus", "CALCULATED")
                put("modifiedAt", now + 5)
            }),
            remoteRec(tenantId, ownerUid, SyncEntityType.LEDGER_TRANSACTION, "LT-UUID-1", now + 6, JSONObject().apply {
                put("customerSyncUuid", "CUST-UUID-1")
                put("transactionDate", "2026-12-10")
                put("transactionType", "MILK_COLLECTION_CREDIT")
                put("creditAmount", "525.00")
                put("debitAmount", "0.00")
                put("description", "Morning milk")
                put("sourceType", "MILK_COLLECTION")
                put("sourceSyncUuid", "MC-UUID-1")
                put("status", "POSTED")
                put("updatedAt", now + 6)
            }),
            remoteRec(tenantId, ownerUid, SyncEntityType.ADVANCE, "ADV-UUID-1", now + 7, JSONObject().apply {
                put("customerSyncUuid", "CUST-UUID-1")
                put("advanceDate", "2026-12-05")
                put("originalAmount", "1000.00")
                put("remainingAmount", "800.00")
                put("paymentMode", "CASH")
                put("status", "ACTIVE")
                put("updatedAt", now + 7)
            }),
            remoteRec(tenantId, ownerUid, SyncEntityType.ADVANCE_ADJUSTMENT, "ADVADJ-UUID-1", now + 8, JSONObject().apply {
                put("customerSyncUuid", "CUST-UUID-1")
                put("advanceSyncUuid", "ADV-UUID-1")
                put("adjustmentDate", "2026-12-10")
                put("adjustmentAmount", "200.00")
                put("adjustmentKind", "BILL_ADJUSTMENT")
            }),
            remoteRec(tenantId, ownerUid, SyncEntityType.RECEIPT, "RCP-UUID-1", now + 9, JSONObject().apply {
                put("customerSyncUuid", "CUST-UUID-1")
                put("receiptNumber", "RCP-00001")
                put("receiptType", "MILK_COLLECTION")
                put("amountText", "525.00")
                put("fileName", "RCP-00001.pdf")
                put("status", "GENERATED")
                put("generatedAt", now + 9)
            }),
            remoteRec(tenantId, ownerUid, SyncEntityType.SALARY_SLIP, "SLIP-UUID-1", now + 10, JSONObject().apply {
                put("customerSyncUuid", "CUST-UUID-1")
                put("slipNumber", "SLIP-00001")
                put("periodStartDate", "2026-12-01")
                put("periodEndDate", "2026-12-10")
                put("milkType", "COW")
                put("totalEntries", 1)
                put("totalLiters", 12.5)
                put("milkAmountText", "525.00")
                put("netPayableText", "525.00")
                put("updatedAt", now + 10)
            }),
            remoteRec(tenantId, ownerUid, SyncEntityType.FEED_PRODUCT, "FP-UUID-1", now + 11, JSONObject().apply {
                put("productCode", "FEED-001")
                put("productName", "Sugras 50kg")
                put("normalizedName", "sugras 50kg")
                put("category", "CATTLE_FEED")
                put("unit", "BAG")
                put("purchasePrice", "1100.00")
                put("sellingPrice", "1250.00")
                put("stockQuantity", 20.0)
                put("updatedAt", now + 11)
            }),
            remoteRec(tenantId, ownerUid, SyncEntityType.FEED_PURCHASE, "FPUR-UUID-1", now + 12, JSONObject().apply {
                put("purchaseNumber", "PUR-001")
                put("purchaseDate", "2026-12-02")
                put("supplierName", "Kisan Traders")
                put("totalAmount", "11000.00")
                put("paidAmount", "11000.00")
                put("pendingAmount", "0.00")
                put("items", JSONArray().put(JSONObject().apply {
                    put("productSyncUuid", "FP-UUID-1")
                    put("productCode", "FEED-001")
                    put("productNameSnapshot", "Sugras 50kg")
                    put("unitSnapshot", "BAG")
                    put("quantity", 10.0)
                    put("unitCost", "1100.00")
                    put("lineTotal", "11000.00")
                }))
                put("updatedAt", now + 12)
            }),
            remoteRec(tenantId, ownerUid, SyncEntityType.FEED_ORDER, "FORD-UUID-1", now + 13, JSONObject().apply {
                put("orderNumber", "ORD-001")
                put("customerSyncUuid", "CUST-UUID-1")
                put("customerCodeSnapshot", "CUST-00001")
                put("customerNameSnapshot", "Suresh Shinde")
                put("saleDate", "2026-12-08")
                put("totalAmount", "1250.00")
                put("pendingDueAmount", "250.00")
                put("items", JSONArray().put(JSONObject().apply {
                    put("productSyncUuid", "FP-UUID-1")
                    put("productCode", "FEED-001")
                    put("productNameSnapshot", "Sugras 50kg")
                    put("unitSnapshot", "BAG")
                    put("quantity", 1.0)
                    put("unitPrice", "1250.00")
                    put("lineTotal", "1250.00")
                }))
                put("updatedAt", now + 13)
            }),
            remoteRec(tenantId, ownerUid, SyncEntityType.FEED_PAYMENT, "FPAY-UUID-1", now + 14, JSONObject().apply {
                put("paymentNumber", "PAY-001")
                put("customerSyncUuid", "CUST-UUID-1")
                put("customerCodeSnapshot", "CUST-00001")
                put("customerNameSnapshot", "Suresh Shinde")
                put("paymentDate", "2026-12-09")
                put("amount", "1000.00")
                put("updatedAt", now + 14)
            }),
            remoteRec(tenantId, ownerUid, SyncEntityType.FEED_STOCK_MOVEMENT, "FMOV-UUID-1", now + 15, JSONObject().apply {
                put("productSyncUuid", "FP-UUID-1")
                put("productCode", "FEED-001")
                put("movementType", "PURCHASE_IN")
                put("quantityDelta", 10.0)
                put("stockAfter", 20.0)
                put("movementDate", "2026-12-02")
                put("createdAt", now + 15)
            }),
            remoteRec(tenantId, ownerUid, SyncEntityType.DAIRY_EXPENSE, "EXP-UUID-1", now + 16, JSONObject().apply {
                put("expenseNumber", "EXP-001")
                put("expenseDate", "2026-12-10")
                put("category", "ELECTRICITY")
                put("title", "Chiller Bill")
                put("amount", "2400.00")
                put("paymentMode", "UPI")
                put("paymentStatus", "PAID")
                put("updatedAt", now + 16)
            }),
            remoteRec(tenantId, ownerUid, SyncEntityType.DAIRY_INCOME, "INC-UUID-1", now + 17, JSONObject().apply {
                put("incomeNumber", "INC-001")
                put("incomeTitle", "Bulk Sale")
                put("incomeCategory", "MILK_SALE")
                put("amount", "8500.00")
                put("incomeDate", "2026-12-10")
                put("paymentMode", "BANK_TRANSFER")
                put("transactionStatus", "POSTED")
                put("updatedAt", now + 17)
            })
        )
        fakeTransport.seed(seedRecords)

        // Device B pulls all 18 entity types
        val firstPull = deviceB.syncService.syncPendingQueue()
        assertTrue(firstPull is SyncRunResult.Completed)
        assertEquals(18, (firstPull as SyncRunResult.Completed).syncedCount)

        val bSyncDao = deviceB.database.tenantSyncDao()
        assertNotNull(bSyncDao.getCustomerBySyncUuid("CUST-UUID-1"))
        assertNotNull(bSyncDao.getRateChartBySyncUuid("RC-UUID-1"))
        assertNotNull(bSyncDao.getRateEntryBySyncUuid("RE-UUID-1"))
        assertNotNull(bSyncDao.getMilkCollectionBySyncUuid("MC-UUID-1"))
        assertNotNull(bSyncDao.getLedgerTxBySyncUuid("LT-UUID-1"))
        assertNotNull(bSyncDao.getAdvanceBySyncUuid("ADV-UUID-1"))
        assertNotNull(bSyncDao.getAdvanceAdjustmentBySyncUuid("ADVADJ-UUID-1"))
        assertNotNull(bSyncDao.getReceiptByKey("RCP-UUID-1", "RCP-00001"))
        assertNotNull(bSyncDao.getSalarySlipByKey("SLIP-UUID-1", deviceB.sessionPrefs.getSessionState().ownerId!!, deviceB.sessionPrefs.getSessionState().dairyId!!, "SLIP-00001"))
        assertNotNull(bSyncDao.getFeedProductByKey("FP-UUID-1", deviceB.sessionPrefs.getSessionState().ownerId!!, "FEED-001"))
        assertNotNull(bSyncDao.getFeedPurchaseByKey("FPUR-UUID-1", deviceB.sessionPrefs.getSessionState().ownerId!!, "PUR-001"))
        assertNotNull(bSyncDao.getFeedOrderByKey("FORD-UUID-1", deviceB.sessionPrefs.getSessionState().ownerId!!, "ORD-001"))
        assertNotNull(bSyncDao.getFeedPaymentByKey("FPAY-UUID-1", deviceB.sessionPrefs.getSessionState().ownerId!!, "PAY-001"))
        assertNotNull(bSyncDao.getFeedMovementBySyncUuid("FMOV-UUID-1"))
        assertNotNull(bSyncDao.getDairyExpenseByKey("EXP-UUID-1", deviceB.sessionPrefs.getSessionState().ownerId!!, "EXP-001"))
        assertNotNull(bSyncDao.getDairyIncomeByKey("INC-UUID-1", deviceB.sessionPrefs.getSessionState().ownerId!!, "INC-001"))
        assertEquals("DARK", bSyncDao.getAppSettings()?.themeMode)

        // Repeated full pull must create zero duplicates
        deviceB.syncPrefs.setLastPulledAt(tenantId, 0L)
        val secondPull = deviceB.syncService.syncPendingQueue()
        assertEquals(0, (secondPull as SyncRunResult.Completed).syncedCount)
        assertEquals(1, deviceB.database.customerDao().countCustomersForOwner(deviceB.sessionPrefs.getSessionState().ownerId!!))

        // Device B creates an expense offline, then goes online and pushes -> Device A pulls it (B -> A)
        setOnline(baseContext, false)
        val bSession = deviceB.sessionPrefs.getSessionState()
        val expId = deviceB.database.tenantSyncDao().insertDairyExpense(
            DairyExpenseEntity(
                expenseId = 0L,
                expenseDate = "2026-12-11",
                category = "TRANSPORT",
                title = "Diesel",
                amount = "950.00",
                paymentMode = "CASH",
                createdAt = now + 100,
                updatedAt = now + 100,
                ownerId = bSession.ownerId!!,
                dairyId = bSession.dairyId!!,
                expenseNumber = "EXP-002",
                paymentStatus = "PAID",
                recordVersion = 1,
                syncStatus = SyncRecordStatus.PENDING.name,
                syncUuid = "EXP-UUID-B2"
            )
        )
        val expEntity = deviceB.database.tenantSyncDao().getDairyExpenseById(expId)!!
        SyncQueueEnqueuer.enqueueDairyExpense(deviceB.database, expEntity, "CREATE", now + 100)

        val offlineRun = deviceB.syncService.syncPendingQueue()
        assertTrue(offlineRun is SyncRunResult.Completed)
        assertEquals(0, (offlineRun as SyncRunResult.Completed).syncedCount)
        assertNotNull((offlineRun).skippedReason)

        // Reconnect and sync B -> Cloud -> A
        setOnline(baseContext, true)
        val pushB = deviceB.syncService.syncPendingQueue()
        assertTrue(pushB is SyncRunResult.Completed)
        assertEquals(1, (pushB as SyncRunResult.Completed).syncedCount)

        val pullA = deviceA.syncService.syncPendingQueue()
        assertTrue(pullA is SyncRunResult.Completed)
        val pulledExpOnA = deviceA.database.tenantSyncDao()
            .getDairyExpenseByKey("EXP-UUID-B2", deviceA.sessionPrefs.getSessionState().ownerId!!, "EXP-002")
        assertNotNull(pulledExpOnA)
        assertEquals("Diesel", pulledExpOnA?.title)
        assertEquals("950.00", pulledExpOnA?.amount)
    }

    @Test
    fun `conflict protection and strict cross tenant isolation`() = runBlocking {
        val deviceA = newDeviceNode("conflictA")
        TestAdminSeeder.seedAndLoginGlobalAdmin(
            deviceA.database,
            deviceA.sessionPrefs,
            "Global Admin",
            "8623010275",
            "omkarjankar0102@gmail.com",
            "AdminSecret1"
        )
        val reg = deviceA.adminRepo.registerOwner(sampleOwnerRequest(mobile = "9333344444")) as DomainResult.Success
        val owner = reg.data.owner
        deviceA.adminRepo.logoutAdmin()
        assertTrue(deviceA.ownerRepo.loginUnified(owner.ownerCode, "OwnerPass@123") is DomainResult.Success)
        val session = deviceA.sessionPrefs.getSessionState()

        // Local customer with unsynced PENDING edit at version 1
        val localCustId = deviceA.database.tenantSyncDao().insertCustomer(
            CustomerEntity(
                customerId = 0L,
                customerCode = "CUST-00010",
                customerName = "Local Offline Edit",
                mobileNumber = "9700000001",
                normalizedMobileNumber = "9700000001",
                village = "Pune",
                milkType = "COW",
                accountStartDate = "2026-12-01",
                status = "ACTIVE",
                createdAt = 1000L,
                updatedAt = 1000L,
                recordVersion = 1,
                syncStatus = SyncRecordStatus.PENDING.name,
                syncUuid = "CUST-CONFLICT-1",
                ownerId = session.ownerId!!,
                dairyId = session.dairyId!!
            )
        )

        val applier = TenantRecordApplier(deviceA.database)
        val remoteSameTenantNewer = remoteRec(
            tenantId = owner.tenantDairyId,
            ownerUid = session.ownerFirebaseUid!!,
            entityType = SyncEntityType.CUSTOMER,
            syncUuid = "CUST-CONFLICT-1",
            ts = 2000L,
            payload = JSONObject().apply {
                put("customerCode", "CUST-00010")
                put("customerName", "Remote Overwrite Attempt")
                put("mobileNumber", "9700000001")
                put("normalizedMobileNumber", "9700000001")
                put("village", "Mumbai")
                put("milkType", "COW")
                put("accountStartDate", "2026-12-01")
                put("status", "ACTIVE")
                put("updatedAt", 2000L)
            },
            version = 2
        )
        val foreignTenantRecord = remoteRec(
            tenantId = "DRY-OTHER-999",
            ownerUid = "other-uid",
            entityType = SyncEntityType.CUSTOMER,
            syncUuid = "CUST-FOREIGN-1",
            ts = 2000L,
            payload = JSONObject().apply {
                put("customerCode", "CUST-99999")
                put("customerName", "Foreign Leak")
                put("mobileNumber", "9999988888")
                put("normalizedMobileNumber", "9999988888")
                put("village", "Foreign")
                put("milkType", "BUFFALO")
                put("accountStartDate", "2026-12-01")
                put("status", "ACTIVE")
                put("updatedAt", 2000L)
            },
            version = 1
        )

        val summary = applier.applyRemoteBatch(
            expectedTenantDairyId = owner.tenantDairyId,
            ownerId = session.ownerId!!,
            dairyId = session.dairyId!!,
            records = listOf(remoteSameTenantNewer, foreignTenantRecord)
        )
        assertEquals(0, summary.appliedCount)
        assertEquals(1, summary.conflictCount)
        assertEquals(1, summary.skippedCount)

        // Verify local unsynced edit was NOT silently overwritten and foreign tenant was NOT inserted
        assertEquals("Local Offline Edit", deviceA.database.customerDao().getCustomerById(localCustId)?.customerName)
        assertNull(deviceA.database.tenantSyncDao().getCustomerBySyncUuid("CUST-FOREIGN-1"))
    }

    @Test
    fun `migration 16 to 17 upgrades schema non destructively`() {
        val dbName = "test_mig_16_17_${UUID.randomUUID().toString().take(6)}.db"
        baseContext.deleteDatabase(dbName)
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(baseContext)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(16) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS `owners` (
                                `ownerId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                                `ownerCode` TEXT NOT NULL,
                                `tenantDairyId` TEXT NOT NULL,
                                `ownerName` TEXT NOT NULL,
                                `mobileNumber` TEXT NOT NULL
                            )
                            """.trimIndent()
                        )
                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS `owner_auth_mappings` (
                                `mappingId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                                `ownerId` INTEGER NOT NULL,
                                `ownerCode` TEXT NOT NULL
                            )
                            """.trimIndent()
                        )
                        for (tbl in listOf("feed_products", "feed_stock_movements", "feed_purchases", "feed_orders", "feed_customer_payments")) {
                            db.execSQL("CREATE TABLE IF NOT EXISTS `$tbl` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `label` TEXT NOT NULL)")
                            db.execSQL("INSERT INTO `$tbl` (`label`) VALUES ('row-$tbl')")
                        }
                        db.execSQL("INSERT INTO `owners` VALUES (1, 'OWN-00001', 'DRY-00001', 'Existing Owner', '9876543210')")
                        db.execSQL("INSERT INTO `owner_auth_mappings` VALUES (1, 1, 'OWN-00001')")
                    }
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
                }).build()
        )
        val rawDb = helper.writableDatabase
        OmkarDairyDatabase.MIGRATION_16_17.migrate(rawDb)

        rawDb.query("SELECT ownerCode, ownerName, firebaseUid, authEmail FROM owners WHERE ownerId = 1").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("OWN-00001", c.getString(0))
            assertEquals("Existing Owner", c.getString(1))
            assertTrue(c.isNull(2))
            assertTrue(c.isNull(3))
        }
        rawDb.query("SELECT ownerCode, firebaseUid FROM owner_auth_mappings WHERE mappingId = 1").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("OWN-00001", c.getString(0))
            assertTrue(c.isNull(1))
        }
        for (tbl in listOf("feed_products", "feed_stock_movements", "feed_purchases", "feed_orders", "feed_customer_payments")) {
            rawDb.query("SELECT label, recordVersion, syncStatus, syncUuid FROM `$tbl`").use { c ->
                assertTrue("Missing row in $tbl", c.moveToFirst())
                assertEquals("row-$tbl", c.getString(0))
                assertEquals(1, c.getInt(1))
                assertEquals("PENDING", c.getString(2))
                assertEquals("", c.getString(3))
            }
        }
        rawDb.close()
        baseContext.deleteDatabase(dbName)
    }

    @Test
    fun `phase17a remote sessionVersion newer invalidates stale session while equal stays active`() = runBlocking {
        val deviceA = newDeviceNode("svA")
        val deviceB = newDeviceNode("svB")

        TestAdminSeeder.seedAndLoginGlobalAdmin(
            deviceA.database,
            deviceA.sessionPrefs,
            "Global Admin",
            "8623010275",
            "omkarjankar0102@gmail.com",
            "AdminSecret1"
        )
        val reg = deviceA.adminRepo.registerOwner(sampleOwnerRequest(mobile = "9444455555")) as DomainResult.Success
        val owner = reg.data.owner

        // Both devices log in at sessionVersion = 1
        assertTrue(deviceB.ownerRepo.loginUnified(owner.ownerCode, "OwnerPass@123") is DomainResult.Success)
        val bSessionId = deviceB.sessionPrefs.getSessionState().sessionId!!
        assertEquals(1L, deviceB.sessionPrefs.getSessionState().sessionVersion)
        // Equal sessionVersion keeps session active
        assertEquals(AuthSessionDecision.Authenticated, deviceB.ownerRepo.evaluateStartupRoute())
        assertTrue(deviceB.syncService.syncPendingQueue() is SyncRunResult.Completed)

        // Device C also logs in at version 1 so we can test sync invalidation independently
        val deviceC = newDeviceNode("svC")
        assertTrue(deviceC.ownerRepo.loginUnified(owner.ownerCode, "OwnerPass@123") is DomainResult.Success)
        val cSessionId = deviceC.sessionPrefs.getSessionState().sessionId!!

        // Admin resets Owner password -> bumps local & cloud sessionVersion to 2
        val resetRes = deviceA.adminRepo.resetOwnerPasswordByAdmin(owner.ownerId, "NewOwnerPass@456")
        assertTrue("Expected reset success but got $resetRes", resetRes is DomainResult.Success)
        val remoteAfterReset = fakeCloud.profilesByUid[fakeCloud.findByIdentifier(owner.ownerCode)!!.ownerUid]!!
        assertTrue("Expected cloud sessionVersion >= 2, got ${remoteAfterReset.sessionVersion}", remoteAfterReset.sessionVersion >= 2L)

        // Device B startup route detects stale sessionVersion and invalidates local session
        val startupB = deviceB.ownerRepo.evaluateStartupRoute()
        assertTrue("Expected NeedsLogin for stale sessionVersion, got $startupB", startupB is AuthSessionDecision.NeedsLogin)
        assertFalse(deviceB.sessionPrefs.getSessionState().isLoggedIn)
        assertTrue(deviceB.database.phase15SecurityDao().getSessionById(bSessionId)?.isRevoked == true)

        // Device C bidirectional sync detects stale sessionVersion and requires re-login without deleting local Owner row
        val syncC = deviceC.syncService.syncPendingQueue()
        assertTrue("Expected AuthRequired on stale sessionVersion, got $syncC", syncC is SyncRunResult.AuthRequired)
        assertFalse(deviceC.sessionPrefs.getSessionState().isLoggedIn)
        assertTrue(deviceC.database.phase15SecurityDao().getSessionById(cSessionId)?.isRevoked == true)
        assertEquals(1, deviceC.database.ownerDao().getOwnerCount())
    }

    @Test
    fun `phase17a temporary network failure does not revoke active session`() = runBlocking {
        val device = newDeviceNode("netFail")
        TestAdminSeeder.seedAndLoginGlobalAdmin(
            device.database,
            device.sessionPrefs,
            "Global Admin",
            "8623010275",
            "omkarjankar0102@gmail.com",
            "AdminSecret1"
        )
        val reg = device.adminRepo.registerOwner(sampleOwnerRequest(mobile = "9555566666")) as DomainResult.Success
        val owner = reg.data.owner
        device.adminRepo.logoutAdmin()

        assertTrue(device.ownerRepo.loginUnified(owner.ownerCode, "OwnerPass@123") is DomainResult.Success)
        val activeSessionId = device.sessionPrefs.getSessionState().sessionId!!

        // Simulate transient cloud outage while ConnectivityMonitor still reports connected
        fakeCloud.simulatedNetworkUnavailable = true

        assertEquals(AuthSessionDecision.Authenticated, device.ownerRepo.evaluateStartupRoute())
        assertTrue(device.sessionPrefs.getSessionState().isLoggedIn)
        assertFalse(device.database.phase15SecurityDao().getSessionById(activeSessionId)?.isRevoked == true)

        val syncRes = device.syncService.syncPendingQueue()
        assertTrue("Expected Completed(skipped) on transient outage, got $syncRes", syncRes is SyncRunResult.Completed)
        assertNotNull((syncRes as SyncRunResult.Completed).skippedReason)
        assertTrue(device.sessionPrefs.getSessionState().isLoggedIn)
        assertFalse(device.database.phase15SecurityDao().getSessionById(activeSessionId)?.isRevoked == true)
    }

    @Test
    fun `phase17a deleted or not found cloud owner is rejected without local cached fallback`() = runBlocking {
        val device = newDeviceNode("notFound")
        TestAdminSeeder.seedAndLoginGlobalAdmin(
            device.database,
            device.sessionPrefs,
            "Global Admin",
            "8623010275",
            "omkarjankar0102@gmail.com",
            "AdminSecret1"
        )
        val reg = device.adminRepo.registerOwner(sampleOwnerRequest(mobile = "9666677777")) as DomainResult.Success
        val owner = reg.data.owner
        device.adminRepo.logoutAdmin()

        assertTrue(device.ownerRepo.loginUnified(owner.ownerCode, "OwnerPass@123") is DomainResult.Success)
        val uid = device.sessionPrefs.getSessionState().ownerFirebaseUid!!
        val sessionId = device.sessionPrefs.getSessionState().sessionId!!

        // Remove cloud Owner profile and directory entries (simulating confirmed deletion)
        fakeCloud.deleteOwner(owner.ownerCode)

        // Startup route must reject and revoke local session + clear cloud verification
        val startup = device.ownerRepo.evaluateStartupRoute()
        assertTrue("Expected NeedsLogin for NotFound owner, got $startup", startup is AuthSessionDecision.NeedsLogin)
        assertFalse(device.sessionPrefs.getSessionState().isLoggedIn)
        assertTrue(device.database.phase15SecurityDao().getSessionById(sessionId)?.isRevoked == true)
        assertFalse(device.sessionPrefs.isOfflineGraceValidForOwner(uid))

        // Both loginUnified() and login() MUST reject (no fallback to cached local Owner credentials)
        val unifiedRetry = device.ownerRepo.loginUnified(owner.ownerCode, "OwnerPass@123")
        assertTrue("Expected Failure(OWNER_NOT_FOUND), got $unifiedRetry", unifiedRetry is DomainResult.Failure)
        assertEquals(AuthError.OWNER_NOT_FOUND, (unifiedRetry as DomainResult.Failure).error)

        val mobileRetry = device.ownerRepo.login("9666677777", "OwnerPass@123")
        assertTrue("Expected Failure(OWNER_NOT_FOUND), got $mobileRetry", mobileRetry is DomainResult.Failure)
        assertEquals(AuthError.OWNER_NOT_FOUND, (mobileRetry as DomainResult.Failure).error)

        // Sync guard also returns AuthRequired when cloud doc is missing
        device.sessionPrefs.startOwnerSession(
            ownerId = owner.ownerId,
            dairyId = reg.data.dairyProfile?.dairyId,
            sessionVersion = 1L,
            sessionId = "sess_manual_not_found",
            tenantDairyId = owner.tenantDairyId,
            ownerFirebaseUid = uid,
            cloudVerifiedAtMillis = System.currentTimeMillis()
        )
        val syncRes = device.syncService.syncPendingQueue()
        assertTrue("Expected AuthRequired on NotFound during sync, got $syncRes", syncRes is SyncRunResult.AuthRequired)
        assertFalse(device.sessionPrefs.getSessionState().isLoggedIn)
    }

    @Test
    fun `phase17a offline grace period valid allows offline login and expired blocks login and sync`() = runBlocking {
        val device = newDeviceNode("grace")
        TestAdminSeeder.seedAndLoginGlobalAdmin(
            device.database,
            device.sessionPrefs,
            "Global Admin",
            "8623010275",
            "omkarjankar0102@gmail.com",
            "AdminSecret1"
        )
        val reg = device.adminRepo.registerOwner(sampleOwnerRequest(mobile = "9777788888")) as DomainResult.Success
        val owner = reg.data.owner
        device.adminRepo.logoutAdmin()

        // First login online establishes lastCloudVerifiedAtMillis
        assertTrue(device.ownerRepo.loginUnified(owner.ownerCode, "OwnerPass@123") is DomainResult.Success)
        val uid = device.sessionPrefs.getSessionState().ownerFirebaseUid!!
        val verifiedAt = device.sessionPrefs.getSessionState().lastCloudVerifiedAtMillis
        assertTrue(verifiedAt > 0L)
        assertTrue(device.sessionPrefs.isOfflineGraceValidForOwner(uid))

        // Simulate offline within 72h grace period -> logout + re-login succeeds without extending verifiedAt
        fakeCloud.simulatedNetworkUnavailable = true
        device.ownerRepo.logout()
        val offlineRelogin = device.ownerRepo.loginUnified(owner.ownerCode, "OwnerPass@123")
        assertTrue("Expected offline login within grace to succeed, got $offlineRelogin", offlineRelogin is DomainResult.Success)
        assertEquals(verifiedAt, device.sessionPrefs.getSessionState().lastCloudVerifiedAtMillis)

        // Expire offline grace window (73h old)
        val expiredTimestamp = System.currentTimeMillis() - (OWNER_OFFLINE_GRACE_MILLIS + 60L * 60L * 1000L)
        device.sessionPrefs.recordCloudVerification(uid, expiredTimestamp)

        // Startup route requires online login WITHOUT revoking local session record
        val sid = device.sessionPrefs.getSessionState().sessionId!!
        val expiredStartup = device.ownerRepo.evaluateStartupRoute()
        assertTrue("Expected NeedsLogin when grace expired, got $expiredStartup", expiredStartup is AuthSessionDecision.NeedsLogin)
        assertFalse(device.database.phase15SecurityDao().getSessionById(sid)?.isRevoked == true)

        // Sync requires online verification when grace expired (both cloud outage & offline connectivity)
        val expiredSyncOutage = device.syncService.syncPendingQueue()
        assertTrue("Expected AuthRequired when grace expired (outage), got $expiredSyncOutage", expiredSyncOutage is SyncRunResult.AuthRequired)
        setOnline(baseContext, false)
        val expiredSyncOffline = device.syncService.syncPendingQueue()
        assertTrue("Expected AuthRequired when grace expired (offline), got $expiredSyncOffline", expiredSyncOffline is SyncRunResult.AuthRequired)
        setOnline(baseContext, true)

        // Logout + offline login after grace expired MUST fail
        device.ownerRepo.logout()
        val blockedOfflineLogin = device.ownerRepo.loginUnified(owner.ownerCode, "OwnerPass@123")
        assertTrue("Expected Failure(UNAUTHORIZED_ACCESS) after grace expiry, got $blockedOfflineLogin", blockedOfflineLogin is DomainResult.Failure)
        assertEquals(AuthError.UNAUTHORIZED_ACCESS, (blockedOfflineLogin as DomainResult.Failure).error)

        // Coming back online succeeds and refreshes lastCloudVerifiedAtMillis
        fakeCloud.simulatedNetworkUnavailable = false
        val onlineRecovered = device.ownerRepo.loginUnified(owner.ownerCode, "OwnerPass@123")
        assertTrue("Expected online recovery login to succeed, got $onlineRecovered", onlineRecovered is DomainResult.Success)
        assertTrue(device.sessionPrefs.getSessionState().lastCloudVerifiedAtMillis > expiredTimestamp)
    }

    @Test
    fun `phase17a owner mobile update removes old directory mapping preserves firebaseUid and unchanged avoids delete`() = runBlocking {
        val deviceA = newDeviceNode("mobA")
        val deviceB = newDeviceNode("mobB")
        TestAdminSeeder.seedAndLoginGlobalAdmin(
            deviceA.database,
            deviceA.sessionPrefs,
            "Global Admin",
            "8623010275",
            "omkarjankar0102@gmail.com",
            "AdminSecret1"
        )
        val reg = deviceA.adminRepo.registerOwner(sampleOwnerRequest(mobile = "9876543210")) as DomainResult.Success
        val owner = reg.data.owner
        val ownerCodeKey = OwnerCloudIdentifierUtil.identifierDirectoryKey(owner.ownerCode)
        val oldMobileKey = OwnerCloudIdentifierUtil.identifierDirectoryKey("9876543210")
        val newMobileKey = OwnerCloudIdentifierUtil.identifierDirectoryKey("9876500000")
        val originalUid = deviceA.database.ownerDao().getOwnerById(owner.ownerId)!!.firebaseUid!!
        assertEquals(originalUid, deviceA.database.ownerAuthMappingDao().getByOwnerId(owner.ownerId)?.firebaseUid)
        assertTrue(fakeCloud.directoryByKey.containsKey(ownerCodeKey))
        assertTrue(fakeCloud.directoryByKey.containsKey(oldMobileKey))

        // 1. Update with UNCHANGED mobile number -> NO delete calls, firebaseUid preserved
        fakeCloud.directoryDeleteCalls.clear()
        val unchangedUpdate = deviceA.adminRepo.updateOwner(
            OwnerUpdateRequest(
                ownerId = owner.ownerId,
                ownerName = "Ramesh Patil Updated",
                mobileNumber = "9876543210",
                alternateMobile = null,
                email = null,
                fullAddress = "Main Road",
                village = "Palsavade",
                taluka = "Baramati",
                district = "Pune",
                state = "Maharashtra",
                dairyName = "Omkar Dairy Plus",
                dairyCode = "OD01",
                dairyContactNumber = "9876543210",
                accountStatus = AccountStatus.ACTIVE,
                planType = SubscriptionPlanType.MONTHLY,
                validFrom = "2026-12-01",
                validTill = "2027-12-01",
                paymentStatus = SubscriptionPaymentStatus.PAID
            )
        )
        assertTrue("Expected unchanged mobile update success, got $unchangedUpdate", unchangedUpdate is DomainResult.Success)
        assertTrue("Expected zero directory deletes when mobile is unchanged, got ${fakeCloud.directoryDeleteCalls}", fakeCloud.directoryDeleteCalls.isEmpty())
        assertEquals(originalUid, deviceA.database.ownerAuthMappingDao().getByOwnerId(owner.ownerId)?.firebaseUid)
        assertTrue(fakeCloud.directoryByKey.containsKey(oldMobileKey))

        // 2. Update with CHANGED mobile number -> old mobile key deleted, new mobile key added, firebaseUid preserved
        val changedUpdate = deviceA.adminRepo.updateOwner(
            OwnerUpdateRequest(
                ownerId = owner.ownerId,
                ownerName = "Ramesh Patil Updated",
                mobileNumber = "9876500000",
                alternateMobile = null,
                email = null,
                fullAddress = "Main Road",
                village = "Palsavade",
                taluka = "Baramati",
                district = "Pune",
                state = "Maharashtra",
                dairyName = "Omkar Dairy Plus",
                dairyCode = "OD01",
                dairyContactNumber = "9876500000",
                accountStatus = AccountStatus.ACTIVE,
                planType = SubscriptionPlanType.MONTHLY,
                validFrom = "2026-12-01",
                validTill = "2027-12-01",
                paymentStatus = SubscriptionPaymentStatus.PAID
            )
        )
        assertTrue("Expected changed mobile update success, got $changedUpdate", changedUpdate is DomainResult.Success)
        assertEquals(listOf(oldMobileKey), fakeCloud.directoryDeleteCalls)
        assertFalse(fakeCloud.directoryByKey.containsKey(oldMobileKey))
        assertTrue(fakeCloud.directoryByKey.containsKey(newMobileKey))
        assertTrue(fakeCloud.directoryByKey.containsKey(ownerCodeKey))
        assertEquals(setOf("authEmail", "updatedAt"), fakeCloud.directoryByKey[newMobileKey]?.keys)
        assertEquals(originalUid, deviceA.database.ownerAuthMappingDao().getByOwnerId(owner.ownerId)?.firebaseUid)

        // Fresh Device B logs in using NEW mobile, cannot resolve OLD mobile
        assertTrue(deviceB.ownerRepo.loginUnified("9876500000", "OwnerPass@123") is DomainResult.Success)
        deviceB.ownerRepo.logout()
        val oldMobileAttempt = deviceB.gateway.signInOwner("9876543210", "OwnerPass@123")
        assertEquals(OwnerCloudSignInResult.NotFound, oldMobileAttempt)
    }

    @Test
    fun `phase17b offline logout queues only device A revocation retries idempotently and keeps device B active`() = runBlocking {
        val deviceA = newDeviceNode("p17bA")
        val deviceB = newDeviceNode("p17bB")

        TestAdminSeeder.seedAndLoginGlobalAdmin(
            deviceA.database,
            deviceA.sessionPrefs,
            "Global Admin",
            "8623010275",
            "omkarjankar0102@gmail.com",
            "AdminSecret1"
        )
        val reg = deviceA.adminRepo.registerOwner(sampleOwnerRequest(mobile = "9811100001")) as DomainResult.Success
        val owner = reg.data.owner
        deviceA.adminRepo.logoutAdmin()

        assertTrue(deviceA.ownerRepo.loginUnified(owner.ownerCode, "OwnerPass@123") is DomainResult.Success)
        assertTrue(deviceB.ownerRepo.loginUnified(owner.ownerCode, "OwnerPass@123") is DomainResult.Success)
        val sessionA = deviceA.sessionPrefs.getSessionState()
        val sessionB = deviceB.sessionPrefs.getSessionState()
        assertTrue(sessionA.sessionId != sessionB.sessionId)

        // Simulate transient offline failure on Device A logout
        deviceA.gateway.revocationOutcomeOverride = CloudRevocationOutcome.Failed(
            category = CloudErrorCategory.OFFLINE_OR_TRANSIENT,
            retryable = true,
            diagnosticCode = "NETWORK_UNAVAILABLE"
        )
        deviceA.ownerRepo.logout()

        // Local logout is immediate, only Device A's session is queued, Device B remains active
        assertFalse(deviceA.sessionPrefs.getSessionState().isLoggedIn)
        val pendingAfterLogout = deviceA.pendingRevocationStore.getAllPending()
        assertEquals(1, pendingAfterLogout.size)
        assertEquals(sessionA.sessionId, pendingAfterLogout.single().sessionId)
        assertEquals(owner.tenantDairyId, pendingAfterLogout.single().tenantDairyId)
        assertFalse(fakeCloud.sessions[sessionB.sessionId]?.isRevoked == true)
        assertFalse(fakeCloud.sessions[sessionA.sessionId]?.isRevoked == true)
        assertEquals(AuthSessionDecision.Authenticated, deviceB.ownerRepo.evaluateStartupRoute())

        // Failed retry keeps entry pending with incremented attemptCount and exponential backoff
        val t0 = System.currentTimeMillis()
        val failedRetry = deviceA.pendingRevocationStore.processDueRevocations(
            gateway = deviceA.gateway,
            tenantDairyId = owner.tenantDairyId,
            ownerUid = sessionA.ownerFirebaseUid!!,
            nowMillis = t0
        )
        assertEquals(1, failedRetry.stillPendingCount)
        assertEquals(0, failedRetry.revokedCount)
        val stillQueued = deviceA.pendingRevocationStore.getAllPending().single()
        assertEquals(1, stillQueued.attemptCount)
        assertTrue(stillQueued.nextRetryAtMillis > t0)

        // Connectivity returns -> re-authenticate Device A and sync -> queued revocation completes
        deviceA.gateway.revocationOutcomeOverride = null
        assertTrue(deviceA.ownerRepo.loginUnified(owner.ownerCode, "OwnerPass@123") is DomainResult.Success)
        val tRetry = stillQueued.nextRetryAtMillis + 1000L
        val retrySummary = deviceA.pendingRevocationStore.processDueRevocations(
            gateway = deviceA.gateway,
            tenantDairyId = owner.tenantDairyId,
            ownerUid = sessionA.ownerFirebaseUid!!,
            nowMillis = tRetry
        )
        assertEquals(1, retrySummary.revokedCount)
        assertTrue(deviceA.pendingRevocationStore.getAllPending().isEmpty())
        assertTrue(fakeCloud.sessions[sessionA.sessionId]?.isRevoked == true)
        assertFalse(fakeCloud.sessions[sessionB.sessionId]?.isRevoked == true)

        // Repeated retry on an already-revoked session is idempotent and clears cleanly
        deviceA.pendingRevocationStore.enqueue(
            tenantDairyId = owner.tenantDairyId,
            ownerUid = sessionA.ownerFirebaseUid!!,
            sessionId = sessionA.sessionId!!,
            reason = "Duplicate retry",
            diagnosticCode = "NETWORK_UNAVAILABLE",
            nowMillis = tRetry
        )
        val idempotentSummary = deviceA.pendingRevocationStore.processDueRevocations(
            gateway = deviceA.gateway,
            tenantDairyId = owner.tenantDairyId,
            ownerUid = sessionA.ownerFirebaseUid!!,
            nowMillis = tRetry + 1000L
        )
        assertEquals(1, idempotentSummary.alreadyRevokedCount)
        assertEquals(0, idempotentSummary.stillPendingCount)
        assertTrue(deviceA.pendingRevocationStore.getAllPending().isEmpty())
        assertFalse(fakeCloud.sessions[sessionB.sessionId]?.isRevoked == true)
    }

    @Test
    fun `phase17b permanent permission and validation errors are not retried forever`() = runBlocking {
        val device = newDeviceNode("p17bPerm")
        TestAdminSeeder.seedAndLoginGlobalAdmin(
            device.database,
            device.sessionPrefs,
            "Global Admin",
            "8623010275",
            "omkarjankar0102@gmail.com",
            "AdminSecret1"
        )
        val reg = device.adminRepo.registerOwner(sampleOwnerRequest(mobile = "9822200002")) as DomainResult.Success
        val owner = reg.data.owner
        device.adminRepo.logoutAdmin()

        assertTrue(device.ownerRepo.loginUnified(owner.ownerCode, "OwnerPass@123") is DomainResult.Success)
        val session = device.sessionPrefs.getSessionState()

        // Non-retryable PERMISSION_DENIED on logout is NOT queued
        device.gateway.revocationOutcomeOverride = CloudRevocationOutcome.Failed(
            category = CloudErrorCategory.PERMISSION_DENIED,
            retryable = false,
            diagnosticCode = "PERMISSION_DENIED"
        )
        device.ownerRepo.logout()
        assertFalse(device.sessionPrefs.getSessionState().isLoggedIn)
        assertTrue(device.pendingRevocationStore.getAllPending().isEmpty())

        // Even if already queued, permanent error drops it immediately instead of looping forever
        device.pendingRevocationStore.enqueue(
            tenantDairyId = owner.tenantDairyId,
            ownerUid = session.ownerFirebaseUid!!,
            sessionId = session.sessionId!!,
            reason = "Previously offline",
            diagnosticCode = "NETWORK_UNAVAILABLE",
            nowMillis = 1000L
        )
        val dropSummary = device.pendingRevocationStore.processDueRevocations(
            gateway = device.gateway,
            tenantDairyId = owner.tenantDairyId,
            ownerUid = session.ownerFirebaseUid!!,
            nowMillis = 2000L
        )
        assertEquals(1, dropSummary.droppedPermanentCount)
        assertEquals(0, dropSummary.stillPendingCount)
        assertTrue(device.pendingRevocationStore.getAllPending().isEmpty())
    }

    @Test
    fun `phase17b device model sanitization handles null empty blank invalid and valid values`() {
        assertEquals("Android", SecurityCoordinator.sanitizeDeviceModel(null))
        assertEquals("Android", SecurityCoordinator.sanitizeDeviceModel(""))
        assertEquals("Android", SecurityCoordinator.sanitizeDeviceModel("   \t\n  "))
        assertEquals("Android", SecurityCoordinator.sanitizeDeviceModel("$$$###\u0000"))
        assertEquals("SM-S928B", SecurityCoordinator.sanitizeDeviceModel("SM-S928B"))
        assertEquals("Pixel 8 Pro", SecurityCoordinator.sanitizeDeviceModel("  Pixel   8\u0007 Pro  "))
        val oversized = "M".repeat(120)
        assertEquals(80, SecurityCoordinator.sanitizeDeviceModel(oversized).length)
    }

    @Test
    fun `phase17b clock skew overlap pulls delayed records and duplicates do not corrupt ledgers`() = runBlocking {
        val device = newDeviceNode("p17bSkew")
        TestAdminSeeder.seedAndLoginGlobalAdmin(
            device.database,
            device.sessionPrefs,
            "Global Admin",
            "8623010275",
            "omkarjankar0102@gmail.com",
            "AdminSecret1"
        )
        val reg = device.adminRepo.registerOwner(sampleOwnerRequest(mobile = "9833300003")) as DomainResult.Success
        val owner = reg.data.owner
        val tenantId = owner.tenantDairyId
        device.adminRepo.logoutAdmin()

        assertTrue(device.ownerRepo.loginUnified(owner.ownerCode, "OwnerPass@123") is DomainResult.Success)
        val session = device.sessionPrefs.getSessionState()
        val ownerUid = session.ownerFirebaseUid!!

        // Drain any auto-enqueued records from Owner registration before seeding skew records
        assertTrue(device.syncService.syncPendingQueue() is SyncRunResult.Completed)

        val baseTime = System.currentTimeMillis() + 600_000L
        // Seed initial customer + milk collection + ledger entry at server timestamp baseTime
        fakeTransport.seed(
            listOf(
                remoteRec(tenantId, ownerUid, SyncEntityType.CUSTOMER, "CUST-SKEW-1", baseTime, JSONObject().apply {
                    put("customerCode", "C901")
                    put("customerName", "Skew Customer")
                    put("mobileNumber", "9900011122")
                    put("normalizedMobileNumber", "9900011122")
                    put("village", "Baramati")
                    put("milkType", "COW")
                    put("accountStartDate", "2026-12-01")
                    put("status", "ACTIVE")
                    put("updatedAt", baseTime - 3_600_000L) // Client clock 1h behind
                }),
                remoteRec(tenantId, ownerUid, SyncEntityType.MILK_COLLECTION, "MC-SKEW-1", baseTime + 10, JSONObject().apply {
                    put("customerSyncUuid", "CUST-SKEW-1")
                    put("customerCodeSnapshot", "C901")
                    put("customerNameSnapshot", "Skew Customer")
                    put("mobileNumberSnapshot", "9900011122")
                    put("collectionDate", "2026-12-10")
                    put("session", "MORNING")
                    put("milkType", "COW")
                    put("liters", 10.0)
                    put("fat", 4.0)
                    put("snf", 8.5)
                    put("ratePerLiter", "40.00")
                    put("totalAmount", "400.00")
                    put("rateStatus", "CALCULATED")
                    put("modifiedAt", baseTime - 3_600_000L)
                }),
                remoteRec(tenantId, ownerUid, SyncEntityType.LEDGER_TRANSACTION, "LT-SKEW-1", baseTime + 20, JSONObject().apply {
                    put("customerSyncUuid", "CUST-SKEW-1")
                    put("transactionDate", "2026-12-10")
                    put("transactionType", "MILK_COLLECTION_CREDIT")
                    put("creditAmount", "400.00")
                    put("debitAmount", "0.00")
                    put("description", "Morning milk")
                    put("sourceType", "MILK_COLLECTION")
                    put("sourceSyncUuid", "MC-SKEW-1")
                    put("status", "POSTED")
                    put("updatedAt", baseTime - 3_600_000L)
                })
            )
        )

        val initialSync = device.syncService.syncPendingQueue()
        assertTrue(initialSync is SyncRunResult.Completed)
        val cursorAfterInitial = device.syncPrefs.getLastPulledAt(tenantId)
        assertEquals(baseTime + 20, cursorAfterInitial)

        // Delayed record lands slightly BEFORE cursorAfterInitial (within the 2-minute overlap window)
        // with an old skewed client timestamp inside payload
        val delayedServerTs = cursorAfterInitial - 30_000L
        fakeTransport.seed(
            listOf(
                remoteRec(tenantId, ownerUid, SyncEntityType.LEDGER_TRANSACTION, "LT-SKEW-DELAYED", delayedServerTs, JSONObject().apply {
                    put("customerSyncUuid", "CUST-SKEW-1")
                    put("transactionDate", "2026-12-10")
                    put("transactionType", "MILK_COLLECTION_CREDIT")
                    put("creditAmount", "150.00")
                    put("debitAmount", "0.00")
                    put("description", "Delayed skewed milk credit")
                    put("sourceType", "MILK_COLLECTION")
                    put("sourceSyncUuid", "MC-SKEW-DELAYED")
                    put("status", "POSTED")
                    put("updatedAt", baseTime - 7_200_000L)
                })
            )
        )

        val followUpSync = device.syncService.syncPendingQueue()
        assertTrue(followUpSync is SyncRunResult.Completed)
        // Verify overlap window cursor was passed to transport
        assertEquals(
            (cursorAfterInitial - FirestoreSyncService.SYNC_CURSOR_OVERLAP_MILLIS).coerceAtLeast(0L),
            fakeTransport.lastPullSinceCursor
        )
        // Delayed record IS pulled despite arriving behind cursorAfterInitial
        assertNotNull(device.database.tenantSyncDao().getLedgerTxBySyncUuid("LT-SKEW-DELAYED"))

        // Re-pulling the exact same records again must NOT duplicate milk collections or ledger transactions
        val dupPull = device.syncService.syncPendingQueue()
        assertTrue(dupPull is SyncRunResult.Completed)
        assertEquals(0, (dupPull as SyncRunResult.Completed).syncedCount)
        val rawDb = device.database.openHelper.readableDatabase
        val milkCount = rawDb.query("SELECT COUNT(*) FROM milk_collections").use {
            assertTrue(it.moveToFirst()); it.getInt(0)
        }
        val ledgerCount = rawDb.query("SELECT COUNT(*) FROM customer_ledger_transactions").use {
            assertTrue(it.moveToFirst()); it.getInt(0)
        }
        val ledgerCreditSum = rawDb.query("SELECT SUM(CAST(creditAmount AS REAL)) FROM customer_ledger_transactions").use {
            assertTrue(it.moveToFirst()); it.getDouble(0)
        }
        assertEquals(1, milkCount)
        assertEquals(2, ledgerCount)
        assertEquals(550.0, ledgerCreditSum, 0.001)
    }

    @Test
    fun `phase17b partial cloud provisioning logs audit warning without deleting auth user`() = runBlocking {
        val device = newDeviceNode("p17bPartial")
        TestAdminSeeder.seedAndLoginGlobalAdmin(
            device.database,
            device.sessionPrefs,
            "Global Admin",
            "8623010275",
            "omkarjankar0102@gmail.com",
            "AdminSecret1"
        )
        device.gateway.provisionResultOverride = OwnerCloudProvisionResult.Failed(
            reason = "FIRESTORE_BUNDLE_FAILED:PERMISSION_DENIED",
            authCreated = true
        )
        val regRes = device.adminRepo.registerOwner(sampleOwnerRequest(mobile = "9844400004"))
        assertTrue("Expected local registration success with partial warning, got $regRes", regRes is DomainResult.Success)
        val logs = device.database.adminAuditLogDao().observeRecentLogs(20).first()
        assertTrue(
            "Expected OWNER_CLOUD_PROVISION_PARTIAL audit entry, got ${logs.map { it.action }}",
            logs.any { it.action == "OWNER_CLOUD_PROVISION_PARTIAL" }
        )
    }

    private fun remoteRec(
        tenantId: String,
        ownerUid: String,
        entityType: SyncEntityType,
        syncUuid: String,
        ts: Long,
        payload: JSONObject,
        version: Int = 1
    ) = RemoteTenantRecord(
        recordKey = "${entityType.name}_$syncUuid",
        tenantDairyId = tenantId,
        ownerUid = ownerUid,
        entityType = entityType.name,
        localRecordId = 1L,
        syncUuid = syncUuid,
        recordVersion = version,
        deleted = payload.optBoolean("isDeleted", false),
        financialProtected = false,
        checksumSha256 = SyncQueueEnqueuer.sha256Hex(payload.toString()),
        payloadJson = payload.toString(),
        lastOperationId = "OP_${syncUuid}_v$version",
        updatedAtMillis = ts
    )

    private data class DeviceNode(
        val label: String,
        val context: Context,
        val database: OmkarDairyDatabase,
        val sessionPrefs: SessionPreferences,
        val syncPrefs: SyncPreferences,
        val pendingRevocationStore: PendingSessionRevocationStore,
        val adminRepo: AdminRepositoryImpl,
        val ownerRepo: OwnerRepositoryImpl,
        val securityRepo: SecurityRepositoryImpl,
        val syncService: FirestoreSyncService,
        val gateway: FakeGatewayHandle
    )

    private class FakeSharedOwnerCloud {
        val profilesByUid = linkedMapOf<String, CloudOwnerProfile>()
        val passwordsByUid = linkedMapOf<String, String>()
        val directoryByKey = linkedMapOf<String, Map<String, Any>>()
        val directoryDeleteCalls = mutableListOf<String>()
        val devices = linkedMapOf<String, CloudOwnerDeviceRecord>()
        val sessions = linkedMapOf<String, CloudOwnerSessionRecord>()
        var simulatedNetworkUnavailable: Boolean = false
        var signInAttempts = 0

        fun findByIdentifier(raw: String): CloudOwnerProfile? {
            val key = OwnerCloudIdentifierUtil.identifierDirectoryKey(raw)
            val entry = directoryByKey[key] ?: return null
            val authEmail = entry["authEmail"] as? String ?: return null
            return profilesByUid.values.firstOrNull { it.authEmail == authEmail }
        }

        fun setStatus(ownerCode: String, status: AccountStatus) {
            val existing = findByIdentifier(ownerCode) ?: return
            profilesByUid[existing.ownerUid] = existing.copy(accountStatus = status)
        }

        fun deleteOwner(ownerCode: String) {
            val existing = findByIdentifier(ownerCode) ?: return
            profilesByUid.remove(existing.ownerUid)
            passwordsByUid.remove(existing.ownerUid)
            directoryByKey.entries.removeIf { it.value["authEmail"] == existing.authEmail }
        }
    }

    private class FakeGatewayHandle(
        private val cloud: FakeSharedOwnerCloud
    ) : OwnerCloudAuthGateway {
        private var signedInUid: String? = null
        var revocationOutcomeOverride: CloudRevocationOutcome? = null
        var provisionResultOverride: OwnerCloudProvisionResult? = null

        private fun writeDirectory(profile: CloudOwnerProfile, previousMobileNumber: String?) {
            val email = profile.authEmail.ifBlank { OwnerCloudIdentifierUtil.syntheticAuthEmail(profile.ownerCode) }
            val entry = mapOf<String, Any>("authEmail" to email, "updatedAt" to System.currentTimeMillis())
            val ownerCodeKey = OwnerCloudIdentifierUtil.identifierDirectoryKey(profile.ownerCode)
            cloud.directoryByKey[ownerCodeKey] = entry
            val newMobileKey = profile.mobileNumber.trim().takeIf { it.isNotBlank() }
                ?.let { OwnerCloudIdentifierUtil.identifierDirectoryKey(it) }
            val oldMobileKey = previousMobileNumber?.trim()?.takeIf { it.isNotBlank() }
                ?.let { OwnerCloudIdentifierUtil.identifierDirectoryKey(it) }
            if (newMobileKey != null && newMobileKey != ownerCodeKey) {
                cloud.directoryByKey[newMobileKey] = entry
            }
            if (oldMobileKey != null && oldMobileKey != newMobileKey && oldMobileKey != ownerCodeKey) {
                cloud.directoryDeleteCalls.add(oldMobileKey)
                cloud.directoryByKey.remove(oldMobileKey)
            }
        }

        override suspend fun provisionOwnerAccount(
            profile: CloudOwnerProfile,
            initialPassword: String
        ): OwnerCloudProvisionResult {
            provisionResultOverride?.let { return it }
            val uid = "uid_${profile.ownerCode.lowercase()}"
            val email = profile.authEmail.ifBlank { OwnerCloudIdentifierUtil.syntheticAuthEmail(profile.ownerCode) }
            val saved = profile.copy(ownerUid = uid, authEmail = email)
            cloud.profilesByUid[uid] = saved
            cloud.passwordsByUid[uid] = initialPassword
            writeDirectory(saved, previousMobileNumber = null)
            return OwnerCloudProvisionResult.Provisioned(uid, email, saved)
        }

        override suspend fun syncOwnerProfileByAdmin(
            profile: CloudOwnerProfile,
            previousMobileNumber: String?
        ): Result<Unit> {
            cloud.profilesByUid[profile.ownerUid] = profile
            writeDirectory(profile, previousMobileNumber = previousMobileNumber)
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
        ): Result<Unit> {
            cloud.profilesByUid[ownerUid]?.let { existing ->
                val nextVersion = maxOf(existing.sessionVersion + 1L, newSessionVersion ?: 1L)
                cloud.profilesByUid[ownerUid] = existing.copy(sessionVersion = nextVersion)
            }
            return Result.success(Unit)
        }

        override suspend fun signInOwner(identifier: String, password: String): OwnerCloudSignInResult {
            if (OwnerCloudIdentifierUtil.isAdminEmailLike(identifier)) {
                return OwnerCloudSignInResult.NotFound
            }
            cloud.signInAttempts++
            if (cloud.simulatedNetworkUnavailable) {
                return OwnerCloudSignInResult.NetworkOrServerError("SIMULATED_OFFLINE")
            }
            val profile = cloud.findByIdentifier(identifier) ?: return OwnerCloudSignInResult.NotFound
            when (profile.accountStatus) {
                AccountStatus.INACTIVE -> return OwnerCloudSignInResult.AccountInactive
                AccountStatus.SUSPENDED -> return OwnerCloudSignInResult.AccountSuspended
                AccountStatus.ACTIVE -> Unit
            }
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
            if (cloud.simulatedNetworkUnavailable) {
                return Result.failure(IllegalStateException("SIMULATED_OFFLINE"))
            }
            cloud.devices[device.deviceId] = device
            cloud.sessions[session.sessionId] = session
            return Result.success(Unit)
        }

        override suspend fun revokeDeviceSession(
            tenantDairyId: String,
            ownerUid: String,
            sessionId: String,
            reason: String
        ): Result<Unit> {
            return when (val outcome = revokeDeviceSessionClassified(tenantDairyId, ownerUid, sessionId, reason)) {
                CloudRevocationOutcome.Revoked, CloudRevocationOutcome.AlreadyRevoked -> Result.success(Unit)
                is CloudRevocationOutcome.Failed -> Result.failure(IllegalStateException(outcome.diagnosticCode))
            }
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
        ): Result<Unit> {
            cloud.devices[deviceId]?.let { cloud.devices[deviceId] = it.copy(isTrusted = trusted) }
            return Result.success(Unit)
        }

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
            if (cloud.simulatedNetworkUnavailable) {
                return OwnerCloudStatusCheck.OfflineOrUnavailable
            }
            val profile = cloud.profilesByUid[ownerUid]
                ?: return OwnerCloudStatusCheck.NotFound
            if (profile.accountStatus != AccountStatus.ACTIVE) {
                return OwnerCloudStatusCheck.Blocked(profile.accountStatus)
            }
            if (localSessionVersion != null && localSessionVersion > 0L && profile.sessionVersion > localSessionVersion) {
                return OwnerCloudStatusCheck.SessionVersionStale(
                    remoteSessionVersion = profile.sessionVersion,
                    localSessionVersion = localSessionVersion
                )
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

    private class FakeTenantCloudTransport : TenantCloudSyncTransport {
        private val records = linkedMapOf<String, RemoteTenantRecord>()
        private val ops = linkedSetOf<String>()
        private val clock = AtomicLong(System.currentTimeMillis())
        var lastPullSinceCursor: Long = -1L

        fun seed(items: List<RemoteTenantRecord>) {
            items.forEach { rec ->
                records["${rec.tenantDairyId}/${rec.recordKey}"] = rec
                clock.updateAndGet { maxOf(it, rec.updatedAtMillis) }
            }
        }

        override suspend fun pushRecord(request: TenantPushRequest): TenantPushResult {
            val opKey = "${request.tenantDairyId}/${request.operationId}"
            if (ops.contains(opKey)) return TenantPushResult.AlreadyApplied
            val key = "${request.tenantDairyId}/${request.recordKey}"
            val existing = records[key]
            if (existing != null &&
                (existing.recordVersion > request.recordVersion ||
                    (existing.recordVersion == request.recordVersion &&
                        existing.checksumSha256 != request.checksumSha256 &&
                        request.operationType != "CONFLICT_RESOLVED"))
            ) {
                return TenantPushResult.Conflict(existing)
            }
            val ts = clock.incrementAndGet()
            records[key] = RemoteTenantRecord(
                recordKey = request.recordKey,
                tenantDairyId = request.tenantDairyId,
                ownerUid = request.ownerUid,
                entityType = request.entityType.name,
                localRecordId = request.localRecordId,
                syncUuid = request.syncUuid,
                recordVersion = request.recordVersion,
                deleted = request.deleted,
                financialProtected = request.financialProtected,
                checksumSha256 = request.checksumSha256,
                payloadJson = request.payloadJson,
                lastOperationId = request.operationId,
                updatedAtMillis = ts
            )
            ops.add(opKey)
            return TenantPushResult.Committed
        }

        override suspend fun pullRecords(
            tenantDairyId: String,
            sinceUpdatedAtMillis: Long
        ): Result<List<RemoteTenantRecord>> {
            lastPullSinceCursor = sinceUpdatedAtMillis
            val list = records.values.filter {
                it.tenantDairyId == tenantDairyId && it.updatedAtMillis >= sinceUpdatedAtMillis
            }
            return Result.success(list)
        }
    }
}

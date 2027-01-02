package com.omkar.dairy.di

import android.content.Context
import com.omkar.dairy.data.backup.BackupPreferences
import com.omkar.dairy.data.backup.FirebaseBackupService
import com.omkar.dairy.data.backup.GoogleDriveBackupService
import com.omkar.dairy.data.backup.LocalBackupService
import com.omkar.dairy.data.local.HelplinePreferences
import com.omkar.dairy.data.local.KeystoreCryptoManager
import com.omkar.dairy.data.local.RememberedCredentialsStore
import com.omkar.dairy.data.local.OmkarDairyDatabase
import com.omkar.dairy.data.local.SessionPreferences
import com.omkar.dairy.data.rate.RoomRateProvider
import com.omkar.dairy.data.receipt.CustomerCloudSlipService
import com.omkar.dairy.data.repository.AdminRepositoryImpl
import com.omkar.dairy.data.repository.AdvanceRepositoryImpl
import com.omkar.dairy.data.repository.AnimalFeedRepositoryImpl
import com.omkar.dairy.data.repository.AuditRepositoryImpl
import com.omkar.dairy.data.repository.BackupRepositoryImpl
import com.omkar.dairy.data.repository.CustomerAuthRepositoryImpl
import com.omkar.dairy.data.repository.CustomerLedgerRepositoryImpl
import com.omkar.dairy.data.repository.CustomerRepositoryImpl
import com.omkar.dairy.data.repository.DairyFinanceRepositoryImpl
import com.omkar.dairy.data.repository.DairyProfileRepositoryImpl
import com.omkar.dairy.data.repository.DashboardRepositoryImpl
import com.omkar.dairy.data.repository.HelplineConfigRepositoryImpl
import com.omkar.dairy.data.repository.MilkCollectionRepositoryImpl
import com.omkar.dairy.data.repository.OperationsRepositoryImpl
import com.omkar.dairy.data.repository.OwnerRepositoryImpl
import com.omkar.dairy.data.repository.PaymentRepositoryImpl
import com.omkar.dairy.data.repository.RateRepositoryImpl
import com.omkar.dairy.data.repository.ReceiptRepositoryImpl
import com.omkar.dairy.data.repository.RecycleBinRepositoryImpl
import com.omkar.dairy.data.repository.ReportRepositoryImpl
import com.omkar.dairy.data.repository.SecurityRepositoryImpl
import com.omkar.dairy.data.repository.SettingsRepositoryImpl
import com.omkar.dairy.data.repository.SyncRepositoryImpl
import com.omkar.dairy.data.sync.ConflictResolutionService
import com.omkar.dairy.data.sync.FirestoreSyncService
import com.omkar.dairy.data.sync.SyncPreferences
import com.omkar.dairy.domain.rate.RateProvider
import com.omkar.dairy.domain.repository.AdminRepository
import com.omkar.dairy.domain.repository.AdvanceRepository
import com.omkar.dairy.domain.repository.AnimalFeedRepository
import com.omkar.dairy.domain.repository.AuditRepository
import com.omkar.dairy.domain.repository.BackupRepository
import com.omkar.dairy.domain.repository.CustomerAuthRepository
import com.omkar.dairy.domain.repository.CustomerLedgerRepository
import com.omkar.dairy.domain.repository.CustomerRepository
import com.omkar.dairy.domain.repository.DairyFinanceRepository
import com.omkar.dairy.domain.repository.DairyProfileRepository
import com.omkar.dairy.domain.repository.DashboardRepository
import com.omkar.dairy.domain.repository.HelplineConfigRepository
import com.omkar.dairy.domain.repository.MilkCollectionRepository
import com.omkar.dairy.domain.repository.OperationsRepository
import com.omkar.dairy.domain.repository.OwnerRepository
import com.omkar.dairy.domain.repository.PaymentRepository
import com.omkar.dairy.domain.repository.RateRepository
import com.omkar.dairy.domain.repository.ReceiptRepository
import com.omkar.dairy.domain.repository.RecycleBinRepository
import com.omkar.dairy.domain.repository.ReportRepository
import com.omkar.dairy.domain.repository.SecurityRepository
import com.omkar.dairy.domain.repository.SettingsRepository
import com.omkar.dairy.domain.repository.SyncRepository
import com.omkar.dairy.utils.ConnectivityMonitor

class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val database: OmkarDairyDatabase by lazy {
        OmkarDairyDatabase.getInstance(appContext)
    }

    val cryptoManager: KeystoreCryptoManager by lazy {
        KeystoreCryptoManager()
    }

    val sessionPreferences: SessionPreferences by lazy {
        SessionPreferences(appContext, cryptoManager)
    }

    val rememberedCredentialsStore: RememberedCredentialsStore by lazy {
        RememberedCredentialsStore(appContext, cryptoManager)
    }

    val helplinePreferences: HelplinePreferences by lazy {
        HelplinePreferences(appContext)
    }

    val adminCloudAuthVerifier: com.omkar.dairy.data.admin.AdminCloudAuthVerifier by lazy {
        com.omkar.dairy.data.admin.FirebaseAdminCloudAuthVerifier(appContext)
    }

    val ownerCloudAuthGateway: com.omkar.dairy.data.owner.OwnerCloudAuthGateway by lazy {
        com.omkar.dairy.data.owner.FirebaseOwnerCloudAuthGateway(appContext)
    }

    val pendingRevocationStore: com.omkar.dairy.data.owner.PendingSessionRevocationStore by lazy {
        com.omkar.dairy.data.owner.PendingSessionRevocationStore(appContext)
    }

    val helplineConfigRepository: HelplineConfigRepository by lazy {
        HelplineConfigRepositoryImpl(
            database = database,
            sessionPreferences = sessionPreferences,
            helplinePreferences = helplinePreferences,
            context = appContext,
            adminCloudAuthVerifier = adminCloudAuthVerifier
        )
    }

    val adminRepository: AdminRepository by lazy {
        AdminRepositoryImpl(
            database = database,
            sessionPreferences = sessionPreferences,
            context = appContext,
            adminCloudAuthVerifier = adminCloudAuthVerifier,
            ownerCloudAuthGateway = ownerCloudAuthGateway
        )
    }

    val ownerRepository: OwnerRepository by lazy {
        OwnerRepositoryImpl(
            database = database,
            sessionPreferences = sessionPreferences,
            adminCloudAuthVerifier = adminCloudAuthVerifier,
            context = appContext,
            ownerCloudAuthGateway = ownerCloudAuthGateway,
            pendingRevocationStore = pendingRevocationStore
        )
    }

    val dairyProfileRepository: DairyProfileRepository by lazy {
        DairyProfileRepositoryImpl(appContext, database, sessionPreferences)
    }

    val settingsRepository: SettingsRepository by lazy {
        SettingsRepositoryImpl(database, appContext)
    }

    val dashboardRepository: DashboardRepository by lazy {
        DashboardRepositoryImpl(database)
    }

    val customerRepository: CustomerRepository by lazy {
        CustomerRepositoryImpl(database, appContext, sessionPreferences)
    }

    val rateProvider: RateProvider by lazy {
        RoomRateProvider(database)
    }

    val rateRepository: RateRepository by lazy {
        RateRepositoryImpl(database, rateProvider, appContext, sessionPreferences)
    }

    val milkCollectionRepository: MilkCollectionRepository by lazy {
        MilkCollectionRepositoryImpl(
            database = database,
            rateProvider = rateProvider,
            context = appContext,
            receiptRepositoryProvider = { receiptRepository },
            sessionPreferences = sessionPreferences
        )
    }

    val customerLedgerRepository: CustomerLedgerRepository by lazy {
        CustomerLedgerRepositoryImpl(database, appContext, sessionPreferences)
    }

    val paymentRepository: PaymentRepository by lazy {
        PaymentRepositoryImpl(database, appContext, sessionPreferences)
    }

    val advanceRepository: AdvanceRepository by lazy {
        AdvanceRepositoryImpl(database, appContext, sessionPreferences)
    }

    val customerCloudSlipService: CustomerCloudSlipService by lazy {
        CustomerCloudSlipService(
            context = appContext,
            database = database,
            connectivityMonitor = connectivityMonitor
        )
    }

    val receiptRepository: ReceiptRepository by lazy {
        ReceiptRepositoryImpl(
            context = appContext,
            database = database,
            connectivityMonitor = connectivityMonitor,
            cloudSlipService = customerCloudSlipService,
            sessionPreferences = sessionPreferences
        )
    }

    val customerAuthRepository: CustomerAuthRepository by lazy {
        CustomerAuthRepositoryImpl(
            database = database,
            sessionPreferences = sessionPreferences,
            receiptRepository = receiptRepository,
            context = appContext,
            cloudSlipService = customerCloudSlipService
        )
    }

    val reportRepository: ReportRepository by lazy {
        ReportRepositoryImpl(
            context = appContext,
            database = database,
            sessionPreferences = sessionPreferences,
            dairyFinanceRepository = dairyFinanceRepository
        )
    }

    val connectivityMonitor: ConnectivityMonitor by lazy {
        ConnectivityMonitor(appContext)
    }

    val backupPreferences: BackupPreferences by lazy {
        BackupPreferences(appContext, cryptoManager, sessionPreferences)
    }

    val localBackupService: LocalBackupService by lazy {
        LocalBackupService(appContext)
    }

    val googleDriveBackupService: GoogleDriveBackupService by lazy {
        GoogleDriveBackupService(appContext)
    }

    val firebaseBackupService: FirebaseBackupService by lazy {
        FirebaseBackupService(appContext)
    }

    val backupRepository: BackupRepository by lazy {
        BackupRepositoryImpl(
            context = appContext,
            database = database,
            backupPreferences = backupPreferences,
            localBackupService = localBackupService,
            googleDriveBackupService = googleDriveBackupService,
            firebaseBackupService = firebaseBackupService,
            connectivityMonitor = connectivityMonitor,
            sessionPreferences = sessionPreferences
        )
    }

    val syncPreferences: SyncPreferences by lazy {
        SyncPreferences(appContext)
    }

    val firestoreSyncService: FirestoreSyncService by lazy {
        FirestoreSyncService(
            context = appContext,
            database = database,
            syncPreferences = syncPreferences,
            connectivityMonitor = connectivityMonitor,
            sessionPreferences = sessionPreferences,
            ownerCloudAuthGateway = ownerCloudAuthGateway,
            pendingRevocationStore = pendingRevocationStore
        )
    }

    val conflictResolutionService: ConflictResolutionService by lazy {
        ConflictResolutionService(database)
    }

    val auditRepository: AuditRepository by lazy {
        AuditRepositoryImpl(database)
    }

    val recycleBinRepository: RecycleBinRepository by lazy {
        RecycleBinRepositoryImpl(database, appContext)
    }

    val syncRepository: SyncRepository by lazy {
        SyncRepositoryImpl(
            context = appContext,
            database = database,
            syncPreferences = syncPreferences,
            connectivityMonitor = connectivityMonitor,
            firestoreSyncService = firestoreSyncService,
            conflictResolutionService = conflictResolutionService
        )
    }

    val operationsRepository: OperationsRepository by lazy {
        OperationsRepositoryImpl(database, appContext, sessionPreferences)
    }

    val animalFeedRepository: AnimalFeedRepository by lazy {
        AnimalFeedRepositoryImpl(
            database = database,
            sessionPreferences = sessionPreferences,
            receiptRepository = receiptRepository,
            context = appContext
        )
    }

    val dairyFinanceRepository: DairyFinanceRepository by lazy {
        DairyFinanceRepositoryImpl(
            database = database,
            sessionPreferences = sessionPreferences,
            context = appContext
        )
    }

    val securityRepository: SecurityRepository by lazy {
        SecurityRepositoryImpl(
            database = database,
            sessionPreferences = sessionPreferences,
            backupPreferences = backupPreferences,
            firebaseBackupService = firebaseBackupService,
            ownerCloudAuthGateway = ownerCloudAuthGateway,
            pendingRevocationStore = pendingRevocationStore
        )
    }
}

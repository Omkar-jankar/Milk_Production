package com.omkar.dairy.presentation.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.omkar.dairy.data.local.SessionState
import com.omkar.dairy.di.AppContainer
import com.omkar.dairy.domain.model.AppSettings
import com.omkar.dairy.domain.model.AuthSessionDecision
import com.omkar.dairy.domain.model.CollectionSession
import com.omkar.dairy.domain.model.MilkType
import com.omkar.dairy.domain.model.SessionRole
import com.omkar.dairy.presentation.admin.AdminDashboardScreen
import com.omkar.dairy.presentation.admin.AdminLoginScreen
import com.omkar.dairy.presentation.admin.AdminOwnerDetailScreen
import com.omkar.dairy.presentation.admin.AdminOwnerRegistrationScreen
import com.omkar.dairy.presentation.admin.AdminViewModel
import com.omkar.dairy.presentation.audit.AuditHistoryScreen
import com.omkar.dairy.presentation.audit.AuditViewModel
import com.omkar.dairy.presentation.auth.AuthViewModel
import com.omkar.dairy.presentation.auth.ForgotPasswordScreen
import com.omkar.dairy.presentation.auth.OwnerLoginScreen
import com.omkar.dairy.presentation.backup.BackupDashboardScreen
import com.omkar.dairy.presentation.backup.BackupHistoryScreen
import com.omkar.dairy.presentation.backup.BackupRestoreScreen
import com.omkar.dairy.presentation.backup.BackupSettingsScreen
import com.omkar.dairy.presentation.backup.BackupViewModel
import com.omkar.dairy.presentation.collection.CollectionDetailsScreen
import com.omkar.dairy.presentation.collection.CollectionFilterScreen
import com.omkar.dairy.presentation.collection.CollectionHistoryScreen
import com.omkar.dairy.presentation.collection.CollectionSummaryScreen
import com.omkar.dairy.presentation.collection.MilkCollectionFormScreen
import com.omkar.dairy.presentation.collection.MilkCollectionViewModel
import com.omkar.dairy.presentation.collection.CustomerAttendanceScreen
import com.omkar.dairy.presentation.collection.TodayCollectionScreen
import com.omkar.dairy.presentation.components.ProvideAppLocale
import com.omkar.dairy.presentation.customers.CustomerDetailsScreen
import com.omkar.dairy.presentation.customers.CustomerFormScreen
import com.omkar.dairy.presentation.customers.CustomerListScreen
import com.omkar.dairy.presentation.customers.CustomerSearchFilterScreen
import com.omkar.dairy.presentation.customers.CustomerViewModel
import com.omkar.dairy.presentation.customerportal.CustomerAuthViewModel
import com.omkar.dairy.presentation.customerportal.CustomerDashboardScreen
import com.omkar.dairy.presentation.customerportal.CustomerDashboardViewModel
import com.omkar.dairy.presentation.customerportal.CustomerForgotPasswordScreen
import com.omkar.dairy.presentation.customerportal.CustomerLoginScreen
import androidx.compose.ui.platform.LocalContext
import com.omkar.dairy.presentation.dashboard.DashboardScreen
import com.omkar.dairy.presentation.dashboard.DashboardViewModel
import com.omkar.dairy.presentation.feed.AnimalFeedManagementScreen
import com.omkar.dairy.presentation.feed.AnimalFeedViewModel
import com.omkar.dairy.presentation.finance.AdminFinanceOverviewScreen
import com.omkar.dairy.presentation.finance.DairyFinanceHubScreen
import com.omkar.dairy.presentation.finance.DairyFinanceViewModel
import com.omkar.dairy.presentation.ledger.AdvanceEntryScreen
import com.omkar.dairy.presentation.ledger.AdvanceHistoryScreen
import com.omkar.dairy.presentation.ledger.AdvanceViewModel
import com.omkar.dairy.presentation.ledger.CustomerLedgerDetailScreen
import com.omkar.dairy.presentation.ledger.CustomerLedgerListScreen
import com.omkar.dairy.presentation.ledger.CustomerLedgerViewModel
import com.omkar.dairy.presentation.ledger.CustomerStatementScreen
import com.omkar.dairy.presentation.ledger.MonthlyLedgerSummaryScreen
import com.omkar.dairy.presentation.ledger.PaymentEntryScreen
import com.omkar.dairy.presentation.ledger.PaymentHistoryScreen
import com.omkar.dairy.presentation.ledger.PaymentViewModel
import com.omkar.dairy.presentation.operations.AnimalFeedScreen
import com.omkar.dairy.presentation.operations.DairyExpensesScreen
import com.omkar.dairy.presentation.operations.MilkSalesScreen
import com.omkar.dairy.presentation.operations.OperationsViewModel
import com.omkar.dairy.presentation.profile.DairyProfileScreen
import com.omkar.dairy.presentation.profile.DairyProfileViewModel
import com.omkar.dairy.presentation.rates.PendingRateRecordsScreen
import com.omkar.dairy.presentation.rates.RateChartByTypeScreen
import com.omkar.dairy.presentation.rates.RateChartDashboardScreen
import com.omkar.dairy.presentation.rates.RateChartHistoryScreen
import com.omkar.dairy.presentation.rates.RateChartPreviewScreen
import com.omkar.dairy.presentation.rates.RateEntryFormScreen
import com.omkar.dairy.presentation.rates.RateViewModel
import com.omkar.dairy.presentation.receipts.MessageSharePreviewScreen
import com.omkar.dairy.presentation.receipts.MonthlyStatementGeneratorScreen
import com.omkar.dairy.presentation.receipts.PdfPreviewScreen
import com.omkar.dairy.presentation.receipts.ReceiptHistoryScreen
import com.omkar.dairy.presentation.receipts.ReceiptViewModel
import com.omkar.dairy.presentation.receipts.TenDaySalarySlipScreen
import com.omkar.dairy.presentation.recyclebin.RecycleBinScreen
import com.omkar.dairy.presentation.recyclebin.RecycleBinViewModel
import com.omkar.dairy.presentation.reports.AdvanceReportScreen
import com.omkar.dairy.presentation.reports.AnalyticsDashboardScreen
import com.omkar.dairy.presentation.reports.AnalyticsViewModel
import com.omkar.dairy.presentation.reports.CustomerWiseReportScreen
import com.omkar.dairy.presentation.reports.DailyReportScreen
import com.omkar.dairy.presentation.reports.DairyPerformanceReportScreen
import com.omkar.dairy.presentation.reports.FatSnfAnalysisReportScreen
import com.omkar.dairy.presentation.reports.FeedCustomerLedgerReportScreen
import com.omkar.dairy.presentation.reports.FeedSalesStockReportScreen
import com.omkar.dairy.presentation.reports.FinancialSummaryScreen
import com.omkar.dairy.presentation.reports.MilkTypeReportScreen
import com.omkar.dairy.presentation.reports.MonthlyReportScreen
import com.omkar.dairy.presentation.reports.OutstandingReportScreen
import com.omkar.dairy.presentation.reports.PaymentReportScreen
import com.omkar.dairy.presentation.reports.PeriodComparisonReportScreen
import com.omkar.dairy.presentation.reports.ReportPdfPreviewScreen
import com.omkar.dairy.presentation.reports.ReportViewModel
import com.omkar.dairy.presentation.reports.ReportsDashboardScreen
import com.omkar.dairy.presentation.reports.SessionReportScreen
import com.omkar.dairy.presentation.reports.YearlyReportScreen
import com.omkar.dairy.domain.model.ReportCategory
import com.omkar.dairy.presentation.helper.AppHelperScreen
import com.omkar.dairy.presentation.helper.HelperTargetRoute
import com.omkar.dairy.presentation.security.SecurityDashboardScreen
import com.omkar.dairy.presentation.security.SecurityDashboardViewModel
import com.omkar.dairy.presentation.security.SessionsAndDevicesScreen
import com.omkar.dairy.presentation.settings.SettingsScreen
import com.omkar.dairy.presentation.settings.SettingsViewModel
import com.omkar.dairy.presentation.splash.SplashScreen
import com.omkar.dairy.presentation.splash.SplashViewModel
import com.omkar.dairy.presentation.sync.SyncStatusScreen
import com.omkar.dairy.presentation.sync.SyncViewModel
import com.omkar.dairy.data.local.FreshInstallWelcomeManager
import com.omkar.dairy.presentation.welcome.DeveloperWelcomeScreen
import com.omkar.dairy.presentation.theme.OmkarDairyTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

object OmkarRoutes {
    const val SPLASH = "splash"
    const val DEVELOPER_WELCOME = "welcome/developer_contact"
    const val LOGIN = "owner_login?locked={locked}"
    const val FORGOT_PASSWORD = "forgot_password"
    const val DAIRY_SETUP = "dairy_profile_setup"
    const val DAIRY_EDIT = "dairy_profile_edit"
    const val DASHBOARD = "dashboard"
    const val SETTINGS = "settings"

    // Phase 11: Global Admin Portal Routes
    const val ADMIN_LOGIN = "admin/login"
    const val ADMIN_SETUP = "admin/setup"
    const val ADMIN_DASHBOARD = "admin/dashboard"
    const val ADMIN_OWNER_REGISTER = "admin/owner/register"
    const val ADMIN_OWNER_EDIT = "admin/owner/edit/{ownerId}"
    const val ADMIN_OWNER_DETAIL = "admin/owner/detail/{ownerId}"

    // Phase 12: Customer Portal Routes (Strictly Read-Only, No Self-Signup)
    const val CUSTOMER_LOGIN = "customer/login?locked={locked}"
    const val CUSTOMER_FORGOT_PASSWORD = "customer/forgot_password"
    const val CUSTOMER_DASHBOARD = "customer/dashboard"

    // Phase 2: Customer Management
    const val CUSTOMERS_LIST = "customers"
    const val CUSTOMER_ADD = "customers/add"
    const val CUSTOMER_EDIT = "customers/edit/{customerId}"
    const val CUSTOMER_DETAILS = "customers/details/{customerId}"
    const val CUSTOMER_SEARCH_FILTER = "customers/search_filter"

    // Phase 3: Milk Collection Management
    const val COLLECTIONS_TODAY = "collections/today"
    const val CUSTOMER_ATTENDANCE = "collections/attendance"
    const val COLLECTION_ADD = "collections/add?date={date}&session={session}"
    const val COLLECTION_EDIT = "collections/edit/{collectionId}"
    const val COLLECTION_HISTORY = "collections/history"
    const val COLLECTION_FILTERS = "collections/filters"
    const val COLLECTION_DETAILS = "collections/details/{collectionId}"
    const val COLLECTION_SUMMARY = "collections/summary?date={date}"

    // Phase 4: Fat + SNF Rate Chart Management
    const val RATE_DASHBOARD = "rates/dashboard"
    const val RATE_COW_CHART = "rates/cow"
    const val RATE_BUFFALO_CHART = "rates/buffalo"
    const val RATE_ENTRY_ADD = "rates/entry/add/{rateChartId}"
    const val RATE_ENTRY_EDIT = "rates/entry/edit/{rateEntryId}"
    const val RATE_HISTORY = "rates/history"
    const val RATE_PREVIEW = "rates/preview"
    const val PENDING_RATES = "rates/pending"

    // Phase 5: Customer Ledger, Payment & Advance Management
    const val LEDGER_LIST = "ledger/list"
    const val LEDGER_CUSTOMER_DETAIL = "ledger/customer/{customerId}"
    const val LEDGER_MONTHLY_SUMMARY = "ledger/monthly"
    const val LEDGER_CUSTOMER_STATEMENT = "ledger/statement/{customerId}"
    const val PAYMENT_ENTRY = "ledger/payment/entry?customerId={customerId}"
    const val PAYMENT_HISTORY = "ledger/payment/history?customerId={customerId}"
    const val ADVANCE_ENTRY = "ledger/advance/entry?customerId={customerId}"
    const val ADVANCE_HISTORY = "ledger/advance/history?customerId={customerId}"

    // Phase 6: WhatsApp, SMS, PDF Receipts & Monthly Statements
    const val RECEIPT_HISTORY = "receipts/history?customerId={customerId}"
    const val PDF_PREVIEW = "receipts/pdf/{receiptId}"
    const val MESSAGE_SHARE_PREVIEW = "receipts/share_preview"
    const val MONTHLY_STATEMENT_GENERATOR = "receipts/monthly?customerId={customerId}"
    const val TEN_DAY_SALARY_SLIP = "receipts/ten_day_slip?customerId={customerId}"

    // Phase 7: Reports & Analytics
    const val REPORTS_DASHBOARD = "reports/dashboard"
    const val REPORT_DAILY = "reports/daily"
    const val REPORT_MONTHLY = "reports/monthly"
    const val REPORT_YEARLY = "reports/yearly"
    const val REPORT_CUSTOMER = "reports/customer"
    const val REPORT_COW = "reports/cow"
    const val REPORT_BUFFALO = "reports/buffalo"
    const val REPORT_MORNING = "reports/morning"
    const val REPORT_EVENING = "reports/evening"
    const val REPORT_PAYMENT = "reports/payment"
    const val REPORT_ADVANCE = "reports/advance"
    const val REPORT_OUTSTANDING = "reports/outstanding"
    const val REPORT_FINANCIAL = "reports/financial"
    const val REPORT_PDF_PREVIEW = "reports/pdf_preview"

    // Phase 8: Backup & Restore
    const val BACKUP_DASHBOARD = "backup/dashboard"
    const val BACKUP_RESTORE = "backup/restore"
    const val BACKUP_HISTORY = "backup/history"
    const val BACKUP_SETTINGS = "backup/settings"

    // Phase 9: Audit History, Recycle Bin & Offline Sync
    const val AUDIT_HISTORY = "audit/history"
    const val RECYCLE_BIN = "recycle_bin"
    const val SYNC_STATUS = "sync/status"

    // App Helper & Visual Guide
    const val APP_HELPER = "helper/guide"

    // Operations: Animal Feed, Milk Sales, Dairy Expenses & Finance Hub (Phase 14)
    const val ANIMAL_FEED = "operations/animal_feed"
    const val MILK_SALES = "operations/milk_sales"
    const val DAIRY_EXPENSES = "operations/dairy_expenses"
    const val FINANCE_HUB = "operations/finance_hub?tab={tab}"
    const val ADMIN_FINANCE_OVERVIEW = "admin/finance_overview"

    // Phase 15: Security, Sessions, Advanced Reports & Analytics
    const val SECURITY_DASHBOARD = "security/dashboard"
    const val SESSIONS_DEVICES = "security/sessions_devices"
    const val ANALYTICS_DASHBOARD = "reports/analytics"
    const val REPORT_FAT_SNF = "reports/fat_snf"
    const val REPORT_FEED_SALES_STOCK = "reports/feed_sales_stock"
    const val REPORT_FEED_LEDGER = "reports/feed_ledger"
    const val REPORT_DAIRY_PERFORMANCE = "reports/dairy_performance"
    const val REPORT_PERIOD_COMPARISON = "reports/period_comparison"

    fun financeHubRoute(tab: Int = 0): String = "operations/finance_hub?tab=$tab"

    fun loginRoute(lockedByInactivity: Boolean = false): String =
        "owner_login?locked=$lockedByInactivity"

    fun customerLoginRoute(lockedByInactivity: Boolean = false): String =
        "customer/login?locked=$lockedByInactivity"

    fun adminOwnerEditRoute(ownerId: Long): String = "admin/owner/edit/$ownerId"
    fun adminOwnerDetailRoute(ownerId: Long): String = "admin/owner/detail/$ownerId"

    fun customerEditRoute(customerId: Long): String = "customers/edit/$customerId"
    fun customerDetailsRoute(customerId: Long): String = "customers/details/$customerId"

    fun collectionAddRoute(dateIso: String, session: CollectionSession): String =
        "collections/add?date=$dateIso&session=${session.name}"

    fun collectionEditRoute(collectionId: Long): String = "collections/edit/$collectionId"
    fun collectionDetailsRoute(collectionId: Long): String = "collections/details/$collectionId"
    fun collectionSummaryRoute(dateIso: String): String = "collections/summary?date=$dateIso"

    fun rateEntryAddRoute(rateChartId: Long): String = "rates/entry/add/$rateChartId"
    fun rateEntryEditRoute(rateEntryId: Long): String = "rates/entry/edit/$rateEntryId"

    fun ledgerCustomerDetailRoute(customerId: Long): String = "ledger/customer/$customerId"
    fun ledgerStatementRoute(customerId: Long): String = "ledger/statement/$customerId"
    fun paymentEntryRoute(customerId: Long? = null): String =
        "ledger/payment/entry?customerId=${customerId ?: -1L}"
    fun paymentHistoryRoute(customerId: Long? = null): String =
        "ledger/payment/history?customerId=${customerId ?: -1L}"
    fun advanceEntryRoute(customerId: Long? = null): String =
        "ledger/advance/entry?customerId=${customerId ?: -1L}"
    fun advanceHistoryRoute(customerId: Long? = null): String =
        "ledger/advance/history?customerId=${customerId ?: -1L}"

    fun receiptHistoryRoute(customerId: Long? = null): String =
        "receipts/history?customerId=${customerId ?: -1L}"
    fun pdfPreviewRoute(receiptId: Long): String = "receipts/pdf/$receiptId"
    fun monthlyStatementRoute(customerId: Long? = null): String =
        "receipts/monthly?customerId=${customerId ?: -1L}"
    fun tenDaySalarySlipRoute(customerId: Long? = null): String =
        "receipts/ten_day_slip?customerId=${customerId ?: -1L}"
}

@Composable
fun OmkarDairyAppRoot(container: AppContainer) {
    val settings by container.settingsRepository.observeSettings()
        .collectAsStateWithLifecycle(initialValue = AppSettings())

    ProvideAppLocale(language = settings.language) {
        OmkarDairyTheme(
            themeMode = settings.themeMode,
            language = settings.language
        ) {
            OmkarDairyNavHost(container = container, settings = settings)
        }
    }
}

@Composable
fun OmkarDairyNavHost(
    container: AppContainer,
    settings: AppSettings
) {
    val navController = rememberNavController()
    val scope = rememberCoroutineScope()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val sessionState by container.sessionPreferences.sessionStateFlow
        .collectAsStateWithLifecycle(initialValue = SessionState())
    val activeDairyProfile by container.dairyProfileRepository.observeDairyProfile()
        .collectAsStateWithLifecycle(initialValue = null)

    val adminViewModel: AdminViewModel = viewModel(
        factory = AdminViewModel.Factory(
            adminRepository = container.adminRepository,
            helplineConfigRepository = container.helplineConfigRepository
        )
    )

    val customerViewModel: CustomerViewModel = viewModel(
        factory = CustomerViewModel.Factory(
            customerRepository = container.customerRepository,
            customerAuthRepository = container.customerAuthRepository
        )
    )

    val milkCollectionViewModel: MilkCollectionViewModel = viewModel(
        factory = MilkCollectionViewModel.Factory(
            collectionRepository = container.milkCollectionRepository,
            customerRepository = container.customerRepository,
            settingsRepository = container.settingsRepository
        )
    )

    val rateViewModel: RateViewModel = viewModel(
        factory = RateViewModel.Factory(container.rateRepository)
    )

    val customerLedgerViewModel: CustomerLedgerViewModel = viewModel(
        factory = CustomerLedgerViewModel.Factory(container.customerLedgerRepository)
    )

    val paymentViewModel: PaymentViewModel = viewModel(
        factory = PaymentViewModel.Factory(
            paymentRepository = container.paymentRepository,
            ledgerRepository = container.customerLedgerRepository,
            customerRepository = container.customerRepository
        )
    )

    val advanceViewModel: AdvanceViewModel = viewModel(
        factory = AdvanceViewModel.Factory(
            advanceRepository = container.advanceRepository,
            ledgerRepository = container.customerLedgerRepository,
            customerRepository = container.customerRepository
        )
    )

    val receiptViewModel: ReceiptViewModel = viewModel(
        factory = ReceiptViewModel.Factory(
            receiptRepository = container.receiptRepository,
            customerRepository = container.customerRepository,
            settingsRepository = container.settingsRepository,
            milkCollectionRepository = container.milkCollectionRepository,
            rateProvider = container.rateProvider
        )
    )

    val reportViewModel: ReportViewModel = viewModel(
        factory = ReportViewModel.Factory(
            reportRepository = container.reportRepository,
            customerRepository = container.customerRepository,
            settingsRepository = container.settingsRepository
        )
    )

    val backupViewModel: BackupViewModel = viewModel(
        factory = BackupViewModel.Factory(
            backupRepository = container.backupRepository,
            connectivityMonitor = container.connectivityMonitor
        )
    )

    val auditViewModel: AuditViewModel = viewModel(
        factory = AuditViewModel.Factory(container.auditRepository)
    )

    val recycleBinViewModel: RecycleBinViewModel = viewModel(
        factory = RecycleBinViewModel.Factory(container.recycleBinRepository)
    )

    val syncViewModel: SyncViewModel = viewModel(
        factory = SyncViewModel.Factory(container.syncRepository)
    )

    val operationsViewModel: OperationsViewModel = viewModel(
        factory = OperationsViewModel.Factory(
            operationsRepository = container.operationsRepository,
            customerRepository = container.customerRepository
        )
    )

    val animalFeedViewModel: AnimalFeedViewModel = viewModel(
        factory = AnimalFeedViewModel.Factory(
            feedRepository = container.animalFeedRepository,
            customerRepository = container.customerRepository,
            settingsRepository = container.settingsRepository
        )
    )

    val appContext = LocalContext.current.applicationContext
    val financeViewModel: DairyFinanceViewModel = viewModel(
        factory = DairyFinanceViewModel.Factory(
            financeRepository = container.dairyFinanceRepository,
            settingsRepository = container.settingsRepository,
            context = appContext
        )
    )

    val securityViewModel: SecurityDashboardViewModel = viewModel(
        factory = SecurityDashboardViewModel.Factory(
            securityRepository = container.securityRepository,
            sessionPreferences = container.sessionPreferences
        )
    )

    val analyticsViewModel: AnalyticsViewModel = viewModel(
        factory = AnalyticsViewModel.Factory(
            reportRepository = container.reportRepository,
            settingsRepository = container.settingsRepository,
            securityRepository = container.securityRepository
        )
    )

    val isProtectedRoute = currentRoute in setOf(
        OmkarRoutes.DASHBOARD,
        OmkarRoutes.SETTINGS,
        OmkarRoutes.DAIRY_EDIT,
        OmkarRoutes.DAIRY_SETUP,
        OmkarRoutes.CUSTOMERS_LIST,
        OmkarRoutes.CUSTOMER_ADD,
        OmkarRoutes.CUSTOMER_EDIT,
        OmkarRoutes.CUSTOMER_DETAILS,
        OmkarRoutes.CUSTOMER_SEARCH_FILTER,
        OmkarRoutes.COLLECTIONS_TODAY,
        OmkarRoutes.COLLECTION_ADD,
        OmkarRoutes.COLLECTION_EDIT,
        OmkarRoutes.COLLECTION_HISTORY,
        OmkarRoutes.COLLECTION_FILTERS,
        OmkarRoutes.COLLECTION_DETAILS,
        OmkarRoutes.COLLECTION_SUMMARY,
        OmkarRoutes.RATE_DASHBOARD,
        OmkarRoutes.RATE_COW_CHART,
        OmkarRoutes.RATE_BUFFALO_CHART,
        OmkarRoutes.RATE_ENTRY_ADD,
        OmkarRoutes.RATE_ENTRY_EDIT,
        OmkarRoutes.RATE_HISTORY,
        OmkarRoutes.RATE_PREVIEW,
        OmkarRoutes.PENDING_RATES,
        OmkarRoutes.LEDGER_LIST,
        OmkarRoutes.LEDGER_CUSTOMER_DETAIL,
        OmkarRoutes.LEDGER_MONTHLY_SUMMARY,
        OmkarRoutes.LEDGER_CUSTOMER_STATEMENT,
        OmkarRoutes.PAYMENT_ENTRY,
        OmkarRoutes.PAYMENT_HISTORY,
        OmkarRoutes.ADVANCE_ENTRY,
        OmkarRoutes.ADVANCE_HISTORY,
        OmkarRoutes.RECEIPT_HISTORY,
        OmkarRoutes.PDF_PREVIEW,
        OmkarRoutes.MESSAGE_SHARE_PREVIEW,
        OmkarRoutes.MONTHLY_STATEMENT_GENERATOR,
        OmkarRoutes.TEN_DAY_SALARY_SLIP,
        OmkarRoutes.REPORTS_DASHBOARD,
        OmkarRoutes.REPORT_DAILY,
        OmkarRoutes.REPORT_MONTHLY,
        OmkarRoutes.REPORT_YEARLY,
        OmkarRoutes.REPORT_CUSTOMER,
        OmkarRoutes.REPORT_COW,
        OmkarRoutes.REPORT_BUFFALO,
        OmkarRoutes.REPORT_MORNING,
        OmkarRoutes.REPORT_EVENING,
        OmkarRoutes.REPORT_PAYMENT,
        OmkarRoutes.REPORT_ADVANCE,
        OmkarRoutes.REPORT_OUTSTANDING,
        OmkarRoutes.REPORT_FINANCIAL,
        OmkarRoutes.REPORT_FAT_SNF,
        OmkarRoutes.REPORT_FEED_SALES_STOCK,
        OmkarRoutes.REPORT_FEED_LEDGER,
        OmkarRoutes.REPORT_PERIOD_COMPARISON,
        OmkarRoutes.BACKUP_DASHBOARD,
        OmkarRoutes.BACKUP_RESTORE,
        OmkarRoutes.BACKUP_HISTORY,
        OmkarRoutes.BACKUP_SETTINGS,
        OmkarRoutes.AUDIT_HISTORY,
        OmkarRoutes.RECYCLE_BIN,
        OmkarRoutes.SYNC_STATUS,
        OmkarRoutes.ANIMAL_FEED,
        OmkarRoutes.MILK_SALES,
        OmkarRoutes.DAIRY_EXPENSES,
        OmkarRoutes.FINANCE_HUB,
        OmkarRoutes.APP_HELPER
    )

    val isAdminProtectedRoute = currentRoute in setOf(
        OmkarRoutes.ADMIN_DASHBOARD,
        OmkarRoutes.ADMIN_OWNER_REGISTER,
        OmkarRoutes.ADMIN_OWNER_EDIT,
        OmkarRoutes.ADMIN_OWNER_DETAIL,
        OmkarRoutes.ADMIN_FINANCE_OVERVIEW
    )

    val isCustomerProtectedRoute = currentRoute == OmkarRoutes.CUSTOMER_DASHBOARD

    val isSecurityDashboardRoute = currentRoute == OmkarRoutes.SECURITY_DASHBOARD
    val isSessionsDevicesRoute = currentRoute == OmkarRoutes.SESSIONS_DEVICES
    val isAnalyticsOrPerformanceRoute = currentRoute in setOf(
        OmkarRoutes.ANALYTICS_DASHBOARD,
        OmkarRoutes.REPORT_DAIRY_PERFORMANCE,
        OmkarRoutes.REPORT_PDF_PREVIEW
    )

    val anyProtectedRoute = isProtectedRoute ||
        isAdminProtectedRoute ||
        isCustomerProtectedRoute ||
        isSecurityDashboardRoute ||
        isSessionsDevicesRoute ||
        isAnalyticsOrPerformanceRoute

    // Role-based route guards: strict 3-role separation across ADMIN, OWNER, CUSTOMER
    LaunchedEffect(currentRoute, sessionState) {
        if (currentRoute == null || currentRoute == OmkarRoutes.SPLASH) return@LaunchedEffect
        when {
            isAdminProtectedRoute && (!sessionState.isLoggedIn || sessionState.role != SessionRole.ADMIN) -> {
                val target = when {
                    sessionState.isLoggedIn && sessionState.role == SessionRole.OWNER -> OmkarRoutes.DASHBOARD
                    sessionState.isLoggedIn && sessionState.role == SessionRole.CUSTOMER -> OmkarRoutes.CUSTOMER_DASHBOARD
                    else -> OmkarRoutes.loginRoute(sessionState.lockedByInactivity)
                }
                navController.navigate(target) {
                    popUpTo(0) { inclusive = true }
                }
            }
            isCustomerProtectedRoute && (!sessionState.isLoggedIn || sessionState.role != SessionRole.CUSTOMER) -> {
                val target = when {
                    sessionState.isLoggedIn && sessionState.role == SessionRole.OWNER -> OmkarRoutes.DASHBOARD
                    sessionState.isLoggedIn && sessionState.role == SessionRole.ADMIN -> OmkarRoutes.ADMIN_DASHBOARD
                    else -> OmkarRoutes.loginRoute(sessionState.lockedByInactivity)
                }
                navController.navigate(target) {
                    popUpTo(0) { inclusive = true }
                }
            }
            isSecurityDashboardRoute && (!sessionState.isLoggedIn || sessionState.role == SessionRole.CUSTOMER) -> {
                val target = when {
                    sessionState.isLoggedIn && sessionState.role == SessionRole.CUSTOMER -> OmkarRoutes.CUSTOMER_DASHBOARD
                    else -> OmkarRoutes.loginRoute(sessionState.lockedByInactivity)
                }
                navController.navigate(target) {
                    popUpTo(0) { inclusive = true }
                }
            }
            isAnalyticsOrPerformanceRoute && (!sessionState.isLoggedIn || (sessionState.role != SessionRole.OWNER && sessionState.role != SessionRole.ADMIN)) -> {
                val target = when {
                    sessionState.isLoggedIn && sessionState.role == SessionRole.CUSTOMER -> OmkarRoutes.CUSTOMER_DASHBOARD
                    else -> OmkarRoutes.loginRoute(sessionState.lockedByInactivity)
                }
                navController.navigate(target) {
                    popUpTo(0) { inclusive = true }
                }
            }
            isSessionsDevicesRoute && (!sessionState.isLoggedIn || sessionState.role == SessionRole.NONE) -> {
                navController.navigate(OmkarRoutes.loginRoute(sessionState.lockedByInactivity)) {
                    popUpTo(0) { inclusive = true }
                }
            }
            isProtectedRoute && (!sessionState.isLoggedIn || sessionState.role != SessionRole.OWNER) -> {
                val target = when {
                    sessionState.isLoggedIn && sessionState.role == SessionRole.CUSTOMER -> OmkarRoutes.CUSTOMER_DASHBOARD
                    sessionState.isLoggedIn && sessionState.role == SessionRole.ADMIN -> OmkarRoutes.ADMIN_DASHBOARD
                    else -> OmkarRoutes.loginRoute(sessionState.lockedByInactivity)
                }
                navController.navigate(target) {
                    popUpTo(0) { inclusive = true }
                }
            }
        }
    }

    // Enforce inactivity auto-lock on lifecycle resume and periodic checks while on protected screens
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, anyProtectedRoute, isAdminProtectedRoute, isCustomerProtectedRoute, sessionState.role) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && anyProtectedRoute) {
                scope.launch {
                    if (container.ownerRepository.isSessionTimedOut()) {
                        when {
                            isAdminProtectedRoute || sessionState.role == SessionRole.ADMIN -> {
                                container.adminRepository.logoutAdmin(lockedByInactivity = true)
                                navController.navigate(OmkarRoutes.loginRoute(lockedByInactivity = true)) {
                                    popUpTo(0) { inclusive = true }
                                }
                            }
                            isCustomerProtectedRoute || sessionState.role == SessionRole.CUSTOMER -> {
                                container.customerAuthRepository.logoutCustomer(lockedByInactivity = true)
                                navController.navigate(OmkarRoutes.loginRoute(lockedByInactivity = true)) {
                                    popUpTo(0) { inclusive = true }
                                }
                            }
                            else -> {
                                container.ownerRepository.logout(lockedByInactivity = true)
                                navController.navigate(OmkarRoutes.loginRoute(lockedByInactivity = true)) {
                                    popUpTo(0) { inclusive = true }
                                }
                            }
                        }
                    } else if (sessionState.role == SessionRole.OWNER) {
                        val localValidation = com.omkar.dairy.data.security.SecurityCoordinator.validateCurrentOwnerSession(
                            database = container.database,
                            sessionPreferences = container.sessionPreferences,
                            featureName = "navigation_resume",
                            recordAuditOnFailure = true
                        )
                        if (localValidation is com.omkar.dairy.data.security.SecurityCoordinator.LocalSessionValidationResult.Invalid) {
                            container.sessionPreferences.clearSession(lockedByInactivity = false)
                            navController.navigate(OmkarRoutes.loginRoute(lockedByInactivity = false)) {
                                popUpTo(0) { inclusive = true }
                            }
                        }
                    }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(anyProtectedRoute, isAdminProtectedRoute, isCustomerProtectedRoute, sessionState.role) {
        while (anyProtectedRoute) {
            delay(30_000L)
            if (container.ownerRepository.isSessionTimedOut()) {
                when {
                    isAdminProtectedRoute || sessionState.role == SessionRole.ADMIN -> {
                        container.adminRepository.logoutAdmin(lockedByInactivity = true)
                        navController.navigate(OmkarRoutes.loginRoute(lockedByInactivity = true)) {
                            popUpTo(0) { inclusive = true }
                        }
                    }
                    isCustomerProtectedRoute || sessionState.role == SessionRole.CUSTOMER -> {
                        container.customerAuthRepository.logoutCustomer(lockedByInactivity = true)
                        navController.navigate(OmkarRoutes.loginRoute(lockedByInactivity = true)) {
                            popUpTo(0) { inclusive = true }
                        }
                    }
                    else -> {
                        container.ownerRepository.logout(lockedByInactivity = true)
                        navController.navigate(OmkarRoutes.loginRoute(lockedByInactivity = true)) {
                            popUpTo(0) { inclusive = true }
                        }
                    }
                }
                break
            }
        }
    }

    NavHost(
        navController = navController,
        startDestination = OmkarRoutes.SPLASH
    ) {
        composable(OmkarRoutes.SPLASH) {
            val vm: SplashViewModel = viewModel(
                factory = SplashViewModel.Factory(
                    ownerRepository = container.ownerRepository,
                    settingsRepository = container.settingsRepository
                )
            )
            SplashScreen(
                viewModel = vm,
                onNavigate = { decision ->
                    val showWelcome = FreshInstallWelcomeManager.shouldShowWelcome(appContext)
                    val target = when (decision) {
                        AuthSessionDecision.NeedsRegistration -> {
                            if (showWelcome) OmkarRoutes.DEVELOPER_WELCOME else OmkarRoutes.loginRoute(false)
                        }
                        is AuthSessionDecision.NeedsLogin -> {
                            if (showWelcome && !decision.lockedByInactivity) {
                                OmkarRoutes.DEVELOPER_WELCOME
                            } else {
                                OmkarRoutes.loginRoute(decision.lockedByInactivity)
                            }
                        }
                        AuthSessionDecision.NeedsDairyProfileSetup -> {
                            FreshInstallWelcomeManager.markFirstLoginCompleted(appContext)
                            OmkarRoutes.DAIRY_SETUP
                        }
                        AuthSessionDecision.Authenticated -> {
                            FreshInstallWelcomeManager.markFirstLoginCompleted(appContext)
                            OmkarRoutes.DASHBOARD
                        }
                        AuthSessionDecision.AdminAuthenticated -> {
                            FreshInstallWelcomeManager.markFirstLoginCompleted(appContext)
                            OmkarRoutes.ADMIN_DASHBOARD
                        }
                        AuthSessionDecision.CustomerAuthenticated -> {
                            FreshInstallWelcomeManager.markFirstLoginCompleted(appContext)
                            OmkarRoutes.CUSTOMER_DASHBOARD
                        }
                    }
                    navController.navigate(target) {
                        popUpTo(OmkarRoutes.SPLASH) { inclusive = true }
                    }
                }
            )
        }

        composable(OmkarRoutes.DEVELOPER_WELCOME) {
            DeveloperWelcomeScreen(
                onContinueToLogin = {
                    // Do NOT mark onboarding completed here; keep DEVELOPER_WELCOME on the
                    // backstack so Back from Login returns here until first successful login.
                    navController.navigate(OmkarRoutes.loginRoute(false)) {
                        launchSingleTop = true
                    }
                }
            )
        }

        composable(
            route = OmkarRoutes.LOGIN,
            arguments = listOf(
                navArgument("locked") {
                    type = NavType.BoolType
                    defaultValue = false
                }
            )
        ) { entry ->
            val locked = entry.arguments?.getBoolean("locked") == true
            val vm: AuthViewModel = viewModel(
                factory = AuthViewModel.Factory(
                    ownerRepository = container.ownerRepository,
                    dairyProfileRepository = container.dairyProfileRepository,
                    rememberedCredentialsStore = container.rememberedCredentialsStore
                )
            )
            OwnerLoginScreen(
                viewModel = vm,
                lockedByInactivity = locked,
                onLoginToDashboard = {
                    FreshInstallWelcomeManager.markFirstLoginCompleted(appContext)
                    navController.navigate(OmkarRoutes.DASHBOARD) {
                        popUpTo(0) { inclusive = true }
                    }
                },
                onLoginToDairySetup = {
                    FreshInstallWelcomeManager.markFirstLoginCompleted(appContext)
                    navController.navigate(OmkarRoutes.DAIRY_SETUP) {
                        popUpTo(0) { inclusive = true }
                    }
                },
                onLoginToAdminDashboard = {
                    FreshInstallWelcomeManager.markFirstLoginCompleted(appContext)
                    navController.navigate(OmkarRoutes.ADMIN_DASHBOARD) {
                        popUpTo(0) { inclusive = true }
                    }
                },
                onLoginToCustomerDashboard = {
                    FreshInstallWelcomeManager.markFirstLoginCompleted(appContext)
                    navController.navigate(OmkarRoutes.CUSTOMER_DASHBOARD) {
                        popUpTo(0) { inclusive = true }
                    }
                },
                onForgotPassword = {
                    navController.navigate(OmkarRoutes.FORGOT_PASSWORD)
                }
            )
        }

        composable(OmkarRoutes.FORGOT_PASSWORD) {
            val vm: AuthViewModel = viewModel(
                factory = AuthViewModel.Factory(
                    ownerRepository = container.ownerRepository,
                    dairyProfileRepository = container.dairyProfileRepository
                )
            )
            ForgotPasswordScreen(
                viewModel = vm,
                onNavigateBack = { navController.popBackStack() }
            )
        }

        // Phase 12: Customer Login, OTP Forgot Password & Strictly Read-Only Portal
        composable(
            route = OmkarRoutes.CUSTOMER_LOGIN,
            arguments = listOf(
                navArgument("locked") {
                    type = NavType.BoolType
                    defaultValue = false
                }
            )
        ) { entry ->
            val locked = entry.arguments?.getBoolean("locked") == true
            val vm: CustomerAuthViewModel = viewModel(
                factory = CustomerAuthViewModel.Factory(
                    customerAuthRepository = container.customerAuthRepository,
                    ownerRepository = container.ownerRepository
                )
            )
            CustomerLoginScreen(
                viewModel = vm,
                lockedByInactivity = locked,
                onLoginSuccess = {
                    FreshInstallWelcomeManager.markFirstLoginCompleted(appContext)
                    navController.navigate(OmkarRoutes.CUSTOMER_DASHBOARD) {
                        popUpTo(0) { inclusive = true }
                    }
                },
                onForgotPassword = {
                    navController.navigate(OmkarRoutes.CUSTOMER_FORGOT_PASSWORD)
                },
                onBackToOwnerLogin = {
                    if (!navController.popBackStack()) {
                        navController.navigate(OmkarRoutes.loginRoute(false)) {
                            popUpTo(0) { inclusive = true }
                        }
                    }
                }
            )
        }

        composable(OmkarRoutes.CUSTOMER_FORGOT_PASSWORD) {
            val vm: CustomerAuthViewModel = viewModel(
                factory = CustomerAuthViewModel.Factory(
                    customerAuthRepository = container.customerAuthRepository,
                    ownerRepository = container.ownerRepository
                )
            )
            CustomerForgotPasswordScreen(
                viewModel = vm,
                onNavigateBack = { navController.popBackStack() }
            )
        }

        composable(OmkarRoutes.CUSTOMER_DASHBOARD) {
            val vm: CustomerDashboardViewModel = viewModel(
                factory = CustomerDashboardViewModel.Factory(
                    customerAuthRepository = container.customerAuthRepository,
                    syncRepository = container.syncRepository,
                    connectivityMonitor = container.connectivityMonitor,
                    helplineConfigRepository = container.helplineConfigRepository
                )
            )
            CustomerDashboardScreen(
                viewModel = vm,
                settings = settings,
                onLoggedOut = {
                    navController.navigate(OmkarRoutes.loginRoute(false)) {
                        popUpTo(0) { inclusive = true }
                    }
                },
                onOpenSessionsAndDevices = {
                    navController.navigate(OmkarRoutes.SESSIONS_DEVICES)
                }
            )
        }

        // Phase 11: Admin Portal Composables
        composable(OmkarRoutes.ADMIN_LOGIN) {
            AdminLoginScreen(
                viewModel = adminViewModel,
                onNavigateBack = {
                    if (!navController.popBackStack()) {
                        navController.navigate(OmkarRoutes.loginRoute(false)) {
                            popUpTo(0) { inclusive = true }
                        }
                    }
                },
                onAdminAuthenticated = {
                    FreshInstallWelcomeManager.markFirstLoginCompleted(appContext)
                    navController.navigate(OmkarRoutes.ADMIN_DASHBOARD) {
                        popUpTo(0) { inclusive = true }
                    }
                }
            )
        }

        composable(OmkarRoutes.ADMIN_SETUP) {
            com.omkar.dairy.presentation.admin.AdminSetupScreen(
                viewModel = adminViewModel,
                onNavigateBack = {
                    navController.popBackStack()
                },
                onSetupComplete = {
                    navController.navigate(OmkarRoutes.loginRoute(false)) {
                        popUpTo(0) { inclusive = true }
                    }
                }
            )
        }

        composable(OmkarRoutes.ADMIN_DASHBOARD) {
            AdminDashboardScreen(
                viewModel = adminViewModel,
                onRegisterOwner = {
                    navController.navigate(OmkarRoutes.ADMIN_OWNER_REGISTER)
                },
                onOpenOwnerDetail = { ownerId ->
                    navController.navigate(OmkarRoutes.adminOwnerDetailRoute(ownerId))
                },
                onLoggedOut = {
                    navController.navigate(OmkarRoutes.loginRoute(false)) {
                        popUpTo(0) { inclusive = true }
                    }
                },
                onOpenAdminFinance = {
                    navController.navigate(OmkarRoutes.ADMIN_FINANCE_OVERVIEW)
                },
                onOpenSecurityDashboard = {
                    navController.navigate(OmkarRoutes.SECURITY_DASHBOARD)
                },
                onOpenAnalytics = {
                    navController.navigate(OmkarRoutes.ANALYTICS_DASHBOARD)
                }
            )
        }

        composable(OmkarRoutes.ADMIN_FINANCE_OVERVIEW) {
            AdminFinanceOverviewScreen(
                viewModel = financeViewModel,
                onBack = { navController.popBackStack() }
            )
        }

        composable(OmkarRoutes.ADMIN_OWNER_REGISTER) {
            AdminOwnerRegistrationScreen(
                viewModel = adminViewModel,
                editingOwnerId = null,
                onBack = { navController.popBackStack() },
                onSavedSuccess = { newOwnerId ->
                    navController.navigate(OmkarRoutes.adminOwnerDetailRoute(newOwnerId)) {
                        popUpTo(OmkarRoutes.ADMIN_OWNER_REGISTER) { inclusive = true }
                    }
                }
            )
        }

        composable(
            route = OmkarRoutes.ADMIN_OWNER_EDIT,
            arguments = listOf(navArgument("ownerId") { type = NavType.LongType })
        ) { entry ->
            val ownerId = entry.arguments?.getLong("ownerId") ?: return@composable
            AdminOwnerRegistrationScreen(
                viewModel = adminViewModel,
                editingOwnerId = ownerId,
                onBack = { navController.popBackStack() },
                onSavedSuccess = { navController.popBackStack() }
            )
        }

        composable(
            route = OmkarRoutes.ADMIN_OWNER_DETAIL,
            arguments = listOf(navArgument("ownerId") { type = NavType.LongType })
        ) { entry ->
            val ownerId = entry.arguments?.getLong("ownerId") ?: return@composable
            AdminOwnerDetailScreen(
                viewModel = adminViewModel,
                ownerId = ownerId,
                onBack = { navController.popBackStack() },
                onEditOwner = { id ->
                    navController.navigate(OmkarRoutes.adminOwnerEditRoute(id))
                }
            )
        }

        composable(OmkarRoutes.DAIRY_SETUP) {
            val vm: DairyProfileViewModel = viewModel(
                factory = DairyProfileViewModel.Factory(
                    dairyProfileRepository = container.dairyProfileRepository,
                    ownerRepository = container.ownerRepository
                )
            )
            DairyProfileScreen(
                viewModel = vm,
                isEditMode = false,
                onSaved = {
                    navController.navigate(OmkarRoutes.DASHBOARD) {
                        popUpTo(OmkarRoutes.DAIRY_SETUP) { inclusive = true }
                    }
                }
            )
        }

        composable(OmkarRoutes.DAIRY_EDIT) {
            val vm: DairyProfileViewModel = viewModel(
                factory = DairyProfileViewModel.Factory(
                    dairyProfileRepository = container.dairyProfileRepository,
                    ownerRepository = container.ownerRepository
                )
            )
            DairyProfileScreen(
                viewModel = vm,
                isEditMode = true,
                onBack = { navController.popBackStack() },
                onSaved = { navController.popBackStack() }
            )
        }

        composable(OmkarRoutes.DASHBOARD) {
            val vm: DashboardViewModel = viewModel(
                factory = DashboardViewModel.Factory(
                    dairyProfileRepository = container.dairyProfileRepository,
                    dashboardRepository = container.dashboardRepository,
                    settingsRepository = container.settingsRepository,
                    connectivityMonitor = container.connectivityMonitor,
                    dairyFinanceRepository = container.dairyFinanceRepository,
                    ownerRepository = container.ownerRepository,
                    helplineConfigRepository = container.helplineConfigRepository
                )
            )
            DashboardScreen(
                viewModel = vm,
                onOpenSettings = { navController.navigate(OmkarRoutes.SETTINGS) },
                onEditDairyProfile = { navController.navigate(OmkarRoutes.DAIRY_EDIT) },
                onOpenProducers = { navController.navigate(OmkarRoutes.CUSTOMERS_LIST) },
                onOpenCollection = { navController.navigate(OmkarRoutes.COLLECTIONS_TODAY) },
                onOpenRateChart = { navController.navigate(OmkarRoutes.RATE_DASHBOARD) },
                onOpenCustomerLedger = { navController.navigate(OmkarRoutes.LEDGER_LIST) },
                onOpenAdvances = { navController.navigate(OmkarRoutes.advanceHistoryRoute(null)) },
                onOpenReceiptHistory = {
                    receiptViewModel.resetHistoryFilters()
                    navController.navigate(OmkarRoutes.receiptHistoryRoute(null))
                },
                onOpenMonthlyStatementPdf = {
                    navController.navigate(OmkarRoutes.monthlyStatementRoute(null))
                },
                onOpenReports = {
                    navController.navigate(OmkarRoutes.REPORTS_DASHBOARD)
                },
                onOpenBackup = {
                    navController.navigate(OmkarRoutes.BACKUP_DASHBOARD)
                },
                onOpenAuditHistory = {
                    navController.navigate(OmkarRoutes.AUDIT_HISTORY)
                },
                onOpenRecycleBin = {
                    navController.navigate(OmkarRoutes.RECYCLE_BIN)
                },
                onOpenSyncStatus = {
                    navController.navigate(OmkarRoutes.SYNC_STATUS)
                },
                onOpenHelper = {
                    navController.navigate(OmkarRoutes.APP_HELPER)
                },
                onOpenTenDaySlip = {
                    navController.navigate(OmkarRoutes.tenDaySalarySlipRoute(null))
                },
                onOpenAnimalFeed = {
                    navController.navigate(OmkarRoutes.ANIMAL_FEED)
                },
                onOpenMilkSales = {
                    navController.navigate(OmkarRoutes.MILK_SALES)
                },
                onOpenExpenses = {
                    navController.navigate(OmkarRoutes.financeHubRoute(0))
                },
                onOpenFinanceHub = { tab ->
                    navController.navigate(OmkarRoutes.financeHubRoute(tab))
                },
                onOpenAnalytics = {
                    navController.navigate(OmkarRoutes.ANALYTICS_DASHBOARD)
                },
                onOpenAttendance = {
                    navController.navigate(OmkarRoutes.CUSTOMER_ATTENDANCE)
                },
                onLoggedOut = {
                    navController.navigate(OmkarRoutes.loginRoute(lockedByInactivity = false)) {
                        popUpTo(0) { inclusive = true }
                    }
                }
            )
        }

        composable(OmkarRoutes.SETTINGS) {
            val vm: SettingsViewModel = viewModel(
                factory = SettingsViewModel.Factory(
                    ownerRepository = container.ownerRepository,
                    dairyProfileRepository = container.dairyProfileRepository,
                    settingsRepository = container.settingsRepository,
                    helplineConfigRepository = container.helplineConfigRepository
                )
            )
            SettingsScreen(
                viewModel = vm,
                onBack = { navController.popBackStack() },
                onEditDairyProfile = { navController.navigate(OmkarRoutes.DAIRY_EDIT) },
                onOpenBackup = { navController.navigate(OmkarRoutes.BACKUP_DASHBOARD) },
                onOpenAuditHistory = { navController.navigate(OmkarRoutes.AUDIT_HISTORY) },
                onOpenRecycleBin = { navController.navigate(OmkarRoutes.RECYCLE_BIN) },
                onOpenSyncStatus = { navController.navigate(OmkarRoutes.SYNC_STATUS) },
                onOpenSecurityDashboard = { navController.navigate(OmkarRoutes.SECURITY_DASHBOARD) },
                onOpenSessionsAndDevices = { navController.navigate(OmkarRoutes.SESSIONS_DEVICES) },
                onLoggedOut = {
                    navController.navigate(OmkarRoutes.loginRoute(lockedByInactivity = false)) {
                        popUpTo(0) { inclusive = true }
                    }
                }
            )
        }

        // Phase 2: Customer Management Routes
        composable(OmkarRoutes.CUSTOMERS_LIST) {
            CustomerListScreen(
                viewModel = customerViewModel,
                onBack = { navController.popBackStack() },
                onAddCustomer = { navController.navigate(OmkarRoutes.CUSTOMER_ADD) },
                onOpenCustomerDetails = { id ->
                    navController.navigate(OmkarRoutes.customerDetailsRoute(id))
                },
                onOpenSearchFilter = { navController.navigate(OmkarRoutes.CUSTOMER_SEARCH_FILTER) }
            )
        }

        composable(OmkarRoutes.CUSTOMER_ADD) {
            CustomerFormScreen(
                viewModel = customerViewModel,
                customerId = null,
                onBack = { navController.popBackStack() },
                onSavedSuccess = { newId ->
                    navController.navigate(OmkarRoutes.customerDetailsRoute(newId)) {
                        popUpTo(OmkarRoutes.CUSTOMER_ADD) { inclusive = true }
                    }
                }
            )
        }

        composable(
            route = OmkarRoutes.CUSTOMER_EDIT,
            arguments = listOf(navArgument("customerId") { type = NavType.LongType })
        ) { entry ->
            val customerId = entry.arguments?.getLong("customerId") ?: return@composable
            CustomerFormScreen(
                viewModel = customerViewModel,
                customerId = customerId,
                onBack = { navController.popBackStack() },
                onSavedSuccess = { navController.popBackStack() }
            )
        }

        composable(
            route = OmkarRoutes.CUSTOMER_DETAILS,
            arguments = listOf(navArgument("customerId") { type = NavType.LongType })
        ) { entry ->
            val customerId = entry.arguments?.getLong("customerId") ?: return@composable
            CustomerDetailsScreen(
                viewModel = customerViewModel,
                customerId = customerId,
                settings = settings,
                onBack = { navController.popBackStack() },
                onEditCustomer = { id ->
                    navController.navigate(OmkarRoutes.customerEditRoute(id))
                },
                onOpenCustomerCollectionHistory = { id ->
                    milkCollectionViewModel.openHistoryForCustomer(id)
                    navController.navigate(OmkarRoutes.COLLECTION_HISTORY)
                },
                onOpenCustomerLedger = { id ->
                    customerLedgerViewModel.resetDetailDateFilter()
                    navController.navigate(OmkarRoutes.ledgerCustomerDetailRoute(id))
                },
                onOpenCustomerAdvances = { id ->
                    navController.navigate(OmkarRoutes.advanceHistoryRoute(id))
                },
                onOpenCustomerPayments = { id ->
                    navController.navigate(OmkarRoutes.paymentHistoryRoute(id))
                },
                onOpenMonthlyStatementPdf = { id ->
                    navController.navigate(OmkarRoutes.monthlyStatementRoute(id))
                },
                onOpenCustomerReceipts = { id ->
                    receiptViewModel.resetHistoryFilters()
                    receiptViewModel.updateHistoryCustomer(id)
                    navController.navigate(OmkarRoutes.receiptHistoryRoute(id))
                }
            )
        }

        composable(OmkarRoutes.CUSTOMER_SEARCH_FILTER) {
            CustomerSearchFilterScreen(
                viewModel = customerViewModel,
                onBack = { navController.popBackStack() },
                onOpenCustomerDetails = { id ->
                    navController.navigate(OmkarRoutes.customerDetailsRoute(id))
                }
            )
        }

        // Phase 3: Milk Collection Management Routes
        composable(OmkarRoutes.COLLECTIONS_TODAY) {
            TodayCollectionScreen(
                viewModel = milkCollectionViewModel,
                onBack = { navController.popBackStack() },
                onAddCollection = { dateIso, session ->
                    navController.navigate(OmkarRoutes.collectionAddRoute(dateIso, session))
                },
                onOpenDetails = { id ->
                    navController.navigate(OmkarRoutes.collectionDetailsRoute(id))
                },
                onOpenHistory = {
                    milkCollectionViewModel.resetHistoryFilters()
                    navController.navigate(OmkarRoutes.COLLECTION_HISTORY)
                },
                onOpenSummary = { dateIso ->
                    navController.navigate(OmkarRoutes.collectionSummaryRoute(dateIso))
                },
                onOpenPendingRates = {
                    navController.navigate(OmkarRoutes.PENDING_RATES)
                },
                onOpenAttendance = {
                    navController.navigate(OmkarRoutes.CUSTOMER_ATTENDANCE)
                }
            )
        }

        composable(OmkarRoutes.CUSTOMER_ATTENDANCE) {
            CustomerAttendanceScreen(
                viewModel = milkCollectionViewModel,
                onBack = { navController.popBackStack() }
            )
        }

        composable(
            route = OmkarRoutes.COLLECTION_ADD,
            arguments = listOf(
                navArgument("date") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument("session") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                }
            )
        ) { entry ->
            val dateArg = entry.arguments?.getString("date")
            val sessionArg = entry.arguments?.getString("session")?.let { CollectionSession.fromCode(it) }
            MilkCollectionFormScreen(
                viewModel = milkCollectionViewModel,
                collectionId = null,
                initialDateIso = dateArg,
                initialSession = sessionArg,
                onBack = { navController.popBackStack() },
                onSavedSuccess = { newId ->
                    navController.navigate(OmkarRoutes.collectionDetailsRoute(newId)) {
                        popUpTo(OmkarRoutes.COLLECTION_ADD) { inclusive = true }
                    }
                },
                onOpenRateChart = { navController.navigate(OmkarRoutes.RATE_DASHBOARD) }
            )
        }

        composable(
            route = OmkarRoutes.COLLECTION_EDIT,
            arguments = listOf(navArgument("collectionId") { type = NavType.LongType })
        ) { entry ->
            val collectionId = entry.arguments?.getLong("collectionId") ?: return@composable
            MilkCollectionFormScreen(
                viewModel = milkCollectionViewModel,
                collectionId = collectionId,
                initialDateIso = null,
                initialSession = null,
                onBack = { navController.popBackStack() },
                onSavedSuccess = { navController.popBackStack() },
                onOpenRateChart = { navController.navigate(OmkarRoutes.RATE_DASHBOARD) }
            )
        }

        composable(OmkarRoutes.COLLECTION_HISTORY) {
            CollectionHistoryScreen(
                viewModel = milkCollectionViewModel,
                onBack = { navController.popBackStack() },
                onOpenFilters = { navController.navigate(OmkarRoutes.COLLECTION_FILTERS) },
                onOpenDetails = { id ->
                    navController.navigate(OmkarRoutes.collectionDetailsRoute(id))
                }
            )
        }

        composable(OmkarRoutes.COLLECTION_FILTERS) {
            CollectionFilterScreen(
                viewModel = milkCollectionViewModel,
                onBack = { navController.popBackStack() },
                onApply = { navController.popBackStack() }
            )
        }

        composable(
            route = OmkarRoutes.COLLECTION_DETAILS,
            arguments = listOf(navArgument("collectionId") { type = NavType.LongType })
        ) { entry ->
            val collectionId = entry.arguments?.getLong("collectionId") ?: return@composable
            CollectionDetailsScreen(
                viewModel = milkCollectionViewModel,
                collectionId = collectionId,
                settings = settings,
                onBack = { navController.popBackStack() },
                onEditCollection = { id ->
                    navController.navigate(OmkarRoutes.collectionEditRoute(id))
                },
                onGenerateReceiptPdf = { id ->
                    receiptViewModel.openMilkCollectionPdf(id) { receiptId ->
                        navController.navigate(OmkarRoutes.pdfPreviewRoute(receiptId))
                    }
                },
                onShareCollection = { id ->
                    receiptViewModel.prepareCollectionShareDraft(id) {
                        navController.navigate(OmkarRoutes.MESSAGE_SHARE_PREVIEW)
                    }
                },
                onOpenCorrectedCollection = { correctedId ->
                    navController.navigate(OmkarRoutes.collectionDetailsRoute(correctedId)) {
                        popUpTo(OmkarRoutes.COLLECTION_DETAILS) { inclusive = true }
                    }
                }
            )
        }

        composable(
            route = OmkarRoutes.COLLECTION_SUMMARY,
            arguments = listOf(
                navArgument("date") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                }
            )
        ) { entry ->
            val dateArg = entry.arguments?.getString("date")
            CollectionSummaryScreen(
                viewModel = milkCollectionViewModel,
                initialDateIso = dateArg,
                onBack = { navController.popBackStack() }
            )
        }

        // Phase 4: Fat + SNF Rate Chart Management Routes
        composable(OmkarRoutes.RATE_DASHBOARD) {
            RateChartDashboardScreen(
                viewModel = rateViewModel,
                onBack = { navController.popBackStack() },
                onOpenCowChart = { navController.navigate(OmkarRoutes.RATE_COW_CHART) },
                onOpenBuffaloChart = { navController.navigate(OmkarRoutes.RATE_BUFFALO_CHART) },
                onOpenPreview = { navController.navigate(OmkarRoutes.RATE_PREVIEW) },
                onOpenHistory = { navController.navigate(OmkarRoutes.RATE_HISTORY) },
                onOpenPendingRates = { navController.navigate(OmkarRoutes.PENDING_RATES) }
            )
        }

        composable(OmkarRoutes.RATE_COW_CHART) {
            RateChartByTypeScreen(
                viewModel = rateViewModel,
                milkType = MilkType.COW,
                onBack = { navController.popBackStack() },
                onAddEntry = { chartId -> navController.navigate(OmkarRoutes.rateEntryAddRoute(chartId)) },
                onEditEntry = { entryId -> navController.navigate(OmkarRoutes.rateEntryEditRoute(entryId)) },
                onOpenHistory = { navController.navigate(OmkarRoutes.RATE_HISTORY) },
                dairyName = activeDairyProfile?.dairyName
            )
        }

        composable(OmkarRoutes.RATE_BUFFALO_CHART) {
            RateChartByTypeScreen(
                viewModel = rateViewModel,
                milkType = MilkType.BUFFALO,
                onBack = { navController.popBackStack() },
                onAddEntry = { chartId -> navController.navigate(OmkarRoutes.rateEntryAddRoute(chartId)) },
                onEditEntry = { entryId -> navController.navigate(OmkarRoutes.rateEntryEditRoute(entryId)) },
                onOpenHistory = { navController.navigate(OmkarRoutes.RATE_HISTORY) },
                dairyName = activeDairyProfile?.dairyName
            )
        }

        composable(
            route = OmkarRoutes.RATE_ENTRY_ADD,
            arguments = listOf(navArgument("rateChartId") { type = NavType.LongType })
        ) { entry ->
            val chartId = entry.arguments?.getLong("rateChartId") ?: return@composable
            RateEntryFormScreen(
                viewModel = rateViewModel,
                rateChartId = chartId,
                rateEntryId = null,
                onBack = { navController.popBackStack() },
                onSavedSuccess = { navController.popBackStack() }
            )
        }

        composable(
            route = OmkarRoutes.RATE_ENTRY_EDIT,
            arguments = listOf(navArgument("rateEntryId") { type = NavType.LongType })
        ) { entry ->
            val entryId = entry.arguments?.getLong("rateEntryId") ?: return@composable
            RateEntryFormScreen(
                viewModel = rateViewModel,
                rateChartId = null,
                rateEntryId = entryId,
                onBack = { navController.popBackStack() },
                onSavedSuccess = { navController.popBackStack() }
            )
        }

        composable(OmkarRoutes.RATE_HISTORY) {
            RateChartHistoryScreen(
                viewModel = rateViewModel,
                settings = settings,
                onBack = { navController.popBackStack() },
                onOpenChart = { milkType, chartId ->
                    rateViewModel.selectChart(milkType, chartId)
                    val target = if (milkType == MilkType.COW) {
                        OmkarRoutes.RATE_COW_CHART
                    } else {
                        OmkarRoutes.RATE_BUFFALO_CHART
                    }
                    navController.navigate(target)
                }
            )
        }

        composable(OmkarRoutes.RATE_PREVIEW) {
            RateChartPreviewScreen(
                viewModel = rateViewModel,
                onBack = { navController.popBackStack() }
            )
        }

        composable(OmkarRoutes.PENDING_RATES) {
            PendingRateRecordsScreen(
                viewModel = rateViewModel,
                onBack = { navController.popBackStack() }
            )
        }

        // Phase 5: Customer Ledger, Payment & Advance Management Routes
        composable(OmkarRoutes.LEDGER_LIST) {
            CustomerLedgerListScreen(
                viewModel = customerLedgerViewModel,
                onBack = { navController.popBackStack() },
                onOpenCustomerLedger = { customerId ->
                    customerLedgerViewModel.resetDetailDateFilter()
                    navController.navigate(OmkarRoutes.ledgerCustomerDetailRoute(customerId))
                },
                onOpenMonthlySummary = {
                    navController.navigate(OmkarRoutes.LEDGER_MONTHLY_SUMMARY)
                },
                onOpenPaymentEntry = {
                    navController.navigate(OmkarRoutes.paymentEntryRoute(null))
                },
                onOpenPaymentHistory = {
                    navController.navigate(OmkarRoutes.paymentHistoryRoute(null))
                },
                onOpenAdvances = {
                    navController.navigate(OmkarRoutes.advanceHistoryRoute(null))
                },
                onOpenReceiptHistory = {
                    receiptViewModel.resetHistoryFilters()
                    navController.navigate(OmkarRoutes.receiptHistoryRoute(null))
                },
                onOpenMonthlyStatementPdf = {
                    navController.navigate(OmkarRoutes.monthlyStatementRoute(null))
                }
            )
        }

        composable(
            route = OmkarRoutes.LEDGER_CUSTOMER_DETAIL,
            arguments = listOf(navArgument("customerId") { type = NavType.LongType })
        ) { entry ->
            val customerId = entry.arguments?.getLong("customerId") ?: return@composable
            CustomerLedgerDetailScreen(
                viewModel = customerLedgerViewModel,
                customerId = customerId,
                settings = settings,
                onBack = { navController.popBackStack() },
                onRecordPayment = { id ->
                    navController.navigate(OmkarRoutes.paymentEntryRoute(id))
                },
                onManageAdvances = { id ->
                    navController.navigate(OmkarRoutes.advanceHistoryRoute(id))
                },
                onOpenStatement = { id ->
                    navController.navigate(OmkarRoutes.ledgerStatementRoute(id))
                },
                onOpenStatementPdf = { id, startDate, endDate ->
                    receiptViewModel.openCustomerStatementPdf(id, startDate, endDate) { receiptId ->
                        navController.navigate(OmkarRoutes.pdfPreviewRoute(receiptId))
                    }
                },
                onShareLedgerSummary = { id, startDate, endDate ->
                    receiptViewModel.prepareLedgerSummaryShareDraft(id, startDate, endDate) {
                        navController.navigate(OmkarRoutes.MESSAGE_SHARE_PREVIEW)
                    }
                },
                onOpenMonthlyPdf = { id ->
                    navController.navigate(OmkarRoutes.monthlyStatementRoute(id))
                },
                onOpenCollectionPdf = { colId ->
                    receiptViewModel.openMilkCollectionPdf(colId) { receiptId ->
                        navController.navigate(OmkarRoutes.pdfPreviewRoute(receiptId))
                    }
                },
                onShareCollection = { colId ->
                    receiptViewModel.prepareCollectionShareDraft(colId) {
                        navController.navigate(OmkarRoutes.MESSAGE_SHARE_PREVIEW)
                    }
                },
                onOpenPaymentPdf = { txId ->
                    receiptViewModel.openPaymentPdf(txId) { receiptId ->
                        navController.navigate(OmkarRoutes.pdfPreviewRoute(receiptId))
                    }
                },
                onSharePayment = { txId ->
                    receiptViewModel.preparePaymentShareDraft(txId) {
                        navController.navigate(OmkarRoutes.MESSAGE_SHARE_PREVIEW)
                    }
                },
                onOpenAdvancePdf = { advId ->
                    receiptViewModel.openAdvancePdf(advId) { receiptId ->
                        navController.navigate(OmkarRoutes.pdfPreviewRoute(receiptId))
                    }
                },
                onShareAdvance = { advId ->
                    receiptViewModel.prepareAdvanceShareDraft(advId) {
                        navController.navigate(OmkarRoutes.MESSAGE_SHARE_PREVIEW)
                    }
                },
                onOpenTenDaySlip = { id ->
                    navController.navigate(OmkarRoutes.tenDaySalarySlipRoute(id))
                }
            )
        }

        composable(OmkarRoutes.LEDGER_MONTHLY_SUMMARY) {
            MonthlyLedgerSummaryScreen(
                viewModel = customerLedgerViewModel,
                onBack = { navController.popBackStack() },
                onOpenCustomerLedger = { customerId ->
                    customerLedgerViewModel.resetDetailDateFilter()
                    navController.navigate(OmkarRoutes.ledgerCustomerDetailRoute(customerId))
                }
            )
        }

        composable(
            route = OmkarRoutes.LEDGER_CUSTOMER_STATEMENT,
            arguments = listOf(navArgument("customerId") { type = NavType.LongType })
        ) { entry ->
            val customerId = entry.arguments?.getLong("customerId") ?: return@composable
            CustomerStatementScreen(
                viewModel = customerLedgerViewModel,
                customerId = customerId,
                onBack = { navController.popBackStack() },
                onGenerateStatementPdf = { id, startDate, endDate ->
                    receiptViewModel.openCustomerStatementPdf(id, startDate, endDate) { receiptId ->
                        navController.navigate(OmkarRoutes.pdfPreviewRoute(receiptId))
                    }
                },
                onShareStatementSummary = { id, startDate, endDate ->
                    receiptViewModel.prepareLedgerSummaryShareDraft(id, startDate, endDate) {
                        navController.navigate(OmkarRoutes.MESSAGE_SHARE_PREVIEW)
                    }
                }
            )
        }

        composable(
            route = OmkarRoutes.PAYMENT_ENTRY,
            arguments = listOf(
                navArgument("customerId") {
                    type = NavType.LongType
                    defaultValue = -1L
                }
            )
        ) { entry ->
            val rawId = entry.arguments?.getLong("customerId") ?: -1L
            PaymentEntryScreen(
                viewModel = paymentViewModel,
                preselectedCustomerId = rawId.takeIf { it > 0L },
                onBack = { navController.popBackStack() },
                onSavedSuccess = { navController.popBackStack() }
            )
        }

        composable(
            route = OmkarRoutes.PAYMENT_HISTORY,
            arguments = listOf(
                navArgument("customerId") {
                    type = NavType.LongType
                    defaultValue = -1L
                }
            )
        ) { entry ->
            val rawId = entry.arguments?.getLong("customerId") ?: -1L
            PaymentHistoryScreen(
                viewModel = paymentViewModel,
                customerIdFilter = rawId.takeIf { it > 0L },
                onBack = { navController.popBackStack() },
                onAddPayment = { id ->
                    navController.navigate(OmkarRoutes.paymentEntryRoute(id))
                },
                onOpenCustomerLedger = { id ->
                    customerLedgerViewModel.resetDetailDateFilter()
                    navController.navigate(OmkarRoutes.ledgerCustomerDetailRoute(id))
                },
                onGeneratePaymentReceipt = { txId ->
                    receiptViewModel.openPaymentPdf(txId) { receiptId ->
                        navController.navigate(OmkarRoutes.pdfPreviewRoute(receiptId))
                    }
                },
                onSharePaymentReceipt = { txId ->
                    receiptViewModel.preparePaymentShareDraft(txId) {
                        navController.navigate(OmkarRoutes.MESSAGE_SHARE_PREVIEW)
                    }
                }
            )
        }

        composable(
            route = OmkarRoutes.ADVANCE_ENTRY,
            arguments = listOf(
                navArgument("customerId") {
                    type = NavType.LongType
                    defaultValue = -1L
                }
            )
        ) { entry ->
            val rawId = entry.arguments?.getLong("customerId") ?: -1L
            AdvanceEntryScreen(
                viewModel = advanceViewModel,
                preselectedCustomerId = rawId.takeIf { it > 0L },
                onBack = { navController.popBackStack() },
                onSavedSuccess = { navController.popBackStack() }
            )
        }

        composable(
            route = OmkarRoutes.ADVANCE_HISTORY,
            arguments = listOf(
                navArgument("customerId") {
                    type = NavType.LongType
                    defaultValue = -1L
                }
            )
        ) { entry ->
            val rawId = entry.arguments?.getLong("customerId") ?: -1L
            AdvanceHistoryScreen(
                viewModel = advanceViewModel,
                customerIdFilter = rawId.takeIf { it > 0L },
                onBack = { navController.popBackStack() },
                onGiveAdvance = { id ->
                    navController.navigate(OmkarRoutes.advanceEntryRoute(id))
                },
                onGenerateAdvanceReceipt = { advId ->
                    receiptViewModel.openAdvancePdf(advId) { receiptId ->
                        navController.navigate(OmkarRoutes.pdfPreviewRoute(receiptId))
                    }
                },
                onShareAdvanceReceipt = { advId ->
                    receiptViewModel.prepareAdvanceShareDraft(advId) {
                        navController.navigate(OmkarRoutes.MESSAGE_SHARE_PREVIEW)
                    }
                }
            )
        }

        // Phase 6: WhatsApp, SMS, PDF Receipts & Monthly Statements Routes
        composable(
            route = OmkarRoutes.RECEIPT_HISTORY,
            arguments = listOf(
                navArgument("customerId") {
                    type = NavType.LongType
                    defaultValue = -1L
                }
            )
        ) { entry ->
            val rawId = entry.arguments?.getLong("customerId") ?: -1L
            LaunchedEffect(rawId) {
                if (rawId > 0L) {
                    receiptViewModel.updateHistoryCustomer(rawId)
                }
            }
            ReceiptHistoryScreen(
                viewModel = receiptViewModel,
                onBack = { navController.popBackStack() },
                onOpenPdfPreview = { receiptId ->
                    navController.navigate(OmkarRoutes.pdfPreviewRoute(receiptId))
                },
                onOpenMonthlyGenerator = {
                    navController.navigate(OmkarRoutes.monthlyStatementRoute(rawId.takeIf { it > 0L }))
                },
                onOpenShareDraft = {
                    navController.navigate(OmkarRoutes.MESSAGE_SHARE_PREVIEW)
                }
            )
        }

        composable(
            route = OmkarRoutes.PDF_PREVIEW,
            arguments = listOf(navArgument("receiptId") { type = NavType.LongType })
        ) { entry ->
            val receiptId = entry.arguments?.getLong("receiptId") ?: return@composable
            PdfPreviewScreen(
                viewModel = receiptViewModel,
                receiptId = receiptId,
                onBack = { navController.popBackStack() },
                onOpenSharePreview = { rId, channel ->
                    receiptViewModel.prepareReceiptShareDraft(rId, channel) {
                        navController.navigate(OmkarRoutes.MESSAGE_SHARE_PREVIEW)
                    }
                }
            )
        }

        composable(OmkarRoutes.MESSAGE_SHARE_PREVIEW) {
            MessageSharePreviewScreen(
                viewModel = receiptViewModel,
                onBack = { navController.popBackStack() }
            )
        }

        composable(
            route = OmkarRoutes.MONTHLY_STATEMENT_GENERATOR,
            arguments = listOf(
                navArgument("customerId") {
                    type = NavType.LongType
                    defaultValue = -1L
                }
            )
        ) { entry ->
            val rawId = entry.arguments?.getLong("customerId") ?: -1L
            MonthlyStatementGeneratorScreen(
                viewModel = receiptViewModel,
                initialCustomerId = rawId.takeIf { it > 0L },
                onBack = { navController.popBackStack() },
                onPdfReady = { receiptId ->
                    navController.navigate(OmkarRoutes.pdfPreviewRoute(receiptId))
                },
                onOpenSharePreview = {
                    navController.navigate(OmkarRoutes.MESSAGE_SHARE_PREVIEW)
                }
            )
        }

        composable(
            route = OmkarRoutes.TEN_DAY_SALARY_SLIP,
            arguments = listOf(
                navArgument("customerId") {
                    type = NavType.LongType
                    defaultValue = -1L
                }
            )
        ) { entry ->
            val rawId = entry.arguments?.getLong("customerId") ?: -1L
            TenDaySalarySlipScreen(
                viewModel = receiptViewModel,
                initialCustomerId = rawId.takeIf { it > 0L },
                dairyName = activeDairyProfile?.dairyName,
                onBack = { navController.popBackStack() },
                onOpenRateChart = { navController.navigate(OmkarRoutes.RATE_DASHBOARD) }
            )
        }

        // Phase 7 & 15: Reports & Analytics Routes
        composable(OmkarRoutes.REPORTS_DASHBOARD) {
            ReportsDashboardScreen(
                viewModel = reportViewModel,
                onBack = { navController.popBackStack() },
                onOpenCategory = { category ->
                    val route = when (category) {
                        ReportCategory.DAILY -> OmkarRoutes.REPORT_DAILY
                        ReportCategory.MONTHLY -> OmkarRoutes.REPORT_MONTHLY
                        ReportCategory.YEARLY -> OmkarRoutes.REPORT_YEARLY
                        ReportCategory.CUSTOMER_WISE -> OmkarRoutes.REPORT_CUSTOMER
                        ReportCategory.COW_MILK -> OmkarRoutes.REPORT_COW
                        ReportCategory.BUFFALO_MILK -> OmkarRoutes.REPORT_BUFFALO
                        ReportCategory.MORNING_COLLECTION -> OmkarRoutes.REPORT_MORNING
                        ReportCategory.EVENING_COLLECTION -> OmkarRoutes.REPORT_EVENING
                        ReportCategory.PAYMENT -> OmkarRoutes.REPORT_PAYMENT
                        ReportCategory.ADVANCE -> OmkarRoutes.REPORT_ADVANCE
                        ReportCategory.OUTSTANDING -> OmkarRoutes.REPORT_OUTSTANDING
                        ReportCategory.FINANCIAL_SUMMARY -> OmkarRoutes.REPORT_FINANCIAL
                        ReportCategory.FAT_SNF_ANALYSIS -> OmkarRoutes.REPORT_FAT_SNF
                        ReportCategory.ANIMAL_FEED_SALES_STOCK -> OmkarRoutes.REPORT_FEED_SALES_STOCK
                        ReportCategory.ANIMAL_FEED_CUSTOMER_LEDGER -> OmkarRoutes.REPORT_FEED_LEDGER
                        ReportCategory.DAIRY_EXPENSES -> OmkarRoutes.financeHubRoute(0)
                        ReportCategory.DAIRY_INCOME -> OmkarRoutes.financeHubRoute(1)
                        ReportCategory.PROFIT_LOSS -> OmkarRoutes.financeHubRoute(3)
                        ReportCategory.DAIRY_PERFORMANCE -> OmkarRoutes.REPORT_DAIRY_PERFORMANCE
                        ReportCategory.MONTHLY_YEARLY_COMPARISON -> OmkarRoutes.REPORT_PERIOD_COMPARISON
                    }
                    navController.navigate(route)
                },
                onOpenFinanceReports = {
                    navController.navigate(OmkarRoutes.financeHubRoute(4))
                },
                onOpenAnalytics = {
                    navController.navigate(OmkarRoutes.ANALYTICS_DASHBOARD)
                }
            )
        }

        composable(OmkarRoutes.REPORT_DAILY) {
            DailyReportScreen(
                viewModel = reportViewModel,
                onBack = { navController.popBackStack() },
                onExportPdf = { navController.navigate(OmkarRoutes.REPORT_PDF_PREVIEW) }
            )
        }

        composable(OmkarRoutes.REPORT_MONTHLY) {
            MonthlyReportScreen(
                viewModel = reportViewModel,
                onBack = { navController.popBackStack() },
                onExportPdf = { navController.navigate(OmkarRoutes.REPORT_PDF_PREVIEW) }
            )
        }

        composable(OmkarRoutes.REPORT_YEARLY) {
            YearlyReportScreen(
                viewModel = reportViewModel,
                onBack = { navController.popBackStack() },
                onExportPdf = { navController.navigate(OmkarRoutes.REPORT_PDF_PREVIEW) }
            )
        }

        composable(OmkarRoutes.REPORT_CUSTOMER) {
            CustomerWiseReportScreen(
                viewModel = reportViewModel,
                onBack = { navController.popBackStack() },
                onExportPdf = { navController.navigate(OmkarRoutes.REPORT_PDF_PREVIEW) },
                onOpenCustomerStatementPdf = { custId, startDate, endDate ->
                    receiptViewModel.openCustomerStatementPdf(custId, startDate, endDate) { receiptId ->
                        navController.navigate(OmkarRoutes.pdfPreviewRoute(receiptId))
                    }
                }
            )
        }

        composable(OmkarRoutes.REPORT_COW) {
            MilkTypeReportScreen(
                viewModel = reportViewModel,
                milkType = MilkType.COW,
                onBack = { navController.popBackStack() },
                onExportPdf = { navController.navigate(OmkarRoutes.REPORT_PDF_PREVIEW) }
            )
        }

        composable(OmkarRoutes.REPORT_BUFFALO) {
            MilkTypeReportScreen(
                viewModel = reportViewModel,
                milkType = MilkType.BUFFALO,
                onBack = { navController.popBackStack() },
                onExportPdf = { navController.navigate(OmkarRoutes.REPORT_PDF_PREVIEW) }
            )
        }

        composable(OmkarRoutes.REPORT_MORNING) {
            SessionReportScreen(
                viewModel = reportViewModel,
                session = CollectionSession.MORNING,
                onBack = { navController.popBackStack() },
                onExportPdf = { navController.navigate(OmkarRoutes.REPORT_PDF_PREVIEW) }
            )
        }

        composable(OmkarRoutes.REPORT_EVENING) {
            SessionReportScreen(
                viewModel = reportViewModel,
                session = CollectionSession.EVENING,
                onBack = { navController.popBackStack() },
                onExportPdf = { navController.navigate(OmkarRoutes.REPORT_PDF_PREVIEW) }
            )
        }

        composable(OmkarRoutes.REPORT_PAYMENT) {
            PaymentReportScreen(
                viewModel = reportViewModel,
                onBack = { navController.popBackStack() },
                onExportPdf = { navController.navigate(OmkarRoutes.REPORT_PDF_PREVIEW) }
            )
        }

        composable(OmkarRoutes.REPORT_ADVANCE) {
            AdvanceReportScreen(
                viewModel = reportViewModel,
                onBack = { navController.popBackStack() },
                onExportPdf = { navController.navigate(OmkarRoutes.REPORT_PDF_PREVIEW) }
            )
        }

        composable(OmkarRoutes.REPORT_OUTSTANDING) {
            OutstandingReportScreen(
                viewModel = reportViewModel,
                onBack = { navController.popBackStack() },
                onExportPdf = { navController.navigate(OmkarRoutes.REPORT_PDF_PREVIEW) }
            )
        }

        composable(OmkarRoutes.REPORT_FINANCIAL) {
            FinancialSummaryScreen(
                viewModel = reportViewModel,
                onBack = { navController.popBackStack() },
                onExportPdf = { navController.navigate(OmkarRoutes.REPORT_PDF_PREVIEW) }
            )
        }

        composable(OmkarRoutes.REPORT_FAT_SNF) {
            FatSnfAnalysisReportScreen(
                viewModel = reportViewModel,
                onBack = { navController.popBackStack() },
                onExportPdf = { navController.navigate(OmkarRoutes.REPORT_PDF_PREVIEW) }
            )
        }

        composable(OmkarRoutes.REPORT_FEED_SALES_STOCK) {
            FeedSalesStockReportScreen(
                viewModel = reportViewModel,
                onBack = { navController.popBackStack() },
                onExportPdf = { navController.navigate(OmkarRoutes.REPORT_PDF_PREVIEW) }
            )
        }

        composable(OmkarRoutes.REPORT_FEED_LEDGER) {
            FeedCustomerLedgerReportScreen(
                viewModel = reportViewModel,
                onBack = { navController.popBackStack() },
                onExportPdf = { navController.navigate(OmkarRoutes.REPORT_PDF_PREVIEW) }
            )
        }

        composable(OmkarRoutes.REPORT_DAIRY_PERFORMANCE) {
            DairyPerformanceReportScreen(
                viewModel = reportViewModel,
                onBack = { navController.popBackStack() },
                onExportPdf = { navController.navigate(OmkarRoutes.REPORT_PDF_PREVIEW) }
            )
        }

        composable(OmkarRoutes.REPORT_PERIOD_COMPARISON) {
            PeriodComparisonReportScreen(
                viewModel = reportViewModel,
                onBack = { navController.popBackStack() },
                onExportPdf = { navController.navigate(OmkarRoutes.REPORT_PDF_PREVIEW) }
            )
        }

        composable(OmkarRoutes.ANALYTICS_DASHBOARD) {
            AnalyticsDashboardScreen(
                viewModel = analyticsViewModel,
                onBack = { navController.popBackStack() },
                onOpenCategoryPdf = { category, filterState ->
                    reportViewModel.applyFilterAndExportPdf(category, filterState) {
                        navController.navigate(OmkarRoutes.REPORT_PDF_PREVIEW)
                    }
                }
            )
        }

        composable(OmkarRoutes.REPORT_PDF_PREVIEW) {
            ReportPdfPreviewScreen(
                viewModel = reportViewModel,
                onBack = { navController.popBackStack() }
            )
        }

        // Phase 8: Backup & Restore Routes
        composable(OmkarRoutes.BACKUP_DASHBOARD) {
            BackupDashboardScreen(
                viewModel = backupViewModel,
                languageCode = settings.language.code,
                onBack = { navController.popBackStack() },
                onOpenRestore = { navController.navigate(OmkarRoutes.BACKUP_RESTORE) },
                onOpenHistory = { navController.navigate(OmkarRoutes.BACKUP_HISTORY) },
                onOpenSettings = { navController.navigate(OmkarRoutes.BACKUP_SETTINGS) }
            )
        }

        composable(OmkarRoutes.BACKUP_RESTORE) {
            BackupRestoreScreen(
                viewModel = backupViewModel,
                languageCode = settings.language.code,
                onBack = { navController.popBackStack() }
            )
        }

        composable(OmkarRoutes.BACKUP_HISTORY) {
            BackupHistoryScreen(
                viewModel = backupViewModel,
                languageCode = settings.language.code,
                onBack = { navController.popBackStack() }
            )
        }

        composable(OmkarRoutes.BACKUP_SETTINGS) {
            BackupSettingsScreen(
                viewModel = backupViewModel,
                languageCode = settings.language.code,
                onBack = { navController.popBackStack() }
            )
        }

        // Phase 9: Audit History, Recycle Bin & Offline Sync Routes
        composable(OmkarRoutes.AUDIT_HISTORY) {
            AuditHistoryScreen(
                viewModel = auditViewModel,
                onBack = { navController.popBackStack() }
            )
        }

        composable(OmkarRoutes.RECYCLE_BIN) {
            RecycleBinScreen(
                viewModel = recycleBinViewModel,
                onBack = { navController.popBackStack() }
            )
        }

        composable(OmkarRoutes.SYNC_STATUS) {
            SyncStatusScreen(
                viewModel = syncViewModel,
                languageCode = settings.language.code,
                onBack = { navController.popBackStack() }
            )
        }

        // App Helper & Visual Guide Route
        composable(OmkarRoutes.APP_HELPER) {
            val helplineConfig by container.helplineConfigRepository.observeHelpline()
                .collectAsStateWithLifecycle(initialValue = null)
            AppHelperScreen(
                onBack = { navController.popBackStack() },
                helplineNumber = helplineConfig?.number,
                onOpenFeature = { target ->
                    when (target) {
                        HelperTargetRoute.NONE -> navController.popBackStack()
                        HelperTargetRoute.COLLECTION -> navController.navigate(OmkarRoutes.COLLECTIONS_TODAY)
                        HelperTargetRoute.COLLECTION_HISTORY -> navController.navigate(OmkarRoutes.COLLECTION_HISTORY)
                        HelperTargetRoute.CUSTOMER_ATTENDANCE -> navController.navigate(OmkarRoutes.CUSTOMER_ATTENDANCE)
                        HelperTargetRoute.PRODUCERS -> navController.navigate(OmkarRoutes.CUSTOMERS_LIST)
                        HelperTargetRoute.CUSTOMER_ADD -> navController.navigate(OmkarRoutes.CUSTOMER_ADD)
                        HelperTargetRoute.RATE_CHART -> navController.navigate(OmkarRoutes.RATE_DASHBOARD)
                        HelperTargetRoute.LEDGER -> navController.navigate(OmkarRoutes.LEDGER_LIST)
                        HelperTargetRoute.ADVANCES -> navController.navigate(OmkarRoutes.advanceHistoryRoute(null))
                        HelperTargetRoute.ANIMAL_FEED -> navController.navigate(OmkarRoutes.ANIMAL_FEED)
                        HelperTargetRoute.MILK_SALES -> navController.navigate(OmkarRoutes.MILK_SALES)
                        HelperTargetRoute.DAIRY_EXPENSES -> navController.navigate(OmkarRoutes.DAIRY_EXPENSES)
                        HelperTargetRoute.FINANCE_HUB -> navController.navigate(OmkarRoutes.financeHubRoute(0))
                        HelperTargetRoute.RECEIPTS -> {
                            receiptViewModel.resetHistoryFilters()
                            navController.navigate(OmkarRoutes.receiptHistoryRoute(null))
                        }
                        HelperTargetRoute.MONTHLY_STATEMENT -> navController.navigate(OmkarRoutes.monthlyStatementRoute(null))
                        HelperTargetRoute.TEN_DAY_SLIP -> navController.navigate(OmkarRoutes.tenDaySalarySlipRoute(null))
                        HelperTargetRoute.REPORTS -> navController.navigate(OmkarRoutes.REPORTS_DASHBOARD)
                        HelperTargetRoute.ANALYTICS_DASHBOARD -> navController.navigate(OmkarRoutes.ANALYTICS_DASHBOARD)
                        HelperTargetRoute.BACKUP -> navController.navigate(OmkarRoutes.BACKUP_DASHBOARD)
                        HelperTargetRoute.AUDIT_HISTORY -> navController.navigate(OmkarRoutes.AUDIT_HISTORY)
                        HelperTargetRoute.RECYCLE_BIN -> navController.navigate(OmkarRoutes.RECYCLE_BIN)
                        HelperTargetRoute.SYNC_STATUS -> navController.navigate(OmkarRoutes.SYNC_STATUS)
                        HelperTargetRoute.SECURITY_DASHBOARD -> navController.navigate(OmkarRoutes.SECURITY_DASHBOARD)
                        HelperTargetRoute.SETTINGS -> navController.navigate(OmkarRoutes.SETTINGS)
                    }
                }
            )
        }

        // Operations: Animal Feed, Milk Sales & Dairy Expenses
        composable(OmkarRoutes.ANIMAL_FEED) {
            AnimalFeedManagementScreen(
                viewModel = animalFeedViewModel,
                onOpenReceiptPdf = { receiptId ->
                    navController.navigate(OmkarRoutes.pdfPreviewRoute(receiptId))
                },
                onBack = { navController.popBackStack() }
            )
        }

        composable(OmkarRoutes.MILK_SALES) {
            MilkSalesScreen(
                viewModel = operationsViewModel,
                onBack = { navController.popBackStack() }
            )
        }

        composable(OmkarRoutes.DAIRY_EXPENSES) {
            DairyExpensesScreen(
                viewModel = operationsViewModel,
                onBack = { navController.popBackStack() }
            )
        }

        composable(
            route = OmkarRoutes.FINANCE_HUB,
            arguments = listOf(
                navArgument("tab") {
                    type = NavType.IntType
                    defaultValue = 0
                }
            )
        ) { entry ->
            val tab = entry.arguments?.getInt("tab") ?: 0
            DairyFinanceHubScreen(
                viewModel = financeViewModel,
                initialTab = tab,
                onBack = { navController.popBackStack() }
            )
        }

        // Phase 15: Security Dashboard & Active Sessions
        composable(OmkarRoutes.SECURITY_DASHBOARD) {
            SecurityDashboardScreen(
                viewModel = securityViewModel,
                languageCode = settings.language.code,
                onBack = { navController.popBackStack() },
                onLoggedOutCurrentDevice = {
                    navController.navigate(OmkarRoutes.loginRoute(false)) {
                        popUpTo(0) { inclusive = true }
                    }
                },
                onOpenSessionsScreen = {
                    navController.navigate(OmkarRoutes.SESSIONS_DEVICES)
                }
            )
        }

        composable(OmkarRoutes.SESSIONS_DEVICES) {
            SessionsAndDevicesScreen(
                viewModel = securityViewModel,
                languageCode = settings.language.code,
                onBack = { navController.popBackStack() },
                onLoggedOutCurrentDevice = {
                    navController.navigate(OmkarRoutes.loginRoute(false)) {
                        popUpTo(0) { inclusive = true }
                    }
                }
            )
        }
    }
}

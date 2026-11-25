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
import com.omkar.dairy.di.AppContainer
import com.omkar.dairy.domain.model.AppSettings
import com.omkar.dairy.domain.model.AuthSessionDecision
import com.omkar.dairy.domain.model.CollectionSession
import com.omkar.dairy.presentation.auth.AuthViewModel
import com.omkar.dairy.presentation.auth.ForgotPasswordScreen
import com.omkar.dairy.presentation.auth.OwnerLoginScreen
import com.omkar.dairy.presentation.auth.OwnerRegistrationScreen
import com.omkar.dairy.presentation.collection.CollectionDetailsScreen
import com.omkar.dairy.presentation.collection.CollectionFilterScreen
import com.omkar.dairy.presentation.collection.CollectionHistoryScreen
import com.omkar.dairy.presentation.collection.CollectionSummaryScreen
import com.omkar.dairy.presentation.collection.MilkCollectionFormScreen
import com.omkar.dairy.presentation.collection.MilkCollectionViewModel
import com.omkar.dairy.presentation.collection.TodayCollectionScreen
import com.omkar.dairy.presentation.components.ProvideAppLocale
import com.omkar.dairy.presentation.customers.CustomerDetailsScreen
import com.omkar.dairy.presentation.customers.CustomerFormScreen
import com.omkar.dairy.presentation.customers.CustomerListScreen
import com.omkar.dairy.presentation.customers.CustomerSearchFilterScreen
import com.omkar.dairy.presentation.customers.CustomerViewModel
import com.omkar.dairy.presentation.dashboard.DashboardScreen
import com.omkar.dairy.presentation.dashboard.DashboardViewModel
import com.omkar.dairy.presentation.profile.DairyProfileScreen
import com.omkar.dairy.presentation.profile.DairyProfileViewModel
import com.omkar.dairy.presentation.settings.SettingsScreen
import com.omkar.dairy.presentation.settings.SettingsViewModel
import com.omkar.dairy.presentation.splash.SplashScreen
import com.omkar.dairy.presentation.splash.SplashViewModel
import com.omkar.dairy.presentation.theme.OmkarDairyTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

object OmkarRoutes {
    const val SPLASH = "splash"
    const val REGISTER = "owner_register"
    const val LOGIN = "owner_login?locked={locked}"
    const val FORGOT_PASSWORD = "forgot_password"
    const val DAIRY_SETUP = "dairy_profile_setup"
    const val DAIRY_EDIT = "dairy_profile_edit"
    const val DASHBOARD = "dashboard"
    const val SETTINGS = "settings"

    // Phase 2: Customer Management
    const val CUSTOMERS_LIST = "customers"
    const val CUSTOMER_ADD = "customers/add"
    const val CUSTOMER_EDIT = "customers/edit/{customerId}"
    const val CUSTOMER_DETAILS = "customers/details/{customerId}"
    const val CUSTOMER_SEARCH_FILTER = "customers/search_filter"

    // Phase 3: Milk Collection Management
    const val COLLECTIONS_TODAY = "collections/today"
    const val COLLECTION_ADD = "collections/add?date={date}&session={session}"
    const val COLLECTION_EDIT = "collections/edit/{collectionId}"
    const val COLLECTION_HISTORY = "collections/history"
    const val COLLECTION_FILTERS = "collections/filters"
    const val COLLECTION_DETAILS = "collections/details/{collectionId}"
    const val COLLECTION_SUMMARY = "collections/summary?date={date}"

    fun loginRoute(lockedByInactivity: Boolean = false): String =
        "owner_login?locked=$lockedByInactivity"

    fun customerEditRoute(customerId: Long): String = "customers/edit/$customerId"
    fun customerDetailsRoute(customerId: Long): String = "customers/details/$customerId"

    fun collectionAddRoute(dateIso: String, session: CollectionSession): String =
        "collections/add?date=$dateIso&session=${session.name}"

    fun collectionEditRoute(collectionId: Long): String = "collections/edit/$collectionId"
    fun collectionDetailsRoute(collectionId: Long): String = "collections/details/$collectionId"
    fun collectionSummaryRoute(dateIso: String): String = "collections/summary?date=$dateIso"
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

    val customerViewModel: CustomerViewModel = viewModel(
        factory = CustomerViewModel.Factory(container.customerRepository)
    )

    val milkCollectionViewModel: MilkCollectionViewModel = viewModel(
        factory = MilkCollectionViewModel.Factory(
            collectionRepository = container.milkCollectionRepository,
            customerRepository = container.customerRepository,
            settingsRepository = container.settingsRepository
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
        OmkarRoutes.COLLECTION_SUMMARY
    )

    // Enforce inactivity auto-lock on lifecycle resume and periodic checks while on protected screens
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, isProtectedRoute) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && isProtectedRoute) {
                scope.launch {
                    if (container.ownerRepository.isSessionTimedOut()) {
                        container.ownerRepository.logout(lockedByInactivity = true)
                        navController.navigate(OmkarRoutes.loginRoute(lockedByInactivity = true)) {
                            popUpTo(0) { inclusive = true }
                        }
                    }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(isProtectedRoute) {
        while (isProtectedRoute) {
            delay(30_000L)
            if (container.ownerRepository.isSessionTimedOut()) {
                container.ownerRepository.logout(lockedByInactivity = true)
                navController.navigate(OmkarRoutes.loginRoute(lockedByInactivity = true)) {
                    popUpTo(0) { inclusive = true }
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
                    val target = when (decision) {
                        AuthSessionDecision.NeedsRegistration -> OmkarRoutes.REGISTER
                        is AuthSessionDecision.NeedsLogin -> OmkarRoutes.loginRoute(decision.lockedByInactivity)
                        AuthSessionDecision.NeedsDairyProfileSetup -> OmkarRoutes.DAIRY_SETUP
                        AuthSessionDecision.Authenticated -> OmkarRoutes.DASHBOARD
                    }
                    navController.navigate(target) {
                        popUpTo(OmkarRoutes.SPLASH) { inclusive = true }
                    }
                }
            )
        }

        composable(OmkarRoutes.REGISTER) {
            val vm: AuthViewModel = viewModel(
                factory = AuthViewModel.Factory(
                    ownerRepository = container.ownerRepository,
                    dairyProfileRepository = container.dairyProfileRepository
                )
            )
            OwnerRegistrationScreen(
                viewModel = vm,
                onRegistrationComplete = {
                    navController.navigate(OmkarRoutes.DAIRY_SETUP) {
                        popUpTo(OmkarRoutes.REGISTER) { inclusive = true }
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
                    dairyProfileRepository = container.dairyProfileRepository
                )
            )
            OwnerLoginScreen(
                viewModel = vm,
                lockedByInactivity = locked,
                onLoginToDashboard = {
                    navController.navigate(OmkarRoutes.DASHBOARD) {
                        popUpTo(OmkarRoutes.LOGIN) { inclusive = true }
                    }
                },
                onLoginToDairySetup = {
                    navController.navigate(OmkarRoutes.DAIRY_SETUP) {
                        popUpTo(OmkarRoutes.LOGIN) { inclusive = true }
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
                    connectivityMonitor = container.connectivityMonitor
                )
            )
            DashboardScreen(
                viewModel = vm,
                onOpenSettings = { navController.navigate(OmkarRoutes.SETTINGS) },
                onEditDairyProfile = { navController.navigate(OmkarRoutes.DAIRY_EDIT) },
                onOpenProducers = { navController.navigate(OmkarRoutes.CUSTOMERS_LIST) },
                onOpenCollection = { navController.navigate(OmkarRoutes.COLLECTIONS_TODAY) }
            )
        }

        composable(OmkarRoutes.SETTINGS) {
            val vm: SettingsViewModel = viewModel(
                factory = SettingsViewModel.Factory(
                    ownerRepository = container.ownerRepository,
                    dairyProfileRepository = container.dairyProfileRepository,
                    settingsRepository = container.settingsRepository
                )
            )
            SettingsScreen(
                viewModel = vm,
                onBack = { navController.popBackStack() },
                onEditDairyProfile = { navController.navigate(OmkarRoutes.DAIRY_EDIT) },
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
                }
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
                }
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
                onSavedSuccess = { navController.popBackStack() }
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
    }
}

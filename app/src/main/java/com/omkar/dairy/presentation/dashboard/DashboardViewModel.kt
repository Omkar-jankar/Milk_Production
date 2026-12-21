package com.omkar.dairy.presentation.dashboard

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Assessment
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.CardGiftcard
import androidx.compose.material.icons.rounded.Grass
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.LocalShipping
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.RequestQuote
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.R
import com.omkar.dairy.domain.model.ActivityLogItem
import com.omkar.dairy.domain.model.AppSettings
import com.omkar.dairy.domain.model.DairyFinanceDashboardSummary
import com.omkar.dairy.domain.model.DairyProfile
import com.omkar.dairy.domain.model.DashboardCollectionSummary
import com.omkar.dairy.domain.repository.DairyFinanceRepository
import com.omkar.dairy.domain.repository.DairyProfileRepository
import com.omkar.dairy.domain.repository.DashboardRepository
import com.omkar.dairy.domain.repository.HelplineConfig
import com.omkar.dairy.domain.repository.HelplineConfigRepository
import com.omkar.dairy.domain.repository.OwnerRepository
import com.omkar.dairy.domain.repository.SettingsRepository
import com.omkar.dairy.utils.ConnectivityMonitor
import com.omkar.dairy.utils.DateTimeFormatterUtil
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DairyModuleItem(
    val id: String,
    @StringRes val labelRes: Int,
    val icon: ImageVector
)

val DASHBOARD_MODULES: List<DairyModuleItem> = listOf(
    DairyModuleItem("collection", R.string.module_collection, Icons.Rounded.WaterDrop),
    DairyModuleItem("producers", R.string.module_producers, Icons.Rounded.Groups),
    DairyModuleItem("animal_feed", R.string.module_animal_feed, Icons.Rounded.Grass),
    DairyModuleItem("advance", R.string.module_advance, Icons.Rounded.AccountBalanceWallet),
    DairyModuleItem("bill", R.string.module_bill, Icons.Rounded.ReceiptLong),
    DairyModuleItem("milk_sales", R.string.module_milk_sales, Icons.Rounded.LocalShipping),
    DairyModuleItem("expenses", R.string.module_expenses, Icons.Rounded.RequestQuote),
    DairyModuleItem("rate_chart", R.string.module_rate_chart, Icons.Rounded.TableChart),
    DairyModuleItem("reports", R.string.module_reports, Icons.Rounded.Assessment),
    DairyModuleItem("notice_board", R.string.module_notice_board, Icons.Rounded.Campaign),
    DairyModuleItem("annual_bonus", R.string.module_annual_bonus, Icons.Rounded.CardGiftcard),
    DairyModuleItem("more", R.string.module_more, Icons.Rounded.Apps)
)

sealed interface DashboardContentState {
    data object Loading : DashboardContentState
    data class Ready(
        val dairyProfile: DairyProfile?,
        val summary: DashboardCollectionSummary,
        val settings: AppSettings,
        val isOnline: Boolean,
        val recentActivities: List<ActivityLogItem>
    ) : DashboardContentState
}

data class DashboardOverlayState(
    val selectedModule: DairyModuleItem? = null,
    val showActivitySheet: Boolean = false,
    val isRefreshing: Boolean = false,
    val showRefreshedSnackbar: Boolean = false,
    val showLogoutConfirmDialog: Boolean = false,
    val loggedOut: Boolean = false
)

class DashboardViewModel(
    private val dairyProfileRepository: DairyProfileRepository,
    private val dashboardRepository: DashboardRepository,
    private val settingsRepository: SettingsRepository,
    connectivityMonitor: ConnectivityMonitor,
    dairyFinanceRepository: DairyFinanceRepository? = null,
    private val ownerRepository: OwnerRepository? = null,
    helplineConfigRepository: HelplineConfigRepository? = null
) : ViewModel() {

    val helplineConfig: StateFlow<HelplineConfig?> =
        (helplineConfigRepository?.observeHelpline() ?: flowOf(null))
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000L),
                initialValue = null
            )

    val financeSummary: StateFlow<DairyFinanceDashboardSummary> =
        (dairyFinanceRepository?.observeDashboardFinanceSummary() ?: flowOf(
            DairyFinanceDashboardSummary(
                todayDate = DateTimeFormatterUtil.todayIsoDate(),
                monthPrefix = DateTimeFormatterUtil.todayIsoDate().take(7)
            )
        )).stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = DairyFinanceDashboardSummary(
                todayDate = DateTimeFormatterUtil.todayIsoDate(),
                monthPrefix = DateTimeFormatterUtil.todayIsoDate().take(7)
            )
        )

    val contentState: StateFlow<DashboardContentState> = combine(
        dairyProfileRepository.observeDairyProfile(),
        dashboardRepository.observeTodaySummary(),
        settingsRepository.observeSettings(),
        connectivityMonitor.observeIsOnline(),
        dashboardRepository.observeRecentActivities(limit = 25)
    ) { profile, summary, settings, isOnline, activities ->
        DashboardContentState.Ready(
            dairyProfile = profile,
            summary = summary,
            settings = settings,
            isOnline = isOnline,
            recentActivities = activities
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = DashboardContentState.Loading
    )

    private val _overlayState = MutableStateFlow(DashboardOverlayState())
    val overlayState: StateFlow<DashboardOverlayState> = _overlayState.asStateFlow()

    fun onModuleClicked(module: DairyModuleItem) {
        _overlayState.update { it.copy(selectedModule = module) }
    }

    fun dismissModuleDialog() {
        _overlayState.update { it.copy(selectedModule = null) }
    }

    fun openActivitySheet() {
        _overlayState.update { it.copy(showActivitySheet = true) }
    }

    fun dismissActivitySheet() {
        _overlayState.update { it.copy(showActivitySheet = false) }
    }

    fun refreshDashboard() {
        viewModelScope.launch {
            _overlayState.update { it.copy(isRefreshing = true) }
            settingsRepository.markLocalDatabaseRefreshed()
            _overlayState.update {
                it.copy(
                    isRefreshing = false,
                    showRefreshedSnackbar = true
                )
            }
        }
    }

    fun consumeRefreshedSnackbar() {
        _overlayState.update { it.copy(showRefreshedSnackbar = false) }
    }

    fun requestLogout() {
        _overlayState.update { it.copy(showLogoutConfirmDialog = true) }
    }

    fun dismissLogoutDialog() {
        _overlayState.update { it.copy(showLogoutConfirmDialog = false) }
    }

    fun confirmLogout() {
        viewModelScope.launch {
            ownerRepository?.logout(lockedByInactivity = false)
            _overlayState.update {
                it.copy(showLogoutConfirmDialog = false, loggedOut = true)
            }
        }
    }

    fun consumeLoggedOut() {
        _overlayState.update { it.copy(loggedOut = false) }
    }

    class Factory(
        private val dairyProfileRepository: DairyProfileRepository,
        private val dashboardRepository: DashboardRepository,
        private val settingsRepository: SettingsRepository,
        private val connectivityMonitor: ConnectivityMonitor,
        private val dairyFinanceRepository: DairyFinanceRepository? = null,
        private val ownerRepository: OwnerRepository? = null,
        private val helplineConfigRepository: HelplineConfigRepository? = null
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return DashboardViewModel(
                dairyProfileRepository = dairyProfileRepository,
                dashboardRepository = dashboardRepository,
                settingsRepository = settingsRepository,
                connectivityMonitor = connectivityMonitor,
                dairyFinanceRepository = dairyFinanceRepository,
                ownerRepository = ownerRepository,
                helplineConfigRepository = helplineConfigRepository
            ) as T
        }
    }
}

package com.omkar.dairy.presentation.dashboard

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material.icons.rounded.SupportAgent
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Upcoming
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Analytics
import androidx.compose.material.icons.rounded.TrendingUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.omkar.dairy.domain.model.DairyFinanceDashboardSummary
import com.omkar.dairy.domain.model.DairyProfile
import com.omkar.dairy.presentation.components.OmkarDairyLogo
import com.omkar.dairy.presentation.components.appString
import com.omkar.dairy.presentation.helper.dialHelplineNumber
import com.omkar.dairy.presentation.theme.OmkarColors
import com.omkar.dairy.utils.DateTimeFormatterUtil
import java.math.BigDecimal
import java.math.RoundingMode
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    viewModel: DashboardViewModel,
    onOpenSettings: () -> Unit,
    onEditDairyProfile: () -> Unit,
    onOpenProducers: () -> Unit,
    onOpenCollection: () -> Unit,
    onOpenRateChart: () -> Unit = {},
    onOpenCustomerLedger: () -> Unit = {},
    onOpenAdvances: () -> Unit = {},
    onOpenReceiptHistory: () -> Unit = {},
    onOpenMonthlyStatementPdf: () -> Unit = {},
    onOpenReports: () -> Unit = {},
    onOpenBackup: () -> Unit = {},
    onOpenAuditHistory: () -> Unit = {},
    onOpenRecycleBin: () -> Unit = {},
    onOpenSyncStatus: () -> Unit = {},
    onOpenHelper: () -> Unit = {},
    onOpenTenDaySlip: () -> Unit = {},
    onOpenAnimalFeed: () -> Unit = {},
    onOpenMilkSales: () -> Unit = {},
    onOpenExpenses: () -> Unit = {},
    onOpenFinanceHub: (Int) -> Unit = {},
    onOpenAnalytics: () -> Unit = {},
    onOpenAttendance: () -> Unit = {},
    onLoggedOut: () -> Unit = {}
) {
    val contentState by viewModel.contentState.collectAsStateWithLifecycle()
    val overlayState by viewModel.overlayState.collectAsStateWithLifecycle()
    val financeSummary by viewModel.financeSummary.collectAsStateWithLifecycle()
    val helplineConfig by viewModel.helplineConfig.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val refreshedMsg = appString(R.string.msg_dashboard_refreshed)
    val helplineNumber = helplineConfig?.number?.trim()?.takeIf { it.isNotEmpty() }
    val helplineDialErrorMsg = helplineNumber?.let { appString(R.string.helpline_dial_error, it) }.orEmpty()

    LaunchedEffect(overlayState.showRefreshedSnackbar) {
        if (overlayState.showRefreshedSnackbar) {
            snackbarHostState.showSnackbar(refreshedMsg)
            viewModel.consumeRefreshedSnackbar()
        }
    }

    LaunchedEffect(overlayState.loggedOut) {
        if (overlayState.loggedOut) {
            viewModel.consumeLoggedOut()
            onLoggedOut()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        containerColor = MaterialTheme.colorScheme.background
    ) { innerPadding ->
        when (val state = contentState) {
            DashboardContentState.Loading -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                }
            }

            is DashboardContentState.Ready -> {
                val langCode = state.settings.language.code
                val todayLabel = remember(langCode) {
                    DateTimeFormatterUtil.formatDisplayDate(languageCode = langCode)
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                    contentAlignment = Alignment.TopCenter
                ) {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 640.dp)
                            .testTag("dashboard_screen"),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        // A. Header: Logo, Dairy Name, Notifications, Helper, Settings
                        item {
                            DashboardHeader(
                                dairyProfile = state.dairyProfile,
                                onNotificationClick = viewModel::openActivitySheet,
                                onHelpClick = onOpenHelper,
                                onSettingsClick = onOpenSettings,
                                onLogoutClick = viewModel::requestLogout
                            )
                        }

                        // B. Dairy Information Card
                        item {
                            DairyInfoCard(
                                dairyProfile = state.dairyProfile,
                                onEditClick = onEditDairyProfile
                            )
                        }

                        // C. Today's Collection Summary
                        item {
                            TodaySummarySection(
                                todayLabel = todayLabel,
                                cowLiters = state.summary.cowMilkLiters,
                                buffaloLiters = state.summary.buffaloMilkLiters,
                                morningLiters = state.summary.morningLiters,
                                eveningLiters = state.summary.eveningLiters,
                                totalProducers = state.summary.totalProducers
                            )
                        }

                        // C1. Customer Present / Absent Attendance Dashboard Shortcut (Req 2)
                        item {
                            OutlinedButton(
                                onClick = onOpenAttendance,
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("dashboard_open_attendance_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Groups,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = appString(R.string.r6_attendance_title),
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }

                        // D. 3-Column Module Grid Section Header
                        item {
                            Text(
                                text = appString(R.string.section_modules),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onBackground,
                                modifier = Modifier.padding(top = 4.dp)
                            )
                        }

                        // 3-Column Module Grid (4 rows x 3 items)
                        val rows = DASHBOARD_MODULES.chunked(3)
                        items(rows) { rowItems ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                rowItems.forEach { module ->
                                    DashboardModuleCard(
                                        module = module,
                                        onClick = {
                                            when (module.id) {
                                                "collection" -> onOpenCollection()
                                                "producers" -> onOpenProducers()
                                                "animal_feed" -> onOpenAnimalFeed()
                                                "rate_chart" -> onOpenRateChart()
                                                "bill" -> onOpenCustomerLedger()
                                                "advance" -> onOpenAdvances()
                                                "milk_sales" -> onOpenMilkSales()
                                                "expenses" -> onOpenExpenses()
                                                "reports" -> onOpenReports()
                                                else -> viewModel.onModuleClicked(module)
                                            }
                                        },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                repeat(3 - rowItems.size) {
                                    Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }

                        // C2. Finance & Profit/Loss Summary Card (Phase 14)
                        item {
                            FinanceDashboardSummaryCard(
                                summary = financeSummary,
                                onOpenHub = { onOpenFinanceHub(0) },
                                onOpenProfitLoss = { onOpenFinanceHub(3) },
                                onOpenAnalytics = onOpenAnalytics
                            )
                        }

                        // App Helper & Visual Guide Card on Main Dashboard (read-only helpline)
                        item {
                            AppHelperDashboardCard(
                                helplineNumber = helplineNumber,
                                onOpenHelper = onOpenHelper,
                                onCallHelpline = {
                                    val num = helplineNumber ?: return@AppHelperDashboardCard
                                    if (!dialHelplineNumber(context, num)) {
                                        coroutineScope.launch {
                                            snackbarHostState.showSnackbar(helplineDialErrorMsg)
                                        }
                                    }
                                }
                            )
                        }

                        // Phase 6 Quick Access: Receipts, PDF Statements, WhatsApp & SMS Share
                        item {
                            Phase6ReceiptsQuickCard(
                                onOpenReceiptHistory = onOpenReceiptHistory,
                                onOpenMonthlyStatementPdf = onOpenMonthlyStatementPdf,
                                onOpenTenDaySlip = onOpenTenDaySlip
                            )
                        }

                        // Phase 9 Quick Access: Audit History, Recycle Bin & Offline Sync
                        item {
                            Phase9GovernanceQuickCard(
                                onOpenAuditHistory = onOpenAuditHistory,
                                onOpenRecycleBin = onOpenRecycleBin,
                                onOpenSyncStatus = onOpenSyncStatus
                            )
                        }

                        // E. Dashboard Footer
                        item {
                            DashboardFooterCard(
                                lastLocalBackupAt = state.settings.lastLocalBackupAt,
                                lastCloudBackupAt = state.settings.lastCloudBackupAt,
                                cloudBackupStatus = state.settings.cloudBackupStatus,
                                isOnline = state.isOnline,
                                isRefreshing = overlayState.isRefreshing,
                                languageCode = langCode,
                                onRefresh = viewModel::refreshDashboard,
                                onOpenBackup = onOpenBackup
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                        }
                    }
                }

                // Upcoming Phase Dialog
                overlayState.selectedModule?.let { module ->
                    AlertDialog(
                        onDismissRequest = viewModel::dismissModuleDialog,
                        icon = {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.primaryContainer,
                                modifier = Modifier.size(52.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = module.icon,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(28.dp)
                                    )
                                }
                            }
                        },
                        title = {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = appString(module.labelRes),
                                    style = MaterialTheme.typography.titleLarge,
                                    textAlign = TextAlign.Center
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Surface(
                                    shape = RoundedCornerShape(20.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Upcoming,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Text(
                                            text = appString(R.string.label_upcoming_phase_badge),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }
                        },
                        text = {
                            Text(
                                text = appString(R.string.msg_module_next_phase),
                                style = MaterialTheme.typography.bodyLarge,
                                textAlign = TextAlign.Center,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("module_next_phase_message")
                            )
                        },
                        confirmButton = {
                            Button(
                                onClick = viewModel::dismissModuleDialog,
                                modifier = Modifier.testTag("module_dialog_ok_button")
                            ) {
                                Text(appString(R.string.action_ok))
                            }
                        }
                    )
                }

                // Recent Activity / Notifications Bottom Sheet
                if (overlayState.showActivitySheet) {
                    ModalBottomSheet(
                        onDismissRequest = viewModel::dismissActivitySheet
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 8.dp)
                                .testTag("activity_bottom_sheet")
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.History,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = appString(R.string.activity_sheet_title),
                                    style = MaterialTheme.typography.titleLarge
                                )
                            }
                            Spacer(modifier = Modifier.height(12.dp))
                            if (state.recentActivities.isEmpty()) {
                                Text(
                                    text = appString(R.string.activity_empty),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(vertical = 24.dp)
                                )
                            } else {
                                state.recentActivities.take(10).forEach { activity ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 8.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = activity.description,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.Medium
                                            )
                                            Text(
                                                text = DateTimeFormatterUtil.formatTimestamp(
                                                    activity.createdAt,
                                                    langCode
                                                ),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                                }
                            }
                            Spacer(modifier = Modifier.height(20.dp))
                        }
                    }
                }

                if (overlayState.showLogoutConfirmDialog) {
                    AlertDialog(
                        onDismissRequest = viewModel::dismissLogoutDialog,
                        icon = {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.Logout,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error
                            )
                        },
                        title = { Text(appString(R.string.logout_confirm_title)) },
                        text = { Text(appString(R.string.logout_confirm_message)) },
                        confirmButton = {
                            Button(
                                onClick = viewModel::confirmLogout,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.error
                                ),
                                modifier = Modifier.testTag("dashboard_confirm_logout_button")
                            ) {
                                Text(appString(R.string.settings_logout))
                            }
                        },
                        dismissButton = {
                            TextButton(
                                onClick = viewModel::dismissLogoutDialog,
                                modifier = Modifier.testTag("dashboard_cancel_logout_button")
                            ) {
                                Text(appString(R.string.action_cancel))
                            }
                        },
                        modifier = Modifier.testTag("dashboard_logout_confirm_dialog")
                    )
                }
            }
        }
    }
}

@Composable
private fun DashboardHeader(
    dairyProfile: DairyProfile?,
    onNotificationClick: () -> Unit,
    onHelpClick: () -> Unit,
    onSettingsClick: () -> Unit,
    onLogoutClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                OmkarDairyLogo(
                    logoPath = dairyProfile?.logoPath,
                    titleOverride = appString(R.string.app_name),
                    showSubtitle = false,
                    emblemSize = 40.dp,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                OutlinedButton(
                    onClick = onLogoutClick,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.65f)),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    ),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("dashboard_logout_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Logout,
                        contentDescription = appString(R.string.settings_logout),
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = appString(R.string.settings_logout),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = dairyProfile?.dairyName?.takeIf { it.isNotBlank() }
                        ?: appString(R.string.app_name),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 4.dp)
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onNotificationClick,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("dashboard_notifications_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.NotificationsNone,
                            contentDescription = appString(R.string.cd_notifications),
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    IconButton(
                        onClick = onHelpClick,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("dashboard_help_header_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.HelpOutline,
                            contentDescription = appString(R.string.cd_help_guide),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    IconButton(
                        onClick = onSettingsClick,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("dashboard_settings_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Settings,
                            contentDescription = appString(R.string.cd_settings),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DairyInfoCard(
    dairyProfile: DairyProfile?,
    onEditClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("dairy_info_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color.White.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Storefront,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Text(
                        text = dairyProfile?.dairyName ?: appString(R.string.dairy_setup_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = onEditClick,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("edit_dairy_info_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Edit,
                        contentDescription = appString(R.string.action_edit),
                        tint = Color.White
                    )
                }
            }

            val dairyCode = dairyProfile?.dairyCode
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Badge,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.85f),
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = if (!dairyCode.isNullOrBlank()) {
                        appString(R.string.label_dairy_code_prefix, dairyCode)
                    } else {
                        appString(R.string.label_dairy_code_unset)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.92f)
                )
            }

            if (dairyProfile != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.LocationOn,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.85f),
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "${dairyProfile.village}, ${dairyProfile.taluka}, ${dairyProfile.district}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.92f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun TodaySummarySection(
    todayLabel: String,
    cowLiters: Double,
    buffaloLiters: Double,
    morningLiters: Double,
    eveningLiters: Double,
    totalProducers: Int
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = appString(R.string.section_today_collection),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground
            )
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.primaryContainer
            ) {
                Text(
                    text = todayLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }

        // Cow & Buffalo Summary Cards side by side
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            MilkTypeSummaryCard(
                title = appString(R.string.card_cow_milk),
                value = appString(R.string.unit_liters_format, cowLiters),
                containerColor = OmkarColors.CowCardBg,
                accentColor = OmkarColors.CowAccent,
                testTag = "cow_milk_summary_card",
                modifier = Modifier.weight(1f)
            )
            MilkTypeSummaryCard(
                title = appString(R.string.card_buffalo_milk),
                value = appString(R.string.unit_liters_format, buffaloLiters),
                containerColor = OmkarColors.BuffaloCardBg,
                accentColor = OmkarColors.BuffaloAccent,
                testTag = "buffalo_milk_summary_card",
                modifier = Modifier.weight(1f)
            )
        }

        // Morning, Evening, Total Producers strip
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 12.dp, horizontal = 8.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                MiniStatMetric(
                    icon = Icons.Rounded.WbSunny,
                    label = appString(R.string.metric_morning),
                    value = appString(R.string.unit_liters_format, morningLiters),
                    testTag = "morning_collection_metric",
                    modifier = Modifier.weight(1f)
                )
                MiniStatMetric(
                    icon = Icons.Rounded.NightsStay,
                    label = appString(R.string.metric_evening),
                    value = appString(R.string.unit_liters_format, eveningLiters),
                    testTag = "evening_collection_metric",
                    modifier = Modifier.weight(1f)
                )
                MiniStatMetric(
                    icon = Icons.Rounded.Groups,
                    label = appString(R.string.metric_producers),
                    value = totalProducers.toString(),
                    testTag = "total_producers_metric",
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun MilkTypeSummaryCard(
    title: String,
    value: String,
    containerColor: Color,
    accentColor: Color,
    testTag: String,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = containerColor,
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.18f)),
        modifier = modifier.testTag(testTag)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(accentColor.copy(alpha = 0.15f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.WaterDrop,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    color = OmkarColors.NavyInk,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.ExtraBold,
                color = accentColor
            )
        }
    }
}

@Composable
private fun MiniStatMetric(
    icon: ImageVector,
    label: String,
    value: String,
    testTag: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .padding(horizontal = 4.dp)
            .testTag(testTag),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(18.dp)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun DashboardModuleCard(
    module: DairyModuleItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)),
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .testTag("module_${module.id}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = module.icon,
                    contentDescription = appString(module.labelRes),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(26.dp)
                )
            }
            Text(
                text = appString(module.labelRes),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun DashboardFooterCard(
    lastLocalBackupAt: Long?,
    lastCloudBackupAt: Long?,
    cloudBackupStatus: String?,
    isOnline: Boolean,
    isRefreshing: Boolean,
    languageCode: String,
    onRefresh: () -> Unit,
    onOpenBackup: () -> Unit = {}
) {
    val localText = if (lastLocalBackupAt != null) {
        DateTimeFormatterUtil.formatTimestamp(lastLocalBackupAt, languageCode)
    } else {
        appString(R.string.footer_local_update_never)
    }
    val cloudText = if (lastCloudBackupAt != null && !cloudBackupStatus.isNullOrBlank()) {
        "${DateTimeFormatterUtil.formatTimestamp(lastCloudBackupAt, languageCode)} ($cloudBackupStatus)"
    } else {
        appString(R.string.footer_cloud_not_configured)
    }

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("dashboard_footer_card")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = if (isOnline) OmkarColors.SuccessBg else OmkarColors.WarningBg
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = if (isOnline) Icons.Rounded.Wifi else Icons.Rounded.WifiOff,
                            contentDescription = null,
                            tint = if (isOnline) OmkarColors.SuccessGreen else OmkarColors.WarningAmber,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = if (isOnline) appString(R.string.status_online) else appString(R.string.status_offline),
                            style = MaterialTheme.typography.labelMedium,
                            color = if (isOnline) OmkarColors.SuccessGreen else OmkarColors.WarningAmber
                        )
                    }
                }

                OutlinedButton(
                    onClick = onRefresh,
                    enabled = !isRefreshing,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.testTag("dashboard_refresh_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(appString(R.string.action_refresh))
                }
            }

            Text(
                text = appString(R.string.footer_last_local_update, localText),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = if (lastCloudBackupAt != null) Icons.Rounded.CloudQueue else Icons.Rounded.CloudOff,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = "${appString(R.string.footer_cloud_backup_label)} $cloudText",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            OutlinedButton(
                onClick = onOpenBackup,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .testTag("dashboard_backup_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Backup,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(appString(R.string.p8_action_open_backup_module))
            }
        }
    }
}

@Composable
private fun Phase6ReceiptsQuickCard(
    onOpenReceiptHistory: () -> Unit,
    onOpenMonthlyStatementPdf: () -> Unit,
    onOpenTenDaySlip: () -> Unit = {}
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = OmkarColors.MintSurface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("dashboard_phase6_quick_card")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.PictureAsPdf,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = appString(R.string.subtitle_phase6_quick_hub),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onOpenReceiptHistory,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("dashboard_receipt_history_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ReceiptLong,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = appString(R.string.action_receipt_history),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Button(
                    onClick = onOpenMonthlyStatementPdf,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("dashboard_monthly_pdf_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PictureAsPdf,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = appString(R.string.action_monthly_statement_pdf),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Button(
                onClick = onOpenTenDaySlip,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .testTag("dashboard_ten_day_slip_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.ReceiptLong,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = appString(R.string.action_ten_day_salary_slip),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun Phase9GovernanceQuickCard(
    onOpenAuditHistory: () -> Unit,
    onOpenRecycleBin: () -> Unit,
    onOpenSyncStatus: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("dashboard_phase9_governance_card")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.VerifiedUser,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Column {
                    Text(
                        text = appString(R.string.p9_governance_section_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = OmkarColors.NavyInk
                    )
                    Text(
                        text = appString(R.string.p9_governance_section_desc),
                        style = MaterialTheme.typography.labelSmall,
                        color = OmkarColors.NavyMuted
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onOpenAuditHistory,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .testTag("dashboard_audit_history_button")
                ) {
                    Icon(Icons.Rounded.History, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = appString(R.string.p9_audit_history_title),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                OutlinedButton(
                    onClick = onOpenRecycleBin,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .testTag("dashboard_recycle_bin_button")
                ) {
                    Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = appString(R.string.p9_recycle_bin_title),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Button(
                onClick = onOpenSyncStatus,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .testTag("dashboard_sync_status_button")
            ) {
                Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = appString(R.string.p9_sync_status_title),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun AppHelperDashboardCard(
    helplineNumber: String?,
    onOpenHelper: () -> Unit,
    onCallHelpline: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
        tonalElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("dashboard_helper_card")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_helper_guide_banner),
                    contentDescription = appString(R.string.cd_help_guide),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(58.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .border(
                            width = 1.dp,
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.25f),
                            shape = RoundedCornerShape(12.dp)
                        )
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = appString(R.string.helper_dashboard_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = appString(R.string.helper_dashboard_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (!helplineNumber.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(onClick = onCallHelpline)
                        .testTag("dashboard_helpline_row")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SupportAgent,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = appString(R.string.helpline_label_short, helplineNumber),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        OutlinedButton(
                            onClick = onCallHelpline,
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("dashboard_helpline_call_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Call,
                                contentDescription = appString(R.string.cd_call_helpline),
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = appString(R.string.helpline_action_call),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            } else {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("dashboard_helpline_row")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SupportAgent,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = appString(R.string.helpline_not_configured_msg),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag("dashboard_helpline_not_configured_text")
                        )
                    }
                }
            }

            Button(
                onClick = onOpenHelper,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .testTag("dashboard_open_helper_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.HelpOutline,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = appString(R.string.helper_dashboard_btn),
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun FinanceDashboardSummaryCard(
    summary: DairyFinanceDashboardSummary,
    onOpenHub: () -> Unit,
    onOpenProfitLoss: () -> Unit,
    onOpenAnalytics: () -> Unit
) {
    var showToday by rememberSaveable { mutableStateOf(false) }
    val income = if (showToday) summary.todayIncome else summary.monthIncome
    val expenses = if (showToday) summary.todayExpenses else summary.monthExpenses
    val netPl = if (showToday) summary.todayNetProfitLoss else summary.monthNetProfitLoss
    val cashCollected = if (showToday) summary.todayCashCollected else summary.monthCashCollected
    val isProfit = netPl >= BigDecimal.ZERO

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.75f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("dashboard_finance_summary_card")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(OmkarColors.MintSurface),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.TrendingUp,
                            contentDescription = null,
                            tint = OmkarColors.TealPrimary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Text(
                        text = appString(R.string.p14_dash_finance_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = OmkarColors.NavyInk,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = showToday,
                        onClick = { showToday = true },
                        label = { Text(appString(R.string.p14_dash_today_toggle)) },
                        modifier = Modifier.testTag("dash_fin_toggle_today")
                    )
                    FilterChip(
                        selected = !showToday,
                        onClick = { showToday = false },
                        label = { Text(appString(R.string.p14_dash_month_toggle)) },
                        modifier = Modifier.testTag("dash_fin_toggle_month")
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FinanceDashMiniTile(
                    label = appString(R.string.p14_dash_income),
                    value = formatDashboardRupees(income),
                    bg = OmkarColors.SuccessBg,
                    fg = OmkarColors.SuccessGreen,
                    modifier = Modifier.weight(1f)
                )
                FinanceDashMiniTile(
                    label = appString(R.string.p14_dash_expenses),
                    value = formatDashboardRupees(expenses),
                    bg = OmkarColors.ErrorBg,
                    fg = OmkarColors.ErrorRed,
                    modifier = Modifier.weight(1f)
                )
                FinanceDashMiniTile(
                    label = appString(R.string.p14_dash_net_pl),
                    value = formatDashboardRupees(netPl),
                    bg = if (isProfit) OmkarColors.MintSurface else OmkarColors.WarningBg,
                    fg = if (isProfit) OmkarColors.TealDark else OmkarColors.ErrorRed,
                    modifier = Modifier.weight(1f)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FinanceDashMiniTile(
                    label = appString(R.string.p14_dash_pending_exp),
                    value = "${formatDashboardRupees(summary.pendingExpensesAmount)} (${summary.pendingExpensesCount})",
                    bg = OmkarColors.WarningBg,
                    fg = OmkarColors.WarningAmber,
                    modifier = Modifier.weight(1f)
                )
                FinanceDashMiniTile(
                    label = appString(R.string.p14_dash_cust_due),
                    value = formatDashboardRupees(summary.outstandingCustomerAmount),
                    bg = OmkarColors.MintSoftBackground,
                    fg = OmkarColors.NavyInk,
                    modifier = Modifier.weight(1f)
                )
                FinanceDashMiniTile(
                    label = appString(R.string.p14_dash_cash_collected),
                    value = formatDashboardRupees(cashCollected),
                    bg = OmkarColors.MintSoftBackground,
                    fg = OmkarColors.TealPrimary,
                    modifier = Modifier.weight(1f)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onOpenHub,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .testTag("dashboard_open_finance_hub_btn")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AccountBalanceWallet,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = appString(R.string.p14_dash_open_hub),
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Button(
                    onClick = onOpenProfitLoss,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .testTag("dashboard_open_pl_btn")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.TrendingUp,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = appString(R.string.p14_dash_open_pl),
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            OutlinedButton(
                onClick = onOpenAnalytics,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .testTag("dashboard_open_analytics_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Analytics,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = appString(R.string.p15_label_open_analytics),
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun FinanceDashMiniTile(
    label: String,
    value: String,
    bg: Color,
    fg: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = bg,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = OmkarColors.NavyMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = value,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = fg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private fun formatDashboardRupees(amount: BigDecimal): String =
    "₹${amount.setScale(2, RoundingMode.HALF_UP).toPlainString()}"


package com.omkar.dairy.presentation.security

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.GppBad
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PhonelinkLock
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.omkar.dairy.domain.model.AuditHistoryRecord
import com.omkar.dairy.domain.model.RegisteredDeviceItem
import com.omkar.dairy.domain.model.SecuritySessionItem
import com.omkar.dairy.domain.model.SessionRole
import com.omkar.dairy.presentation.components.appString
import com.omkar.dairy.presentation.theme.OmkarColors
import com.omkar.dairy.utils.DateTimeFormatterUtil

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SecurityDashboardScreen(
    viewModel: SecurityDashboardViewModel,
    languageCode: String,
    onBack: () -> Unit,
    onLoggedOutCurrentDevice: () -> Unit,
    onOpenSessionsScreen: () -> Unit = {}
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }

    BackHandler { onBack() }

    val snackMsg = uiState.feedback.messageRes?.let { resId ->
        val count = uiState.feedback.messageCountArg
        if (count != null) appString(resId, count) else appString(resId)
    }

    LaunchedEffect(snackMsg) {
        if (snackMsg != null) {
            snackbarHostState.showSnackbar(snackMsg)
            viewModel.consumeMessage()
        }
    }

    LaunchedEffect(uiState.feedback.currentDeviceLoggedOut) {
        if (uiState.feedback.currentDeviceLoggedOut) {
            viewModel.consumeCurrentDeviceLoggedOut()
            onLoggedOutCurrentDevice()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = appString(R.string.p15_security_dashboard_title),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = appString(R.string.p15_security_dashboard_subtitle),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("security_dashboard_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = appString(R.string.action_back)
                        )
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            if (!uiState.canViewSecurityDashboard) {
                LaunchedEffect(uiState.sessionState.role) {
                    viewModel.reportUnauthorizedDashboardVisit("security_dashboard")
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 520.dp)
                        .padding(24.dp)
                        .testTag("security_unauthorized_panel"),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.GppBad,
                        contentDescription = null,
                        tint = OmkarColors.ErrorRed,
                        modifier = Modifier.size(56.dp)
                    )
                    Text(
                        text = appString(R.string.p15_security_unauthorized_title),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = OmkarColors.NavyInk
                    )
                    Text(
                        text = appString(R.string.p15_security_unauthorized_msg),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        onClick = onBack,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("security_unauthorized_back_button")
                    ) {
                        Text(appString(R.string.action_back))
                    }
                }
            } else {
                val dashboard = uiState.dashboard
                val stats = dashboard.stats

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 760.dp)
                        .testTag("security_dashboard_screen"),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Scope Badge + Last Login Banner
                    item {
                        Card(
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = OmkarColors.MintSurface),
                            border = BorderStroke(1.dp, OmkarColors.TealPrimary.copy(alpha = 0.4f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Shield,
                                        contentDescription = null,
                                        tint = OmkarColors.TealPrimary
                                    )
                                    Text(
                                        text = if (dashboard.viewerRole == SessionRole.ADMIN) {
                                            appString(R.string.p15_security_scope_admin)
                                        } else {
                                            appString(R.string.p15_security_scope_owner)
                                        },
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = OmkarColors.NavyInk
                                    )
                                }
                                dashboard.lastLoginAtMillis?.let { lastTs ->
                                    Text(
                                        text = appString(
                                            R.string.p15_last_login_banner,
                                            DateTimeFormatterUtil.formatTimestamp(lastTs, languageCode),
                                            dashboard.lastLoginDeviceName ?: "-"
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = OmkarColors.NavyMuted
                                    )
                                }
                            }
                        }
                    }

                    // Section Tabs
                    item {
                        TabRow(
                            selectedTabIndex = selectedTab,
                            containerColor = MaterialTheme.colorScheme.surface
                        ) {
                            Tab(
                                selected = selectedTab == 0,
                                onClick = { selectedTab = 0 },
                                text = { Text(appString(R.string.p15_security_tab_overview), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                modifier = Modifier.testTag("security_tab_overview")
                            )
                            Tab(
                                selected = selectedTab == 1,
                                onClick = { selectedTab = 1 },
                                text = { Text(appString(R.string.p15_security_tab_sessions), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                modifier = Modifier.testTag("security_tab_sessions")
                            )
                            Tab(
                                selected = selectedTab == 2,
                                onClick = { selectedTab = 2 },
                                text = { Text(appString(R.string.p15_security_tab_devices), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                modifier = Modifier.testTag("security_tab_devices")
                            )
                            Tab(
                                selected = selectedTab == 3,
                                onClick = { selectedTab = 3 },
                                text = { Text(appString(R.string.p15_security_tab_events), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                modifier = Modifier.testTag("security_tab_events")
                            )
                        }
                    }

                    when (selectedTab) {
                        0 -> {
                            item {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        SecurityStatCard(
                                            label = appString(R.string.p15_stat_active_sessions),
                                            value = stats.activeSessionCount.toString(),
                                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                                            valueColor = OmkarColors.TealPrimary,
                                            modifier = Modifier.weight(1f)
                                        )
                                        SecurityStatCard(
                                            label = appString(R.string.p15_stat_locked_accounts),
                                            value = stats.lockedAccountCount.toString(),
                                            containerColor = if (stats.lockedAccountCount > 0) OmkarColors.ErrorBg else MaterialTheme.colorScheme.surfaceVariant,
                                            valueColor = if (stats.lockedAccountCount > 0) OmkarColors.ErrorRed else OmkarColors.NavyInk,
                                            modifier = Modifier.weight(1f)
                                        )
                                        SecurityStatCard(
                                            label = appString(R.string.p15_stat_failed_logins_24h),
                                            value = stats.failedLoginsLast24Hours.toString(),
                                            containerColor = if (stats.failedLoginsLast24Hours > 0) OmkarColors.WarningBg else MaterialTheme.colorScheme.surfaceVariant,
                                            valueColor = if (stats.failedLoginsLast24Hours > 0) OmkarColors.WarningAmber else OmkarColors.NavyInk,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        SecurityStatCard(
                                            label = appString(R.string.p15_stat_otp_requests_24h),
                                            value = stats.otpRequestsLast24Hours.toString(),
                                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                            valueColor = OmkarColors.NavyInk,
                                            modifier = Modifier.weight(1f)
                                        )
                                        SecurityStatCard(
                                            label = appString(R.string.p15_stat_suspicious_alerts),
                                            value = stats.suspiciousAlertsCount.toString(),
                                            containerColor = if (stats.suspiciousAlertsCount > 0) OmkarColors.ErrorBg else OmkarColors.SuccessBg,
                                            valueColor = if (stats.suspiciousAlertsCount > 0) OmkarColors.ErrorRed else OmkarColors.SuccessGreen,
                                            modifier = Modifier.weight(1f)
                                        )
                                        SecurityStatCard(
                                            label = appString(R.string.p15_stat_registered_devices),
                                            value = stats.registeredDevicesCount.toString(),
                                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                            valueColor = OmkarColors.NavyInk,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }
                            }

                            item {
                                Card(
                                    shape = RoundedCornerShape(16.dp),
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Lock,
                                                contentDescription = null,
                                                tint = OmkarColors.TealPrimary
                                            )
                                            Text(
                                                text = appString(R.string.p15_backup_v2_badge),
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = OmkarColors.NavyInk
                                            )
                                        }
                                        Text(
                                            text = if (dashboard.backupPassphraseConfigured) {
                                                appString(R.string.p15_security_passphrase_ready)
                                            } else {
                                                appString(R.string.p15_security_passphrase_missing)
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (dashboard.backupPassphraseConfigured) {
                                                OmkarColors.SuccessGreen
                                            } else {
                                                OmkarColors.WarningAmber
                                            }
                                        )
                                    }
                                }
                            }

                            item {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(
                                        onClick = onOpenSessionsScreen,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                            .testTag("security_open_my_sessions_button")
                                    ) {
                                        Icon(Icons.Rounded.PhonelinkLock, contentDescription = null)
                                        Spacer(Modifier.size(8.dp))
                                        Text(appString(R.string.p15_sessions_devices_title))
                                    }
                                    Button(
                                        onClick = viewModel::logoutAllOtherDevices,
                                        enabled = !uiState.feedback.isBusy,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                            .testTag("security_logout_other_devices_button")
                                    ) {
                                        Text(appString(R.string.p15_btn_logout_other_devices))
                                    }
                                    OutlinedButton(
                                        onClick = viewModel::logoutCurrentDevice,
                                        enabled = !uiState.feedback.isBusy,
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = OmkarColors.ErrorRed),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                            .testTag("security_logout_current_device_button")
                                    ) {
                                        Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = null)
                                        Spacer(Modifier.size(8.dp))
                                        Text(appString(R.string.p15_btn_logout_current_device))
                                    }
                                }
                            }
                        }

                        1 -> {
                            item {
                                Button(
                                    onClick = viewModel::logoutAllOtherDevices,
                                    enabled = !uiState.feedback.isBusy,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("security_sessions_revoke_others_button")
                                ) {
                                    Text(appString(R.string.p15_btn_logout_other_devices))
                                }
                            }
                            if (dashboard.activeSessions.isEmpty()) {
                                item { SecurityEmptyCard(appString(R.string.p15_empty_sessions)) }
                            } else {
                                items(dashboard.activeSessions, key = { it.sessionId }) { session ->
                                    SecuritySessionCard(
                                        session = session,
                                        languageCode = languageCode,
                                        enabled = !uiState.feedback.isBusy,
                                        onRevoke = { viewModel.revokeSession(session.sessionId) }
                                    )
                                }
                            }
                        }

                        2 -> {
                            if (dashboard.registeredDevices.isEmpty()) {
                                item { SecurityEmptyCard(appString(R.string.p15_empty_devices)) }
                            } else {
                                items(dashboard.registeredDevices, key = { it.deviceId }) { device ->
                                    RegisteredDeviceCard(
                                        device = device,
                                        languageCode = languageCode,
                                        enabled = !uiState.feedback.isBusy,
                                        onToggleTrust = {
                                            viewModel.toggleDeviceTrust(device.deviceId, !device.isTrusted)
                                        }
                                    )
                                }
                            }
                        }

                        3 -> {
                            if (dashboard.securityEvents.isEmpty()) {
                                item { SecurityEmptyCard(appString(R.string.p15_empty_security_events)) }
                            } else {
                                items(dashboard.securityEvents, key = { it.auditUuid }) { event ->
                                    SecurityAuditEventCard(event = event)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SecurityStatCard(
    label: String,
    value: String,
    containerColor: Color,
    valueColor: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = containerColor,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = valueColor
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = OmkarColors.NavyMuted,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
internal fun SecuritySessionCard(
    session: SecuritySessionItem,
    languageCode: String,
    enabled: Boolean,
    onRevoke: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("session_card_${session.sessionId}")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Devices,
                        contentDescription = null,
                        tint = OmkarColors.TealPrimary
                    )
                    Column {
                        Text(
                            text = session.deviceName,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = OmkarColors.NavyInk
                        )
                        Text(
                            text = "${session.actorRole.name} • ${session.actorLabel}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (session.isCurrentDevice) {
                    Surface(shape = RoundedCornerShape(8.dp), color = OmkarColors.SuccessBg) {
                        Text(
                            text = appString(R.string.p15_current_device_badge),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = OmkarColors.SuccessGreen,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            if (session.suspiciousFlag) {
                Surface(shape = RoundedCornerShape(8.dp), color = OmkarColors.ErrorBg) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Warning,
                            contentDescription = null,
                            tint = OmkarColors.ErrorRed,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "${appString(R.string.p15_suspicious_login_badge)} • ${session.suspiciousReason.orEmpty()}",
                            style = MaterialTheme.typography.labelSmall,
                            color = OmkarColors.ErrorRed
                        )
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = DateTimeFormatterUtil.formatTimestamp(session.lastActiveAtMillis, languageCode),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                OutlinedButton(
                    onClick = onRevoke,
                    enabled = enabled,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = OmkarColors.ErrorRed),
                    modifier = Modifier.testTag("revoke_session_${session.sessionId}")
                ) {
                    Text(appString(R.string.p15_btn_revoke_session))
                }
            }
        }
    }
}

@Composable
private fun RegisteredDeviceCard(
    device: RegisteredDeviceItem,
    languageCode: String,
    enabled: Boolean,
    onToggleTrust: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = device.deviceName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = OmkarColors.NavyInk
                    )
                    Text(
                        text = "${device.deviceModel} • Android ${device.osVersion} • ${device.actorRole.name}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (device.isTrusted) OmkarColors.SuccessBg else OmkarColors.WarningBg
                ) {
                    Text(
                        text = if (device.isTrusted) {
                            appString(R.string.p15_trusted_device_badge)
                        } else {
                            appString(R.string.p15_untrusted_device_badge)
                        },
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (device.isTrusted) OmkarColors.SuccessGreen else OmkarColors.WarningAmber,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = DateTimeFormatterUtil.formatTimestamp(device.lastSeenAtMillis, languageCode),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedButton(
                    onClick = onToggleTrust,
                    enabled = enabled,
                    modifier = Modifier.testTag("toggle_trust_${device.deviceId}")
                ) {
                    Icon(Icons.Rounded.VerifiedUser, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.size(6.dp))
                    Text(
                        text = if (device.isTrusted) {
                            appString(R.string.p15_btn_untrust_device)
                        } else {
                            appString(R.string.p15_btn_trust_device)
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun SecurityAuditEventCard(event: AuditHistoryRecord) {
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Security,
                        contentDescription = null,
                        tint = OmkarColors.TealPrimary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = event.actionType,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = OmkarColors.NavyInk
                    )
                }
                Text(
                    text = "${event.actionDate} ${event.actionTime}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            event.recordTitle?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = OmkarColors.NavyInk
                )
            }
            event.diffSummary?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = event.performedBy,
                style = MaterialTheme.typography.labelSmall,
                color = OmkarColors.TealPrimary
            )
        }
    }
}

@Composable
internal fun SecurityEmptyCard(message: String) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(18.dp)
        )
    }
}

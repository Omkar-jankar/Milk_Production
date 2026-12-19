package com.omkar.dairy.presentation.backup

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material3.Button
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.omkar.dairy.domain.model.BackupLocation
import com.omkar.dairy.domain.model.BackupStatus
import com.omkar.dairy.presentation.components.appString
import com.omkar.dairy.presentation.theme.OmkarColors
import com.omkar.dairy.utils.DateTimeFormatterUtil

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackupDashboardScreen(
    viewModel: BackupViewModel,
    languageCode: String,
    onBack: () -> Unit,
    onOpenRestore: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val dataState by viewModel.dataState.collectAsStateWithLifecycle()
    val controls by viewModel.controls.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }

    val safCreateLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        if (uri != null) {
            viewModel.triggerLocalBackup(safUri = uri)
        }
    }

    BackupConsentAndSnackbarEffect(
        controls = controls,
        snackbarHostState = snackbarHostState,
        viewModel = viewModel
    )

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = appString(R.string.p8_backup_dashboard_title),
                            style = MaterialTheme.typography.titleLarge,
                            color = OmkarColors.NavyInk
                        )
                        Text(
                            text = appString(R.string.p8_backup_dashboard_subtitle),
                            style = MaterialTheme.typography.labelSmall,
                            color = OmkarColors.NavyMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("backup_dashboard_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = appString(R.string.action_back),
                            tint = OmkarColors.NavyInk
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = onOpenSettings,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("backup_dashboard_top_settings_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Settings,
                            contentDescription = appString(R.string.p8_action_backup_settings),
                            tint = OmkarColors.TealPrimary
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
            )
        },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        containerColor = MaterialTheme.colorScheme.background
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 620.dp)
                    .testTag("backup_dashboard_screen"),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                val settings = dataState.settings
                val latest = dataState.latestSuccessful
                val showReminderBanner = settings.backupReminderEnabled && (
                    latest == null ||
                        (settings.nextScheduledBackupAt != null && System.currentTimeMillis() > settings.nextScheduledBackupAt)
                    )

                if (showReminderBanner) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = OmkarColors.WarningBg,
                            border = BorderStroke(1.dp, OmkarColors.WarningAmber.copy(alpha = 0.3f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("backup_reminder_banner")
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.NotificationsActive,
                                    contentDescription = null,
                                    tint = OmkarColors.WarningAmber
                                )
                                Text(
                                    text = appString(R.string.p8_reminder_banner),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = OmkarColors.NavyInk,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }

                // Active operation progress bar
                item {
                    BackupProgressCard(controls = controls)
                }

                // Encryption status card
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = if (settings.passphraseConfigured) OmkarColors.MintSurface else OmkarColors.WarningBg,
                        border = BorderStroke(
                            1.dp,
                            if (settings.passphraseConfigured) {
                                OmkarColors.TealPrimary.copy(alpha = 0.3f)
                            } else {
                                OmkarColors.WarningAmber.copy(alpha = 0.4f)
                            }
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("backup_encryption_status_card")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Key,
                                    contentDescription = null,
                                    tint = if (settings.passphraseConfigured) OmkarColors.TealPrimary else OmkarColors.WarningAmber
                                )
                                Text(
                                    text = if (settings.passphraseConfigured) {
                                        appString(R.string.p8_passphrase_configured_badge)
                                    } else {
                                        appString(R.string.p8_passphrase_missing_badge)
                                    },
                                    style = MaterialTheme.typography.labelLarge,
                                    color = OmkarColors.NavyInk
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    onClick = viewModel::openKeyRecoveryGuide,
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("backup_key_recovery_info_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Info,
                                        contentDescription = appString(R.string.p8_action_key_recovery_guide),
                                        tint = OmkarColors.TealPrimary
                                    )
                                }
                                TextButton(
                                    onClick = viewModel::openPassphraseDialog,
                                    modifier = Modifier.testTag("backup_manage_passphrase_button")
                                ) {
                                    Text(
                                        text = if (settings.passphraseConfigured) {
                                            appString(R.string.p8_action_change_passphrase)
                                        } else {
                                            appString(R.string.p8_action_set_passphrase)
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                // Backup Status Summary Card (7 required indicators)
                item {
                    val lastDateText = latest?.backupDate
                        ?: settings.lastSuccessfulBackupAt?.let { DateTimeFormatterUtil.formatDisplayDate(it, languageCode) }
                        ?: appString(R.string.p8_never_backed_up)
                    val lastTimeText = latest?.backupTime
                        ?: settings.lastSuccessfulBackupAt?.let { DateTimeFormatterUtil.formatTimestamp(it, languageCode) }
                        ?: "-"
                    val lastLoc = latest?.location ?: settings.lastBackupLocation
                    val lastLocationText = lastLoc?.let { locationLabel(it) } ?: "-"
                    val lastSizeBytes = latest?.fileSizeBytes ?: settings.lastBackupSizeBytes ?: 0L
                    val lastSizeText = if (lastSizeBytes > 0L) formatBackupSize(lastSizeBytes) else "-"
                    val lastStatus = latest?.status ?: settings.lastBackupStatus ?: BackupStatus.PENDING
                    val nextScheduledText = settings.nextScheduledBackupAt?.let {
                        DateTimeFormatterUtil.formatTimestamp(it, languageCode)
                    } ?: appString(R.string.p8_manual_only_schedule)
                    val pendingCount = dataState.pendingBackups.size
                    val pendingText = when {
                        pendingCount > 0 -> appString(R.string.p8_pending_count_format, pendingCount)
                        settings.pendingCloudSync -> appString(R.string.p8_status_pending)
                        else -> appString(R.string.p8_pending_none)
                    }

                    Card(
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, OmkarColors.DividerStroke),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("backup_status_summary_card")
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = appString(R.string.p8_label_backup_status),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = OmkarColors.NavyInk
                                )
                                BackupStatusChip(status = lastStatus)
                            }
                            HorizontalDivider(color = OmkarColors.DividerStroke.copy(alpha = 0.6f))
                            DashboardSummaryRow(appString(R.string.p8_label_last_backup_date), lastDateText)
                            DashboardSummaryRow(appString(R.string.p8_label_last_backup_time), lastTimeText)
                            DashboardSummaryRow(appString(R.string.p8_label_last_location), lastLocationText)
                            DashboardSummaryRow(appString(R.string.p8_label_file_size), lastSizeText)
                            DashboardSummaryRow(appString(R.string.p8_label_next_scheduled), nextScheduledText)
                            DashboardSummaryRow(appString(R.string.p8_label_pending_status), pendingText)
                            val hasRetryableCloud = dataState.pendingBackups.any { it.location != BackupLocation.LOCAL } ||
                                dataState.history.any {
                                    it.location != BackupLocation.LOCAL &&
                                        (it.status == BackupStatus.PENDING || it.status == BackupStatus.FAILED) &&
                                        !it.localUriOrPath.isNullOrBlank()
                                }
                            if (hasRetryableCloud) {
                                OutlinedButton(
                                    onClick = viewModel::retryAllPendingUploads,
                                    enabled = !controls.isBusy,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .minimumInteractiveComponentSize()
                                        .testTag("backup_retry_pending_button")
                                ) {
                                    Icon(Icons.Rounded.CloudUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(appString(R.string.p8_action_retry_pending))
                                }
                            }
                        }
                    }
                }

                // Primary Actions: Backup Now & Restore Backup
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = viewModel::triggerBackupNow,
                            enabled = !controls.isBusy,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .testTag("backup_now_button")
                        ) {
                            Icon(Icons.Rounded.Backup, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = appString(R.string.p8_action_backup_now),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        OutlinedButton(
                            onClick = onOpenRestore,
                            enabled = !controls.isBusy,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .testTag("backup_restore_nav_button")
                        ) {
                            Icon(Icons.Rounded.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = appString(R.string.p8_action_restore_backup),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                // Target Actions: Google Drive, Firebase, Local Backup (+ SAF export)
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, OmkarColors.DividerStroke),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column {
                            val driveSubtitle = dataState.settings.googleDriveConnectedEmail?.let {
                                appString(R.string.p8_connected_account, it)
                            } ?: appString(R.string.p8_not_connected)
                            BackupActionRow(
                                icon = Icons.Rounded.CloudUpload,
                                title = appString(R.string.p8_action_google_drive_backup),
                                subtitle = driveSubtitle,
                                enabled = !controls.isBusy,
                                onClick = viewModel::triggerGoogleDriveBackup,
                                testTag = "backup_google_drive_button"
                            )
                            HorizontalDivider(color = OmkarColors.DividerStroke.copy(alpha = 0.6f))
                            val firebaseSubtitle = dataState.settings.firebaseUserEmail?.let {
                                appString(R.string.p8_connected_account, it)
                            } ?: appString(R.string.p8_not_connected)
                            BackupActionRow(
                                icon = if (dataState.settings.firebaseUserUid != null) Icons.Rounded.CloudDone else Icons.Rounded.CloudQueue,
                                title = appString(R.string.p8_action_firebase_backup),
                                subtitle = firebaseSubtitle,
                                enabled = !controls.isBusy,
                                onClick = { viewModel.triggerFirebaseBackup(activity) },
                                testTag = "backup_firebase_button"
                            )
                            HorizontalDivider(color = OmkarColors.DividerStroke.copy(alpha = 0.6f))
                            BackupActionRow(
                                icon = Icons.Rounded.Storage,
                                title = appString(R.string.p8_action_local_backup),
                                subtitle = appString(R.string.p8_loc_local),
                                enabled = !controls.isBusy,
                                onClick = { viewModel.triggerLocalBackup() },
                                testTag = "backup_local_button"
                            )
                            HorizontalDivider(color = OmkarColors.DividerStroke.copy(alpha = 0.6f))
                            BackupActionRow(
                                icon = Icons.Rounded.FolderOpen,
                                title = appString(R.string.p8_action_local_export_saf),
                                subtitle = ".omkarbak",
                                enabled = !controls.isBusy,
                                onClick = {
                                    if (!dataState.settings.passphraseConfigured) {
                                        viewModel.openPassphraseDialog()
                                    } else {
                                        val stamp = DateTimeFormatterUtil.todayIsoDate()
                                        safCreateLauncher.launch("omkar_dairy_${stamp}.omkarbak")
                                    }
                                },
                                testTag = "backup_local_saf_button"
                            )
                        }
                    }
                }

                // Secondary Navigation: Backup History & Backup Settings
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, OmkarColors.DividerStroke),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column {
                            BackupActionRow(
                                icon = Icons.Rounded.History,
                                title = appString(R.string.p8_action_backup_history),
                                subtitle = "${dataState.history.size}",
                                enabled = true,
                                onClick = onOpenHistory,
                                testTag = "backup_history_nav_button"
                            )
                            HorizontalDivider(color = OmkarColors.DividerStroke.copy(alpha = 0.6f))
                            BackupActionRow(
                                icon = Icons.Rounded.Settings,
                                title = appString(R.string.p8_action_backup_settings),
                                subtitle = frequencyLabel(dataState.settings.frequency),
                                enabled = true,
                                onClick = onOpenSettings,
                                testTag = "backup_settings_nav_button"
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                }
            }
        }
    }

    RecoveryPassphraseDialog(controls = controls, viewModel = viewModel)
    KeyRecoveryGuideDialog(show = controls.showKeyRecoveryGuide, onDismiss = viewModel::dismissKeyRecoveryGuide)
}

@Composable
private fun DashboardSummaryRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = OmkarColors.NavyMuted,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = OmkarColors.NavyInk
        )
    }
}

@Composable
private fun BackupActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    enabled: Boolean,
    onClick: () -> Unit,
    testTag: String,
    tint: Color = OmkarColors.TealPrimary
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(tint.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(22.dp)
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = OmkarColors.NavyInk
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = OmkarColors.NavyMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = OmkarColors.NavyMuted
        )
    }
}

package com.omkar.dairy.presentation.backup

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.omkar.dairy.domain.model.BackupFrequency
import com.omkar.dairy.presentation.components.appString
import com.omkar.dairy.presentation.theme.OmkarColors
import com.omkar.dairy.utils.DateTimeFormatterUtil

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackupSettingsScreen(
    viewModel: BackupViewModel,
    languageCode: String,
    onBack: () -> Unit
) {
    val dataState by viewModel.dataState.collectAsStateWithLifecycle()
    val controls by viewModel.controls.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val settings = dataState.settings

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
                    Text(
                        text = appString(R.string.p8_settings_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = OmkarColors.NavyInk
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("backup_settings_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = appString(R.string.action_back),
                            tint = OmkarColors.NavyInk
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
                    .testTag("backup_settings_screen"),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Schedule & Auto Backup Card
                item {
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, OmkarColors.DividerStroke),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Rounded.Schedule, contentDescription = null, tint = OmkarColors.TealPrimary)
                                    Column {
                                        Text(
                                            text = appString(R.string.p8_setting_auto_backup),
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = OmkarColors.NavyInk
                                        )
                                        Text(
                                            text = appString(R.string.p8_setting_auto_backup_desc),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = OmkarColors.NavyMuted
                                        )
                                    }
                                }
                                Switch(
                                    checked = settings.autoBackupEnabled,
                                    onCheckedChange = viewModel::updateAutoBackupEnabled,
                                    modifier = Modifier.testTag("backup_settings_auto_switch")
                                )
                            }

                            HorizontalDivider(color = OmkarColors.DividerStroke.copy(alpha = 0.6f))

                            Text(
                                text = appString(R.string.p8_setting_frequency),
                                style = MaterialTheme.typography.labelLarge,
                                color = OmkarColors.TealPrimary
                            )

                            BackupFrequency.entries.forEach { freq ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .minimumInteractiveComponentSize()
                                        .clickable { viewModel.updateFrequency(freq) }
                                        .testTag("backup_freq_${freq.name}"),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    RadioButton(
                                        selected = settings.frequency == freq,
                                        onClick = { viewModel.updateFrequency(freq) }
                                    )
                                    Text(
                                        text = frequencyLabel(freq),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = OmkarColors.NavyInk
                                    )
                                }
                            }
                        }
                    }
                }

                // Cloud Accounts Card (Google Drive + Firebase)
                item {
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, OmkarColors.DividerStroke),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            // Google Drive
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Rounded.CloudQueue, contentDescription = null, tint = OmkarColors.TealPrimary)
                                    Column {
                                        Text(
                                            text = appString(R.string.p8_setting_drive_enable),
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = OmkarColors.NavyInk
                                        )
                                        Text(
                                            text = settings.googleDriveConnectedEmail?.let {
                                                appString(R.string.p8_connected_account, it)
                                            } ?: appString(R.string.p8_not_connected),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = OmkarColors.NavyMuted
                                        )
                                    }
                                }
                                Switch(
                                    checked = settings.googleDriveEnabled,
                                    onCheckedChange = viewModel::updateGoogleDriveEnabled,
                                    modifier = Modifier.testTag("backup_settings_drive_switch")
                                )
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = viewModel::connectGoogleDriveAccount,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .minimumInteractiveComponentSize()
                                        .testTag("backup_settings_drive_connect_button")
                                ) {
                                    Text(appString(R.string.p8_action_connect_google_drive))
                                }
                                if (settings.googleDriveConnectedEmail != null || settings.googleDriveEnabled) {
                                    TextButton(
                                        onClick = viewModel::disconnectGoogleDrive,
                                        modifier = Modifier.testTag("backup_settings_drive_disconnect_button")
                                    ) {
                                        Text(appString(R.string.p8_action_disconnect))
                                    }
                                }
                            }

                            HorizontalDivider(color = OmkarColors.DividerStroke.copy(alpha = 0.6f))

                            // Firebase Cloud
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        imageVector = if (settings.firebaseUserUid != null) Icons.Rounded.CloudDone else Icons.Rounded.CloudQueue,
                                        contentDescription = null,
                                        tint = OmkarColors.TealPrimary
                                    )
                                    Column {
                                        Text(
                                            text = appString(R.string.p8_setting_firebase_enable),
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = OmkarColors.NavyInk
                                        )
                                        Text(
                                            text = settings.firebaseUserEmail?.let {
                                                appString(R.string.p8_connected_account, it)
                                            } ?: appString(R.string.p8_not_connected),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = OmkarColors.NavyMuted
                                        )
                                    }
                                }
                                Switch(
                                    checked = settings.firebaseEnabled,
                                    onCheckedChange = viewModel::updateFirebaseEnabled,
                                    modifier = Modifier.testTag("backup_settings_firebase_switch")
                                )
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = { if (activity != null) viewModel.connectFirebaseAccount(activity) },
                                    enabled = activity != null && !controls.isBusy,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .minimumInteractiveComponentSize()
                                        .testTag("backup_settings_firebase_connect_button")
                                ) {
                                    Text(appString(R.string.p8_action_connect_firebase))
                                }
                                if (settings.firebaseUserUid != null) {
                                    TextButton(
                                        onClick = viewModel::disconnectFirebaseAccount,
                                        modifier = Modifier.testTag("backup_settings_firebase_disconnect_button")
                                    ) {
                                        Text(appString(R.string.p8_action_disconnect))
                                    }
                                }
                            }
                        }
                    }
                }

                // Network, Reminder & Export Constraints Card
                item {
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, OmkarColors.DividerStroke),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Rounded.Wifi, contentDescription = null, tint = OmkarColors.TealPrimary)
                                    Column {
                                        Text(
                                            text = appString(R.string.p8_setting_wifi_only),
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = OmkarColors.NavyInk
                                        )
                                        Text(
                                            text = appString(R.string.p8_setting_wifi_only_desc),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = OmkarColors.NavyMuted
                                        )
                                    }
                                }
                                Switch(
                                    checked = settings.wifiOnly,
                                    onCheckedChange = viewModel::updateWifiOnly,
                                    modifier = Modifier.testTag("backup_settings_wifi_switch")
                                )
                            }

                            HorizontalDivider(color = OmkarColors.DividerStroke.copy(alpha = 0.6f))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Rounded.NotificationsActive, contentDescription = null, tint = OmkarColors.TealPrimary)
                                    Column {
                                        Text(
                                            text = appString(R.string.p8_setting_reminder),
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = OmkarColors.NavyInk
                                        )
                                        Text(
                                            text = appString(R.string.p8_setting_reminder_desc),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = OmkarColors.NavyMuted
                                        )
                                    }
                                }
                                Switch(
                                    checked = settings.backupReminderEnabled,
                                    onCheckedChange = viewModel::updateBackupReminder,
                                    modifier = Modifier.testTag("backup_settings_reminder_switch")
                                )
                            }

                            HorizontalDivider(color = OmkarColors.DividerStroke.copy(alpha = 0.6f))

                            Text(
                                text = "${appString(R.string.p8_label_last_backup_date)}: ${
                                    settings.lastSuccessfulBackupAt?.let {
                                        DateTimeFormatterUtil.formatTimestamp(it, languageCode)
                                    } ?: appString(R.string.p8_never_backed_up)
                                }",
                                style = MaterialTheme.typography.bodySmall,
                                color = OmkarColors.NavyInk
                            )
                            Text(
                                text = "${appString(R.string.p8_label_next_scheduled)}: ${
                                    settings.nextScheduledBackupAt?.let {
                                        DateTimeFormatterUtil.formatTimestamp(it, languageCode)
                                    } ?: appString(R.string.p8_manual_only_schedule)
                                }",
                                style = MaterialTheme.typography.bodySmall,
                                color = OmkarColors.NavyMuted
                            )
                        }
                    }
                }

                // Encryption & Local Export Card
                item {
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, OmkarColors.DividerStroke),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = viewModel::openPassphraseDialog,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .minimumInteractiveComponentSize()
                                    .testTag("backup_settings_passphrase_button")
                            ) {
                                Icon(Icons.Rounded.Key, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    if (settings.passphraseConfigured) {
                                        appString(R.string.p8_action_change_passphrase)
                                    } else {
                                        appString(R.string.p8_action_set_passphrase)
                                    }
                                )
                            }

                            OutlinedButton(
                                onClick = {
                                    if (!settings.passphraseConfigured) {
                                        viewModel.openPassphraseDialog()
                                    } else {
                                        val stamp = DateTimeFormatterUtil.todayIsoDate()
                                        safCreateLauncher.launch("omkar_dairy_${stamp}.omkarbak")
                                    }
                                },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .minimumInteractiveComponentSize()
                                    .testTag("backup_settings_export_saf_button")
                            ) {
                                Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(appString(R.string.p8_action_local_export_saf))
                            }

                            TextButton(
                                onClick = viewModel::openKeyRecoveryGuide,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("backup_settings_key_guide_button")
                            ) {
                                Icon(Icons.Rounded.Info, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(appString(R.string.p8_action_key_recovery_guide))
                            }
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

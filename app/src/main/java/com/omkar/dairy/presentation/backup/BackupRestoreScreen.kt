package com.omkar.dairy.presentation.backup

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.omkar.dairy.domain.model.BackupLocation
import com.omkar.dairy.domain.model.BackupRecord
import com.omkar.dairy.domain.model.BackupStatus
import com.omkar.dairy.domain.model.RemoteBackupItem
import com.omkar.dairy.domain.model.RestoreHistoryItem
import com.omkar.dairy.domain.model.RestoreOutcomeStatus
import com.omkar.dairy.presentation.components.appString
import com.omkar.dairy.presentation.theme.OmkarColors
import com.omkar.dairy.utils.DateTimeFormatterUtil

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackupRestoreScreen(
    viewModel: BackupViewModel,
    languageCode: String,
    onBack: () -> Unit
) {
    val dataState by viewModel.dataState.collectAsStateWithLifecycle()
    val controls by viewModel.controls.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }

    val openSafLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.prepareRestoreFromSafUri(uri)
        }
    }

    BackupConsentAndSnackbarEffect(
        controls = controls,
        snackbarHostState = snackbarHostState,
        viewModel = viewModel
    )

    val localCandidates = remember(dataState.history) {
        dataState.history.filter {
            it.location == BackupLocation.LOCAL &&
                it.status == BackupStatus.SUCCESSFUL &&
                !it.localUriOrPath.isNullOrBlank()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = appString(R.string.p8_restore_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = OmkarColors.NavyInk
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("backup_restore_back_button")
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
                    .testTag("backup_restore_screen"),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item {
                    BackupProgressCard(controls = controls)
                }

                // 1. Local SAF File Picker + Internal Backups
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
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Rounded.Storage, contentDescription = null, tint = OmkarColors.TealPrimary)
                                Text(
                                    text = appString(R.string.p8_loc_local),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = OmkarColors.NavyInk
                                )
                            }
                            Button(
                                onClick = { openSafLauncher.launch(arrayOf("*/*")) },
                                enabled = !controls.isBusy,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .minimumInteractiveComponentSize()
                                    .testTag("restore_pick_saf_file_button")
                            ) {
                                Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(appString(R.string.p8_action_select_backup_file))
                            }

                            if (localCandidates.isNotEmpty()) {
                                HorizontalDivider(color = OmkarColors.DividerStroke.copy(alpha = 0.6f))
                                localCandidates.take(10).forEach { record ->
                                    LocalRestoreRow(
                                        record = record,
                                        enabled = !controls.isBusy,
                                        onRestoreClick = { viewModel.prepareRestoreFromHistoryRecord(record) }
                                    )
                                }
                            }
                        }
                    }
                }

                // 2. Google Drive Remote Backups
                item {
                    RemoteSourceCard(
                        title = appString(R.string.p8_loc_google_drive),
                        actionLabel = appString(R.string.p8_action_fetch_drive_backups),
                        isLoading = controls.isLoadingDriveList,
                        items = controls.driveBackups,
                        languageCode = languageCode,
                        enabled = !controls.isBusy,
                        buttonTestTag = "restore_refresh_drive_button",
                        onFetch = viewModel::loadGoogleDriveBackups,
                        onRestoreItem = viewModel::prepareRestoreFromRemoteItem
                    )
                }

                // 3. Firebase Cloud Remote Backups
                item {
                    RemoteSourceCard(
                        title = appString(R.string.p8_loc_firebase),
                        actionLabel = if (dataState.settings.firebaseUserUid == null && activity != null) {
                            appString(R.string.p8_action_connect_firebase)
                        } else {
                            appString(R.string.p8_action_fetch_firebase_backups)
                        },
                        isLoading = controls.isLoadingFirebaseList,
                        items = controls.firebaseBackups,
                        languageCode = languageCode,
                        enabled = !controls.isBusy,
                        buttonTestTag = "restore_refresh_firebase_button",
                        onFetch = {
                            if (dataState.settings.firebaseUserUid == null && activity != null) {
                                viewModel.connectFirebaseAccount(activity)
                            } else {
                                viewModel.loadFirebaseBackups()
                            }
                        },
                        onRestoreItem = viewModel::prepareRestoreFromRemoteItem
                    )
                }

                // 4. Restore History Log
                item {
                    RestoreHistoryCard(
                        entries = dataState.restoreHistory,
                        languageCode = languageCode
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                }
            }
        }
    }

    RestoreConfirmationDialog(
        controls = controls,
        passphraseHint = dataState.settings.passphraseHint,
        languageCode = languageCode,
        viewModel = viewModel
    )
    RestoreSuccessDialog(
        summary = controls.lastRestoreSummary,
        onDismiss = viewModel::dismissRestoreSummary
    )
}

@Composable
private fun LocalRestoreRow(
    record: BackupRecord,
    enabled: Boolean,
    onRestoreClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = OmkarColors.MintSoftBackground,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = record.fileName,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = OmkarColors.NavyInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${record.backupDate} • ${record.backupTime} • ${formatBackupSize(record.fileSizeBytes)} • ${
                        backupTypeLabel(record.backupType)
                    }",
                    style = MaterialTheme.typography.labelSmall,
                    color = OmkarColors.NavyMuted
                )
            }
            TextButton(
                onClick = onRestoreClick,
                enabled = enabled,
                modifier = Modifier.testTag("restore_local_item_${record.backupId}")
            ) {
                Icon(Icons.Rounded.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text(appString(R.string.p8_action_restore))
            }
        }
    }
}

@Composable
private fun RemoteSourceCard(
    title: String,
    actionLabel: String,
    isLoading: Boolean,
    items: List<RemoteBackupItem>,
    languageCode: String,
    enabled: Boolean,
    buttonTestTag: String,
    onFetch: () -> Unit,
    onRestoreItem: (RemoteBackupItem) -> Unit
) {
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
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Rounded.CloudDownload, contentDescription = null, tint = OmkarColors.TealPrimary)
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = OmkarColors.NavyInk
                    )
                }
                if (isLoading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = OmkarColors.TealPrimary
                    )
                }
            }

            OutlinedButton(
                onClick = onFetch,
                enabled = enabled && !isLoading,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .testTag(buttonTestTag)
            ) {
                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(actionLabel)
            }

            if (items.isEmpty() && !isLoading) {
                Text(
                    text = appString(R.string.p8_empty_remote_list),
                    style = MaterialTheme.typography.bodySmall,
                    color = OmkarColors.NavyMuted
                )
            } else {
                items.forEach { item ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = OmkarColors.MintSoftBackground,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.fileName,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = OmkarColors.NavyInk,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${
                                        DateTimeFormatterUtil.formatTimestamp(item.createdAtMillis, languageCode)
                                    } • ${formatBackupSize(item.fileSizeBytes)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = OmkarColors.NavyMuted
                                )
                            }
                            TextButton(
                                onClick = { onRestoreItem(item) },
                                enabled = enabled,
                                modifier = Modifier.testTag("restore_remote_item_${item.backupId}")
                            ) {
                                Icon(Icons.Rounded.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(appString(R.string.p8_action_restore))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RestoreHistoryCard(
    entries: List<RestoreHistoryItem>,
    languageCode: String
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, OmkarColors.DividerStroke),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("restore_history_card")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = appString(R.string.p15_restore_history_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = OmkarColors.NavyInk
            )
            if (entries.isEmpty()) {
                Text(
                    text = appString(R.string.p15_restore_history_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = OmkarColors.NavyMuted
                )
            } else {
                entries.take(15).forEach { item ->
                    val statusColor = when (item.status) {
                        RestoreOutcomeStatus.SUCCESS -> OmkarColors.SuccessGreen
                        RestoreOutcomeStatus.REJECTED_TAMPERED,
                        RestoreOutcomeStatus.FAILED -> OmkarColors.ErrorRed
                        RestoreOutcomeStatus.CANCELLED -> OmkarColors.WarningAmber
                    }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = OmkarColors.MintSoftBackground,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = item.fileName,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = OmkarColors.NavyInk,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = item.status.name,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = statusColor
                                )
                            }
                            Text(
                                text = "${
                                    DateTimeFormatterUtil.formatTimestamp(item.restoredAtMillis, languageCode)
                                } • ${locationLabel(item.sourceLocation)} • ${
                                    appString(R.string.p15_restore_records_count, item.restoredRecordCount)
                                }",
                                style = MaterialTheme.typography.labelSmall,
                                color = OmkarColors.NavyMuted
                            )
                            item.errorDetails?.let { err ->
                                Text(
                                    text = err,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = OmkarColors.ErrorRed,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

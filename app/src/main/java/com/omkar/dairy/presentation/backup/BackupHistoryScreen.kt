package com.omkar.dairy.presentation.backup

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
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
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.omkar.dairy.domain.model.BackupLocation
import com.omkar.dairy.domain.model.BackupRecord
import com.omkar.dairy.domain.model.BackupStatus
import com.omkar.dairy.presentation.components.appString
import com.omkar.dairy.presentation.theme.OmkarColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackupHistoryScreen(
    viewModel: BackupViewModel,
    languageCode: String,
    onBack: () -> Unit
) {
    val dataState by viewModel.dataState.collectAsStateWithLifecycle()
    val controls by viewModel.controls.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    BackupConsentAndSnackbarEffect(
        controls = controls,
        snackbarHostState = snackbarHostState,
        viewModel = viewModel
    )

    val filteredRecords = remember(dataState.history, controls.historyFilter) {
        when (controls.historyFilter) {
            HistoryFilter.ALL -> dataState.history
            HistoryFilter.LOCAL -> dataState.history.filter { it.location == BackupLocation.LOCAL }
            HistoryFilter.GOOGLE_DRIVE -> dataState.history.filter { it.location == BackupLocation.GOOGLE_DRIVE }
            HistoryFilter.FIREBASE -> dataState.history.filter { it.location == BackupLocation.FIREBASE }
            HistoryFilter.ATTENTION -> dataState.history.filter {
                it.status == BackupStatus.PENDING || it.status == BackupStatus.FAILED
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = appString(R.string.p8_history_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = OmkarColors.NavyInk
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("backup_history_back_button")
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
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 620.dp)
                    .testTag("backup_history_screen")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    HistoryFilterChip(
                        label = appString(R.string.p8_filter_all),
                        selected = controls.historyFilter == HistoryFilter.ALL,
                        onClick = { viewModel.selectHistoryFilter(HistoryFilter.ALL) },
                        testTag = "history_filter_all"
                    )
                    HistoryFilterChip(
                        label = appString(R.string.p8_loc_local),
                        selected = controls.historyFilter == HistoryFilter.LOCAL,
                        onClick = { viewModel.selectHistoryFilter(HistoryFilter.LOCAL) },
                        testTag = "history_filter_local"
                    )
                    HistoryFilterChip(
                        label = appString(R.string.p8_loc_google_drive),
                        selected = controls.historyFilter == HistoryFilter.GOOGLE_DRIVE,
                        onClick = { viewModel.selectHistoryFilter(HistoryFilter.GOOGLE_DRIVE) },
                        testTag = "history_filter_drive"
                    )
                    HistoryFilterChip(
                        label = appString(R.string.p8_loc_firebase),
                        selected = controls.historyFilter == HistoryFilter.FIREBASE,
                        onClick = { viewModel.selectHistoryFilter(HistoryFilter.FIREBASE) },
                        testTag = "history_filter_firebase"
                    )
                    HistoryFilterChip(
                        label = appString(R.string.p8_filter_attention),
                        selected = controls.historyFilter == HistoryFilter.ATTENTION,
                        onClick = { viewModel.selectHistoryFilter(HistoryFilter.ATTENTION) },
                        testTag = "history_filter_attention"
                    )
                }

                BackupProgressCard(controls = controls)

                if (filteredRecords.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(32.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.History,
                                contentDescription = null,
                                tint = OmkarColors.NavyMuted,
                                modifier = Modifier.size(44.dp)
                            )
                            Text(
                                text = appString(R.string.p8_empty_history),
                                style = MaterialTheme.typography.bodyMedium,
                                color = OmkarColors.NavyMuted
                            )
                        }
                    }
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(filteredRecords, key = { it.backupId }) { record ->
                            BackupHistoryCard(
                                record = record,
                                busy = controls.isBusy,
                                onViewDetails = { viewModel.selectHistoryRecord(record) },
                                onRestore = { viewModel.prepareRestoreFromHistoryRecord(record) },
                                onRetry = { viewModel.retryBackup(record) }
                            )
                        }
                    }
                }
            }
        }
    }

    controls.selectedHistoryRecord?.let { rec ->
        BackupHistoryDetailDialog(
            record = rec,
            onDismiss = { viewModel.selectHistoryRecord(null) }
        )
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
private fun HistoryFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        modifier = Modifier.testTag(testTag)
    )
}

@Composable
private fun BackupHistoryCard(
    record: BackupRecord,
    busy: Boolean,
    onViewDetails: () -> Unit,
    onRestore: () -> Unit,
    onRetry: () -> Unit
) {
    val canRestore = !record.localUriOrPath.isNullOrBlank() || !record.remoteFileId.isNullOrBlank()
    val canRetry = record.location != BackupLocation.LOCAL &&
        (record.status == BackupStatus.PENDING || record.status == BackupStatus.FAILED) &&
        !record.localUriOrPath.isNullOrBlank()
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, OmkarColors.DividerStroke),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("history_card_${record.backupId}")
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
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = record.backupId,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = OmkarColors.NavyInk,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${record.backupDate} • ${record.backupTime}",
                        style = MaterialTheme.typography.labelMedium,
                        color = OmkarColors.NavyMuted
                    )
                }
                BackupStatusChip(status = record.status)
            }

            HorizontalDivider(color = OmkarColors.DividerStroke.copy(alpha = 0.6f))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "${locationLabel(record.location)} • ${backupTypeLabel(record.backupType)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = OmkarColors.NavyInk
                )
                Text(
                    text = "${formatBackupSize(record.fileSizeBytes)} • v${record.formatVersion}/DB${record.schemaVersion}",
                    style = MaterialTheme.typography.labelMedium,
                    color = OmkarColors.TealPrimary,
                    fontWeight = FontWeight.SemiBold
                )
            }

            if (!record.errorDetails.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = OmkarColors.ErrorBg,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "${appString(R.string.p8_label_error_details)}: ${record.errorDetails}",
                        style = MaterialTheme.typography.labelSmall,
                        color = OmkarColors.ErrorRed,
                        modifier = Modifier.padding(8.dp),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onViewDetails,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .testTag("history_details_${record.backupId}")
                ) {
                    Icon(Icons.Rounded.Info, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(appString(R.string.p8_action_view_details))
                }
                if (canRetry) {
                    Button(
                        onClick = onRetry,
                        enabled = !busy,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .testTag("history_retry_${record.backupId}")
                    ) {
                        Icon(Icons.Rounded.CloudUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(appString(R.string.p8_action_retry_upload))
                    }
                } else if (canRestore && record.status == BackupStatus.SUCCESSFUL) {
                    Button(
                        onClick = onRestore,
                        enabled = !busy,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .testTag("history_restore_${record.backupId}")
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

@Composable
private fun BackupHistoryDetailDialog(
    record: BackupRecord,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.Info, contentDescription = null, tint = OmkarColors.TealPrimary) },
        title = { Text(appString(R.string.p8_action_view_details)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                DetailLine(appString(R.string.p8_label_backup_id), record.backupId)
                DetailLine(appString(R.string.p8_label_last_backup_date), "${record.backupDate} ${record.backupTime}")
                DetailLine(appString(R.string.p8_label_last_location), locationLabel(record.location))
                DetailLine(appString(R.string.p8_label_backup_status), backupTypeLabel(record.backupType))
                DetailLine(appString(R.string.p8_label_file_size), formatBackupSize(record.fileSizeBytes))
                DetailLine(
                    appString(R.string.p8_label_version),
                    "Format v${record.formatVersion} / DB v${record.schemaVersion}"
                )
                DetailLine(appString(R.string.p8_label_records_summary), record.recordCountSummary.ifBlank { "-" })
                Text(
                    text = appString(R.string.p8_label_checksum),
                    style = MaterialTheme.typography.labelSmall,
                    color = OmkarColors.NavyMuted
                )
                Text(
                    text = record.sha256Checksum.ifBlank { "-" },
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    color = OmkarColors.NavyInk
                )
                if (!record.errorDetails.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    DetailLine(appString(R.string.p8_label_error_details), record.errorDetails)
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) {
                Text(appString(R.string.action_close))
            }
        }
    )
}

@Composable
private fun DetailLine(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = OmkarColors.NavyMuted)
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = OmkarColors.NavyInk
        )
    }
}

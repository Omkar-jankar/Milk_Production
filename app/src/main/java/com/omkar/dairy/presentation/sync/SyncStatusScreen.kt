package com.omkar.dairy.presentation.sync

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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.omkar.dairy.domain.model.ConflictResolutionChoice
import com.omkar.dairy.domain.model.SyncQueueItem
import com.omkar.dairy.presentation.audit.SyncMiniStatusBadge
import com.omkar.dairy.presentation.backup.findActivity
import com.omkar.dairy.presentation.components.appString
import com.omkar.dairy.presentation.theme.OmkarColors
import com.omkar.dairy.utils.DateTimeFormatterUtil

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SyncStatusScreen(
    viewModel: SyncViewModel,
    languageCode: String,
    onBack: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val feedback by viewModel.feedback.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }

    var conflictToResolve by remember { mutableStateOf<SyncQueueItem?>(null) }

    val resolvedFeedbackText: String? = feedback?.let { fb ->
        when {
            fb.messageRes != null && fb.formatArgs.isNotEmpty() ->
                appString(fb.messageRes, *fb.formatArgs.toTypedArray())
            fb.messageRes != null ->
                appString(fb.messageRes)
            else -> fb.rawMessage
        }
    }
    LaunchedEffect(resolvedFeedbackText) {
        if (!resolvedFeedbackText.isNullOrBlank()) {
            snackbarHostState.showSnackbar(resolvedFeedbackText)
            viewModel.consumeFeedback()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = appString(R.string.p9_sync_status_title),
                            style = MaterialTheme.typography.titleLarge,
                            color = OmkarColors.NavyInk
                        )
                        Text(
                            text = appString(R.string.p9_sync_status_subtitle),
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
                            .testTag("sync_status_back_button")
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
            val summary = state.summary
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 680.dp)
                    .testTag("sync_status_screen"),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (state.isBusy) {
                    item {
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth(),
                            color = OmkarColors.TealPrimary
                        )
                    }
                }

                // Account Sign-In Card
                item {
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.75f)),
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
                                Icon(
                                    imageVector = Icons.Rounded.AccountCircle,
                                    contentDescription = null,
                                    tint = OmkarColors.TealPrimary
                                )
                                Text(
                                    text = appString(R.string.p9_sync_account_title),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = OmkarColors.NavyInk
                                )
                            }

                            if (summary.isSignedIn) {
                                val emailText = summary.signedInEmail ?: "Google Account"
                                Text(
                                    text = appString(R.string.p9_sync_signed_in_as, emailText),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = OmkarColors.SuccessGreen,
                                    fontWeight = FontWeight.Medium
                                )
                                OutlinedButton(
                                    onClick = viewModel::disconnectAccount,
                                    enabled = !state.isBusy,
                                    modifier = Modifier.testTag("sync_disconnect_button")
                                ) {
                                    Text(appString(R.string.p9_sync_disconnect))
                                }
                            } else {
                                Text(
                                    text = appString(R.string.p9_sync_not_signed_in),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = OmkarColors.NavyMuted
                                )
                                Button(
                                    onClick = {
                                        if (activity != null) {
                                            viewModel.connectGoogleAccount(activity)
                                        }
                                    },
                                    enabled = !state.isBusy && activity != null,
                                    modifier = Modifier.testTag("sync_connect_google_button")
                                ) {
                                    Text(appString(R.string.p9_sync_connect_google))
                                }
                            }
                        }
                    }
                }

                // 2x2 Metrics Grid
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            SyncCountTile(
                                label = appString(R.string.p9_sync_pending),
                                count = summary.pendingCount,
                                containerColor = OmkarColors.MintSurface,
                                accentColor = OmkarColors.TealPrimary,
                                modifier = Modifier.weight(1f)
                            )
                            SyncCountTile(
                                label = appString(R.string.p9_sync_synced),
                                count = summary.syncedCount,
                                containerColor = OmkarColors.SuccessBg,
                                accentColor = OmkarColors.SuccessGreen,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            SyncCountTile(
                                label = appString(R.string.p9_sync_failed),
                                count = summary.failedCount,
                                containerColor = OmkarColors.ErrorBg,
                                accentColor = OmkarColors.ErrorRed,
                                modifier = Modifier.weight(1f)
                            )
                            SyncCountTile(
                                label = appString(R.string.p9_sync_conflicts),
                                count = summary.conflictCount,
                                containerColor = OmkarColors.WarningBg,
                                accentColor = OmkarColors.WarningAmber,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                // Controls & Network Card
                item {
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.75f)),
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
                                Surface(
                                    shape = RoundedCornerShape(20.dp),
                                    color = if (summary.isOnline) OmkarColors.SuccessBg else OmkarColors.WarningBg
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (summary.isOnline) Icons.Rounded.Wifi else Icons.Rounded.WifiOff,
                                            contentDescription = null,
                                            tint = if (summary.isOnline) OmkarColors.SuccessGreen else OmkarColors.WarningAmber,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(
                                            text = if (summary.isOnline) {
                                                appString(R.string.p9_sync_network_online)
                                            } else {
                                                appString(R.string.p9_sync_network_offline)
                                            },
                                            style = MaterialTheme.typography.labelMedium,
                                            color = if (summary.isOnline) OmkarColors.SuccessGreen else OmkarColors.WarningAmber
                                        )
                                    }
                                }

                                Icon(
                                    imageVector = if (summary.lastSuccessfulSyncAt != null) {
                                        Icons.Rounded.CloudDone
                                    } else {
                                        Icons.Rounded.CloudOff
                                    },
                                    contentDescription = null,
                                    tint = OmkarColors.TealPrimary
                                )
                            }

                            val lastSyncStr = summary.lastSuccessfulSyncAt?.let {
                                DateTimeFormatterUtil.formatTimestamp(it, languageCode)
                            } ?: appString(R.string.p9_sync_never)
                            Text(
                                text = appString(R.string.p9_sync_last_sync, lastSyncStr),
                                style = MaterialTheme.typography.bodyMedium,
                                color = OmkarColors.NavyInk
                            )

                            summary.lastSyncError?.takeIf { it.isNotBlank() }?.let { err ->
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = OmkarColors.ErrorBg
                                ) {
                                    Text(
                                        text = err,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = OmkarColors.ErrorRed,
                                        modifier = Modifier.padding(8.dp)
                                    )
                                }
                            }

                            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = appString(R.string.p9_sync_auto_toggle),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = OmkarColors.NavyInk
                                    )
                                    Text(
                                        text = appString(R.string.p9_sync_auto_desc),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = OmkarColors.NavyMuted
                                    )
                                }
                                Switch(
                                    checked = summary.autoSyncEnabled,
                                    onCheckedChange = viewModel::setAutoSync,
                                    modifier = Modifier.testTag("sync_auto_toggle")
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = viewModel::syncNow,
                                    enabled = !state.isBusy,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("sync_now_button")
                                ) {
                                    Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(appString(R.string.p9_sync_now_btn))
                                }
                                OutlinedButton(
                                    onClick = viewModel::retryFailed,
                                    enabled = !state.isBusy && (summary.failedCount > 0 || summary.pendingCount > 0),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("sync_retry_failed_button")
                                ) {
                                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = appString(R.string.p9_sync_retry_failed_btn),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }

                // Conflicts Section
                if (state.conflictItems.isNotEmpty()) {
                    item {
                        Text(
                            text = appString(R.string.p9_sync_conflicts_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = OmkarColors.WarningAmber
                        )
                    }
                    items(state.conflictItems, key = { "conflict_${it.queueId}" }) { conflict ->
                        ConflictQueueCard(
                            item = conflict,
                            onResolveClick = { conflictToResolve = conflict }
                        )
                    }
                }

                // Queue Items Header
                item {
                    Text(
                        text = "${appString(R.string.p9_sync_queue_title)} (${state.queueItems.size})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = OmkarColors.NavyInk
                    )
                }

                if (state.queueItems.isEmpty()) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("sync_empty_queue")
                        ) {
                            Text(
                                text = appString(R.string.p9_sync_empty_queue),
                                style = MaterialTheme.typography.bodyMedium,
                                color = OmkarColors.NavyMuted,
                                modifier = Modifier.padding(20.dp)
                            )
                        }
                    }
                } else {
                    items(state.queueItems, key = { it.queueId }) { item ->
                        SyncQueueRowCard(
                            item = item,
                            languageCode = languageCode,
                            onResolveClick = if (item.status.name == "CONFLICT") {
                                { conflictToResolve = item }
                            } else null
                        )
                    }
                }
            }
        }
    }

    conflictToResolve?.let { item ->
        ConflictResolutionDialog(
            item = item,
            onDismiss = { conflictToResolve = null },
            onConfirm = { choice, reason ->
                viewModel.resolveConflict(item.queueId, choice, reason)
                conflictToResolve = null
            }
        )
    }
}

@Composable
private fun SyncCountTile(
    label: String,
    count: Int,
    containerColor: Color,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = containerColor,
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.25f)),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.ExtraBold,
                color = accentColor
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = OmkarColors.NavyInk
            )
        }
    }
}

@Composable
private fun ConflictQueueCard(
    item: SyncQueueItem,
    onResolveClick: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = OmkarColors.WarningBg),
        border = BorderStroke(1.dp, OmkarColors.WarningAmber.copy(alpha = 0.5f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("sync_conflict_card_${item.queueId}")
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.WarningAmber,
                        contentDescription = null,
                        tint = OmkarColors.WarningAmber,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "${item.entityType.name} • #${item.localRecordId}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = OmkarColors.NavyInk
                    )
                }
                SyncMiniStatusBadge(syncStatus = item.status.name)
            }

            if (item.isFinancialProtected) {
                Text(
                    text = appString(R.string.p9_sync_financial_warning),
                    style = MaterialTheme.typography.labelSmall,
                    color = OmkarColors.ErrorRed
                )
            }

            Button(
                onClick = onResolveClick,
                colors = ButtonDefaults.buttonColors(containerColor = OmkarColors.WarningAmber),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("sync_resolve_conflict_${item.queueId}")
            ) {
                Text(appString(R.string.p9_sync_resolve_btn))
            }
        }
    }
}

@Composable
private fun SyncQueueRowCard(
    item: SyncQueueItem,
    languageCode: String,
    onResolveClick: (() -> Unit)?
) {
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("sync_queue_card_${item.queueId}")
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
                Text(
                    text = "${item.entityType.name} #${item.localRecordId} (v${item.recordVersion})",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = OmkarColors.NavyInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                SyncMiniStatusBadge(syncStatus = item.status.name)
            }

            Text(
                text = "${item.operationType} • ${DateTimeFormatterUtil.formatTimestamp(item.updatedAt, languageCode)}",
                style = MaterialTheme.typography.labelSmall,
                color = OmkarColors.NavyMuted
            )

            item.lastError?.takeIf { it.isNotBlank() }?.let { err ->
                Text(
                    text = err,
                    style = MaterialTheme.typography.labelSmall,
                    color = OmkarColors.ErrorRed,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (onResolveClick != null) {
                OutlinedButton(
                    onClick = onResolveClick,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(appString(R.string.p9_sync_resolve_btn))
                }
            }
        }
    }
}

@Composable
private fun ConflictResolutionDialog(
    item: SyncQueueItem,
    onDismiss: () -> Unit,
    onConfirm: (ConflictResolutionChoice, String) -> Unit
) {
    var selectedChoice by remember(item.queueId) { mutableStateOf(ConflictResolutionChoice.KEEP_LOCAL) }
    var reason by remember(item.queueId) { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(appString(R.string.p9_sync_conflict_dialog_title)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (item.isFinancialProtected) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = OmkarColors.ErrorBg
                    ) {
                        Text(
                            text = appString(R.string.p9_sync_financial_warning),
                            style = MaterialTheme.typography.labelSmall,
                            color = OmkarColors.ErrorRed,
                            modifier = Modifier.padding(8.dp)
                        )
                    }
                }

                Text(
                    text = appString(R.string.p9_sync_local_version, item.recordVersion),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = OmkarColors.TealPrimary
                )
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Text(
                        text = formatConflictSnapshotForDisplay(item.conflictLocalJson ?: item.payloadJson),
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        modifier = Modifier.padding(8.dp)
                    )
                }

                Text(
                    text = appString(
                        R.string.p9_sync_remote_version,
                        item.conflictRemoteVersion ?: item.recordVersion
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = OmkarColors.WarningAmber
                )
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Text(
                        text = formatConflictSnapshotForDisplay(item.conflictRemoteJson),
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        modifier = Modifier.padding(8.dp)
                    )
                }

                HorizontalDivider()

                ConflictResolutionChoice.entries.forEach { choice ->
                    val enabled = !(choice == ConflictResolutionChoice.USE_REMOTE && item.isFinancialProtected)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = enabled) { selectedChoice = choice }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = selectedChoice == choice,
                            enabled = enabled,
                            onClick = { if (enabled) selectedChoice = choice }
                        )
                        Text(
                            text = when (choice) {
                                ConflictResolutionChoice.KEEP_LOCAL -> appString(R.string.p9_sync_choice_keep_local)
                                ConflictResolutionChoice.USE_REMOTE -> appString(R.string.p9_sync_choice_use_remote)
                                ConflictResolutionChoice.CREATE_CORRECTION_OR_REVERSAL -> appString(R.string.p9_sync_choice_correction)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (enabled) OmkarColors.NavyInk else OmkarColors.NavyMuted
                        )
                    }
                }

                OutlinedTextField(
                    value = reason,
                    onValueChange = { reason = it },
                    label = { Text(appString(R.string.p9_dialog_reason_label)) },
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(selectedChoice, reason) },
                modifier = Modifier.testTag("sync_confirm_resolve_button")
            ) {
                Text(appString(R.string.p9_common_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(appString(R.string.p9_common_cancel))
            }
        }
    )
}

private val CONFLICT_HIDDEN_INTERNAL_KEYS = setOf(
    "syncUuid", "customerSyncUuid", "advanceSyncUuid", "sourceSyncUuid", "rateChartSyncUuid",
    "ownerId", "ownerUid", "dairyId", "normalizedMobileNumber", "authEmail", "salt",
    "password", "passwordHash", "passwordSalt", "pinHash", "recoveryKey", "recoveryKeyHash",
    "token", "secret", "secretKey", "credentialHash"
)

private fun formatConflictSnapshotForDisplay(rawJson: String?): String {
    if (rawJson.isNullOrBlank()) return "-"
    return runCatching {
        val sanitized = com.omkar.dairy.data.audit.AuditRecorder
            .sanitizeJsonObject(org.json.JSONObject(rawJson))
        val lines = mutableListOf<String>()
        val keys = sanitized.keys()
        while (keys.hasNext() && lines.size < 12) {
            val key = keys.next()
            if (key in CONFLICT_HIDDEN_INTERNAL_KEYS) continue
            if (com.omkar.dairy.data.audit.AuditRecorder.isSensitiveKey(key)) continue
            if (sanitized.isNull(key)) continue
            val rawValue = sanitized.opt(key)?.toString()?.trim().orEmpty()
            if (rawValue.isEmpty() || rawValue == "null" || rawValue == "[REDACTED]") continue
            val clippedValue = if (rawValue.length > 60) rawValue.take(57) + "..." else rawValue
            lines.add("$key: $clippedValue")
        }
        if (lines.isEmpty()) "-" else lines.joinToString("\n")
    }.getOrElse { "-" }
}

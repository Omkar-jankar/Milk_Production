package com.omkar.dairy.presentation.audit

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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.omkar.dairy.domain.model.AuditActionType
import com.omkar.dairy.domain.model.AuditDatePreset
import com.omkar.dairy.domain.model.AuditHistoryRecord
import com.omkar.dairy.domain.model.AuditModule
import com.omkar.dairy.presentation.components.appString
import com.omkar.dairy.presentation.theme.OmkarColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AuditHistoryScreen(
    viewModel: AuditViewModel,
    onBack: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var selectedRecord by remember { mutableStateOf<AuditHistoryRecord?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = appString(R.string.p9_audit_history_title),
                            style = MaterialTheme.typography.titleLarge,
                            color = OmkarColors.NavyInk
                        )
                        Text(
                            text = appString(R.string.p9_audit_history_subtitle),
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
                            .testTag("audit_history_back_button")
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
                        onClick = viewModel::resetFilters,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("audit_reset_filters_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.RestartAlt,
                            contentDescription = appString(R.string.action_reset_filters),
                            tint = OmkarColors.TealPrimary
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
            )
        },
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
                    .widthIn(max = 680.dp)
                    .testTag("audit_history_screen"),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = OmkarColors.MintSurface,
                        border = BorderStroke(1.dp, OmkarColors.TealPrimary.copy(alpha = 0.25f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.VerifiedUser,
                                    contentDescription = null,
                                    tint = OmkarColors.TealPrimary,
                                    modifier = Modifier.size(22.dp)
                                )
                                Column {
                                    Text(
                                        text = appString(R.string.p9_audit_total_count, state.totalCount),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = OmkarColors.NavyInk
                                    )
                                    Text(
                                        text = appString(R.string.p9_audit_immutable_note),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = OmkarColors.NavyMuted
                                    )
                                }
                            }
                        }
                    }
                }

                item {
                    OutlinedTextField(
                        value = state.query.searchQuery,
                        onValueChange = viewModel::setSearchQuery,
                        placeholder = { Text(appString(R.string.p9_audit_search_hint)) },
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                        trailingIcon = {
                            if (state.query.searchQuery.isNotEmpty()) {
                                IconButton(onClick = { viewModel.setSearchQuery("") }) {
                                    Icon(Icons.Rounded.Clear, contentDescription = appString(R.string.cd_clear_search))
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("audit_search_input")
                    )
                }

                item {
                    Text(
                        text = appString(R.string.p9_audit_filter_date),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = OmkarColors.NavyInk
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(AuditDatePreset.entries) { preset ->
                            val selected = state.query.datePreset == preset
                            FilterChip(
                                selected = selected,
                                onClick = { viewModel.setDatePreset(preset) },
                                label = { Text(auditDatePresetLabel(preset)) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = OmkarColors.TealPrimary,
                                    selectedLabelColor = Color.White
                                ),
                                modifier = Modifier.testTag("audit_date_chip_${preset.name}")
                            )
                        }
                    }
                    if (state.query.datePreset == AuditDatePreset.CUSTOM) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = state.query.startDate,
                                onValueChange = viewModel::setCustomStartDate,
                                label = { Text(appString(R.string.p9_audit_start_date)) },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = state.query.endDate,
                                onValueChange = viewModel::setCustomEndDate,
                                label = { Text(appString(R.string.p9_audit_end_date)) },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                item {
                    Text(
                        text = appString(R.string.p9_audit_filter_module),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = OmkarColors.NavyInk
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(AuditModule.entries) { module ->
                            val selected = state.query.moduleFilter == module
                            FilterChip(
                                selected = selected,
                                onClick = { viewModel.setModuleFilter(module) },
                                label = { Text(auditModuleLabel(module)) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = OmkarColors.TealPrimary,
                                    selectedLabelColor = Color.White
                                ),
                                modifier = Modifier.testTag("audit_module_chip_${module.name}")
                            )
                        }
                    }
                }

                item {
                    Text(
                        text = appString(R.string.p9_audit_filter_action),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = OmkarColors.NavyInk
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(AuditActionType.entries) { action ->
                            val selected = state.query.actionFilter == action
                            FilterChip(
                                selected = selected,
                                onClick = { viewModel.setActionFilter(action) },
                                label = { Text(auditActionLabel(action)) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = OmkarColors.TealPrimary,
                                    selectedLabelColor = Color.White
                                ),
                                modifier = Modifier.testTag("audit_action_chip_${action.name}")
                            )
                        }
                    }
                }

                if (state.isLoading) {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 40.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(color = OmkarColors.TealPrimary)
                        }
                    }
                } else if (state.records.isEmpty()) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("audit_empty_state")
                        ) {
                            Column(
                                modifier = Modifier.padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.History,
                                    contentDescription = null,
                                    tint = OmkarColors.TealPrimary,
                                    modifier = Modifier.size(40.dp)
                                )
                                Text(
                                    text = appString(R.string.p9_audit_empty),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = OmkarColors.NavyMuted
                                )
                            }
                        }
                    }
                } else {
                    items(state.records, key = { it.auditId }) { record ->
                        AuditRecordCard(
                            record = record,
                            onClick = { selectedRecord = record }
                        )
                    }
                }
            }
        }
    }

    selectedRecord?.let { rec ->
        AuditDetailDialog(
            record = rec,
            onDismiss = { selectedRecord = null }
        )
    }
}

@Composable
private fun AuditRecordCard(
    record: AuditHistoryRecord,
    onClick: () -> Unit
) {
    val moduleEnum = AuditModule.fromCode(record.moduleName)
    val actionEnum = AuditActionType.fromCode(record.actionType)

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.75f)),
        modifier = Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .testTag("audit_card_${record.auditId}")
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
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = OmkarColors.MintSurface
                    ) {
                        Text(
                            text = auditModuleLabel(moduleEnum),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = OmkarColors.TealPrimary,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                    Text(
                        text = "#${record.auditId}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = OmkarColors.NavyMuted
                    )
                }
                SyncMiniStatusBadge(syncStatus = record.syncStatus)
            }

            Text(
                text = auditActionLabel(actionEnum),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = OmkarColors.NavyInk
            )

            Text(
                text = record.recordTitle?.takeIf { it.isNotBlank() }
                    ?: "${record.moduleName} #${record.recordId}",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = OmkarColors.NavyInk,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            record.diffSummary?.takeIf { it.isNotBlank() }?.let { summary ->
                Text(
                    text = summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = OmkarColors.NavyMuted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${record.actionDate} • ${record.actionTime}",
                    style = MaterialTheme.typography.labelSmall,
                    color = OmkarColors.NavyMuted
                )
                Text(
                    text = record.performedBy,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = OmkarColors.TealDark,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun AuditDetailDialog(
    record: AuditHistoryRecord,
    onDismiss: () -> Unit
) {
    val moduleEnum = AuditModule.fromCode(record.moduleName)
    val actionEnum = AuditActionType.fromCode(record.actionType)

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Rounded.Lock,
                contentDescription = null,
                tint = OmkarColors.TealPrimary
            )
        },
        title = {
            Text(
                text = appString(R.string.p9_audit_detail_title),
                color = OmkarColors.NavyInk,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = OmkarColors.MintSurface
                ) {
                    Text(
                        text = appString(R.string.p9_audit_immutable_note),
                        style = MaterialTheme.typography.labelSmall,
                        color = OmkarColors.TealDark,
                        modifier = Modifier.padding(8.dp)
                    )
                }

                AuditDetailField(appString(R.string.p9_audit_id), "#${record.auditId} (${record.auditUuid})")
                AuditDetailField(appString(R.string.p9_audit_module), auditModuleLabel(moduleEnum))
                AuditDetailField(appString(R.string.p9_audit_action), auditActionLabel(actionEnum))
                AuditDetailField(
                    appString(R.string.p9_audit_record_id),
                    record.recordTitle?.let { "$it (${record.recordId})" } ?: record.recordId
                )
                AuditDetailField(appString(R.string.p9_audit_date_time), "${record.actionDate} ${record.actionTime}")
                AuditDetailField(appString(R.string.p9_audit_performed_by), record.performedBy)
                AuditDetailField(appString(R.string.p9_audit_sync_status), syncStatusLabel(record.syncStatus))

                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))

                record.diffSummary?.takeIf { it.isNotBlank() }?.let {
                    AuditDetailField(appString(R.string.p9_audit_diff_summary), it)
                }
                record.previousValue?.takeIf { it.isNotBlank() }?.let {
                    AuditDetailField(
                        label = appString(R.string.p9_audit_prev_value),
                        value = it,
                        valueColor = OmkarColors.ErrorRed
                    )
                }
                record.newValue?.takeIf { it.isNotBlank() }?.let {
                    AuditDetailField(
                        label = appString(R.string.p9_audit_new_value),
                        value = it,
                        valueColor = OmkarColors.SuccessGreen
                    )
                }
                record.reasonOrRemark?.takeIf { it.isNotBlank() }?.let {
                    AuditDetailField(appString(R.string.p9_audit_reason), it)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                modifier = Modifier.testTag("audit_detail_close_button")
            ) {
                Text(appString(R.string.p9_common_close))
            }
        }
    )
}

@Composable
private fun AuditDetailField(
    label: String,
    value: String,
    valueColor: Color = OmkarColors.NavyInk
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = OmkarColors.NavyMuted
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            color = valueColor
        )
    }
}

@Composable
fun SyncMiniStatusBadge(syncStatus: String) {
    val (bg, fg) = when (syncStatus) {
        "SYNCED" -> OmkarColors.SuccessBg to OmkarColors.SuccessGreen
        "FAILED" -> OmkarColors.ErrorBg to OmkarColors.ErrorRed
        "CONFLICT" -> OmkarColors.WarningBg to OmkarColors.WarningAmber
        else -> OmkarColors.MintSurface to OmkarColors.TealPrimary
    }
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = bg
    ) {
        Text(
            text = syncStatusLabel(syncStatus),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = fg,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
        )
    }
}

@Composable
fun syncStatusLabel(syncStatus: String): String = when (syncStatus) {
    "SYNCING" -> appString(R.string.p9_sync_status_syncing)
    "SYNCED" -> appString(R.string.p9_sync_status_synced)
    "FAILED" -> appString(R.string.p9_sync_status_failed)
    "CONFLICT" -> appString(R.string.p9_sync_status_conflict)
    else -> appString(R.string.p9_sync_status_pending)
}

@Composable
private fun auditDatePresetLabel(preset: AuditDatePreset): String = when (preset) {
    AuditDatePreset.ALL -> appString(R.string.p9_audit_date_all)
    AuditDatePreset.TODAY -> appString(R.string.p9_audit_date_today)
    AuditDatePreset.YESTERDAY -> appString(R.string.p9_audit_date_yesterday)
    AuditDatePreset.THIS_WEEK -> appString(R.string.p9_audit_date_week)
    AuditDatePreset.THIS_MONTH -> appString(R.string.p9_audit_date_month)
    AuditDatePreset.CUSTOM -> appString(R.string.p9_audit_date_custom)
}

@Composable
private fun auditModuleLabel(module: AuditModule): String = when (module) {
    AuditModule.ALL -> appString(R.string.p9_mod_all)
    AuditModule.CUSTOMER -> appString(R.string.p9_mod_customer)
    AuditModule.MILK_COLLECTION -> appString(R.string.p9_mod_milk_collection)
    AuditModule.RATE_CHART -> appString(R.string.p9_mod_rate_chart)
    AuditModule.LEDGER -> appString(R.string.p9_mod_ledger)
    AuditModule.PAYMENT -> appString(R.string.p9_mod_payment)
    AuditModule.ADVANCE -> appString(R.string.p9_mod_advance)
    AuditModule.RECEIPT -> appString(R.string.p9_mod_receipt)
    AuditModule.BACKUP -> appString(R.string.p9_mod_backup)
    AuditModule.RECYCLE_BIN -> appString(R.string.p9_mod_recycle_bin)
    AuditModule.SETTINGS -> appString(R.string.p9_mod_settings)
    AuditModule.SYNC -> appString(R.string.p9_mod_sync)
    AuditModule.ANIMAL_FEED -> appString(R.string.p13_audit_mod_animal_feed)
    AuditModule.EXPENSE -> appString(R.string.p14_audit_mod_expense)
    AuditModule.INCOME -> appString(R.string.p14_audit_mod_income)
    AuditModule.SECURITY -> appString(R.string.p15_security_tab_events)
    AuditModule.SESSION -> appString(R.string.p15_security_tab_sessions)
}

@Composable
private fun auditActionLabel(action: AuditActionType): String = when (action) {
    AuditActionType.ALL -> appString(R.string.p9_act_all)
    AuditActionType.CUSTOMER_CREATED -> appString(R.string.p9_act_customer_created)
    AuditActionType.CUSTOMER_UPDATED -> appString(R.string.p9_act_customer_updated)
    AuditActionType.CUSTOMER_DELETED -> appString(R.string.p9_act_customer_deleted)
    AuditActionType.MILK_COLLECTION_CREATED -> appString(R.string.p9_act_collection_created)
    AuditActionType.MILK_COLLECTION_UPDATED -> appString(R.string.p9_act_collection_updated)
    AuditActionType.MILK_COLLECTION_DELETED -> appString(R.string.p9_act_collection_deleted)
    AuditActionType.MILK_COLLECTION_CORRECTED_OR_REVERSED -> appString(R.string.p9_act_collection_reversed)
    AuditActionType.RATE_CHART_CREATED -> appString(R.string.p9_act_rate_created)
    AuditActionType.RATE_CHART_UPDATED -> appString(R.string.p9_act_rate_updated)
    AuditActionType.RATE_CHART_DELETED -> appString(R.string.p9_act_rate_deleted)
    AuditActionType.PAYMENT_CREATED -> appString(R.string.p9_act_payment_created)
    AuditActionType.PAYMENT_CORRECTED_OR_REVERSED -> appString(R.string.p9_act_payment_reversed)
    AuditActionType.ADVANCE_CREATED -> appString(R.string.p9_act_advance_created)
    AuditActionType.ADVANCE_ADJUSTED -> appString(R.string.p9_act_advance_adjusted)
    AuditActionType.LEDGER_ADJUSTMENT_CREATED -> appString(R.string.p9_act_ledger_adjustment)
    AuditActionType.RECEIPT_GENERATED -> appString(R.string.p9_act_receipt_generated)
    AuditActionType.BACKUP_CREATED -> appString(R.string.p9_act_backup_created)
    AuditActionType.BACKUP_RESTORED -> appString(R.string.p9_act_backup_restored)
    AuditActionType.RECORD_RESTORED_FROM_RECYCLE_BIN -> appString(R.string.p9_act_restored_from_bin)
    AuditActionType.RECORD_PERMANENTLY_DELETED -> appString(R.string.p9_act_permanently_deleted)
    AuditActionType.IMPORTANT_SETTINGS_UPDATED -> appString(R.string.p9_act_settings_updated)
    AuditActionType.CONFLICT_RESOLVED -> appString(R.string.p9_act_conflict_resolved)
    AuditActionType.ANIMAL_FEED_PRODUCT_SAVED -> appString(R.string.p13_audit_act_product_saved)
    AuditActionType.ANIMAL_FEED_STOCK_ADJUSTED -> appString(R.string.p13_audit_act_stock_adjusted)
    AuditActionType.ANIMAL_FEED_PURCHASE_CREATED -> appString(R.string.p13_audit_act_purchase_created)
    AuditActionType.ANIMAL_FEED_PURCHASE_CANCELLED -> appString(R.string.p13_audit_act_purchase_cancelled)
    AuditActionType.ANIMAL_FEED_SALE_CREATED -> appString(R.string.p13_audit_act_sale_created)
    AuditActionType.ANIMAL_FEED_PAYMENT_RECORDED -> appString(R.string.p13_audit_act_payment_recorded)
    AuditActionType.EXPENSE_CREATED -> appString(R.string.p14_audit_act_expense_created)
    AuditActionType.EXPENSE_UPDATED -> appString(R.string.p14_audit_act_expense_updated)
    AuditActionType.EXPENSE_DELETED -> appString(R.string.p14_audit_act_expense_deleted)
    AuditActionType.EXPENSE_RESTORED -> appString(R.string.p14_audit_act_expense_restored)
    AuditActionType.EXPENSE_CATEGORY_SAVED -> appString(R.string.p14_audit_act_expense_cat_saved)
    AuditActionType.INCOME_CREATED -> appString(R.string.p14_audit_act_income_created)
    AuditActionType.INCOME_UPDATED -> appString(R.string.p14_audit_act_income_updated)
    AuditActionType.INCOME_DELETED -> appString(R.string.p14_audit_act_income_deleted)
    AuditActionType.INCOME_RESTORED -> appString(R.string.p14_audit_act_income_restored)
    AuditActionType.INCOME_REVERSED -> appString(R.string.p14_audit_act_income_reversed)
    AuditActionType.LOGIN_SUCCESS -> appString(R.string.p15_security_tab_sessions)
    AuditActionType.LOGIN_FAILED -> appString(R.string.p15_stat_failed_logins_24h)
    AuditActionType.ACCOUNT_LOCKED -> appString(R.string.p15_stat_locked_accounts)
    AuditActionType.OTP_REQUESTED -> appString(R.string.p15_stat_otp_requests_24h)
    AuditActionType.OTP_VERIFIED -> "OTP Verified"
    AuditActionType.PASSWORD_CHANGED -> "Password Updated"
    AuditActionType.SESSION_CREATED -> appString(R.string.p15_security_tab_sessions)
    AuditActionType.SESSION_LOGOUT -> appString(R.string.settings_logout)
    AuditActionType.SESSION_REVOKED -> appString(R.string.p15_msg_session_revoked)
    AuditActionType.ALL_OTHER_SESSIONS_REVOKED -> appString(R.string.p15_btn_logout_other_devices)
    AuditActionType.SUSPICIOUS_LOGIN_DETECTED -> appString(R.string.p15_suspicious_login_badge)
    AuditActionType.UNAUTHORIZED_ACCESS_BLOCKED -> appString(R.string.p15_security_unauthorized_title)
    AuditActionType.AUTO_LOCK_TRIGGERED -> appString(R.string.p15_stat_locked_accounts)
    AuditActionType.SESSION_VALIDATION_FAILED -> "Session Validation Failed"
    AuditActionType.SESSION_REVOCATION_QUEUED -> "Session Revocation Queued"
    AuditActionType.SESSION_REVOCATION_RETRY_FAILED -> "Session Revocation Retry Failed"
    AuditActionType.STALE_SESSION_BLOCKED -> "Stale Session Blocked"
    AuditActionType.OWNER_SESSION_REAUTH_REQUIRED -> "Re-authentication Required"
    AuditActionType.MILK_COLLECTION_BULK_DELETED -> appString(R.string.r6_bulk_delete_action)
    AuditActionType.TEN_DAY_BILL_GENERATED -> appString(R.string.r6_generate_bill_title)
    AuditActionType.TEN_DAY_BILL_EDITED -> appString(R.string.r6_bill_finalized_title)
}

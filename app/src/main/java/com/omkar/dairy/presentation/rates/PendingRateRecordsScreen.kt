package com.omkar.dairy.presentation.rates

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Calculate
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.omkar.dairy.domain.model.PendingCollectionEvaluation
import com.omkar.dairy.domain.rate.CollectionMoneyCalculator
import com.omkar.dairy.domain.rate.RateLookupResult
import com.omkar.dairy.domain.rate.RatePendingReason
import com.omkar.dairy.presentation.collection.SessionBadge
import com.omkar.dairy.presentation.components.InfoBannerCard
import com.omkar.dairy.presentation.components.appString
import com.omkar.dairy.presentation.customers.MilkTypeBadge
import com.omkar.dairy.presentation.theme.OmkarColors
import com.omkar.dairy.utils.DateTimeFormatterUtil
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PendingRateRecordsScreen(
    viewModel: RateViewModel,
    onBack: () -> Unit
) {
    val state by viewModel.pendingRatesUiState.collectAsStateWithLifecycle()
    val actionState by viewModel.actionState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    val snackMsg = actionState.snackbarMessageRes?.let { resId ->
        val arg = actionState.snackbarFormatArg
        if (arg != null) appString(resId, arg) else appString(resId)
    }
    LaunchedEffect(snackMsg) {
        if (snackMsg != null) {
            snackbarHostState.showSnackbar(snackMsg)
            viewModel.consumeSnackbar()
        }
    }

    val eligibleIds = remember(state.items) {
        state.items.filter { it.isRecalculable }.map { it.collection.collectionId }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("${appString(R.string.pending_rates_title)} (${state.items.size})") },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("pending_rates_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = appString(R.string.action_back)
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White
                )
            )
        },
        bottomBar = {
            if (state.items.isNotEmpty()) {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 3.dp,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                    ) {
                        Button(
                            onClick = viewModel::requestRecalculationPreview,
                            enabled = state.selectedIds.isNotEmpty() && !state.isProcessing,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .testTag("pending_recalculate_button")
                        ) {
                            if (state.isProcessing) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                            } else {
                                Icon(Icons.Rounded.Calculate, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "${appString(R.string.action_preview_recalculate)} (${state.selectedIds.size})",
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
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
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 640.dp)
                    .testTag("pending_rate_records_screen")
            ) {
                state.errorMessageRes?.let { errId ->
                    InfoBannerCard(
                        text = appString(errId),
                        icon = Icons.Rounded.WarningAmber,
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                }

                if (state.items.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircleOutline,
                                contentDescription = null,
                                tint = OmkarColors.SuccessGreen,
                                modifier = Modifier.size(52.dp)
                            )
                            Text(
                                text = appString(R.string.pending_rates_empty_title),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = appString(R.string.pending_rates_empty_desc),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { viewModel.selectAllEligiblePending(eligibleIds) },
                            enabled = eligibleIds.isNotEmpty(),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("select_all_eligible_pending_button")
                        ) {
                            Text("${appString(R.string.action_select_all_eligible)} (${eligibleIds.size})")
                        }
                        OutlinedButton(
                            onClick = viewModel::clearPendingSelection,
                            enabled = state.selectedIds.isNotEmpty(),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("clear_pending_selection_button")
                        ) {
                            Text(appString(R.string.action_clear_selection))
                        }
                    }

                    LazyColumn(
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 88.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(state.items, key = { it.collection.collectionId }) { eval ->
                            PendingEvaluationCard(
                                item = eval,
                                selected = eval.collection.collectionId in state.selectedIds,
                                onToggle = { viewModel.togglePendingSelection(eval.collection.collectionId) }
                            )
                        }
                    }
                }
            }
        }
    }

    // Confirmation Dialog showing Old Status, New Rate, New Total Amount, and Rate Chart Version
    state.previewItems?.let { preview ->
        AlertDialog(
            onDismissRequest = viewModel::dismissRecalculationPreview,
            title = { Text(appString(R.string.pending_recalc_confirm_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = appString(R.string.pending_recalc_confirm_desc, preview.size),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 280.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(preview, key = { it.collection.collectionId }) { item ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Text(
                                        text = "${item.collection.customerNameSnapshot} • ${
                                            DateTimeFormatterUtil.formatIndianDate(item.collection.collectionDate)
                                        }",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = "${appString(R.string.label_old_status)}: ${appString(R.string.rate_status_pending)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = OmkarColors.WarningAmber
                                    )
                                    Text(
                                        text = "${appString(R.string.label_new_rate)}: ${
                                            CollectionMoneyCalculator.formatCurrency(item.calculatedRate.ratePerLiter)
                                        }/L",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = "${appString(R.string.label_new_total_amount)}: ${
                                            CollectionMoneyCalculator.formatCurrency(item.newTotalAmount)
                                        }",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = OmkarColors.SuccessGreen,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = "${appString(R.string.label_applicable_chart)}: ${item.calculatedRate.calculationVersion}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = viewModel::confirmRecalculateSelected,
                    enabled = !state.isProcessing,
                    modifier = Modifier.testTag("confirm_apply_recalculated_rates_button")
                ) {
                    Text(appString(R.string.action_confirm_apply_rates))
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissRecalculationPreview) {
                    Text(appString(R.string.action_cancel))
                }
            }
        )
    }
}

@Composable
private fun PendingEvaluationCard(
    item: PendingCollectionEvaluation,
    selected: Boolean,
    onToggle: () -> Unit
) {
    val rec = item.collection
    val canApply = item.isRecalculable

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            if (selected) 2.dp else 1.dp,
            if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = canApply, onClick = onToggle)
            .testTag("pending_collection_card_${rec.collectionId}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.Top
        ) {
            Checkbox(
                checked = selected,
                onCheckedChange = { if (canApply) onToggle() },
                enabled = canApply,
                modifier = Modifier.testTag("pending_checkbox_${rec.collectionId}")
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 4.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${rec.customerCodeSnapshot} • ${DateTimeFormatterUtil.formatIndianDate(rec.collectionDate)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        SessionBadge(session = rec.session)
                        MilkTypeBadge(milkType = rec.milkType)
                    }
                }

                Text(
                    text = rec.customerNameSnapshot,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )

                Text(
                    text = "${appString(R.string.unit_liters_format, rec.liters)}  •  Fat ${
                        String.format(Locale.US, "%.2f", rec.fat)
                    }  •  SNF ${String.format(Locale.US, "%.2f", rec.snf)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))

                when (val lookup = item.liveLookup) {
                    is RateLookupResult.Calculated -> {
                        Text(
                            text = appString(
                                R.string.rate_ready_to_apply_label,
                                CollectionMoneyCalculator.formatCurrency(lookup.ratePerLiter),
                                lookup.calculationVersion
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            color = OmkarColors.SuccessGreen,
                            fontWeight = FontWeight.Bold
                        )
                        item.previewTotalAmount?.let { total ->
                            Text(
                                text = "${appString(R.string.label_new_total_amount)}: ${
                                    CollectionMoneyCalculator.formatCurrency(total)
                                }",
                                style = MaterialTheme.typography.labelMedium,
                                color = OmkarColors.SuccessGreen,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    is RateLookupResult.Pending -> {
                        val isAmbiguous = lookup.reason == RatePendingReason.AMBIGUOUS_CONFIGURATION
                        Text(
                            text = pendingReasonLabel(lookup.reason),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isAmbiguous) MaterialTheme.colorScheme.error else OmkarColors.WarningAmber,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }
}

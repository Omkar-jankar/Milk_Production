package com.omkar.dairy.presentation.collection

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.omkar.dairy.domain.model.CollectionMilkTypeFilter
import com.omkar.dairy.domain.model.CollectionRateStatusFilter
import com.omkar.dairy.domain.model.CollectionSessionFilter
import com.omkar.dairy.domain.rate.CollectionMoneyCalculator
import com.omkar.dairy.presentation.components.appString
import com.omkar.dairy.presentation.theme.OmkarColors
import com.omkar.dairy.utils.DateTimeFormatterUtil

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CollectionHistoryScreen(
    viewModel: MilkCollectionViewModel,
    onBack: () -> Unit,
    onOpenFilters: () -> Unit,
    onOpenDetails: (Long) -> Unit
) {
    val state by viewModel.historyUiState.collectAsStateWithLifecycle()
    val selectedIds by viewModel.selectedCollectionIds.collectAsStateWithLifecycle()
    val bulkBusy by viewModel.bulkDeleteBusy.collectAsStateWithLifecycle()
    val bulkFeedback by viewModel.bulkDeleteFeedback.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var selectionMode by remember { mutableStateOf(false) }
    var showBulkDeleteDialog by remember { mutableStateOf(false) }

    val selectableIds = remember(state.items) {
        state.items.filter { !it.isDeleted && !it.isReversed }.map { it.collectionId }
    }

    val feedbackText = bulkFeedback?.let { (resId, arg) ->
        if (arg != null) appString(resId, arg) else appString(resId)
    }
    LaunchedEffect(feedbackText) {
        if (feedbackText != null) {
            snackbarHostState.showSnackbar(feedbackText)
            viewModel.consumeBulkDeleteFeedback()
        }
    }

    val hasActiveExtraFilters = state.query.startDate.isNotBlank() ||
        state.query.endDate.isNotBlank() ||
        state.query.rateStatusFilter != CollectionRateStatusFilter.ALL ||
        state.query.customerIdFilter != 0L

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(appString(R.string.collection_history_title))
                        Text(
                            text = appString(R.string.customers_count_badge, state.totalMatchingCount),
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White.copy(alpha = 0.85f)
                        )
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("collection_history_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = appString(R.string.action_back)
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = {
                            if (selectionMode) {
                                viewModel.clearCollectionSelection()
                                selectionMode = false
                            } else {
                                selectionMode = true
                            }
                        },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("history_toggle_select_mode_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Checklist,
                            contentDescription = appString(R.string.r6_select_multiple)
                        )
                    }
                    IconButton(
                        onClick = {
                            viewModel.syncDraftFilterFromHistory()
                            onOpenFilters()
                        },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("collection_history_filter_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FilterList,
                            contentDescription = appString(R.string.collection_filter_title)
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White,
                    actionIconContentColor = Color.White
                )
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
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 640.dp)
                    .testTag("collection_history_screen")
            ) {
                Spacer(modifier = Modifier.height(10.dp))

                // Search Bar
                OutlinedTextField(
                    value = state.query.searchQuery,
                    onValueChange = viewModel::onHistorySearchChange,
                    placeholder = { Text(appString(R.string.collection_customer_search_hint)) },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    trailingIcon = {
                        if (state.query.searchQuery.isNotEmpty()) {
                            IconButton(onClick = { viewModel.onHistorySearchChange("") }) {
                                Icon(Icons.Rounded.Clear, contentDescription = appString(R.string.cd_clear_search))
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .testTag("history_search_input")
                )

                // Quick Session & Milk Type Chips
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = state.query.sessionFilter == CollectionSessionFilter.ALL,
                        onClick = { viewModel.onHistorySessionQuickFilter(CollectionSessionFilter.ALL) },
                        label = { Text(appString(R.string.session_all)) }
                    )
                    FilterChip(
                        selected = state.query.sessionFilter == CollectionSessionFilter.MORNING,
                        onClick = { viewModel.onHistorySessionQuickFilter(CollectionSessionFilter.MORNING) },
                        label = { Text(appString(R.string.session_morning)) }
                    )
                    FilterChip(
                        selected = state.query.sessionFilter == CollectionSessionFilter.EVENING,
                        onClick = { viewModel.onHistorySessionQuickFilter(CollectionSessionFilter.EVENING) },
                        label = { Text(appString(R.string.session_evening)) }
                    )
                    FilterChip(
                        selected = state.query.milkTypeFilter == CollectionMilkTypeFilter.COW,
                        onClick = {
                            val next = if (state.query.milkTypeFilter == CollectionMilkTypeFilter.COW) {
                                CollectionMilkTypeFilter.ALL
                            } else {
                                CollectionMilkTypeFilter.COW
                            }
                            viewModel.onHistoryMilkTypeQuickFilter(next)
                        },
                        label = { Text(appString(R.string.milk_type_cow)) }
                    )
                    FilterChip(
                        selected = state.query.milkTypeFilter == CollectionMilkTypeFilter.BUFFALO,
                        onClick = {
                            val next = if (state.query.milkTypeFilter == CollectionMilkTypeFilter.BUFFALO) {
                                CollectionMilkTypeFilter.ALL
                            } else {
                                CollectionMilkTypeFilter.BUFFALO
                            }
                            viewModel.onHistoryMilkTypeQuickFilter(next)
                        },
                        label = { Text(appString(R.string.milk_type_buffalo)) }
                    )
                }

                // Active Advanced Filter Summary Strip
                if (hasActiveExtraFilters) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val rangeLabel = buildString {
                            if (state.query.startDate.isNotBlank()) {
                                append(DateTimeFormatterUtil.formatIndianDate(state.query.startDate))
                            }
                            if (state.query.startDate.isNotBlank() || state.query.endDate.isNotBlank()) {
                                append(" → ")
                            }
                            if (state.query.endDate.isNotBlank()) {
                                append(DateTimeFormatterUtil.formatIndianDate(state.query.endDate))
                            }
                            state.selectedCustomerFilterLabel?.let {
                                if (isNotEmpty()) append(" • ")
                                append(it)
                            }
                        }
                        Text(
                            text = rangeLabel.ifBlank { appString(R.string.collection_filter_title) },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = viewModel::resetHistoryFilters) {
                            Text(appString(R.string.action_reset_filters))
                        }
                    }
                }

                // Matching Totals Strip
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = appString(R.string.label_total_liters),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = appString(R.string.unit_liters_format, state.summary.totalLiters),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = appString(R.string.label_confirmed_amount_total),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = CollectionMoneyCalculator.formatCurrency(state.summary.confirmedTotalAmount),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = OmkarColors.SuccessGreen
                            )
                        }
                    }
                }

                when {
                    state.isLoading -> {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                        }
                    }

                    state.items.isEmpty() -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(24.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.History,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.6f),
                                    modifier = Modifier.size(48.dp)
                                )
                                Text(
                                    text = appString(R.string.history_collections_empty_title),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    textAlign = TextAlign.Center
                                )
                                Text(
                                    text = appString(R.string.history_collections_empty_desc),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                                if (hasActiveExtraFilters || state.query.searchQuery.isNotBlank()) {
                                    OutlinedButton(onClick = viewModel::resetHistoryFilters) {
                                        Text(appString(R.string.action_reset_filters))
                                    }
                                }
                            }
                        }
                    }

                    else -> {
                        if (selectionMode || selectedIds.isNotEmpty()) {
                            BulkCollectionSelectionBar(
                                selectedCount = selectedIds.size,
                                totalSelectableCount = selectableIds.size,
                                isBusy = bulkBusy,
                                onSelectAll = { viewModel.selectAllCollections(selectableIds) },
                                onClearSelection = {
                                    viewModel.clearCollectionSelection()
                                    selectionMode = false
                                },
                                onRequestBulkDelete = { showBulkDeleteDialog = true }
                            )
                        }
                        LazyColumn(
                            contentPadding = PaddingValues(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(state.items, key = { it.collectionId }) { item ->
                                val canSelect = !item.isDeleted && !item.isReversed
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (selectionMode || selectedIds.isNotEmpty()) {
                                        Checkbox(
                                            checked = item.collectionId in selectedIds,
                                            enabled = canSelect,
                                            onCheckedChange = {
                                                viewModel.toggleCollectionSelection(item.collectionId)
                                            },
                                            modifier = Modifier.testTag("history_select_${item.collectionId}")
                                        )
                                    }
                                    Box(modifier = Modifier.weight(1f)) {
                                        CollectionEntryCard(
                                            item = item,
                                            onClick = {
                                                if (selectionMode && canSelect) {
                                                    viewModel.toggleCollectionSelection(item.collectionId)
                                                } else {
                                                    onOpenDetails(item.collectionId)
                                                }
                                            }
                                        )
                                    }
                                }
                            }
                            if (state.canLoadMore) {
                                item {
                                    OutlinedButton(
                                        onClick = viewModel::loadMoreHistory,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("history_load_more_button")
                                    ) {
                                        Text(appString(R.string.action_load_more_collections))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showBulkDeleteDialog) {
        BulkCollectionDeleteDialog(
            selectedCount = selectedIds.size,
            isBusy = bulkBusy,
            onDismiss = { showBulkDeleteDialog = false },
            onConfirm = { reason ->
                showBulkDeleteDialog = false
                viewModel.bulkDeleteSelectedCollections(reason) {
                    selectionMode = false
                }
            }
        )
    }
}

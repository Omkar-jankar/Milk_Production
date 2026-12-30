package com.omkar.dairy.presentation.collection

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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Assessment
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberDatePickerState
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
import com.omkar.dairy.domain.model.CollectionSession
import com.omkar.dairy.domain.model.CollectionSessionFilter
import com.omkar.dairy.domain.rate.CollectionMoneyCalculator
import com.omkar.dairy.presentation.components.appString
import com.omkar.dairy.presentation.theme.OmkarColors
import com.omkar.dairy.utils.DateTimeFormatterUtil

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TodayCollectionScreen(
    viewModel: MilkCollectionViewModel,
    onBack: () -> Unit,
    onAddCollection: (String, CollectionSession) -> Unit,
    onOpenDetails: (Long) -> Unit,
    onOpenHistory: () -> Unit,
    onOpenSummary: (String) -> Unit,
    onOpenPendingRates: () -> Unit = {},
    onOpenAttendance: () -> Unit = {}
) {
    val state by viewModel.todayUiState.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val selectedIds by viewModel.selectedCollectionIds.collectAsStateWithLifecycle()
    val bulkBusy by viewModel.bulkDeleteBusy.collectAsStateWithLifecycle()
    val bulkFeedback by viewModel.bulkDeleteFeedback.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var showDatePicker by remember { mutableStateOf(false) }
    var selectionMode by remember { mutableStateOf(false) }
    var showBulkDeleteDialog by remember { mutableStateOf(false) }

    val selectableIds = remember(state.filteredCollections) {
        state.filteredCollections.filter { !it.isDeleted && !it.isReversed }.map { it.collectionId }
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

    val selectedTabIndex = when (state.sessionFilter) {
        CollectionSessionFilter.ALL -> 0
        CollectionSessionFilter.MORNING -> 1
        CollectionSessionFilter.EVENING -> 2
    }

    val defaultSessionForAdd = when (state.sessionFilter) {
        CollectionSessionFilter.EVENING -> CollectionSession.EVENING
        else -> CollectionSession.MORNING
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(appString(R.string.collection_hub_title))
                        Text(
                            text = DateTimeFormatterUtil.formatIndianDate(state.dateIso),
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White.copy(alpha = 0.85f)
                        )
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("today_collection_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = appString(R.string.action_back)
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = onOpenAttendance,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("today_open_attendance_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Groups,
                            contentDescription = appString(R.string.r6_attendance_title)
                        )
                    }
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
                            .testTag("today_toggle_select_mode_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Checklist,
                            contentDescription = appString(R.string.r6_select_multiple)
                        )
                    }
                    IconButton(
                        onClick = { onOpenSummary(state.dateIso) },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("today_open_summary_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Assessment,
                            contentDescription = appString(R.string.action_view_summary)
                        )
                    }
                    IconButton(
                        onClick = onOpenHistory,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("today_open_history_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.History,
                            contentDescription = appString(R.string.action_view_history)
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
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        floatingActionButton = {
            if (!selectionMode) {
                FloatingActionButton(
                    onClick = { onAddCollection(state.dateIso, defaultSessionForAdd) },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.testTag("today_add_collection_fab")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = appString(R.string.action_add_collection)
                    )
                }
            }
        }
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
                    .testTag("today_collection_screen")
            ) {
                // Date Navigation Strip & Offline Ready Badge
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = { viewModel.shiftTodayDate(-1) },
                                modifier = Modifier.testTag("today_prev_day_button")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                                    contentDescription = appString(R.string.action_prev_day)
                                )
                            }

                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                modifier = Modifier
                                    .clickable { showDatePicker = true }
                                    .testTag("today_date_picker_button")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.CalendarMonth,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = DateTimeFormatterUtil.formatIndianDate(state.dateIso),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }

                            val todayIso = DateTimeFormatterUtil.todayIsoDate()
                            val canMoveForward = settings.allowFutureCollectionDate || state.dateIso < todayIso
                            IconButton(
                                onClick = { viewModel.shiftTodayDate(1) },
                                enabled = canMoveForward,
                                modifier = Modifier.testTag("today_next_day_button")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                    contentDescription = appString(R.string.action_next_day)
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OfflineReadyChip()
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = { onOpenSummary(state.dateIso) },
                                    shape = RoundedCornerShape(10.dp),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    modifier = Modifier.testTag("today_summary_chip_btn")
                                ) {
                                    Text(
                                        text = appString(R.string.action_view_summary),
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                }
                                OutlinedButton(
                                    onClick = onOpenHistory,
                                    shape = RoundedCornerShape(10.dp),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    modifier = Modifier.testTag("today_history_chip_btn")
                                ) {
                                    Text(
                                        text = appString(R.string.action_view_history),
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                }
                            }
                        }
                    }
                }

                // Morning / Evening Tabs
                TabRow(
                    selectedTabIndex = selectedTabIndex,
                    containerColor = MaterialTheme.colorScheme.surface
                ) {
                    Tab(
                        selected = selectedTabIndex == 0,
                        onClick = { viewModel.setTodaySessionFilter(CollectionSessionFilter.ALL) },
                        text = { Text(appString(R.string.session_all)) },
                        modifier = Modifier.testTag("tab_session_all")
                    )
                    Tab(
                        selected = selectedTabIndex == 1,
                        onClick = { viewModel.setTodaySessionFilter(CollectionSessionFilter.MORNING) },
                        text = {
                            Text(
                                "${appString(R.string.session_morning)} (${state.summary.morningEntries})"
                            )
                        },
                        modifier = Modifier.testTag("tab_session_morning")
                    )
                    Tab(
                        selected = selectedTabIndex == 2,
                        onClick = { viewModel.setTodaySessionFilter(CollectionSessionFilter.EVENING) },
                        text = {
                            Text(
                                "${appString(R.string.session_evening)} (${state.summary.eveningEntries})"
                            )
                        },
                        modifier = Modifier.testTag("tab_session_evening")
                    )
                }

                // Daily Summary Strip
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                        .testTag("today_summary_strip")
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            SummaryStatItem(
                                label = appString(R.string.milk_type_cow),
                                value = appString(R.string.unit_liters_format, state.summary.cowLiters),
                                modifier = Modifier.weight(1f)
                            )
                            SummaryStatItem(
                                label = appString(R.string.milk_type_buffalo),
                                value = appString(R.string.unit_liters_format, state.summary.buffaloLiters),
                                modifier = Modifier.weight(1f)
                            )
                            SummaryStatItem(
                                label = appString(R.string.label_total_liters),
                                value = appString(R.string.unit_liters_format, state.summary.totalLiters),
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${appString(R.string.label_confirmed_amount_total)}: ${
                                    CollectionMoneyCalculator.formatCurrency(state.summary.confirmedTotalAmount)
                                }",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            if (state.summary.pendingRateCount > 0) {
                                TextButton(
                                    onClick = onOpenPendingRates,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                    modifier = Modifier.testTag("today_open_pending_rates_button")
                                ) {
                                    Text(
                                        text = "${appString(R.string.rate_status_pending)}: ${state.summary.pendingRateCount}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = OmkarColors.WarningAmber,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }

                // Quick Search & Cow/Buffalo Filter Chips
                OutlinedTextField(
                    value = state.searchQuery,
                    onValueChange = viewModel::setTodaySearchQuery,
                    placeholder = { Text(appString(R.string.collection_customer_search_hint)) },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    trailingIcon = {
                        if (state.searchQuery.isNotEmpty()) {
                            IconButton(onClick = { viewModel.setTodaySearchQuery("") }) {
                                Icon(Icons.Rounded.Clear, contentDescription = appString(R.string.cd_clear_search))
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .testTag("today_collection_search_input")
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = state.milkTypeFilter == CollectionMilkTypeFilter.ALL,
                        onClick = { viewModel.setTodayMilkTypeFilter(CollectionMilkTypeFilter.ALL) },
                        label = { Text(appString(R.string.filter_all)) },
                        modifier = Modifier.testTag("today_filter_milk_all")
                    )
                    FilterChip(
                        selected = state.milkTypeFilter == CollectionMilkTypeFilter.COW,
                        onClick = { viewModel.setTodayMilkTypeFilter(CollectionMilkTypeFilter.COW) },
                        label = { Text(appString(R.string.milk_type_cow)) },
                        modifier = Modifier.testTag("today_filter_milk_cow")
                    )
                    FilterChip(
                        selected = state.milkTypeFilter == CollectionMilkTypeFilter.BUFFALO,
                        onClick = { viewModel.setTodayMilkTypeFilter(CollectionMilkTypeFilter.BUFFALO) },
                        label = { Text(appString(R.string.milk_type_buffalo)) },
                        modifier = Modifier.testTag("today_filter_milk_buffalo")
                    )
                }

                when {
                    state.isLoading -> {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                        }
                    }

                    state.filteredCollections.isEmpty() -> {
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
                                    imageVector = Icons.Rounded.WaterDrop,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.6f),
                                    modifier = Modifier.size(52.dp)
                                )
                                Text(
                                    text = appString(R.string.today_collections_empty_title),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    textAlign = TextAlign.Center
                                )
                                Text(
                                    text = appString(R.string.today_collections_empty_desc),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                                Button(
                                    onClick = { onAddCollection(state.dateIso, defaultSessionForAdd) },
                                    modifier = Modifier.testTag("today_empty_add_button")
                                ) {
                                    Icon(Icons.Rounded.Add, contentDescription = null)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(appString(R.string.action_add_collection))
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
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 88.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(state.filteredCollections, key = { it.collectionId }) { item ->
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
                                            modifier = Modifier.testTag("today_select_${item.collectionId}")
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
                        }
                    }
                }
            }
        }
    }

    if (showDatePicker) {
        val todayMillis = System.currentTimeMillis()
        val initialMillis = DateTimeFormatterUtil.isoDateToEpochMillis(state.dateIso) ?: todayMillis
        val datePickerState = rememberDatePickerState(
            initialSelectedDateMillis = initialMillis,
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long): Boolean {
                    if (settings.allowFutureCollectionDate) return true
                    val pickedIso = DateTimeFormatterUtil.todayIsoDate(utcTimeMillis)
                    return !DateTimeFormatterUtil.isFutureIsoDate(pickedIso)
                }
            }
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        datePickerState.selectedDateMillis?.let { millis ->
                            viewModel.setTodayDate(DateTimeFormatterUtil.todayIsoDate(millis))
                        }
                        showDatePicker = false
                    }
                ) { Text(appString(R.string.action_ok)) }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) {
                    Text(appString(R.string.action_cancel))
                }
            }
        ) {
            DatePicker(state = datePickerState)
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

@Composable
private fun SummaryStatItem(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onPrimaryContainer
        )
    }
}

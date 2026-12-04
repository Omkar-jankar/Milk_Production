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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material.icons.rounded.ViewList
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.omkar.dairy.domain.model.MilkType
import com.omkar.dairy.domain.model.RateChart
import com.omkar.dairy.domain.model.RateChartStatus
import com.omkar.dairy.domain.model.RateEntry
import com.omkar.dairy.presentation.components.InfoBannerCard
import com.omkar.dairy.presentation.components.appString
import com.omkar.dairy.presentation.theme.OmkarColors
import com.omkar.dairy.utils.DateTimeFormatterUtil
import java.math.BigDecimal
import java.math.RoundingMode

private enum class RateChartDisplayMode {
    MATRIX,
    LIST
}

private data class SelectedMatrixCellTarget(
    val rateChartId: Long,
    val fat: BigDecimal,
    val snf: BigDecimal,
    val existing: RateEntry?
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RateChartByTypeScreen(
    viewModel: RateViewModel,
    milkType: MilkType,
    onBack: () -> Unit,
    onAddEntry: (Long) -> Unit,
    onEditEntry: (Long) -> Unit,
    onOpenHistory: () -> Unit,
    dairyName: String? = null
) {
    LaunchedEffect(milkType) {
        viewModel.setBrowserMilkType(milkType)
    }

    val state by viewModel.chartTypeUiState.collectAsStateWithLifecycle()
    val actionState by viewModel.actionState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    var showCreateChartDialog by remember { mutableStateOf(false) }
    var showEditDraftDialog by remember { mutableStateOf<RateChart?>(null) }
    var showNewVersionDialog by remember { mutableStateOf<RateChart?>(null) }
    var chartToActivate by remember { mutableStateOf<RateChart?>(null) }
    var chartToDeactivate by remember { mutableStateOf<RateChart?>(null) }
    var chartToSoftDelete by remember { mutableStateOf<RateChart?>(null) }
    var softDeleteReason by remember { mutableStateOf("") }
    var softDeleteReasonError by remember { mutableStateOf(false) }

    var displayMode by remember { mutableStateOf(RateChartDisplayMode.MATRIX) }
    var showMatrixGeneratorForChartId by remember { mutableStateOf<Long?>(null) }
    var cellEditTarget by remember { mutableStateOf<SelectedMatrixCellTarget?>(null) }
    var lockedPromptChart by remember { mutableStateOf<RateChart?>(null) }
    val matrixHScroll = rememberScrollState()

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

    val activeMilkType = state.milkType
    val titleRes = if (activeMilkType == MilkType.COW) {
        R.string.rate_cow_chart_title
    } else {
        R.string.rate_buffalo_chart_title
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = appString(titleRes),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        dairyName?.takeIf { it.isNotBlank() }?.let { dName ->
                            Text(
                                text = dName,
                                style = MaterialTheme.typography.labelMedium,
                                color = Color.White.copy(alpha = 0.85f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("rate_type_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = appString(R.string.action_back)
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = onOpenHistory,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("rate_type_history_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.History,
                            contentDescription = appString(R.string.action_view_rate_history)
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
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showCreateChartDialog = true },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.testTag("create_rate_chart_by_type_fab")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = appString(R.string.action_create_rate_chart)
                )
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
            val matrixData = remember(state.selectedEntries) {
                buildRateMatrixData(state.selectedEntries)
            }
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 720.dp)
                    .testTag("rate_chart_type_screen_${activeMilkType.name}"),
                contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 92.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Cow / Buffalo pill switcher matching screenshot
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val isCow = activeMilkType == MilkType.COW
                        FilterChip(
                            selected = isCow,
                            onClick = { viewModel.setBrowserMilkType(MilkType.COW) },
                            label = {
                                Text(
                                    text = appString(R.string.milk_type_cow),
                                    fontWeight = if (isCow) FontWeight.Bold else FontWeight.Medium
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.WaterDrop,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = OmkarColors.CowCardBg,
                                selectedLabelColor = OmkarColors.CowAccent,
                                selectedLeadingIconColor = OmkarColors.CowAccent
                            ),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("rate_toggle_cow")
                        )
                        FilterChip(
                            selected = !isCow,
                            onClick = { viewModel.setBrowserMilkType(MilkType.BUFFALO) },
                            label = {
                                Text(
                                    text = appString(R.string.milk_type_buffalo),
                                    fontWeight = if (!isCow) FontWeight.Bold else FontWeight.Medium
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.WaterDrop,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = OmkarColors.BuffaloCardBg,
                                selectedLabelColor = OmkarColors.BuffaloAccent,
                                selectedLeadingIconColor = OmkarColors.BuffaloAccent
                            ),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("rate_toggle_buffalo")
                        )
                    }
                }

                if (actionState.errorMessageRes != null &&
                    !showCreateChartDialog &&
                    showEditDraftDialog == null &&
                    showNewVersionDialog == null &&
                    showMatrixGeneratorForChartId == null &&
                    cellEditTarget == null
                ) {
                    item {
                        InfoBannerCard(
                            text = appString(actionState.errorMessageRes!!),
                            icon = Icons.Rounded.WarningAmber,
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier
                                .clickable { viewModel.consumeActionError() }
                                .testTag("rate_type_action_error_banner")
                        )
                    }
                }

                if (state.charts.isEmpty()) {
                    item {
                        Card(
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(22.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.TableChart,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(44.dp)
                                )
                                Text(
                                    text = appString(R.string.rate_chart_empty_title),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = appString(R.string.rate_chart_empty_desc),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Button(
                                    onClick = { showCreateChartDialog = true },
                                    modifier = Modifier.testTag("empty_create_type_chart_button")
                                ) {
                                    Icon(Icons.Rounded.Add, contentDescription = null)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(appString(R.string.action_create_rate_chart))
                                }
                            }
                        }
                    }
                } else {
                    val selectedSummary = state.charts.firstOrNull { it.chart.rateChartId == state.selectedChartId }
                    val selectedChart = state.selectedChart

                    // Horizontal switcher of chart versions for active MilkType
                    item {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            items(state.charts, key = { it.chart.rateChartId }) { summary ->
                                val chart = summary.chart
                                val selected = chart.rateChartId == state.selectedChartId
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                                    border = BorderStroke(
                                        if (selected) 2.dp else 1.dp,
                                        if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                                    ),
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .clip(RoundedCornerShape(14.dp))
                                        .clickable { viewModel.selectChart(activeMilkType, chart.rateChartId) }
                                        .testTag("select_chart_chip_${chart.rateChartId}")
                                ) {
                                    Column(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(
                                                text = "${chart.chartName} (v${chart.chartVersion})",
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            RateChartStatusBadge(status = chart.status)
                                        }
                                        Text(
                                            text = "${DateTimeFormatterUtil.formatIndianDate(chart.effectiveFrom)} • " +
                                                appString(R.string.label_active_entries_count, summary.activeEntries),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (selectedChart != null && selectedSummary != null) {
                        // Header strip matching "Cow rate chart RS 26.30" + [Edit]
                        item {
                            val baseRateLabel = (matrixData.minBaseRate ?: BigDecimal.ZERO)
                                .setScale(2, RoundingMode.HALF_UP)
                                .toPlainString()
                            val headerLabel = if (activeMilkType == MilkType.COW) {
                                appString(R.string.rate_matrix_base_label_cow, baseRateLabel)
                            } else {
                                appString(R.string.rate_matrix_base_label_buffalo, baseRateLabel)
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 2.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = headerLabel,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onBackground,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedButton(
                                    onClick = {
                                        if (selectedChart.canEditEntriesInPlace) {
                                            viewModel.consumeActionError()
                                            showMatrixGeneratorForChartId = selectedChart.rateChartId
                                        } else {
                                            lockedPromptChart = selectedChart
                                        }
                                    },
                                    shape = RoundedCornerShape(8.dp),
                                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("rate_matrix_edit_button")
                                ) {
                                    Text(
                                        text = appString(R.string.rate_matrix_edit_btn),
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }

                        // Matrix Table / List View toggle
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                FilterChip(
                                    selected = displayMode == RateChartDisplayMode.MATRIX,
                                    onClick = { displayMode = RateChartDisplayMode.MATRIX },
                                    label = { Text(appString(R.string.rate_matrix_view_tab)) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Rounded.GridOn,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("rate_view_mode_matrix")
                                )
                                FilterChip(
                                    selected = displayMode == RateChartDisplayMode.LIST,
                                    onClick = { displayMode = RateChartDisplayMode.LIST },
                                    label = { Text(appString(R.string.rate_list_view_tab)) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Rounded.ViewList,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("rate_view_mode_list")
                                )
                            }
                        }

                        if (displayMode == RateChartDisplayMode.MATRIX) {
                            if (matrixData.fatValues.isNotEmpty() && matrixData.snfValues.isNotEmpty()) {
                                item {
                                    Text(
                                        text = appString(R.string.rate_matrix_edit_cell_hint),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                item {
                                    FatSnfMatrixHeaderRow(
                                        snfValues = matrixData.snfValues,
                                        horizontalScrollState = matrixHScroll
                                    )
                                }
                                itemsIndexed(
                                    items = matrixData.fatValues,
                                    key = { _, fat -> "fat_${fat.toPlainString()}" }
                                ) { rowIdx, fat ->
                                    FatSnfMatrixDataRow(
                                        fat = fat,
                                        rowIndex = rowIdx,
                                        snfValues = matrixData.snfValues,
                                        cellMap = matrixData.cellMap,
                                        horizontalScrollState = matrixHScroll,
                                        onCellClick = { cellFat, cellSnf, existing ->
                                            if (selectedChart.canEditEntriesInPlace) {
                                                viewModel.consumeActionError()
                                                cellEditTarget = SelectedMatrixCellTarget(
                                                    rateChartId = selectedChart.rateChartId,
                                                    fat = cellFat,
                                                    snf = cellSnf,
                                                    existing = existing
                                                )
                                            } else {
                                                lockedPromptChart = selectedChart
                                            }
                                        }
                                    )
                                }
                            } else {
                                item {
                                    Surface(
                                        shape = RoundedCornerShape(16.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(20.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.GridOn,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary
                                            )
                                            Text(
                                                text = appString(R.string.rate_entries_empty_title),
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold
                                            )
                                            Text(
                                                text = appString(R.string.rate_entries_empty_desc),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            Button(
                                                onClick = {
                                                    if (selectedChart.canEditEntriesInPlace) {
                                                        viewModel.consumeActionError()
                                                        showMatrixGeneratorForChartId = selectedChart.rateChartId
                                                    } else {
                                                        lockedPromptChart = selectedChart
                                                    }
                                                },
                                                modifier = Modifier.testTag("empty_generate_matrix_button")
                                            ) {
                                                Icon(Icons.Rounded.GridOn, contentDescription = null)
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text(appString(R.string.rate_matrix_generate_btn))
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Chart Management Card (Activate / New Version / Details / Add Slab Entry)
                        item {
                            SelectedChartManagementCard(
                                chart = selectedChart,
                                activeEntriesCount = selectedSummary.activeEntries,
                                totalEntriesCount = selectedSummary.totalEntries,
                                onAddEntry = { onAddEntry(selectedChart.rateChartId) },
                                onEditDetails = { showEditDraftDialog = selectedChart },
                                onActivate = { chartToActivate = selectedChart },
                                onDeactivate = { chartToDeactivate = selectedChart },
                                onCreateNewVersion = { showNewVersionDialog = selectedChart },
                                onSoftDelete = {
                                    softDeleteReason = ""
                                    softDeleteReasonError = false
                                    chartToSoftDelete = selectedChart
                                }
                            )
                        }

                        if (!selectedChart.canEditEntriesInPlace) {
                            item {
                                InfoBannerCard(
                                    text = appString(R.string.rate_locked_info_banner),
                                    icon = Icons.Rounded.Lock,
                                    containerColor = OmkarColors.WarningBg,
                                    contentColor = OmkarColors.WarningAmber,
                                    modifier = Modifier.testTag("rate_locked_info_banner")
                                )
                            }
                        }

                        if (displayMode == RateChartDisplayMode.LIST) {
                            item {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "${appString(R.string.section_rate_entries_list)} (${state.selectedEntries.size})",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }

                            item {
                                OutlinedTextField(
                                    value = state.searchQuery,
                                    onValueChange = viewModel::onTypeSearchChanged,
                                    placeholder = { Text(appString(R.string.rate_search_hint)) },
                                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                                    trailingIcon = {
                                        if (state.searchQuery.isNotEmpty()) {
                                            IconButton(onClick = { viewModel.onTypeSearchChanged("") }) {
                                                Icon(Icons.Rounded.Clear, contentDescription = appString(R.string.cd_clear_search))
                                            }
                                        }
                                    },
                                    singleLine = true,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("rate_entries_search_input")
                                )
                            }

                            if (state.selectedEntries.isEmpty()) {
                                item {
                                    Surface(
                                        shape = RoundedCornerShape(16.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(20.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Info,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary
                                            )
                                            Text(
                                                text = appString(R.string.rate_entries_empty_title),
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold
                                            )
                                            Text(
                                                text = appString(R.string.rate_entries_empty_desc),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            if (selectedChart.canEditEntriesInPlace) {
                                                Button(
                                                    onClick = { onAddEntry(selectedChart.rateChartId) },
                                                    modifier = Modifier.testTag("empty_add_rate_entry_button")
                                                ) {
                                                    Icon(Icons.Rounded.Add, contentDescription = null)
                                                    Spacer(modifier = Modifier.width(6.dp))
                                                    Text(appString(R.string.action_add_rate_entry))
                                                }
                                            }
                                        }
                                    }
                                }
                            } else {
                                items(state.selectedEntries, key = { it.rateEntryId }) { entry ->
                                    RateEntryRowCard(
                                        entry = entry,
                                        canEdit = selectedChart.canEditEntriesInPlace,
                                        onEditClick = { onEditEntry(entry.rateEntryId) }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    cellEditTarget?.let { target ->
        MatrixCellEditDialog(
            fat = target.fat,
            snf = target.snf,
            initialRate = target.existing?.ratePerLiter,
            isSubmitting = actionState.isSubmitting,
            errorText = actionState.errorMessageRes?.let { appString(it) },
            onDismiss = {
                viewModel.consumeActionError()
                cellEditTarget = null
            },
            onSave = { rateRaw ->
                viewModel.saveMatrixCell(
                    rateChartId = target.rateChartId,
                    fat = target.fat,
                    snf = target.snf,
                    rateRaw = rateRaw
                )
            }
        )
        LaunchedEffect(actionState.snackbarMessageRes) {
            if (actionState.snackbarMessageRes == R.string.msg_rate_entry_saved) {
                cellEditTarget = null
            }
        }
    }

    showMatrixGeneratorForChartId?.let { targetChartId ->
        MatrixGeneratorDialog(
            milkType = activeMilkType,
            isSubmitting = actionState.isSubmitting,
            errorText = actionState.errorMessageRes?.let { appString(it) },
            onDismiss = {
                viewModel.consumeActionError()
                showMatrixGeneratorForChartId = null
            },
            onGenerate = { baseRate, fStart, fEnd, sStart, sEnd, fInc, sInc ->
                viewModel.generateRateMatrix(
                    rateChartId = targetChartId,
                    baseRateRaw = baseRate,
                    fatStartRaw = fStart,
                    fatEndRaw = fEnd,
                    snfStartRaw = sStart,
                    snfEndRaw = sEnd,
                    fatStepIncRaw = fInc,
                    snfStepIncRaw = sInc
                )
            }
        )
        LaunchedEffect(actionState.snackbarMessageRes) {
            if (actionState.snackbarMessageRes == R.string.msg_rate_matrix_saved) {
                showMatrixGeneratorForChartId = null
            }
        }
    }

    lockedPromptChart?.let { lockedChart ->
        LockedChartEditPromptDialog(
            onDismiss = { lockedPromptChart = null },
            onCreateEditableVersion = {
                lockedPromptChart = null
                showNewVersionDialog = lockedChart
            }
        )
    }

    if (showCreateChartDialog) {
        CreateRateChartDialog(
            initialMilkType = activeMilkType,
            lockMilkType = true,
            isSubmitting = actionState.isSubmitting,
            errorText = actionState.errorMessageRes?.let { appString(it) },
            onDismiss = {
                viewModel.consumeActionError()
                showCreateChartDialog = false
            },
            onCreate = { name, mType, effFrom, effTo, remarks ->
                viewModel.createRateChart(name, mType, effFrom, effTo, remarks)
            }
        )
        LaunchedEffect(actionState.createdChartId) {
            if (actionState.createdChartId != null) {
                showCreateChartDialog = false
            }
        }
    }

    showEditDraftDialog?.let { chart ->
        EditDraftChartDialog(
            chart = chart,
            isSubmitting = actionState.isSubmitting,
            errorText = actionState.errorMessageRes?.let { appString(it) },
            onDismiss = {
                viewModel.consumeActionError()
                showEditDraftDialog = null
            },
            onSave = { name, effFrom, effTo, remarks ->
                viewModel.updateDraftChartDetails(chart.rateChartId, name, effFrom, effTo, remarks)
            }
        )
        LaunchedEffect(actionState.snackbarMessageRes) {
            if (actionState.snackbarMessageRes == R.string.msg_rate_chart_updated) {
                showEditDraftDialog = null
            }
        }
    }

    showNewVersionDialog?.let { source ->
        CreateNewVersionDialog(
            sourceChart = source,
            isSubmitting = actionState.isSubmitting,
            errorText = actionState.errorMessageRes?.let { appString(it) },
            onDismiss = {
                viewModel.consumeActionError()
                showNewVersionDialog = null
            },
            onCreateVersion = { effFrom, newName, remarks ->
                viewModel.createNewChartVersion(source.rateChartId, effFrom, newName, remarks)
            }
        )
        LaunchedEffect(actionState.createdChartId) {
            if (actionState.createdChartId != null) {
                showNewVersionDialog = null
            }
        }
    }

    chartToActivate?.let { chart ->
        AlertDialog(
            onDismissRequest = { chartToActivate = null },
            title = { Text(appString(R.string.confirm_activate_chart_title)) },
            text = {
                Text(
                    appString(
                        R.string.confirm_activate_chart_message,
                        DateTimeFormatterUtil.formatIndianDate(chart.effectiveFrom)
                    )
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.activateRateChart(chart.rateChartId)
                        chartToActivate = null
                    },
                    modifier = Modifier.testTag("confirm_activate_chart_button")
                ) {
                    Text(appString(R.string.action_activate_chart))
                }
            },
            dismissButton = {
                TextButton(onClick = { chartToActivate = null }) {
                    Text(appString(R.string.action_cancel))
                }
            }
        )
    }

    chartToDeactivate?.let { chart ->
        AlertDialog(
            onDismissRequest = { chartToDeactivate = null },
            title = { Text(appString(R.string.confirm_deactivate_chart_title)) },
            text = { Text(appString(R.string.confirm_deactivate_chart_message)) },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deactivateRateChart(chart.rateChartId)
                        chartToDeactivate = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.testTag("confirm_deactivate_chart_button")
                ) {
                    Text(appString(R.string.action_deactivate_chart))
                }
            },
            dismissButton = {
                TextButton(onClick = { chartToDeactivate = null }) {
                    Text(appString(R.string.action_cancel))
                }
            }
        )
    }

    chartToSoftDelete?.let { chart ->
        AlertDialog(
            onDismissRequest = { chartToSoftDelete = null },
            icon = {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error
                )
            },
            title = { Text(appString(R.string.p9_dialog_soft_delete_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "${chart.chartName} (v${chart.chartVersion})",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    OutlinedTextField(
                        value = softDeleteReason,
                        onValueChange = {
                            softDeleteReason = it
                            softDeleteReasonError = false
                        },
                        label = { Text(appString(R.string.p9_dialog_reason_label)) },
                        isError = softDeleteReasonError,
                        supportingText = if (softDeleteReasonError) {
                            { Text(appString(R.string.p9_dialog_reason_required)) }
                        } else null,
                        maxLines = 3,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("rate_chart_soft_delete_reason_input")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (softDeleteReason.trim().isEmpty()) {
                            softDeleteReasonError = true
                        } else {
                            val clean = softDeleteReason.trim()
                            viewModel.softDeleteUnusedChart(chart.rateChartId, clean)
                            chartToSoftDelete = null
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.testTag("confirm_rate_chart_soft_delete_button")
                ) {
                    Text(appString(R.string.p9_common_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { chartToSoftDelete = null }) {
                    Text(appString(R.string.p9_common_cancel))
                }
            }
        )
    }
}

@Composable
private fun SelectedChartManagementCard(
    chart: RateChart,
    activeEntriesCount: Int,
    totalEntriesCount: Int,
    onAddEntry: () -> Unit,
    onEditDetails: () -> Unit,
    onActivate: () -> Unit,
    onDeactivate: () -> Unit,
    onCreateNewVersion: () -> Unit,
    onSoftDelete: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.8f)),
        modifier = Modifier.fillMaxWidth()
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
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${chart.chartName} (v${chart.chartVersion})",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    val fromText = DateTimeFormatterUtil.formatIndianDate(chart.effectiveFrom)
                    val toText = chart.effectiveTo?.let { DateTimeFormatterUtil.formatIndianDate(it) }
                        ?: appString(R.string.label_ongoing)
                    Text(
                        text = "$fromText → $toText",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                RateChartStatusBadge(status = chart.status)
            }

            chart.remarks?.takeIf { it.isNotBlank() }?.let { note ->
                Text(
                    text = note,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = appString(R.string.label_active_entries_count, activeEntriesCount),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = appString(R.string.label_total_entries_count, totalEntriesCount),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))

            if (chart.canEditEntriesInPlace) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onAddEntry,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("add_rate_entry_button")
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(appString(R.string.action_add_rate_entry), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton(
                        onClick = onEditDetails,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("edit_chart_details_button")
                    ) {
                        Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(appString(R.string.action_edit_chart_details), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Button(
                    onClick = onActivate,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = OmkarColors.SuccessGreen,
                        contentColor = Color.White
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("activate_rate_chart_button")
                ) {
                    Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(appString(R.string.action_activate_chart), fontWeight = FontWeight.Bold)
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onCreateNewVersion,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("create_new_version_button")
                    ) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(appString(R.string.action_create_new_version), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (chart.status == RateChartStatus.ACTIVE) {
                        OutlinedButton(
                            onClick = onDeactivate,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("deactivate_rate_chart_button")
                        ) {
                            Icon(Icons.Rounded.PowerSettingsNew, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(appString(R.string.action_deactivate_chart), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }

            if (!chart.isLockedUsed &&
                chart.status != RateChartStatus.ACTIVE &&
                chart.status != RateChartStatus.ARCHIVED
            ) {
                OutlinedButton(
                    onClick = onSoftDelete,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.7f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("soft_delete_rate_chart_button")
                ) {
                    Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(appString(R.string.p9_action_move_to_bin))
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditDraftChartDialog(
    chart: RateChart,
    isSubmitting: Boolean,
    errorText: String?,
    onDismiss: () -> Unit,
    onSave: (chartName: String, effectiveFrom: String, effectiveTo: String?, remarks: String?) -> Unit
) {
    var chartName by remember(chart.rateChartId) { mutableStateOf(chart.chartName) }
    var effectiveFrom by remember(chart.rateChartId) { mutableStateOf(chart.effectiveFrom) }
    var effectiveTo by remember(chart.rateChartId) { mutableStateOf(chart.effectiveTo.orEmpty()) }
    var remarks by remember(chart.rateChartId) { mutableStateOf(chart.remarks.orEmpty()) }
    var pickFrom by remember { mutableStateOf(false) }
    var pickTo by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(appString(R.string.action_edit_chart_details)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = chartName,
                    onValueChange = { chartName = it },
                    label = { Text(appString(R.string.label_chart_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { pickFrom = true }
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(appString(R.string.label_effective_from), style = MaterialTheme.typography.labelSmall)
                        Text(
                            DateTimeFormatterUtil.formatIndianDate(effectiveFrom),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { pickTo = true }
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(appString(R.string.label_effective_to), style = MaterialTheme.typography.labelSmall)
                            Text(
                                text = if (effectiveTo.isBlank()) appString(R.string.label_ongoing)
                                else DateTimeFormatterUtil.formatIndianDate(effectiveTo),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        if (effectiveTo.isNotBlank()) {
                            TextButton(onClick = { effectiveTo = "" }) {
                                Text(appString(R.string.action_clear_selection))
                            }
                        }
                    }
                }
                OutlinedTextField(
                    value = remarks,
                    onValueChange = { remarks = it },
                    label = { Text(appString(R.string.label_chart_remarks)) },
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
                errorText?.let { err ->
                    Text(err, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(chartName, effectiveFrom, effectiveTo.ifBlank { null }, remarks.ifBlank { null }) },
                enabled = !isSubmitting
            ) { Text(appString(R.string.action_save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(appString(R.string.action_cancel)) }
        }
    )

    if (pickFrom) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = DateTimeFormatterUtil.isoDateToEpochMillis(effectiveFrom) ?: System.currentTimeMillis()
        )
        DatePickerDialog(
            onDismissRequest = { pickFrom = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { effectiveFrom = DateTimeFormatterUtil.todayIsoDate(it) }
                    pickFrom = false
                }) { Text(appString(R.string.action_ok)) }
            },
            dismissButton = {
                TextButton(onClick = { pickFrom = false }) { Text(appString(R.string.action_cancel)) }
            }
        ) { DatePicker(state = state) }
    }

    if (pickTo) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = DateTimeFormatterUtil.isoDateToEpochMillis(effectiveTo.ifBlank { effectiveFrom }) ?: System.currentTimeMillis()
        )
        DatePickerDialog(
            onDismissRequest = { pickTo = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { effectiveTo = DateTimeFormatterUtil.todayIsoDate(it) }
                    pickTo = false
                }) { Text(appString(R.string.action_ok)) }
            },
            dismissButton = {
                TextButton(onClick = { pickTo = false }) { Text(appString(R.string.action_cancel)) }
            }
        ) { DatePicker(state = state) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateNewVersionDialog(
    sourceChart: RateChart,
    isSubmitting: Boolean,
    errorText: String?,
    onDismiss: () -> Unit,
    onCreateVersion: (newEffectiveFrom: String, newChartName: String?, remarks: String?) -> Unit
) {
    var chartName by remember(sourceChart.rateChartId) { mutableStateOf(sourceChart.chartName) }
    var effectiveFrom by remember(sourceChart.rateChartId) {
        mutableStateOf(DateTimeFormatterUtil.todayIsoDate())
    }
    var remarks by remember(sourceChart.rateChartId) { mutableStateOf("") }
    var pickFrom by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(appString(R.string.dialog_new_version_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = appString(R.string.dialog_new_version_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = chartName,
                    onValueChange = { chartName = it },
                    label = { Text(appString(R.string.label_chart_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { pickFrom = true }
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(appString(R.string.label_effective_from), style = MaterialTheme.typography.labelSmall)
                        Text(
                            text = DateTimeFormatterUtil.formatIndianDate(effectiveFrom),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                OutlinedTextField(
                    value = remarks,
                    onValueChange = { remarks = it },
                    label = { Text(appString(R.string.label_chart_remarks)) },
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
                errorText?.let { err ->
                    Text(err, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onCreateVersion(
                        effectiveFrom,
                        chartName.ifBlank { null },
                        remarks.ifBlank { null }
                    )
                },
                enabled = !isSubmitting,
                modifier = Modifier.testTag("confirm_create_new_version_button")
            ) { Text(appString(R.string.action_save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(appString(R.string.action_cancel)) }
        }
    )

    if (pickFrom) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = DateTimeFormatterUtil.isoDateToEpochMillis(effectiveFrom) ?: System.currentTimeMillis()
        )
        DatePickerDialog(
            onDismissRequest = { pickFrom = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { effectiveFrom = DateTimeFormatterUtil.todayIsoDate(it) }
                    pickFrom = false
                }) { Text(appString(R.string.action_ok)) }
            },
            dismissButton = {
                TextButton(onClick = { pickFrom = false }) { Text(appString(R.string.action_cancel)) }
            }
        ) { DatePicker(state = state) }
    }
}

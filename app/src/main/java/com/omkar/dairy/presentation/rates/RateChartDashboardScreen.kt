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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Calculate
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.PendingActions
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material.icons.rounded.TrendingDown
import androidx.compose.material.icons.rounded.TrendingUp
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.omkar.dairy.domain.model.MilkType
import com.omkar.dairy.domain.model.RateAdjustmentDirection
import com.omkar.dairy.domain.model.RateAdjustmentType
import com.omkar.dairy.domain.model.RateChartStatus
import com.omkar.dairy.domain.model.RateChartSummary
import com.omkar.dairy.presentation.collection.OfflineReadyChip
import com.omkar.dairy.presentation.components.appString
import com.omkar.dairy.presentation.theme.OmkarColors
import com.omkar.dairy.utils.DateTimeFormatterUtil
import java.math.BigDecimal
import java.math.RoundingMode

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RateChartDashboardScreen(
    viewModel: RateViewModel,
    onBack: () -> Unit,
    onOpenCowChart: () -> Unit,
    onOpenBuffaloChart: () -> Unit,
    onOpenPreview: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenPendingRates: () -> Unit
) {
    val charts by viewModel.allChartSummaries.collectAsStateWithLifecycle()
    val pendingCount by viewModel.pendingCount.collectAsStateWithLifecycle()
    val actionState by viewModel.actionState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    var showCreateChartDialog by remember { mutableStateOf(false) }
    var showAdjustRateDialog by remember { mutableStateOf(false) }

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

    val cowCharts = remember(charts) { charts.filter { it.chart.milkType == MilkType.COW } }
    val buffaloCharts = remember(charts) { charts.filter { it.chart.milkType == MilkType.BUFFALO } }
    val activeCow = cowCharts.firstOrNull { it.chart.status == RateChartStatus.ACTIVE }
    val activeBuffalo = buffaloCharts.firstOrNull { it.chart.status == RateChartStatus.ACTIVE }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(appString(R.string.rate_dashboard_title)) },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("rate_dashboard_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = appString(R.string.action_back)
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = onOpenPreview,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("rate_dashboard_preview_icon")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Calculate,
                            contentDescription = appString(R.string.action_preview_rates)
                        )
                    }
                    IconButton(
                        onClick = onOpenHistory,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("rate_dashboard_history_icon")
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
                modifier = Modifier.testTag("create_rate_chart_fab")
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
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 640.dp)
                    .testTag("rate_chart_dashboard_screen"),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 92.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OfflineReadyChip()
                        Text(
                            text = "${appString(R.string.section_rate_charts_list)}: ${charts.size}",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                // Separate Cow Milk Rate Chart Overview Card
                item {
                    MilkTypeChartOverviewCard(
                        title = appString(R.string.rate_cow_chart_title),
                        activeSummary = activeCow,
                        totalChartsCount = cowCharts.size,
                        containerColor = OmkarColors.CowCardBg,
                        accentColor = OmkarColors.CowAccent,
                        onClick = onOpenCowChart,
                        testTag = "open_cow_rate_chart_card"
                    )
                }

                // Separate Buffalo Milk Rate Chart Overview Card
                item {
                    MilkTypeChartOverviewCard(
                        title = appString(R.string.rate_buffalo_chart_title),
                        activeSummary = activeBuffalo,
                        totalChartsCount = buffaloCharts.size,
                        containerColor = OmkarColors.BuffaloCardBg,
                        accentColor = OmkarColors.BuffaloAccent,
                        onClick = onOpenBuffaloChart,
                        testTag = "open_buffalo_rate_chart_card"
                    )
                }

                // Pending Rate Records Card
                item {
                    Card(
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = if (pendingCount > 0) OmkarColors.WarningBg else MaterialTheme.colorScheme.surfaceVariant
                        ),
                        border = BorderStroke(
                            1.dp,
                            if (pendingCount > 0) OmkarColors.WarningAmber.copy(alpha = 0.5f)
                            else MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .clickable(onClick = onOpenPendingRates)
                            .testTag("open_pending_rates_card")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (pendingCount > 0) OmkarColors.WarningAmber.copy(alpha = 0.16f)
                                            else MaterialTheme.colorScheme.primaryContainer
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.PendingActions,
                                        contentDescription = null,
                                        tint = if (pendingCount > 0) OmkarColors.WarningAmber else MaterialTheme.colorScheme.primary
                                    )
                                }
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = appString(R.string.pending_rates_title),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = OmkarColors.NavyInk
                                    )
                                    Text(
                                        text = "${appString(R.string.label_pending_rate_entries)}: $pendingCount",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = if (pendingCount > 0) OmkarColors.WarningAmber else MaterialTheme.colorScheme.onSurfaceVariant,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                // Increase / Decrease Rate Adjustment Card (Req 1)
                if (activeCow != null || activeBuffalo != null || charts.any { it.activeEntries > 0 }) {
                    item {
                        Card(
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(18.dp))
                                .clickable { showAdjustRateDialog = true }
                                .testTag("open_adjust_rate_card")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(44.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.TrendingUp,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            text = appString(R.string.r6_rate_adjust_title),
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = OmkarColors.NavyInk
                                        )
                                        Text(
                                            text = appString(R.string.r6_rate_adjust_subtitle),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }

                // Quick Actions: Preview & History
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        QuickRateActionCard(
                            title = appString(R.string.action_preview_rates),
                            icon = Icons.Rounded.Calculate,
                            onClick = onOpenPreview,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("open_rate_preview_card")
                        )
                        QuickRateActionCard(
                            title = appString(R.string.action_view_rate_history),
                            icon = Icons.Rounded.History,
                            onClick = onOpenHistory,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("open_rate_history_card")
                        )
                    }
                }

                if (charts.isEmpty()) {
                    item {
                        Card(
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.TableChart,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(40.dp)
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
                                    modifier = Modifier.testTag("empty_create_rate_chart_button")
                                ) {
                                    Icon(Icons.Rounded.Add, contentDescription = null)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(appString(R.string.action_create_rate_chart))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreateChartDialog) {
        CreateRateChartDialog(
            initialMilkType = MilkType.COW,
            isSubmitting = actionState.isSubmitting,
            errorText = actionState.errorMessageRes?.let { appString(it) },
            onDismiss = {
                viewModel.consumeActionError()
                showCreateChartDialog = false
            },
            onCreate = { name, milkType, effFrom, effTo, remarks ->
                viewModel.createRateChart(name, milkType, effFrom, effTo, remarks)
            }
        )
        LaunchedEffect(actionState.createdChartId) {
            if (actionState.createdChartId != null) {
                showCreateChartDialog = false
            }
        }
    }

    if (showAdjustRateDialog) {
        AdjustRateChartDialog(
            availableCharts = charts.filter { it.activeEntries > 0 },
            isSubmitting = actionState.isSubmitting,
            errorText = actionState.errorMessageRes?.let { appString(it) },
            onDismiss = {
                viewModel.consumeActionError()
                showAdjustRateDialog = false
            },
            onConfirmAdjust = { sourceChartId, direction, type, valueRaw, effectiveFrom, newName, reason, activateNow ->
                viewModel.adjustRateChartRates(
                    sourceChartId = sourceChartId,
                    direction = direction,
                    adjustmentType = type,
                    adjustmentValueRaw = valueRaw,
                    effectiveFromIso = effectiveFrom,
                    newChartName = newName.ifBlank { null },
                    remarks = reason.ifBlank { null },
                    activateImmediately = activateNow,
                    onComplete = { ok ->
                        if (ok) showAdjustRateDialog = false
                    }
                )
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AdjustRateChartDialog(
    availableCharts: List<RateChartSummary>,
    isSubmitting: Boolean,
    errorText: String?,
    onDismiss: () -> Unit,
    onConfirmAdjust: (
        sourceChartId: Long,
        direction: RateAdjustmentDirection,
        type: RateAdjustmentType,
        valueRaw: String,
        effectiveFrom: String,
        newChartName: String,
        reason: String,
        activateImmediately: Boolean
    ) -> Unit
) {
    val defaultChart = remember(availableCharts) {
        availableCharts.firstOrNull { it.chart.status == RateChartStatus.ACTIVE } ?: availableCharts.firstOrNull()
    }
    var selectedChartId by remember(defaultChart) { mutableStateOf(defaultChart?.chart?.rateChartId ?: 0L) }
    var direction by remember { mutableStateOf(RateAdjustmentDirection.INCREASE) }
    var adjustmentType by remember { mutableStateOf(RateAdjustmentType.FIXED_AMOUNT) }
    var amountText by remember { mutableStateOf("") }
    var effectiveFrom by remember { mutableStateOf(DateTimeFormatterUtil.todayIsoDate()) }
    var newChartName by remember { mutableStateOf("") }
    var reason by remember { mutableStateOf("") }
    var activateImmediately by remember { mutableStateOf(true) }
    var pickDate by remember { mutableStateOf(false) }
    var showConfirmStep by remember { mutableStateOf(false) }
    var localError by remember { mutableStateOf<String?>(null) }

    val selectedSummary = availableCharts.firstOrNull { it.chart.rateChartId == selectedChartId }
    val parsedVal = amountText.trim().replace(",", ".").toBigDecimalOrNull()
    val sampleBase = remember(selectedSummary) {
        if (selectedSummary?.chart?.milkType == MilkType.BUFFALO) BigDecimal("50.00") else BigDecimal("35.00")
    }
    val sampleNew = remember(sampleBase, parsedVal, direction, adjustmentType) {
        if (parsedVal == null || parsedVal <= BigDecimal.ZERO) null
        else {
            val delta = if (adjustmentType == RateAdjustmentType.FIXED_AMOUNT) parsedVal
            else sampleBase.multiply(parsedVal).divide(BigDecimal("100"), 2, RoundingMode.HALF_UP)
            val result = if (direction == RateAdjustmentDirection.INCREASE) sampleBase.add(delta) else sampleBase.subtract(delta)
            result.setScale(2, RoundingMode.HALF_UP)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(appString(R.string.r6_rate_adjust_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = appString(R.string.r6_rate_adjust_future_only_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Text(
                    text = appString(R.string.r6_select_source_chart),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold
                )
                availableCharts.forEach { item ->
                    val selected = item.chart.rateChartId == selectedChartId
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                        border = BorderStroke(
                            if (selected) 2.dp else 1.dp,
                            if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { selectedChartId = item.chart.rateChartId }
                            .testTag("adjust_source_chart_${item.chart.rateChartId}")
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${item.chart.chartName} (v${item.chart.chartVersion})",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${item.chart.milkType.name} • ${DateTimeFormatterUtil.formatIndianDate(item.chart.effectiveFrom)} • ${item.activeEntries} rates",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            RateChartStatusBadge(status = item.chart.status)
                        }
                    }
                }

                // Direction toggle
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = direction == RateAdjustmentDirection.INCREASE,
                        onClick = { direction = RateAdjustmentDirection.INCREASE },
                        leadingIcon = { Icon(Icons.Rounded.TrendingUp, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        label = { Text(appString(R.string.r6_rate_increase)) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("adjust_dir_increase")
                    )
                    FilterChip(
                        selected = direction == RateAdjustmentDirection.DECREASE,
                        onClick = { direction = RateAdjustmentDirection.DECREASE },
                        leadingIcon = { Icon(Icons.Rounded.TrendingDown, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        label = { Text(appString(R.string.r6_rate_decrease)) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("adjust_dir_decrease")
                    )
                }

                // Type toggle
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = adjustmentType == RateAdjustmentType.FIXED_AMOUNT,
                        onClick = { adjustmentType = RateAdjustmentType.FIXED_AMOUNT },
                        label = { Text(appString(R.string.r6_rate_type_fixed)) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("adjust_type_fixed")
                    )
                    FilterChip(
                        selected = adjustmentType == RateAdjustmentType.PERCENTAGE,
                        onClick = { adjustmentType = RateAdjustmentType.PERCENTAGE },
                        label = { Text(appString(R.string.r6_rate_type_percent)) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("adjust_type_percent")
                    )
                }

                OutlinedTextField(
                    value = amountText,
                    onValueChange = {
                        amountText = it.filter { ch -> ch.isDigit() || ch == '.' || ch == ',' }
                        localError = null
                    },
                    label = {
                        Text(
                            if (adjustmentType == RateAdjustmentType.FIXED_AMOUNT)
                                appString(R.string.r6_rate_amount_fixed_label)
                            else appString(R.string.r6_rate_amount_percent_label)
                        )
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("adjust_amount_input")
                )

                // Live sample preview
                if (sampleNew != null) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (sampleNew > BigDecimal.ZERO) OmkarColors.SuccessBg else OmkarColors.ErrorBg,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = appString(
                                R.string.r6_rate_sample_preview,
                                "₹${sampleBase.toPlainString()} → ₹${sampleNew.toPlainString()}"
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (sampleNew > BigDecimal.ZERO) OmkarColors.SuccessGreen else OmkarColors.ErrorRed,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .clickable { pickDate = true }
                        .testTag("adjust_effective_from_button")
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            text = appString(R.string.label_effective_from),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = DateTimeFormatterUtil.formatIndianDate(effectiveFrom),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                OutlinedTextField(
                    value = newChartName,
                    onValueChange = { newChartName = it },
                    label = { Text(appString(R.string.r6_new_version_name_optional)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = reason,
                    onValueChange = {
                        reason = it
                        localError = null
                    },
                    label = { Text(appString(R.string.r6_reason_label)) },
                    maxLines = 2,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("adjust_reason_input")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = appString(R.string.r6_activate_immediately),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(
                        checked = activateImmediately,
                        onCheckedChange = { activateImmediately = it },
                        modifier = Modifier.testTag("adjust_activate_switch")
                    )
                }

                (localError ?: errorText)?.let { err ->
                    Text(
                        text = err,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val v = amountText.trim().replace(",", ".").toBigDecimalOrNull()
                    when {
                        selectedChartId <= 0L -> localError = "Select a chart"
                        v == null || v <= BigDecimal.ZERO -> localError = "Enter a valid positive value"
                        reason.isBlank() -> localError = "Reason is required for audit trail"
                        sampleNew != null && sampleNew <= BigDecimal.ZERO -> localError = "Adjusted rate must be greater than zero"
                        else -> showConfirmStep = true
                    }
                },
                enabled = !isSubmitting,
                modifier = Modifier.testTag("adjust_rate_review_button")
            ) {
                Text(appString(R.string.r6_review_and_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(appString(R.string.action_cancel))
            }
        }
    )

    if (showConfirmStep && selectedSummary != null) {
        val dirWord = if (direction == RateAdjustmentDirection.INCREASE) "+" else "-"
        val unitWord = if (adjustmentType == RateAdjustmentType.FIXED_AMOUNT) "₹/L" else "%"
        AlertDialog(
            onDismissRequest = { showConfirmStep = false },
            title = { Text(appString(R.string.r6_confirm_rate_change_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "${selectedSummary.chart.chartName} (v${selectedSummary.chart.chartVersion}) • ${selectedSummary.chart.milkType.name}",
                        fontWeight = FontWeight.Bold
                    )
                    HorizontalDivider()
                    Text(text = "$dirWord$amountText $unitWord")
                    Text(text = "${appString(R.string.label_effective_from)}: ${DateTimeFormatterUtil.formatIndianDate(effectiveFrom)}")
                    Text(text = "${appString(R.string.r6_reason_label)}: ${reason.trim()}")
                    Text(
                        text = appString(R.string.r6_rate_adjust_future_only_hint),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showConfirmStep = false
                        onConfirmAdjust(
                            selectedChartId,
                            direction,
                            adjustmentType,
                            amountText,
                            effectiveFrom,
                            newChartName,
                            reason,
                            activateImmediately
                        )
                    },
                    enabled = !isSubmitting,
                    modifier = Modifier.testTag("adjust_rate_final_confirm_button")
                ) {
                    Text(appString(R.string.p9_common_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { showConfirmStep = false }) {
                    Text(appString(R.string.action_cancel))
                }
            }
        )
    }

    if (pickDate) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = DateTimeFormatterUtil.isoDateToEpochMillis(effectiveFrom) ?: System.currentTimeMillis()
        )
        DatePickerDialog(
            onDismissRequest = { pickDate = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        state.selectedDateMillis?.let { effectiveFrom = DateTimeFormatterUtil.todayIsoDate(it) }
                        pickDate = false
                    }
                ) { Text(appString(R.string.action_ok)) }
            },
            dismissButton = {
                TextButton(onClick = { pickDate = false }) { Text(appString(R.string.action_cancel)) }
            }
        ) {
            DatePicker(state = state)
        }
    }
}

@Composable
private fun MilkTypeChartOverviewCard(
    title: String,
    activeSummary: RateChartSummary?,
    totalChartsCount: Int,
    containerColor: Color,
    accentColor: Color,
    onClick: () -> Unit,
    testTag: String
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = containerColor,
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.25f)),
        modifier = Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(accentColor.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WaterDrop,
                            contentDescription = null,
                            tint = accentColor
                        )
                    }
                    Column {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = OmkarColors.NavyInk
                        )
                        Text(
                            text = "${appString(R.string.section_rate_charts_list)}: $totalChartsCount",
                            style = MaterialTheme.typography.labelMedium,
                            color = OmkarColors.NavyInk.copy(alpha = 0.72f)
                        )
                    }
                }
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = null,
                    tint = accentColor
                )
            }

            if (activeSummary != null) {
                val c = activeSummary.chart
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Color.White.copy(alpha = 0.85f)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${c.chartName} (v${c.chartVersion})",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = accentColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            RateChartStatusBadge(status = c.status)
                        }
                        Text(
                            text = "${DateTimeFormatterUtil.formatIndianDate(c.effectiveFrom)} • " +
                                appString(R.string.label_active_entries_count, activeSummary.activeEntries),
                            style = MaterialTheme.typography.labelSmall,
                            color = OmkarColors.NavyInk.copy(alpha = 0.8f)
                        )
                    }
                }
            } else {
                Text(
                    text = appString(R.string.rate_chart_none_active),
                    style = MaterialTheme.typography.bodySmall,
                    color = OmkarColors.NavyInk.copy(alpha = 0.75f)
                )
            }
        }
    }
}

@Composable
private fun QuickRateActionCard(
    title: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.75f)),
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
            }
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateRateChartDialog(
    initialMilkType: MilkType,
    lockMilkType: Boolean = false,
    isSubmitting: Boolean,
    errorText: String?,
    onDismiss: () -> Unit,
    onCreate: (chartName: String, milkType: MilkType, effectiveFrom: String, effectiveTo: String?, remarks: String?) -> Unit
) {
    var chartName by remember { mutableStateOf("") }
    var milkType by remember { mutableStateOf(initialMilkType) }
    var effectiveFrom by remember { mutableStateOf(DateTimeFormatterUtil.todayIsoDate()) }
    var effectiveTo by remember { mutableStateOf("") }
    var remarks by remember { mutableStateOf("") }
    var pickFromDate by remember { mutableStateOf(false) }
    var pickToDate by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(appString(R.string.action_create_rate_chart)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!lockMilkType) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val cowSelected = milkType == MilkType.COW
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (cowSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                            border = BorderStroke(
                                if (cowSelected) 2.dp else 1.dp,
                                if (cowSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .clickable { milkType = MilkType.COW }
                                .testTag("dialog_milk_type_COW")
                        ) {
                            Text(
                                text = appString(R.string.milk_type_cow),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (!cowSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                            border = BorderStroke(
                                if (!cowSelected) 2.dp else 1.dp,
                                if (!cowSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .clickable { milkType = MilkType.BUFFALO }
                                .testTag("dialog_milk_type_BUFFALO")
                        ) {
                            Text(
                                text = appString(R.string.milk_type_buffalo),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = chartName,
                    onValueChange = { chartName = it },
                    label = { Text(appString(R.string.label_chart_name)) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("dialog_chart_name_input")
                )

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { pickFromDate = true }
                        .testTag("dialog_chart_effective_from_button")
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            text = appString(R.string.label_effective_from),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = DateTimeFormatterUtil.formatIndianDate(effectiveFrom),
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
                        .clickable { pickToDate = true }
                        .testTag("dialog_chart_effective_to_button")
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = appString(R.string.label_effective_to),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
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
                    Text(
                        text = err,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onCreate(chartName, milkType, effectiveFrom, effectiveTo.ifBlank { null }, remarks.ifBlank { null })
                },
                enabled = !isSubmitting,
                modifier = Modifier.testTag("dialog_confirm_create_chart")
            ) {
                Text(appString(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(appString(R.string.action_cancel))
            }
        }
    )

    if (pickFromDate) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = DateTimeFormatterUtil.isoDateToEpochMillis(effectiveFrom) ?: System.currentTimeMillis()
        )
        DatePickerDialog(
            onDismissRequest = { pickFromDate = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        state.selectedDateMillis?.let { effectiveFrom = DateTimeFormatterUtil.todayIsoDate(it) }
                        pickFromDate = false
                    }
                ) { Text(appString(R.string.action_ok)) }
            },
            dismissButton = {
                TextButton(onClick = { pickFromDate = false }) { Text(appString(R.string.action_cancel)) }
            }
        ) {
            DatePicker(state = state)
        }
    }

    if (pickToDate) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = DateTimeFormatterUtil.isoDateToEpochMillis(effectiveTo.ifBlank { effectiveFrom }) ?: System.currentTimeMillis()
        )
        DatePickerDialog(
            onDismissRequest = { pickToDate = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        state.selectedDateMillis?.let { effectiveTo = DateTimeFormatterUtil.todayIsoDate(it) }
                        pickToDate = false
                    }
                ) { Text(appString(R.string.action_ok)) }
            },
            dismissButton = {
                TextButton(onClick = { pickToDate = false }) { Text(appString(R.string.action_cancel)) }
            }
        ) {
            DatePicker(state = state)
        }
    }
}

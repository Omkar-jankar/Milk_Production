package com.omkar.dairy.presentation.rates

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.omkar.dairy.domain.model.AppSettings
import com.omkar.dairy.domain.model.MilkType
import com.omkar.dairy.domain.model.RateChart
import com.omkar.dairy.presentation.components.appString

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RateChartHistoryScreen(
    viewModel: RateViewModel,
    settings: AppSettings,
    onBack: () -> Unit,
    onOpenChart: (MilkType, Long) -> Unit
) {
    val charts by viewModel.allChartSummaries.collectAsStateWithLifecycle()
    val audits by viewModel.recentAudits.collectAsStateWithLifecycle()
    val milkFilter by viewModel.historyMilkFilter.collectAsStateWithLifecycle()
    val actionState by viewModel.actionState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    var selectedTab by remember { mutableIntStateOf(0) }
    var versionSourceChart by remember { mutableStateOf<RateChart?>(null) }

    val filteredCharts = remember(charts, milkFilter) {
        if (milkFilter == null) charts else charts.filter { it.chart.milkType == milkFilter }
    }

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

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(appString(R.string.rate_history_title)) },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("rate_history_back_button")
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
                    .testTag("rate_history_screen")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = milkFilter == null,
                        onClick = { viewModel.setHistoryMilkFilter(null) },
                        label = { Text(appString(R.string.filter_all)) },
                        modifier = Modifier.testTag("history_filter_all")
                    )
                    FilterChip(
                        selected = milkFilter == MilkType.COW,
                        onClick = { viewModel.setHistoryMilkFilter(MilkType.COW) },
                        label = { Text(appString(R.string.milk_type_cow)) },
                        modifier = Modifier.testTag("history_filter_cow")
                    )
                    FilterChip(
                        selected = milkFilter == MilkType.BUFFALO,
                        onClick = { viewModel.setHistoryMilkFilter(MilkType.BUFFALO) },
                        label = { Text(appString(R.string.milk_type_buffalo)) },
                        modifier = Modifier.testTag("history_filter_buffalo")
                    )
                }

                TabRow(
                    selectedTabIndex = selectedTab,
                    containerColor = MaterialTheme.colorScheme.surface
                ) {
                    Tab(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        text = { Text("${appString(R.string.section_rate_charts_list)} (${filteredCharts.size})") },
                        modifier = Modifier.testTag("rate_history_charts_tab")
                    )
                    Tab(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        text = { Text("${appString(R.string.section_rate_audit_history)} (${audits.size})") },
                        modifier = Modifier.testTag("rate_history_audits_tab")
                    )
                }

                if (selectedTab == 0) {
                    if (filteredCharts.isEmpty()) {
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
                                    imageVector = Icons.Rounded.TableChart,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.6f),
                                    modifier = Modifier.size(48.dp)
                                )
                                Text(
                                    text = appString(R.string.rate_chart_empty_title),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            items(filteredCharts, key = { it.chart.rateChartId }) { summary ->
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    RateChartSummaryCard(
                                        summary = summary,
                                        onClick = { onOpenChart(summary.chart.milkType, summary.chart.rateChartId) }
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "${appString(R.string.label_changed_by)}: ${summary.chart.updatedBy}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        OutlinedButton(
                                            onClick = { versionSourceChart = summary.chart },
                                            shape = RoundedCornerShape(10.dp),
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.ContentCopy,
                                                contentDescription = null,
                                                modifier = Modifier.size(14.dp)
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text(
                                                text = appString(R.string.action_create_new_version),
                                                style = MaterialTheme.typography.labelSmall
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    if (audits.isEmpty()) {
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
                                    text = appString(R.string.rate_audit_empty),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(audits, key = { it.auditId }) { audit ->
                                RateAuditCard(
                                    audit = audit,
                                    languageCode = settings.language.code
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    versionSourceChart?.let { source ->
        CreateNewVersionDialog(
            sourceChart = source,
            isSubmitting = actionState.isSubmitting,
            errorText = actionState.errorMessageRes?.let { appString(it) },
            onDismiss = {
                viewModel.consumeActionError()
                versionSourceChart = null
            },
            onCreateVersion = { effFrom, newName, remarks ->
                viewModel.createNewChartVersion(source.rateChartId, effFrom, newName, remarks)
            }
        )
        LaunchedEffect(actionState.createdChartId) {
            if (actionState.createdChartId != null) {
                versionSourceChart = null
            }
        }
    }
}

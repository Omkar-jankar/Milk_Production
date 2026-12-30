package com.omkar.dairy.presentation.collection

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DateRange
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.omkar.dairy.domain.model.AttendanceDateReportRow
import com.omkar.dairy.domain.model.AttendanceFilter
import com.omkar.dairy.domain.model.CustomerAttendanceRow
import com.omkar.dairy.domain.model.MilkType
import com.omkar.dairy.presentation.components.appString
import com.omkar.dairy.presentation.theme.OmkarColors
import com.omkar.dairy.utils.DateTimeFormatterUtil
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CustomerAttendanceScreen(
    viewModel: MilkCollectionViewModel,
    onBack: () -> Unit
) {
    val dateIso by viewModel.attendanceDateIso.collectAsStateWithLifecycle()
    val filter by viewModel.attendanceFilter.collectAsStateWithLifecycle()
    val summary by viewModel.attendanceSummaryState.collectAsStateWithLifecycle()
    val report by viewModel.attendanceReport.collectAsStateWithLifecycle()
    val reportLoading by viewModel.attendanceReportLoading.collectAsStateWithLifecycle()

    var selectedTab by remember { mutableIntStateOf(0) }
    var showDatePicker by remember { mutableStateOf(false) }
    var reportStartDate by remember { mutableStateOf(DateTimeFormatterUtil.shiftIsoDate(dateIso, -6)) }
    var reportEndDate by remember { mutableStateOf(dateIso) }
    var pickReportStart by remember { mutableStateOf(false) }
    var pickReportEnd by remember { mutableStateOf(false) }

    LaunchedEffect(selectedTab, reportStartDate, reportEndDate) {
        if (selectedTab == 1) {
            viewModel.loadAttendanceReport(reportStartDate, reportEndDate)
        }
    }

    val filteredRows = remember(summary.rows, filter) {
        when (filter) {
            AttendanceFilter.ALL -> summary.rows
            AttendanceFilter.PRESENT -> summary.rows.filter { it.isPresent }
            AttendanceFilter.ABSENT -> summary.rows.filter { !it.isPresent }
            AttendanceFilter.MORNING_ABSENT -> summary.rows.filter { !it.morningPresent }
            AttendanceFilter.EVENING_ABSENT -> summary.rows.filter { !it.eveningPresent }
            AttendanceFilter.COW -> summary.rows.filter { it.milkType == MilkType.COW || it.milkType == MilkType.BOTH }
            AttendanceFilter.BUFFALO -> summary.rows.filter { it.milkType == MilkType.BUFFALO || it.milkType == MilkType.BOTH }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(appString(R.string.r6_attendance_title)) },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("attendance_back_button")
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
                    .widthIn(max = 680.dp)
                    .testTag("customer_attendance_screen")
            ) {
                TabRow(selectedTabIndex = selectedTab) {
                    Tab(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        text = { Text(appString(R.string.r6_attendance_daily_tab)) },
                        modifier = Modifier.testTag("attendance_daily_tab")
                    )
                    Tab(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        text = { Text(appString(R.string.r6_attendance_report_tab)) },
                        modifier = Modifier.testTag("attendance_report_tab")
                    )
                }

                if (selectedTab == 0) {
                    LazyColumn(
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        // Date Selector
                        item {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .minimumInteractiveComponentSize()
                                    .clickable { showDatePicker = true }
                                    .testTag("attendance_date_picker")
                            ) {
                                Row(
                                    modifier = Modifier.padding(14.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(Icons.Rounded.CalendarMonth, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                        Text(
                                            text = DateTimeFormatterUtil.formatIndianDate(dateIso),
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    Text(
                                        text = appString(R.string.r6_change_date),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }

                        // KPI Cards: Active / Present / Absent
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                AttendanceKpiCard(
                                    label = appString(R.string.r6_attendance_total_active),
                                    value = summary.totalActiveCustomers.toString(),
                                    container = MaterialTheme.colorScheme.primaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.weight(1f).testTag("kpi_total_active")
                                )
                                AttendanceKpiCard(
                                    label = appString(R.string.r6_attendance_present),
                                    value = summary.presentCustomers.toString(),
                                    container = OmkarColors.SuccessBg,
                                    contentColor = OmkarColors.SuccessGreen,
                                    modifier = Modifier.weight(1f).testTag("kpi_present")
                                )
                                AttendanceKpiCard(
                                    label = appString(R.string.r6_attendance_absent),
                                    value = summary.absentCustomers.toString(),
                                    container = OmkarColors.ErrorBg,
                                    contentColor = OmkarColors.ErrorRed,
                                    modifier = Modifier.weight(1f).testTag("kpi_absent")
                                )
                            }
                        }

                        // Morning / Evening + Cow / Buffalo Breakdown Card
                        item {
                            Card(
                                shape = RoundedCornerShape(14.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = "${appString(R.string.session_morning)}: ${summary.morningPresentCount} P / ${summary.morningAbsentCount} A",
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = "${appString(R.string.session_evening)}: ${summary.eveningPresentCount} P / ${summary.eveningAbsentCount} A",
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                    HorizontalDivider()
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column {
                                            Text(
                                                text = appString(R.string.milk_type_cow),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = OmkarColors.CowAccent
                                            )
                                            Text(
                                                text = "${summary.cowPresentCount}/${summary.cowActiveCount} • ${String.format(Locale.US, "%.2f", summary.cowLiters)} L",
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                        Column(horizontalAlignment = Alignment.End) {
                                            Text(
                                                text = appString(R.string.milk_type_buffalo),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = OmkarColors.BuffaloAccent
                                            )
                                            Text(
                                                text = "${summary.buffaloPresentCount}/${summary.buffaloActiveCount} • ${String.format(Locale.US, "%.2f", summary.buffaloLiters)} L",
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Filter Chips
                        item {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                val options = listOf(
                                    AttendanceFilter.ALL to appString(R.string.filter_all),
                                    AttendanceFilter.PRESENT to appString(R.string.r6_attendance_present),
                                    AttendanceFilter.ABSENT to appString(R.string.r6_attendance_absent),
                                    AttendanceFilter.MORNING_ABSENT to appString(R.string.r6_attendance_morning_absent),
                                    AttendanceFilter.EVENING_ABSENT to appString(R.string.r6_attendance_evening_absent),
                                    AttendanceFilter.COW to appString(R.string.milk_type_cow),
                                    AttendanceFilter.BUFFALO to appString(R.string.milk_type_buffalo)
                                )
                                options.forEach { (f, label) ->
                                    FilterChip(
                                        selected = filter == f,
                                        onClick = { viewModel.setAttendanceFilter(f) },
                                        label = { Text(label) },
                                        modifier = Modifier.testTag("attendance_filter_${f.name}")
                                    )
                                }
                            }
                        }

                        if (filteredRows.isEmpty()) {
                            item {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(24.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(Icons.Rounded.Groups, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                        Text(
                                            text = appString(R.string.r6_attendance_empty),
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        } else {
                            items(filteredRows, key = { it.customerId }) { row ->
                                AttendanceCustomerRowCard(row = row)
                            }
                        }
                    }
                } else {
                    // Date-wise Attendance Report Tab
                    LazyColumn(
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = { pickReportStart = true },
                                    modifier = Modifier.weight(1f).testTag("attendance_report_start_btn")
                                ) {
                                    Icon(Icons.Rounded.DateRange, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(DateTimeFormatterUtil.formatIndianDate(reportStartDate))
                                }
                                OutlinedButton(
                                    onClick = { pickReportEnd = true },
                                    modifier = Modifier.weight(1f).testTag("attendance_report_end_btn")
                                ) {
                                    Icon(Icons.Rounded.DateRange, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(DateTimeFormatterUtil.formatIndianDate(reportEndDate))
                                }
                            }
                        }

                        if (reportLoading) {
                            item {
                                Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                                    CircularProgressIndicator()
                                }
                            }
                        } else if (report != null) {
                            val r = report!!
                            item {
                                Card(
                                    shape = RoundedCornerShape(14.dp),
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text("${r.totalDays} days", fontWeight = FontWeight.Bold)
                                        Text("P: ${r.totalPresentInstances}", fontWeight = FontWeight.Bold, color = OmkarColors.SuccessGreen)
                                        Text("A: ${r.totalAbsentInstances}", fontWeight = FontWeight.Bold, color = OmkarColors.ErrorRed)
                                    }
                                }
                            }
                            items(r.dailyRows, key = { it.dateIso }) { day ->
                                AttendanceDayReportCard(row = day)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showDatePicker) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = DateTimeFormatterUtil.isoDateToEpochMillis(dateIso) ?: System.currentTimeMillis()
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { viewModel.setAttendanceDate(DateTimeFormatterUtil.todayIsoDate(it)) }
                    showDatePicker = false
                }) { Text(appString(R.string.action_ok)) }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) { Text(appString(R.string.action_cancel)) }
            }
        ) { DatePicker(state = state) }
    }

    if (pickReportStart) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = DateTimeFormatterUtil.isoDateToEpochMillis(reportStartDate) ?: System.currentTimeMillis()
        )
        DatePickerDialog(
            onDismissRequest = { pickReportStart = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { reportStartDate = DateTimeFormatterUtil.todayIsoDate(it) }
                    pickReportStart = false
                }) { Text(appString(R.string.action_ok)) }
            },
            dismissButton = {
                TextButton(onClick = { pickReportStart = false }) { Text(appString(R.string.action_cancel)) }
            }
        ) { DatePicker(state = state) }
    }

    if (pickReportEnd) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = DateTimeFormatterUtil.isoDateToEpochMillis(reportEndDate) ?: System.currentTimeMillis()
        )
        DatePickerDialog(
            onDismissRequest = { pickReportEnd = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { reportEndDate = DateTimeFormatterUtil.todayIsoDate(it) }
                    pickReportEnd = false
                }) { Text(appString(R.string.action_ok)) }
            },
            dismissButton = {
                TextButton(onClick = { pickReportEnd = false }) { Text(appString(R.string.action_cancel)) }
            }
        ) { DatePicker(state = state) }
    }
}

@Composable
private fun AttendanceKpiCard(
    label: String,
    value: String,
    container: Color,
    contentColor: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = container,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = contentColor
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = contentColor.copy(alpha = 0.85f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun AttendanceCustomerRowCard(row: CustomerAttendanceRow) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("attendance_row_${row.customerId}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "${row.customerCode} • ${row.customerName}",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${row.milkType.name} • ${row.mobileNumber}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SessionAttendanceBadge(
                    prefix = "M",
                    present = row.morningPresent,
                    liters = row.morningLiters
                )
                SessionAttendanceBadge(
                    prefix = "E",
                    present = row.eveningPresent,
                    liters = row.eveningLiters
                )
            }
        }
    }
}

@Composable
private fun SessionAttendanceBadge(prefix: String, present: Boolean, liters: Double) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (present) OmkarColors.SuccessBg else OmkarColors.ErrorBg
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Icon(
                imageVector = if (present) Icons.Rounded.CheckCircle else Icons.Rounded.Cancel,
                contentDescription = null,
                tint = if (present) OmkarColors.SuccessGreen else OmkarColors.ErrorRed,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = if (present) "$prefix ${String.format(Locale.US, "%.1f", liters)}L" else "$prefix A",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = if (present) OmkarColors.SuccessGreen else OmkarColors.ErrorRed
            )
        }
    }
}

@Composable
private fun AttendanceDayReportCard(row: AttendanceDateReportRow) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = DateTimeFormatterUtil.formatIndianDate(row.dateIso),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "M: ${row.morningPresentCount} • E: ${row.eveningPresentCount} • Cow ${String.format(Locale.US, "%.1f", row.cowLiters)}L • Buf ${String.format(Locale.US, "%.1f", row.buffaloLiters)}L",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = "P: ${row.presentCount}",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = OmkarColors.SuccessGreen
                )
                Text(
                    text = "A: ${row.absentCount}",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = OmkarColors.ErrorRed
                )
            }
        }
    }
}

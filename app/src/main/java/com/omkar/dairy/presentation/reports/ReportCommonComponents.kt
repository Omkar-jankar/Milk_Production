package com.omkar.dairy.presentation.reports

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Assessment
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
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
import androidx.compose.runtime.getValue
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
import com.example.R
import com.omkar.dairy.domain.model.AppLanguage
import com.omkar.dairy.domain.model.PaymentMode
import com.omkar.dairy.domain.model.ReportDatePreset
import com.omkar.dairy.domain.rate.CollectionMoneyCalculator
import com.omkar.dairy.presentation.components.appString
import com.omkar.dairy.presentation.theme.OmkarColors
import com.omkar.dairy.utils.DateTimeFormatterUtil
import java.math.BigDecimal
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReportScaffold(
    title: String,
    onBack: () -> Unit,
    showPdfExport: Boolean = true,
    onExportPdf: () -> Unit = {},
    showCsvExport: Boolean = false,
    onExportCsv: () -> Unit = {},
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    content: @Composable (PaddingValues) -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = title,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("report_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = appString(R.string.action_back)
                        )
                    }
                },
                actions = {
                    if (showCsvExport) {
                        TextButton(
                            onClick = onExportCsv,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("report_export_csv_button")
                        ) {
                            Text(
                                text = "CSV",
                                color = Color.White,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                    if (showPdfExport) {
                        TextButton(
                            onClick = onExportPdf,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("report_export_pdf_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PictureAsPdf,
                                contentDescription = appString(R.string.p15_msg_pdf_ready),
                                tint = Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "PDF",
                                color = Color.White,
                                fontWeight = FontWeight.Bold
                            )
                        }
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
        containerColor = MaterialTheme.colorScheme.background
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 720.dp)
            ) {
                content(PaddingValues(0.dp))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReportDateFilterCard(
    activePreset: ReportDatePreset,
    startDate: String,
    endDate: String,
    dateErrorRes: Int?,
    onSelectPreset: (ReportDatePreset) -> Unit,
    onApplyCustomRange: (String, String) -> Boolean,
    modifier: Modifier = Modifier
) {
    var showCustomInputs by remember(activePreset) { mutableStateOf(activePreset == ReportDatePreset.CUSTOM) }
    var draftStart by remember(startDate) { mutableStateOf(startDate) }
    var draftEnd by remember(endDate) { mutableStateOf(endDate) }
    var pickingTarget by remember { mutableStateOf<String?>(null) }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.8f)),
        modifier = modifier
            .fillMaxWidth()
            .testTag("report_date_filter_card")
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${DateTimeFormatterUtil.formatIndianDate(startDate)} — ${DateTimeFormatterUtil.formatIndianDate(endDate)}",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                Icon(
                    imageVector = Icons.Rounded.CalendarMonth,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ReportDatePreset.entries.forEach { preset ->
                    val selected = activePreset == preset
                    FilterChip(
                        selected = selected,
                        onClick = {
                            if (preset == ReportDatePreset.CUSTOM) {
                                showCustomInputs = true
                            } else {
                                showCustomInputs = false
                                onSelectPreset(preset)
                            }
                        },
                        label = { Text(presetLabel(preset)) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.primary
                        ),
                        modifier = Modifier.testTag("preset_${preset.name}")
                    )
                }
            }

            if (showCustomInputs || activePreset == ReportDatePreset.CUSTOM) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = draftStart,
                        onValueChange = { draftStart = it },
                        label = { Text(appString(R.string.p7_from_date)) },
                        singleLine = true,
                        trailingIcon = {
                            IconButton(onClick = { pickingTarget = "START" }) {
                                Icon(Icons.Rounded.CalendarMonth, contentDescription = null)
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("report_custom_start_input")
                    )
                    OutlinedTextField(
                        value = draftEnd,
                        onValueChange = { draftEnd = it },
                        label = { Text(appString(R.string.p7_to_date)) },
                        singleLine = true,
                        trailingIcon = {
                            IconButton(onClick = { pickingTarget = "END" }) {
                                Icon(Icons.Rounded.CalendarMonth, contentDescription = null)
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("report_custom_end_input")
                    )
                }

                dateErrorRes?.let { errId ->
                    Text(
                        text = appString(errId),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    Button(
                        onClick = { onApplyCustomRange(draftStart, draftEnd) },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.testTag("report_apply_custom_range_button")
                    ) {
                        Text(appString(R.string.p7_apply_range))
                    }
                }
            }
        }
    }

    if (pickingTarget != null) {
        val pickerState = rememberDatePickerState()
        DatePickerDialog(
            onDismissRequest = { pickingTarget = null },
            confirmButton = {
                TextButton(
                    onClick = {
                        pickerState.selectedDateMillis?.let { millis ->
                            // Material3 DatePicker returns UTC midnight for selected calendar day
                            val utcFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
                                timeZone = TimeZone.getTimeZone("UTC")
                            }
                            val iso = utcFormat.format(Date(millis))
                            if (pickingTarget == "START") draftStart = iso else draftEnd = iso
                        }
                        pickingTarget = null
                    }
                ) {
                    Text(appString(R.string.action_ok))
                }
            },
            dismissButton = {
                TextButton(onClick = { pickingTarget = null }) {
                    Text(appString(R.string.action_cancel))
                }
            }
        ) {
            DatePicker(state = pickerState)
        }
    }
}

@Composable
fun MonthYearSelectorBar(
    month: Int,
    year: Int,
    language: AppLanguage,
    onSelectMonthYear: (Int, Int) -> Unit,
    showMonthSelector: Boolean = true
) {
    var showMonthMenu by remember { mutableStateOf(false) }
    var showYearMenu by remember { mutableStateOf(false) }
    val currentYear = remember { CalendarYearHelper.currentYear() }
    val years = remember(currentYear) { (currentYear - 4..currentYear + 1).toList().reversed() }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.8f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (showMonthSelector) {
                IconButton(
                    onClick = {
                        if (month == 1) onSelectMonthYear(12, year - 1)
                        else onSelectMonthYear(month - 1, year)
                    },
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(Icons.Rounded.ChevronLeft, contentDescription = null)
                }

                Box(modifier = Modifier.weight(1f)) {
                    OutlinedButton(
                        onClick = { showMonthMenu = true },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(monthName(month, language == AppLanguage.MARATHI))
                    }
                    DropdownMenu(
                        expanded = showMonthMenu,
                        onDismissRequest = { showMonthMenu = false }
                    ) {
                        (1..12).forEach { m ->
                            DropdownMenuItem(
                                text = { Text("${String.format(Locale.US, "%02d", m)} - ${monthName(m, language == AppLanguage.MARATHI)}") },
                                onClick = {
                                    onSelectMonthYear(m, year)
                                    showMonthMenu = false
                                }
                            )
                        }
                    }
                }
            }

            Box(modifier = if (showMonthSelector) Modifier.weight(0.8f) else Modifier.weight(1f)) {
                OutlinedButton(
                    onClick = { showYearMenu = true },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(year.toString())
                }
                DropdownMenu(
                    expanded = showYearMenu,
                    onDismissRequest = { showYearMenu = false }
                ) {
                    years.forEach { y ->
                        DropdownMenuItem(
                            text = { Text(y.toString()) },
                            onClick = {
                                onSelectMonthYear(month, y)
                                showYearMenu = false
                            }
                        )
                    }
                }
            }

            if (showMonthSelector) {
                IconButton(
                    onClick = {
                        if (month == 12) onSelectMonthYear(1, year + 1)
                        else onSelectMonthYear(month + 1, year)
                    },
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(Icons.Rounded.ChevronRight, contentDescription = null)
                }
            }
        }
    }
}

private object CalendarYearHelper {
    fun currentYear(): Int = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR)
}

@Composable
fun ReportSectionCard(
    title: String,
    modifier: Modifier = Modifier,
    headerAction: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.75f)),
        modifier = modifier.fillMaxWidth()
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
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                headerAction?.invoke()
            }
            content()
        }
    }
}

@Composable
fun RowScope.MetricTile(
    label: String,
    value: String,
    accent: Color = MaterialTheme.colorScheme.primary,
    bgColor: Color = OmkarColors.MintSoftBackground
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = bgColor,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
        modifier = Modifier.weight(1f)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun RatePendingBanner(
    pendingCount: Int,
    pendingLiters: Double
) {
    if (pendingCount <= 0) return
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = OmkarColors.WarningBg,
        border = BorderStroke(1.dp, OmkarColors.WarningAmber.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Rounded.WarningAmber,
                contentDescription = null,
                tint = OmkarColors.WarningAmber
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "${appString(R.string.p7_pending_records_count)}: $pendingCount (${formatLiters(pendingLiters)})",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = OmkarColors.WarningAmber
                )
                Text(
                    text = appString(R.string.p7_pending_records_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = OmkarColors.NavyInk
                )
            }
        }
    }
}

@Composable
fun ReportEmptyCard(message: String = appString(R.string.p7_empty_report)) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = OmkarColors.MintSoftBackground,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("report_empty_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Assessment,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(36.dp)
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun ReportExportActionBar(
    onExportPdf: () -> Unit,
    onExportCsv: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Button(
            onClick = onExportPdf,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .weight(1f)
                .minimumInteractiveComponentSize()
                .testTag("report_action_pdf_button")
        ) {
            Icon(Icons.Rounded.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("PDF")
        }
        OutlinedButton(
            onClick = onExportCsv,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .weight(1f)
                .minimumInteractiveComponentSize()
                .testTag("report_action_csv_button")
        ) {
            Text(appString(R.string.p15_action_export_csv))
        }
    }
}

@Composable
fun presetLabel(preset: ReportDatePreset): String = when (preset) {
    ReportDatePreset.TODAY -> appString(R.string.p7_filter_today)
    ReportDatePreset.YESTERDAY -> appString(R.string.p7_filter_yesterday)
    ReportDatePreset.LAST_7_DAYS -> appString(R.string.p15_filter_last_7_days)
    ReportDatePreset.THIS_WEEK -> appString(R.string.p7_filter_this_week)
    ReportDatePreset.LAST_30_DAYS -> appString(R.string.p15_filter_last_30_days)
    ReportDatePreset.THIS_MONTH -> appString(R.string.p7_filter_this_month)
    ReportDatePreset.PREVIOUS_MONTH -> appString(R.string.p7_filter_prev_month)
    ReportDatePreset.THIS_YEAR -> appString(R.string.p7_filter_this_year)
    ReportDatePreset.CUSTOM -> appString(R.string.p7_filter_custom)
}

@Composable
fun paymentModeLabel(mode: PaymentMode): String = when (mode) {
    PaymentMode.CASH -> appString(R.string.payment_mode_cash)
    PaymentMode.PHONEPE -> "PhonePe"
    PaymentMode.GOOGLE_PAY -> "Google Pay"
    PaymentMode.PAYTM -> "Paytm"
    PaymentMode.UPI -> "UPI"
    PaymentMode.BANK_TRANSFER -> appString(R.string.payment_mode_bank)
    PaymentMode.CHEQUE -> appString(R.string.p14_payment_mode_cheque)
    PaymentMode.OTHER -> appString(R.string.payment_mode_other)
}

fun monthName(month: Int, isMarathi: Boolean): String = when (month) {
    1 -> if (isMarathi) "जानेवारी" else "January"
    2 -> if (isMarathi) "फेब्रुवारी" else "February"
    3 -> if (isMarathi) "मार्च" else "March"
    4 -> if (isMarathi) "एप्रिल" else "April"
    5 -> if (isMarathi) "मे" else "May"
    6 -> if (isMarathi) "जून" else "June"
    7 -> if (isMarathi) "जुलै" else "July"
    8 -> if (isMarathi) "ऑगस्ट" else "August"
    9 -> if (isMarathi) "सप्टेंबर" else "September"
    10 -> if (isMarathi) "ऑक्टोबर" else "October"
    11 -> if (isMarathi) "नोव्हेंबर" else "November"
    else -> if (isMarathi) "डिसेंबर" else "December"
}

fun formatMoney(amount: BigDecimal): String = CollectionMoneyCalculator.formatCurrency(amount)
fun formatLiters(liters: Double): String = String.format(Locale.US, "%.2f L", liters)
fun formatDec2(v: Double): String = String.format(Locale.US, "%.2f", v)

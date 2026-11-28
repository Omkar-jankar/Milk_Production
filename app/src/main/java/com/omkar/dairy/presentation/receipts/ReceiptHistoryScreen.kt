package com.omkar.dairy.presentation.receipts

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
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PersonSearch
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.omkar.dairy.domain.model.RateStatus
import com.omkar.dairy.domain.model.ReceiptRecord
import com.omkar.dairy.domain.model.ReceiptType
import com.omkar.dairy.domain.model.ShareChannel
import com.omkar.dairy.domain.rate.CollectionMoneyCalculator
import com.omkar.dairy.presentation.components.appString
import com.omkar.dairy.presentation.ledger.CustomerSelectorDialog
import com.omkar.dairy.presentation.ledger.DatePickerFieldRow
import com.omkar.dairy.presentation.ledger.LedgerIsoDatePickerDialog
import com.omkar.dairy.presentation.theme.OmkarColors
import com.omkar.dairy.utils.DateTimeFormatterUtil
import java.util.Calendar
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReceiptHistoryScreen(
    viewModel: ReceiptViewModel,
    onBack: () -> Unit,
    onOpenPdfPreview: (Long) -> Unit,
    onOpenMonthlyGenerator: () -> Unit,
    onOpenShareDraft: () -> Unit
) {
    val receipts by viewModel.filteredReceipts.collectAsStateWithLifecycle()
    val filter by viewModel.historyFilter.collectAsStateWithLifecycle()
    val customers by viewModel.allCustomers.collectAsStateWithLifecycle()
    val lang by viewModel.activeLanguage.collectAsStateWithLifecycle()

    var showCustomerPicker by remember { mutableStateOf(false) }
    var showMonthMenu by remember { mutableStateOf(false) }
    var showYearMenu by remember { mutableStateOf(false) }
    var showStartPicker by remember { mutableStateOf(false) }
    var showEndPicker by remember { mutableStateOf(false) }

    val selectedCustomer = remember(customers, filter.customerIdFilter) {
        customers.firstOrNull { it.customerId == filter.customerIdFilter }
    }
    val currentYear = remember { Calendar.getInstance().get(Calendar.YEAR) }
    val yearsList = remember(currentYear) { ((currentYear - 2)..(currentYear + 1)).toList() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(appString(R.string.title_receipt_history)) },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("receipt_history_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = appString(R.string.action_back)
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = onOpenMonthlyGenerator,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("receipt_history_monthly_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CalendarMonth,
                            contentDescription = appString(R.string.action_monthly_statement_pdf)
                        )
                    }
                    IconButton(
                        onClick = viewModel::resetHistoryFilters,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("receipt_history_reset_filters_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.RestartAlt,
                            contentDescription = appString(R.string.action_reset_filters)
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
        }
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
                    .widthIn(max = 680.dp)
                    .testTag("receipt_history_screen"),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Search Bar
                item {
                    OutlinedTextField(
                        value = filter.searchQuery,
                        onValueChange = viewModel::updateHistorySearch,
                        placeholder = { Text(appString(R.string.label_search_receipts)) },
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                        trailingIcon = {
                            if (filter.searchQuery.isNotEmpty()) {
                                IconButton(onClick = { viewModel.updateHistorySearch("") }) {
                                    Icon(Icons.Rounded.Close, contentDescription = appString(R.string.action_cancel))
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("receipt_history_search_input")
                    )
                }

                // Type Filter Chips
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = filter.typeFilter == null,
                            onClick = { viewModel.updateHistoryType(null) },
                            label = { Text(appString(R.string.receipt_type_all)) },
                            modifier = Modifier.testTag("receipt_filter_ALL")
                        )
                        ReceiptType.entries.forEach { type ->
                            FilterChip(
                                selected = filter.typeFilter == type,
                                onClick = { viewModel.updateHistoryType(type) },
                                label = { Text(receiptTypeLabel(type)) },
                                modifier = Modifier.testTag("receipt_filter_${type.name}")
                            )
                        }
                    }
                }

                // Customer, Month & Year Filters
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { showCustomerPicker = true },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.testTag("receipt_filter_customer_button")
                        ) {
                            Icon(Icons.Rounded.PersonSearch, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                selectedCustomer?.let { "${it.customerCode} • ${it.customerName}" }
                                    ?: appString(R.string.label_all_customers)
                            )
                        }
                        if (selectedCustomer != null) {
                            OutlinedButton(
                                onClick = { viewModel.updateHistoryCustomer(null) },
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text(appString(R.string.action_reset_filters))
                            }
                        }

                        Box {
                            OutlinedButton(
                                onClick = { showMonthMenu = true },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.testTag("receipt_filter_month_button")
                            ) {
                                Text(
                                    filter.monthFilter?.let { String.format(Locale.US, "%02d", it) }
                                        ?: appString(R.string.label_select_month)
                                )
                            }
                            DropdownMenu(
                                expanded = showMonthMenu,
                                onDismissRequest = { showMonthMenu = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text(appString(R.string.filter_all)) },
                                    onClick = {
                                        showMonthMenu = false
                                        viewModel.updateHistoryMonthYear(null, filter.yearFilter)
                                    }
                                )
                                (1..12).forEach { m ->
                                    DropdownMenuItem(
                                        text = { Text(monthDisplayName(m, lang.code)) },
                                        onClick = {
                                            showMonthMenu = false
                                            viewModel.updateHistoryMonthYear(m, filter.yearFilter)
                                        }
                                    )
                                }
                            }
                        }

                        Box {
                            OutlinedButton(
                                onClick = { showYearMenu = true },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.testTag("receipt_filter_year_button")
                            ) {
                                Text(filter.yearFilter?.toString() ?: appString(R.string.label_select_year))
                            }
                            DropdownMenu(
                                expanded = showYearMenu,
                                onDismissRequest = { showYearMenu = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text(appString(R.string.filter_all)) },
                                    onClick = {
                                        showYearMenu = false
                                        viewModel.updateHistoryMonthYear(filter.monthFilter, null)
                                    }
                                )
                                yearsList.forEach { yr ->
                                    DropdownMenuItem(
                                        text = { Text(yr.toString()) },
                                        onClick = {
                                            showYearMenu = false
                                            viewModel.updateHistoryMonthYear(filter.monthFilter, yr)
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                // Optional Date Range Strip
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        DatePickerFieldRow(
                            label = "From",
                            isoDate = filter.startDate.ifBlank { DateTimeFormatterUtil.todayIsoDate() },
                            onClick = { showStartPicker = true },
                            testTag = "receipt_filter_start_date",
                            modifier = Modifier.weight(1f)
                        )
                        DatePickerFieldRow(
                            label = "To",
                            isoDate = filter.endDate.ifBlank { DateTimeFormatterUtil.todayIsoDate() },
                            onClick = { showEndPicker = true },
                            testTag = "receipt_filter_end_date",
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                if (receipts.isEmpty()) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(20.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PictureAsPdf,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(36.dp)
                                )
                                Text(
                                    text = appString(R.string.receipt_empty_history),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                OutlinedButton(onClick = onOpenMonthlyGenerator) {
                                    Text(appString(R.string.action_monthly_statement_pdf))
                                }
                            }
                        }
                    }
                } else {
                    items(receipts, key = { it.receiptId }) { rec ->
                        ReceiptHistoryCard(
                            receipt = rec,
                            langCode = lang.code,
                            onPreviewClick = { onOpenPdfPreview(rec.receiptId) },
                            onShareClick = {
                                viewModel.prepareReceiptShareDraft(
                                    receiptId = rec.receiptId,
                                    channel = ShareChannel.WHATSAPP,
                                    onReady = onOpenShareDraft
                                )
                            }
                        )
                    }
                }

                item { Spacer(modifier = Modifier.height(24.dp)) }
            }
        }
    }

    if (showCustomerPicker) {
        CustomerSelectorDialog(
            customers = customers,
            onSelect = {
                viewModel.updateHistoryCustomer(it.customerId)
                showCustomerPicker = false
            },
            onDismiss = { showCustomerPicker = false }
        )
    }

    if (showStartPicker) {
        LedgerIsoDatePickerDialog(
            initialIsoDate = filter.startDate.ifBlank { DateTimeFormatterUtil.todayIsoDate() },
            onDateSelected = { picked ->
                viewModel.updateHistoryDateRange(picked, filter.endDate)
            },
            onDismiss = { showStartPicker = false }
        )
    }

    if (showEndPicker) {
        LedgerIsoDatePickerDialog(
            initialIsoDate = filter.endDate.ifBlank { DateTimeFormatterUtil.todayIsoDate() },
            onDateSelected = { picked ->
                viewModel.updateHistoryDateRange(filter.startDate, picked)
            },
            onDismiss = { showEndPicker = false }
        )
    }
}

@Composable
private fun ReceiptHistoryCard(
    receipt: ReceiptRecord,
    langCode: String,
    onPreviewClick: () -> Unit,
    onShareClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onPreviewClick)
            .testTag("receipt_card_${receipt.receiptId}")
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
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Text(
                        text = receipt.receiptNumber,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.ExtraBold
                        ),
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
                ReceiptStatusBadge(receipt.status)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = receiptTypeLabel(receipt.receiptType),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${receipt.customerCode} • ${receipt.customerName}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                val amtDisplay = when {
                    receipt.rateStatusSnapshot == RateStatus.PENDING &&
                        receipt.receiptType == ReceiptType.MILK_COLLECTION ->
                        appString(R.string.rate_status_pending)

                    receipt.amount != null ->
                        CollectionMoneyCalculator.formatCurrency(receipt.amount)

                    else -> "-"
                }
                Text(
                    text = amtDisplay,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.ExtraBold,
                    color = if (receipt.rateStatusSnapshot == RateStatus.PENDING) {
                        OmkarColors.WarningAmber
                    } else {
                        MaterialTheme.colorScheme.primary
                    }
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = DateTimeFormatterUtil.formatTimestamp(receipt.generatedAt, langCode),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = onShareClick,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.testTag("receipt_share_btn_${receipt.receiptId}")
                    ) {
                        Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(appString(R.string.action_share_summary))
                    }
                    Button(
                        onClick = onPreviewClick,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.testTag("receipt_preview_btn_${receipt.receiptId}")
                    ) {
                        Icon(Icons.Rounded.PictureAsPdf, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(appString(R.string.action_preview_pdf))
                    }
                }
            }
        }
    }
}

fun monthDisplayName(month: Int, languageCode: String): String {
    val mrMonths = listOf(
        "जानेवारी", "फेब्रुवारी", "मार्च", "एप्रिल", "मे", "जून",
        "जुलै", "ऑगस्ट", "सप्टेंबर", "ऑक्टोबर", "नोव्हेंबर", "डिसेंबर"
    )
    val enMonths = listOf(
        "January", "February", "March", "April", "May", "June",
        "July", "August", "September", "October", "November", "December"
    )
    val idx = (month - 1).coerceIn(0, 11)
    return if (languageCode == "mr") {
        "${String.format(Locale.US, "%02d", month)} • ${mrMonths[idx]}"
    } else {
        "${String.format(Locale.US, "%02d", month)} • ${enMonths[idx]}"
    }
}

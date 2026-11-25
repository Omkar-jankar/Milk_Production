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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.omkar.dairy.domain.model.CollectionMilkTypeFilter
import com.omkar.dairy.domain.model.CollectionRateStatusFilter
import com.omkar.dairy.domain.model.CollectionSessionFilter
import com.omkar.dairy.presentation.components.appString
import com.omkar.dairy.utils.DateTimeFormatterUtil

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CollectionFilterScreen(
    viewModel: MilkCollectionViewModel,
    onBack: () -> Unit,
    onApply: () -> Unit
) {
    val draft by viewModel.draftFilterQuery.collectAsStateWithLifecycle()
    val customers by viewModel.activeCustomers.collectAsStateWithLifecycle()

    var pickingStartDate by remember { mutableStateOf(false) }
    var pickingEndDate by remember { mutableStateOf(false) }
    var showCustomerSheet by remember { mutableStateOf(false) }

    val selectedCustomer = remember(customers, draft.customerIdFilter) {
        customers.firstOrNull { it.customerId == draft.customerIdFilter }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(appString(R.string.collection_filter_title)) },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("collection_filter_back_button")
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
            Surface(
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedButton(
                        onClick = viewModel::resetDraftFilters,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .testTag("filter_reset_button")
                    ) {
                        Text(appString(R.string.action_reset_filters))
                    }
                    Button(
                        onClick = {
                            viewModel.applyDraftFilters()
                            onApply()
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1.3f)
                            .height(50.dp)
                            .testTag("filter_apply_button")
                    ) {
                        Text(appString(R.string.action_apply_filters))
                    }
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
                    .widthIn(max = 580.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp)
                    .testTag("collection_filter_screen"),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Date Range Pickers
                Text(
                    text = appString(R.string.label_collection_date),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    FilterDateCard(
                        label = appString(R.string.label_start_date),
                        isoDate = draft.startDate,
                        onPick = { pickingStartDate = true },
                        onClear = { viewModel.updateDraftStartDate("") },
                        modifier = Modifier.weight(1f)
                    )
                    FilterDateCard(
                        label = appString(R.string.label_end_date),
                        isoDate = draft.endDate,
                        onPick = { pickingEndDate = true },
                        onClear = { viewModel.updateDraftEndDate("") },
                        modifier = Modifier.weight(1f)
                    )
                }

                // Session Filter
                Text(
                    text = appString(R.string.label_collection_session),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = draft.sessionFilter == CollectionSessionFilter.ALL,
                        onClick = { viewModel.updateDraftSession(CollectionSessionFilter.ALL) },
                        label = { Text(appString(R.string.session_all)) },
                        modifier = Modifier.weight(1f)
                    )
                    FilterChip(
                        selected = draft.sessionFilter == CollectionSessionFilter.MORNING,
                        onClick = { viewModel.updateDraftSession(CollectionSessionFilter.MORNING) },
                        label = { Text(appString(R.string.session_morning)) },
                        modifier = Modifier.weight(1f)
                    )
                    FilterChip(
                        selected = draft.sessionFilter == CollectionSessionFilter.EVENING,
                        onClick = { viewModel.updateDraftSession(CollectionSessionFilter.EVENING) },
                        label = { Text(appString(R.string.session_evening)) },
                        modifier = Modifier.weight(1f)
                    )
                }

                // Milk Type Filter
                Text(
                    text = appString(R.string.label_collection_milk_type),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = draft.milkTypeFilter == CollectionMilkTypeFilter.ALL,
                        onClick = { viewModel.updateDraftMilkType(CollectionMilkTypeFilter.ALL) },
                        label = { Text(appString(R.string.filter_all)) },
                        modifier = Modifier.weight(1f)
                    )
                    FilterChip(
                        selected = draft.milkTypeFilter == CollectionMilkTypeFilter.COW,
                        onClick = { viewModel.updateDraftMilkType(CollectionMilkTypeFilter.COW) },
                        label = { Text(appString(R.string.milk_type_cow)) },
                        modifier = Modifier.weight(1f)
                    )
                    FilterChip(
                        selected = draft.milkTypeFilter == CollectionMilkTypeFilter.BUFFALO,
                        onClick = { viewModel.updateDraftMilkType(CollectionMilkTypeFilter.BUFFALO) },
                        label = { Text(appString(R.string.milk_type_buffalo)) },
                        modifier = Modifier.weight(1f)
                    )
                }

                // Rate Status Filter
                Text(
                    text = appString(R.string.label_filter_rate_status),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = draft.rateStatusFilter == CollectionRateStatusFilter.ALL,
                        onClick = { viewModel.updateDraftRateStatus(CollectionRateStatusFilter.ALL) },
                        label = { Text(appString(R.string.filter_all)) },
                        modifier = Modifier.weight(1f)
                    )
                    FilterChip(
                        selected = draft.rateStatusFilter == CollectionRateStatusFilter.PENDING,
                        onClick = { viewModel.updateDraftRateStatus(CollectionRateStatusFilter.PENDING) },
                        label = { Text(appString(R.string.rate_status_pending)) },
                        modifier = Modifier.weight(1f)
                    )
                    FilterChip(
                        selected = draft.rateStatusFilter == CollectionRateStatusFilter.CALCULATED,
                        onClick = { viewModel.updateDraftRateStatus(CollectionRateStatusFilter.CALCULATED) },
                        label = { Text(appString(R.string.rate_status_calculated)) },
                        modifier = Modifier.weight(1f)
                    )
                }

                // Customer Filter
                Text(
                    text = appString(R.string.label_collection_customer),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .clickable { showCustomerSheet = true }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.Person, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text(
                                text = selectedCustomer?.let { "${it.customerCode} • ${it.customerName}" }
                                    ?: appString(R.string.label_all_customers),
                                style = MaterialTheme.typography.bodyLarge
                            )
                        }
                        if (draft.customerIdFilter != 0L) {
                            IconButton(onClick = { viewModel.updateDraftCustomerId(0L) }) {
                                Icon(Icons.Rounded.Clear, contentDescription = appString(R.string.action_reset_filters))
                            }
                        }
                    }
                }
            }
        }
    }

    if (pickingStartDate || pickingEndDate) {
        val datePickerState = rememberDatePickerState()
        DatePickerDialog(
            onDismissRequest = {
                pickingStartDate = false
                pickingEndDate = false
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        datePickerState.selectedDateMillis?.let { millis ->
                            val iso = DateTimeFormatterUtil.todayIsoDate(millis)
                            if (pickingStartDate) viewModel.updateDraftStartDate(iso)
                            if (pickingEndDate) viewModel.updateDraftEndDate(iso)
                        }
                        pickingStartDate = false
                        pickingEndDate = false
                    }
                ) { Text(appString(R.string.action_ok)) }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        pickingStartDate = false
                        pickingEndDate = false
                    }
                ) { Text(appString(R.string.action_cancel)) }
            }
        ) {
            DatePicker(state = datePickerState)
        }
    }

    if (showCustomerSheet) {
        ModalBottomSheet(onDismissRequest = { showCustomerSheet = false }) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(360.dp),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    OutlinedButton(
                        onClick = {
                            viewModel.updateDraftCustomerId(0L)
                            showCustomerSheet = false
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(appString(R.string.label_all_customers))
                    }
                }
                items(customers, key = { it.customerId }) { customer ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                viewModel.updateDraftCustomerId(customer.customerId)
                                showCustomerSheet = false
                            }
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                text = "${customer.customerCode} • ${customer.customerName}",
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "${customer.mobileNumber} • ${customer.village}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FilterDateCard(
    label: String,
    isoDate: String,
    onPick: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clickable(onClick = onPick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Rounded.CalendarMonth,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Column {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = if (isoDate.isNotBlank()) {
                            DateTimeFormatterUtil.formatIndianDate(isoDate)
                        } else {
                            appString(R.string.label_any_date)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
            if (isoDate.isNotBlank()) {
                IconButton(onClick = onClear) {
                    Icon(Icons.Rounded.Clear, contentDescription = appString(R.string.action_reset_filters))
                }
            }
        }
    }
}

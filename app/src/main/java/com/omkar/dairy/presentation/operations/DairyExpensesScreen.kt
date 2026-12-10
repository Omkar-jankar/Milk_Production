package com.omkar.dairy.presentation.operations

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.RequestQuote
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.omkar.dairy.domain.model.DairyExpense
import com.omkar.dairy.domain.model.ExpenseCategory
import com.omkar.dairy.domain.model.PaymentMode
import com.omkar.dairy.presentation.components.appString
import com.omkar.dairy.presentation.ledger.DatePickerFieldRow
import com.omkar.dairy.presentation.ledger.LedgerIsoDatePickerDialog
import com.omkar.dairy.presentation.ledger.LedgerMetricTile
import com.omkar.dairy.presentation.ledger.formatRupees
import com.omkar.dairy.presentation.ledger.paymentModeLabel
import com.omkar.dairy.presentation.theme.OmkarColors
import com.omkar.dairy.utils.DateTimeFormatterUtil
import java.math.BigDecimal

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DairyExpensesScreen(
    viewModel: OperationsViewModel,
    onBack: () -> Unit
) {
    val expenses by viewModel.dairyExpenses.collectAsStateWithLifecycle()
    val formState by viewModel.expenseForm.collectAsStateWithLifecycle()
    val snackbarRes by viewModel.snackbarRes.collectAsStateWithLifecycle()

    var showForm by remember { mutableStateOf(false) }
    var categoryFilter by remember { mutableStateOf<ExpenseCategory?>(null) }
    var pendingDeleteId by remember { mutableStateOf<Long?>(null) }
    var showDatePicker by remember { mutableStateOf(false) }

    val snackbarHostState = remember { SnackbarHostState() }
    val snackText = snackbarRes?.let { appString(it) }
    LaunchedEffect(snackText) {
        if (snackText != null) {
            snackbarHostState.showSnackbar(snackText)
            viewModel.consumeSnackbar()
        }
    }

    val formErrorText = formState.errorRes?.let { appString(it) }
    LaunchedEffect(formErrorText) {
        if (formErrorText != null && showForm) {
            snackbarHostState.showSnackbar(formErrorText)
        }
    }

    BackHandler(enabled = showForm) {
        showForm = false
    }

    val filteredExpenses = remember(expenses, categoryFilter) {
        if (categoryFilter == null) expenses else expenses.filter { it.category == categoryFilter }
    }

    val currentMonthPrefix = remember {
        DateTimeFormatterUtil.todayIsoDate().take(7)
    }
    val totalExpenses = remember(expenses) {
        expenses.fold(BigDecimal.ZERO) { acc, item -> acc.add(item.amount) }
    }
    val thisMonthExpenses = remember(expenses, currentMonthPrefix) {
        expenses.filter { it.expenseDate.startsWith(currentMonthPrefix) }
            .fold(BigDecimal.ZERO) { acc, item -> acc.add(item.amount) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        if (showForm) appString(R.string.expenses_add_title)
                        else appString(R.string.expenses_title)
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = {
                            if (showForm) showForm = false else onBack()
                        },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("expenses_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = appString(R.string.action_back)
                        )
                    }
                },
                actions = {
                    if (!showForm) {
                        IconButton(
                            onClick = {
                                viewModel.resetExpenseForm()
                                showForm = true
                            },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("expenses_top_add_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = appString(R.string.expenses_add_title)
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
        floatingActionButton = {
            if (!showForm) {
                FloatingActionButton(
                    onClick = {
                        viewModel.resetExpenseForm()
                        showForm = true
                    },
                    modifier = Modifier.testTag("expenses_add_fab")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = appString(R.string.expenses_add_title)
                    )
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
            if (showForm) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 640.dp)
                        .testTag("expenses_entry_form"),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item {
                        DatePickerFieldRow(
                            label = appString(R.string.slip_col_date),
                            isoDate = formState.expenseDate,
                            onClick = { showDatePicker = true },
                            testTag = "expenses_date_button"
                        )
                    }

                    item {
                        Text(
                            text = appString(R.string.expenses_category_label),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            ExpenseCategory.entries.forEach { cat ->
                                FilterChip(
                                    selected = formState.category == cat,
                                    onClick = { viewModel.updateExpenseCategory(cat) },
                                    label = { Text(expenseCategoryLabel(cat)) }
                                )
                            }
                        }
                    }

                    item {
                        OutlinedTextField(
                            value = formState.title,
                            onValueChange = viewModel::updateExpenseTitle,
                            label = { Text(appString(R.string.expenses_title_label)) },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("expenses_title_input")
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        OutlinedTextField(
                            value = formState.amountInput,
                            onValueChange = viewModel::updateExpenseAmount,
                            label = { Text(appString(R.string.expenses_amount_label)) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("expenses_amount_input")
                        )
                    }

                    item {
                        Text(
                            text = appString(R.string.payment_mode_label),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            PaymentMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = formState.paymentMode == mode,
                                    onClick = { viewModel.updateExpensePaymentMode(mode) },
                                    label = { Text(paymentModeLabel(mode)) }
                                )
                            }
                        }
                    }

                    item {
                        OutlinedTextField(
                            value = formState.paidTo,
                            onValueChange = viewModel::updateExpensePaidTo,
                            label = { Text(appString(R.string.expenses_paid_to_optional)) },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        OutlinedTextField(
                            value = formState.remarks,
                            onValueChange = viewModel::updateExpenseRemarks,
                            label = { Text(appString(R.string.label_remarks_optional)) },
                            maxLines = 2,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    item {
                        formErrorText?.let { msg ->
                            Text(
                                text = msg,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(bottom = 6.dp)
                            )
                        }
                        Button(
                            onClick = {
                                viewModel.submitDairyExpense { showForm = false }
                            },
                            enabled = !formState.isSaving,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .minimumInteractiveComponentSize()
                                .testTag("expenses_save_button")
                        ) {
                            if (formState.isSaving) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = Color.White
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                            }
                            Text(appString(R.string.action_save))
                        }
                        Spacer(modifier = Modifier.height(20.dp))
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 640.dp)
                        .testTag("expenses_list_screen"),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            LedgerMetricTile(
                                label = appString(R.string.expenses_summary_total),
                                value = formatRupees(totalExpenses),
                                accentColor = OmkarColors.ErrorRed,
                                modifier = Modifier.weight(1f)
                            )
                            LedgerMetricTile(
                                label = appString(R.string.expenses_summary_month),
                                value = formatRupees(thisMonthExpenses),
                                accentColor = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.weight(1f)
                            )
                            LedgerMetricTile(
                                label = appString(R.string.expenses_summary_count),
                                value = expenses.size.toString(),
                                accentColor = OmkarColors.NavyInk,
                                modifier = Modifier.weight(0.75f)
                            )
                        }
                    }

                    item {
                        Button(
                            onClick = {
                                viewModel.resetExpenseForm()
                                showForm = true
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .minimumInteractiveComponentSize()
                                .testTag("expenses_open_form_button")
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(appString(R.string.expenses_add_title))
                        }
                    }

                    item {
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            FilterChip(
                                selected = categoryFilter == null,
                                onClick = { categoryFilter = null },
                                label = { Text(appString(R.string.expenses_cat_all)) }
                            )
                            ExpenseCategory.entries.forEach { cat ->
                                FilterChip(
                                    selected = categoryFilter == cat,
                                    onClick = { categoryFilter = cat },
                                    label = { Text(expenseCategoryLabel(cat)) }
                                )
                            }
                        }
                    }

                    if (filteredExpenses.isEmpty()) {
                        item {
                            Card(
                                shape = RoundedCornerShape(16.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(24.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.RequestQuote,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(40.dp)
                                    )
                                    Text(
                                        text = appString(R.string.expenses_empty),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }
                        }
                    } else {
                        items(filteredExpenses, key = { it.expenseId }) { expense ->
                            DairyExpenseCard(
                                expense = expense,
                                onDelete = { pendingDeleteId = expense.expenseId }
                            )
                        }
                    }

                    item { Spacer(modifier = Modifier.height(64.dp)) }
                }
            }
        }
    }

    if (showDatePicker) {
        LedgerIsoDatePickerDialog(
            initialIsoDate = formState.expenseDate,
            onDateSelected = viewModel::updateExpenseDate,
            onDismiss = { showDatePicker = false }
        )
    }

    pendingDeleteId?.let { id ->
        AlertDialog(
            onDismissRequest = { pendingDeleteId = null },
            title = { Text(appString(R.string.confirm_delete_entry_title)) },
            text = { Text(appString(R.string.confirm_delete_entry_msg)) },
            confirmButton = {
                Button(onClick = {
                    viewModel.deleteDairyExpense(id)
                    pendingDeleteId = null
                }) {
                    Text(appString(R.string.action_delete_entry))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteId = null }) {
                    Text(appString(R.string.action_cancel))
                }
            }
        )
    }
}

@Composable
private fun DairyExpenseCard(
    expense: DairyExpense,
    onDelete: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("expense_card_${expense.expenseId}")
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
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Text(
                        text = expenseCategoryLabel(expense.category),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
                Text(
                    text = DateTimeFormatterUtil.formatIndianDate(expense.expenseDate),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = expense.title,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    val meta = buildList {
                        add(paymentModeLabel(expense.paymentMode))
                        expense.paidTo?.let { add(it) }
                        expense.remarks?.let { add(it) }
                    }.joinToString(" • ")
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = formatRupees(expense.amount),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.ExtraBold,
                    color = OmkarColors.ErrorRed
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("expense_delete_${expense.expenseId}")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = appString(R.string.action_delete_entry),
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }
}

@Composable
private fun expenseCategoryLabel(category: ExpenseCategory): String = when (category) {
    ExpenseCategory.ANIMAL_FEED_PURCHASE -> appString(R.string.p14_exp_cat_feed_purchase)
    ExpenseCategory.SALARY -> appString(R.string.expenses_cat_salary)
    ExpenseCategory.ELECTRICITY -> appString(R.string.expenses_cat_electricity)
    ExpenseCategory.RENT -> appString(R.string.expenses_cat_rent)
    ExpenseCategory.VEHICLE_DIESEL -> appString(R.string.p14_exp_cat_vehicle_diesel)
    ExpenseCategory.VEHICLE_MAINTENANCE -> appString(R.string.p14_exp_cat_vehicle_maint)
    ExpenseCategory.MILK_TRANSPORTATION -> appString(R.string.p14_exp_cat_milk_transport)
    ExpenseCategory.TRANSPORT -> appString(R.string.expenses_cat_transport)
    ExpenseCategory.MAINTENANCE -> appString(R.string.expenses_cat_maintenance)
    ExpenseCategory.EQUIPMENT -> appString(R.string.expenses_cat_equipment)
    ExpenseCategory.PACKAGING_EXPENSES -> appString(R.string.p14_exp_cat_packaging)
    ExpenseCategory.MEDICAL_VETERINARY -> appString(R.string.p14_exp_cat_medical_vet)
    ExpenseCategory.OTHER -> appString(R.string.expenses_cat_other)
    ExpenseCategory.CUSTOM -> appString(R.string.p14_exp_cat_custom)
}

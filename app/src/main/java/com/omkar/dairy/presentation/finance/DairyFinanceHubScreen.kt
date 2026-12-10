package com.omkar.dairy.presentation.finance

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.omkar.dairy.domain.usecase.AttachmentValidationResult
import com.omkar.dairy.domain.usecase.SecurityInputValidator
import com.omkar.dairy.domain.model.CustomExpenseCategory
import com.omkar.dairy.domain.model.DairyExpense
import com.omkar.dairy.domain.model.DairyIncome
import com.omkar.dairy.domain.model.ExpenseCategory
import com.omkar.dairy.domain.model.ExpenseCreateUpdateInput
import com.omkar.dairy.domain.model.ExpensePaymentStatus
import com.omkar.dairy.domain.model.IncomeCategory
import com.omkar.dairy.domain.model.IncomeCreateUpdateInput
import com.omkar.dairy.domain.model.PaymentMode
import com.omkar.dairy.presentation.components.appString
import com.omkar.dairy.presentation.ledger.DatePickerFieldRow
import com.omkar.dairy.presentation.ledger.LedgerIsoDatePickerDialog
import com.omkar.dairy.presentation.ledger.paymentModeLabel
import com.omkar.dairy.presentation.theme.OmkarColors
import com.omkar.dairy.utils.DateTimeFormatterUtil
import java.math.BigDecimal

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DairyFinanceHubScreen(
    viewModel: DairyFinanceViewModel,
    initialTab: Int = 0,
    onBack: () -> Unit
) {
    LaunchedEffect(initialTab) {
        if (initialTab in 0..5) viewModel.selectTab(initialTab)
    }

    val selectedTab by viewModel.selectedTab.collectAsStateWithLifecycle()
    val expenses by viewModel.filteredExpenses.collectAsStateWithLifecycle()
    val deletedExpenses by viewModel.deletedExpenses.collectAsStateWithLifecycle()
    val expenseFilter by viewModel.expenseFilter.collectAsStateWithLifecycle()
    val customCategories by viewModel.customCategories.collectAsStateWithLifecycle()
    val manualIncomes by viewModel.filteredManualIncomes.collectAsStateWithLifecycle()
    val deletedIncomes by viewModel.deletedIncomes.collectAsStateWithLifecycle()
    val integratedIncomeLines by viewModel.integratedIncomeLines.collectAsStateWithLifecycle()
    val incomeFilter by viewModel.incomeFilter.collectAsStateWithLifecycle()
    val plStatement by viewModel.profitLossStatement.collectAsStateWithLifecycle()
    val plFilter by viewModel.plFilter.collectAsStateWithLifecycle()
    val reportFilter by viewModel.reportFilter.collectAsStateWithLifecycle()
    val reportData by viewModel.reportData.collectAsStateWithLifecycle()
    val exportedFiles by viewModel.exportedFiles.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()
    val snackbarRes by viewModel.snackbarRes.collectAsStateWithLifecycle()

    var showExpenseDialog by remember { mutableStateOf(false) }
    var editingExpense by remember { mutableStateOf<DairyExpense?>(null) }
    var showCategoryDialog by remember { mutableStateOf(false) }
    var showIncomeDialog by remember { mutableStateOf(false) }
    var editingIncome by remember { mutableStateOf<DairyIncome?>(null) }
    var deleteExpenseTarget by remember { mutableStateOf<DairyExpense?>(null) }
    var deleteIncomeTarget by remember { mutableStateOf<DairyIncome?>(null) }

    val snackbarHostState = remember { SnackbarHostState() }
    val snackbarText = snackbarRes?.let { appString(it) }
    LaunchedEffect(snackbarText) {
        if (snackbarText != null) {
            snackbarHostState.showSnackbar(snackbarText)
            viewModel.consumeSnackbar()
        }
    }

    BackHandler(enabled = selectedTab != 0) {
        viewModel.selectTab(0)
    }

    val tabTitles = listOf(
        appString(R.string.p14_tab_expenses),
        appString(R.string.p14_tab_categories),
        appString(R.string.p14_tab_income),
        appString(R.string.p14_tab_profit_loss),
        appString(R.string.p14_tab_reports),
        appString(R.string.p14_tab_trash)
    )

    Scaffold(
        containerColor = OmkarColors.PureWhite,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = appString(R.string.p14_finance_hub_title),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = OmkarColors.NavyInk
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("p14_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = appString(R.string.action_back),
                            tint = OmkarColors.NavyInk
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = OmkarColors.PureWhite)
            )
        },
        floatingActionButton = {
            when (selectedTab) {
                0 -> FloatingActionButton(
                    onClick = {
                        editingExpense = null
                        showExpenseDialog = true
                    },
                    containerColor = OmkarColors.TealPrimary,
                    contentColor = OmkarColors.PureWhite,
                    modifier = Modifier.testTag("p14_fab_add_expense")
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = appString(R.string.p14_add_expense))
                }
                2 -> FloatingActionButton(
                    onClick = {
                        editingIncome = null
                        showIncomeDialog = true
                    },
                    containerColor = OmkarColors.TealPrimary,
                    contentColor = OmkarColors.PureWhite,
                    modifier = Modifier.testTag("p14_fab_add_income")
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = appString(R.string.p14_add_income))
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 760.dp)
                    .testTag("p14_finance_hub_screen")
            ) {
                if (isBusy) {
                    LinearProgressIndicator(
                        color = OmkarColors.TealPrimary,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                ScrollableTabRow(
                    selectedTabIndex = selectedTab,
                    containerColor = OmkarColors.PureWhite,
                    contentColor = OmkarColors.TealPrimary,
                    edgePadding = 12.dp
                ) {
                    tabTitles.forEachIndexed { idx, title ->
                        Tab(
                            selected = selectedTab == idx,
                            onClick = { viewModel.selectTab(idx) },
                            text = { Text(title, fontWeight = if (selectedTab == idx) FontWeight.Bold else FontWeight.Normal) },
                            modifier = Modifier.testTag("p14_tab_$idx")
                        )
                    }
                }

                when (selectedTab) {
                    0 -> FinanceExpensesTab(
                        expenses = expenses,
                        filter = expenseFilter,
                        onSearchChange = { q -> viewModel.updateExpenseFilter { it.copy(searchQuery = q) } },
                        onSelectPreset = viewModel::selectExpensePreset,
                        onCategoryFilter = { c -> viewModel.updateExpenseFilter { it.copy(category = c) } },
                        onStatusFilter = { st -> viewModel.updateExpenseFilter { it.copy(paymentStatus = st) } },
                        onEditExpense = {
                            editingExpense = it
                            showExpenseDialog = true
                        },
                        onMarkPaid = { exp -> viewModel.markExpensePaid(exp.expenseId, exp.paymentMode) },
                        onSoftDelete = { exp -> deleteExpenseTarget = exp }
                    )
                    1 -> FinanceCategoriesTab(
                        customCategories = customCategories,
                        onAddCategory = { showCategoryDialog = true },
                        onDeactivateCategory = viewModel::deactivateCustomCategory
                    )
                    2 -> FinanceIncomesTab(
                        manualIncomes = manualIncomes,
                        integratedLines = integratedIncomeLines,
                        filter = incomeFilter,
                        onSearchChange = { q -> viewModel.updateIncomeFilter { it.copy(searchQuery = q) } },
                        onSelectPreset = viewModel::selectIncomePreset,
                        onEditIncome = {
                            editingIncome = it
                            showIncomeDialog = true
                        },
                        onReverseIncome = { inc -> viewModel.reverseIncome(inc.incomeId) },
                        onSoftDeleteIncome = { inc -> deleteIncomeTarget = inc }
                    )
                    3 -> FinanceProfitLossTab(
                        statement = plStatement,
                        filter = plFilter,
                        onSelectMode = viewModel::selectProfitLossMode
                    )
                    4 -> FinanceReportsTab(
                        filter = reportFilter,
                        reportData = reportData,
                        exportedFiles = exportedFiles,
                        isBusy = isBusy,
                        onUpdateFilter = viewModel::updateReportFilter,
                        onRefresh = viewModel::refreshReport,
                        onExportPdfAndCsv = viewModel::exportReportPdfAndCsv,
                        onDismissExportPreview = viewModel::dismissExportPreview,
                        onSaveFileToUri = viewModel::copyFileToUri
                    )
                    5 -> FinanceTrashTab(
                        deletedExpenses = deletedExpenses,
                        deletedIncomes = deletedIncomes,
                        onRestoreExpense = viewModel::restoreExpense,
                        onRestoreIncome = viewModel::restoreIncome
                    )
                }
            }
        }
    }

    if (showExpenseDialog) {
        ExpenseFormDialog(
            initial = editingExpense,
            customCategories = customCategories,
            onDismiss = { showExpenseDialog = false },
            onSave = { input ->
                viewModel.saveExpense(editingExpense?.expenseId, input) {
                    showExpenseDialog = false
                }
            }
        )
    }

    if (showIncomeDialog) {
        IncomeFormDialog(
            initial = editingIncome,
            onDismiss = { showIncomeDialog = false },
            onSave = { input ->
                viewModel.saveIncome(editingIncome?.incomeId, input) {
                    showIncomeDialog = false
                }
            }
        )
    }

    if (showCategoryDialog) {
        CustomCategoryDialog(
            onDismiss = { showCategoryDialog = false },
            onSave = { name, desc ->
                viewModel.saveCustomCategory(name, desc) {
                    showCategoryDialog = false
                }
            }
        )
    }

    deleteExpenseTarget?.let { target ->
        SoftDeleteReasonDialog(
            title = target.title,
            onDismiss = { deleteExpenseTarget = null },
            onConfirm = { reason ->
                viewModel.softDeleteExpense(target.expenseId, reason)
                deleteExpenseTarget = null
            }
        )
    }

    deleteIncomeTarget?.let { target ->
        SoftDeleteReasonDialog(
            title = target.incomeTitle,
            onDismiss = { deleteIncomeTarget = null },
            onConfirm = { reason ->
                viewModel.softDeleteIncome(target.incomeId, reason)
                deleteIncomeTarget = null
            }
        )
    }
}

@Composable
private fun ExpenseFormDialog(
    initial: DairyExpense?,
    customCategories: List<CustomExpenseCategory>,
    onDismiss: () -> Unit,
    onSave: (ExpenseCreateUpdateInput) -> Unit
) {
    var title by remember(initial) { mutableStateOf(initial?.title.orEmpty()) }
    var amountText by remember(initial) { mutableStateOf(initial?.amount?.toPlainString().orEmpty()) }
    var dateIso by remember(initial) { mutableStateOf(initial?.expenseDate ?: DateTimeFormatterUtil.todayIsoDate()) }
    var category by remember(initial) { mutableStateOf(initial?.category ?: ExpenseCategory.ANIMAL_FEED_PURCHASE) }
    var selectedCustomCatId by remember(initial) { mutableStateOf(initial?.customCategoryId) }
    var selectedCustomCatName by remember(initial) { mutableStateOf(initial?.customCategoryName) }
    var mode by remember(initial) { mutableStateOf(initial?.paymentMode ?: PaymentMode.CASH) }
    var status by remember(initial) { mutableStateOf(initial?.paymentStatus ?: ExpensePaymentStatus.PAID) }
    var paidTo by remember(initial) { mutableStateOf(initial?.paidTo.orEmpty()) }
    var notes by remember(initial) { mutableStateOf(initial?.remarks.orEmpty()) }
    val context = LocalContext.current
    var attachmentUri by remember(initial) { mutableStateOf(initial?.receiptAttachmentUri) }
    var attachmentError by remember { mutableStateOf<String?>(null) }
    var showDatePicker by remember { mutableStateOf(false) }

    val attachLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            when (val res = SecurityInputValidator.validateReceiptUri(context, uri)) {
                is AttachmentValidationResult.Valid -> {
                    attachmentUri = uri.toString()
                    attachmentError = null
                }
                is AttachmentValidationResult.Invalid -> {
                    attachmentError = res.reason
                }
            }
        }
    }

    if (showDatePicker) {
        LedgerIsoDatePickerDialog(
            initialIsoDate = dateIso,
            onDateSelected = { dateIso = it },
            onDismiss = { showDatePicker = false }
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(appString(if (initial == null) R.string.p14_add_expense else R.string.p14_edit_expense)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text(appString(R.string.p14_label_title)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("p14_exp_title_input")
                )
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it },
                    label = { Text(appString(R.string.p14_label_amount)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("p14_exp_amount_input")
                )
                DatePickerFieldRow(
                    label = appString(R.string.p13_label_date),
                    isoDate = dateIso,
                    onClick = { showDatePicker = true },
                    testTag = "p14_exp_date_btn"
                )
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ExpenseCategory.builtInCategories.forEach { cat ->
                        FilterChip(
                            selected = category == cat,
                            onClick = {
                                category = cat
                                selectedCustomCatId = null
                                selectedCustomCatName = null
                            },
                            label = { Text(financeExpenseCategoryEnumLabel(cat)) }
                        )
                    }
                    customCategories.forEach { cc ->
                        FilterChip(
                            selected = category == ExpenseCategory.CUSTOM && selectedCustomCatId == cc.categoryId,
                            onClick = {
                                category = ExpenseCategory.CUSTOM
                                selectedCustomCatId = cc.categoryId
                                selectedCustomCatName = cc.categoryName
                            },
                            label = { Text(cc.categoryName) }
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ExpensePaymentStatus.entries.forEach { st ->
                        FilterChip(
                            selected = status == st,
                            onClick = { status = st },
                            label = { Text(financeExpenseStatusLabel(st)) }
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    PaymentMode.entries.forEach { pm ->
                        FilterChip(
                            selected = mode == pm,
                            onClick = { mode = pm },
                            label = { Text(paymentModeLabel(pm)) }
                        )
                    }
                }
                OutlinedTextField(
                    value = paidTo,
                    onValueChange = { paidTo = it },
                    label = { Text(appString(R.string.p14_label_vendor_paid_to)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text(appString(R.string.p14_label_notes)) },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedButton(
                    onClick = {
                        attachLauncher.launch(arrayOf("image/jpeg", "image/png", "image/webp", "application/pdf"))
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.AttachFile, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        appString(if (attachmentUri.isNullOrBlank()) R.string.p14_attach_receipt else R.string.p14_receipt_attached)
                    )
                }
                if (!attachmentError.isNullOrBlank()) {
                    Text(
                        text = attachmentError!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val amt = amountText.trim().toBigDecimalOrNull() ?: BigDecimal.ZERO
                    onSave(
                        ExpenseCreateUpdateInput(
                            expenseTitle = title,
                            category = category,
                            customCategoryId = selectedCustomCatId,
                            customCategoryName = selectedCustomCatName,
                            amount = amt,
                            expenseDate = dateIso,
                            paymentMode = mode,
                            paidTo = paidTo.ifBlank { null },
                            remarks = notes.ifBlank { null },
                            receiptAttachmentUri = attachmentUri,
                            paymentStatus = status
                        )
                    )
                },
                modifier = Modifier.testTag("p14_exp_save_btn")
            ) {
                Text(appString(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(appString(R.string.action_cancel)) }
        }
    )
}

@Composable
private fun IncomeFormDialog(
    initial: DairyIncome?,
    onDismiss: () -> Unit,
    onSave: (IncomeCreateUpdateInput) -> Unit
) {
    var title by remember(initial) { mutableStateOf(initial?.incomeTitle.orEmpty()) }
    var amountText by remember(initial) { mutableStateOf(initial?.amount?.toPlainString().orEmpty()) }
    var dateIso by remember(initial) { mutableStateOf(initial?.incomeDate ?: DateTimeFormatterUtil.todayIsoDate()) }
    var category by remember(initial) { mutableStateOf(initial?.incomeCategory ?: IncomeCategory.OTHER_DAIRY_INCOME) }
    var mode by remember(initial) { mutableStateOf(initial?.paymentMode ?: PaymentMode.CASH) }
    var receivedFrom by remember(initial) { mutableStateOf(initial?.receivedFrom.orEmpty()) }
    var refNum by remember(initial) { mutableStateOf(initial?.referenceNumber.orEmpty()) }
    var description by remember(initial) { mutableStateOf(initial?.description.orEmpty()) }
    val context = LocalContext.current
    var attachmentUri by remember(initial) { mutableStateOf(initial?.receiptAttachmentUri) }
    var attachmentError by remember { mutableStateOf<String?>(null) }
    var showDatePicker by remember { mutableStateOf(false) }

    val attachLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            when (val res = SecurityInputValidator.validateReceiptUri(context, uri)) {
                is AttachmentValidationResult.Valid -> {
                    attachmentUri = uri.toString()
                    attachmentError = null
                }
                is AttachmentValidationResult.Invalid -> {
                    attachmentError = res.reason
                }
            }
        }
    }

    if (showDatePicker) {
        LedgerIsoDatePickerDialog(
            initialIsoDate = dateIso,
            onDateSelected = { dateIso = it },
            onDismiss = { showDatePicker = false }
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(appString(if (initial == null) R.string.p14_add_income else R.string.p14_edit_income)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text(appString(R.string.p14_label_title)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("p14_inc_title_input")
                )
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it },
                    label = { Text(appString(R.string.p14_label_amount)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("p14_inc_amount_input")
                )
                DatePickerFieldRow(
                    label = appString(R.string.p13_label_date),
                    isoDate = dateIso,
                    onClick = { showDatePicker = true },
                    testTag = "p14_inc_date_btn"
                )
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    IncomeCategory.entries.forEach { cat ->
                        FilterChip(
                            selected = category == cat,
                            onClick = { category = cat },
                            label = { Text(financeIncomeCategoryLabel(cat)) }
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    PaymentMode.entries.forEach { pm ->
                        FilterChip(
                            selected = mode == pm,
                            onClick = { mode = pm },
                            label = { Text(paymentModeLabel(pm)) }
                        )
                    }
                }
                OutlinedTextField(
                    value = receivedFrom,
                    onValueChange = { receivedFrom = it },
                    label = { Text(appString(R.string.p14_label_received_from)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = refNum,
                    onValueChange = { refNum = it },
                    label = { Text(appString(R.string.p14_label_ref_number)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text(appString(R.string.p14_label_notes)) },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedButton(
                    onClick = {
                        attachLauncher.launch(arrayOf("image/jpeg", "image/png", "image/webp", "application/pdf"))
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.AttachFile, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        appString(if (attachmentUri.isNullOrBlank()) R.string.p14_attach_receipt else R.string.p14_receipt_attached)
                    )
                }
                if (!attachmentError.isNullOrBlank()) {
                    Text(
                        text = attachmentError!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val amt = amountText.trim().toBigDecimalOrNull() ?: BigDecimal.ZERO
                    onSave(
                        IncomeCreateUpdateInput(
                            incomeTitle = title,
                            incomeCategory = category,
                            amount = amt,
                            incomeDate = dateIso,
                            paymentMode = mode,
                            receivedFrom = receivedFrom.ifBlank { null },
                            description = description.ifBlank { null },
                            referenceNumber = refNum.ifBlank { null },
                            receiptAttachmentUri = attachmentUri
                        )
                    )
                },
                modifier = Modifier.testTag("p14_inc_save_btn")
            ) {
                Text(appString(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(appString(R.string.action_cancel)) }
        }
    )
}

@Composable
private fun CustomCategoryDialog(
    onDismiss: () -> Unit,
    onSave: (String, String?) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var desc by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(appString(R.string.p14_add_custom_cat)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(appString(R.string.p14_custom_cat_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("p14_cat_name_input")
                )
                OutlinedTextField(
                    value = desc,
                    onValueChange = { desc = it },
                    label = { Text(appString(R.string.p14_custom_cat_desc)) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(name, desc.ifBlank { null }) },
                modifier = Modifier.testTag("p14_cat_save_btn")
            ) {
                Text(appString(R.string.p14_save_cat))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(appString(R.string.action_cancel)) } }
    )
}

@Composable
private fun SoftDeleteReasonDialog(
    title: String,
    onDismiss: () -> Unit,
    onConfirm: (String?) -> Unit
) {
    var reason by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(appString(R.string.p14_soft_delete_confirm))
                OutlinedTextField(
                    value = reason,
                    onValueChange = { reason = it },
                    label = { Text(appString(R.string.p14_reason_optional)) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(onClick = { onConfirm(reason.ifBlank { null }) }) {
                Text(appString(R.string.action_delete_entry))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(appString(R.string.action_cancel)) } }
    )
}

package com.omkar.dairy.presentation.finance

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.RestoreFromTrash
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Undo
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.omkar.dairy.domain.model.CustomExpenseCategory
import com.omkar.dairy.domain.model.DairyExpense
import com.omkar.dairy.domain.model.DairyIncome
import com.omkar.dairy.domain.model.ExpenseCategory
import com.omkar.dairy.domain.model.ExpensePaymentStatus
import com.omkar.dairy.domain.model.FinanceDatePreset
import com.omkar.dairy.domain.model.FinanceTransactionStatus
import com.omkar.dairy.domain.model.IncomeCategory
import com.omkar.dairy.domain.model.IncomeLineSummary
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FinanceExpensesTab(
    expenses: List<DairyExpense>,
    filter: ExpenseFilterUiState,
    onSearchChange: (String) -> Unit,
    onSelectPreset: (FinanceDatePreset, String, String) -> Unit,
    onCategoryFilter: (ExpenseCategory?) -> Unit,
    onStatusFilter: (ExpensePaymentStatus?) -> Unit,
    onEditExpense: (DairyExpense) -> Unit,
    onMarkPaid: (DairyExpense) -> Unit,
    onSoftDelete: (DairyExpense) -> Unit
) {
    var pickStart by remember { mutableStateOf(false) }
    var pickEnd by remember { mutableStateOf(false) }

    if (pickStart) {
        LedgerIsoDatePickerDialog(
            initialIsoDate = filter.startDate,
            onDateSelected = { onSelectPreset(FinanceDatePreset.CUSTOM, it, filter.endDate) },
            onDismiss = { pickStart = false }
        )
    }
    if (pickEnd) {
        LedgerIsoDatePickerDialog(
            initialIsoDate = filter.endDate,
            onDateSelected = { onSelectPreset(FinanceDatePreset.CUSTOM, filter.startDate, it) },
            onDismiss = { pickEnd = false }
        )
    }

    val totalAmt = remember(expenses) { expenses.fold(BigDecimal.ZERO) { a, e -> a.add(e.amount) } }
    val pendingAmt = remember(expenses) {
        expenses.filter { it.paymentStatus == ExpensePaymentStatus.PENDING }.fold(BigDecimal.ZERO) { a, e -> a.add(e.amount) }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("p14_expenses_list"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LedgerMetricTile(
                    label = appString(R.string.p14_pl_total_exp),
                    value = formatRupees(totalAmt),
                    accentColor = OmkarColors.NavyInk,
                    containerColor = OmkarColors.MintSurface,
                    modifier = Modifier.weight(1f)
                )
                LedgerMetricTile(
                    label = appString(R.string.p14_pl_pending_exp),
                    value = formatRupees(pendingAmt),
                    accentColor = OmkarColors.WarningAmber,
                    containerColor = OmkarColors.WarningBg,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        item {
            OutlinedTextField(
                value = filter.searchQuery,
                onValueChange = onSearchChange,
                placeholder = { Text(appString(R.string.p14_search_hint)) },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = {
                    if (filter.searchQuery.isNotEmpty()) {
                        IconButton(onClick = { onSearchChange("") }) {
                            Icon(Icons.Rounded.Clear, contentDescription = appString(R.string.action_cancel))
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("p14_exp_search_input")
            )
        }

        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(
                    FinanceDatePreset.TODAY,
                    FinanceDatePreset.THIS_MONTH,
                    FinanceDatePreset.PREVIOUS_MONTH,
                    FinanceDatePreset.THIS_YEAR,
                    FinanceDatePreset.ALL,
                    FinanceDatePreset.CUSTOM
                ).forEach { preset ->
                    FilterChip(
                        selected = filter.preset == preset,
                        onClick = { onSelectPreset(preset, filter.startDate, filter.endDate) },
                        label = { Text(financeDatePresetLabel(preset)) }
                    )
                }
            }
            if (filter.preset == FinanceDatePreset.CUSTOM) {
                Spacer(modifier = Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DatePickerFieldRow(
                        label = appString(R.string.p13_label_from_date),
                        isoDate = filter.startDate,
                        onClick = { pickStart = true },
                        testTag = "p14_exp_start_date",
                        modifier = Modifier.weight(1f)
                    )
                    DatePickerFieldRow(
                        label = appString(R.string.p13_label_to_date),
                        isoDate = filter.endDate,
                        onClick = { pickEnd = true },
                        testTag = "p14_exp_end_date",
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FilterChip(
                    selected = filter.paymentStatus == null,
                    onClick = { onStatusFilter(null) },
                    label = { Text(appString(R.string.p14_filter_all_statuses)) }
                )
                ExpensePaymentStatus.entries.forEach { st ->
                    FilterChip(
                        selected = filter.paymentStatus == st,
                        onClick = { onStatusFilter(st) },
                        label = { Text(financeExpenseStatusLabel(st)) }
                    )
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FilterChip(
                    selected = filter.category == null,
                    onClick = { onCategoryFilter(null) },
                    label = { Text(appString(R.string.p14_filter_all_categories)) }
                )
                (ExpenseCategory.builtInCategories + ExpenseCategory.CUSTOM).forEach { cat ->
                    FilterChip(
                        selected = filter.category == cat,
                        onClick = { onCategoryFilter(cat) },
                        label = { Text(financeExpenseCategoryEnumLabel(cat)) }
                    )
                }
            }
        }

        if (expenses.isEmpty()) {
            item { FinanceEmptyCard(appString(R.string.p14_empty_expenses), "p14_expenses_empty") }
        } else {
            items(expenses, key = { it.expenseId }) { exp ->
                ExpenseCard(
                    expense = exp,
                    onEdit = { onEditExpense(exp) },
                    onMarkPaid = { onMarkPaid(exp) },
                    onSoftDelete = { onSoftDelete(exp) }
                )
            }
        }
        item { Spacer(modifier = Modifier.height(72.dp)) }
    }
}

@Composable
private fun ExpenseCard(
    expense: DairyExpense,
    onEdit: () -> Unit,
    onMarkPaid: () -> Unit,
    onSoftDelete: () -> Unit
) {
    val isPending = expense.paymentStatus == ExpensePaymentStatus.PENDING
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = OmkarColors.PureWhite),
        border = BorderStroke(1.dp, OmkarColors.DividerStroke),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("p14_expense_card_${expense.expenseId}")
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = expense.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = OmkarColors.NavyInk
                    )
                    Text(
                        text = "${expense.expenseNumber} • ${DateTimeFormatterUtil.formatIndianDate(expense.expenseDate)} • ${financeExpenseCategoryLabel(expense)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = OmkarColors.NavyMuted
                    )
                }
                Text(
                    text = formatRupees(expense.amount),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (isPending) OmkarColors.WarningAmber else OmkarColors.ErrorRed
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                FinanceBadgeChip(
                    text = financeExpenseStatusLabel(expense.paymentStatus),
                    containerColor = if (isPending) OmkarColors.WarningBg else OmkarColors.SuccessBg,
                    textColor = if (isPending) OmkarColors.WarningAmber else OmkarColors.SuccessGreen
                )
                FinanceBadgeChip(
                    text = paymentModeLabel(expense.paymentMode),
                    containerColor = OmkarColors.MintSurface,
                    textColor = OmkarColors.TealDark
                )
                if (!expense.receiptAttachmentUri.isNullOrBlank()) {
                    Icon(
                        imageVector = Icons.Rounded.AttachFile,
                        contentDescription = appString(R.string.p14_receipt_attached),
                        tint = OmkarColors.TealPrimary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            if (!expense.paidTo.isNullOrBlank() || !expense.remarks.isNullOrBlank()) {
                Text(
                    text = listOfNotNull(expense.paidTo, expense.remarks).joinToString(" • "),
                    style = MaterialTheme.typography.bodySmall,
                    color = OmkarColors.NavyMuted
                )
            }

            HorizontalDivider(color = OmkarColors.DividerStroke)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (isPending) {
                    TextButton(
                        onClick = onMarkPaid,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("p14_mark_paid_${expense.expenseId}")
                    ) {
                        Icon(Icons.Rounded.CheckCircleOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(appString(R.string.p14_mark_paid))
                    }
                }
                TextButton(
                    onClick = onEdit,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("p14_edit_expense_${expense.expenseId}")
                ) {
                    Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(appString(R.string.action_edit))
                }
                TextButton(
                    onClick = onSoftDelete,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("p14_delete_expense_${expense.expenseId}")
                ) {
                    Icon(Icons.Rounded.DeleteOutline, contentDescription = null, tint = OmkarColors.ErrorRed, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(appString(R.string.action_delete_entry), color = OmkarColors.ErrorRed)
                }
            }
        }
    }
}

@Composable
fun FinanceCategoriesTab(
    customCategories: List<CustomExpenseCategory>,
    onAddCategory: () -> Unit,
    onDeactivateCategory: (Long) -> Unit
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("p14_categories_list"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Button(
                onClick = onAddCategory,
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .testTag("p14_add_custom_cat_btn")
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null)
                Spacer(modifier = Modifier.width(6.dp))
                Text(appString(R.string.p14_add_custom_cat))
            }
        }
        item {
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = OmkarColors.MintSoftBackground),
                border = BorderStroke(1.dp, OmkarColors.DividerStroke),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = appString(R.string.p14_filter_all_categories),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = OmkarColors.NavyInk
                    )
                    ExpenseCategory.builtInCategories.forEach { cat ->
                        Text(
                            text = "• ${financeExpenseCategoryEnumLabel(cat)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = OmkarColors.NavyMuted
                        )
                    }
                }
            }
        }
        if (customCategories.isEmpty()) {
            item { FinanceEmptyCard(appString(R.string.p14_empty_categories), "p14_categories_empty") }
        } else {
            items(customCategories, key = { it.categoryId }) { cat ->
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = OmkarColors.PureWhite),
                    border = BorderStroke(1.dp, OmkarColors.DividerStroke),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = cat.categoryName,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = OmkarColors.NavyInk
                            )
                            if (!cat.description.isNullOrBlank()) {
                                Text(
                                    text = cat.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = OmkarColors.NavyMuted
                                )
                            }
                        }
                        OutlinedButton(
                            onClick = { onDeactivateCategory(cat.categoryId) },
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Text(appString(R.string.p14_deactivate))
                        }
                    }
                }
            }
        }
        item { Spacer(modifier = Modifier.height(72.dp)) }
    }
}

@Composable
fun FinanceIncomesTab(
    manualIncomes: List<DairyIncome>,
    integratedLines: List<IncomeLineSummary>,
    filter: IncomeFilterUiState,
    onSearchChange: (String) -> Unit,
    onSelectPreset: (FinanceDatePreset, String, String) -> Unit,
    onEditIncome: (DairyIncome) -> Unit,
    onReverseIncome: (DairyIncome) -> Unit,
    onSoftDeleteIncome: (DairyIncome) -> Unit
) {
    val totalRecognized = remember(integratedLines) {
        integratedLines.fold(BigDecimal.ZERO) { acc, l -> acc.add(l.totalAmount) }
    }
    val totalCollected = remember(integratedLines) {
        integratedLines.fold(BigDecimal.ZERO) { acc, l -> acc.add(l.collectedAmount) }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("p14_incomes_list"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LedgerMetricTile(
                    label = appString(R.string.p14_pl_recognized_income),
                    value = formatRupees(totalRecognized),
                    accentColor = OmkarColors.SuccessGreen,
                    containerColor = OmkarColors.SuccessBg,
                    modifier = Modifier.weight(1f)
                )
                LedgerMetricTile(
                    label = appString(R.string.p14_pl_cash_collected),
                    value = formatRupees(totalCollected),
                    accentColor = OmkarColors.TealPrimary,
                    containerColor = OmkarColors.MintSurface,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        item {
            OutlinedTextField(
                value = filter.searchQuery,
                onValueChange = onSearchChange,
                placeholder = { Text(appString(R.string.p14_search_hint)) },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("p14_inc_search_input")
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(
                    FinanceDatePreset.TODAY,
                    FinanceDatePreset.THIS_MONTH,
                    FinanceDatePreset.PREVIOUS_MONTH,
                    FinanceDatePreset.THIS_YEAR,
                    FinanceDatePreset.ALL
                ).forEach { preset ->
                    FilterChip(
                        selected = filter.preset == preset,
                        onClick = { onSelectPreset(preset, "", "") },
                        label = { Text(financeDatePresetLabel(preset)) }
                    )
                }
            }
        }

        if (manualIncomes.isNotEmpty()) {
            items(manualIncomes, key = { "man_${it.incomeId}" }) { inc ->
                val reversed = inc.transactionStatus == FinanceTransactionStatus.REVERSED
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = OmkarColors.PureWhite),
                    border = BorderStroke(1.dp, OmkarColors.DividerStroke),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("p14_income_card_${inc.incomeId}")
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = inc.incomeTitle,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = OmkarColors.NavyInk
                                )
                                Text(
                                    text = "${inc.incomeNumber} • ${DateTimeFormatterUtil.formatIndianDate(inc.incomeDate)} • ${financeIncomeCategoryLabel(inc.incomeCategory)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = OmkarColors.NavyMuted
                                )
                            }
                            Text(
                                text = formatRupees(inc.amount),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = if (reversed) OmkarColors.NavyMuted else OmkarColors.SuccessGreen
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FinanceBadgeChip(
                                text = appString(R.string.p14_manual_badge),
                                containerColor = OmkarColors.MintSurface,
                                textColor = OmkarColors.TealDark
                            )
                            FinanceBadgeChip(
                                text = paymentModeLabel(inc.paymentMode),
                                containerColor = OmkarColors.MintSoftBackground,
                                textColor = OmkarColors.NavyInk
                            )
                            if (reversed) {
                                FinanceBadgeChip(
                                    text = appString(R.string.p14_reversed_badge),
                                    containerColor = OmkarColors.WarningBg,
                                    textColor = OmkarColors.WarningAmber
                                )
                            }
                        }
                        if (!reversed) {
                            HorizontalDivider(color = OmkarColors.DividerStroke)
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                TextButton(onClick = { onEditIncome(inc) }, modifier = Modifier.minimumInteractiveComponentSize()) {
                                    Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(appString(R.string.action_edit))
                                }
                                TextButton(onClick = { onReverseIncome(inc) }, modifier = Modifier.minimumInteractiveComponentSize()) {
                                    Icon(Icons.Rounded.Undo, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(appString(R.string.p14_reverse_income))
                                }
                                TextButton(onClick = { onSoftDeleteIncome(inc) }, modifier = Modifier.minimumInteractiveComponentSize()) {
                                    Icon(Icons.Rounded.DeleteOutline, contentDescription = null, tint = OmkarColors.ErrorRed, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(appString(R.string.action_delete_entry), color = OmkarColors.ErrorRed)
                                }
                            }
                        }
                    }
                }
            }
        }

        val autoLines = integratedLines.filter { it.isAutoLinked }
        if (autoLines.isNotEmpty()) {
            items(autoLines, key = { "auto_${it.recordNumber}_${it.dateIso}" }) { line ->
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = OmkarColors.MintSoftBackground),
                    border = BorderStroke(1.dp, OmkarColors.DividerStroke),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = line.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = OmkarColors.NavyInk
                                )
                                FinanceBadgeChip(
                                    text = appString(R.string.p14_auto_linked_badge),
                                    containerColor = OmkarColors.MintSurface,
                                    textColor = OmkarColors.TealPrimary
                                )
                            }
                            Text(
                                text = "${line.recordNumber} • ${DateTimeFormatterUtil.formatIndianDate(line.dateIso)} • ${line.partyName.orEmpty()}",
                                style = MaterialTheme.typography.bodySmall,
                                color = OmkarColors.NavyMuted
                            )
                            Text(
                                text = "${appString(R.string.p14_pl_cash_collected)}: ${formatRupees(line.collectedAmount)} | ${appString(R.string.p14_pl_cust_outstanding)}: ${formatRupees(line.outstandingAmount)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = OmkarColors.TealDark
                            )
                        }
                        Text(
                            text = formatRupees(line.totalAmount),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = OmkarColors.SuccessGreen
                        )
                    }
                }
            }
        }

        if (manualIncomes.isEmpty() && autoLines.isEmpty()) {
            item { FinanceEmptyCard(appString(R.string.p14_empty_incomes), "p14_incomes_empty") }
        }
        item { Spacer(modifier = Modifier.height(72.dp)) }
    }
}

@Composable
fun FinanceTrashTab(
    deletedExpenses: List<DairyExpense>,
    deletedIncomes: List<DairyIncome>,
    onRestoreExpense: (Long) -> Unit,
    onRestoreIncome: (Long) -> Unit
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("p14_trash_list"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (deletedExpenses.isEmpty() && deletedIncomes.isEmpty()) {
            item { FinanceEmptyCard(appString(R.string.p14_empty_trash), "p14_trash_empty") }
        } else {
            items(deletedExpenses, key = { "del_exp_${it.expenseId}" }) { exp ->
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = OmkarColors.PureWhite),
                    border = BorderStroke(1.dp, OmkarColors.DividerStroke),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${exp.expenseNumber} • ${exp.title}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = OmkarColors.NavyInk
                            )
                            Text(
                                text = "${formatRupees(exp.amount)} • ${DateTimeFormatterUtil.formatIndianDate(exp.expenseDate)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = OmkarColors.NavyMuted
                            )
                        }
                        OutlinedButton(
                            onClick = { onRestoreExpense(exp.expenseId) },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("p14_restore_expense_${exp.expenseId}")
                        ) {
                            Icon(Icons.Rounded.RestoreFromTrash, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(appString(R.string.p14_restore))
                        }
                    }
                }
            }
            items(deletedIncomes, key = { "del_inc_${it.incomeId}" }) { inc ->
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = OmkarColors.PureWhite),
                    border = BorderStroke(1.dp, OmkarColors.DividerStroke),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${inc.incomeNumber} • ${inc.incomeTitle}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = OmkarColors.NavyInk
                            )
                            Text(
                                text = "${formatRupees(inc.amount)} • ${DateTimeFormatterUtil.formatIndianDate(inc.incomeDate)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = OmkarColors.NavyMuted
                            )
                        }
                        OutlinedButton(
                            onClick = { onRestoreIncome(inc.incomeId) },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("p14_restore_income_${inc.incomeId}")
                        ) {
                            Icon(Icons.Rounded.RestoreFromTrash, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(appString(R.string.p14_restore))
                        }
                    }
                }
            }
        }
        item { Spacer(modifier = Modifier.height(64.dp)) }
    }
}

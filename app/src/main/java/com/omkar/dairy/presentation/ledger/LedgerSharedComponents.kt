package com.omkar.dairy.presentation.ledger

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.omkar.dairy.domain.model.AdvanceStatus
import com.omkar.dairy.domain.model.Customer
import com.omkar.dairy.domain.model.LedgerDateFilter
import com.omkar.dairy.domain.model.LedgerTransaction
import com.omkar.dairy.domain.model.LedgerTransactionStatus
import com.omkar.dairy.domain.model.LedgerTransactionType
import com.omkar.dairy.domain.model.LedgerTransactionWithBalance
import com.omkar.dairy.domain.model.PaymentMode
import com.omkar.dairy.domain.model.PaymentType
import com.omkar.dairy.presentation.components.appString
import com.omkar.dairy.presentation.theme.OmkarColors
import com.omkar.dairy.utils.DateTimeFormatterUtil
import java.math.BigDecimal
import java.math.RoundingMode

fun formatRupees(amount: BigDecimal): String {
    return "₹${amount.setScale(2, RoundingMode.HALF_UP).toPlainString()}"
}

@Composable
fun txTypeLabel(type: LedgerTransactionType): String = when (type) {
    LedgerTransactionType.MILK_EARNING -> appString(R.string.tx_type_milk_earning)
    LedgerTransactionType.PAYMENT -> appString(R.string.tx_type_payment)
    LedgerTransactionType.ADVANCE_GIVEN -> appString(R.string.tx_type_advance_given)
    LedgerTransactionType.ADVANCE_ADJUSTMENT -> appString(R.string.tx_type_advance_adjustment)
    LedgerTransactionType.ADVANCE_REPAYMENT -> appString(R.string.tx_type_advance_repayment)
    LedgerTransactionType.MANUAL_CREDIT_ADJUSTMENT -> appString(R.string.tx_type_manual_credit)
    LedgerTransactionType.MANUAL_DEBIT_ADJUSTMENT -> appString(R.string.tx_type_manual_debit)
    LedgerTransactionType.OPENING_BALANCE -> appString(R.string.tx_type_opening_balance)
    LedgerTransactionType.ANIMAL_FEED_DUES -> appString(R.string.tx_type_feed_dues)
    LedgerTransactionType.ANIMAL_FEED_ADJUSTMENT -> appString(R.string.tx_type_feed_adjustment)
    LedgerTransactionType.REVERSAL -> appString(R.string.tx_type_reversal)
}

@Composable
fun paymentModeLabel(mode: PaymentMode): String = when (mode) {
    PaymentMode.CASH -> appString(R.string.payment_mode_cash)
    PaymentMode.PHONEPE -> appString(R.string.payment_mode_phonepe)
    PaymentMode.GOOGLE_PAY -> appString(R.string.payment_mode_google_pay)
    PaymentMode.PAYTM -> appString(R.string.payment_mode_paytm)
    PaymentMode.UPI -> appString(R.string.payment_mode_upi)
    PaymentMode.BANK_TRANSFER -> appString(R.string.payment_mode_bank)
    PaymentMode.CHEQUE -> appString(R.string.p14_payment_mode_cheque)
    PaymentMode.OTHER -> appString(R.string.payment_mode_other)
}

@Composable
fun paymentTypeLabel(type: PaymentType): String = when (type) {
    PaymentType.REGULAR_PAYMENT -> appString(R.string.payment_type_regular)
    PaymentType.BILL_SETTLEMENT -> appString(R.string.payment_type_bill_settlement)
    PaymentType.ADVANCE_RETURN -> appString(R.string.payment_type_advance_return)
}

@Composable
fun dateFilterLabel(filter: LedgerDateFilter): String = when (filter) {
    LedgerDateFilter.ALL -> appString(R.string.filter_date_all)
    LedgerDateFilter.TODAY -> appString(R.string.filter_date_today)
    LedgerDateFilter.THIS_WEEK -> appString(R.string.filter_date_this_week)
    LedgerDateFilter.THIS_MONTH -> appString(R.string.filter_date_this_month)
    LedgerDateFilter.PREVIOUS_MONTH -> appString(R.string.filter_date_previous_month)
    LedgerDateFilter.CUSTOM -> appString(R.string.filter_date_custom)
}

@Composable
fun TransactionStatusBadge(status: LedgerTransactionStatus) {
    val (bg, fg, label) = when (status) {
        LedgerTransactionStatus.POSTED -> Triple(
            OmkarColors.SuccessBg,
            OmkarColors.SuccessGreen,
            appString(R.string.tx_status_posted)
        )
        LedgerTransactionStatus.REVERSED -> Triple(
            OmkarColors.ErrorBg,
            OmkarColors.ErrorRed,
            appString(R.string.tx_status_reversed)
        )
        LedgerTransactionStatus.CORRECTED -> Triple(
            OmkarColors.WarningBg,
            OmkarColors.WarningAmber,
            appString(R.string.tx_status_corrected)
        )
    }
    Surface(shape = RoundedCornerShape(16.dp), color = bg) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = fg,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@Composable
fun AdvanceStatusBadge(status: AdvanceStatus) {
    val (bg, fg, label) = when (status) {
        AdvanceStatus.ACTIVE -> Triple(
            OmkarColors.BuffaloCardBg,
            OmkarColors.BuffaloAccent,
            appString(R.string.advance_status_active)
        )
        AdvanceStatus.PARTIALLY_ADJUSTED -> Triple(
            OmkarColors.WarningBg,
            OmkarColors.WarningAmber,
            appString(R.string.advance_status_partial)
        )
        AdvanceStatus.FULLY_ADJUSTED -> Triple(
            OmkarColors.SuccessBg,
            OmkarColors.SuccessGreen,
            appString(R.string.advance_status_full)
        )
        AdvanceStatus.CLOSED -> Triple(
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.onSurfaceVariant,
            appString(R.string.advance_status_closed)
        )
    }
    Surface(shape = RoundedCornerShape(16.dp), color = bg) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = fg,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@Composable
fun LedgerMetricTile(
    label: String,
    value: String,
    accentColor: Color = MaterialTheme.colorScheme.primary,
    containerColor: Color = MaterialTheme.colorScheme.surfaceVariant,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = containerColor,
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.2f)),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.ExtraBold,
                color = accentColor,
                maxLines = 1
            )
        }
    }
}

@Composable
fun LedgerTransactionRowCard(
    row: LedgerTransactionWithBalance,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val tx = row.transaction
    val hasCredit = tx.creditAmount.compareTo(BigDecimal.ZERO) > 0
    val hasDebit = tx.debitAmount.compareTo(BigDecimal.ZERO) > 0
    val isAdvanceAccount = tx.transactionType == LedgerTransactionType.ADVANCE_GIVEN ||
        tx.transactionType == LedgerTransactionType.ADVANCE_REPAYMENT

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)),
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .testTag("ledger_tx_card_${tx.transactionId}")
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = DateTimeFormatterUtil.formatIndianDate(tx.transactionDate),
                        style = MaterialTheme.typography.labelMedium,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Text(
                            text = txTypeLabel(tx.transactionType),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
                if (tx.status != LedgerTransactionStatus.POSTED) {
                    TransactionStatusBadge(tx.status)
                }
            }

            Text(
                text = tx.description,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    if (hasCredit) {
                        Text(
                            text = "${appString(R.string.label_credit_short)}: ${formatRupees(tx.creditAmount)}",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = OmkarColors.SuccessGreen
                        )
                    }
                    if (hasDebit) {
                        Text(
                            text = "${appString(R.string.label_debit_short)}: ${formatRupees(tx.debitAmount)}",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = if (isAdvanceAccount) OmkarColors.BuffaloAccent else OmkarColors.ErrorRed
                        )
                    }
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = "${appString(R.string.label_running_balance)}: ${formatRupees(row.runningPayableBalance)}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (isAdvanceAccount || row.runningAdvanceBalance.compareTo(BigDecimal.ZERO) > 0) {
                        Text(
                            text = "${appString(R.string.label_advance_balance_short)}: ${formatRupees(row.runningAdvanceBalance)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = OmkarColors.BuffaloAccent
                        )
                    }
                }
            }

            val metaParts = buildList {
                tx.paymentMode?.let { add(paymentModeLabel(it)) }
                tx.referenceNumber?.takeIf { it.isNotBlank() }?.let { add("#$it") }
                tx.remarks?.takeIf { it.isNotBlank() }?.let { add(it) }
            }
            if (metaParts.isNotEmpty()) {
                Text(
                    text = metaParts.joinToString(" • "),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LedgerIsoDatePickerDialog(
    initialIsoDate: String,
    onDateSelected: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val initialMillis = remember(initialIsoDate) {
        DateTimeFormatterUtil.isoDateToEpochMillis(initialIsoDate) ?: System.currentTimeMillis()
    }
    val pickerState = rememberDatePickerState(initialSelectedDateMillis = initialMillis)
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                pickerState.selectedDateMillis?.let { millis ->
                    onDateSelected(DateTimeFormatterUtil.todayIsoDate(millis))
                }
                onDismiss()
            }) {
                Text(appString(R.string.action_ok))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(appString(R.string.action_cancel))
            }
        }
    ) {
        DatePicker(state = pickerState)
    }
}

@Composable
fun DatePickerFieldRow(
    label: String,
    isoDate: String,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier
) {
    OutlinedButton(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        modifier = modifier
            .fillMaxWidth()
            .testTag(testTag)
    ) {
        Icon(Icons.Rounded.CalendarToday, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.size(8.dp))
        Text("$label: ${DateTimeFormatterUtil.formatIndianDate(isoDate)}")
    }
}

@Composable
fun CustomerSelectorDialog(
    customers: List<Customer>,
    onSelect: (Customer) -> Unit,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(customers, query) {
        val q = query.trim()
        if (q.isEmpty()) customers
        else customers.filter {
            it.customerName.contains(q, ignoreCase = true) ||
                it.customerCode.contains(q, ignoreCase = true) ||
                it.mobileNumber.contains(q, ignoreCase = true) ||
                it.village.contains(q, ignoreCase = true)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(appString(R.string.select_customer_label)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text(appString(R.string.ledger_search_hint)) },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("customer_picker_search")
                )
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(filtered, key = { it.customerId }) { customer ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onSelect(customer) }
                                .padding(horizontal = 10.dp, vertical = 10.dp)
                                .testTag("pick_customer_${customer.customerId}")
                        ) {
                            Text(
                                text = "${customer.customerCode} • ${customer.customerName}",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "${customer.village} • ${customer.mobileNumber}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(appString(R.string.action_cancel))
            }
        }
    )
}

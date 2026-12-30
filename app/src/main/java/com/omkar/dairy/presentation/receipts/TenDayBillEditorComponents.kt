package com.omkar.dairy.presentation.receipts

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.R
import com.omkar.dairy.domain.model.AdvanceDeductionMode
import com.omkar.dairy.domain.model.TenDayBillPreview
import com.omkar.dairy.domain.model.TenDayBillRecord
import com.omkar.dairy.domain.rate.CollectionMoneyCalculator
import com.omkar.dairy.presentation.components.appString
import com.omkar.dairy.presentation.theme.OmkarColors
import java.math.BigDecimal
import java.math.RoundingMode

/**
 * Req 4: Displayed ONLY after a 10-day bill is finalized/generated.
 */
@Composable
fun PostBillAdvanceBreakdownCard(
    bill: TenDayBillRecord,
    onEditBill: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.5.dp, OmkarColors.SuccessGreen.copy(alpha = 0.45f)),
        modifier = modifier
            .fillMaxWidth()
            .testTag("post_bill_advance_breakdown_card")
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = OmkarColors.SuccessGreen,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "${appString(R.string.r6_bill_finalized_title)} (v${bill.billVersion})",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = OmkarColors.SuccessGreen
                    )
                }
                TextButton(
                    onClick = onEditBill,
                    modifier = Modifier.testTag("edit_finalized_bill_button")
                ) {
                    Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(appString(R.string.action_edit))
                }
            }

            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.AccountBalanceWallet,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "${appString(R.string.r6_advance_mode_label)}: ${advanceModeLabel(bill.advanceDeductionMode)}",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    BreakdownRow(appString(R.string.r6_opening_advance), formatRupees(bill.openingAdvanceBalance))
                    BreakdownRow(appString(R.string.r6_previous_deductions), formatRupees(bill.previousAdvanceDeductions))
                    BreakdownRow(
                        appString(R.string.r6_current_bill_adv_deduction),
                        "-${formatRupees(bill.appliedAdvanceDeduction)}",
                        valueColor = OmkarColors.ErrorRed
                    )
                    BreakdownRow(
                        appString(R.string.r6_remaining_advance),
                        formatRupees(bill.remainingAdvanceBalance),
                        valueColor = MaterialTheme.colorScheme.primary
                    )
                }
            }

            HorizontalDivider()
            BreakdownRow(appString(R.string.r6_milk_amount_label), formatRupees(bill.milkAmount))
            BreakdownRow(
                appString(R.string.r6_feed_deducted_label),
                "-${formatRupees(bill.appliedFeedDeduction)}",
                valueColor = OmkarColors.ErrorRed
            )
            if (bill.otherAdjustments.compareTo(BigDecimal.ZERO) != 0) {
                val prefix = if (bill.otherAdjustments > BigDecimal.ZERO) "+" else ""
                BreakdownRow(appString(R.string.r6_other_adjustments_label), "$prefix${formatRupees(bill.otherAdjustments)}")
            }
            HorizontalDivider()
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = appString(R.string.r6_final_payable_label),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = formatRupees(bill.finalPayable),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (bill.finalPayable >= BigDecimal.ZERO) OmkarColors.SuccessGreen else OmkarColors.ErrorRed
                )
            }

            if (!bill.editReason.isNullOrBlank()) {
                Text(
                    text = "${appString(R.string.r6_reason_label)}: ${bill.editReason}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun BreakdownRow(label: String, value: String, valueColor: Color = MaterialTheme.colorScheme.onSurface) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(text = label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(text = value, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold, color = valueColor)
    }
}

@Composable
fun advanceModeLabel(mode: AdvanceDeductionMode): String = when (mode) {
    AdvanceDeductionMode.AUTO_DEDUCTION -> appString(R.string.r6_mode_auto_deduction)
    AdvanceDeductionMode.NO_DEDUCTION -> appString(R.string.r6_mode_no_deduction)
    AdvanceDeductionMode.FIXED_DEDUCTION -> appString(R.string.r6_mode_fixed_deduction)
}

@Composable
fun GenerateOrEditTenDayBillDialog(
    preview: TenDayBillPreview,
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onConfirmGenerate: (
        mode: AdvanceDeductionMode,
        appliedAdvance: BigDecimal,
        appliedFeed: BigDecimal,
        reason: String?
    ) -> Unit
) {
    val existing = preview.existingLatestBill
    var selectedMode by remember(preview) {
        mutableStateOf(existing?.advanceDeductionMode ?: preview.configuredMode)
    }
    var advText by remember(preview) {
        mutableStateOf(
            (existing?.appliedAdvanceDeduction ?: preview.defaultAdvanceDeduction)
                .setScale(2, RoundingMode.HALF_UP).toPlainString()
        )
    }
    var feedText by remember(preview) {
        mutableStateOf(
            (existing?.appliedFeedDeduction ?: preview.defaultFeedDeduction)
                .setScale(2, RoundingMode.HALF_UP).toPlainString()
        )
    }
    var reason by remember(preview) { mutableStateOf("") }
    var localError by remember { mutableStateOf<String?>(null) }
    var showFinalConfirm by remember { mutableStateOf(false) }

    val parsedAdv = remember(advText, selectedMode) {
        if (selectedMode == AdvanceDeductionMode.NO_DEDUCTION) BigDecimal.ZERO.setScale(2)
        else CollectionMoneyCalculator.parseBigDecimalOrNull(advText.trim())?.setScale(2, RoundingMode.HALF_UP)
    }
    val parsedFeed = remember(feedText) {
        CollectionMoneyCalculator.parseBigDecimalOrNull(feedText.trim())?.setScale(2, RoundingMode.HALF_UP)
    }
    val liveFinalPayable = remember(preview.milkAmount, preview.otherAdjustments, parsedAdv, parsedFeed) {
        val a = parsedAdv ?: BigDecimal.ZERO
        val f = parsedFeed ?: BigDecimal.ZERO
        preview.milkAmount.subtract(a).subtract(f).add(preview.otherAdjustments).setScale(2, RoundingMode.HALF_UP)
    }

    val isOverride = (parsedAdv != null && parsedAdv.compareTo(preview.defaultAdvanceDeduction) != 0) ||
        (parsedFeed != null && parsedFeed.compareTo(preview.defaultFeedDeduction) != 0) ||
        existing != null

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                if (existing != null) appString(R.string.r6_edit_bill_title, existing.billVersion + 1)
                else appString(R.string.r6_generate_bill_title)
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Calculated Defaults Banner (read-only milk amount & default calculations)
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        BreakdownRow(appString(R.string.r6_milk_amount_label), formatRupees(preview.milkAmount))
                        BreakdownRow(appString(R.string.r6_remaining_advance), formatRupees(preview.remainingAdvanceBeforeBill))
                        BreakdownRow(appString(R.string.r6_default_adv_deduction), formatRupees(preview.defaultAdvanceDeduction))
                        BreakdownRow(appString(R.string.r6_default_feed_deduction), formatRupees(preview.defaultFeedDeduction))
                        if (preview.cashPaidFeedExcluded > BigDecimal.ZERO) {
                            Text(
                                text = appString(R.string.r6_cash_feed_excluded_hint, formatRupees(preview.cashPaidFeedExcluded)),
                                style = MaterialTheme.typography.labelSmall,
                                color = OmkarColors.SuccessGreen
                            )
                        }
                    }
                }

                Text(
                    text = appString(R.string.r6_advance_mode_label),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    AdvanceDeductionMode.entries.forEach { mode ->
                        FilterChip(
                            selected = selectedMode == mode,
                            onClick = {
                                selectedMode = mode
                                advText = when (mode) {
                                    AdvanceDeductionMode.NO_DEDUCTION -> "0.00"
                                    AdvanceDeductionMode.AUTO_DEDUCTION -> preview.remainingAdvanceBeforeBill
                                        .min(preview.milkAmount.max(BigDecimal.ZERO))
                                        .setScale(2, RoundingMode.HALF_UP).toPlainString()
                                    AdvanceDeductionMode.FIXED_DEDUCTION -> preview.configuredFixedAdvance
                                        .min(preview.remainingAdvanceBeforeBill)
                                        .setScale(2, RoundingMode.HALF_UP).toPlainString()
                                }
                                localError = null
                            },
                            label = { Text(advanceModeLabel(mode)) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("bill_mode_${mode.name}")
                        )
                    }
                }

                OutlinedTextField(
                    value = if (selectedMode == AdvanceDeductionMode.NO_DEDUCTION) "0.00" else advText,
                    onValueChange = {
                        advText = it.filter { ch -> ch.isDigit() || ch == '.' }
                        localError = null
                    },
                    enabled = selectedMode != AdvanceDeductionMode.NO_DEDUCTION,
                    label = { Text(appString(R.string.r6_editable_adv_label)) },
                    supportingText = {
                        Text("${appString(R.string.r6_max_allowed)}: ${formatRupees(preview.remainingAdvanceBeforeBill)}")
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("bill_advance_input")
                )

                OutlinedTextField(
                    value = feedText,
                    onValueChange = {
                        feedText = it.filter { ch -> ch.isDigit() || ch == '.' }
                        localError = null
                    },
                    label = { Text(appString(R.string.r6_editable_feed_label)) },
                    supportingText = {
                        Text("${appString(R.string.r6_max_allowed)}: ${formatRupees(preview.maxAllowedFeedDeduction)}")
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("bill_feed_input")
                )

                // Live Final Payable preview
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = appString(R.string.r6_final_payable_label),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = formatRupees(liveFinalPayable),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.testTag("bill_live_final_payable")
                        )
                    }
                }

                OutlinedTextField(
                    value = reason,
                    onValueChange = {
                        reason = it
                        localError = null
                    },
                    label = {
                        Text(
                            if (isOverride) appString(R.string.r6_reason_required_label)
                            else appString(R.string.r6_reason_label)
                        )
                    },
                    maxLines = 2,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("bill_reason_input")
                )

                localError?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val a = parsedAdv
                    val f = parsedFeed
                    when {
                        a == null || a < BigDecimal.ZERO -> localError = "Enter a valid advance deduction"
                        a > preview.remainingAdvanceBeforeBill -> localError = "Cannot exceed remaining advance (${formatRupees(preview.remainingAdvanceBeforeBill)})"
                        f == null || f < BigDecimal.ZERO -> localError = "Enter a valid feed deduction"
                        f > preview.maxAllowedFeedDeduction -> localError = "Cannot exceed eligible feed balance (${formatRupees(preview.maxAllowedFeedDeduction)})"
                        existing != null && reason.isBlank() -> localError = "Reason is required when editing a finalized bill"
                        else -> showFinalConfirm = true
                    }
                },
                enabled = !isBusy,
                modifier = Modifier.testTag("bill_review_button")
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

    if (showFinalConfirm && parsedAdv != null && parsedFeed != null) {
        AlertDialog(
            onDismissRequest = { showFinalConfirm = false },
            title = { Text(appString(R.string.r6_confirm_bill_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    BreakdownRow(appString(R.string.r6_milk_amount_label), formatRupees(preview.milkAmount))
                    BreakdownRow(appString(R.string.r6_current_bill_adv_deduction), "-${formatRupees(parsedAdv)}")
                    BreakdownRow(appString(R.string.r6_feed_deducted_label), "-${formatRupees(parsedFeed)}")
                    HorizontalDivider()
                    BreakdownRow(appString(R.string.r6_final_payable_label), formatRupees(liveFinalPayable))
                    if (reason.isNotBlank()) {
                        Text(
                            text = "${appString(R.string.r6_reason_label)}: ${reason.trim()}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showFinalConfirm = false
                        onConfirmGenerate(selectedMode, parsedAdv, parsedFeed, reason.ifBlank { null })
                    },
                    enabled = !isBusy,
                    modifier = Modifier.testTag("bill_final_confirm_button")
                ) {
                    Text(appString(R.string.p9_common_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { showFinalConfirm = false }) {
                    Text(appString(R.string.action_cancel))
                }
            }
        )
    }
}

private fun formatRupees(amount: BigDecimal): String =
    "₹${amount.setScale(2, RoundingMode.HALF_UP).toPlainString()}"

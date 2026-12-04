package com.omkar.dairy.presentation.rates

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import com.omkar.dairy.domain.model.MilkType
import com.omkar.dairy.domain.model.RateEntry
import com.omkar.dairy.domain.model.RateEntryMode
import com.omkar.dairy.domain.model.RateEntryStatus
import com.omkar.dairy.presentation.components.appString
import com.omkar.dairy.presentation.theme.OmkarColors
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale

data class RateMatrixData(
    val fatValues: List<BigDecimal>,
    val snfValues: List<BigDecimal>,
    val cellMap: Map<Pair<BigDecimal, BigDecimal>, RateEntry>,
    val minBaseRate: BigDecimal?
)

fun buildRateMatrixData(entries: List<RateEntry>): RateMatrixData {
    val activeExact = entries.filter {
        it.entryMode == RateEntryMode.EXACT &&
            it.status == RateEntryStatus.ACTIVE &&
            it.fatValue != null &&
            it.snfValue != null
    }.ifEmpty {
        entries.filter {
            it.entryMode == RateEntryMode.EXACT &&
                it.fatValue != null &&
                it.snfValue != null
        }
    }

    if (activeExact.isEmpty()) {
        return RateMatrixData(
            fatValues = emptyList(),
            snfValues = emptyList(),
            cellMap = emptyMap(),
            minBaseRate = entries.minOfOrNull { it.ratePerLiter }
        )
    }

    val cellMap = LinkedHashMap<Pair<BigDecimal, BigDecimal>, RateEntry>(activeExact.size)
    val fatSet = sortedSetOf<BigDecimal>()
    val snfSet = sortedSetOf<BigDecimal>()

    activeExact.forEach { entry ->
        val f = entry.fatValue!!.setScale(1, RoundingMode.HALF_UP)
        val s = entry.snfValue!!.setScale(1, RoundingMode.HALF_UP)
        fatSet.add(f)
        snfSet.add(s)
        cellMap[f to s] = entry
    }

    val minRate = activeExact.minOfOrNull { it.ratePerLiter }
    return RateMatrixData(
        fatValues = fatSet.toList(),
        snfValues = snfSet.toList(),
        cellMap = cellMap,
        minBaseRate = minRate
    )
}

@Composable
fun FatSnfMatrixHeaderRow(
    snfValues: List<BigDecimal>,
    horizontalScrollState: ScrollState,
    fatColumnWidth: Dp = 68.dp,
    cellWidth: Dp = 74.dp,
    rowHeight: Dp = 44.dp
) {
    val borderColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
    val headerBg = MaterialTheme.colorScheme.surfaceVariant

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .border(BorderStroke(1.dp, borderColor))
            .background(headerBg)
    ) {
        Box(
            modifier = Modifier
                .width(fatColumnWidth)
                .height(rowHeight)
                .border(0.5.dp, borderColor)
                .padding(horizontal = 4.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = appString(R.string.rate_matrix_header_corner),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.ExtraBold,
                color = OmkarColors.NavyInk,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Row(
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(horizontalScrollState)
        ) {
            snfValues.forEach { snf ->
                Box(
                    modifier = Modifier
                        .width(cellWidth)
                        .height(rowHeight)
                        .border(0.5.dp, borderColor),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = formatAxisDecimal(snf),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = OmkarColors.NavyInk,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}

@Composable
fun FatSnfMatrixDataRow(
    fat: BigDecimal,
    rowIndex: Int,
    snfValues: List<BigDecimal>,
    cellMap: Map<Pair<BigDecimal, BigDecimal>, RateEntry>,
    horizontalScrollState: ScrollState,
    onCellClick: (fat: BigDecimal, snf: BigDecimal, existing: RateEntry?) -> Unit,
    fatColumnWidth: Dp = 68.dp,
    cellWidth: Dp = 74.dp,
    rowHeight: Dp = 48.dp
) {
    val borderColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
    val rowBg = if (rowIndex % 2 == 0) MaterialTheme.colorScheme.surface else OmkarColors.MintSoftBackground.copy(alpha = 0.45f)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(rowBg)
    ) {
        Box(
            modifier = Modifier
                .width(fatColumnWidth)
                .height(rowHeight)
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
                .border(0.5.dp, borderColor),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = formatAxisDecimal(fat),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
        Row(
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(horizontalScrollState)
        ) {
            snfValues.forEach { snf ->
                val entry = cellMap[fat to snf]
                val rateStr = entry?.let {
                    String.format(Locale.US, "%.2f", it.ratePerLiter.toDouble())
                } ?: "-"
                val fatTag = formatAxisDecimal(fat).replace(".", "_")
                val snfTag = formatAxisDecimal(snf).replace(".", "_")

                Box(
                    modifier = Modifier
                        .width(cellWidth)
                        .height(rowHeight)
                        .border(0.5.dp, borderColor)
                        .clickable { onCellClick(fat, snf, entry) }
                        .testTag("matrix_cell_${fatTag}_${snfTag}"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = rateStr,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (entry != null) FontWeight.Medium else FontWeight.Normal,
                        color = if (entry != null) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                        },
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}

@Composable
fun MatrixCellEditDialog(
    fat: BigDecimal,
    snf: BigDecimal,
    initialRate: BigDecimal?,
    isSubmitting: Boolean,
    errorText: String?,
    onDismiss: () -> Unit,
    onSave: (rateRaw: String) -> Unit
) {
    var rateText by remember(fat, snf) {
        mutableStateOf(
            initialRate?.setScale(2, RoundingMode.HALF_UP)?.toPlainString() ?: ""
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                appString(
                    R.string.rate_matrix_edit_cell_title,
                    formatAxisDecimal(fat),
                    formatAxisDecimal(snf)
                )
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = rateText,
                    onValueChange = { raw -> rateText = sanitizeDecimalText(raw) },
                    label = { Text(appString(R.string.label_rate_per_liter)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("matrix_cell_rate_input")
                )
                errorText?.let { err ->
                    Text(
                        text = err,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(rateText) },
                enabled = !isSubmitting,
                modifier = Modifier.testTag("confirm_matrix_cell_save")
            ) {
                Text(appString(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(appString(R.string.action_cancel))
            }
        }
    )
}

@Composable
fun MatrixGeneratorDialog(
    milkType: MilkType,
    isSubmitting: Boolean,
    errorText: String?,
    onDismiss: () -> Unit,
    onGenerate: (
        baseRateRaw: String,
        fatStartRaw: String,
        fatEndRaw: String,
        snfStartRaw: String,
        snfEndRaw: String,
        fatStepIncRaw: String,
        snfStepIncRaw: String
    ) -> Unit
) {
    val isCow = milkType == MilkType.COW
    var baseRate by remember(milkType) { mutableStateOf(if (isCow) "26.30" else "45.00") }
    var fatStart by remember(milkType) { mutableStateOf(if (isCow) "2.7" else "5.0") }
    var fatEnd by remember(milkType) { mutableStateOf(if (isCow) "4.8" else "8.0") }
    var snfStart by remember(milkType) { mutableStateOf(if (isCow) "7.7" else "8.0") }
    var snfEnd by remember(milkType) { mutableStateOf(if (isCow) "8.6" else "9.0") }
    var fatStepInc by remember(milkType) { mutableStateOf(if (isCow) "0.50" else "0.70") }
    var snfStepInc by remember(milkType) { mutableStateOf(if (isCow) "0.50" else "0.40") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(appString(R.string.rate_matrix_generator_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = baseRate,
                    onValueChange = { baseRate = sanitizeDecimalText(it) },
                    label = { Text(appString(R.string.rate_matrix_base_rate)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("matrix_gen_base_rate")
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = fatStart,
                        onValueChange = { fatStart = sanitizeDecimalText(it) },
                        label = { Text(appString(R.string.rate_matrix_fat_start)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("matrix_gen_fat_start")
                    )
                    OutlinedTextField(
                        value = fatEnd,
                        onValueChange = { fatEnd = sanitizeDecimalText(it) },
                        label = { Text(appString(R.string.rate_matrix_fat_end)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("matrix_gen_fat_end")
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = snfStart,
                        onValueChange = { snfStart = sanitizeDecimalText(it) },
                        label = { Text(appString(R.string.rate_matrix_snf_start)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("matrix_gen_snf_start")
                    )
                    OutlinedTextField(
                        value = snfEnd,
                        onValueChange = { snfEnd = sanitizeDecimalText(it) },
                        label = { Text(appString(R.string.rate_matrix_snf_end)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("matrix_gen_snf_end")
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = fatStepInc,
                        onValueChange = { fatStepInc = sanitizeDecimalText(it) },
                        label = { Text(appString(R.string.rate_matrix_fat_step_inc)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("matrix_gen_fat_inc")
                    )
                    OutlinedTextField(
                        value = snfStepInc,
                        onValueChange = { snfStepInc = sanitizeDecimalText(it) },
                        label = { Text(appString(R.string.rate_matrix_snf_step_inc)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("matrix_gen_snf_inc")
                    )
                }
                errorText?.let { err ->
                    Text(
                        text = err,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onGenerate(baseRate, fatStart, fatEnd, snfStart, snfEnd, fatStepInc, snfStepInc)
                },
                enabled = !isSubmitting,
                modifier = Modifier.testTag("confirm_generate_matrix_button")
            ) {
                Text(appString(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(appString(R.string.action_cancel))
            }
        }
    )
}

@Composable
fun LockedChartEditPromptDialog(
    onDismiss: () -> Unit,
    onCreateEditableVersion: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(appString(R.string.rate_matrix_locked_prompt_title)) },
        text = { Text(appString(R.string.rate_matrix_locked_prompt_desc)) },
        confirmButton = {
            Button(
                onClick = onCreateEditableVersion,
                modifier = Modifier.testTag("confirm_locked_chart_new_version")
            ) {
                Text(appString(R.string.rate_matrix_create_editable_version))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(appString(R.string.action_cancel))
            }
        }
    )
}

fun formatAxisDecimal(value: BigDecimal): String {
    return String.format(Locale.US, "%.1f", value.toDouble())
}

private fun sanitizeDecimalText(raw: String): String {
    val sb = StringBuilder()
    var hasDot = false
    for (ch in raw) {
        if (ch.isDigit()) {
            sb.append(ch)
        } else if ((ch == '.' || ch == ',') && !hasDot) {
            sb.append('.')
            hasDot = true
        }
    }
    return sb.toString()
}

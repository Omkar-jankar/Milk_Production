package com.omkar.dairy.presentation.rates

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.CurrencyRupee
import androidx.compose.material.icons.rounded.Notes
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.omkar.dairy.domain.model.RateEntryMode
import com.omkar.dairy.domain.model.RateEntryStatus
import com.omkar.dairy.presentation.components.DairyFormTextField
import com.omkar.dairy.presentation.components.DairyPrimaryButton
import com.omkar.dairy.presentation.components.InfoBannerCard
import com.omkar.dairy.presentation.components.appString
import com.omkar.dairy.presentation.customers.MilkTypeBadge
import com.omkar.dairy.presentation.theme.OmkarColors
import com.omkar.dairy.utils.DateTimeFormatterUtil

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RateEntryFormScreen(
    viewModel: RateViewModel,
    rateChartId: Long?,
    rateEntryId: Long?,
    onBack: () -> Unit,
    onSavedSuccess: () -> Unit
) {
    val state by viewModel.entryFormState.collectAsStateWithLifecycle()
    var showDatePicker by remember { mutableStateOf(false) }

    LaunchedEffect(rateChartId, rateEntryId) {
        if (rateEntryId != null) {
            viewModel.loadEntryForEdit(rateEntryId)
        } else if (rateChartId != null) {
            viewModel.prepareAddEntry(rateChartId)
        }
    }

    LaunchedEffect(state.savedSuccess) {
        if (state.savedSuccess) {
            viewModel.consumeEntrySavedEvent()
            onSavedSuccess()
        }
    }

    BackHandler {
        viewModel.requestDiscardEntryForm(onBack)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = if (state.isEditMode) {
                            appString(R.string.rate_entry_edit_title)
                        } else {
                            appString(R.string.rate_entry_add_title)
                        }
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = { viewModel.requestDiscardEntryForm(onBack) },
                        modifier = Modifier.testTag("rate_entry_form_back_button")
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
                tonalElevation = 3.dp,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    DairyPrimaryButton(
                        text = appString(R.string.action_save),
                        onClick = viewModel::submitEntryForm,
                        isLoading = state.isSaving,
                        enabled = !state.isLoading,
                        testTag = "rate_entry_save_button"
                    )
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
            if (state.isLoading) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 580.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                        .testTag("rate_entry_form_screen"),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // Chart & Milk Type Context Card
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))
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
                                    text = state.chartName.ifBlank { "-" },
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "${appString(R.string.label_chart_version)} v${state.chartVersion}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            MilkTypeBadge(milkType = state.milkType)
                        }
                    }

                    // Entry Mode Selector (EXACT vs SLAB)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = appString(R.string.label_entry_mode),
                            style = MaterialTheme.typography.labelLarge
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            ModeTile(
                                label = appString(R.string.rate_mode_exact),
                                selected = state.entryMode == RateEntryMode.EXACT,
                                onClick = { viewModel.onEntryModeChanged(RateEntryMode.EXACT) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("entry_mode_EXACT")
                            )
                            ModeTile(
                                label = appString(R.string.rate_mode_slab),
                                selected = state.entryMode == RateEntryMode.SLAB,
                                onClick = { viewModel.onEntryModeChanged(RateEntryMode.SLAB) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("entry_mode_SLAB")
                            )
                        }
                    }

                    // Fat & SNF Inputs
                    Card(
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f))
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            if (state.entryMode == RateEntryMode.EXACT) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    DairyFormTextField(
                                        value = state.fatText,
                                        onValueChange = viewModel::onEntryFatChanged,
                                        label = appString(R.string.label_fat_value),
                                        leadingIcon = Icons.Rounded.Science,
                                        keyboardType = KeyboardType.Decimal,
                                        testTag = "rate_entry_fat_input",
                                        errorText = state.fatError?.let { appString(it) },
                                        modifier = Modifier.weight(1f)
                                    )
                                    DairyFormTextField(
                                        value = state.snfText,
                                        onValueChange = viewModel::onEntrySnfChanged,
                                        label = appString(R.string.label_snf_value),
                                        leadingIcon = Icons.Rounded.Science,
                                        keyboardType = KeyboardType.Decimal,
                                        testTag = "rate_entry_snf_input",
                                        errorText = state.snfError?.let { appString(it) },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            } else {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    DairyFormTextField(
                                        value = state.fatMinText,
                                        onValueChange = viewModel::onEntryFatMinChanged,
                                        label = appString(R.string.label_fat_min),
                                        leadingIcon = Icons.Rounded.Science,
                                        keyboardType = KeyboardType.Decimal,
                                        testTag = "rate_entry_fat_min_input",
                                        errorText = state.fatError?.let { appString(it) },
                                        modifier = Modifier.weight(1f)
                                    )
                                    DairyFormTextField(
                                        value = state.fatMaxText,
                                        onValueChange = viewModel::onEntryFatMaxChanged,
                                        label = appString(R.string.label_fat_max),
                                        leadingIcon = Icons.Rounded.Science,
                                        keyboardType = KeyboardType.Decimal,
                                        testTag = "rate_entry_fat_max_input",
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    DairyFormTextField(
                                        value = state.snfMinText,
                                        onValueChange = viewModel::onEntrySnfMinChanged,
                                        label = appString(R.string.label_snf_min),
                                        leadingIcon = Icons.Rounded.Science,
                                        keyboardType = KeyboardType.Decimal,
                                        testTag = "rate_entry_snf_min_input",
                                        errorText = state.snfError?.let { appString(it) },
                                        modifier = Modifier.weight(1f)
                                    )
                                    DairyFormTextField(
                                        value = state.snfMaxText,
                                        onValueChange = viewModel::onEntrySnfMaxChanged,
                                        label = appString(R.string.label_snf_max),
                                        leadingIcon = Icons.Rounded.Science,
                                        keyboardType = KeyboardType.Decimal,
                                        testTag = "rate_entry_snf_max_input",
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }

                            DairyFormTextField(
                                value = state.rateText,
                                onValueChange = viewModel::onEntryRateChanged,
                                label = appString(R.string.label_rate_rupees),
                                leadingIcon = Icons.Rounded.CurrencyRupee,
                                keyboardType = KeyboardType.Decimal,
                                testTag = "rate_entry_rate_input",
                                errorText = state.rateError?.let { appString(it) }
                            )
                        }
                    }

                    // Effective From Date
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = appString(R.string.label_effective_from),
                            style = MaterialTheme.typography.labelLarge
                        )
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(
                                1.dp,
                                if (state.dateError != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outline
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .minimumInteractiveComponentSize()
                                .clickable { showDatePicker = true }
                                .testTag("rate_entry_date_picker")
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CalendarMonth,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = DateTimeFormatterUtil.formatIndianDate(state.effectiveFromIso),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                        state.dateError?.let { err ->
                            Text(
                                text = appString(err),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(start = 6.dp)
                            )
                        }
                    }

                    // Status Selector
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = appString(R.string.label_customer_status),
                            style = MaterialTheme.typography.labelLarge
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            ModeTile(
                                label = appString(R.string.rate_status_active_entry),
                                selected = state.status == RateEntryStatus.ACTIVE,
                                selectedBg = OmkarColors.SuccessBg,
                                selectedBorder = OmkarColors.SuccessGreen,
                                onClick = { viewModel.onEntryStatusChanged(RateEntryStatus.ACTIVE) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("rate_entry_status_ACTIVE")
                            )
                            ModeTile(
                                label = appString(R.string.rate_status_inactive_entry),
                                selected = state.status == RateEntryStatus.INACTIVE,
                                onClick = { viewModel.onEntryStatusChanged(RateEntryStatus.INACTIVE) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("rate_entry_status_INACTIVE")
                            )
                        }
                    }

                    // Optional Remarks
                    DairyFormTextField(
                        value = state.remarks,
                        onValueChange = viewModel::onEntryRemarksChanged,
                        label = appString(R.string.label_chart_remarks),
                        leadingIcon = Icons.Rounded.Notes,
                        singleLine = false,
                        maxLines = 3,
                        testTag = "rate_entry_remarks_input"
                    )

                    state.formError?.let { errId ->
                        InfoBannerCard(
                            text = appString(errId),
                            icon = Icons.Rounded.WarningAmber,
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.testTag("rate_entry_form_error_banner")
                        )
                    }

                    Spacer(modifier = Modifier.height(16.dp))
                }
            }
        }
    }

    if (showDatePicker) {
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = DateTimeFormatterUtil.isoDateToEpochMillis(state.effectiveFromIso)
                ?: System.currentTimeMillis()
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        pickerState.selectedDateMillis?.let {
                            viewModel.onEntryEffectiveFromSelected(DateTimeFormatterUtil.todayIsoDate(it))
                        }
                        showDatePicker = false
                    }
                ) { Text(appString(R.string.action_ok)) }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) { Text(appString(R.string.action_cancel)) }
            }
        ) {
            DatePicker(state = pickerState)
        }
    }

    if (state.showDiscardDialog) {
        AlertDialog(
            onDismissRequest = viewModel::dismissDiscardEntryDialog,
            title = { Text(appString(R.string.confirm_discard_title)) },
            text = { Text(appString(R.string.confirm_discard_message)) },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.dismissDiscardEntryDialog()
                        onBack()
                    },
                    modifier = Modifier.testTag("confirm_discard_rate_entry")
                ) { Text(appString(R.string.action_discard)) }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissDiscardEntryDialog) {
                    Text(appString(R.string.action_keep_editing))
                }
            }
        )
    }
}

@Composable
private fun ModeTile(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selectedBg: Color = MaterialTheme.colorScheme.primaryContainer,
    selectedBorder: Color = MaterialTheme.colorScheme.primary
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (selected) selectedBg else MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            if (selected) 2.dp else 1.dp,
            if (selected) selectedBorder else MaterialTheme.colorScheme.outline
        ),
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 14.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) selectedBorder else MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

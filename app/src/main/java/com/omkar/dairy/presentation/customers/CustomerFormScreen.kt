package com.omkar.dairy.presentation.customers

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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.HomeWork
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Notes
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.omkar.dairy.domain.model.CustomerStatus
import com.omkar.dairy.domain.model.MilkType
import com.omkar.dairy.presentation.components.DairyFormTextField
import com.omkar.dairy.presentation.components.DairyPasswordField
import com.omkar.dairy.presentation.components.DairyPrimaryButton
import com.omkar.dairy.presentation.components.InfoBannerCard
import com.omkar.dairy.presentation.components.appString
import com.omkar.dairy.utils.DateTimeFormatterUtil

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CustomerFormScreen(
    viewModel: CustomerViewModel,
    customerId: Long?,
    onBack: () -> Unit,
    onSavedSuccess: (Long) -> Unit
) {
    val state by viewModel.formState.collectAsStateWithLifecycle()
    var showDatePicker by remember { mutableStateOf(false) }

    LaunchedEffect(customerId) {
        if (customerId == null) {
            viewModel.prepareAddCustomer()
        } else {
            viewModel.loadCustomerForEdit(customerId)
        }
    }

    LaunchedEffect(state.savedCustomerId) {
        val savedId = state.savedCustomerId
        if (savedId != null) {
            viewModel.consumeSavedEvent()
            onSavedSuccess(savedId)
        }
    }

    BackHandler {
        viewModel.requestDiscardCheck(onBack)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = if (state.isEditMode) appString(R.string.customers_edit_title)
                        else appString(R.string.customers_add_title)
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = { viewModel.requestDiscardCheck(onBack) },
                        modifier = Modifier.testTag("customer_form_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = appString(R.string.action_back)
                        )
                    }
                }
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
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 580.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 14.dp)
                    .testTag("customer_form_screen"),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Auto-Generated Customer ID Banner
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Badge,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Column {
                            Text(
                                text = appString(R.string.label_customer_code),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = state.customerCode,
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.ExtraBold
                                ),
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.testTag("customer_form_code_text")
                            )
                        }
                    }
                }

                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        DairyFormTextField(
                            value = state.customerName,
                            onValueChange = viewModel::onNameChange,
                            label = appString(R.string.label_customer_name),
                            leadingIcon = Icons.Rounded.Person,
                            testTag = "customer_name_input",
                            errorText = state.nameError?.let { appString(it) }
                        )

                        DairyFormTextField(
                            value = state.mobileNumber,
                            onValueChange = viewModel::onMobileChange,
                            label = appString(R.string.label_customer_mobile),
                            leadingIcon = Icons.Rounded.PhoneAndroid,
                            keyboardType = KeyboardType.Number,
                            testTag = "customer_mobile_input",
                            errorText = state.mobileError?.let { appString(it) }
                        )

                        DairyFormTextField(
                            value = state.village,
                            onValueChange = viewModel::onVillageChange,
                            label = appString(R.string.label_customer_village),
                            leadingIcon = Icons.Rounded.HomeWork,
                            testTag = "customer_village_input",
                            errorText = state.villageError?.let { appString(it) }
                        )

                        DairyFormTextField(
                            value = state.fullAddress,
                            onValueChange = viewModel::onAddressChange,
                            label = if (state.isEditMode) {
                                appString(R.string.label_customer_address)
                            } else {
                                appString(R.string.p12_label_customer_address_req)
                            },
                            leadingIcon = Icons.Rounded.LocationOn,
                            singleLine = false,
                            maxLines = 3,
                            testTag = "customer_address_input",
                            errorText = state.addressError?.let { appString(it) }
                        )

                        if (!state.isEditMode) {
                            Text(
                                text = appString(R.string.p12_sec_customer_login_creds),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )

                            DairyPasswordField(
                                value = state.password,
                                onValueChange = viewModel::onPasswordChange,
                                label = appString(R.string.p12_label_customer_password),
                                leadingIcon = Icons.Rounded.Lock,
                                passwordVisible = state.passwordVisible,
                                onToggleVisibility = viewModel::togglePasswordVisibility,
                                enabled = !state.isLoading,
                                testTag = "customer_password_input",
                                errorText = state.passwordError?.let { appString(it) },
                                supportingHint = appString(R.string.password_rules_hint)
                            )

                            DairyPasswordField(
                                value = state.confirmPassword,
                                onValueChange = viewModel::onConfirmPasswordChange,
                                label = appString(R.string.p12_label_customer_confirm_password),
                                leadingIcon = Icons.Rounded.Lock,
                                passwordVisible = state.passwordVisible,
                                onToggleVisibility = viewModel::togglePasswordVisibility,
                                enabled = !state.isLoading,
                                testTag = "customer_confirm_password_input",
                                errorText = state.confirmPasswordError?.let { appString(it) }
                            )
                        }

                        // Milk Type Selector (Cow, Buffalo, Both)
                        Text(
                            text = appString(R.string.label_customer_milk_type),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            MilkType.entries.forEach { type ->
                                FilterChip(
                                    selected = state.milkType == type,
                                    onClick = { viewModel.onMilkTypeChange(type) },
                                    label = { Text(milkTypeLabel(type)) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("milk_type_chip_${type.name}")
                                )
                            }
                        }

                        // Account Start Date Picker Trigger
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showDatePicker = true }
                                .testTag("customer_start_date_picker")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CalendarMonth,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Column {
                                    Text(
                                        text = appString(R.string.label_account_start_date),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = state.accountStartDate,
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                            }
                        }

                        // Status Selector (Active / Inactive)
                        Text(
                            text = appString(R.string.label_customer_status),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            CustomerStatus.entries.forEach { status ->
                                FilterChip(
                                    selected = state.status == status,
                                    onClick = { viewModel.onStatusChange(status) },
                                    label = { Text(customerStatusLabel(status)) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("customer_status_chip_${status.name}")
                                )
                            }
                        }

                        DairyFormTextField(
                            value = state.remarks,
                            onValueChange = viewModel::onRemarksChange,
                            label = appString(R.string.label_customer_remarks),
                            leadingIcon = Icons.Rounded.Notes,
                            singleLine = false,
                            maxLines = 3,
                            testTag = "customer_remarks_input"
                        )

                        state.formError?.let { errId ->
                            InfoBannerCard(
                                text = appString(errId),
                                icon = Icons.Rounded.WarningAmber,
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }

                        Spacer(modifier = Modifier.height(4.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedButton(
                                onClick = { viewModel.requestDiscardCheck(onBack) },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(52.dp)
                                    .testTag("customer_cancel_button")
                            ) {
                                Text(appString(R.string.action_cancel))
                            }
                            Box(modifier = Modifier.weight(1.4f)) {
                                DairyPrimaryButton(
                                    text = if (state.isEditMode) {
                                        appString(R.string.action_update_customer)
                                    } else {
                                        appString(R.string.action_save_customer)
                                    },
                                    onClick = viewModel::onSubmitFormClick,
                                    isLoading = state.isLoading,
                                    testTag = "customer_save_button"
                                )
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(20.dp))
            }
        }
    }

    if (showDatePicker) {
        val datePickerState = rememberDatePickerState()
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        datePickerState.selectedDateMillis?.let { millis ->
                            viewModel.onAccountStartDateChange(DateTimeFormatterUtil.todayIsoDate(millis))
                        }
                        showDatePicker = false
                    }
                ) {
                    Text(appString(R.string.action_ok))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) {
                    Text(appString(R.string.action_cancel))
                }
            }
        ) {
            DatePicker(state = datePickerState)
        }
    }

    if (state.showDiscardDialog) {
        AlertDialog(
            onDismissRequest = viewModel::dismissDiscardDialog,
            title = { Text(appString(R.string.confirm_discard_title)) },
            text = { Text(appString(R.string.confirm_discard_message)) },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.dismissDiscardDialog()
                        onBack()
                    },
                    modifier = Modifier.testTag("confirm_discard_button")
                ) {
                    Text(appString(R.string.action_discard))
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissDiscardDialog) {
                    Text(appString(R.string.action_keep_editing))
                }
            }
        )
    }

    if (state.showSaveEditConfirmDialog) {
        AlertDialog(
            onDismissRequest = viewModel::dismissSaveEditConfirmDialog,
            title = { Text(appString(R.string.confirm_save_edit_title)) },
            text = { Text(appString(R.string.confirm_save_edit_message)) },
            confirmButton = {
                Button(
                    onClick = viewModel::confirmSaveEdit,
                    modifier = Modifier.testTag("confirm_save_edit_button")
                ) {
                    Text(appString(R.string.action_save))
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissSaveEditConfirmDialog) {
                    Text(appString(R.string.action_cancel))
                }
            }
        )
    }
}

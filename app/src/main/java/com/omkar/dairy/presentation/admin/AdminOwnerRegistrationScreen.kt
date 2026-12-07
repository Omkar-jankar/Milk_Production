package com.omkar.dairy.presentation.admin

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LocationCity
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.omkar.dairy.domain.model.AccountStatus
import com.omkar.dairy.domain.model.SubscriptionPaymentStatus
import com.omkar.dairy.domain.model.SubscriptionPlanType
import com.omkar.dairy.presentation.components.DairyFormTextField
import com.omkar.dairy.presentation.components.DairyPasswordField
import com.omkar.dairy.presentation.components.DairyPrimaryButton
import com.omkar.dairy.presentation.components.InfoBannerCard
import com.omkar.dairy.presentation.components.appString

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminOwnerRegistrationScreen(
    viewModel: AdminViewModel,
    editingOwnerId: Long?,
    onBack: () -> Unit,
    onSavedSuccess: (Long) -> Unit
) {
    BackHandler(onBack = onBack)

    val state by viewModel.ownerFormState.collectAsStateWithLifecycle()
    val isEdit = editingOwnerId != null

    LaunchedEffect(editingOwnerId) {
        if (editingOwnerId == null) {
            viewModel.loadForCreate()
        } else {
            viewModel.loadForEdit(editingOwnerId)
        }
    }

    LaunchedEffect(state.savedOwnerId) {
        val savedId = state.savedOwnerId
        if (savedId != null) {
            viewModel.consumeOwnerFormSaved()
            onSavedSuccess(savedId)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        appString(
                            if (isEdit) R.string.p11_owner_edit_title else R.string.p11_owner_reg_title
                        )
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("owner_form_back_button")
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
                    .widthIn(max = 680.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 14.dp)
                    .testTag("admin_owner_form_screen"),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Auto-Generated ID Preview Header
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = "${appString(R.string.p11_label_owner_id)}: ${state.previewOwnerCode}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "${appString(R.string.p11_label_dairy_id)}: ${state.previewDairyCode}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                        Text(
                            text = "${appString(R.string.p11_label_reg_date)}\n${state.registrationDate}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }

                // 1. Personal Information
                SectionHeader(appString(R.string.p11_sec_personal_info))
                SectionCard {
                    DairyFormTextField(
                        value = state.ownerName,
                        onValueChange = viewModel::onFormOwnerNameChange,
                        label = appString(R.string.label_owner_name),
                        leadingIcon = Icons.Rounded.Person,
                        enabled = !state.isLoading,
                        testTag = "admin_form_owner_name",
                        errorText = state.ownerNameError?.let { appString(it) }
                    )
                    DairyFormTextField(
                        value = state.mobileNumber,
                        onValueChange = viewModel::onFormMobileChange,
                        label = appString(R.string.label_mobile_number),
                        leadingIcon = Icons.Rounded.PhoneAndroid,
                        keyboardType = KeyboardType.Number,
                        enabled = !state.isLoading,
                        testTag = "admin_form_mobile",
                        errorText = state.mobileError?.let { appString(it) }
                    )
                    DairyFormTextField(
                        value = state.alternateMobile,
                        onValueChange = viewModel::onFormAltMobileChange,
                        label = appString(R.string.p11_label_alt_mobile),
                        leadingIcon = Icons.Rounded.PhoneAndroid,
                        keyboardType = KeyboardType.Number,
                        enabled = !state.isLoading,
                        testTag = "admin_form_alt_mobile",
                        errorText = state.alternateMobileError?.let { appString(it) }
                    )
                    DairyFormTextField(
                        value = state.email,
                        onValueChange = viewModel::onFormEmailChange,
                        label = appString(R.string.label_email_optional),
                        leadingIcon = Icons.Rounded.Email,
                        keyboardType = KeyboardType.Email,
                        enabled = !state.isLoading,
                        testTag = "admin_form_email",
                        errorText = state.emailError?.let { appString(it) }
                    )
                    DairyFormTextField(
                        value = state.fullAddress,
                        onValueChange = viewModel::onFormAddressChange,
                        label = appString(R.string.p11_label_full_address),
                        leadingIcon = Icons.Rounded.Home,
                        singleLine = false,
                        maxLines = 2,
                        enabled = !state.isLoading,
                        testTag = "admin_form_address",
                        errorText = state.addressError?.let { appString(it) }
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DairyFormTextField(
                            value = state.village,
                            onValueChange = viewModel::onFormVillageChange,
                            label = appString(R.string.label_village),
                            leadingIcon = Icons.Rounded.LocationCity,
                            enabled = !state.isLoading,
                            modifier = Modifier.weight(1f),
                            testTag = "admin_form_village",
                            errorText = state.villageError?.let { appString(it) }
                        )
                        DairyFormTextField(
                            value = state.taluka,
                            onValueChange = viewModel::onFormTalukaChange,
                            label = appString(R.string.label_taluka),
                            leadingIcon = Icons.Rounded.LocationCity,
                            enabled = !state.isLoading,
                            modifier = Modifier.weight(1f),
                            testTag = "admin_form_taluka",
                            errorText = state.talukaError?.let { appString(it) }
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DairyFormTextField(
                            value = state.district,
                            onValueChange = viewModel::onFormDistrictChange,
                            label = appString(R.string.label_district),
                            leadingIcon = Icons.Rounded.LocationCity,
                            enabled = !state.isLoading,
                            modifier = Modifier.weight(1f),
                            testTag = "admin_form_district",
                            errorText = state.districtError?.let { appString(it) }
                        )
                        DairyFormTextField(
                            value = state.state,
                            onValueChange = viewModel::onFormStateChange,
                            label = appString(R.string.label_state),
                            leadingIcon = Icons.Rounded.LocationCity,
                            enabled = !state.isLoading,
                            modifier = Modifier.weight(1f),
                            testTag = "admin_form_state",
                            errorText = state.stateError?.let { appString(it) }
                        )
                    }
                }

                // 2. Dairy Information
                SectionHeader(appString(R.string.p11_sec_dairy_info))
                SectionCard {
                    DairyFormTextField(
                        value = state.dairyName,
                        onValueChange = viewModel::onFormDairyNameChange,
                        label = appString(R.string.label_dairy_name),
                        leadingIcon = Icons.Rounded.Storefront,
                        enabled = !state.isLoading,
                        testTag = "admin_form_dairy_name",
                        errorText = state.dairyNameError?.let { appString(it) }
                    )
                    DairyFormTextField(
                        value = state.dairyCode,
                        onValueChange = viewModel::onFormDairyCodeChange,
                        label = appString(R.string.label_dairy_code),
                        leadingIcon = Icons.Rounded.Badge,
                        enabled = !state.isLoading,
                        testTag = "admin_form_dairy_code"
                    )
                    DairyFormTextField(
                        value = state.dairyContactNumber,
                        onValueChange = viewModel::onFormDairyContactChange,
                        label = appString(R.string.p11_label_dairy_contact),
                        leadingIcon = Icons.Rounded.PhoneAndroid,
                        keyboardType = KeyboardType.Number,
                        enabled = !state.isLoading,
                        testTag = "admin_form_dairy_contact",
                        errorText = state.dairyContactError?.let { appString(it) }
                    )
                }

                // 3. Account & Credentials
                SectionHeader(appString(R.string.p11_sec_account_info))
                SectionCard {
                    Text(
                        text = appString(R.string.p11_label_initial_status),
                        style = MaterialTheme.typography.labelLarge
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AccountStatus.entries.forEach { st ->
                            val labelRes = when (st) {
                                AccountStatus.ACTIVE -> R.string.p11_status_active
                                AccountStatus.INACTIVE -> R.string.p11_status_inactive
                                AccountStatus.SUSPENDED -> R.string.p11_status_suspended
                            }
                            FilterChip(
                                selected = state.accountStatus == st,
                                onClick = { viewModel.onFormStatusChange(st) },
                                label = { Text(appString(labelRes)) },
                                modifier = Modifier.testTag("admin_form_status_${st.name}")
                            )
                        }
                    }

                    if (!isEdit) {
                        DairyPasswordField(
                            value = state.password,
                            onValueChange = viewModel::onFormPasswordChange,
                            label = appString(R.string.p11_label_temp_password),
                            leadingIcon = Icons.Rounded.Lock,
                            passwordVisible = state.passwordVisible,
                            onToggleVisibility = viewModel::toggleFormPasswordVisibility,
                            enabled = !state.isLoading,
                            testTag = "admin_form_password",
                            errorText = state.passwordError?.let { appString(it) },
                            supportingHint = appString(R.string.password_rules_hint)
                        )
                        DairyPasswordField(
                            value = state.confirmPassword,
                            onValueChange = viewModel::onFormConfirmPasswordChange,
                            label = appString(R.string.label_confirm_password),
                            leadingIcon = Icons.Rounded.Lock,
                            passwordVisible = state.passwordVisible,
                            onToggleVisibility = viewModel::toggleFormPasswordVisibility,
                            enabled = !state.isLoading,
                            testTag = "admin_form_confirm_password",
                            errorText = state.confirmPasswordError?.let { appString(it) }
                        )
                    }
                }

                // 4. Subscription Details
                SectionHeader(appString(R.string.p11_sec_subscription_info))
                SectionCard {
                    Text(
                        text = appString(R.string.p11_label_plan_type),
                        style = MaterialTheme.typography.labelLarge
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SubscriptionPlanType.entries.forEach { plan ->
                            val labelRes = when (plan) {
                                SubscriptionPlanType.MONTHLY -> R.string.p11_plan_monthly
                                SubscriptionPlanType.YEARLY -> R.string.p11_plan_yearly
                                SubscriptionPlanType.LIFETIME -> R.string.p11_plan_lifetime
                            }
                            FilterChip(
                                selected = state.planType == plan,
                                onClick = { viewModel.onFormPlanTypeChange(plan) },
                                label = { Text(appString(labelRes)) },
                                modifier = Modifier.testTag("admin_form_plan_${plan.name}")
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DairyFormTextField(
                            value = state.validFrom,
                            onValueChange = viewModel::onFormValidFromChange,
                            label = appString(R.string.p11_label_valid_from),
                            leadingIcon = Icons.Rounded.CalendarMonth,
                            enabled = !state.isLoading,
                            modifier = Modifier.weight(1f),
                            testTag = "admin_form_valid_from",
                            errorText = state.validFromError?.let { appString(it) }
                        )
                        if (state.planType != SubscriptionPlanType.LIFETIME) {
                            DairyFormTextField(
                                value = state.validTill,
                                onValueChange = viewModel::onFormValidTillChange,
                                label = appString(R.string.p11_label_valid_till),
                                leadingIcon = Icons.Rounded.CalendarMonth,
                                enabled = !state.isLoading,
                                modifier = Modifier.weight(1f),
                                testTag = "admin_form_valid_till",
                                errorText = state.validTillError?.let { appString(it) }
                            )
                        }
                    }

                    Text(
                        text = appString(R.string.p11_label_payment_status),
                        style = MaterialTheme.typography.labelLarge
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SubscriptionPaymentStatus.entries.forEach { pay ->
                            val labelRes = when (pay) {
                                SubscriptionPaymentStatus.PAID -> R.string.p11_pay_paid
                                SubscriptionPaymentStatus.PENDING -> R.string.p11_pay_pending
                                SubscriptionPaymentStatus.NOT_APPLICABLE -> R.string.p11_pay_na
                            }
                            FilterChip(
                                selected = state.paymentStatus == pay,
                                onClick = { viewModel.onFormPaymentStatusChange(pay) },
                                label = { Text(appString(labelRes)) },
                                modifier = Modifier.testTag("admin_form_payment_${pay.name}")
                            )
                        }
                    }
                }

                state.formError?.let { errId ->
                    InfoBannerCard(
                        text = appString(errId),
                        icon = Icons.Rounded.Security,
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer
                    )
                }

                DairyPrimaryButton(
                    text = appString(if (isEdit) R.string.p11_btn_update_owner else R.string.p11_btn_register_owner),
                    onClick = viewModel::submitOwnerForm,
                    isLoading = state.isLoading,
                    testTag = "admin_form_submit_button"
                )

                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary
    )
}

@Composable
private fun SectionCard(content: @Composable () -> Unit) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            content()
        }
    }
}

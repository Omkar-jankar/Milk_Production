package com.omkar.dairy.presentation.admin

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PauseCircle
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.omkar.dairy.domain.model.AccountStatus
import com.omkar.dairy.domain.model.CustomerStatus
import com.omkar.dairy.domain.model.SubscriptionPaymentStatus
import com.omkar.dairy.domain.model.SubscriptionPlanType
import com.omkar.dairy.domain.usecase.ValidationUseCases
import com.omkar.dairy.presentation.components.DairyPasswordField
import com.omkar.dairy.presentation.components.InfoBannerCard
import com.omkar.dairy.presentation.components.appString
import com.omkar.dairy.presentation.theme.OmkarColors

private enum class DetailDialogType {
    NONE,
    CHANGE_STATUS,
    RESET_PASSWORD,
    DELETE_OWNER
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminOwnerDetailScreen(
    viewModel: AdminViewModel,
    ownerId: Long,
    onBack: () -> Unit,
    onEditOwner: (Long) -> Unit
) {
    BackHandler(onBack = onBack)

    val detail by viewModel.selectedOwnerDetail.collectAsStateWithLifecycle()
    val ownerCustomersFlow = remember(ownerId) { viewModel.observeCustomersForOwner(ownerId) }
    val ownerCustomers by ownerCustomersFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val actionErrorRes by viewModel.detailActionError.collectAsStateWithLifecycle()
    val deletedSuccess by viewModel.ownerDeletedSuccess.collectAsStateWithLifecycle()
    val snackbarMessageRes by viewModel.snackbarMessageRes.collectAsStateWithLifecycle()

    var activeDialog by remember { mutableStateOf(DetailDialogType.NONE) }
    var targetStatus by remember { mutableStateOf(AccountStatus.ACTIVE) }
    var reasonInput by remember { mutableStateOf("") }
    var newPassword by remember { mutableStateOf("") }
    var confirmNewPassword by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var dialogPasswordError by remember { mutableStateOf<Int?>(null) }

    val snackbarHostState = remember { SnackbarHostState() }
    val snackbarText = snackbarMessageRes?.let { appString(it) }

    LaunchedEffect(ownerId) {
        viewModel.loadOwnerDetail(ownerId)
    }

    LaunchedEffect(snackbarText) {
        if (snackbarText != null) {
            snackbarHostState.showSnackbar(snackbarText)
            viewModel.consumeSnackbar()
        }
    }

    LaunchedEffect(deletedSuccess) {
        if (deletedSuccess) {
            viewModel.consumeOwnerDeleted()
            onBack()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(appString(R.string.p11_owner_detail_title)) },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("owner_detail_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = appString(R.string.action_back)
                        )
                    }
                },
                actions = {
                    detail?.let {
                        IconButton(
                            onClick = { onEditOwner(it.owner.ownerId) },
                            modifier = Modifier.testTag("owner_detail_edit_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Edit,
                                contentDescription = appString(R.string.p11_action_edit_owner)
                            )
                        }
                    }
                }
            )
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
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 680.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 14.dp)
                    .testTag("admin_owner_detail_screen"),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                actionErrorRes?.let { errRes ->
                    InfoBannerCard(
                        text = appString(errRes),
                        icon = Icons.Rounded.Security,
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer
                    )
                }

                val record = detail
                if (record != null) {
                    val owner = record.owner
                    val dairy = record.dairyProfile
                    val sub = record.subscription

                    // Header card
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = owner.ownerName,
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = "${owner.ownerCode} • ${owner.tenantDairyId}",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                AccountStatusBadge(owner.accountStatus)
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
                            DetailRow(appString(R.string.label_mobile_number), owner.mobileNumber)
                            owner.alternateMobile?.let {
                                DetailRow(appString(R.string.p11_label_alt_mobile), it)
                            }
                            owner.email?.let {
                                DetailRow(appString(R.string.label_email_optional), it)
                            }
                            DetailRow(appString(R.string.p11_label_reg_date), owner.registrationDate.ifBlank { "-" })
                            DetailRow(
                                appString(R.string.p11_label_full_address),
                                listOfNotNull(
                                    owner.fullAddress?.takeIf { it.isNotBlank() },
                                    owner.village.takeIf { it.isNotBlank() },
                                    owner.taluka.takeIf { it.isNotBlank() },
                                    owner.district.takeIf { it.isNotBlank() },
                                    owner.state.takeIf { it.isNotBlank() }
                                ).joinToString(", ").ifBlank { "-" }
                            )
                        }
                    }

                    // Dairy & Subscription card
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = appString(R.string.p11_sec_dairy_info),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            DetailRow(appString(R.string.label_dairy_name), dairy?.dairyName ?: "-")
                            DetailRow(appString(R.string.label_dairy_code), dairy?.dairyCode ?: "-")
                            DetailRow(appString(R.string.p11_label_dairy_contact), dairy?.contactNumber ?: owner.mobileNumber)

                            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))

                            Text(
                                text = appString(R.string.p11_sec_subscription_info),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            val planText = when (sub?.planType) {
                                SubscriptionPlanType.MONTHLY -> appString(R.string.p11_plan_monthly)
                                SubscriptionPlanType.YEARLY -> appString(R.string.p11_plan_yearly)
                                SubscriptionPlanType.LIFETIME -> appString(R.string.p11_plan_lifetime)
                                null -> "-"
                            }
                            val payText = when (sub?.paymentStatus) {
                                SubscriptionPaymentStatus.PAID -> appString(R.string.p11_pay_paid)
                                SubscriptionPaymentStatus.PENDING -> appString(R.string.p11_pay_pending)
                                SubscriptionPaymentStatus.NOT_APPLICABLE -> appString(R.string.p11_pay_na)
                                null -> "-"
                            }
                            DetailRow(appString(R.string.p11_label_plan_type), planText)
                            DetailRow(appString(R.string.p11_label_valid_from), sub?.validFrom ?: "-")
                            DetailRow(appString(R.string.p11_label_valid_till), sub?.validTill ?: appString(R.string.p11_plan_lifetime))
                            DetailRow(appString(R.string.p11_label_payment_status), payText)
                        }
                    }

                    // Linked Data Summary Card
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = appString(R.string.p11_linked_data_summary),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = appString(R.string.p11_linked_customers_count, record.linkedCustomerCount),
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Text(
                                text = appString(R.string.p11_linked_collections_count, record.linkedCollectionCount),
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Text(
                                text = appString(R.string.p11_linked_ledger_count, record.linkedLedgerTransactionCount),
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }

                    // Phase 12: Read-Only Customer Inspection for This Dairy
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("admin_owner_customers_card")
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = appString(R.string.p12_admin_owner_customers_title, ownerCustomers.size),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            if (ownerCustomers.isEmpty()) {
                                Text(
                                    text = appString(R.string.p12_admin_owner_customers_empty),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                ownerCustomers.forEachIndexed { idx, item ->
                                    val c = item.customer
                                    val loginEnabled = item.authAccount?.loginEnabled == true
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 4.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "${c.customerCode} • ${c.customerName}",
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            Text(
                                                text = "${c.mobileNumber} • ${c.milkType.name} • ${
                                                    if (c.status == CustomerStatus.ACTIVE) "ACTIVE" else "INACTIVE"
                                                }",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = if (loginEnabled) OmkarColors.SuccessBg else OmkarColors.WarningBg
                                        ) {
                                            Text(
                                                text = if (loginEnabled) {
                                                    appString(R.string.p12_login_status_enabled)
                                                } else {
                                                    appString(R.string.p12_login_status_disabled)
                                                },
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = if (loginEnabled) OmkarColors.SuccessGreen else OmkarColors.WarningAmber,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                            )
                                        }
                                    }
                                    if (idx < ownerCustomers.lastIndex) {
                                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                                    }
                                }
                            }
                        }
                    }

                    // Lifecycle & Action Controls
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (owner.accountStatus != AccountStatus.ACTIVE) {
                            Button(
                                onClick = {
                                    targetStatus = AccountStatus.ACTIVE
                                    reasonInput = ""
                                    viewModel.consumeDetailActionError()
                                    activeDialog = DetailDialogType.CHANGE_STATUS
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = OmkarColors.SuccessGreen),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("owner_detail_activate_button")
                            ) {
                                Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.size(4.dp))
                                Text(appString(R.string.p11_action_activate))
                            }
                        }
                        if (owner.accountStatus != AccountStatus.INACTIVE) {
                            OutlinedButton(
                                onClick = {
                                    targetStatus = AccountStatus.INACTIVE
                                    reasonInput = ""
                                    viewModel.consumeDetailActionError()
                                    activeDialog = DetailDialogType.CHANGE_STATUS
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("owner_detail_deactivate_button")
                            ) {
                                Icon(Icons.Rounded.PauseCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.size(4.dp))
                                Text(appString(R.string.p11_action_deactivate))
                            }
                        }
                        if (owner.accountStatus != AccountStatus.SUSPENDED) {
                            OutlinedButton(
                                onClick = {
                                    targetStatus = AccountStatus.SUSPENDED
                                    reasonInput = ""
                                    viewModel.consumeDetailActionError()
                                    activeDialog = DetailDialogType.CHANGE_STATUS
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("owner_detail_suspend_button")
                            ) {
                                Icon(Icons.Rounded.Block, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.size(4.dp))
                                Text(appString(R.string.p11_action_suspend))
                            }
                        }
                    }

                    OutlinedButton(
                        onClick = {
                            newPassword = ""
                            confirmNewPassword = ""
                            dialogPasswordError = null
                            viewModel.consumeDetailActionError()
                            activeDialog = DetailDialogType.RESET_PASSWORD
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("owner_detail_reset_pw_button")
                    ) {
                        Icon(Icons.Rounded.Key, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.size(8.dp))
                        Text(appString(R.string.p11_action_reset_owner_password))
                    }

                    Button(
                        onClick = {
                            reasonInput = ""
                            viewModel.consumeDetailActionError()
                            activeDialog = DetailDialogType.DELETE_OWNER
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("owner_detail_delete_button")
                    ) {
                        Icon(Icons.Rounded.DeleteForever, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.size(8.dp))
                        Text(appString(R.string.p11_action_delete_owner))
                    }
                }
            }
        }
    }

    when (activeDialog) {
        DetailDialogType.NONE -> Unit

        DetailDialogType.CHANGE_STATUS -> {
            val statusLabel = when (targetStatus) {
                AccountStatus.ACTIVE -> appString(R.string.p11_status_active)
                AccountStatus.INACTIVE -> appString(R.string.p11_status_inactive)
                AccountStatus.SUSPENDED -> appString(R.string.p11_status_suspended)
            }
            AlertDialog(
                onDismissRequest = { activeDialog = DetailDialogType.NONE },
                title = { Text("${appString(R.string.p11_dialog_status_title)} → $statusLabel") },
                text = {
                    OutlinedTextField(
                        value = reasonInput,
                        onValueChange = { reasonInput = it },
                        label = { Text(appString(R.string.p11_dialog_reason_hint)) },
                        singleLine = false,
                        maxLines = 3,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("owner_status_reason_input")
                    )
                },
                confirmButton = {
                    Button(
                        onClick = {
                            viewModel.changeOwnerStatus(ownerId, targetStatus, reasonInput)
                            activeDialog = DetailDialogType.NONE
                        },
                        modifier = Modifier.testTag("owner_status_confirm_button")
                    ) {
                        Text(appString(R.string.action_save))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { activeDialog = DetailDialogType.NONE }) {
                        Text(appString(R.string.action_cancel))
                    }
                }
            )
        }

        DetailDialogType.RESET_PASSWORD -> {
            AlertDialog(
                onDismissRequest = { activeDialog = DetailDialogType.NONE },
                icon = { Icon(Icons.Rounded.Key, contentDescription = null) },
                title = { Text(appString(R.string.p11_dialog_reset_pw_title)) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        DairyPasswordField(
                            value = newPassword,
                            onValueChange = {
                                newPassword = it
                                dialogPasswordError = null
                            },
                            label = appString(R.string.label_new_password),
                            leadingIcon = Icons.Rounded.Lock,
                            passwordVisible = passwordVisible,
                            onToggleVisibility = { passwordVisible = !passwordVisible },
                            testTag = "admin_reset_pw_input",
                            supportingHint = appString(R.string.password_rules_hint)
                        )
                        DairyPasswordField(
                            value = confirmNewPassword,
                            onValueChange = {
                                confirmNewPassword = it
                                dialogPasswordError = null
                            },
                            label = appString(R.string.label_confirm_new_password),
                            leadingIcon = Icons.Rounded.Lock,
                            passwordVisible = passwordVisible,
                            onToggleVisibility = { passwordVisible = !passwordVisible },
                            testTag = "admin_reset_confirm_pw_input"
                        )
                        dialogPasswordError?.let { err ->
                            Text(
                                text = appString(err),
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            when {
                                !ValidationUseCases.validatePasswordStrength(newPassword) -> {
                                    dialogPasswordError = R.string.err_password_weak
                                }
                                newPassword != confirmNewPassword -> {
                                    dialogPasswordError = R.string.err_password_mismatch
                                }
                                else -> {
                                    viewModel.resetOwnerPassword(ownerId, newPassword) {
                                        activeDialog = DetailDialogType.NONE
                                    }
                                }
                            }
                        },
                        modifier = Modifier.testTag("admin_reset_pw_confirm_button")
                    ) {
                        Text(appString(R.string.action_save))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { activeDialog = DetailDialogType.NONE }) {
                        Text(appString(R.string.action_cancel))
                    }
                }
            )
        }

        DetailDialogType.DELETE_OWNER -> {
            AlertDialog(
                onDismissRequest = { activeDialog = DetailDialogType.NONE },
                icon = {
                    Icon(
                        imageVector = Icons.Rounded.DeleteForever,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error
                    )
                },
                title = { Text(appString(R.string.p11_dialog_delete_owner_title)) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = appString(R.string.p11_dialog_delete_owner_warn),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedTextField(
                            value = reasonInput,
                            onValueChange = { reasonInput = it },
                            label = { Text(appString(R.string.p11_dialog_reason_hint)) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("admin_delete_reason_input")
                        )
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            if (reasonInput.trim().isNotEmpty()) {
                                viewModel.deleteOwnerSafely(ownerId, reasonInput)
                                activeDialog = DetailDialogType.NONE
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier.testTag("admin_delete_confirm_button")
                    ) {
                        Text(appString(R.string.p11_action_delete_owner))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { activeDialog = DetailDialogType.NONE }) {
                        Text(appString(R.string.action_cancel))
                    }
                }
            )
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = "$label:",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(0.42f)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(0.58f)
        )
    }
}

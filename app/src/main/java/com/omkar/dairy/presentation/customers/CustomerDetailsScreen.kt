package com.omkar.dairy.presentation.customers

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Assessment
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Grass
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.PauseCircleOutline
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Upcoming
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.omkar.dairy.domain.model.AppSettings
import com.omkar.dairy.domain.model.Customer
import com.omkar.dairy.domain.model.CustomerStatus
import com.omkar.dairy.presentation.components.appString
import com.omkar.dairy.presentation.theme.OmkarColors
import com.omkar.dairy.utils.DateTimeFormatterUtil
import kotlinx.coroutines.launch

private data class FutureCustomerSection(
    @StringRes val titleRes: Int,
    val icon: ImageVector
)

private val FUTURE_CUSTOMER_SECTIONS = listOf(
    FutureCustomerSection(R.string.future_milk_history, Icons.Rounded.WaterDrop),
    FutureCustomerSection(R.string.future_customer_ledger, Icons.Rounded.ReceiptLong),
    FutureCustomerSection(R.string.future_advance_details, Icons.Rounded.AccountBalanceWallet),
    FutureCustomerSection(R.string.future_payment_history, Icons.Rounded.Payments),
    FutureCustomerSection(R.string.future_feed_ledger, Icons.Rounded.Grass),
    FutureCustomerSection(R.string.future_monthly_report, Icons.Rounded.Assessment)
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CustomerDetailsScreen(
    viewModel: CustomerViewModel,
    customerId: Long,
    settings: AppSettings,
    onBack: () -> Unit,
    onEditCustomer: (Long) -> Unit,
    onOpenCustomerCollectionHistory: (Long) -> Unit,
    onOpenCustomerLedger: (Long) -> Unit = {},
    onOpenCustomerAdvances: (Long) -> Unit = {},
    onOpenCustomerPayments: (Long) -> Unit = {},
    onOpenMonthlyStatementPdf: (Long) -> Unit = {},
    onOpenCustomerReceipts: (Long) -> Unit = {}
) {
    val detailsFlow = remember(customerId) { viewModel.observeCustomerDetails(customerId) }
    val state by detailsFlow.collectAsStateWithLifecycle(initialValue = CustomerDetailsUiState())
    val statusFeedback by viewModel.statusFeedback.collectAsStateWithLifecycle()
    val authActionError by viewModel.authActionError.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var showStatusConfirmDialog by remember { mutableStateOf(false) }
    var showShareSheet by remember { mutableStateOf(false) }
    var selectedFutureSection by remember { mutableStateOf<FutureCustomerSection?>(null) }
    var showSoftDeleteDialog by remember { mutableStateOf(false) }
    var softDeleteReason by remember { mutableStateOf("") }
    var softDeleteReasonError by remember { mutableStateOf(false) }
    var showEnableLoginDialog by remember { mutableStateOf(false) }
    var showResetCustomerPasswordDialog by remember { mutableStateOf(false) }

    val feedbackText = statusFeedback?.let { appString(it) }
    LaunchedEffect(feedbackText) {
        if (feedbackText != null) {
            snackbarHostState.showSnackbar(feedbackText)
            viewModel.consumeStatusFeedback()
        }
    }

    val dialerErrorText = appString(R.string.err_dialer_unavailable)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(appString(R.string.customers_details_title)) },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("customer_details_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = appString(R.string.action_back)
                        )
                    }
                },
                actions = {
                    state.customer?.let { customer ->
                        IconButton(
                            onClick = { onEditCustomer(customer.customerId) },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("customer_details_edit_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Edit,
                                contentDescription = appString(R.string.action_edit),
                                tint = MaterialTheme.colorScheme.primary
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
            when {
                state.isLoading -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                    }
                }

                state.customer == null -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(appString(R.string.err_customer_not_found))
                    }
                }

                else -> {
                    val customer = state.customer!!
                    val langCode = settings.language.code

                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 620.dp)
                            .testTag("customer_details_screen"),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        // Header Profile Card
                        item {
                            CustomerProfileHeaderCard(customer = customer, langCode = langCode)
                        }

                        // Phase 12: Customer Portal Login Management
                        item {
                            CustomerLoginManagementCard(
                                customer = customer,
                                authAccount = state.authAccount,
                                langCode = langCode,
                                onOpenEnableLoginDialog = {
                                    viewModel.consumeAuthActionError()
                                    showEnableLoginDialog = true
                                },
                                onOpenResetPasswordDialog = {
                                    viewModel.consumeAuthActionError()
                                    showResetCustomerPasswordDialog = true
                                }
                            )
                        }

                        // Quick Actions: Call, Share, Edit, Activate/Deactivate
                        item {
                            Text(
                                text = appString(R.string.section_customer_actions),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = {
                                        val ok = CustomerContactHelper.dialCustomer(context, customer.mobileNumber)
                                        if (!ok) {
                                            scope.launch { snackbarHostState.showSnackbar(dialerErrorText) }
                                        }
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("call_customer_button")
                                ) {
                                    Icon(Icons.Rounded.Call, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(appString(R.string.action_call_customer))
                                }
                                OutlinedButton(
                                    onClick = { showShareSheet = true },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("share_customer_button")
                                ) {
                                    Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(appString(R.string.action_share_customer))
                                }
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = { onEditCustomer(customer.customerId) },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("edit_customer_action_button")
                                ) {
                                    Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(appString(R.string.action_edit))
                                }

                                val isActive = customer.status == CustomerStatus.ACTIVE
                                OutlinedButton(
                                    onClick = { showStatusConfirmDialog = true },
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        contentColor = if (isActive) OmkarColors.ErrorRed else OmkarColors.SuccessGreen
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("toggle_customer_status_button")
                                ) {
                                    Icon(
                                        imageVector = if (isActive) {
                                            Icons.Rounded.PauseCircleOutline
                                        } else {
                                            Icons.Rounded.CheckCircleOutline
                                        },
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = if (isActive) {
                                            appString(R.string.action_deactivate_customer)
                                        } else {
                                            appString(R.string.action_activate_customer)
                                        }
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = { onOpenCustomerReceipts(customer.customerId) },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("customer_details_receipts_button")
                                ) {
                                    Icon(Icons.Rounded.ReceiptLong, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(appString(R.string.action_receipt_history))
                                }
                                OutlinedButton(
                                    onClick = { onOpenMonthlyStatementPdf(customer.customerId) },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("customer_details_monthly_pdf_button")
                                ) {
                                    Icon(Icons.Rounded.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(appString(R.string.action_monthly_statement_pdf))
                                }
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            OutlinedButton(
                                onClick = {
                                    softDeleteReason = ""
                                    softDeleteReasonError = false
                                    showSoftDeleteDialog = true
                                },
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = MaterialTheme.colorScheme.error
                                ),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.7f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .minimumInteractiveComponentSize()
                                    .testTag("customer_soft_delete_button")
                            ) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(appString(R.string.p9_action_move_to_bin))
                            }
                        }

                        // Future Ledger & History Placeholders
                        item {
                            Text(
                                text = appString(R.string.section_future_ledgers),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column {
                                    FUTURE_CUSTOMER_SECTIONS.forEachIndexed { idx, section ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .minimumInteractiveComponentSize()
                                                .clickable {
                                                    when (section.titleRes) {
                                                        R.string.future_milk_history -> onOpenCustomerCollectionHistory(customer.customerId)
                                                        R.string.future_customer_ledger -> onOpenCustomerLedger(customer.customerId)
                                                        R.string.future_advance_details -> onOpenCustomerAdvances(customer.customerId)
                                                        R.string.future_payment_history -> onOpenCustomerPayments(customer.customerId)
                                                        R.string.future_monthly_report -> onOpenMonthlyStatementPdf(customer.customerId)
                                                        else -> selectedFutureSection = section
                                                    }
                                                }
                                                .padding(horizontal = 14.dp, vertical = 12.dp)
                                                .testTag("future_section_${idx}"),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(36.dp)
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(
                                                    imageVector = section.icon,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(20.dp)
                                                )
                                            }
                                            Text(
                                                text = appString(section.titleRes),
                                                style = MaterialTheme.typography.bodyLarge,
                                                fontWeight = FontWeight.Medium,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        if (idx < FUTURE_CUSTOMER_SECTIONS.lastIndex) {
                                            HorizontalDivider(
                                                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Customer Audit / Activity History
                        item {
                            Text(
                                text = appString(R.string.section_customer_audit),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(14.dp)) {
                                    if (state.activities.isEmpty()) {
                                        Text(
                                            text = appString(R.string.activity_empty),
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    } else {
                                        state.activities.forEachIndexed { idx, item ->
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(vertical = 6.dp),
                                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                                verticalAlignment = Alignment.Top
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.History,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = item.description,
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        fontWeight = FontWeight.Medium
                                                    )
                                                    Text(
                                                        text = DateTimeFormatterUtil.formatTimestamp(
                                                            item.createdAt,
                                                            langCode
                                                        ),
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                            }
                                            if (idx < state.activities.lastIndex) {
                                                HorizontalDivider(
                                                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.height(14.dp))
                        }

                        // Phase 12: Customer Auth & Security Audit History
                        item {
                            CustomerAuthAuditHistorySection(
                                auditLogs = state.authAuditLogs,
                                langCode = langCode
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                        }
                    }

                    // Activate / Deactivate Confirmation
                    if (showStatusConfirmDialog) {
                        val isActive = customer.status == CustomerStatus.ACTIVE
                        AlertDialog(
                            onDismissRequest = { showStatusConfirmDialog = false },
                            title = {
                                Text(
                                    if (isActive) appString(R.string.confirm_deactivate_title)
                                    else appString(R.string.confirm_activate_title)
                                )
                            },
                            text = {
                                Text(
                                    if (isActive) appString(R.string.confirm_deactivate_message)
                                    else appString(R.string.confirm_activate_message)
                                )
                            },
                            confirmButton = {
                                Button(
                                    onClick = {
                                        showStatusConfirmDialog = false
                                        viewModel.toggleCustomerStatus(customer)
                                    },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (isActive) {
                                            MaterialTheme.colorScheme.error
                                        } else {
                                            MaterialTheme.colorScheme.primary
                                        }
                                    ),
                                    modifier = Modifier.testTag("confirm_toggle_status_button")
                                ) {
                                    Text(
                                        if (isActive) appString(R.string.action_deactivate_customer)
                                        else appString(R.string.action_activate_customer)
                                    )
                                }
                            },
                            dismissButton = {
                                TextButton(onClick = { showStatusConfirmDialog = false }) {
                                    Text(appString(R.string.action_cancel))
                                }
                            }
                        )
                    }

                    // Share Bottom Sheet (WhatsApp + Android Share Sheet)
                    if (showShareSheet) {
                        ModalBottomSheet(onDismissRequest = { showShareSheet = false }) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = appString(R.string.action_share_customer),
                                    style = MaterialTheme.typography.titleLarge
                                )
                                Button(
                                    onClick = {
                                        showShareSheet = false
                                        val msg = CustomerContactHelper.buildMarathiShareText(context, customer)
                                        CustomerContactHelper.shareViaWhatsApp(context, msg)
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("share_whatsapp_button")
                                ) {
                                    Text(appString(R.string.action_share_whatsapp))
                                }
                                OutlinedButton(
                                    onClick = {
                                        showShareSheet = false
                                        val msg = CustomerContactHelper.buildMarathiShareText(context, customer)
                                        CustomerContactHelper.shareViaChooser(context, msg)
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("share_chooser_button")
                                ) {
                                    Text(appString(R.string.action_share_other))
                                }
                                Spacer(modifier = Modifier.height(14.dp))
                            }
                        }
                    }

                    // Future Section Placeholder Dialog
                    selectedFutureSection?.let { section ->
                        AlertDialog(
                            onDismissRequest = { selectedFutureSection = null },
                            icon = {
                                Icon(
                                    imageVector = Icons.Rounded.Upcoming,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            },
                            title = { Text(appString(section.titleRes)) },
                            text = { Text(appString(R.string.msg_future_customer_section_phase)) },
                            confirmButton = {
                                Button(onClick = { selectedFutureSection = null }) {
                                    Text(appString(R.string.action_ok))
                                }
                            }
                        )
                    }

                    if (showSoftDeleteDialog) {
                        AlertDialog(
                            onDismissRequest = { showSoftDeleteDialog = false },
                            icon = {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error
                                )
                            },
                            title = { Text(appString(R.string.p9_dialog_soft_delete_title)) },
                            text = {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        text = "${customer.customerCode} • ${customer.customerName}",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                    OutlinedTextField(
                                        value = softDeleteReason,
                                        onValueChange = {
                                            softDeleteReason = it
                                            softDeleteReasonError = false
                                        },
                                        label = { Text(appString(R.string.p9_dialog_reason_label)) },
                                        isError = softDeleteReasonError,
                                        supportingText = if (softDeleteReasonError) {
                                            { Text(appString(R.string.p9_dialog_reason_required)) }
                                        } else null,
                                        maxLines = 3,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("customer_soft_delete_reason_input")
                                    )
                                }
                            },
                            confirmButton = {
                                Button(
                                    onClick = {
                                        if (softDeleteReason.trim().isEmpty()) {
                                            softDeleteReasonError = true
                                        } else {
                                            val clean = softDeleteReason.trim()
                                            showSoftDeleteDialog = false
                                            viewModel.softDeleteCustomer(customer.customerId, clean) {
                                                onBack()
                                            }
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.error
                                    ),
                                    modifier = Modifier.testTag("confirm_customer_soft_delete_button")
                                ) {
                                    Text(appString(R.string.p9_common_confirm))
                                }
                            },
                            dismissButton = {
                                TextButton(onClick = { showSoftDeleteDialog = false }) {
                                    Text(appString(R.string.p9_common_cancel))
                                }
                            }
                        )
                    }

                    if (showEnableLoginDialog) {
                        CustomerPasswordActionDialog(
                            isEnableMode = true,
                            serverErrorRes = authActionError,
                            onDismiss = {
                                viewModel.consumeAuthActionError()
                                showEnableLoginDialog = false
                            },
                            onConfirm = { newPwd ->
                                viewModel.enableCustomerLogin(customer.customerId, newPwd) {
                                    showEnableLoginDialog = false
                                }
                            }
                        )
                    }

                    if (showResetCustomerPasswordDialog) {
                        CustomerPasswordActionDialog(
                            isEnableMode = false,
                            serverErrorRes = authActionError,
                            onDismiss = {
                                viewModel.consumeAuthActionError()
                                showResetCustomerPasswordDialog = false
                            },
                            onConfirm = { newPwd ->
                                viewModel.resetCustomerPassword(customer.customerId, newPwd) {
                                    showResetCustomerPasswordDialog = false
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CustomerProfileHeaderCard(
    customer: Customer,
    langCode: String
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.8f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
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
                        text = customer.customerCode,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.ExtraBold
                        ),
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    MilkTypeBadge(milkType = customer.milkType)
                    CustomerStatusBadge(status = customer.status)
                }
            }

            Text(
                text = customer.customerName,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))

            DetailRow(appString(R.string.label_customer_mobile), customer.mobileNumber)
            DetailRow(appString(R.string.label_customer_village), customer.village)
            DetailRow(
                appString(R.string.label_customer_address),
                customer.fullAddress ?: appString(R.string.label_not_provided)
            )
            DetailRow(appString(R.string.label_customer_milk_type), milkTypeLabel(customer.milkType))
            DetailRow(appString(R.string.label_account_start_date), customer.accountStartDate)
            DetailRow(appString(R.string.label_customer_status), customerStatusLabel(customer.status))
            DetailRow(
                appString(R.string.label_customer_remarks),
                customer.remarks ?: appString(R.string.label_not_provided)
            )
            DetailRow(
                appString(R.string.label_created_date),
                DateTimeFormatterUtil.formatTimestamp(customer.createdAt, langCode)
            )
            DetailRow(
                appString(R.string.label_last_modified_date),
                DateTimeFormatterUtil.formatTimestamp(customer.updatedAt, langCode)
            )
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(0.44f)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(0.56f)
        )
    }
}

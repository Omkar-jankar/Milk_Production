package com.omkar.dairy.presentation.customers

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.omkar.dairy.domain.model.Customer
import com.omkar.dairy.domain.model.CustomerAuditLogItem
import com.omkar.dairy.domain.model.CustomerAuthAccount
import com.omkar.dairy.domain.usecase.ValidationUseCases
import com.omkar.dairy.presentation.components.DairyPasswordField
import com.omkar.dairy.presentation.components.appString
import com.omkar.dairy.presentation.theme.OmkarColors
import com.omkar.dairy.utils.DateTimeFormatterUtil

@Composable
fun CustomerLoginManagementCard(
    customer: Customer,
    authAccount: CustomerAuthAccount?,
    langCode: String,
    onOpenEnableLoginDialog: () -> Unit,
    onOpenResetPasswordDialog: () -> Unit
) {
    val isEnabled = authAccount != null && authAccount.loginEnabled
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("customer_login_management_card")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = if (isEnabled) Icons.Rounded.VerifiedUser else Icons.Rounded.LockOpen,
                        contentDescription = null,
                        tint = if (isEnabled) OmkarColors.SuccessGreen else MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = appString(R.string.p12_customer_login_account_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (isEnabled) OmkarColors.SuccessBg else OmkarColors.WarningBg
                ) {
                    Text(
                        text = if (isEnabled) {
                            appString(R.string.p12_login_status_enabled)
                        } else {
                            appString(R.string.p12_login_status_disabled)
                        },
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (isEnabled) OmkarColors.SuccessGreen else OmkarColors.WarningAmber,
                        modifier = Modifier
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                            .testTag("customer_login_status_badge")
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))

            AuthInfoRow(
                label = appString(R.string.p11_label_reg_date),
                value = customer.accountStartDate
            )
            if (authAccount != null) {
                AuthInfoRow(
                    label = appString(R.string.p12_label_dairy_tenant_id),
                    value = "DRY-${authAccount.dairyId}",
                    monospace = true
                )
                AuthInfoRow(
                    label = appString(R.string.p12_label_dairy_name_snapshot),
                    value = authAccount.dairyName.ifBlank { "-" }
                )
                AuthInfoRow(
                    label = appString(R.string.p12_label_last_login),
                    value = authAccount.lastLoginAt?.let {
                        DateTimeFormatterUtil.formatTimestamp(it, langCode)
                    } ?: appString(R.string.p12_label_never_logged_in)
                )
            }

            if (!isEnabled) {
                Button(
                    onClick = onOpenEnableLoginDialog,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("enable_customer_login_button")
                ) {
                    Icon(Icons.Rounded.LockOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(appString(R.string.p12_action_enable_login))
                }
            } else {
                OutlinedButton(
                    onClick = onOpenResetPasswordDialog,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("reset_customer_password_button")
                ) {
                    Icon(Icons.Rounded.Key, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(appString(R.string.p12_action_reset_customer_password))
                }
            }
        }
    }
}

@Composable
fun CustomerAuthAuditHistorySection(
    auditLogs: List<CustomerAuditLogItem>,
    langCode: String
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = appString(R.string.p12_customer_auth_audit_title),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold
        )
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("customer_auth_audit_section")
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                if (auditLogs.isEmpty()) {
                    Text(
                        text = appString(R.string.p12_customer_auth_audit_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    auditLogs.forEachIndexed { idx, log ->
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
                                    text = "${log.action} • ${log.actorRole}",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = log.details,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                Text(
                                    text = DateTimeFormatterUtil.formatTimestamp(log.createdAt, langCode),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        if (idx < auditLogs.lastIndex) {
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun CustomerPasswordActionDialog(
    isEnableMode: Boolean,
    @StringRes serverErrorRes: Int?,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var password by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var visible by remember { mutableStateOf(false) }
    var localErrorRes by remember { mutableStateOf<Int?>(null) }

    val displayedError = localErrorRes ?: serverErrorRes

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = if (isEnableMode) Icons.Rounded.LockOpen else Icons.Rounded.Key,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = {
            Text(
                if (isEnableMode) {
                    appString(R.string.p12_dialog_enable_login_title)
                } else {
                    appString(R.string.p12_dialog_reset_customer_pw_title)
                }
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (isEnableMode) {
                    Text(
                        text = appString(R.string.p12_dialog_enable_login_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                DairyPasswordField(
                    value = password,
                    onValueChange = {
                        password = it
                        localErrorRes = null
                    },
                    label = appString(R.string.label_new_password),
                    leadingIcon = Icons.Rounded.Lock,
                    passwordVisible = visible,
                    onToggleVisibility = { visible = !visible },
                    testTag = "customer_auth_dialog_password_input",
                    supportingHint = appString(R.string.password_rules_hint)
                )
                DairyPasswordField(
                    value = confirmPassword,
                    onValueChange = {
                        confirmPassword = it
                        localErrorRes = null
                    },
                    label = appString(R.string.label_confirm_new_password),
                    leadingIcon = Icons.Rounded.Lock,
                    passwordVisible = visible,
                    onToggleVisibility = { visible = !visible },
                    testTag = "customer_auth_dialog_confirm_input"
                )
                displayedError?.let { err ->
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
                        !ValidationUseCases.validatePasswordStrength(password) -> {
                            localErrorRes = R.string.err_password_weak
                        }
                        password != confirmPassword -> {
                            localErrorRes = R.string.err_password_mismatch
                        }
                        else -> onConfirm(password)
                    }
                },
                modifier = Modifier.testTag("customer_auth_dialog_confirm_button")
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
private fun AuthInfoRow(
    label: String,
    value: String,
    monospace: Boolean = false
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(0.44f)
        )
        Text(
            text = value,
            style = if (monospace) {
                MaterialTheme.typography.bodyMedium.copy(
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold
                )
            } else {
                MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold)
            },
            modifier = Modifier.weight(0.56f)
        )
    }
}

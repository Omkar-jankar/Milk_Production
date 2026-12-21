package com.omkar.dairy.presentation.auth

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Password
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.omkar.dairy.presentation.components.DairyFormTextField
import com.omkar.dairy.presentation.components.DairyPasswordField
import com.omkar.dairy.presentation.components.DairyPrimaryButton
import com.omkar.dairy.presentation.components.InfoBannerCard
import com.omkar.dairy.presentation.components.appString
import com.omkar.dairy.presentation.theme.OmkarColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ForgotPasswordScreen(
    viewModel: AuthViewModel,
    onNavigateBack: () -> Unit
) {
    BackHandler(onBack = onNavigateBack)

    val state by viewModel.forgotState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(appString(R.string.forgot_password_title)) },
                navigationIcon = {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier.testTag("forgot_back_button")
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
                    .widthIn(max = 540.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 16.dp)
                    .testTag("forgot_password_screen"),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                if (!state.useRecoveryKeyMode) {
                    // 3-Step OTP Recovery Workflow
                    Card(
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            when (state.otpStep) {
                                OtpRecoveryStep.ENTER_MOBILE -> {
                                    Text(
                                        text = appString(R.string.p11_otp_step_mobile_title),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    DairyFormTextField(
                                        value = state.mobileNumber,
                                        onValueChange = viewModel::onForgotMobileChange,
                                        label = appString(R.string.label_mobile_number),
                                        leadingIcon = Icons.Rounded.PhoneAndroid,
                                        keyboardType = KeyboardType.Number,
                                        enabled = !state.isLoading,
                                        testTag = "forgot_mobile_input",
                                        errorText = state.mobileError?.let { appString(it) }
                                    )
                                    state.formError?.let { errId ->
                                        val isGuidance = errId == R.string.p15_err_otp_request_generic
                                        InfoBannerCard(
                                            text = appString(errId),
                                            icon = Icons.Rounded.Shield,
                                            containerColor = if (isGuidance) OmkarColors.WarningBg else MaterialTheme.colorScheme.errorContainer,
                                            contentColor = if (isGuidance) OmkarColors.WarningAmber else MaterialTheme.colorScheme.onErrorContainer,
                                            modifier = Modifier.testTag("forgot_otp_form_message")
                                        )
                                    }
                                    DairyPrimaryButton(
                                        text = appString(R.string.p11_otp_send_btn),
                                        onClick = viewModel::requestOtp,
                                        isLoading = state.isLoading,
                                        testTag = "forgot_send_otp_button"
                                    )
                                }

                                OtpRecoveryStep.VERIFY_OTP -> {
                                    Text(
                                        text = appString(R.string.p11_otp_step_verify_title),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    InfoBannerCard(
                                        text = appString(R.string.p11_otp_sent_banner, state.maskedMobile),
                                        icon = Icons.Rounded.Shield
                                    )
                                    state.localChannelOtpCode?.let { dispatchCode ->
                                        Surface(
                                            shape = RoundedCornerShape(12.dp),
                                            color = OmkarColors.WarningBg,
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text(
                                                text = appString(R.string.p11_otp_local_dispatch_notice, dispatchCode),
                                                style = MaterialTheme.typography.titleSmall.copy(
                                                    fontFamily = FontFamily.Monospace,
                                                    fontWeight = FontWeight.Bold
                                                ),
                                                color = OmkarColors.WarningAmber,
                                                modifier = Modifier
                                                    .padding(12.dp)
                                                    .testTag("forgot_otp_local_code_notice")
                                            )
                                        }
                                    }
                                    DairyFormTextField(
                                        value = state.otpCode,
                                        onValueChange = viewModel::onForgotOtpChange,
                                        label = appString(R.string.p11_otp_code_label),
                                        leadingIcon = Icons.Rounded.Password,
                                        keyboardType = KeyboardType.Number,
                                        enabled = !state.isLoading,
                                        testTag = "forgot_otp_input",
                                        errorText = state.otpError?.let { appString(it) },
                                        supportingHint = appString(R.string.p11_otp_attempts_left, state.remainingAttempts)
                                    )
                                    state.formError?.let { errId ->
                                        InfoBannerCard(
                                            text = appString(errId),
                                            icon = Icons.Rounded.Shield,
                                            containerColor = MaterialTheme.colorScheme.errorContainer,
                                            contentColor = MaterialTheme.colorScheme.onErrorContainer
                                        )
                                    }
                                    DairyPrimaryButton(
                                        text = appString(R.string.p11_otp_verify_btn),
                                        onClick = viewModel::verifyOtp,
                                        isLoading = state.isLoading,
                                        testTag = "forgot_verify_otp_button"
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.End
                                    ) {
                                        TextButton(
                                            onClick = viewModel::requestOtp,
                                            enabled = !state.isLoading,
                                            modifier = Modifier.testTag("forgot_resend_otp_button")
                                        ) {
                                            Text(appString(R.string.p11_otp_resend_btn))
                                        }
                                    }
                                }

                                OtpRecoveryStep.SET_NEW_PASSWORD -> {
                                    Text(
                                        text = appString(R.string.p11_otp_step_reset_title),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    InfoBannerCard(
                                        text = appString(R.string.p11_otp_verified_badge),
                                        icon = Icons.Rounded.CheckCircle,
                                        containerColor = OmkarColors.SuccessBg,
                                        contentColor = OmkarColors.SuccessGreen
                                    )
                                    DairyPasswordField(
                                        value = state.newPassword,
                                        onValueChange = viewModel::onForgotNewPasswordChange,
                                        label = appString(R.string.label_new_password),
                                        leadingIcon = Icons.Rounded.Lock,
                                        passwordVisible = state.passwordVisible,
                                        onToggleVisibility = viewModel::toggleForgotPasswordVisibility,
                                        enabled = !state.isLoading,
                                        testTag = "forgot_new_password_input",
                                        errorText = state.newPasswordError?.let { appString(it) },
                                        supportingHint = appString(R.string.password_rules_hint)
                                    )
                                    DairyPasswordField(
                                        value = state.confirmNewPassword,
                                        onValueChange = viewModel::onForgotConfirmPasswordChange,
                                        label = appString(R.string.label_confirm_new_password),
                                        leadingIcon = Icons.Rounded.Lock,
                                        passwordVisible = state.passwordVisible,
                                        onToggleVisibility = viewModel::toggleForgotPasswordVisibility,
                                        enabled = !state.isLoading,
                                        testTag = "forgot_confirm_password_input",
                                        errorText = state.confirmPasswordError?.let { appString(it) }
                                    )
                                    state.formError?.let { errId ->
                                        InfoBannerCard(
                                            text = appString(errId),
                                            icon = Icons.Rounded.Shield,
                                            containerColor = MaterialTheme.colorScheme.errorContainer,
                                            contentColor = MaterialTheme.colorScheme.onErrorContainer
                                        )
                                    }
                                    DairyPrimaryButton(
                                        text = appString(R.string.action_verify_and_reset),
                                        onClick = viewModel::submitOtpNewPassword,
                                        isLoading = state.isLoading,
                                        testTag = "forgot_otp_reset_submit_button"
                                    )
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center
                    ) {
                        TextButton(
                            onClick = { viewModel.toggleRecoveryMode(true) },
                            modifier = Modifier.testTag("forgot_switch_to_recovery_key_button")
                        ) {
                            Text(appString(R.string.p11_switch_to_recovery_key))
                        }
                    }
                } else {
                    // Legacy / Fallback 16-char Recovery Key Form
                    InfoBannerCard(
                        text = appString(R.string.forgot_password_security_note),
                        icon = Icons.Rounded.Shield
                    )

                    Card(
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            DairyFormTextField(
                                value = state.mobileNumber,
                                onValueChange = viewModel::onForgotMobileChange,
                                label = appString(R.string.label_mobile_number),
                                leadingIcon = Icons.Rounded.PhoneAndroid,
                                keyboardType = KeyboardType.Number,
                                testTag = "forgot_mobile_input",
                                errorText = state.mobileError?.let { appString(it) }
                            )

                            DairyFormTextField(
                                value = state.recoveryKey,
                                onValueChange = viewModel::onForgotRecoveryKeyChange,
                                label = appString(R.string.label_recovery_key),
                                leadingIcon = Icons.Rounded.Key,
                                testTag = "forgot_recovery_key_input",
                                errorText = state.recoveryKeyError?.let { appString(it) }
                            )

                            DairyPasswordField(
                                value = state.newPassword,
                                onValueChange = viewModel::onForgotNewPasswordChange,
                                label = appString(R.string.label_new_password),
                                leadingIcon = Icons.Rounded.Lock,
                                passwordVisible = state.passwordVisible,
                                onToggleVisibility = viewModel::toggleForgotPasswordVisibility,
                                testTag = "forgot_new_password_input",
                                errorText = state.newPasswordError?.let { appString(it) },
                                supportingHint = appString(R.string.password_rules_hint)
                            )

                            DairyPasswordField(
                                value = state.confirmNewPassword,
                                onValueChange = viewModel::onForgotConfirmPasswordChange,
                                label = appString(R.string.label_confirm_new_password),
                                leadingIcon = Icons.Rounded.Lock,
                                passwordVisible = state.passwordVisible,
                                onToggleVisibility = viewModel::toggleForgotPasswordVisibility,
                                testTag = "forgot_confirm_password_input",
                                errorText = state.confirmPasswordError?.let { appString(it) }
                            )

                            state.formError?.let { errId ->
                                InfoBannerCard(
                                    text = appString(errId),
                                    icon = Icons.Rounded.Shield,
                                    containerColor = MaterialTheme.colorScheme.errorContainer,
                                    contentColor = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }

                            DairyPrimaryButton(
                                text = appString(R.string.action_verify_and_reset),
                                onClick = viewModel::submitPasswordReset,
                                isLoading = state.isLoading,
                                testTag = "forgot_submit_button"
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center
                    ) {
                        TextButton(
                            onClick = { viewModel.toggleRecoveryMode(false) },
                            modifier = Modifier.testTag("forgot_switch_to_otp_button")
                        ) {
                            Text(appString(R.string.p11_switch_to_otp))
                        }
                    }
                }
            }
        }
    }

    if (state.otpResetCompleted) {
        AlertDialog(
            onDismissRequest = {},
            icon = {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    tint = OmkarColors.SuccessGreen
                )
            },
            title = { Text(appString(R.string.msg_password_reset_success)) },
            text = { Text(appString(R.string.p11_otp_reset_success_msg)) },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.dismissOtpSuccessDialog()
                        onNavigateBack()
                    },
                    modifier = Modifier.testTag("forgot_otp_success_done_button")
                ) {
                    Text(appString(R.string.action_ok))
                }
            }
        )
    }

    state.rotatedRecoveryKey?.let { newKey ->
        var copied by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = {},
            icon = { Icon(Icons.Rounded.Key, contentDescription = null) },
            title = { Text(appString(R.string.msg_password_reset_success)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(appString(R.string.recovery_key_issued_desc))
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = newKey,
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold
                            ),
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("DairySphere Management Recovery Key", newKey))
                            copied = true
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = null)
                        Spacer(modifier = Modifier.padding(4.dp))
                        Text(
                            if (copied) appString(R.string.msg_recovery_key_copied)
                            else appString(R.string.action_copy_recovery_key)
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.dismissRotatedRecoveryDialog()
                        onNavigateBack()
                    }
                ) {
                    Text(appString(R.string.recovery_key_confirm_saved))
                }
            }
        )
    }
}

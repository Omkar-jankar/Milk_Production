package com.omkar.dairy.presentation.auth

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ForgotPasswordScreen(
    viewModel: AuthViewModel,
    onNavigateBack: () -> Unit
) {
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
            }
        }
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
                            cm.setPrimaryClip(ClipData.newPlainText("Omkar Dairy Recovery Key", newKey))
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

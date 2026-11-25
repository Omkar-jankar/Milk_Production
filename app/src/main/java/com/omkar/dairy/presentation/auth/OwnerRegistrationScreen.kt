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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import com.omkar.dairy.presentation.components.OmkarDairyLogo
import com.omkar.dairy.presentation.components.appString

@Composable
fun OwnerRegistrationScreen(
    viewModel: AuthViewModel,
    onRegistrationComplete: () -> Unit
) {
    val state by viewModel.regState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .safeDrawingPadding(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 560.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 20.dp)
                .testTag("owner_registration_screen"),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            OmkarDairyLogo()

            Spacer(modifier = Modifier.height(4.dp))

            Text(
                text = appString(R.string.register_title),
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                text = appString(R.string.register_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            InfoBannerCard(
                text = appString(R.string.register_single_owner_notice),
                icon = Icons.Rounded.Shield
            )

            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    DairyFormTextField(
                        value = state.ownerName,
                        onValueChange = viewModel::onRegNameChange,
                        label = appString(R.string.label_owner_name),
                        leadingIcon = Icons.Rounded.Person,
                        testTag = "reg_owner_name_input",
                        errorText = state.ownerNameError?.let { appString(it) }
                    )

                    DairyFormTextField(
                        value = state.mobileNumber,
                        onValueChange = viewModel::onRegMobileChange,
                        label = appString(R.string.label_mobile_number),
                        leadingIcon = Icons.Rounded.PhoneAndroid,
                        keyboardType = KeyboardType.Number,
                        testTag = "reg_mobile_input",
                        errorText = state.mobileError?.let { appString(it) }
                    )

                    DairyFormTextField(
                        value = state.email,
                        onValueChange = viewModel::onRegEmailChange,
                        label = appString(R.string.label_email_optional),
                        leadingIcon = Icons.Rounded.Email,
                        keyboardType = KeyboardType.Email,
                        testTag = "reg_email_input",
                        errorText = state.emailError?.let { appString(it) }
                    )

                    DairyPasswordField(
                        value = state.password,
                        onValueChange = viewModel::onRegPasswordChange,
                        label = appString(R.string.label_password),
                        leadingIcon = Icons.Rounded.Lock,
                        passwordVisible = state.passwordVisible,
                        onToggleVisibility = viewModel::toggleRegPasswordVisibility,
                        testTag = "reg_password_input",
                        errorText = state.passwordError?.let { appString(it) },
                        supportingHint = appString(R.string.password_rules_hint)
                    )

                    DairyPasswordField(
                        value = state.confirmPassword,
                        onValueChange = viewModel::onRegConfirmPasswordChange,
                        label = appString(R.string.label_confirm_password),
                        leadingIcon = Icons.Rounded.Lock,
                        passwordVisible = state.confirmPasswordVisible,
                        onToggleVisibility = viewModel::toggleRegConfirmPasswordVisibility,
                        testTag = "reg_confirm_password_input",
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

                    Spacer(modifier = Modifier.height(4.dp))

                    DairyPrimaryButton(
                        text = appString(R.string.action_create_owner_account),
                        onClick = viewModel::submitRegistration,
                        isLoading = state.isLoading,
                        testTag = "reg_submit_button"
                    )
                }
            }
        }
    }

    state.issuedRecoveryKey?.let { recoveryKey ->
        var copied by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = {},
            icon = {
                Icon(
                    imageVector = Icons.Rounded.Key,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
            },
            title = {
                Text(
                    text = appString(R.string.recovery_key_issued_title),
                    style = MaterialTheme.typography.titleLarge
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = appString(R.string.recovery_key_issued_desc),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = recoveryKey,
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.ExtraBold
                            ),
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .padding(vertical = 14.dp, horizontal = 10.dp)
                                .testTag("issued_recovery_key_text")
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("Omkar Dairy Recovery Key", recoveryKey))
                            copied = true
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("copy_recovery_key_button")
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
                        viewModel.dismissRecoveryDialog()
                        onRegistrationComplete()
                    },
                    modifier = Modifier.testTag("confirm_saved_recovery_key_button")
                ) {
                    Text(appString(R.string.recovery_key_confirm_saved))
                }
            }
        )
    }
}

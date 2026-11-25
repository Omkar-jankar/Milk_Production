package com.omkar.dairy.presentation.auth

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
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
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
import com.omkar.dairy.presentation.theme.OmkarColors

@Composable
fun OwnerLoginScreen(
    viewModel: AuthViewModel,
    lockedByInactivity: Boolean,
    onLoginToDashboard: () -> Unit,
    onLoginToDairySetup: () -> Unit,
    onForgotPassword: () -> Unit
) {
    val state by viewModel.loginState.collectAsStateWithLifecycle()

    LaunchedEffect(lockedByInactivity) {
        if (lockedByInactivity) {
            viewModel.setInactivityLockBanner(true)
        }
    }

    LaunchedEffect(state.navigateToDashboard, state.navigateToProfileSetup) {
        when {
            state.navigateToDashboard -> {
                viewModel.consumeLoginNavigation()
                onLoginToDashboard()
            }
            state.navigateToProfileSetup -> {
                viewModel.consumeLoginNavigation()
                onLoginToDairySetup()
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .safeDrawingPadding(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 520.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 24.dp)
                .testTag("owner_login_screen"),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            OmkarDairyLogo(emblemSize = 52.dp)

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = appString(R.string.login_title),
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                text = appString(R.string.login_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (state.showInactivityBanner) {
                InfoBannerCard(
                    text = appString(R.string.session_locked_inactivity),
                    icon = Icons.Rounded.WarningAmber,
                    containerColor = OmkarColors.WarningBg,
                    contentColor = OmkarColors.WarningAmber
                )
            }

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
                        value = state.mobileNumber,
                        onValueChange = viewModel::onLoginMobileChange,
                        label = appString(R.string.label_mobile_number),
                        leadingIcon = Icons.Rounded.PhoneAndroid,
                        keyboardType = KeyboardType.Number,
                        testTag = "login_mobile_input",
                        errorText = state.mobileError?.let { appString(it) }
                    )

                    DairyPasswordField(
                        value = state.password,
                        onValueChange = viewModel::onLoginPasswordChange,
                        label = appString(R.string.label_password),
                        leadingIcon = Icons.Rounded.Lock,
                        passwordVisible = state.passwordVisible,
                        onToggleVisibility = viewModel::toggleLoginPasswordVisibility,
                        testTag = "login_password_input",
                        errorText = state.passwordError?.let { appString(it) }
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(
                            onClick = onForgotPassword,
                            modifier = Modifier.testTag("forgot_password_button")
                        ) {
                            Text(appString(R.string.action_forgot_password))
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
                        text = appString(R.string.action_login),
                        onClick = viewModel::submitLogin,
                        isLoading = state.isLoading,
                        testTag = "login_submit_button"
                    )
                }
            }

            Text(
                text = appString(R.string.single_owner_footer_note),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

package com.omkar.dairy.presentation.auth

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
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
import com.omkar.dairy.presentation.theme.OmkarColors

@Composable
fun OwnerLoginScreen(
    viewModel: AuthViewModel,
    lockedByInactivity: Boolean,
    onLoginToDashboard: () -> Unit,
    onLoginToDairySetup: () -> Unit,
    onLoginToAdminDashboard: () -> Unit = {},
    onLoginToCustomerDashboard: () -> Unit = {},
    onForgotPassword: () -> Unit,
    onOpenOneTimeSetup: (() -> Unit)? = null
) {
    val state by viewModel.loginState.collectAsStateWithLifecycle()

    LaunchedEffect(lockedByInactivity) {
        if (lockedByInactivity) {
            viewModel.setInactivityLockBanner(true)
        }
    }

    LaunchedEffect(
        state.navigateToAdminDashboard,
        state.navigateToDashboard,
        state.navigateToProfileSetup,
        state.navigateToCustomerDashboard
    ) {
        when {
            state.navigateToAdminDashboard -> {
                viewModel.consumeLoginNavigation()
                onLoginToAdminDashboard()
            }
            state.navigateToDashboard -> {
                viewModel.consumeLoginNavigation()
                onLoginToDashboard()
            }
            state.navigateToProfileSetup -> {
                viewModel.consumeLoginNavigation()
                onLoginToDairySetup()
            }
            state.navigateToCustomerDashboard -> {
                viewModel.consumeLoginNavigation()
                onLoginToCustomerDashboard()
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
            OmkarDairyLogo(
                emblemSize = 52.dp,
                titleOverride = appString(R.string.login_brand_name),
                showSubtitle = false,
                modifier = Modifier.testTag("login_brand_logo")
            )

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = appString(R.string.unified_login_title),
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                text = appString(R.string.unified_login_subtitle),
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
                        value = state.userId,
                        onValueChange = viewModel::onLoginUserIdChange,
                        label = appString(R.string.label_user_id),
                        leadingIcon = Icons.Rounded.Person,
                        keyboardType = KeyboardType.Email,
                        enabled = !state.isLoading,
                        testTag = "login_user_id_input",
                        errorText = state.userIdError?.let { appString(it) }
                    )

                    DairyPasswordField(
                        value = state.password,
                        onValueChange = viewModel::onLoginPasswordChange,
                        label = appString(R.string.label_password),
                        leadingIcon = Icons.Rounded.Lock,
                        passwordVisible = state.passwordVisible,
                        onToggleVisibility = viewModel::toggleLoginPasswordVisibility,
                        enabled = !state.isLoading,
                        testTag = "login_password_input",
                        errorText = state.passwordError?.let { appString(it) }
                    )

                    val canRemember = state.userId.trim().isNotEmpty() && state.password.isNotEmpty()
                    val rememberEnabled = !state.isLoading && (canRemember || state.rememberCredentials)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .toggleable(
                                value = state.rememberCredentials,
                                enabled = rememberEnabled,
                                role = Role.Checkbox,
                                onValueChange = viewModel::onRememberCredentialsChange
                            )
                            .testTag("login_remember_checkbox_row"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Checkbox(
                            checked = state.rememberCredentials,
                            onCheckedChange = null,
                            enabled = rememberEnabled,
                            modifier = Modifier.testTag("login_remember_checkbox")
                        )
                        Text(
                            text = appString(R.string.label_remember_credentials),
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (rememberEnabled) {
                                MaterialTheme.colorScheme.onSurface
                            } else {
                                MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                            }
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(
                            onClick = onForgotPassword,
                            enabled = !state.isLoading,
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
                text = appString(R.string.unified_login_footer_note),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        }

        AnimatedVisibility(
            visible = state.isLoading,
            enter = fadeIn(animationSpec = tween(durationMillis = 150)),
            exit = fadeOut(animationSpec = tween(durationMillis = 150)),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background.copy(alpha = 0.78f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    )
                    .testTag("login_loading_overlay"),
                contentAlignment = Alignment.Center
            ) {
                Card(
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)
                    ),
                    elevation = CardDefaults.cardElevation(defaultElevation = 8.dp),
                    modifier = Modifier
                        .padding(horizontal = 32.dp)
                        .widthIn(max = 340.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.size(64.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .testTag("login_loading_indicator"),
                                    strokeWidth = 3.5.dp,
                                    color = MaterialTheme.colorScheme.primary,
                                    trackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
                                )
                            }
                        }

                        Text(
                            text = appString(R.string.login_loading_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            textAlign = TextAlign.Center
                        )

                        Text(
                            text = appString(R.string.login_loading_subtitle),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )

                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(5.dp)
                                .clip(RoundedCornerShape(3.dp)),
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.primaryContainer
                        )
                    }
                }
            }
        }
    }
}

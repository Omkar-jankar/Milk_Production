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
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Shield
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
import com.omkar.dairy.presentation.components.DairyFormTextField
import com.omkar.dairy.presentation.components.DairyPasswordField
import com.omkar.dairy.presentation.components.DairyPrimaryButton
import com.omkar.dairy.presentation.components.InfoBannerCard
import com.omkar.dairy.presentation.components.appString
import com.omkar.dairy.presentation.theme.OmkarColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminLoginScreen(
    viewModel: AdminViewModel,
    onNavigateBack: () -> Unit,
    onOpenAdminSetup: () -> Unit,
    onAdminAuthenticated: () -> Unit
) {
    BackHandler(onBack = onNavigateBack)

    val state by viewModel.loginState.collectAsStateWithLifecycle()
    val isAdminInitialized by viewModel.isAdminInitialized.collectAsStateWithLifecycle()

    LaunchedEffect(state.loginSuccess) {
        if (state.loginSuccess) {
            viewModel.consumeLoginSuccess()
            onAdminAuthenticated()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(appString(R.string.p11_admin_login_title)) },
                navigationIcon = {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier.testTag("admin_login_back_button")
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
                    .widthIn(max = 520.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 18.dp)
                    .testTag("admin_login_screen"),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.size(52.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.AdminPanelSettings,
                                contentDescription = appString(R.string.p11_cd_admin_shield),
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(28.dp)
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = appString(R.string.p11_admin_badge),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = appString(R.string.p11_admin_login_subtitle),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (!isAdminInitialized) {
                    InfoBannerCard(
                        text = appString(R.string.p11_admin_not_initialized_banner),
                        icon = Icons.Rounded.Shield,
                        containerColor = OmkarColors.WarningBg,
                        contentColor = OmkarColors.WarningAmber
                    )
                    OutlinedButton(
                        onClick = onOpenAdminSetup,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("admin_open_setup_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Security,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.size(8.dp))
                        Text(
                            text = appString(R.string.p11_admin_init_link),
                            fontWeight = FontWeight.Bold
                        )
                    }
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
                            value = state.identifier,
                            onValueChange = viewModel::onLoginIdentifierChange,
                            label = appString(R.string.p11_admin_id_or_mobile_label),
                            leadingIcon = Icons.Rounded.Person,
                            enabled = !state.isLoading,
                            testTag = "admin_login_identifier_input",
                            errorText = state.identifierError?.let { appString(it) }
                        )

                        DairyPasswordField(
                            value = state.password,
                            onValueChange = viewModel::onLoginPasswordChange,
                            label = appString(R.string.label_password),
                            leadingIcon = Icons.Rounded.Lock,
                            passwordVisible = state.passwordVisible,
                            onToggleVisibility = viewModel::toggleLoginPasswordVisibility,
                            enabled = !state.isLoading,
                            testTag = "admin_login_password_input",
                            errorText = state.passwordError?.let { appString(it) }
                        )

                        state.formError?.let { errId ->
                            InfoBannerCard(
                                text = appString(errId),
                                icon = Icons.Rounded.Security,
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }

                        DairyPrimaryButton(
                            text = appString(R.string.p11_admin_login_btn),
                            onClick = viewModel::submitAdminLogin,
                            isLoading = state.isLoading,
                            testTag = "admin_login_submit_button"
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminSetupScreen(
    viewModel: AdminViewModel,
    onNavigateBack: () -> Unit,
    onSetupComplete: () -> Unit
) {
    BackHandler(onBack = onNavigateBack)

    val state by viewModel.setupState.collectAsStateWithLifecycle()
    val isAdminInitialized by viewModel.isAdminInitialized.collectAsStateWithLifecycle()

    LaunchedEffect(state.setupSuccess) {
        if (state.setupSuccess) {
            viewModel.consumeSetupSuccess()
            onSetupComplete()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(appString(R.string.p11_admin_setup_title)) },
                navigationIcon = {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier.testTag("admin_setup_back_button")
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
                .padding(innerPadding)
                .safeDrawingPadding(),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 540.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 16.dp)
                    .testTag("admin_setup_screen"),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                if (isAdminInitialized && !state.setupSuccess) {
                    InfoBannerCard(
                        text = appString(R.string.p11_admin_already_initialized),
                        icon = Icons.Rounded.Security,
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer
                    )
                    OutlinedButton(
                        onClick = onNavigateBack,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                    ) {
                        Text(appString(R.string.action_back))
                    }
                } else {
                    Text(
                        text = appString(R.string.p11_admin_setup_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    InfoBannerCard(
                        text = appString(R.string.p11_admin_setup_security_note),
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
                                value = state.adminName,
                                onValueChange = viewModel::onSetupNameChange,
                                label = appString(R.string.p11_admin_name_label),
                                leadingIcon = Icons.Rounded.Person,
                                enabled = !state.isLoading,
                                testTag = "admin_setup_name_input",
                                errorText = state.nameError?.let { appString(it) }
                            )

                            DairyFormTextField(
                                value = state.mobileNumber,
                                onValueChange = viewModel::onSetupMobileChange,
                                label = appString(R.string.p11_admin_mobile_label),
                                leadingIcon = Icons.Rounded.PhoneAndroid,
                                keyboardType = KeyboardType.Number,
                                enabled = !state.isLoading,
                                testTag = "admin_setup_mobile_input",
                                errorText = state.mobileError?.let { appString(it) }
                            )

                            DairyFormTextField(
                                value = state.email,
                                onValueChange = viewModel::onSetupEmailChange,
                                label = appString(R.string.label_email_optional),
                                leadingIcon = Icons.Rounded.Email,
                                keyboardType = KeyboardType.Email,
                                enabled = !state.isLoading,
                                testTag = "admin_setup_email_input",
                                errorText = state.emailError?.let { appString(it) }
                            )

                            DairyPasswordField(
                                value = state.password,
                                onValueChange = viewModel::onSetupPasswordChange,
                                label = appString(R.string.label_password),
                                leadingIcon = Icons.Rounded.Lock,
                                passwordVisible = state.passwordVisible,
                                onToggleVisibility = viewModel::toggleSetupPasswordVisibility,
                                enabled = !state.isLoading,
                                testTag = "admin_setup_password_input",
                                errorText = state.passwordError?.let { appString(it) },
                                supportingHint = appString(R.string.password_rules_hint)
                            )

                            DairyPasswordField(
                                value = state.confirmPassword,
                                onValueChange = viewModel::onSetupConfirmPasswordChange,
                                label = appString(R.string.label_confirm_password),
                                leadingIcon = Icons.Rounded.Lock,
                                passwordVisible = state.confirmPasswordVisible,
                                onToggleVisibility = viewModel::toggleSetupConfirmPasswordVisibility,
                                enabled = !state.isLoading,
                                testTag = "admin_setup_confirm_password_input",
                                errorText = state.confirmPasswordError?.let { appString(it) }
                            )

                            state.formError?.let { errId ->
                                InfoBannerCard(
                                    text = appString(errId),
                                    icon = Icons.Rounded.Security,
                                    containerColor = MaterialTheme.colorScheme.errorContainer,
                                    contentColor = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }

                            DairyPrimaryButton(
                                text = appString(R.string.p11_admin_setup_submit),
                                onClick = viewModel::submitAdminSetup,
                                isLoading = state.isLoading,
                                testTag = "admin_setup_submit_button"
                            )
                        }
                    }
                }
            }
        }
    }
}

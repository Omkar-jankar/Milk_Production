package com.omkar.dairy.presentation.settings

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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.BuildConfig
import com.example.R
import com.omkar.dairy.domain.model.AppLanguage
import com.omkar.dairy.domain.model.ThemeMode
import com.omkar.dairy.presentation.components.DairyPasswordField
import com.omkar.dairy.presentation.components.appString
import com.omkar.dairy.presentation.helper.dialHelplineNumber
import com.omkar.dairy.utils.DateTimeFormatterUtil

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onBack: () -> Unit,
    onEditDairyProfile: () -> Unit,
    onOpenBackup: () -> Unit = {},
    onOpenAuditHistory: () -> Unit = {},
    onOpenRecycleBin: () -> Unit = {},
    onOpenSyncStatus: () -> Unit = {},
    onOpenSecurityDashboard: () -> Unit = {},
    onOpenSessionsAndDevices: () -> Unit = {},
    onLoggedOut: () -> Unit
) {
    val data by viewModel.dataState.collectAsStateWithLifecycle()
    val controls by viewModel.controls.collectAsStateWithLifecycle()
    val helplineConfig by viewModel.helplineConfig.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    val snackbarText = controls.snackbarMessageRes?.let { appString(it) }
    LaunchedEffect(snackbarText) {
        if (snackbarText != null) {
            snackbarHostState.showSnackbar(snackbarText)
            viewModel.consumeSnackbar()
        }
    }

    LaunchedEffect(controls.loggedOut) {
        if (controls.loggedOut) {
            viewModel.consumeLoggedOut()
            onLoggedOut()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(appString(R.string.settings_title)) },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("settings_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = appString(R.string.action_back)
                        )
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
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 600.dp)
                    .testTag("settings_screen"),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item {
                    SettingsSectionHeader(appString(R.string.settings_section_dairy))
                    SettingsGroupCard {
                        SettingsRowItem(
                            icon = Icons.Rounded.Storefront,
                            title = appString(R.string.settings_dairy_profile),
                            subtitle = data.dairyProfile?.dairyName ?: appString(R.string.settings_dairy_profile_desc),
                            onClick = onEditDairyProfile,
                            testTag = "settings_dairy_profile_item"
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                        SettingsRowItem(
                            icon = Icons.Rounded.Person,
                            title = appString(R.string.settings_owner_account),
                            subtitle = data.owner?.let { "${it.ownerName} • ${it.mobileNumber}" }
                                ?: appString(R.string.settings_owner_account_desc),
                            onClick = { viewModel.openDialog(SettingsActiveDialog.OWNER_ACCOUNT) },
                            testTag = "settings_owner_account_item"
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                        SettingsRowItem(
                            icon = Icons.Rounded.Key,
                            title = appString(R.string.settings_change_password),
                            subtitle = appString(R.string.settings_change_password_desc),
                            onClick = { viewModel.openDialog(SettingsActiveDialog.CHANGE_PASSWORD) },
                            testTag = "settings_change_password_item"
                        )
                    }
                }

                item {
                    SettingsSectionHeader(appString(R.string.settings_section_preferences))
                    SettingsGroupCard {
                        SettingsRowItem(
                            icon = Icons.Rounded.Language,
                            title = appString(R.string.settings_language),
                            subtitle = when (data.settings.language) {
                                AppLanguage.MARATHI -> appString(R.string.lang_marathi)
                                AppLanguage.ENGLISH -> appString(R.string.lang_english)
                            },
                            onClick = { viewModel.openDialog(SettingsActiveDialog.LANGUAGE) },
                            testTag = "settings_language_item"
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                        SettingsRowItem(
                            icon = Icons.Rounded.Palette,
                            title = appString(R.string.settings_theme),
                            subtitle = when (data.settings.themeMode) {
                                ThemeMode.LIGHT -> appString(R.string.theme_light)
                                ThemeMode.DARK -> appString(R.string.theme_dark)
                                ThemeMode.SYSTEM -> appString(R.string.theme_system)
                            },
                            onClick = { viewModel.openDialog(SettingsActiveDialog.THEME) },
                            testTag = "settings_theme_item"
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                        SettingsRowItem(
                            icon = Icons.Rounded.Tune,
                            title = appString(R.string.settings_collection_rules),
                            subtitle = appString(R.string.settings_collection_rules_desc),
                            onClick = { viewModel.openDialog(SettingsActiveDialog.COLLECTION_RULES) },
                            testTag = "settings_collection_rules_item"
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                        SettingsRowItem(
                            icon = Icons.Rounded.AccountBalanceWallet,
                            title = appString(R.string.r6_advance_mode_label),
                            subtitle = com.omkar.dairy.presentation.receipts.advanceModeLabel(data.settings.advanceDeductionMode),
                            onClick = { viewModel.openDialog(SettingsActiveDialog.ADVANCE_DEDUCTION_MODE) },
                            testTag = "settings_advance_mode_item"
                        )
                    }
                }

                item {
                    SettingsSectionHeader(appString(R.string.settings_section_data_security))
                    SettingsGroupCard {
                        SettingsRowItem(
                            icon = Icons.Rounded.Backup,
                            title = appString(R.string.settings_backup),
                            subtitle = appString(R.string.settings_backup_desc),
                            onClick = onOpenBackup,
                            testTag = "settings_backup_item"
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                        SettingsRowItem(
                            icon = Icons.Rounded.History,
                            title = appString(R.string.p9_audit_history_title),
                            subtitle = appString(R.string.p9_audit_history_subtitle),
                            onClick = onOpenAuditHistory,
                            testTag = "settings_audit_history_item"
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                        SettingsRowItem(
                            icon = Icons.Rounded.DeleteOutline,
                            title = appString(R.string.p9_recycle_bin_title),
                            subtitle = appString(R.string.p9_recycle_bin_subtitle),
                            onClick = onOpenRecycleBin,
                            testTag = "settings_recycle_bin_item"
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                        SettingsRowItem(
                            icon = Icons.Rounded.Sync,
                            title = appString(R.string.p9_sync_status_title),
                            subtitle = appString(R.string.p9_sync_status_subtitle),
                            onClick = onOpenSyncStatus,
                            testTag = "settings_sync_status_item"
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                        SettingsRowItem(
                            icon = Icons.Rounded.Security,
                            title = appString(R.string.p15_security_dashboard_title),
                            subtitle = appString(R.string.p15_security_dashboard_subtitle),
                            onClick = onOpenSecurityDashboard,
                            testTag = "settings_security_dashboard_item"
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                        SettingsRowItem(
                            icon = Icons.Rounded.Lock,
                            title = appString(R.string.p15_sessions_devices_title),
                            subtitle = appString(R.string.p15_sessions_devices_subtitle),
                            onClick = onOpenSessionsAndDevices,
                            testTag = "settings_sessions_devices_item"
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                        SettingsRowItem(
                            icon = Icons.Rounded.Security,
                            title = appString(R.string.settings_privacy_security),
                            subtitle = appString(R.string.settings_privacy_security_desc),
                            onClick = { viewModel.openDialog(SettingsActiveDialog.PRIVACY_SECURITY) },
                            testTag = "settings_security_item"
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                        SettingsRowItem(
                            icon = Icons.Rounded.Info,
                            title = appString(R.string.settings_app_info),
                            subtitle = appString(R.string.settings_app_info_desc),
                            onClick = { viewModel.openDialog(SettingsActiveDialog.APP_INFO) },
                            testTag = "settings_app_info_item"
                        )
                    }
                }

                item {
                    SettingsGroupCard {
                        SettingsRowItem(
                            icon = Icons.AutoMirrored.Rounded.Logout,
                            title = appString(R.string.settings_logout),
                            subtitle = appString(R.string.settings_logout_desc),
                            tint = MaterialTheme.colorScheme.error,
                            onClick = { viewModel.openDialog(SettingsActiveDialog.LOGOUT_CONFIRM) },
                            testTag = "settings_logout_item"
                        )
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                }
            }
        }
    }

    // Active Settings Dialogs
    when (controls.activeDialog) {
        SettingsActiveDialog.NONE -> Unit

        SettingsActiveDialog.OWNER_ACCOUNT -> {
            val owner = data.owner
            AlertDialog(
                onDismissRequest = viewModel::dismissDialog,
                icon = { Icon(Icons.Rounded.Person, contentDescription = null) },
                title = { Text(appString(R.string.settings_owner_account)) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (owner != null) {
                            Text("${appString(R.string.p11_label_owner_id)}: ${owner.ownerCode}")
                            Text("${appString(R.string.p11_label_dairy_id)}: ${owner.tenantDairyId}")
                            Text("${appString(R.string.label_owner_name)}: ${owner.ownerName}")
                            Text("${appString(R.string.label_mobile_number)}: ${owner.mobileNumber}")
                            Text("${appString(R.string.p11_label_initial_status)}: ${owner.accountStatus.name}")
                            if (!owner.email.isNullOrBlank()) {
                                Text("${appString(R.string.label_email_optional)}: ${owner.email}")
                            }
                            Text(
                                text = DateTimeFormatterUtil.formatDisplayDate(
                                    owner.createdAt,
                                    data.settings.language.code
                                ),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                confirmButton = {
                    Button(onClick = viewModel::dismissDialog) {
                        Text(appString(R.string.action_close))
                    }
                }
            )
        }

        SettingsActiveDialog.CHANGE_PASSWORD -> {
            val cp = controls.changePassword
            AlertDialog(
                onDismissRequest = viewModel::dismissDialog,
                icon = { Icon(Icons.Rounded.Key, contentDescription = null) },
                title = { Text(appString(R.string.settings_change_password)) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        DairyPasswordField(
                            value = cp.currentPassword,
                            onValueChange = viewModel::onCurrentPasswordChange,
                            label = appString(R.string.label_current_password),
                            leadingIcon = Icons.Rounded.Lock,
                            passwordVisible = cp.passwordVisible,
                            onToggleVisibility = viewModel::togglePasswordVisibility,
                            testTag = "cp_current_input"
                        )
                        DairyPasswordField(
                            value = cp.newPassword,
                            onValueChange = viewModel::onNewPasswordChange,
                            label = appString(R.string.label_new_password),
                            leadingIcon = Icons.Rounded.Lock,
                            passwordVisible = cp.passwordVisible,
                            onToggleVisibility = viewModel::togglePasswordVisibility,
                            testTag = "cp_new_input"
                        )
                        DairyPasswordField(
                            value = cp.confirmPassword,
                            onValueChange = viewModel::onConfirmPasswordChange,
                            label = appString(R.string.label_confirm_new_password),
                            leadingIcon = Icons.Rounded.Lock,
                            passwordVisible = cp.passwordVisible,
                            onToggleVisibility = viewModel::togglePasswordVisibility,
                            testTag = "cp_confirm_input"
                        )
                        cp.errorRes?.let { errId ->
                            Text(
                                text = appString(errId),
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }
                },
                confirmButton = {
                    Button(
                        onClick = viewModel::submitChangePassword,
                        enabled = !cp.isLoading,
                        modifier = Modifier.testTag("cp_submit_button")
                    ) {
                        Text(appString(R.string.action_save))
                    }
                },
                dismissButton = {
                    TextButton(onClick = viewModel::dismissDialog) {
                        Text(appString(R.string.action_cancel))
                    }
                }
            )
        }

        SettingsActiveDialog.LANGUAGE -> {
            AlertDialog(
                onDismissRequest = viewModel::dismissDialog,
                icon = { Icon(Icons.Rounded.Language, contentDescription = null) },
                title = { Text(appString(R.string.settings_language)) },
                text = {
                    Column {
                        AppLanguage.entries.forEach { lang ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .minimumInteractiveComponentSize()
                                    .clickable { viewModel.selectLanguage(lang) }
                                    .padding(vertical = 6.dp)
                                    .testTag("language_option_${lang.code}"),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = data.settings.language == lang,
                                    onClick = { viewModel.selectLanguage(lang) }
                                )
                                Text(
                                    text = when (lang) {
                                        AppLanguage.MARATHI -> appString(R.string.lang_marathi)
                                        AppLanguage.ENGLISH -> appString(R.string.lang_english)
                                    },
                                    style = MaterialTheme.typography.bodyLarge
                                )
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = viewModel::dismissDialog) {
                        Text(appString(R.string.action_close))
                    }
                }
            )
        }

        SettingsActiveDialog.THEME -> {
            AlertDialog(
                onDismissRequest = viewModel::dismissDialog,
                icon = { Icon(Icons.Rounded.Palette, contentDescription = null) },
                title = { Text(appString(R.string.settings_theme)) },
                text = {
                    Column {
                        ThemeMode.entries.forEach { mode ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .minimumInteractiveComponentSize()
                                    .clickable { viewModel.selectTheme(mode) }
                                    .padding(vertical = 6.dp)
                                    .testTag("theme_option_${mode.name}"),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = data.settings.themeMode == mode,
                                    onClick = { viewModel.selectTheme(mode) }
                                )
                                Text(
                                    text = when (mode) {
                                        ThemeMode.LIGHT -> appString(R.string.theme_light)
                                        ThemeMode.DARK -> appString(R.string.theme_dark)
                                        ThemeMode.SYSTEM -> appString(R.string.theme_system)
                                    },
                                    style = MaterialTheme.typography.bodyLarge
                                )
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = viewModel::dismissDialog) {
                        Text(appString(R.string.action_close))
                    }
                }
            )
        }

        SettingsActiveDialog.ADVANCE_DEDUCTION_MODE -> {
            var selectedMode by remember(data.settings) {
                mutableStateOf(data.settings.advanceDeductionMode)
            }
            var fixedText by remember(data.settings) {
                mutableStateOf(data.settings.fixedAdvanceDeductionAmount)
            }
            AlertDialog(
                onDismissRequest = viewModel::dismissDialog,
                icon = { Icon(Icons.Rounded.AccountBalanceWallet, contentDescription = null) },
                title = { Text(appString(R.string.r6_advance_mode_label)) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        com.omkar.dairy.domain.model.AdvanceDeductionMode.entries.forEach { mode ->
                            androidx.compose.material3.FilterChip(
                                selected = selectedMode == mode,
                                onClick = { selectedMode = mode },
                                label = { Text(com.omkar.dairy.presentation.receipts.advanceModeLabel(mode)) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("settings_adv_mode_${mode.name}")
                            )
                        }
                        if (selectedMode == com.omkar.dairy.domain.model.AdvanceDeductionMode.FIXED_DEDUCTION) {
                            OutlinedTextField(
                                value = fixedText,
                                onValueChange = { fixedText = it.filter { ch -> ch.isDigit() || ch == '.' } },
                                label = { Text(appString(R.string.r6_default_fixed_adv_label)) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("settings_fixed_adv_input")
                            )
                        }
                    }
                },
                confirmButton = {
                    Button(
                        onClick = { viewModel.saveAdvanceDeductionSettings(selectedMode, fixedText) },
                        modifier = Modifier.testTag("settings_save_adv_mode_btn")
                    ) {
                        Text(appString(R.string.action_save))
                    }
                },
                dismissButton = {
                    TextButton(onClick = viewModel::dismissDialog) {
                        Text(appString(R.string.action_cancel))
                    }
                }
            )
        }

        SettingsActiveDialog.COLLECTION_RULES -> {
            val rules = controls.collectionRules
            AlertDialog(
                onDismissRequest = viewModel::dismissDialog,
                icon = { Icon(Icons.Rounded.Tune, contentDescription = null) },
                title = { Text(appString(R.string.settings_collection_rules)) },
                text = {
                    Column(
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = appString(R.string.label_allow_future_date),
                                    style = MaterialTheme.typography.titleSmall
                                )
                                Text(
                                    text = appString(R.string.label_allow_future_date_desc),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = rules.allowFutureDates,
                                onCheckedChange = viewModel::onAllowFutureDatesChange,
                                modifier = Modifier.testTag("allow_future_dates_switch")
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = rules.minFatText,
                                onValueChange = viewModel::onMinFatLimitChange,
                                label = { Text(appString(R.string.label_min_fat_limit)) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = rules.maxFatText,
                                onValueChange = viewModel::onMaxFatLimitChange,
                                label = { Text(appString(R.string.label_max_fat_limit)) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = rules.minSnfText,
                                onValueChange = viewModel::onMinSnfLimitChange,
                                label = { Text(appString(R.string.label_min_snf_limit)) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = rules.maxSnfText,
                                onValueChange = viewModel::onMaxSnfLimitChange,
                                label = { Text(appString(R.string.label_max_snf_limit)) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = appString(R.string.label_variation_alerts_enabled),
                                    style = MaterialTheme.typography.titleSmall
                                )
                                Text(
                                    text = appString(R.string.label_variation_alerts_enabled_desc),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = rules.variationAlertsEnabled,
                                onCheckedChange = viewModel::onVariationAlertsEnabledChange,
                                modifier = Modifier.testTag("variation_alerts_switch")
                            )
                        }

                        if (rules.variationAlertsEnabled) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = rules.variationLookbackText,
                                    onValueChange = viewModel::onVariationLookbackChange,
                                    label = { Text(appString(R.string.label_variation_lookback)) },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    singleLine = true,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("variation_lookback_input")
                                )
                                OutlinedTextField(
                                    value = rules.variationMinSamplesText,
                                    onValueChange = viewModel::onVariationMinSamplesChange,
                                    label = { Text(appString(R.string.label_variation_min_samples)) },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    singleLine = true,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("variation_min_samples_input")
                                )
                            }

                            OutlinedTextField(
                                value = rules.qtyVariationPercentText,
                                onValueChange = viewModel::onQtyVariationPercentChange,
                                label = { Text(appString(R.string.label_qty_variation_percent)) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("variation_qty_pct_input")
                            )

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = rules.fatVariationToleranceText,
                                    onValueChange = viewModel::onFatVariationToleranceChange,
                                    label = { Text(appString(R.string.label_fat_variation_tolerance)) },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    singleLine = true,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("variation_fat_tol_input")
                                )
                                OutlinedTextField(
                                    value = rules.snfVariationToleranceText,
                                    onValueChange = viewModel::onSnfVariationToleranceChange,
                                    label = { Text(appString(R.string.label_snf_variation_tolerance)) },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    singleLine = true,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("variation_snf_tol_input")
                                )
                            }
                        }

                        rules.errorRes?.let { errId ->
                            Text(
                                text = appString(errId),
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }
                },
                confirmButton = {
                    Button(
                        onClick = viewModel::saveCollectionRules,
                        enabled = !rules.isSaving,
                        modifier = Modifier.testTag("save_collection_rules_button")
                    ) {
                        Text(appString(R.string.action_save))
                    }
                },
                dismissButton = {
                    TextButton(onClick = viewModel::dismissDialog) {
                        Text(appString(R.string.action_cancel))
                    }
                }
            )
        }

        SettingsActiveDialog.BACKUP_PLACEHOLDER -> {
            AlertDialog(
                onDismissRequest = viewModel::dismissDialog,
                icon = { Icon(Icons.Rounded.Backup, contentDescription = null) },
                title = { Text(appString(R.string.settings_backup)) },
                text = { Text(appString(R.string.backup_placeholder_note)) },
                confirmButton = {
                    Button(onClick = viewModel::dismissDialog) {
                        Text(appString(R.string.action_ok))
                    }
                }
            )
        }

        SettingsActiveDialog.PRIVACY_SECURITY -> {
            val currentSettings = data.settings
            AlertDialog(
                onDismissRequest = viewModel::dismissDialog,
                icon = { Icon(Icons.Rounded.Security, contentDescription = null) },
                title = { Text(appString(R.string.settings_privacy_security)) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = appString(R.string.label_auto_lock),
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    text = appString(R.string.label_auto_lock_desc),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = currentSettings.autoLockEnabled,
                                onCheckedChange = { enabled ->
                                    viewModel.updateAutoLock(enabled, currentSettings.autoLockTimeoutMinutes)
                                },
                                modifier = Modifier.testTag("auto_lock_switch")
                            )
                        }

                        if (currentSettings.autoLockEnabled) {
                            Text(
                                text = appString(
                                    R.string.label_auto_lock_timeout,
                                    currentSettings.autoLockTimeoutMinutes
                                ),
                                style = MaterialTheme.typography.labelMedium
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(1, 5, 15, 30).forEach { mins ->
                                    FilterChip(
                                        selected = currentSettings.autoLockTimeoutMinutes == mins,
                                        onClick = { viewModel.updateAutoLock(true, mins) },
                                        label = { Text("${mins}m") }
                                    )
                                }
                            }
                        }

                        OutlinedButton(
                            onClick = viewModel::regenerateRecoveryKey,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Rounded.Key, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.size(6.dp))
                            Text(appString(R.string.action_regenerate_recovery_key))
                        }

                        controls.generatedRecoveryKey?.let { newKey ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.primaryContainer,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = newKey,
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        }

                        Text(
                            text = appString(R.string.security_encryption_info),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                confirmButton = {
                    Button(onClick = viewModel::dismissDialog) {
                        Text(appString(R.string.action_close))
                    }
                }
            )
        }

        SettingsActiveDialog.APP_INFO -> {
            AlertDialog(
                onDismissRequest = viewModel::dismissDialog,
                icon = { Icon(Icons.Rounded.Info, contentDescription = null) },
                title = { Text(appString(R.string.app_name)) },
                text = {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.testTag("app_info_dialog")
                    ) {
                        Text(
                            text = appString(
                                R.string.about_version_label,
                                BuildConfig.VERSION_NAME,
                                BuildConfig.VERSION_CODE
                            ),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = appString(R.string.about_modules_summary),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = appString(R.string.app_info_architecture),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
                        Text(
                            text = appString(R.string.about_contact_header),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        data.dairyProfile?.let { profile ->
                            Text(
                                text = appString(
                                    R.string.about_dairy_contact_line,
                                    profile.dairyName,
                                    profile.mobileNumber
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        val helplineNumber = helplineConfig?.number?.trim()?.takeIf { it.isNotEmpty() }
                        val context = LocalContext.current
                        if (helplineNumber != null) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { dialHelplineNumber(context, helplineNumber) }
                                    .testTag("app_info_helpline_row")
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Call,
                                        contentDescription = appString(R.string.cd_call_helpline),
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = appString(R.string.about_helpline_line, helplineNumber),
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        } else {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("app_info_helpline_row")
                            ) {
                                Text(
                                    text = appString(R.string.helpline_not_configured_msg),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier
                                        .padding(horizontal = 10.dp, vertical = 8.dp)
                                        .testTag("app_info_helpline_not_configured_text")
                                )
                            }
                        }
                        val contactEmail = data.owner?.email?.takeIf { it.isNotBlank() }
                            ?: "omkarjankar0102@gmail.com"
                        Text(
                            text = appString(R.string.about_support_email, contactEmail),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                confirmButton = {
                    Button(
                        onClick = viewModel::dismissDialog,
                        modifier = Modifier.testTag("app_info_ok_button")
                    ) {
                        Text(appString(R.string.action_ok))
                    }
                }
            )
        }

        SettingsActiveDialog.LOGOUT_CONFIRM -> {
            AlertDialog(
                onDismissRequest = viewModel::dismissDialog,
                icon = {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Logout,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error
                    )
                },
                title = { Text(appString(R.string.logout_confirm_title)) },
                text = { Text(appString(R.string.logout_confirm_message)) },
                confirmButton = {
                    Button(
                        onClick = viewModel::confirmLogout,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error
                        ),
                        modifier = Modifier.testTag("confirm_logout_button")
                    ) {
                        Text(appString(R.string.settings_logout))
                    }
                },
                dismissButton = {
                    TextButton(onClick = viewModel::dismissDialog) {
                        Text(appString(R.string.action_cancel))
                    }
                }
            )
        }
    }
}

@Composable
private fun SettingsSectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
    )
}

@Composable
private fun SettingsGroupCard(content: @Composable () -> Unit) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column { content() }
    }
}

@Composable
private fun SettingsRowItem(
    icon: ImageVector,
    title: String,
    subtitle: String,
    tint: Color = MaterialTheme.colorScheme.primary,
    onClick: () -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(tint.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(22.dp)
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = if (tint == MaterialTheme.colorScheme.error) tint else MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

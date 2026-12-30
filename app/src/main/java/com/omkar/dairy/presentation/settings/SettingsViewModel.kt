package com.omkar.dairy.presentation.settings

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.R
import com.omkar.dairy.domain.model.AdvanceDeductionMode
import com.omkar.dairy.domain.model.AppLanguage
import com.omkar.dairy.domain.model.AppSettings
import com.omkar.dairy.domain.model.AuthError
import com.omkar.dairy.domain.model.DairyProfile
import com.omkar.dairy.domain.model.DomainResult
import com.omkar.dairy.domain.model.OwnerAccount
import com.omkar.dairy.domain.model.ThemeMode
import com.omkar.dairy.domain.repository.DairyProfileRepository
import com.omkar.dairy.domain.repository.HelplineConfig
import com.omkar.dairy.domain.repository.HelplineConfigRepository
import com.omkar.dairy.domain.repository.OwnerRepository
import com.omkar.dairy.domain.repository.SettingsRepository
import com.omkar.dairy.domain.usecase.ValidationUseCases
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SettingsDataState(
    val owner: OwnerAccount? = null,
    val dairyProfile: DairyProfile? = null,
    val settings: AppSettings = AppSettings()
)

data class ChangePasswordDialogState(
    val currentPassword: String = "",
    val newPassword: String = "",
    val confirmPassword: String = "",
    val passwordVisible: Boolean = false,
    @StringRes val errorRes: Int? = null,
    val isLoading: Boolean = false
)

data class CollectionRulesDialogState(
    val allowFutureDates: Boolean = false,
    val minFatText: String = "",
    val maxFatText: String = "",
    val minSnfText: String = "",
    val maxSnfText: String = "",
    val variationAlertsEnabled: Boolean = true,
    val variationLookbackText: String = "10",
    val variationMinSamplesText: String = "3",
    val qtyVariationPercentText: String = "20",
    val fatVariationToleranceText: String = "0.5",
    val snfVariationToleranceText: String = "0.5",
    @StringRes val errorRes: Int? = null,
    val isSaving: Boolean = false
)

enum class SettingsActiveDialog {
    NONE,
    OWNER_ACCOUNT,
    CHANGE_PASSWORD,
    LANGUAGE,
    THEME,
    COLLECTION_RULES,
    ADVANCE_DEDUCTION_MODE,
    BACKUP_PLACEHOLDER,
    PRIVACY_SECURITY,
    APP_INFO,
    LOGOUT_CONFIRM
}

data class SettingsUiControls(
    val activeDialog: SettingsActiveDialog = SettingsActiveDialog.NONE,
    val changePassword: ChangePasswordDialogState = ChangePasswordDialogState(),
    val collectionRules: CollectionRulesDialogState = CollectionRulesDialogState(),
    val generatedRecoveryKey: String? = null,
    @StringRes val snackbarMessageRes: Int? = null,
    val loggedOut: Boolean = false
)

class SettingsViewModel(
    private val ownerRepository: OwnerRepository,
    dairyProfileRepository: DairyProfileRepository,
    private val settingsRepository: SettingsRepository,
    helplineConfigRepository: HelplineConfigRepository? = null
) : ViewModel() {

    val helplineConfig: StateFlow<HelplineConfig?> =
        (helplineConfigRepository?.observeHelpline() ?: flowOf(null))
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000L),
                initialValue = null
            )

    val dataState: StateFlow<SettingsDataState> = combine(
        ownerRepository.observeOwner(),
        dairyProfileRepository.observeDairyProfile(),
        settingsRepository.observeSettings()
    ) { owner, profile, settings ->
        SettingsDataState(owner = owner, dairyProfile = profile, settings = settings)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = SettingsDataState()
    )

    private val _controls = MutableStateFlow(SettingsUiControls())
    val controls: StateFlow<SettingsUiControls> = _controls.asStateFlow()

    fun openDialog(dialog: SettingsActiveDialog) {
        val currentSettings = dataState.value.settings
        _controls.update {
            it.copy(
                activeDialog = dialog,
                changePassword = ChangePasswordDialogState(),
                collectionRules = if (dialog == SettingsActiveDialog.COLLECTION_RULES) {
                    CollectionRulesDialogState(
                        allowFutureDates = currentSettings.allowFutureCollectionDate,
                        minFatText = currentSettings.minFatLimit?.toString() ?: "",
                        maxFatText = currentSettings.maxFatLimit?.toString() ?: "",
                        minSnfText = currentSettings.minSnfLimit?.toString() ?: "",
                        maxSnfText = currentSettings.maxSnfLimit?.toString() ?: "",
                        variationAlertsEnabled = currentSettings.variationAlertsEnabled,
                        variationLookbackText = currentSettings.variationLookbackCount.toString(),
                        variationMinSamplesText = currentSettings.variationMinSamples.toString(),
                        qtyVariationPercentText = formatCleanSettingDecimal(currentSettings.qtyVariationPercent),
                        fatVariationToleranceText = formatCleanSettingDecimal(currentSettings.fatVariationTolerance),
                        snfVariationToleranceText = formatCleanSettingDecimal(currentSettings.snfVariationTolerance)
                    )
                } else {
                    it.collectionRules
                }
            )
        }
    }

    private fun formatCleanSettingDecimal(value: Double): String {
        return if (value % 1.0 == 0.0) value.toInt().toString() else value.toString()
    }

    fun onAllowFutureDatesChange(enabled: Boolean) = _controls.update {
        it.copy(collectionRules = it.collectionRules.copy(allowFutureDates = enabled, errorRes = null))
    }

    fun onMinFatLimitChange(v: String) = _controls.update {
        it.copy(collectionRules = it.collectionRules.copy(minFatText = v, errorRes = null))
    }

    fun onMaxFatLimitChange(v: String) = _controls.update {
        it.copy(collectionRules = it.collectionRules.copy(maxFatText = v, errorRes = null))
    }

    fun onMinSnfLimitChange(v: String) = _controls.update {
        it.copy(collectionRules = it.collectionRules.copy(minSnfText = v, errorRes = null))
    }

    fun onMaxSnfLimitChange(v: String) = _controls.update {
        it.copy(collectionRules = it.collectionRules.copy(maxSnfText = v, errorRes = null))
    }

    fun onVariationAlertsEnabledChange(enabled: Boolean) = _controls.update {
        it.copy(collectionRules = it.collectionRules.copy(variationAlertsEnabled = enabled, errorRes = null))
    }

    fun onVariationLookbackChange(v: String) = _controls.update {
        it.copy(collectionRules = it.collectionRules.copy(variationLookbackText = v.filter { ch -> ch.isDigit() }, errorRes = null))
    }

    fun onVariationMinSamplesChange(v: String) = _controls.update {
        it.copy(collectionRules = it.collectionRules.copy(variationMinSamplesText = v.filter { ch -> ch.isDigit() }, errorRes = null))
    }

    fun onQtyVariationPercentChange(v: String) = _controls.update {
        it.copy(collectionRules = it.collectionRules.copy(qtyVariationPercentText = v, errorRes = null))
    }

    fun onFatVariationToleranceChange(v: String) = _controls.update {
        it.copy(collectionRules = it.collectionRules.copy(fatVariationToleranceText = v, errorRes = null))
    }

    fun onSnfVariationToleranceChange(v: String) = _controls.update {
        it.copy(collectionRules = it.collectionRules.copy(snfVariationToleranceText = v, errorRes = null))
    }

    fun saveCollectionRules() {
        val rules = _controls.value.collectionRules
        val (minFat, minFatValid) = com.omkar.dairy.domain.usecase.CollectionValidation.parseOptionalDecimal(rules.minFatText)
        val (maxFat, maxFatValid) = com.omkar.dairy.domain.usecase.CollectionValidation.parseOptionalDecimal(rules.maxFatText)
        val (minSnf, minSnfValid) = com.omkar.dairy.domain.usecase.CollectionValidation.parseOptionalDecimal(rules.minSnfText)
        val (maxSnf, maxSnfValid) = com.omkar.dairy.domain.usecase.CollectionValidation.parseOptionalDecimal(rules.maxSnfText)

        if (!minFatValid || !maxFatValid || !minSnfValid || !maxSnfValid) {
            _controls.update {
                it.copy(collectionRules = rules.copy(errorRes = R.string.err_collection_fat_invalid))
            }
            return
        }
        if ((minFat != null && maxFat != null && minFat > maxFat) ||
            (minSnf != null && maxSnf != null && minSnf > maxSnf)
        ) {
            _controls.update {
                it.copy(collectionRules = rules.copy(errorRes = R.string.err_invalid_limit_range))
            }
            return
        }

        val lookback = rules.variationLookbackText.toIntOrNull()
        val minSamples = rules.variationMinSamplesText.toIntOrNull()
        val qtyPct = rules.qtyVariationPercentText.trim().replace(',', '.').toDoubleOrNull()
        val fatTol = rules.fatVariationToleranceText.trim().replace(',', '.').toDoubleOrNull()
        val snfTol = rules.snfVariationToleranceText.trim().replace(',', '.').toDoubleOrNull()

        if (lookback == null || lookback !in 1..60 ||
            minSamples == null || minSamples !in 1..lookback ||
            qtyPct == null || !qtyPct.isFinite() || qtyPct < 1.0 || qtyPct > 500.0 ||
            fatTol == null || !fatTol.isFinite() || fatTol < 0.05 || fatTol > 10.0 ||
            snfTol == null || !snfTol.isFinite() || snfTol < 0.05 || snfTol > 10.0
        ) {
            _controls.update {
                it.copy(collectionRules = rules.copy(errorRes = R.string.err_variation_settings_invalid))
            }
            return
        }

        viewModelScope.launch {
            _controls.update { it.copy(collectionRules = rules.copy(isSaving = true, errorRes = null)) }
            settingsRepository.updateCollectionRules(
                allowFutureCollectionDate = rules.allowFutureDates,
                minFatLimit = minFat,
                maxFatLimit = maxFat,
                minSnfLimit = minSnf,
                maxSnfLimit = maxSnf,
                variationAlertsEnabled = rules.variationAlertsEnabled,
                variationLookbackCount = lookback,
                variationMinSamples = minSamples,
                qtyVariationPercent = qtyPct,
                fatVariationTolerance = fatTol,
                snfVariationTolerance = snfTol
            )
            _controls.update {
                it.copy(
                    activeDialog = SettingsActiveDialog.NONE,
                    collectionRules = CollectionRulesDialogState(),
                    snackbarMessageRes = R.string.msg_collection_rules_saved
                )
            }
        }
    }

    fun dismissDialog() {
        _controls.update {
            it.copy(
                activeDialog = SettingsActiveDialog.NONE,
                generatedRecoveryKey = null
            )
        }
    }

    fun selectLanguage(language: AppLanguage) {
        viewModelScope.launch {
            settingsRepository.updateLanguage(language)
            dismissDialog()
        }
    }

    fun selectTheme(themeMode: ThemeMode) {
        viewModelScope.launch {
            settingsRepository.updateThemeMode(themeMode)
            dismissDialog()
        }
    }

    fun updateAutoLock(enabled: Boolean, timeoutMinutes: Int) {
        viewModelScope.launch {
            settingsRepository.updateAutoLock(enabled, timeoutMinutes)
        }
    }

    fun regenerateRecoveryKey() {
        viewModelScope.launch {
            when (val res = ownerRepository.regenerateRecoveryKey()) {
                is DomainResult.Success -> {
                    _controls.update { it.copy(generatedRecoveryKey = res.data) }
                }
                is DomainResult.Failure -> {
                    _controls.update { it.copy(snackbarMessageRes = R.string.err_generic_db) }
                }
            }
        }
    }

    fun onCurrentPasswordChange(v: String) = _controls.update {
        it.copy(changePassword = it.changePassword.copy(currentPassword = v, errorRes = null))
    }

    fun onNewPasswordChange(v: String) = _controls.update {
        it.copy(changePassword = it.changePassword.copy(newPassword = v, errorRes = null))
    }

    fun onConfirmPasswordChange(v: String) = _controls.update {
        it.copy(changePassword = it.changePassword.copy(confirmPassword = v, errorRes = null))
    }

    fun togglePasswordVisibility() = _controls.update {
        it.copy(changePassword = it.changePassword.copy(passwordVisible = !it.changePassword.passwordVisible))
    }

    fun submitChangePassword() {
        val cp = _controls.value.changePassword
        if (!ValidationUseCases.validatePasswordStrength(cp.newPassword)) {
            _controls.update { it.copy(changePassword = cp.copy(errorRes = R.string.err_password_weak)) }
            return
        }
        if (cp.newPassword != cp.confirmPassword) {
            _controls.update { it.copy(changePassword = cp.copy(errorRes = R.string.err_password_mismatch)) }
            return
        }

        viewModelScope.launch {
            _controls.update { it.copy(changePassword = cp.copy(isLoading = true, errorRes = null)) }
            when (val res = ownerRepository.changePassword(cp.currentPassword, cp.newPassword)) {
                is DomainResult.Success -> {
                    _controls.update {
                        it.copy(
                            activeDialog = SettingsActiveDialog.NONE,
                            changePassword = ChangePasswordDialogState(),
                            snackbarMessageRes = R.string.msg_password_changed
                        )
                    }
                }
                is DomainResult.Failure -> {
                    val errRes = if (res.error == AuthError.WRONG_CURRENT_PASSWORD) {
                        R.string.err_current_password_wrong
                    } else {
                        R.string.err_generic_db
                    }
                    _controls.update {
                        it.copy(changePassword = cp.copy(isLoading = false, errorRes = errRes))
                    }
                }
            }
        }
    }

    fun confirmLogout() {
        viewModelScope.launch {
            ownerRepository.logout(lockedByInactivity = false)
            _controls.update {
                it.copy(activeDialog = SettingsActiveDialog.NONE, loggedOut = true)
            }
        }
    }

    fun saveAdvanceDeductionSettings(mode: AdvanceDeductionMode, fixedAmount: String) {
        viewModelScope.launch {
            val clean = fixedAmount.trim().ifBlank { "0.00" }
            settingsRepository.updateAdvanceDeductionSettings(mode, clean)
            _controls.update {
                it.copy(
                    activeDialog = SettingsActiveDialog.NONE,
                    snackbarMessageRes = R.string.r6_msg_advance_mode_saved
                )
            }
        }
    }

    fun consumeSnackbar() {
        _controls.update { it.copy(snackbarMessageRes = null) }
    }

    fun consumeLoggedOut() {
        _controls.update { it.copy(loggedOut = false) }
    }

    class Factory(
        private val ownerRepository: OwnerRepository,
        private val dairyProfileRepository: DairyProfileRepository,
        private val settingsRepository: SettingsRepository,
        private val helplineConfigRepository: HelplineConfigRepository? = null
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return SettingsViewModel(
                ownerRepository,
                dairyProfileRepository,
                settingsRepository,
                helplineConfigRepository
            ) as T
        }
    }
}

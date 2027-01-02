package com.omkar.dairy.presentation.auth

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.R
import com.omkar.dairy.data.local.RememberedCredentialsStore
import com.omkar.dairy.domain.model.AuthError
import com.omkar.dairy.domain.model.DomainResult
import com.omkar.dairy.domain.model.UnifiedLoginOutcome
import com.omkar.dairy.domain.repository.DairyProfileRepository
import com.omkar.dairy.domain.repository.OwnerRepository
import com.omkar.dairy.domain.usecase.ValidationUseCases
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class OtpRecoveryStep {
    ENTER_MOBILE,
    VERIFY_OTP,
    SET_NEW_PASSWORD
}

data class LoginUiState(
    val userId: String = "",
    val password: String = "",
    val passwordVisible: Boolean = false,
    val rememberCredentials: Boolean = false,
    @StringRes val userIdError: Int? = null,
    @StringRes val passwordError: Int? = null,
    @StringRes val formError: Int? = null,
    val isLoading: Boolean = false,
    val showInactivityBanner: Boolean = false,
    val isAdminInitialized: Boolean = true,
    val isAdminSetupCompleted: Boolean = true,
    val navigateToAdminDashboard: Boolean = false,
    val navigateToDashboard: Boolean = false,
    val navigateToProfileSetup: Boolean = false,
    val navigateToCustomerDashboard: Boolean = false
)

data class ForgotPasswordUiState(
    val useRecoveryKeyMode: Boolean = false,
    val otpStep: OtpRecoveryStep = OtpRecoveryStep.ENTER_MOBILE,
    val mobileNumber: String = "",
    val otpCode: String = "",
    val maskedMobile: String = "",
    val localChannelOtpCode: String? = null,
    val remainingAttempts: Int = 5,
    val expiresAtMillis: Long = 0L,
    val recoveryKey: String = "",
    val newPassword: String = "",
    val confirmNewPassword: String = "",
    val passwordVisible: Boolean = false,
    @StringRes val mobileError: Int? = null,
    @StringRes val otpError: Int? = null,
    @StringRes val recoveryKeyError: Int? = null,
    @StringRes val newPasswordError: Int? = null,
    @StringRes val confirmPasswordError: Int? = null,
    @StringRes val formError: Int? = null,
    val isLoading: Boolean = false,
    val otpResetCompleted: Boolean = false,
    val rotatedRecoveryKey: String? = null
)

class AuthViewModel(
    private val ownerRepository: OwnerRepository,
    private val dairyProfileRepository: DairyProfileRepository,
    private val rememberedCredentialsStore: RememberedCredentialsStore? = null
) : ViewModel() {

    private val _loginState = MutableStateFlow(LoginUiState())
    val loginState: StateFlow<LoginUiState> = _loginState.asStateFlow()

    private val _forgotState = MutableStateFlow(ForgotPasswordUiState())
    val forgotState: StateFlow<ForgotPasswordUiState> = _forgotState.asStateFlow()

    init {
        viewModelScope.launch {
            ownerRepository.observeIsAdminInitialized().collectLatest { initialized ->
                _loginState.update { it.copy(isAdminInitialized = initialized) }
            }
        }
        viewModelScope.launch {
            ownerRepository.observeIsAdminSetupCompleted().collectLatest { completed ->
                _loginState.update { it.copy(isAdminSetupCompleted = completed) }
            }
        }
        if (rememberedCredentialsStore != null) {
            viewModelScope.launch {
                val saved = rememberedCredentialsStore.load() ?: return@launch
                _loginState.update { current ->
                    if (current.userId.isEmpty() && current.password.isEmpty()) {
                        current.copy(
                            userId = saved.userId,
                            password = saved.password,
                            rememberCredentials = true
                        )
                    } else {
                        current
                    }
                }
            }
        }
    }

    fun setInactivityLockBanner(locked: Boolean) {
        _loginState.update { it.copy(showInactivityBanner = locked) }
    }

    // --- Unified Multi-Role Login Handlers ---
    fun onLoginUserIdChange(v: String) {
        val cleaned = v.take(40)
        _loginState.update { it.copy(userId = cleaned, userIdError = null, formError = null) }
    }

    fun onLoginPasswordChange(v: String) = _loginState.update {
        it.copy(password = v, passwordError = null, formError = null)
    }

    fun toggleLoginPasswordVisibility() = _loginState.update {
        it.copy(passwordVisible = !it.passwordVisible)
    }

    fun onRememberCredentialsChange(checked: Boolean) {
        val s = _loginState.value
        if (checked) {
            if (s.userId.trim().isEmpty() || s.password.isEmpty()) {
                return
            }
            _loginState.update { it.copy(rememberCredentials = true) }
        } else {
            _loginState.update { it.copy(rememberCredentials = false) }
            if (rememberedCredentialsStore != null) {
                viewModelScope.launch {
                    rememberedCredentialsStore.clear()
                }
            }
        }
    }

    fun submitLogin() {
        val s = _loginState.value
        if (s.isLoading) return
        val trimmedId = s.userId.trim()
        val idErr = if (trimmedId.length >= 3) null else R.string.err_user_id_invalid
        val passErr = if (s.password.isNotEmpty()) null else R.string.err_invalid_credentials

        if (idErr != null || passErr != null) {
            if (com.example.BuildConfig.DEBUG) {
                com.omkar.dairy.debug.DebugAuthDiagnostics.recordStage(
                    stage = "INPUT_VALIDATION",
                    errorCode = if (idErr != null) "USER_ID_TOO_SHORT" else "PASSWORD_EMPTY",
                    status = "UI_VALIDATION_FAILED"
                )
            }
            _loginState.update { it.copy(userIdError = idErr, passwordError = passErr) }
            return
        }

        viewModelScope.launch {
            _loginState.update { it.copy(isLoading = true, formError = null) }
            when (val res = ownerRepository.loginUnified(trimmedId, s.password)) {
                is DomainResult.Success -> {
                    if (rememberedCredentialsStore != null) {
                        if (s.rememberCredentials && trimmedId.isNotEmpty() && s.password.isNotEmpty()) {
                            rememberedCredentialsStore.save(trimmedId, s.password)
                        } else {
                            rememberedCredentialsStore.clear()
                        }
                    }
                    ownerRepository.acknowledgeInactivityNotice()
                    _loginState.update {
                        it.copy(
                            isLoading = false,
                            showInactivityBanner = false,
                            password = "",
                            navigateToAdminDashboard = res.data == UnifiedLoginOutcome.AdminDashboard,
                            navigateToProfileSetup = res.data == UnifiedLoginOutcome.OwnerDairySetup,
                            navigateToDashboard = res.data == UnifiedLoginOutcome.OwnerDashboard,
                            navigateToCustomerDashboard = res.data == UnifiedLoginOutcome.CustomerDashboard
                        )
                    }
                }
                is DomainResult.Failure -> {
                    val errRes = when (res.error) {
                        AuthError.ACCOUNT_LOCKED -> R.string.p15_err_account_locked_15m
                        AuthError.RATE_LIMITED -> R.string.err_rate_limited
                        AuthError.ACCOUNT_INACTIVE -> R.string.p11_err_account_inactive
                        AuthError.ACCOUNT_SUSPENDED -> R.string.p11_err_account_suspended
                        AuthError.CUSTOMER_LOGIN_DISABLED -> R.string.p12_err_customer_login_disabled
                        else -> R.string.unified_err_login_generic
                    }
                    _loginState.update {
                        it.copy(
                            isLoading = false,
                            formError = errRes
                        )
                    }
                }
            }
        }
    }

    fun consumeLoginNavigation() {
        _loginState.update {
            it.copy(
                navigateToAdminDashboard = false,
                navigateToDashboard = false,
                navigateToProfileSetup = false,
                navigateToCustomerDashboard = false
            )
        }
    }

    // --- Forgot Password (OTP Primary + Recovery Key Fallback) ---
    fun toggleRecoveryMode(useRecoveryKey: Boolean) {
        _forgotState.update {
            it.copy(
                useRecoveryKeyMode = useRecoveryKey,
                mobileError = null,
                otpError = null,
                recoveryKeyError = null,
                newPasswordError = null,
                confirmPasswordError = null,
                formError = null
            )
        }
    }

    fun onForgotMobileChange(v: String) {
        val digits = v.filter { it.isDigit() }.take(10)
        _forgotState.update { it.copy(mobileNumber = digits, mobileError = null, formError = null) }
    }

    fun onForgotOtpChange(v: String) {
        val digits = v.filter { it.isDigit() }.take(6)
        _forgotState.update { it.copy(otpCode = digits, otpError = null, formError = null) }
    }

    fun onForgotRecoveryKeyChange(v: String) = _forgotState.update {
        it.copy(recoveryKey = v.uppercase(), recoveryKeyError = null, formError = null)
    }

    fun onForgotNewPasswordChange(v: String) = _forgotState.update {
        it.copy(newPassword = v, newPasswordError = null, formError = null)
    }

    fun onForgotConfirmPasswordChange(v: String) = _forgotState.update {
        it.copy(confirmNewPassword = v, confirmPasswordError = null, formError = null)
    }

    fun toggleForgotPasswordVisibility() = _forgotState.update {
        it.copy(passwordVisible = !it.passwordVisible)
    }

    fun requestOtp() {
        val s = _forgotState.value
        if (s.isLoading) return
        if (!ValidationUseCases.validateMobileNumber(s.mobileNumber)) {
            _forgotState.update { it.copy(mobileError = R.string.err_mobile_invalid) }
            return
        }

        viewModelScope.launch {
            _forgotState.update { it.copy(isLoading = true, mobileError = null, otpError = null, formError = null) }
            when (val res = ownerRepository.requestPasswordResetOtp(s.mobileNumber)) {
                is DomainResult.Success -> {
                    val dispatch = res.data
                    _forgotState.update {
                        it.copy(
                            isLoading = false,
                            otpStep = OtpRecoveryStep.VERIFY_OTP,
                            otpCode = "",
                            maskedMobile = dispatch.maskedMobile,
                            remainingAttempts = dispatch.remainingAttempts,
                            expiresAtMillis = dispatch.expiresAtMillis,
                            localChannelOtpCode = dispatch.localChannelOtpCode
                        )
                    }
                }
                is DomainResult.Failure -> {
                    val errRes = when (res.error) {
                        AuthError.OTP_RESEND_LIMIT_EXCEEDED -> R.string.p12_err_otp_resend_limit
                        else -> R.string.p15_err_otp_request_generic
                    }
                    _forgotState.update {
                        it.copy(isLoading = false, formError = errRes)
                    }
                }
            }
        }
    }

    fun verifyOtp() {
        val s = _forgotState.value
        if (s.isLoading) return
        if (!ValidationUseCases.validateOtpCode(s.otpCode)) {
            _forgotState.update { it.copy(otpError = R.string.p11_otp_err_invalid) }
            return
        }

        viewModelScope.launch {
            _forgotState.update { it.copy(isLoading = true, otpError = null, formError = null) }
            when (val res = ownerRepository.verifyPasswordResetOtp(s.mobileNumber, s.otpCode)) {
                is DomainResult.Success -> {
                    _forgotState.update {
                        it.copy(
                            isLoading = false,
                            otpStep = OtpRecoveryStep.SET_NEW_PASSWORD
                        )
                    }
                }
                is DomainResult.Failure -> {
                    when (res.error) {
                        AuthError.OTP_EXPIRED -> _forgotState.update {
                            it.copy(isLoading = false, otpError = R.string.p11_otp_err_expired)
                        }
                        AuthError.OTP_RETRY_LIMIT_EXCEEDED -> _forgotState.update {
                            it.copy(isLoading = false, remainingAttempts = 0, otpError = R.string.p11_otp_err_retry_exceeded)
                        }
                        AuthError.OTP_INVALID -> _forgotState.update {
                            it.copy(
                                isLoading = false,
                                remainingAttempts = (it.remainingAttempts - 1).coerceAtLeast(0),
                                otpError = R.string.p11_otp_err_invalid
                            )
                        }
                        else -> _forgotState.update {
                            it.copy(isLoading = false, formError = R.string.err_generic_db)
                        }
                    }
                }
            }
        }
    }

    fun submitOtpNewPassword() {
        val s = _forgotState.value
        if (s.isLoading) return

        val passErr = if (ValidationUseCases.validatePasswordStrength(s.newPassword)) null else R.string.err_password_weak
        val confirmErr = if (s.newPassword == s.confirmNewPassword && s.confirmNewPassword.isNotEmpty()) null else R.string.err_password_mismatch

        if (passErr != null || confirmErr != null) {
            _forgotState.update { it.copy(newPasswordError = passErr, confirmPasswordError = confirmErr) }
            return
        }

        viewModelScope.launch {
            _forgotState.update { it.copy(isLoading = true, formError = null) }
            when (val res = ownerRepository.completeOtpPasswordReset(s.mobileNumber, s.otpCode, s.newPassword)) {
                is DomainResult.Success -> {
                    _forgotState.update {
                        it.copy(
                            isLoading = false,
                            otpCode = "",
                            newPassword = "",
                            confirmNewPassword = "",
                            localChannelOtpCode = null,
                            otpResetCompleted = true
                        )
                    }
                }
                is DomainResult.Failure -> {
                    val err = when (res.error) {
                        AuthError.OTP_EXPIRED -> R.string.p11_otp_err_expired
                        AuthError.OTP_NOT_VERIFIED -> R.string.p11_otp_err_not_verified
                        AuthError.OTP_INVALID -> R.string.p11_otp_err_invalid
                        AuthError.OWNER_NOT_FOUND,
                        AuthError.ACCOUNT_INACTIVE,
                        AuthError.ACCOUNT_SUSPENDED -> R.string.p15_err_login_generic
                        else -> R.string.err_generic_db
                    }
                    _forgotState.update { it.copy(isLoading = false, formError = err) }
                }
            }
        }
    }

    fun dismissOtpSuccessDialog() {
        _forgotState.update {
            it.copy(
                otpResetCompleted = false,
                otpStep = OtpRecoveryStep.ENTER_MOBILE
            )
        }
    }

    // Legacy / Fallback 16-character Recovery Key mode
    fun submitPasswordReset() {
        val s = _forgotState.value
        val mobileErr = if (ValidationUseCases.validateMobileNumber(s.mobileNumber)) null else R.string.err_mobile_invalid
        val keyErr = if (s.recoveryKey.replace("-", "").replace(" ", "").length == 16) null else R.string.err_recovery_verification_failed
        val passErr = if (ValidationUseCases.validatePasswordStrength(s.newPassword)) null else R.string.err_password_weak
        val confirmErr = if (s.newPassword == s.confirmNewPassword && s.confirmNewPassword.isNotEmpty()) null else R.string.err_password_mismatch

        if (mobileErr != null || keyErr != null || passErr != null || confirmErr != null) {
            _forgotState.update {
                it.copy(
                    mobileError = mobileErr,
                    recoveryKeyError = keyErr,
                    newPasswordError = passErr,
                    confirmPasswordError = confirmErr
                )
            }
            return
        }

        viewModelScope.launch {
            _forgotState.update { it.copy(isLoading = true, formError = null) }
            when (val res = ownerRepository.resetPasswordWithRecoveryKey(
                mobileNumber = s.mobileNumber,
                recoveryKey = s.recoveryKey,
                newPassword = s.newPassword
            )) {
                is DomainResult.Success -> {
                    _forgotState.update {
                        it.copy(
                            isLoading = false,
                            newPassword = "",
                            confirmNewPassword = "",
                            recoveryKey = "",
                            rotatedRecoveryKey = res.data
                        )
                    }
                }
                is DomainResult.Failure -> {
                    when (res.error) {
                        AuthError.OWNER_NOT_FOUND,
                        AuthError.RECOVERY_FAILED,
                        AuthError.ACCOUNT_INACTIVE,
                        AuthError.ACCOUNT_SUSPENDED -> {
                            _forgotState.update {
                                it.copy(
                                    isLoading = false,
                                    recoveryKeyError = R.string.err_recovery_verification_failed
                                )
                            }
                        }
                        else -> {
                            _forgotState.update {
                                it.copy(
                                    isLoading = false,
                                    formError = R.string.err_generic_db
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    fun dismissRotatedRecoveryDialog() {
        _forgotState.update { it.copy(rotatedRecoveryKey = null) }
    }

    class Factory(
        private val ownerRepository: OwnerRepository,
        private val dairyProfileRepository: DairyProfileRepository,
        private val rememberedCredentialsStore: RememberedCredentialsStore? = null
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return AuthViewModel(
                ownerRepository = ownerRepository,
                dairyProfileRepository = dairyProfileRepository,
                rememberedCredentialsStore = rememberedCredentialsStore
            ) as T
        }
    }
}

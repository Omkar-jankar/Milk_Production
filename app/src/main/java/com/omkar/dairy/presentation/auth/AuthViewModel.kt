package com.omkar.dairy.presentation.auth

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.R
import com.omkar.dairy.domain.model.AuthError
import com.omkar.dairy.domain.model.DomainResult
import com.omkar.dairy.domain.repository.DairyProfileRepository
import com.omkar.dairy.domain.repository.OwnerRepository
import com.omkar.dairy.domain.usecase.ValidationUseCases
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class RegistrationUiState(
    val ownerName: String = "",
    val mobileNumber: String = "",
    val email: String = "",
    val password: String = "",
    val confirmPassword: String = "",
    val passwordVisible: Boolean = false,
    val confirmPasswordVisible: Boolean = false,
    @StringRes val ownerNameError: Int? = null,
    @StringRes val mobileError: Int? = null,
    @StringRes val emailError: Int? = null,
    @StringRes val passwordError: Int? = null,
    @StringRes val confirmPasswordError: Int? = null,
    @StringRes val formError: Int? = null,
    val isLoading: Boolean = false,
    val issuedRecoveryKey: String? = null
)

data class LoginUiState(
    val mobileNumber: String = "",
    val password: String = "",
    val passwordVisible: Boolean = false,
    @StringRes val mobileError: Int? = null,
    @StringRes val passwordError: Int? = null,
    @StringRes val formError: Int? = null,
    val isLoading: Boolean = false,
    val showInactivityBanner: Boolean = false,
    val navigateToDashboard: Boolean = false,
    val navigateToProfileSetup: Boolean = false
)

data class ForgotPasswordUiState(
    val mobileNumber: String = "",
    val recoveryKey: String = "",
    val newPassword: String = "",
    val confirmNewPassword: String = "",
    val passwordVisible: Boolean = false,
    @StringRes val mobileError: Int? = null,
    @StringRes val recoveryKeyError: Int? = null,
    @StringRes val newPasswordError: Int? = null,
    @StringRes val confirmPasswordError: Int? = null,
    @StringRes val formError: Int? = null,
    val isLoading: Boolean = false,
    val rotatedRecoveryKey: String? = null
)

class AuthViewModel(
    private val ownerRepository: OwnerRepository,
    private val dairyProfileRepository: DairyProfileRepository
) : ViewModel() {

    private val _regState = MutableStateFlow(RegistrationUiState())
    val regState: StateFlow<RegistrationUiState> = _regState.asStateFlow()

    private val _loginState = MutableStateFlow(LoginUiState())
    val loginState: StateFlow<LoginUiState> = _loginState.asStateFlow()

    private val _forgotState = MutableStateFlow(ForgotPasswordUiState())
    val forgotState: StateFlow<ForgotPasswordUiState> = _forgotState.asStateFlow()

    fun setInactivityLockBanner(locked: Boolean) {
        _loginState.update { it.copy(showInactivityBanner = locked) }
    }

    // --- Registration Handlers ---
    fun onRegNameChange(v: String) = _regState.update { it.copy(ownerName = v, ownerNameError = null, formError = null) }
    fun onRegMobileChange(v: String) {
        val digits = v.filter { it.isDigit() }.take(10)
        _regState.update { it.copy(mobileNumber = digits, mobileError = null, formError = null) }
    }
    fun onRegEmailChange(v: String) = _regState.update { it.copy(email = v, emailError = null, formError = null) }
    fun onRegPasswordChange(v: String) = _regState.update { it.copy(password = v, passwordError = null, formError = null) }
    fun onRegConfirmPasswordChange(v: String) = _regState.update { it.copy(confirmPassword = v, confirmPasswordError = null, formError = null) }
    fun toggleRegPasswordVisibility() = _regState.update { it.copy(passwordVisible = !it.passwordVisible) }
    fun toggleRegConfirmPasswordVisibility() = _regState.update { it.copy(confirmPasswordVisible = !it.confirmPasswordVisible) }

    fun submitRegistration() {
        val s = _regState.value
        val nameErr = if (ValidationUseCases.validateOwnerName(s.ownerName)) null else R.string.err_owner_name_required
        val mobileErr = if (ValidationUseCases.validateMobileNumber(s.mobileNumber)) null else R.string.err_mobile_invalid
        val emailErr = if (ValidationUseCases.validateOptionalEmail(s.email)) null else R.string.err_email_invalid
        val passErr = if (ValidationUseCases.validatePasswordStrength(s.password)) null else R.string.err_password_weak
        val confirmErr = if (s.password == s.confirmPassword && s.confirmPassword.isNotEmpty()) null else R.string.err_password_mismatch

        if (nameErr != null || mobileErr != null || emailErr != null || passErr != null || confirmErr != null) {
            _regState.update {
                it.copy(
                    ownerNameError = nameErr,
                    mobileError = mobileErr,
                    emailError = emailErr,
                    passwordError = passErr,
                    confirmPasswordError = confirmErr
                )
            }
            return
        }

        viewModelScope.launch {
            _regState.update { it.copy(isLoading = true, formError = null) }
            when (val res = ownerRepository.registerSingleOwner(
                ownerName = s.ownerName,
                mobileNumber = s.mobileNumber,
                email = s.email,
                password = s.password
            )) {
                is DomainResult.Success -> {
                    _regState.update {
                        it.copy(
                            isLoading = false,
                            issuedRecoveryKey = res.data.oneTimeRecoveryKey
                        )
                    }
                }
                is DomainResult.Failure -> {
                    val errRes = when (res.error) {
                        AuthError.DUPLICATE_OWNER -> R.string.err_duplicate_owner
                        else -> R.string.err_generic_db
                    }
                    _regState.update { it.copy(isLoading = false, formError = errRes) }
                }
            }
        }
    }

    fun dismissRecoveryDialog() {
        _regState.update { it.copy(issuedRecoveryKey = null) }
    }

    // --- Login Handlers ---
    fun onLoginMobileChange(v: String) {
        val digits = v.filter { it.isDigit() }.take(10)
        _loginState.update { it.copy(mobileNumber = digits, mobileError = null, formError = null) }
    }

    fun onLoginPasswordChange(v: String) = _loginState.update {
        it.copy(password = v, passwordError = null, formError = null)
    }

    fun toggleLoginPasswordVisibility() = _loginState.update {
        it.copy(passwordVisible = !it.passwordVisible)
    }

    fun submitLogin() {
        val s = _loginState.value
        if (s.isLoading) return
        val mobileErr = if (ValidationUseCases.validateMobileNumber(s.mobileNumber)) null else R.string.err_mobile_invalid
        val passErr = if (s.password.isNotEmpty()) null else R.string.err_invalid_credentials

        if (mobileErr != null || passErr != null) {
            _loginState.update { it.copy(mobileError = mobileErr, passwordError = passErr) }
            return
        }

        viewModelScope.launch {
            _loginState.update { it.copy(isLoading = true, formError = null) }
            when (ownerRepository.login(s.mobileNumber, s.password)) {
                is DomainResult.Success -> {
                    ownerRepository.acknowledgeInactivityNotice()
                    val profile = dairyProfileRepository.getDairyProfile()
                    _loginState.update {
                        it.copy(
                            isLoading = false,
                            showInactivityBanner = false,
                            password = "",
                            navigateToProfileSetup = profile == null,
                            navigateToDashboard = profile != null
                        )
                    }
                }
                is DomainResult.Failure -> {
                    _loginState.update {
                        it.copy(
                            isLoading = false,
                            formError = R.string.err_invalid_credentials
                        )
                    }
                }
            }
        }
    }

    fun consumeLoginNavigation() {
        _loginState.update {
            it.copy(navigateToDashboard = false, navigateToProfileSetup = false)
        }
    }

    // --- Forgot Password Handlers ---
    fun onForgotMobileChange(v: String) {
        val digits = v.filter { it.isDigit() }.take(10)
        _forgotState.update { it.copy(mobileNumber = digits, mobileError = null, formError = null) }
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
                        AuthError.OWNER_NOT_FOUND -> {
                            _forgotState.update {
                                it.copy(
                                    isLoading = false,
                                    mobileError = R.string.err_mobile_not_registered
                                )
                            }
                        }
                        AuthError.RECOVERY_FAILED -> {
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
        private val dairyProfileRepository: DairyProfileRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return AuthViewModel(ownerRepository, dairyProfileRepository) as T
        }
    }
}

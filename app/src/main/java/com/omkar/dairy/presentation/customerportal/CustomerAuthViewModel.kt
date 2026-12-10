package com.omkar.dairy.presentation.customerportal

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.R
import com.omkar.dairy.domain.model.AuthError
import com.omkar.dairy.domain.model.DomainResult
import com.omkar.dairy.domain.repository.CustomerAuthRepository
import com.omkar.dairy.domain.repository.OwnerRepository
import com.omkar.dairy.domain.usecase.ValidationUseCases
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class CustomerOtpStep {
    ENTER_MOBILE,
    VERIFY_OTP,
    SET_NEW_PASSWORD
}

data class CustomerLoginUiState(
    val mobileNumber: String = "",
    val password: String = "",
    val passwordVisible: Boolean = false,
    @StringRes val mobileError: Int? = null,
    @StringRes val passwordError: Int? = null,
    @StringRes val formError: Int? = null,
    val isLoading: Boolean = false,
    val showInactivityBanner: Boolean = false,
    val navigateToDashboard: Boolean = false
)

data class CustomerForgotPasswordUiState(
    val otpStep: CustomerOtpStep = CustomerOtpStep.ENTER_MOBILE,
    val mobileNumber: String = "",
    val maskedMobile: String = "",
    val otpCode: String = "",
    val newPassword: String = "",
    val confirmNewPassword: String = "",
    val passwordVisible: Boolean = false,
    val remainingAttempts: Int = 5,
    val localChannelOtpCode: String? = null,
    @StringRes val mobileError: Int? = null,
    @StringRes val otpError: Int? = null,
    @StringRes val newPasswordError: Int? = null,
    @StringRes val confirmPasswordError: Int? = null,
    @StringRes val formError: Int? = null,
    val isLoading: Boolean = false,
    val otpResetCompleted: Boolean = false
)

class CustomerAuthViewModel(
    private val customerAuthRepository: CustomerAuthRepository,
    private val ownerRepository: OwnerRepository
) : ViewModel() {

    private val _loginState = MutableStateFlow(CustomerLoginUiState())
    val loginState: StateFlow<CustomerLoginUiState> = _loginState.asStateFlow()

    private val _forgotState = MutableStateFlow(CustomerForgotPasswordUiState())
    val forgotState: StateFlow<CustomerForgotPasswordUiState> = _forgotState.asStateFlow()

    fun setInactivityLockBanner(locked: Boolean) {
        _loginState.update { it.copy(showInactivityBanner = locked) }
    }

    fun onLoginMobileChange(value: String) {
        val digits = value.filter { it.isDigit() }.take(10)
        _loginState.update { it.copy(mobileNumber = digits, mobileError = null, formError = null) }
    }

    fun onLoginPasswordChange(value: String) {
        _loginState.update { it.copy(password = value, passwordError = null, formError = null) }
    }

    fun toggleLoginPasswordVisibility() {
        _loginState.update { it.copy(passwordVisible = !it.passwordVisible) }
    }

    fun submitCustomerLogin() {
        val current = _loginState.value
        val normalized = ValidationUseCases.normalizeMobileNumber(current.mobileNumber)
        val mobileErr = if (ValidationUseCases.validateMobileNumber(normalized)) null else R.string.err_mobile_invalid
        val passErr = if (current.password.isNotEmpty()) null else R.string.err_invalid_credentials

        if (mobileErr != null || passErr != null) {
            _loginState.update { it.copy(mobileError = mobileErr, passwordError = passErr) }
            return
        }

        viewModelScope.launch {
            _loginState.update { it.copy(isLoading = true, formError = null) }
            when (val res = customerAuthRepository.loginCustomer(normalized, current.password)) {
                is DomainResult.Success -> {
                    ownerRepository.acknowledgeInactivityNotice()
                    _loginState.update {
                        it.copy(
                            isLoading = false,
                            showInactivityBanner = false,
                            password = "",
                            navigateToDashboard = true
                        )
                    }
                }
                is DomainResult.Failure -> {
                    val errRes = when (res.error) {
                        AuthError.ACCOUNT_LOCKED -> R.string.p15_err_account_locked_15m
                        else -> R.string.p15_err_login_generic
                    }
                    _loginState.update { it.copy(isLoading = false, formError = errRes) }
                }
            }
        }
    }

    fun consumeLoginNavigation() {
        _loginState.update { it.copy(navigateToDashboard = false) }
    }

    // --- Customer 3-Step OTP Forgot Password ---

    fun resetForgotPasswordFlow() {
        _forgotState.value = CustomerForgotPasswordUiState()
    }

    fun onForgotMobileChange(value: String) {
        val digits = value.filter { it.isDigit() }.take(10)
        _forgotState.update { it.copy(mobileNumber = digits, mobileError = null, formError = null) }
    }

    fun onForgotOtpChange(value: String) {
        val digits = value.filter { it.isDigit() }.take(6)
        _forgotState.update { it.copy(otpCode = digits, otpError = null, formError = null) }
    }

    fun onForgotNewPasswordChange(value: String) {
        _forgotState.update { it.copy(newPassword = value, newPasswordError = null, formError = null) }
    }

    fun onForgotConfirmPasswordChange(value: String) {
        _forgotState.update { it.copy(confirmNewPassword = value, confirmPasswordError = null, formError = null) }
    }

    fun toggleForgotPasswordVisibility() {
        _forgotState.update { it.copy(passwordVisible = !it.passwordVisible) }
    }

    fun requestOtp() {
        val current = _forgotState.value
        val normalized = ValidationUseCases.normalizeMobileNumber(current.mobileNumber)
        if (!ValidationUseCases.validateMobileNumber(normalized)) {
            _forgotState.update { it.copy(mobileError = R.string.err_mobile_invalid) }
            return
        }
        viewModelScope.launch {
            _forgotState.update { it.copy(isLoading = true, formError = null, otpError = null) }
            when (val res = customerAuthRepository.requestCustomerOtp(normalized)) {
                is DomainResult.Success -> {
                    _forgotState.update {
                        it.copy(
                            isLoading = false,
                            otpStep = CustomerOtpStep.VERIFY_OTP,
                            maskedMobile = res.data.maskedMobile,
                            otpCode = "",
                            remainingAttempts = res.data.remainingAttempts,
                            localChannelOtpCode = res.data.localChannelOtpCode,
                            formError = null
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
        val current = _forgotState.value
        val cleanOtp = current.otpCode.trim()
        if (!ValidationUseCases.validateOtpCode(cleanOtp)) {
            _forgotState.update { it.copy(otpError = R.string.p11_otp_err_invalid) }
            return
        }
        viewModelScope.launch {
            _forgotState.update { it.copy(isLoading = true, otpError = null, formError = null) }
            when (val res = customerAuthRepository.verifyCustomerOtp(current.mobileNumber, cleanOtp)) {
                is DomainResult.Success -> {
                    _forgotState.update {
                        it.copy(
                            isLoading = false,
                            otpStep = CustomerOtpStep.SET_NEW_PASSWORD,
                            formError = null
                        )
                    }
                }
                is DomainResult.Failure -> {
                    val remaining = if (res.error == AuthError.OTP_INVALID) {
                        (current.remainingAttempts - 1).coerceAtLeast(0)
                    } else if (res.error == AuthError.OTP_RETRY_LIMIT_EXCEEDED) {
                        0
                    } else {
                        current.remainingAttempts
                    }
                    _forgotState.update {
                        it.copy(
                            isLoading = false,
                            remainingAttempts = remaining,
                            otpError = if (res.error == AuthError.OTP_INVALID ||
                                res.error == AuthError.OTP_EXPIRED ||
                                res.error == AuthError.OTP_RETRY_LIMIT_EXCEEDED
                            ) {
                                mapAuthErrorRes(res.error)
                            } else null,
                            formError = mapAuthErrorRes(res.error)
                        )
                    }
                }
            }
        }
    }

    fun submitOtpNewPassword() {
        val current = _forgotState.value
        val passErr = if (ValidationUseCases.validatePasswordStrength(current.newPassword)) null else R.string.err_password_weak
        val confirmErr = if (current.confirmNewPassword == current.newPassword) null else R.string.err_password_mismatch

        if (passErr != null || confirmErr != null) {
            _forgotState.update {
                it.copy(newPasswordError = passErr, confirmPasswordError = confirmErr)
            }
            return
        }

        viewModelScope.launch {
            _forgotState.update { it.copy(isLoading = true, formError = null) }
            when (
                val res = customerAuthRepository.completeCustomerOtpReset(
                    mobileNumber = current.mobileNumber,
                    otpCode = current.otpCode,
                    newPassword = current.newPassword
                )
            ) {
                is DomainResult.Success -> {
                    _forgotState.update {
                        it.copy(
                            isLoading = false,
                            otpResetCompleted = true,
                            localChannelOtpCode = null,
                            newPassword = "",
                            confirmNewPassword = ""
                        )
                    }
                }
                is DomainResult.Failure -> {
                    _forgotState.update {
                        it.copy(isLoading = false, formError = mapAuthErrorRes(res.error))
                    }
                }
            }
        }
    }

    fun dismissOtpSuccessDialog() {
        _forgotState.value = CustomerForgotPasswordUiState()
    }

    @StringRes
    private fun mapAuthErrorRes(error: AuthError): Int = when (error) {
        AuthError.CUSTOMER_NOT_FOUND,
        AuthError.CUSTOMER_LOGIN_DISABLED,
        AuthError.ACCOUNT_INACTIVE,
        AuthError.ACCOUNT_SUSPENDED,
        AuthError.INVALID_CREDENTIALS -> R.string.p15_err_login_generic
        AuthError.ACCOUNT_LOCKED -> R.string.p15_err_account_locked_15m
        AuthError.OTP_EXPIRED -> R.string.p11_otp_err_expired
        AuthError.OTP_INVALID -> R.string.p11_otp_err_invalid
        AuthError.OTP_RETRY_LIMIT_EXCEEDED -> R.string.p11_otp_err_retry_exceeded
        AuthError.OTP_RESEND_LIMIT_EXCEEDED -> R.string.p12_err_otp_resend_limit
        AuthError.OTP_NOT_VERIFIED -> R.string.p11_otp_err_not_verified
        AuthError.UNAUTHORIZED_ACCESS -> R.string.p12_err_unauthorized
        AuthError.INVALID_INPUT -> R.string.p11_err_invalid_input
        else -> R.string.err_generic_db
    }

    class Factory(
        private val customerAuthRepository: CustomerAuthRepository,
        private val ownerRepository: OwnerRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return CustomerAuthViewModel(customerAuthRepository, ownerRepository) as T
        }
    }
}

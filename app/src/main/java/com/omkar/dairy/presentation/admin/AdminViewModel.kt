package com.omkar.dairy.presentation.admin

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.R
import com.omkar.dairy.domain.model.AccountStatus
import com.omkar.dairy.domain.model.AdminAccount
import com.omkar.dairy.domain.model.AdminAuditLogItem
import com.omkar.dairy.domain.model.AdminOverviewStats
import com.omkar.dairy.domain.model.AuthError
import com.omkar.dairy.domain.model.CustomerWithAuthAccount
import com.omkar.dairy.domain.model.DomainResult
import com.omkar.dairy.domain.model.OwnerFullRecord
import com.omkar.dairy.domain.model.OwnerRegistrationRequest
import com.omkar.dairy.domain.model.OwnerUpdateRequest
import com.omkar.dairy.domain.model.SubscriptionPaymentStatus
import com.omkar.dairy.domain.model.SubscriptionPlanType
import com.omkar.dairy.domain.repository.AdminRepository
import com.omkar.dairy.domain.repository.HelplineConfig
import com.omkar.dairy.domain.repository.HelplineConfigRepository
import com.omkar.dairy.domain.usecase.ValidationUseCases
import com.omkar.dairy.utils.DateTimeFormatterUtil
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class AdminSetupUiState(
    val adminName: String = "",
    val mobileNumber: String = "",
    val email: String = "",
    val userId: String = "",
    val setupCode: String = "",
    val password: String = "",
    val confirmPassword: String = "",
    val setupCodeVisible: Boolean = false,
    val passwordVisible: Boolean = false,
    val confirmPasswordVisible: Boolean = false,
    @StringRes val nameError: Int? = null,
    @StringRes val mobileError: Int? = null,
    @StringRes val emailError: Int? = null,
    @StringRes val userIdError: Int? = null,
    @StringRes val setupCodeError: Int? = null,
    @StringRes val passwordError: Int? = null,
    @StringRes val confirmPasswordError: Int? = null,
    @StringRes val formError: Int? = null,
    val isLoading: Boolean = false,
    val setupSuccess: Boolean = false
)

data class AdminLoginUiState(
    val identifier: String = "",
    val password: String = "",
    val passwordVisible: Boolean = false,
    @StringRes val identifierError: Int? = null,
    @StringRes val passwordError: Int? = null,
    @StringRes val formError: Int? = null,
    val isLoading: Boolean = false,
    val loginSuccess: Boolean = false
)

data class OwnerFormUiState(
    val editingOwnerId: Long? = null,
    val previewOwnerCode: String = "OWN-00001",
    val previewDairyCode: String = "DRY-00001",
    val registrationDate: String = DateTimeFormatterUtil.todayIsoDate(),
    // 1. Personal Info
    val ownerName: String = "",
    val mobileNumber: String = "",
    val alternateMobile: String = "",
    val email: String = "",
    val fullAddress: String = "",
    val village: String = "",
    val taluka: String = "",
    val district: String = "",
    val state: String = "Maharashtra",
    // 2. Dairy Info
    val dairyName: String = "",
    val dairyCode: String = "",
    val dairyContactNumber: String = "",
    // 3. Account Info
    val accountStatus: AccountStatus = AccountStatus.ACTIVE,
    val password: String = "",
    val confirmPassword: String = "",
    val passwordVisible: Boolean = false,
    // 4. Subscription Info
    val planType: SubscriptionPlanType = SubscriptionPlanType.MONTHLY,
    val validFrom: String = DateTimeFormatterUtil.todayIsoDate(),
    val validTill: String = DateTimeFormatterUtil.shiftIsoDate(DateTimeFormatterUtil.todayIsoDate(), 30),
    val paymentStatus: SubscriptionPaymentStatus = SubscriptionPaymentStatus.PAID,
    // Validation & submission
    @StringRes val ownerNameError: Int? = null,
    @StringRes val mobileError: Int? = null,
    @StringRes val alternateMobileError: Int? = null,
    @StringRes val emailError: Int? = null,
    @StringRes val addressError: Int? = null,
    @StringRes val villageError: Int? = null,
    @StringRes val talukaError: Int? = null,
    @StringRes val districtError: Int? = null,
    @StringRes val stateError: Int? = null,
    @StringRes val dairyNameError: Int? = null,
    @StringRes val dairyContactError: Int? = null,
    @StringRes val passwordError: Int? = null,
    @StringRes val confirmPasswordError: Int? = null,
    @StringRes val validFromError: Int? = null,
    @StringRes val validTillError: Int? = null,
    @StringRes val formError: Int? = null,
    val isLoading: Boolean = false,
    val savedOwnerId: Long? = null
)

data class AdminHelplineDialogState(
    val showInputDialog: Boolean = false,
    val isEditing: Boolean = false,
    val inputValue: String = "",
    @StringRes val inputErrorRes: Int? = null,
    val pendingReplaceNumber: String? = null,
    val showDeleteConfirmDialog: Boolean = false,
    val isSaving: Boolean = false
)

@OptIn(ExperimentalCoroutinesApi::class)
class AdminViewModel(
    private val adminRepository: AdminRepository,
    private val helplineConfigRepository: HelplineConfigRepository? = null
) : ViewModel() {

    val isAdminInitialized: StateFlow<Boolean> = adminRepository.observeIsAdminInitialized()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    val isAdminSetupCompleted: StateFlow<Boolean> = MutableStateFlow(true).asStateFlow()

    val adminAccount: StateFlow<AdminAccount?> = adminRepository.observeAdminAccount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val overviewStats: StateFlow<AdminOverviewStats> = adminRepository.observeAdminOverviewStats()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AdminOverviewStats())

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _statusFilter = MutableStateFlow<AccountStatus?>(null)
    val statusFilter: StateFlow<AccountStatus?> = _statusFilter.asStateFlow()

    val owners: StateFlow<List<OwnerFullRecord>> = combine(_searchQuery, _statusFilter) { query, filter ->
        query to filter
    }.flatMapLatest { (query, filter) ->
        adminRepository.observeAllOwners(query, filter)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val auditLogs: StateFlow<List<AdminAuditLogItem>> = adminRepository.observeAdminAuditLogs(60)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _setupState = MutableStateFlow(AdminSetupUiState())
    val setupState: StateFlow<AdminSetupUiState> = _setupState.asStateFlow()

    private val _loginState = MutableStateFlow(AdminLoginUiState())
    val loginState: StateFlow<AdminLoginUiState> = _loginState.asStateFlow()

    private val _ownerFormState = MutableStateFlow(OwnerFormUiState())
    val ownerFormState: StateFlow<OwnerFormUiState> = _ownerFormState.asStateFlow()

    private val _selectedOwnerDetail = MutableStateFlow<OwnerFullRecord?>(null)
    val selectedOwnerDetail: StateFlow<OwnerFullRecord?> = _selectedOwnerDetail.asStateFlow()

    private val _detailActionError = MutableStateFlow<Int?>(null)
    val detailActionError: StateFlow<Int?> = _detailActionError.asStateFlow()

    private val _ownerDeletedSuccess = MutableStateFlow(false)
    val ownerDeletedSuccess: StateFlow<Boolean> = _ownerDeletedSuccess.asStateFlow()

    private val _snackbarMessageRes = MutableStateFlow<Int?>(null)
    val snackbarMessageRes: StateFlow<Int?> = _snackbarMessageRes.asStateFlow()

    val helplineConfig: StateFlow<HelplineConfig?> =
        (helplineConfigRepository?.observeHelpline() ?: flowOf(null))
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _helplineDialogState = MutableStateFlow(AdminHelplineDialogState())
    val helplineDialogState: StateFlow<AdminHelplineDialogState> = _helplineDialogState.asStateFlow()

    // --- Dashboard filters ---
    fun onSearchQueryChange(query: String) {
        _searchQuery.value = query
    }

    fun onStatusFilterChange(status: AccountStatus?) {
        _statusFilter.value = status
    }

    fun consumeSnackbar() {
        _snackbarMessageRes.value = null
    }

    fun consumeDetailActionError() {
        _detailActionError.value = null
    }

    fun consumeOwnerDeleted() {
        _ownerDeletedSuccess.value = false
    }

    // --- Protected One-Time Admin Setup ---
    fun onSetupNameChange(v: String) = _setupState.update { it.copy(adminName = v, nameError = null, formError = null) }
    fun onSetupMobileChange(v: String) {
        val digits = v.filter { it.isDigit() }.take(10)
        _setupState.update { it.copy(mobileNumber = digits, mobileError = null, formError = null) }
    }
    fun onSetupEmailChange(v: String) = _setupState.update { it.copy(email = v, emailError = null, formError = null) }
    fun onSetupUserIdChange(v: String) = _setupState.update {
        it.copy(userId = v.trim().take(32), userIdError = null, formError = null)
    }
    fun onSetupCodeChange(v: String) = _setupState.update {
        it.copy(setupCode = v.take(128), setupCodeError = null, formError = null)
    }
    fun onSetupPasswordChange(v: String) = _setupState.update { it.copy(password = v, passwordError = null, formError = null) }
    fun onSetupConfirmPasswordChange(v: String) = _setupState.update { it.copy(confirmPassword = v, confirmPasswordError = null, formError = null) }
    fun toggleSetupCodeVisibility() = _setupState.update { it.copy(setupCodeVisible = !it.setupCodeVisible) }
    fun toggleSetupPasswordVisibility() = _setupState.update { it.copy(passwordVisible = !it.passwordVisible) }
    fun toggleSetupConfirmPasswordVisibility() = _setupState.update { it.copy(confirmPasswordVisible = !it.confirmPasswordVisible) }

    fun submitAdminSetup() {
        _setupState.update {
            it.copy(
                isLoading = false,
                setupCode = "",
                password = "",
                confirmPassword = "",
                setupSuccess = false,
                formError = R.string.err_admin_setup_already_locked
            )
        }
    }

    fun consumeSetupSuccess() {
        _setupState.update { it.copy(setupSuccess = false) }
    }

    // --- Admin Login ---
    fun onLoginIdentifierChange(v: String) = _loginState.update {
        it.copy(identifier = v, identifierError = null, formError = null)
    }

    fun onLoginPasswordChange(v: String) = _loginState.update {
        it.copy(password = v, passwordError = null, formError = null)
    }

    fun toggleLoginPasswordVisibility() = _loginState.update {
        it.copy(passwordVisible = !it.passwordVisible)
    }

    fun submitAdminLogin() {
        val s = _loginState.value
        if (s.isLoading) return

        val idErr = if (s.identifier.trim().isNotEmpty()) null else R.string.p11_err_invalid_input
        val passErr = if (s.password.isNotEmpty()) null else R.string.err_invalid_credentials
        if (idErr != null || passErr != null) {
            if (com.example.BuildConfig.DEBUG) {
                com.omkar.dairy.debug.DebugAuthDiagnostics.recordStage(
                    stage = "INPUT_VALIDATION",
                    errorCode = if (idErr != null) "USER_ID_EMPTY" else "PASSWORD_EMPTY",
                    status = "UI_VALIDATION_FAILED"
                )
            }
            _loginState.update { it.copy(identifierError = idErr, passwordError = passErr) }
            return
        }

        viewModelScope.launch {
            _loginState.update { it.copy(isLoading = true, formError = null) }
            when (val res = adminRepository.loginAdminWithCredentials(s.identifier, s.password)) {
                is DomainResult.Success -> {
                    _loginState.update {
                        it.copy(
                            isLoading = false,
                            password = "",
                            loginSuccess = true
                        )
                    }
                }
                is DomainResult.Failure -> {
                    val err = when (res.error) {
                        AuthError.ADMIN_NOT_INITIALIZED -> R.string.p11_admin_not_initialized_banner
                        AuthError.ACCOUNT_LOCKED -> R.string.p15_err_account_locked_15m
                        AuthError.RATE_LIMITED -> R.string.err_rate_limited
                        AuthError.UNAUTHORIZED_ADMIN_ACCESS -> R.string.p11_admin_cloud_claim_required_err
                        else -> R.string.p15_err_login_generic
                    }
                    _loginState.update { it.copy(isLoading = false, formError = err) }
                }
            }
        }
    }

    fun signInAdminWithGoogle(
        activity: android.app.Activity,
        verifier: com.omkar.dairy.data.admin.AdminCloudAuthVerifier
    ) {
        if (_loginState.value.isLoading) return
        viewModelScope.launch {
            _loginState.update { it.copy(isLoading = true, formError = null) }
            val googleResult = verifier.signInWithGoogle(activity)
            if (googleResult.isFailure) {
                val err = googleResult.exceptionOrNull()
                val msgRes = if (err is androidx.credentials.exceptions.GetCredentialCancellationException) {
                    null
                } else {
                    R.string.p11_admin_cloud_claim_required_err
                }
                _loginState.update { it.copy(isLoading = false, formError = msgRes) }
                return@launch
            }
            when (val res = adminRepository.loginAdminWithVerifiedFirebase()) {
                is DomainResult.Success -> {
                    _loginState.update {
                        it.copy(
                            isLoading = false,
                            password = "",
                            loginSuccess = true
                        )
                    }
                }
                is DomainResult.Failure -> {
                    val errRes = when (res.error) {
                        AuthError.ADMIN_NOT_INITIALIZED -> R.string.p11_admin_not_initialized_banner
                        AuthError.UNAUTHORIZED_ADMIN_ACCESS -> R.string.p11_admin_cloud_claim_required_err
                        else -> R.string.p15_err_login_generic
                    }
                    _loginState.update { it.copy(isLoading = false, formError = errRes) }
                }
            }
        }
    }

    fun consumeLoginSuccess() {
        _loginState.update { it.copy(loginSuccess = false) }
    }

    fun logoutAdmin() {
        viewModelScope.launch {
            adminRepository.logoutAdmin(lockedByInactivity = false)
            _selectedOwnerDetail.value = null
            _searchQuery.value = ""
            _statusFilter.value = null
        }
    }

    // --- Owner Create / Edit Form ---
    fun loadForCreate() {
        val today = DateTimeFormatterUtil.todayIsoDate()
        viewModelScope.launch {
            val (nextOwnerCode, nextDairyCode) = adminRepository.previewNextOwnerAndDairyCodes()
            _ownerFormState.value = OwnerFormUiState(
                editingOwnerId = null,
                previewOwnerCode = nextOwnerCode,
                previewDairyCode = nextDairyCode,
                registrationDate = today,
                validFrom = today,
                validTill = DateTimeFormatterUtil.shiftIsoDate(today, 30)
            )
        }
    }

    fun loadForEdit(ownerId: Long) {
        viewModelScope.launch {
            _ownerFormState.update { it.copy(isLoading = true, formError = null, savedOwnerId = null) }
            when (val res = adminRepository.getOwnerFullRecord(ownerId)) {
                is DomainResult.Success -> {
                    val rec = res.data
                    val owner = rec.owner
                    val dairy = rec.dairyProfile
                    val sub = rec.subscription
                    val today = DateTimeFormatterUtil.todayIsoDate()
                    _ownerFormState.value = OwnerFormUiState(
                        editingOwnerId = owner.ownerId,
                        previewOwnerCode = owner.ownerCode,
                        previewDairyCode = owner.tenantDairyId,
                        registrationDate = owner.registrationDate.ifBlank { today },
                        ownerName = owner.ownerName,
                        mobileNumber = owner.mobileNumber,
                        alternateMobile = owner.alternateMobile.orEmpty(),
                        email = owner.email.orEmpty(),
                        fullAddress = owner.fullAddress ?: dairy?.address.orEmpty(),
                        village = owner.village.ifBlank { dairy?.village.orEmpty() },
                        taluka = owner.taluka.ifBlank { dairy?.taluka.orEmpty() },
                        district = owner.district.ifBlank { dairy?.district.orEmpty() },
                        state = owner.state.ifBlank { dairy?.state ?: "Maharashtra" },
                        dairyName = dairy?.dairyName.orEmpty(),
                        dairyCode = dairy?.dairyCode.orEmpty(),
                        dairyContactNumber = dairy?.contactNumber ?: owner.mobileNumber,
                        accountStatus = owner.accountStatus,
                        planType = sub?.planType ?: SubscriptionPlanType.MONTHLY,
                        validFrom = sub?.validFrom ?: today,
                        validTill = sub?.validTill.orEmpty(),
                        paymentStatus = sub?.paymentStatus ?: SubscriptionPaymentStatus.PAID,
                        isLoading = false
                    )
                }
                is DomainResult.Failure -> {
                    _ownerFormState.update {
                        it.copy(
                            isLoading = false,
                            formError = mapAuthErrorRes(res.error)
                        )
                    }
                }
            }
        }
    }

    fun onFormOwnerNameChange(v: String) = _ownerFormState.update { it.copy(ownerName = v, ownerNameError = null, formError = null) }
    fun onFormMobileChange(v: String) {
        val digits = v.filter { it.isDigit() }.take(10)
        _ownerFormState.update { current ->
            val syncContact = current.dairyContactNumber.isBlank() || current.dairyContactNumber == current.mobileNumber
            current.copy(
                mobileNumber = digits,
                dairyContactNumber = if (syncContact) digits else current.dairyContactNumber,
                mobileError = null,
                formError = null
            )
        }
    }
    fun onFormAltMobileChange(v: String) {
        val digits = v.filter { it.isDigit() }.take(10)
        _ownerFormState.update { it.copy(alternateMobile = digits, alternateMobileError = null, formError = null) }
    }
    fun onFormEmailChange(v: String) = _ownerFormState.update { it.copy(email = v, emailError = null, formError = null) }
    fun onFormAddressChange(v: String) = _ownerFormState.update { it.copy(fullAddress = v, addressError = null, formError = null) }
    fun onFormVillageChange(v: String) = _ownerFormState.update { it.copy(village = v, villageError = null, formError = null) }
    fun onFormTalukaChange(v: String) = _ownerFormState.update { it.copy(taluka = v, talukaError = null, formError = null) }
    fun onFormDistrictChange(v: String) = _ownerFormState.update { it.copy(district = v, districtError = null, formError = null) }
    fun onFormStateChange(v: String) = _ownerFormState.update { it.copy(state = v, stateError = null, formError = null) }
    fun onFormDairyNameChange(v: String) = _ownerFormState.update { it.copy(dairyName = v, dairyNameError = null, formError = null) }
    fun onFormDairyCodeChange(v: String) = _ownerFormState.update { it.copy(dairyCode = v, formError = null) }
    fun onFormDairyContactChange(v: String) {
        val digits = v.filter { it.isDigit() }.take(10)
        _ownerFormState.update { it.copy(dairyContactNumber = digits, dairyContactError = null, formError = null) }
    }
    fun onFormStatusChange(status: AccountStatus) = _ownerFormState.update { it.copy(accountStatus = status) }
    fun onFormPasswordChange(v: String) = _ownerFormState.update { it.copy(password = v, passwordError = null, formError = null) }
    fun onFormConfirmPasswordChange(v: String) = _ownerFormState.update { it.copy(confirmPassword = v, confirmPasswordError = null, formError = null) }
    fun toggleFormPasswordVisibility() = _ownerFormState.update { it.copy(passwordVisible = !it.passwordVisible) }

    fun onFormPlanTypeChange(plan: SubscriptionPlanType) {
        _ownerFormState.update { current ->
            val baseFrom = if (DateTimeFormatterUtil.isValidIsoDate(current.validFrom)) {
                current.validFrom
            } else {
                DateTimeFormatterUtil.todayIsoDate()
            }
            val nextTill = when (plan) {
                SubscriptionPlanType.MONTHLY -> DateTimeFormatterUtil.shiftIsoDate(baseFrom, 30)
                SubscriptionPlanType.YEARLY -> DateTimeFormatterUtil.shiftIsoDate(baseFrom, 365)
                SubscriptionPlanType.LIFETIME -> ""
            }
            current.copy(
                planType = plan,
                validFrom = baseFrom,
                validTill = nextTill,
                validTillError = null
            )
        }
    }

    fun onFormValidFromChange(v: String) = _ownerFormState.update { it.copy(validFrom = v, validFromError = null, formError = null) }
    fun onFormValidTillChange(v: String) = _ownerFormState.update { it.copy(validTill = v, validTillError = null, formError = null) }
    fun onFormPaymentStatusChange(status: SubscriptionPaymentStatus) = _ownerFormState.update { it.copy(paymentStatus = status) }

    fun submitOwnerForm() {
        val s = _ownerFormState.value
        if (s.isLoading) return

        val isEdit = s.editingOwnerId != null
        val nameErr = if (ValidationUseCases.validateOwnerName(s.ownerName)) null else R.string.err_owner_name_required
        val mobileErr = if (ValidationUseCases.validateMobileNumber(s.mobileNumber)) null else R.string.err_mobile_invalid
        val altMobErr = if (s.alternateMobile.isBlank() || ValidationUseCases.validateMobileNumber(s.alternateMobile)) null else R.string.err_mobile_invalid
        val emailErr = if (ValidationUseCases.validateOptionalEmail(s.email)) null else R.string.err_email_invalid
        val addrErr = if (ValidationUseCases.validateNonEmptyField(s.fullAddress)) null else R.string.err_address_required
        val villageErr = if (ValidationUseCases.validateNonEmptyField(s.village)) null else R.string.err_village_required
        val talukaErr = if (ValidationUseCases.validateNonEmptyField(s.taluka)) null else R.string.err_taluka_required
        val districtErr = if (ValidationUseCases.validateNonEmptyField(s.district)) null else R.string.err_district_required
        val stateErr = if (ValidationUseCases.validateNonEmptyField(s.state)) null else R.string.err_state_required
        val dairyNameErr = if (ValidationUseCases.validateNonEmptyField(s.dairyName)) null else R.string.err_dairy_name_required
        val resolvedContact = s.dairyContactNumber.ifBlank { s.mobileNumber }
        val contactErr = if (ValidationUseCases.validateMobileNumber(resolvedContact)) null else R.string.err_mobile_invalid

        val passErr = if (!isEdit && !ValidationUseCases.validatePasswordStrength(s.password)) {
            R.string.err_password_weak
        } else null
        val confirmErr = if (!isEdit && (s.password != s.confirmPassword || s.confirmPassword.isEmpty())) {
            R.string.err_password_mismatch
        } else null

        val fromErr = if (DateTimeFormatterUtil.isValidIsoDate(s.validFrom.trim())) null else R.string.p11_err_invalid_date
        val tillErr = if (s.planType != SubscriptionPlanType.LIFETIME) {
            val trimmedTill = s.validTill.trim()
            if (!DateTimeFormatterUtil.isValidIsoDate(trimmedTill) || trimmedTill < s.validFrom.trim()) {
                R.string.p11_err_invalid_date
            } else null
        } else null

        if (listOfNotNull(
                nameErr, mobileErr, altMobErr, emailErr, addrErr,
                villageErr, talukaErr, districtErr, stateErr,
                dairyNameErr, contactErr, passErr, confirmErr, fromErr, tillErr
            ).isNotEmpty()
        ) {
            _ownerFormState.update {
                it.copy(
                    ownerNameError = nameErr,
                    mobileError = mobileErr,
                    alternateMobileError = altMobErr,
                    emailError = emailErr,
                    addressError = addrErr,
                    villageError = villageErr,
                    talukaError = talukaErr,
                    districtError = districtErr,
                    stateError = stateErr,
                    dairyNameError = dairyNameErr,
                    dairyContactError = contactErr,
                    passwordError = passErr,
                    confirmPasswordError = confirmErr,
                    validFromError = fromErr,
                    validTillError = tillErr
                )
            }
            return
        }

        viewModelScope.launch {
            _ownerFormState.update { it.copy(isLoading = true, formError = null) }
            val result = if (!isEdit) {
                adminRepository.registerOwner(
                    OwnerRegistrationRequest(
                        ownerName = s.ownerName,
                        mobileNumber = s.mobileNumber,
                        alternateMobile = s.alternateMobile.takeIf { it.isNotBlank() },
                        email = s.email.takeIf { it.isNotBlank() },
                        fullAddress = s.fullAddress,
                        village = s.village,
                        taluka = s.taluka,
                        district = s.district,
                        state = s.state,
                        dairyName = s.dairyName,
                        dairyCode = s.dairyCode.takeIf { it.isNotBlank() },
                        dairyContactNumber = resolvedContact,
                        password = s.password,
                        initialStatus = s.accountStatus,
                        planType = s.planType,
                        validFrom = s.validFrom.trim(),
                        validTill = s.validTill.trim().takeIf { s.planType != SubscriptionPlanType.LIFETIME && it.isNotEmpty() },
                        paymentStatus = s.paymentStatus
                    )
                )
            } else {
                adminRepository.updateOwner(
                    OwnerUpdateRequest(
                        ownerId = s.editingOwnerId!!,
                        ownerName = s.ownerName,
                        mobileNumber = s.mobileNumber,
                        alternateMobile = s.alternateMobile.takeIf { it.isNotBlank() },
                        email = s.email.takeIf { it.isNotBlank() },
                        fullAddress = s.fullAddress,
                        village = s.village,
                        taluka = s.taluka,
                        district = s.district,
                        state = s.state,
                        dairyName = s.dairyName,
                        dairyCode = s.dairyCode.takeIf { it.isNotBlank() },
                        dairyContactNumber = resolvedContact,
                        accountStatus = s.accountStatus,
                        planType = s.planType,
                        validFrom = s.validFrom.trim(),
                        validTill = s.validTill.trim().takeIf { s.planType != SubscriptionPlanType.LIFETIME && it.isNotEmpty() },
                        paymentStatus = s.paymentStatus
                    )
                )
            }

            when (result) {
                is DomainResult.Success -> {
                    _snackbarMessageRes.value = if (isEdit) {
                        R.string.p11_msg_owner_updated
                    } else {
                        R.string.p11_msg_owner_registered
                    }
                    if (_selectedOwnerDetail.value?.owner?.ownerId == result.data.owner.ownerId) {
                        _selectedOwnerDetail.value = result.data
                    }
                    _ownerFormState.update {
                        it.copy(
                            isLoading = false,
                            password = "",
                            confirmPassword = "",
                            savedOwnerId = result.data.owner.ownerId
                        )
                    }
                }
                is DomainResult.Failure -> {
                    when (result.error) {
                        AuthError.DUPLICATE_GLOBAL_MOBILE -> {
                            _ownerFormState.update {
                                it.copy(
                                    isLoading = false,
                                    mobileError = R.string.p12_err_duplicate_global_mobile,
                                    formError = R.string.p12_err_duplicate_global_mobile
                                )
                            }
                        }
                        AuthError.DUPLICATE_MOBILE -> {
                            _ownerFormState.update {
                                it.copy(
                                    isLoading = false,
                                    mobileError = R.string.p11_err_duplicate_mobile,
                                    formError = R.string.p11_err_duplicate_mobile
                                )
                            }
                        }
                        else -> {
                            _ownerFormState.update {
                                it.copy(isLoading = false, formError = mapAuthErrorRes(result.error))
                            }
                        }
                    }
                }
            }
        }
    }

    fun consumeOwnerFormSaved() {
        _ownerFormState.update { it.copy(savedOwnerId = null) }
    }

    // --- Owner Detail & Lifecycle Actions ---
    fun loadOwnerDetail(ownerId: Long) {
        viewModelScope.launch {
            _detailActionError.value = null
            when (val res = adminRepository.getOwnerFullRecord(ownerId)) {
                is DomainResult.Success -> _selectedOwnerDetail.value = res.data
                is DomainResult.Failure -> {
                    _selectedOwnerDetail.value = null
                    _detailActionError.value = mapAuthErrorRes(res.error)
                }
            }
        }
    }

    fun changeOwnerStatus(ownerId: Long, newStatus: AccountStatus, reason: String) {
        viewModelScope.launch {
            _detailActionError.value = null
            when (val res = adminRepository.setOwnerAccountStatus(ownerId, newStatus, reason)) {
                is DomainResult.Success -> {
                    _snackbarMessageRes.value = R.string.p11_msg_status_updated
                    loadOwnerDetail(ownerId)
                }
                is DomainResult.Failure -> {
                    _detailActionError.value = mapAuthErrorRes(res.error)
                }
            }
        }
    }

    fun resetOwnerPassword(ownerId: Long, newPassword: String, onSuccess: () -> Unit) {
        viewModelScope.launch {
            _detailActionError.value = null
            when (val res = adminRepository.resetOwnerPasswordByAdmin(ownerId, newPassword)) {
                is DomainResult.Success -> {
                    _snackbarMessageRes.value = R.string.p11_msg_owner_pw_reset
                    loadOwnerDetail(ownerId)
                    onSuccess()
                }
                is DomainResult.Failure -> {
                    _detailActionError.value = mapAuthErrorRes(res.error)
                }
            }
        }
    }

    fun deleteOwnerSafely(ownerId: Long, reason: String) {
        viewModelScope.launch {
            _detailActionError.value = null
            when (val res = adminRepository.deleteOwnerIfNoDependencies(ownerId, reason)) {
                is DomainResult.Success -> {
                    _snackbarMessageRes.value = R.string.p11_msg_owner_deleted
                    _selectedOwnerDetail.value = null
                    _ownerDeletedSuccess.value = true
                }
                is DomainResult.Failure -> {
                    _detailActionError.value = mapAuthErrorRes(res.error)
                }
            }
        }
    }

    fun observeCustomersForOwner(ownerId: Long): Flow<List<CustomerWithAuthAccount>> {
        return adminRepository.observeCustomersForOwner(ownerId)
    }

    // --- Global Admin Helpline Management ---
    fun openAddHelplineDialog() {
        _helplineDialogState.value = AdminHelplineDialogState(
            showInputDialog = true,
            isEditing = false,
            inputValue = ""
        )
    }

    fun openEditHelplineDialog() {
        val current = helplineConfig.value?.number.orEmpty()
        _helplineDialogState.value = AdminHelplineDialogState(
            showInputDialog = true,
            isEditing = current.isNotBlank(),
            inputValue = current
        )
    }

    fun onHelplineInputChange(raw: String) {
        _helplineDialogState.update {
            it.copy(inputValue = raw, inputErrorRes = null)
        }
    }

    fun dismissHelplineInputDialog() {
        _helplineDialogState.update {
            it.copy(showInputDialog = false, inputErrorRes = null)
        }
    }

    fun submitHelplineInput() {
        val state = _helplineDialogState.value
        if (state.isSaving) return
        val normalized = ValidationUseCases.normalizeMobileNumber(state.inputValue)
        if (!ValidationUseCases.validateMobileNumber(normalized)) {
            _helplineDialogState.update {
                it.copy(inputErrorRes = R.string.admin_helpline_invalid_error)
            }
            return
        }
        val existing = helplineConfig.value?.number
        if (!existing.isNullOrBlank()) {
            if (existing == normalized) {
                _helplineDialogState.value = AdminHelplineDialogState()
                return
            }
            // Require explicit confirmation before replacing an existing helpline number
            _helplineDialogState.update {
                it.copy(
                    showInputDialog = false,
                    inputErrorRes = null,
                    pendingReplaceNumber = normalized
                )
            }
        } else {
            persistHelpline(normalized, isUpdate = false)
        }
    }

    fun dismissReplaceHelplineDialog() {
        _helplineDialogState.update { it.copy(pendingReplaceNumber = null) }
    }

    fun confirmReplaceHelpline() {
        val target = _helplineDialogState.value.pendingReplaceNumber ?: return
        if (_helplineDialogState.value.isSaving) return
        persistHelpline(target, isUpdate = true)
    }

    fun openDeleteHelplineDialog() {
        if (helplineConfig.value == null) return
        _helplineDialogState.update { it.copy(showDeleteConfirmDialog = true) }
    }

    fun dismissDeleteHelplineDialog() {
        _helplineDialogState.update { it.copy(showDeleteConfirmDialog = false) }
    }

    fun confirmDeleteHelpline() {
        val repo = helplineConfigRepository ?: run {
            _helplineDialogState.update { it.copy(showDeleteConfirmDialog = false) }
            _snackbarMessageRes.value = R.string.err_generic_db
            return
        }
        if (_helplineDialogState.value.isSaving) return
        viewModelScope.launch {
            _helplineDialogState.update { it.copy(isSaving = true) }
            when (val res = repo.deleteHelpline()) {
                is DomainResult.Success -> {
                    _helplineDialogState.value = AdminHelplineDialogState()
                    _snackbarMessageRes.value = R.string.admin_helpline_deleted_msg
                }
                is DomainResult.Failure -> {
                    _helplineDialogState.update { it.copy(isSaving = false, showDeleteConfirmDialog = false) }
                    _snackbarMessageRes.value = mapAuthErrorRes(res.error)
                }
            }
        }
    }

    private fun persistHelpline(normalizedNumber: String, isUpdate: Boolean) {
        val repo = helplineConfigRepository ?: run {
            _helplineDialogState.value = AdminHelplineDialogState()
            _snackbarMessageRes.value = R.string.err_generic_db
            return
        }
        viewModelScope.launch {
            _helplineDialogState.update { it.copy(isSaving = true) }
            when (val res = repo.saveHelpline(normalizedNumber)) {
                is DomainResult.Success -> {
                    _helplineDialogState.value = AdminHelplineDialogState()
                    _snackbarMessageRes.value = if (isUpdate) {
                        R.string.admin_helpline_updated_msg
                    } else {
                        R.string.admin_helpline_added_msg
                    }
                }
                is DomainResult.Failure -> {
                    _helplineDialogState.update {
                        it.copy(
                            isSaving = false,
                            pendingReplaceNumber = null,
                            showInputDialog = res.error == AuthError.INVALID_INPUT,
                            inputErrorRes = if (res.error == AuthError.INVALID_INPUT) {
                                R.string.admin_helpline_invalid_error
                            } else {
                                null
                            }
                        )
                    }
                    if (res.error != AuthError.INVALID_INPUT) {
                        _snackbarMessageRes.value = mapAuthErrorRes(res.error)
                    }
                }
            }
        }
    }

    private fun mapAuthErrorRes(error: AuthError): Int = when (error) {
        AuthError.DUPLICATE_MOBILE -> R.string.p11_err_duplicate_mobile
        AuthError.DUPLICATE_GLOBAL_MOBILE -> R.string.p12_err_duplicate_global_mobile
        AuthError.CANNOT_DELETE_HAS_DEPENDENCIES -> R.string.p11_err_cannot_delete_deps
        AuthError.UNAUTHORIZED_ADMIN_ACCESS -> R.string.p11_err_unauthorized_admin
        AuthError.OWNER_NOT_FOUND -> R.string.p11_err_owner_not_registered
        AuthError.INVALID_INPUT -> R.string.p11_err_invalid_input
        else -> R.string.err_generic_db
    }

    class Factory(
        private val adminRepository: AdminRepository,
        private val helplineConfigRepository: HelplineConfigRepository? = null
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return AdminViewModel(adminRepository, helplineConfigRepository) as T
        }
    }
}

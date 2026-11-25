package com.omkar.dairy.presentation.profile

import android.net.Uri
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.R
import com.omkar.dairy.domain.model.DomainResult
import com.omkar.dairy.domain.repository.DairyProfileRepository
import com.omkar.dairy.domain.repository.OwnerRepository
import com.omkar.dairy.domain.usecase.ValidationUseCases
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DairyProfileUiState(
    val dairyName: String = "",
    val dairyCode: String = "",
    val ownerName: String = "",
    val mobileNumber: String = "",
    val village: String = "",
    val taluka: String = "",
    val district: String = "",
    val state: String = "",
    val address: String = "",
    val logoPath: String? = null,
    @StringRes val dairyNameError: Int? = null,
    @StringRes val ownerNameError: Int? = null,
    @StringRes val mobileError: Int? = null,
    @StringRes val villageError: Int? = null,
    @StringRes val talukaError: Int? = null,
    @StringRes val districtError: Int? = null,
    @StringRes val stateError: Int? = null,
    @StringRes val addressError: Int? = null,
    @StringRes val formError: Int? = null,
    val isLoading: Boolean = false,
    val isSaved: Boolean = false,
    val isInitialized: Boolean = false
)

class DairyProfileViewModel(
    private val dairyProfileRepository: DairyProfileRepository,
    private val ownerRepository: OwnerRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(DairyProfileUiState())
    val uiState: StateFlow<DairyProfileUiState> = _uiState.asStateFlow()

    init {
        loadExistingOrDefaults()
    }

    private fun loadExistingOrDefaults() {
        viewModelScope.launch {
            val existing = dairyProfileRepository.getDairyProfile()
            if (existing != null) {
                _uiState.update {
                    it.copy(
                        dairyName = existing.dairyName,
                        dairyCode = existing.dairyCode.orEmpty(),
                        ownerName = existing.ownerName,
                        mobileNumber = existing.mobileNumber,
                        village = existing.village,
                        taluka = existing.taluka,
                        district = existing.district,
                        state = existing.state,
                        address = existing.address,
                        logoPath = existing.logoPath,
                        isInitialized = true
                    )
                }
            } else {
                val owner = ownerRepository.observeOwner().firstOrNull()
                _uiState.update {
                    it.copy(
                        ownerName = owner?.ownerName.orEmpty(),
                        mobileNumber = owner?.mobileNumber.orEmpty(),
                        isInitialized = true
                    )
                }
            }
        }
    }

    fun onDairyNameChange(v: String) = _uiState.update { it.copy(dairyName = v, dairyNameError = null, formError = null) }
    fun onDairyCodeChange(v: String) = _uiState.update { it.copy(dairyCode = v, formError = null) }
    fun onOwnerNameChange(v: String) = _uiState.update { it.copy(ownerName = v, ownerNameError = null, formError = null) }
    fun onMobileChange(v: String) {
        val digits = v.filter { it.isDigit() }.take(10)
        _uiState.update { it.copy(mobileNumber = digits, mobileError = null, formError = null) }
    }
    fun onVillageChange(v: String) = _uiState.update { it.copy(village = v, villageError = null, formError = null) }
    fun onTalukaChange(v: String) = _uiState.update { it.copy(taluka = v, talukaError = null, formError = null) }
    fun onDistrictChange(v: String) = _uiState.update { it.copy(district = v, districtError = null, formError = null) }
    fun onStateChange(v: String) = _uiState.update { it.copy(state = v, stateError = null, formError = null) }
    fun onAddressChange(v: String) = _uiState.update { it.copy(address = v, addressError = null, formError = null) }

    fun onLogoPicked(uri: Uri?) {
        if (uri == null) return
        viewModelScope.launch {
            val savedPath = dairyProfileRepository.importLogoFromPicker(uri)
            if (savedPath != null) {
                _uiState.update { it.copy(logoPath = savedPath) }
            }
        }
    }

    fun removeLogo() {
        _uiState.update { it.copy(logoPath = null) }
    }

    fun saveProfile() {
        val s = _uiState.value
        val dairyErr = if (ValidationUseCases.validateNonEmptyField(s.dairyName)) null else R.string.err_dairy_name_required
        val ownerErr = if (ValidationUseCases.validateOwnerName(s.ownerName)) null else R.string.err_owner_name_required
        val mobileErr = if (ValidationUseCases.validateMobileNumber(s.mobileNumber)) null else R.string.err_mobile_invalid
        val villageErr = if (ValidationUseCases.validateNonEmptyField(s.village)) null else R.string.err_village_required
        val talukaErr = if (ValidationUseCases.validateNonEmptyField(s.taluka)) null else R.string.err_taluka_required
        val districtErr = if (ValidationUseCases.validateNonEmptyField(s.district)) null else R.string.err_district_required
        val stateErr = if (ValidationUseCases.validateNonEmptyField(s.state)) null else R.string.err_state_required
        val addressErr = if (ValidationUseCases.validateNonEmptyField(s.address)) null else R.string.err_address_required

        if (listOf(dairyErr, ownerErr, mobileErr, villageErr, talukaErr, districtErr, stateErr, addressErr).any { it != null }) {
            _uiState.update {
                it.copy(
                    dairyNameError = dairyErr,
                    ownerNameError = ownerErr,
                    mobileError = mobileErr,
                    villageError = villageErr,
                    talukaError = talukaErr,
                    districtError = districtErr,
                    stateError = stateErr,
                    addressError = addressErr
                )
            }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, formError = null) }
            when (dairyProfileRepository.saveDairyProfile(
                dairyName = s.dairyName,
                dairyCode = s.dairyCode,
                ownerName = s.ownerName,
                mobileNumber = s.mobileNumber,
                village = s.village,
                taluka = s.taluka,
                district = s.district,
                state = s.state,
                address = s.address,
                logoPath = s.logoPath
            )) {
                is DomainResult.Success -> {
                    _uiState.update { it.copy(isLoading = false, isSaved = true) }
                }
                is DomainResult.Failure -> {
                    _uiState.update { it.copy(isLoading = false, formError = R.string.err_generic_db) }
                }
            }
        }
    }

    fun consumeSavedEvent() {
        _uiState.update { it.copy(isSaved = false) }
    }

    class Factory(
        private val dairyProfileRepository: DairyProfileRepository,
        private val ownerRepository: OwnerRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return DairyProfileViewModel(dairyProfileRepository, ownerRepository) as T
        }
    }
}

package com.omkar.dairy.presentation.splash

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.omkar.dairy.domain.model.AuthSessionDecision
import com.omkar.dairy.domain.repository.OwnerRepository
import com.omkar.dairy.domain.repository.SettingsRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface SplashUiState {
    data object Loading : SplashUiState
    data class Navigate(val decision: AuthSessionDecision) : SplashUiState
}

class SplashViewModel(
    private val ownerRepository: OwnerRepository,
    private val settingsRepository: SettingsRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow<SplashUiState>(SplashUiState.Loading)
    val uiState: StateFlow<SplashUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            settingsRepository.ensureInitialized()
            delay(850L)
            val decision = ownerRepository.evaluateStartupRoute()
            _uiState.value = SplashUiState.Navigate(decision)
        }
    }

    class Factory(
        private val ownerRepository: OwnerRepository,
        private val settingsRepository: SettingsRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return SplashViewModel(ownerRepository, settingsRepository) as T
        }
    }
}

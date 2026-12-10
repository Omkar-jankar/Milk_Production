package com.omkar.dairy.presentation.security

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.R
import com.omkar.dairy.data.local.SessionPreferences
import com.omkar.dairy.data.local.SessionState
import com.omkar.dairy.domain.model.SecurityDashboardData
import com.omkar.dairy.domain.model.SecurityResult
import com.omkar.dairy.domain.model.SecuritySessionItem
import com.omkar.dairy.domain.model.SessionRole
import com.omkar.dairy.domain.repository.SecurityRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SecurityFeedbackState(
    val isBusy: Boolean = false,
    @StringRes val messageRes: Int? = null,
    val messageCountArg: Int? = null,
    val currentDeviceLoggedOut: Boolean = false
)

data class SecurityUiState(
    val sessionState: SessionState = SessionState(),
    val dashboard: SecurityDashboardData = SecurityDashboardData(),
    val mySessions: List<SecuritySessionItem> = emptyList(),
    val feedback: SecurityFeedbackState = SecurityFeedbackState()
) {
    val canViewSecurityDashboard: Boolean
        get() = sessionState.isLoggedIn &&
            (sessionState.role == SessionRole.ADMIN || sessionState.role == SessionRole.OWNER)
}

class SecurityDashboardViewModel(
    private val securityRepository: SecurityRepository,
    private val sessionPreferences: SessionPreferences
) : ViewModel() {

    private val _feedback = MutableStateFlow(SecurityFeedbackState())

    val uiState: StateFlow<SecurityUiState> = combine(
        sessionPreferences.sessionStateFlow,
        securityRepository.observeSecurityDashboard(100),
        securityRepository.observeMyActiveSessions(),
        _feedback
    ) { session, dashboard, mySessions, feedback ->
        SecurityUiState(
            sessionState = session,
            dashboard = dashboard,
            mySessions = mySessions,
            feedback = feedback
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = SecurityUiState()
    )

    val feedbackState: StateFlow<SecurityFeedbackState> = _feedback.asStateFlow()

    fun revokeSession(sessionId: String) {
        viewModelScope.launch {
            _feedback.update { it.copy(isBusy = true) }
            when (securityRepository.revokeSession(sessionId)) {
                is SecurityResult.Success -> {
                    val loggedOutSelf = sessionId == uiState.value.sessionState.sessionId
                    _feedback.update {
                        it.copy(
                            isBusy = false,
                            messageRes = R.string.p15_msg_session_revoked,
                            messageCountArg = null,
                            currentDeviceLoggedOut = loggedOutSelf
                        )
                    }
                }
                is SecurityResult.Failure -> {
                    _feedback.update {
                        it.copy(
                            isBusy = false,
                            messageRes = R.string.p15_security_unauthorized_msg,
                            messageCountArg = null
                        )
                    }
                }
            }
        }
    }

    fun logoutCurrentDevice() {
        viewModelScope.launch {
            _feedback.update { it.copy(isBusy = true) }
            securityRepository.logoutCurrentSession()
            _feedback.update {
                it.copy(isBusy = false, currentDeviceLoggedOut = true)
            }
        }
    }

    fun logoutAllOtherDevices() {
        viewModelScope.launch {
            _feedback.update { it.copy(isBusy = true) }
            when (val res = securityRepository.revokeAllOtherSessions()) {
                is SecurityResult.Success -> {
                    _feedback.update {
                        it.copy(
                            isBusy = false,
                            messageRes = R.string.p15_msg_other_sessions_revoked,
                            messageCountArg = res.data
                        )
                    }
                }
                is SecurityResult.Failure -> {
                    _feedback.update {
                        it.copy(
                            isBusy = false,
                            messageRes = R.string.p15_security_unauthorized_msg,
                            messageCountArg = null
                        )
                    }
                }
            }
        }
    }

    fun toggleDeviceTrust(deviceId: String, trusted: Boolean) {
        viewModelScope.launch {
            _feedback.update { it.copy(isBusy = true) }
            when (securityRepository.toggleDeviceTrust(deviceId, trusted)) {
                is SecurityResult.Success -> {
                    _feedback.update {
                        it.copy(
                            isBusy = false,
                            messageRes = R.string.p15_msg_device_trust_updated,
                            messageCountArg = null
                        )
                    }
                }
                is SecurityResult.Failure -> {
                    _feedback.update {
                        it.copy(
                            isBusy = false,
                            messageRes = R.string.p15_security_unauthorized_msg,
                            messageCountArg = null
                        )
                    }
                }
            }
        }
    }

    fun reportUnauthorizedDashboardVisit(featureName: String) {
        viewModelScope.launch {
            securityRepository.assertRoleAuthorized(
                allowedRoles = setOf(SessionRole.ADMIN, SessionRole.OWNER),
                featureName = featureName
            )
        }
    }

    fun consumeMessage() {
        _feedback.update { it.copy(messageRes = null, messageCountArg = null) }
    }

    fun consumeCurrentDeviceLoggedOut() {
        _feedback.update { it.copy(currentDeviceLoggedOut = false) }
    }

    class Factory(
        private val securityRepository: SecurityRepository,
        private val sessionPreferences: SessionPreferences
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return SecurityDashboardViewModel(securityRepository, sessionPreferences) as T
        }
    }
}

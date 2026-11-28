package com.omkar.dairy.presentation.sync

import android.app.Activity
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.R
import com.omkar.dairy.domain.model.ConflictResolutionChoice
import com.omkar.dairy.domain.model.SyncQueueItem
import com.omkar.dairy.domain.model.SyncRunResult
import com.omkar.dairy.domain.model.SyncStatusSummary
import com.omkar.dairy.domain.repository.SyncRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SyncStatusUiState(
    val summary: SyncStatusSummary = SyncStatusSummary(),
    val queueItems: List<SyncQueueItem> = emptyList(),
    val conflictItems: List<SyncQueueItem> = emptyList(),
    val isBusy: Boolean = false
)

data class SyncUiFeedback(
    @StringRes val messageRes: Int? = null,
    val formatArgs: List<Any> = emptyList(),
    val rawMessage: String? = null,
    val isError: Boolean = false
)

class SyncViewModel(
    private val syncRepository: SyncRepository
) : ViewModel() {

    private val _isBusy = MutableStateFlow(false)
    private val _feedback = MutableStateFlow<SyncUiFeedback?>(null)
    val feedback: StateFlow<SyncUiFeedback?> = _feedback.asStateFlow()

    val uiState: StateFlow<SyncStatusUiState> = combine(
        syncRepository.observeSyncSummary(),
        syncRepository.observeSyncQueue(limit = 500),
        syncRepository.observeConflicts(),
        _isBusy
    ) { summary, queue, conflicts, busy ->
        SyncStatusUiState(
            summary = summary,
            queueItems = queue,
            conflictItems = conflicts,
            isBusy = busy
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = SyncStatusUiState()
    )

    fun connectGoogleAccount(activity: Activity) {
        if (_isBusy.value) return
        viewModelScope.launch {
            _isBusy.value = true
            val res = syncRepository.connectGoogleAccountForSync(activity)
            _isBusy.value = false
            res.onSuccess { email ->
                _feedback.value = SyncUiFeedback(
                    messageRes = R.string.p9_sync_signed_in_as,
                    formatArgs = listOf(email),
                    isError = false
                )
            }.onFailure { err ->
                _feedback.value = SyncUiFeedback(
                    rawMessage = err.localizedMessage ?: "Google Sign-In failed",
                    isError = true
                )
            }
        }
    }

    fun disconnectAccount() {
        if (_isBusy.value) return
        viewModelScope.launch {
            _isBusy.value = true
            syncRepository.disconnectSyncAccount()
            _isBusy.value = false
        }
    }

    fun syncNow() {
        if (_isBusy.value) return
        viewModelScope.launch {
            _isBusy.value = true
            handleSyncRunResult(syncRepository.triggerSyncNow())
            _isBusy.value = false
        }
    }

    fun retryFailed() {
        if (_isBusy.value) return
        viewModelScope.launch {
            _isBusy.value = true
            handleSyncRunResult(syncRepository.retryFailedSync())
            _isBusy.value = false
        }
    }

    fun setAutoSync(enabled: Boolean) {
        viewModelScope.launch {
            syncRepository.setAutoSyncEnabled(enabled)
        }
    }

    fun resolveConflict(
        queueId: Long,
        choice: ConflictResolutionChoice,
        reason: String
    ) {
        if (_isBusy.value) return
        viewModelScope.launch {
            _isBusy.value = true
            val res = syncRepository.resolveConflict(queueId, choice, reason)
            _isBusy.value = false
            res.onSuccess {
                _feedback.value = SyncUiFeedback(
                    messageRes = R.string.p9_sync_msg_conflict_resolved,
                    isError = false
                )
            }.onFailure { err ->
                _feedback.value = SyncUiFeedback(
                    rawMessage = err.localizedMessage ?: "Conflict resolution failed",
                    isError = true
                )
            }
        }
    }

    fun consumeFeedback() {
        _feedback.value = null
    }

    private fun handleSyncRunResult(result: SyncRunResult) {
        _feedback.value = when (result) {
            is SyncRunResult.Completed -> {
                if (!result.skippedReason.isNullOrBlank()) {
                    SyncUiFeedback(rawMessage = result.skippedReason, isError = false)
                } else {
                    SyncUiFeedback(
                        messageRes = R.string.p9_sync_msg_completed,
                        formatArgs = listOf(result.syncedCount, result.failedCount, result.conflictCount),
                        isError = result.failedCount > 0 || result.conflictCount > 0
                    )
                }
            }
            is SyncRunResult.AuthRequired -> SyncUiFeedback(
                messageRes = R.string.p9_sync_msg_auth_required,
                isError = true
            )
            is SyncRunResult.Failed -> SyncUiFeedback(
                rawMessage = result.message,
                isError = true
            )
        }
    }

    class Factory(
        private val syncRepository: SyncRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return SyncViewModel(syncRepository = syncRepository) as T
        }
    }
}

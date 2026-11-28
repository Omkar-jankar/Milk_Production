package com.omkar.dairy.presentation.recyclebin

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.R
import com.omkar.dairy.domain.model.RecycleBinCategory
import com.omkar.dairy.domain.model.RecycleBinError
import com.omkar.dairy.domain.model.RecycleBinItem
import com.omkar.dairy.domain.model.RecycleBinResult
import com.omkar.dairy.domain.repository.RecycleBinRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class RecycleBinFilterState(
    val category: RecycleBinCategory = RecycleBinCategory.ALL,
    val searchQuery: String = ""
)

data class RecycleBinUiState(
    val category: RecycleBinCategory = RecycleBinCategory.ALL,
    val searchQuery: String = "",
    val items: List<RecycleBinItem> = emptyList(),
    val activeCount: Int = 0,
    val isLoading: Boolean = true,
    val isProcessing: Boolean = false
)

data class RecycleBinFeedback(
    @StringRes val messageRes: Int,
    val detail: String? = null,
    val isError: Boolean = false
)

@OptIn(ExperimentalCoroutinesApi::class)
class RecycleBinViewModel(
    private val recycleBinRepository: RecycleBinRepository
) : ViewModel() {

    private val _filter = MutableStateFlow(RecycleBinFilterState())
    private val _isProcessing = MutableStateFlow(false)
    private val _feedback = MutableStateFlow<RecycleBinFeedback?>(null)
    val feedback: StateFlow<RecycleBinFeedback?> = _feedback.asStateFlow()

    val uiState: StateFlow<RecycleBinUiState> = combine(
        _filter.flatMapLatest { f ->
            recycleBinRepository.observeActiveItems(f.category, f.searchQuery)
        },
        recycleBinRepository.observeActiveCount(),
        _filter,
        _isProcessing
    ) { items, activeCount, filter, processing ->
        RecycleBinUiState(
            category = filter.category,
            searchQuery = filter.searchQuery,
            items = items,
            activeCount = activeCount,
            isLoading = false,
            isProcessing = processing
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = RecycleBinUiState()
    )

    fun setCategory(category: RecycleBinCategory) {
        _filter.update { it.copy(category = category) }
    }

    fun setSearchQuery(query: String) {
        _filter.update { it.copy(searchQuery = query) }
    }

    fun restoreRecord(recycleId: Long) {
        if (_isProcessing.value) return
        viewModelScope.launch {
            _isProcessing.value = true
            when (val res = recycleBinRepository.restoreRecord(recycleId)) {
                is RecycleBinResult.Success -> {
                    _isProcessing.value = false
                    _feedback.value = RecycleBinFeedback(
                        messageRes = R.string.p9_bin_msg_restored,
                        isError = false
                    )
                }
                is RecycleBinResult.Failure -> {
                    _isProcessing.value = false
                    _feedback.value = RecycleBinFeedback(
                        messageRes = mapError(res.error),
                        detail = res.detail,
                        isError = true
                    )
                }
            }
        }
    }

    fun permanentDeleteRecord(recycleId: Long) {
        if (_isProcessing.value) return
        viewModelScope.launch {
            _isProcessing.value = true
            when (val res = recycleBinRepository.permanentDeleteRecord(recycleId)) {
                is RecycleBinResult.Success -> {
                    _isProcessing.value = false
                    _feedback.value = RecycleBinFeedback(
                        messageRes = R.string.p9_bin_msg_perm_deleted,
                        isError = false
                    )
                }
                is RecycleBinResult.Failure -> {
                    _isProcessing.value = false
                    _feedback.value = RecycleBinFeedback(
                        messageRes = mapError(res.error),
                        detail = res.detail,
                        isError = true
                    )
                }
            }
        }
    }

    fun consumeFeedback() {
        _feedback.value = null
    }

    @StringRes
    private fun mapError(error: RecycleBinError): Int = when (error) {
        RecycleBinError.ITEM_NOT_FOUND -> R.string.p9_bin_err_generic
        RecycleBinError.ALREADY_RESTORED_OR_REMOVED -> R.string.p9_bin_err_already_removed
        RecycleBinError.PARENT_RECORD_MISSING_OR_DELETED -> R.string.p9_bin_err_parent_missing
        RecycleBinError.DUPLICATE_CONFLICT_CANNOT_RESTORE -> R.string.p9_bin_err_duplicate
        RecycleBinError.FINANCIAL_RECORD_PROTECTED -> R.string.p9_bin_err_financial_protected
        RecycleBinError.BLOCKED_FINANCIAL_DEPENDENCIES -> R.string.p9_bin_err_blocked_deps
        RecycleBinError.DATABASE_ERROR -> R.string.err_generic_db
    }

    class Factory(
        private val recycleBinRepository: RecycleBinRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return RecycleBinViewModel(recycleBinRepository = recycleBinRepository) as T
        }
    }
}

package com.omkar.dairy.presentation.audit

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.omkar.dairy.domain.model.AuditActionType
import com.omkar.dairy.domain.model.AuditDatePreset
import com.omkar.dairy.domain.model.AuditFilterQuery
import com.omkar.dairy.domain.model.AuditHistoryRecord
import com.omkar.dairy.domain.model.AuditModule
import com.omkar.dairy.domain.repository.AuditRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

data class AuditHistoryUiState(
    val query: AuditFilterQuery = AuditFilterQuery(),
    val records: List<AuditHistoryRecord> = emptyList(),
    val totalCount: Int = 0,
    val isLoading: Boolean = true
)

@OptIn(ExperimentalCoroutinesApi::class)
class AuditViewModel(
    private val auditRepository: AuditRepository
) : ViewModel() {

    private val _query = MutableStateFlow(AuditFilterQuery())
    val query: StateFlow<AuditFilterQuery> = _query.asStateFlow()

    val uiState: StateFlow<AuditHistoryUiState> = combine(
        _query.flatMapLatest { q -> auditRepository.observeAudits(q) },
        auditRepository.observeTotalAuditCount(),
        _query
    ) { records, totalCount, activeQuery ->
        AuditHistoryUiState(
            query = activeQuery,
            records = records,
            totalCount = totalCount,
            isLoading = false
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = AuditHistoryUiState()
    )

    fun setSearchQuery(text: String) {
        _query.update { it.copy(searchQuery = text) }
    }

    fun setDatePreset(preset: AuditDatePreset) {
        _query.update { it.copy(datePreset = preset) }
    }

    fun setCustomStartDate(startDate: String) {
        _query.update { it.copy(datePreset = AuditDatePreset.CUSTOM, startDate = startDate) }
    }

    fun setCustomEndDate(endDate: String) {
        _query.update { it.copy(datePreset = AuditDatePreset.CUSTOM, endDate = endDate) }
    }

    fun setModuleFilter(module: AuditModule) {
        _query.update { it.copy(moduleFilter = module) }
    }

    fun setActionFilter(action: AuditActionType) {
        _query.update { it.copy(actionFilter = action) }
    }

    fun setRecordIdFilter(recordId: String) {
        _query.update { it.copy(recordIdFilter = recordId) }
    }

    fun resetFilters() {
        _query.value = AuditFilterQuery()
    }

    class Factory(
        private val auditRepository: AuditRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return AuditViewModel(auditRepository = auditRepository) as T
        }
    }
}

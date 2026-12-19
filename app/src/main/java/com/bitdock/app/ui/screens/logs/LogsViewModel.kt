package com.bitdock.app.ui.screens.logs

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bitdock.app.domain.model.SyncRunLog
import com.bitdock.app.domain.repository.SyncLogRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class LogFilter(val label: String) {
    ALL("All"),
    UPGRADES("Upgrades"),
    CONVERSIONS("Conversions"),
    ERRORS("Errors")
}

@HiltViewModel
class LogsViewModel @Inject constructor(
    private val syncLogRepository: SyncLogRepository
) : ViewModel() {

    val logs: StateFlow<List<SyncRunLog>> = syncLogRepository.logs

    private val _selectedFilter = MutableStateFlow(LogFilter.ALL)
    val selectedFilter: StateFlow<LogFilter> = _selectedFilter.asStateFlow()

    fun selectFilter(filter: LogFilter) {
        _selectedFilter.value = filter
    }

    fun clearAllLogs() {
        viewModelScope.launch {
            syncLogRepository.clearLogs()
        }
    }
}

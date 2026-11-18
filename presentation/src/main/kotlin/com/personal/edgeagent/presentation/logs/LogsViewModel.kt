package com.personal.edgeagent.presentation.logs

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.personal.edgeagent.core.common.LogEntry
import com.personal.edgeagent.core.common.LogHistory
import com.personal.edgeagent.core.common.LogStatus
import com.personal.edgeagent.core.common.TimeProvider
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import javax.inject.Inject

private const val STOP_TIMEOUT_MILLIS = 5_000L
const val LOG_READ_LIMIT = 500

data class LogsUiState(
    val entries: List<LogEntry> = emptyList(),
    val total: Int = 0,
    val filter: LogFilter = LogFilter(),
)

/** The Logs screen: the newest records, narrowed by what the person chose. Nothing here can change a log. */
@HiltViewModel
class LogsViewModel @Inject constructor(history: LogHistory, private val time: TimeProvider) : ViewModel() {
    private val filter = MutableStateFlow(LogFilter())

    val state: StateFlow<LogsUiState> = combine(history.observeRecent(LOG_READ_LIMIT), filter) { all, chosen ->
        LogsUiState(chosen.apply(all, time.now()), all.size, chosen)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), LogsUiState())

    fun status(status: LogStatus?) = filter.update { it.copy(status = status) }

    fun agent(text: String) = filter.update { it.copy(agent = text) }

    fun tool(text: String) = filter.update { it.copy(tool = text) }

    fun task(text: String) = filter.update { it.copy(task = text) }

    fun window(window: LogWindow) = filter.update { it.copy(window = window) }

    fun clearFilters() = filter.update { LogFilter() }
}

package com.personal.edgeagent.execution.state

import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.domain.state.LiveState
import com.personal.edgeagent.domain.state.LiveStateSource
import com.personal.edgeagent.domain.state.SharedStateStore
import com.personal.edgeagent.domain.state.StateEntry
import com.personal.edgeagent.domain.state.TaskStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/**
 * The live view. It changes only after a database commit ([apply]) or when it is rebuilt from the database, so it can
 * never show a value that was not stored. Versions only move forward: a late, out-of-order notification of an older
 * commit cannot overwrite a newer one.
 */
class LiveStateHolder(
    private val store: SharedStateStore,
    private val tasks: TaskStore,
) : LiveStateSource {
    private val state = MutableStateFlow(LiveState())

    override val live: StateFlow<LiveState> get() = state

    fun apply(entry: StateEntry) {
        val key = LiveState.liveKey(entry.scope, entry.key)
        state.update { current ->
            val known = current.entries[key]
            val isStale = known != null && known.version >= entry.version
            if (isStale) current else current.copy(entries = current.entries + (key to entry))
        }
    }

    override suspend fun rebuildFromPersistence() {
        val persisted = store.all()
        if (persisted is AppResult.Failure) return
        val entries = (persisted as AppResult.Success).value.associateBy { LiveState.liveKey(it.scope, it.key) }
        state.value = LiveState(entries = entries, tasksByStatus = tasks.countsByStatus())
    }
}

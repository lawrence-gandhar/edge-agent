package com.personal.edgeagent.execution.state

import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.TimeProvider
import com.personal.edgeagent.core.common.failure
import com.personal.edgeagent.core.common.fold
import com.personal.edgeagent.domain.state.CasResult
import com.personal.edgeagent.domain.state.DomainEvent
import com.personal.edgeagent.domain.state.SharedStateAccess
import com.personal.edgeagent.domain.state.SharedStateStore
import com.personal.edgeagent.domain.state.StateAccessGrant
import com.personal.edgeagent.domain.state.StateEntry
import com.personal.edgeagent.domain.state.StateScope
import kotlinx.serialization.json.JsonElement

/**
 * Hands each agent a [SharedStateAccess] bound to its own scope, and after every commit updates the live view and
 * publishes a `StateUpdated` event (in that order, and only after the database accepted the write).
 */
class SharedStateManager(
    private val store: SharedStateStore,
    private val updater: CasUpdater,
    private val events: EventPublisher,
    private val live: LiveStateHolder,
    private val time: TimeProvider,
) {
    fun accessFor(grant: StateAccessGrant): SharedStateAccess =
        ScopedStateAccess(grant, store, updater, time, ::committed)

    private suspend fun committed(entry: StateEntry) {
        live.apply(entry)
        // The committed row is the truth; a failure to record the event must not undo or hide the write.
        events.publish(DomainEvent.StateUpdated(entry.scope.id, entry.key, entry.version, entry.updatedBy))
    }
}

/** One agent's window onto shared state: fixed scope, read-only global, nothing mutable shared. */
internal class ScopedStateAccess(
    private val grant: StateAccessGrant,
    private val store: SharedStateStore,
    private val updater: CasUpdater,
    private val time: TimeProvider,
    private val onCommitted: suspend (StateEntry) -> Unit,
) : SharedStateAccess {
    override val scope: StateScope get() = grant.scope

    override suspend fun read(key: String): AppResult<StateEntry?> = store.read(grant.scope, key)

    override suspend fun readGlobal(key: String): AppResult<StateEntry?> = store.read(StateScope.Global, key)

    override suspend fun compareAndSet(key: String, expectedVersion: Long, value: JsonElement): AppResult<CasResult> {
        val result = store.compareAndSet(grant.scope, key, expectedVersion, value, grant.agentId, nowMillis())
        (result as? AppResult.Success)?.value?.let { if (it is CasResult.Ok) onCommitted(it.entry) }
        return result
    }

    override suspend fun update(key: String, transform: (JsonElement?) -> JsonElement): AppResult<StateEntry> =
        commit(grant.scope, key, transform)

    override suspend fun updateGlobal(key: String, transform: (JsonElement?) -> JsonElement): AppResult<StateEntry> =
        if (grant.globalWrite) {
            commit(StateScope.Global, key, transform)
        } else {
            failure(AppError.Blocked("Agent '${grant.agentId}' may read global state but not change it"))
        }

    private suspend fun commit(
        scope: StateScope,
        key: String,
        transform: (JsonElement?) -> JsonElement,
    ): AppResult<StateEntry> {
        val result = updater.update(scope, key, grant.agentId, ::nowMillis, transform)
        result.fold(onSuccess = { onCommitted(it) }, onFailure = { })
        return result
    }

    private fun nowMillis(): Long = time.now().toEpochMilli()
}

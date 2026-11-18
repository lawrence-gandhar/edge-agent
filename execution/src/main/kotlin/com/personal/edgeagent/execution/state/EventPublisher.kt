package com.personal.edgeagent.execution.state

import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.TimeProvider
import com.personal.edgeagent.core.common.suspendRunCatching
import com.personal.edgeagent.domain.state.DomainEvent
import com.personal.edgeagent.domain.state.EventStore
import com.personal.edgeagent.domain.state.StoredEvent
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private const val BUFFER = 256

/**
 * Writes the event row, then emits it. One lock covers both steps, so every subscriber sees events in the same order
 * as the table. The flow is a notification stream (it replays nothing and drops the oldest when a collector stalls);
 * the table is the history.
 */
class EventPublisher(private val store: EventStore, private val time: TimeProvider) {
    private val lock = Mutex()
    private val shared = MutableSharedFlow<StoredEvent>(
        replay = 0,
        extraBufferCapacity = BUFFER,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    val events: SharedFlow<StoredEvent> get() = shared

    suspend fun publish(event: DomainEvent): AppResult<StoredEvent> = suspendRunCatching {
        lock.withLock {
            val stored = store.append(event, time.now().toEpochMilli())
            shared.emit(stored)
            stored
        }
    }
}

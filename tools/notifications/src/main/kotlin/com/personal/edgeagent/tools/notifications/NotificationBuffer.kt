package com.personal.edgeagent.tools.notifications

import com.personal.edgeagent.domain.tools.CapturedNotification
import com.personal.edgeagent.domain.tools.NotificationSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/**
 * Thread-safe in-memory buffer of the most recent notifications (oldest first). Updates use the flow's atomic
 * compare-and-set, so concurrent posts never lose entries. Nothing is persisted.
 */
class NotificationBuffer(private val capacity: Int = DEFAULT_CAPACITY) : NotificationSource {
    private val state = MutableStateFlow<List<CapturedNotification>>(emptyList())

    override val notifications: StateFlow<List<CapturedNotification>> get() = state

    /** A notification with an existing key is an update: it replaces the old entry and counts as newest. */
    fun upsert(notification: CapturedNotification) {
        state.update { current -> (current.filterNot { it.key == notification.key } + notification).takeLast(capacity) }
    }

    fun remove(key: String) {
        state.update { current -> current.filterNot { it.key == key } }
    }

    fun replaceAll(notifications: List<CapturedNotification>) {
        state.value = notifications.takeLast(capacity)
    }

    companion object {
        const val DEFAULT_CAPACITY = 50
    }
}

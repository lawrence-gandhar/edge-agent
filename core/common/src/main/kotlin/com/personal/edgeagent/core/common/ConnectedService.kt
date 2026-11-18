package com.personal.edgeagent.core.common

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Holds a system-created service (accessibility, notification listener) once Android binds it. Tools depend on
 * this holder, never on the service class, so they can be tested with fakes. One implementation for all services.
 */
class ConnectedService<T : Any> {
    private val state = MutableStateFlow<T?>(null)

    val connected: StateFlow<T?> get() = state
    val current: T? get() = state.value

    fun connect(service: T) {
        state.value = service
    }

    /** Clears only if [service] is still the connected instance (a restarted service may already have replaced it). */
    fun disconnect(service: T) {
        state.compareAndSet(service, null)
    }
}

package com.personal.edgeagent.voice.runtime

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * A heavy thing (a loaded speech model) that is made when first needed, shared by whoever is using it, and given back
 * after [idleMillis] with nobody using it. [unload] asks for it back now: at once when it is idle, otherwise as soon as
 * the last user is done (work in progress is never cut off by a request to unload).
 */
class IdleResource<T : Any>(
    private val load: suspend () -> T,
    private val close: (T) -> Unit,
    private val idleMillis: Long,
    private val scope: CoroutineScope,
) {
    private val lock = Mutex()
    private var value: T? = null
    private var users = 0
    private var unloadWhenFree = false
    private var timer: Job? = null

    val isLoaded: Boolean get() = value != null

    suspend fun <R> use(block: suspend (T) -> R): R {
        val resource = acquire()
        try {
            return block(resource)
        } finally {
            release()
        }
    }

    suspend fun unload() = lock.withLock {
        if (users == 0) dispose() else unloadWhenFree = true
    }

    private suspend fun acquire(): T = lock.withLock {
        timer?.cancel()
        unloadWhenFree = false
        val resource = value ?: load().also { value = it }
        users++
        resource
    }

    private suspend fun release() = lock.withLock {
        users--
        if (users > 0) return@withLock
        if (unloadWhenFree) dispose() else startTimer()
    }

    private fun startTimer() {
        timer?.cancel()
        timer = scope.launch {
            delay(idleMillis)
            lock.withLock { if (users == 0) dispose() }
        }
    }

    private fun dispose() {
        timer?.cancel()
        unloadWhenFree = false
        value?.let(close)
        value = null
    }
}

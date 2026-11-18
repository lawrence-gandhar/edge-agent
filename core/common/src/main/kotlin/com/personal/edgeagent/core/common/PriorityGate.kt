package com.personal.edgeagent.core.common

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import java.util.PriorityQueue

private class Waiter(val priority: Int, val sequence: Long, val bypassLimit: Boolean) : Comparable<Waiter> {
    val granted = CompletableDeferred<Unit>()

    override fun compareTo(other: Waiter): Int = compareValuesBy(this, other, { it.priority }, { it.sequence })
}

/**
 * The one limiter in the app: a number of permits that can be changed while work is running, handed out lowest
 * priority number first and otherwise first come first served. It replaces separate semaphores and queues for the
 * engine's nodes, for plans and for inference.
 *
 * Changing the size only affects permits not yet given out: work that holds a permit is never stopped for it, and a
 * smaller size simply means new work waits until enough permits come back. A size of zero holds everything that
 * does not [run] with `bypassLimit`; such a request is let in only when nothing else holds a permit, which is how a
 * model is unloaded while new inference is held. A waiting request that is cancelled leaves the queue at once.
 */
class PriorityGate(permits: Int) {
    private val lock = Any()
    private val queue = PriorityQueue<Waiter>()
    private var limit = permits
    private var inUse = 0
    private var nextSequence = 0L

    init {
        require(permits >= 0) { "A gate cannot have fewer than zero permits" }
    }

    /** Permits that are handed out right now. */
    val holders: Int get() = synchronized(lock) { inUse }

    /** Requests that are waiting for a permit. */
    val waiting: Int get() = synchronized(lock) { queue.size }

    val size: Int get() = synchronized(lock) { limit }

    fun resize(permits: Int) {
        require(permits >= 0) { "A gate cannot have fewer than zero permits" }
        grant(synchronized(lock) { limit = permits; admit() })
    }

    suspend fun <T> run(priority: Int = 0, bypassLimit: Boolean = false, block: suspend () -> T): T {
        acquire(priority, bypassLimit)
        try {
            return block()
        } finally {
            release()
        }
    }

    private suspend fun acquire(priority: Int, bypassLimit: Boolean) {
        val waiter = synchronized(lock) {
            if (queue.isEmpty() && fits(bypassLimit)) {
                inUse++
                return
            }
            Waiter(priority, nextSequence++, bypassLimit).also { queue.add(it) }
        }
        try {
            waiter.granted.await()
        } catch (cancelled: CancellationException) {
            // Leave the queue; if the permit had already been handed over, pass it on instead of losing it.
            if (!synchronized(lock) { queue.remove(waiter) }) release()
            throw cancelled
        }
    }

    private fun release() = grant(synchronized(lock) { inUse--; admit() })

    private fun fits(bypassLimit: Boolean) = inUse < limit || (bypassLimit && inUse == 0)

    /** Takes the permits for every waiter that can go now. Called with the lock held. */
    private fun admit(): List<Waiter> {
        val admitted = mutableListOf<Waiter>()
        while (queue.peek()?.let { fits(it.bypassLimit) } == true) {
            admitted += queue.poll().also { inUse++ }
        }
        return admitted
    }

    private fun grant(waiters: List<Waiter>) = waiters.forEach { it.granted.complete(Unit) }
}

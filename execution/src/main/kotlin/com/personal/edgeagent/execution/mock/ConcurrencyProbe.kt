package com.personal.edgeagent.execution.mock

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/** When a node's agent started and finished, on the clock the probe was given. */
data class Interval(val startMillis: Long, val endMillis: Long)

/**
 * Watches mock agents to prove concurrency without trusting wall-clock time alone: it counts how many ran at the
 * same moment and keeps each node's start and end, so tests can assert overlap and ordering directly.
 */
class ConcurrencyProbe(private val clock: () -> Long) {
    private val active = AtomicInteger()
    private val peak = AtomicInteger()
    private val starts = ConcurrentHashMap<String, Long>()
    private val spans = ConcurrentHashMap<String, Interval>()

    val maxObserved: Int get() = peak.get()

    val intervals: Map<String, Interval> get() = spans.toMap()

    fun reset() {
        active.set(0)
        peak.set(0)
        starts.clear()
        spans.clear()
    }

    /** Runs [block] as the work of [nodeId], recording that it was running. */
    suspend fun <T> track(nodeId: String, block: suspend () -> T): T {
        starts[nodeId] = clock()
        val now = active.incrementAndGet()
        peak.accumulateAndGet(now, ::maxOf)
        try {
            return block()
        } finally {
            active.decrementAndGet()
            spans[nodeId] = Interval(starts.getValue(nodeId), clock())
        }
    }
}

package com.personal.edgeagent.ai.runtime

import com.personal.edgeagent.core.common.PriorityGate

/**
 * The only way to reach a provider. A small on-device model runs one request at a time (the default is one permit);
 * everything else waits its turn, interactive requests before background ones and otherwise first come first served.
 * The number of permits can change while requests run (see [resize]); requests already running are never stopped.
 */
class InferenceScheduler(permits: Int = 1) {
    private val gate = PriorityGate(permits)

    init {
        require(permits >= 1) { "At least one inference permit is needed" }
    }

    suspend fun <T> run(priority: InferencePriority, block: suspend () -> T): T =
        gate.run(priority.ordinal) { block() }

    /** Waits for running requests, whatever the size of the gate: loading and unloading must never be held back. */
    suspend fun <T> runExclusive(block: suspend () -> T): T =
        gate.run(InferencePriority.INTERACTIVE.ordinal, bypassLimit = true) { block() }

    /** Zero holds every new request; it is how a hot phone stops new inference without killing a reply. */
    fun resize(permits: Int) = gate.resize(permits)
}

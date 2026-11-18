package com.personal.edgeagent.execution.resource

import com.personal.edgeagent.domain.resource.ResourceBudget
import com.personal.edgeagent.domain.resource.ResourceSnapshot
import com.personal.edgeagent.domain.resource.ThermalLevel
import com.personal.edgeagent.domain.resource.UserLimits

/**
 * What the phone can afford, from how it is doing. A pure table: the same condition always gives the same budget,
 * and nothing here touches Android. Each condition only ever lowers the budget; the person's limits are the ceiling.
 */
object ResourcePolicy {
    const val LOW_BATTERY_PERCENT = 15
    private const val MODERATE_AGENTS = 2

    fun budgetFor(snapshot: ResourceSnapshot, limits: UserLimits): ResourceBudget {
        val ceiling = ResourceBudget(
            maxConcurrentAgents = limits.maxConcurrentAgents.coerceAtLeast(1),
            maxConcurrentInference = limits.maxConcurrentInference.coerceAtLeast(1),
        )
        return listOf(thermal(snapshot, ceiling), memory(snapshot), power(snapshot)).fold(ceiling, ::lowest)
    }

    private fun thermal(snapshot: ResourceSnapshot, ceiling: ResourceBudget): ResourceBudget = when (snapshot.thermal) {
        ThermalLevel.SEVERE, ThermalLevel.CRITICAL -> ResourceBudget(
            maxConcurrentAgents = 1,
            maxConcurrentInference = 0,
            allowModelLoad = false,
            allowBackgroundWork = false,
            unloadModel = true,
            reason = "The phone is very hot: one agent at a time, no new model work, the model is given back",
        )
        ThermalLevel.MODERATE -> ceiling.copy(
            maxConcurrentAgents = MODERATE_AGENTS,
            maxConcurrentInference = 1,
            reason = "The phone is warm: fewer things at once",
        )
        else -> ceiling
    }

    private fun memory(snapshot: ResourceSnapshot): ResourceBudget = unlimited().let {
        if (snapshot.lowMemory) {
            it.copy(
                allowModelLoad = false,
                unloadModel = true,
                reason = "The phone is low on memory: the model is given back and not loaded again yet",
            )
        } else {
            it
        }
    }

    private fun power(snapshot: ResourceSnapshot): ResourceBudget {
        val lowBattery = snapshot.batteryPercent?.let { it < LOW_BATTERY_PERCENT && !snapshot.charging } == true
        return when {
            snapshot.powerSave ->
                unlimited().copy(allowBackgroundWork = false, reason = "Battery saver is on: scheduled work waits")
            lowBattery -> unlimited().copy(allowBackgroundWork = false, reason = "Battery is low: scheduled work waits")
            else -> unlimited()
        }
    }

    private fun unlimited() = ResourceBudget(Int.MAX_VALUE, Int.MAX_VALUE)

    private fun lowest(a: ResourceBudget, b: ResourceBudget) = ResourceBudget(
        maxConcurrentAgents = minOf(a.maxConcurrentAgents, b.maxConcurrentAgents),
        maxConcurrentInference = minOf(a.maxConcurrentInference, b.maxConcurrentInference),
        allowModelLoad = a.allowModelLoad && b.allowModelLoad,
        allowBackgroundWork = a.allowBackgroundWork && b.allowBackgroundWork,
        unloadModel = a.unloadModel || b.unloadModel,
        reason = a.reason ?: b.reason,
    )
}

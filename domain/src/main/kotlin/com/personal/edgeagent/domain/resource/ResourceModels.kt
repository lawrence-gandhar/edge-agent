package com.personal.edgeagent.domain.resource

import kotlinx.coroutines.flow.StateFlow

/** How hot the phone says it is. Below Android 10 there is no signal, which reads as [NONE]. */
enum class ThermalLevel { NONE, LIGHT, MODERATE, SEVERE, CRITICAL }

/** What the phone reports about itself right now. Built from events, never by polling. */
data class ResourceSnapshot(
    val thermal: ThermalLevel = ThermalLevel.NONE,
    /** 0 to 100, or null when the phone does not say. */
    val batteryPercent: Int? = null,
    val charging: Boolean = false,
    val powerSave: Boolean = false,
    val lowMemory: Boolean = false,
    val availableMemoryMegabytes: Long? = null,
)

/** The person's own ceilings; the policy may go lower but never higher. */
data class UserLimits(val maxConcurrentAgents: Int = 4, val maxConcurrentInference: Int = 1)

/** What the phone can afford at this moment. Applied to the engine, the model scheduler and the model itself. */
data class ResourceBudget(
    val maxConcurrentAgents: Int,
    val maxConcurrentInference: Int,
    val allowModelLoad: Boolean = true,
    /** False means work nobody is waiting for (scheduled workflows) is put off until the phone recovers. */
    val allowBackgroundWork: Boolean = true,
    /** True means a loaded model should be given back now. */
    val unloadModel: Boolean = false,
    /** One line for the screen: why the budget is not the full one, or null. */
    val reason: String? = null,
)

/** The phone's condition, as a stream. Listening starts when someone collects and stops when nobody does. */
interface ResourceMonitor {
    val snapshot: StateFlow<ResourceSnapshot>
}

/** The budget derived from the phone's condition and the person's limits. */
interface ResourceBudgets {
    val budget: StateFlow<ResourceBudget>
}

/** What the Dashboard shows: the condition and what it allows. */
data class ResourceStatus(val snapshot: ResourceSnapshot, val budget: ResourceBudget)

/** The condition and what it allows, as one stream for the Dashboard. */
interface ResourceStatusSource {
    val status: StateFlow<ResourceStatus>
}

/** How many plans are queued or running, so the foreground service knows whether it is needed. */
interface ActiveWork {
    val count: StateFlow<Int>
}

/**
 * Work the system runs later, even when the app is closed. Every request is a unique name, so asking twice never
 * makes two. Nothing here starts a foreground service; whatever runs does so inside the system's own work window.
 */
interface BackgroundScheduling {
    /** Applies the retention policy once a day, when the battery is not low. */
    fun scheduleRetention()

    /** Runs a stored workflow once after [delayMillis], or every [repeatMillis] (at least 15 minutes) when given. */
    fun scheduleWorkflow(workflowId: String, delayMillis: Long, repeatMillis: Long? = null)

    fun cancelWorkflow(workflowId: String)

    /** Looks for work an earlier process left half done and finishes what is safe to repeat. */
    fun recoverSoon()
}

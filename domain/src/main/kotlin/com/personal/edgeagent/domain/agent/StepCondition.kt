package com.personal.edgeagent.domain.agent

import kotlinx.serialization.json.JsonObject

/** A deterministic test on the outputs of earlier steps. There is no expression language and no code evaluation. */
sealed interface StepCondition {
    /** The output of [stepId] has a value at [path] (keys joined by dots) whose text equals [value]. */
    data class OutputEquals(val stepId: String, val path: String, val value: String) : StepCondition

    data class OutputExists(val stepId: String, val path: String) : StepCondition

    data class Not(val inner: StepCondition) : StepCondition

    /** Every step this condition looks at, so a workflow can check that each one is a dependency. */
    fun stepIds(): Set<String> = when (this) {
        is OutputEquals -> setOf(stepId)
        is OutputExists -> setOf(stepId)
        is Not -> inner.stepIds()
    }
}

/** Decides a [StepCondition]; the engine is generic and is given the evaluator (the workflow module has one). */
fun interface NodeGuard {
    fun allows(condition: StepCondition, outputs: Map<String, JsonObject>): Boolean
}

/** Starts a plan again after a restart, with the steps that already finished taken as they were. */
interface PlanResumer {
    suspend fun resume(plan: ExecutionPlan, completed: Map<String, NodeResult>): PlanResult
}

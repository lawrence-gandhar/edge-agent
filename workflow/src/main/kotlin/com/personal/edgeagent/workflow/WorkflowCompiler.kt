package com.personal.edgeagent.workflow

import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.RetryPolicy
import com.personal.edgeagent.core.common.failure
import com.personal.edgeagent.domain.agent.ExecutionLimits
import com.personal.edgeagent.domain.agent.ExecutionPlan
import com.personal.edgeagent.domain.agent.PlanNode
import com.personal.edgeagent.domain.workflow.WorkflowDefinition
import com.personal.edgeagent.domain.workflow.WorkflowStep
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** The id of the built-in agent that waits for the person's decision before the step it guards. */
const val CHECKPOINT_AGENT_ID = "approval.checkpoint"

/**
 * Turns a [WorkflowDefinition] into the [ExecutionPlan] the one engine runs. There is no second executor: a workflow
 * is a template, and everything about running it (parallelism, timeouts, security, recording) is the engine's.
 */
object WorkflowCompiler {
    private val stepIdShape = Regex("[A-Za-z0-9_.-]{1,40}")
    private const val MAX_STEPS = 20
    private const val MAX_ATTEMPTS = 5
    private const val CHECKPOINT_TIMEOUT_MILLIS = 150_000L
    private const val PLAN_TIMEOUT_MILLIS = 600_000L

    fun compile(definition: WorkflowDefinition, planId: String): AppResult<ExecutionPlan> {
        val problem = problem(definition)
        if (problem != null) return failure(AppError.InvalidArgument(problem))
        val nodes = definition.steps.flatMap { nodesOf(definition, it) }
        return AppResult.Success(ExecutionPlan(planId, nodes, ExecutionLimits(planTimeoutMillis = PLAN_TIMEOUT_MILLIS)))
    }

    /** The first thing wrong with a definition, or null. Agents that do not exist are the validator's to find. */
    fun problem(definition: WorkflowDefinition): String? =
        shapeProblem(definition) ?: definition.steps.firstNotNullOfOrNull { stepProblem(it, definition) }

    private fun shapeProblem(definition: WorkflowDefinition): String? = when {
        definition.name.isBlank() -> "A workflow needs a name"
        definition.steps.isEmpty() -> "A workflow needs at least one step"
        definition.steps.size > MAX_STEPS -> "A workflow can have at most $MAX_STEPS steps"
        definition.steps.map { it.stepId }.toSet().size != definition.steps.size -> "Two steps share an id"
        else -> null
    }

    private fun stepProblem(step: WorkflowStep, definition: WorkflowDefinition): String? {
        val ids = definition.steps.map { it.stepId }.toSet()
        val outside = step.condition?.stepIds()?.firstOrNull { it !in step.dependsOn }
        return when {
            !stepIdShape.matches(step.stepId) -> "'${step.stepId}' is not a valid step id"
            step.stepId.endsWith(CHECKPOINT_SUFFIX) -> "A step id may not end with $CHECKPOINT_SUFFIX"
            step.dependsOn.any { it !in ids } -> "Step '${step.stepId}' waits for a step that does not exist"
            step.stepId in step.dependsOn -> "Step '${step.stepId}' waits for itself"
            outside != null -> "Step '${step.stepId}' has a condition on '$outside', which it does not wait for"
            step.attempts !in 1..MAX_ATTEMPTS -> "Step '${step.stepId}' must try between 1 and $MAX_ATTEMPTS times"
            step.timeoutMillis <= 0 -> "Step '${step.stepId}' needs a positive time limit"
            else -> null
        }
    }

    private fun nodesOf(definition: WorkflowDefinition, step: WorkflowStep): List<PlanNode> {
        val node = PlanNode(
            nodeId = step.stepId,
            agentId = step.agentId,
            dependsOn = step.dependsOn + listOfNotNull(checkpointIdOf(step)),
            timeoutMillis = step.timeoutMillis,
            retry = RetryPolicy(maxAttempts = step.attempts),
            params = step.params,
            guard = step.condition,
        )
        return if (step.approvalCheckpoint) listOf(checkpointFor(definition, step), node) else listOf(node)
    }

    /** The checkpoint waits for the same steps as the guarded one, so the person is asked only when it can run. */
    private fun checkpointFor(definition: WorkflowDefinition, step: WorkflowStep) = PlanNode(
        nodeId = checkpointIdOf(step).orEmpty(),
        agentId = CHECKPOINT_AGENT_ID,
        dependsOn = step.dependsOn,
        timeoutMillis = CHECKPOINT_TIMEOUT_MILLIS,
        params = JsonObject(
            mapOf(
                "workflow" to JsonPrimitive(definition.name),
                "step" to JsonPrimitive(step.stepId),
                "agent" to JsonPrimitive(step.agentId),
            ),
        ),
        guard = step.condition,
    )

    private fun checkpointIdOf(step: WorkflowStep): String? =
        if (step.approvalCheckpoint) "${step.stepId}$CHECKPOINT_SUFFIX" else null

    private const val CHECKPOINT_SUFFIX = ".approval"
}

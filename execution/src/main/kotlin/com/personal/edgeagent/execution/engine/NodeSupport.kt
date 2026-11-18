package com.personal.edgeagent.execution.engine

import com.personal.edgeagent.domain.agent.AgentInput
import com.personal.edgeagent.domain.agent.NodeGuard
import com.personal.edgeagent.domain.agent.NodeResult
import com.personal.edgeagent.domain.agent.NodeStatus
import com.personal.edgeagent.domain.agent.PlanNode
import com.personal.edgeagent.domain.agent.PlanResult
import com.personal.edgeagent.domain.agent.PlanStatus
import com.personal.edgeagent.domain.agent.ToolEffects
import com.personal.edgeagent.domain.tools.ToolCall
import com.personal.edgeagent.domain.tools.ToolInvoker
import com.personal.edgeagent.domain.tools.ToolResult
import kotlinx.serialization.json.JsonObject
import java.util.concurrent.atomic.AtomicBoolean

/** Builds an agent's input from its own parameters and the structured outputs of its dependencies only. */
object NodeInputAssembler {
    fun assemble(node: PlanNode, outputs: Map<String, JsonObject>): AgentInput =
        AgentInput(node.nodeId, node.params, node.dependsOn.sorted().associateWith { outputs.getValue(it) })
}

/** Decides before a node starts whether its condition lets it run; the engine only asks, it never evaluates. */
object NodeGuards {
    private const val NOT_MET = "Its condition was not met"
    private const val NO_JUDGE = "The step has a condition but nothing can judge it"

    /** Null when the node may run; otherwise the result that stands in for it (skipped, or failed without a judge). */
    fun verdict(node: PlanNode, outputs: Map<String, JsonObject>, judge: NodeGuard?): NodeResult? {
        val condition = node.guard
        return when {
            condition == null -> null
            judge == null -> NodeResult(node.nodeId, NodeStatus.FAILED, message = NO_JUDGE)
            judge.allows(condition, outputs) -> null
            else -> NodeResult(node.nodeId, NodeStatus.SKIPPED, message = NOT_MET)
        }
    }
}

/** Checks an agent's output against what the plan said it would contain, before any dependent starts. */
object OutputSchemaChecker {
    /** Returns the problem, or null when every required key is present. */
    fun problem(node: PlanNode, output: JsonObject): String? {
        val missing = node.requiredOutputKeys.filter { it !in output }.sorted()
        return if (missing.isEmpty()) null else "Output of '${node.nodeId}' is missing: $missing"
    }
}

/** Turns the per-node results into one plan verdict. */
object ResultAggregator {
    fun aggregate(planId: String, results: Map<String, NodeResult>): PlanResult {
        val succeeded = results.values.count { it.status == NodeStatus.SUCCEEDED }
        val status = when (succeeded) {
            results.size -> PlanStatus.SUCCESS
            0 -> PlanStatus.FAILED
            else -> PlanStatus.PARTIAL_SUCCESS
        }
        return PlanResult(planId, status, results)
    }
}

/**
 * Wraps the real [ToolInvoker] for one node and remembers whether it attempted a tool that is not safe to repeat.
 * An attempt counts even if it failed, because a failed or timed-out call may still have had its effect: the engine
 * must not run such a node a second time (spec rule 15, never blindly retry uncertain actions).
 */
class RecordingToolInvoker(
    private val delegate: ToolInvoker,
    private val effects: ToolEffects,
    private val taskId: String,
) : ToolInvoker {
    private val attempted = AtomicBoolean(false)

    val attemptedUnsafeCall: Boolean get() = attempted.get()

    /**
     * The key is prefixed with the task, so the journal (which has no task column) can say after a restart which calls
     * a task made. The same call keeps the same key, so duplicate prevention is unchanged.
     */
    override suspend fun invoke(call: ToolCall): ToolResult {
        if (!effects.isIdempotent(call.toolName)) attempted.set(true)
        return delegate.invoke(call.copy(idempotencyKey = journalKey(taskId, call.idempotencyKey)))
    }

    companion object {
        fun journalKey(taskId: String, key: String) = "$taskId$KEY_SEPARATOR$key"

        const val KEY_SEPARATOR = "|"
    }
}

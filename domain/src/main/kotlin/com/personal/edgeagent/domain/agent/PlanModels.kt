package com.personal.edgeagent.domain.agent

import com.personal.edgeagent.core.common.RetryPolicy
import com.personal.edgeagent.domain.Capability
import kotlinx.serialization.json.JsonObject

/** One step of a plan: which agent runs, after which other steps, and with what limits. */
data class PlanNode(
    val nodeId: String,
    val agentId: String,
    val dependsOn: Set<String> = emptySet(),
    /**
     * Steps this one waits for but does not need: it starts once they have finished, whatever their outcome, and
     * receives none of their output. For work that must take turns on one shared thing (one Messages screen) where a
     * failure of one turn should not cancel the others.
     */
    val runsAfter: Set<String> = emptySet(),
    val priority: Int = 0,
    val timeoutMillis: Long = DEFAULT_NODE_TIMEOUT_MILLIS,
    val retry: RetryPolicy = RetryPolicy.None,
    /** Device features this step needs; a plan that needs one that is unavailable never starts. */
    val requiredCapabilities: Set<Capability> = emptySet(),
    /** The keys the agent's output must contain; a minimal output contract checked before dependents start. */
    val requiredOutputKeys: Set<String> = emptySet(),
    val params: JsonObject = JsonObject(emptyMap()),
    /** When set and false at the moment the node would start, the node is skipped. */
    val guard: StepCondition? = null,
) {
    companion object {
        const val DEFAULT_NODE_TIMEOUT_MILLIS = 30_000L
    }
}

data class ExecutionLimits(
    val maxConcurrentAgents: Int = 4,
    val maxDelegationDepth: Int = 3,
    val maxNodes: Int = 32,
    val planTimeoutMillis: Long = 300_000L,
)

/** Parallel, chained and hybrid runs are all this one shape; only the edges differ. */
data class ExecutionPlan(
    val id: String,
    val nodes: List<PlanNode>,
    val limits: ExecutionLimits = ExecutionLimits(),
)

enum class NodeStatus { PENDING, RUNNING, SUCCEEDED, FAILED, SKIPPED, CANCELLED, TIMED_OUT }

fun NodeStatus.isFinished(): Boolean = this != NodeStatus.PENDING && this != NodeStatus.RUNNING

/** What happened to one node. [output] is only set when it succeeded. */
data class NodeResult(
    val nodeId: String,
    val status: NodeStatus,
    val output: JsonObject? = null,
    val message: String? = null,
    val attempts: Int = 0,
)

enum class PlanStatus { SUCCESS, PARTIAL_SUCCESS, FAILED, INVALID, CANCELLED, TIMED_OUT }

data class PlanResult(
    val planId: String,
    val status: PlanStatus,
    val nodes: Map<String, NodeResult>,
    val message: String? = null,
)

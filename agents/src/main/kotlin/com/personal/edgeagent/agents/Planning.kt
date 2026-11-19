package com.personal.edgeagent.agents

import com.personal.edgeagent.core.common.IdGenerator
import com.personal.edgeagent.core.common.RetryPolicy
import com.personal.edgeagent.domain.agent.AgentDescriptor
import com.personal.edgeagent.domain.agent.AgentSetting
import com.personal.edgeagent.domain.agent.CapabilityGate
import com.personal.edgeagent.domain.agent.ExecutionPlan
import com.personal.edgeagent.domain.agent.PlanNode
import com.personal.edgeagent.domain.agent.PlanSource
import kotlinx.serialization.json.JsonObject

/** What a planner made of a request. A planner never runs anything. */
sealed interface PlanOutcome {
    data class Planned(val plan: ExecutionPlan, val source: PlanSource) : PlanOutcome
    data class NotUnderstood(val reason: String) : PlanOutcome

    /** The request needed a model and no local model can answer. Nothing else is tried. */
    data class ModelUnavailable(val reason: String) : PlanOutcome
}

/** Turns a request into a plan. Implementations differ in how: fixed templates first, a model only as a fallback. */
fun interface TaskPlanner {
    suspend fun plan(request: String, agents: List<AgentSetting>): PlanOutcome
}

/** Which agents a planner may use: switched on, and with the device features they need available right now. */
class AgentSelector(private val gate: CapabilityGate) {
    fun usable(agents: List<AgentSetting>): List<AgentSetting> = agents.filter { setting ->
        setting.config.enabled && setting.descriptor.requiredCapabilities.all(gate::isAvailable)
    }
}

/** How long a node may run and whether it may be repeated. Repeating never applies to anything that acts. */
data class NodePolicy(val retry: RetryPolicy, val timeoutMillis: Long)

/**
 * One place that decides retries and timeouts. Model-only work may be repeated once; a node that acts on the phone
 * is never retried blindly (the engine independently refuses to repeat a node whose tool call may have had an
 * effect); a node that waits for the person gets the time it needs.
 */
class FailurePolicy {
    private val modelRetry = RetryPolicy(maxAttempts = 2, initialDelayMillis = RETRY_DELAY)

    fun forAgent(descriptor: AgentDescriptor, waitsForPerson: Boolean = false): NodePolicy = when {
        waitsForPerson -> NodePolicy(RetryPolicy.None, PERSON_WAIT_MILLIS)
        descriptor.usesInference -> NodePolicy(modelRetry, MODEL_MILLIS)
        else -> NodePolicy(RetryPolicy.None, TOOL_MILLIS)
    }

    companion object {
        const val TOOL_MILLIS = 30_000L
        const val MODEL_MILLIS = 150_000L
        const val PERSON_WAIT_MILLIS = 150_000L
        private const val RETRY_DELAY = 200L
    }
}

/** Builds plan nodes with the descriptor's capabilities, a minimal output contract and the failure policy applied. */
class PlanBuilder(private val ids: IdGenerator, private val failures: FailurePolicy = FailurePolicy()) {
    fun node(
        nodeId: String,
        descriptor: AgentDescriptor,
        params: JsonObject,
        dependsOn: Set<String> = emptySet(),
        waitsForPerson: Boolean = false,
        runsAfter: Set<String> = emptySet(),
    ): PlanNode {
        val policy = failures.forAgent(descriptor, waitsForPerson)
        return PlanNode(
            nodeId = nodeId,
            agentId = descriptor.id,
            dependsOn = dependsOn,
            runsAfter = runsAfter,
            retry = policy.retry,
            timeoutMillis = policy.timeoutMillis,
            requiredCapabilities = descriptor.requiredCapabilities,
            requiredOutputKeys = setOf("summary"),
            params = params,
        )
    }

    fun plan(nodes: List<PlanNode>): ExecutionPlan = ExecutionPlan(ids.newId(), nodes)
}

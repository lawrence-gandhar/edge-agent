package com.personal.edgeagent.domain.agent

import com.personal.edgeagent.domain.Capability
import com.personal.edgeagent.domain.state.AgentTask
import com.personal.edgeagent.domain.state.SharedStateAccess
import com.personal.edgeagent.domain.tools.ToolInvoker
import kotlinx.serialization.json.JsonObject

/** What an agent is given: its own parameters and the structured outputs of the nodes it depends on, nothing else. */
data class AgentInput(
    val nodeId: String,
    val params: JsonObject,
    val upstream: Map<String, JsonObject>,
)

/** The agent's whole world: its task, its scoped shared state, and the one way to run a tool. */
data class AgentRunContext(
    val task: AgentTask,
    val state: SharedStateAccess,
    val tools: ToolInvoker,
    /** How deep in a delegation chain this run is (0 for the top-level plan). */
    val depth: Int,
)

sealed interface AgentOutcome {
    data class Success(val output: JsonObject) : AgentOutcome

    /** [retryable] is only a hint; the engine still refuses to retry after a tool call that may have had an effect. */
    data class Failure(val message: String, val retryable: Boolean = false) : AgentOutcome

    /** The agent hands part of its work to other agents as a sub-plan. */
    data class Delegate(val subPlan: ExecutionPlan) : AgentOutcome
}

interface Agent {
    val id: String
    suspend fun run(input: AgentInput, context: AgentRunContext): AgentOutcome
}

/** Looks agents up by id. A plan naming an id that is not here is invalid and never starts. */
interface AgentCatalog {
    fun find(agentId: String): Agent?
}

/** Whether a device feature is usable right now; the engine checks it before any node starts. */
fun interface CapabilityGate {
    fun isAvailable(capability: Capability): Boolean
}

/** Which tools are safe to repeat. Anything unknown counts as not safe (docs/PARALLEL_EXECUTION.md section 3). */
fun interface ToolEffects {
    fun isIdempotent(toolName: String): Boolean
}

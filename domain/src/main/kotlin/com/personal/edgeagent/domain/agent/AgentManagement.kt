package com.personal.edgeagent.domain.agent

import com.personal.edgeagent.domain.Capability
import kotlinx.coroutines.flow.Flow

/** What a specialist agent is: fixed in code, never edited by the user. */
data class AgentDescriptor(
    val id: String,
    val displayName: String,
    val purpose: String,
    val requiredCapabilities: Set<Capability>,
    /** The most tools this agent can ever be given. A setting can only narrow this set. */
    val allowedTools: Set<String>,
    val usesInference: Boolean,
    val defaultPrompt: String,
    val enabledByDefault: Boolean = true,
)

/** What the person may change about one agent (Agent Management screen). */
data class AgentConfig(
    val agentId: String,
    val enabled: Boolean,
    val promptOverride: String? = null,
    /** Null means "everything the descriptor allows"; otherwise a subset of it. */
    val toolNames: Set<String>? = null,
    val maxConcurrency: Int = 1,
    /** Null means the default runtime adapter. */
    val adapterId: String? = null,
)

/** The descriptor and the person's settings, merged. [tools] is never wider than the descriptor's. */
data class AgentSetting(val descriptor: AgentDescriptor, val config: AgentConfig) {
    val tools: Set<String> get() = config.toolNames?.intersect(descriptor.allowedTools) ?: descriptor.allowedTools
    val prompt: String get() = config.promptOverride?.takeIf { it.isNotBlank() } ?: descriptor.defaultPrompt
}

/** Where settings are kept. */
interface AgentConfigStore {
    fun observeAll(): Flow<List<AgentConfig>>
    suspend fun save(config: AgentConfig)
}

/** One selectable agent runtime (native, ADK, Koog) and whether it can be used right now. */
data class AdapterInfo(val id: String, val label: String, val usable: Boolean, val note: String)

/** What the Agent Management screen uses. */
interface AgentManagement {
    val agents: Flow<List<AgentSetting>>
    val adapters: List<AdapterInfo>
    suspend fun setEnabled(agentId: String, enabled: Boolean)
    suspend fun setPrompt(agentId: String, prompt: String?)
    suspend fun setTools(agentId: String, toolNames: Set<String>?)
    suspend fun setConcurrency(agentId: String, maxConcurrency: Int)
    suspend fun setAdapter(agentId: String, adapterId: String?)
}

enum class PlanSource { RULE, MODEL, NONE }

enum class SupervisorStatus { COMPLETED, PARTIAL, FAILED, NOT_UNDERSTOOD, MODEL_UNAVAILABLE, INVALID_PLAN, CANCELLED }

/** One step as the person sees it after a request. */
data class StepReport(val nodeId: String, val agentName: String, val status: NodeStatus, val summary: String)

data class SupervisorReport(
    val request: String,
    val source: PlanSource,
    val status: SupervisorStatus,
    val answer: String,
    val steps: List<StepReport>,
    val waitedForApproval: Boolean,
)

/** Turns a sentence into a plan, runs it on the engine and reports the outcome. It never calls a tool itself. */
interface AgentSupervisor {
    suspend fun handle(request: String): SupervisorReport
}

package com.personal.edgeagent.ai.runtime

import com.personal.edgeagent.domain.tools.ToolInvoker

/** One agent turn: a system prompt, the user's message and the tools the agent may offer the model. */
data class AgentTurn(
    val requestId: String,
    val agentId: String,
    val systemPrompt: String,
    val userMessage: String,
    val tools: List<ModelTool>,
    val priority: InferencePriority = InferencePriority.INTERACTIVE,
    /** The most tool calls the turn may execute. A call beyond it is not run, whatever the framework. */
    val maxToolCalls: Int = DEFAULT_MAX_TOOL_CALLS,
) {
    companion object {
        const val DEFAULT_MAX_TOOL_CALLS = 5
    }
}

/**
 * The part of an agent that talks to a model and handles tool calls. Frameworks (ADK, Koog) plug in here and nowhere
 * else: they decide how a turn is orchestrated, but every model call goes through the one shared runtime and every
 * tool call through the [ToolInvoker] it is given, so the security pipeline is the same whichever adapter runs.
 */
interface AgentRuntimeAdapter {
    val id: String
    val label: String
    suspend fun runTurn(turn: AgentTurn, invoker: ToolInvoker): LoopResult
}

/** Turns tool names into the descriptions a model sees. The app provides it from the registry. */
fun interface ToolDescriber {
    fun describe(toolNames: Set<String>): List<ModelTool>
}

/** The reference adapter: the controlled prompt-based loop from Phase 6, no framework. */
class NativeRuntimeAdapter(
    private val generator: InferenceGenerator,
    private val codec: PromptToolCallingCodec = PromptToolCallingCodec(),
) : AgentRuntimeAdapter {
    override val id: String = ID
    override val label: String = "Native loop"

    override suspend fun runTurn(turn: AgentTurn, invoker: ToolInvoker): LoopResult =
        ToolCallLoop(generator, codec, invoker, maxExecutedCalls = turn.maxToolCalls).run(turn.toRequest())

    companion object {
        const val ID = "native"
    }
}

internal fun AgentTurn.toRequest(): InferenceRequest = InferenceRequest(
    requestId = requestId,
    agentId = agentId,
    priority = priority,
    systemPrompt = systemPrompt,
    messages = listOf(ChatTurn(ChatRole.USER, userMessage)),
    tools = tools,
)

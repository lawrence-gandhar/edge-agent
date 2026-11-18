package com.personal.edgeagent.ai.koog

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.prompt.executor.llms.MultiLLMPromptExecutor
import ai.koog.prompt.llm.LLMCapability
import ai.koog.prompt.llm.LLModel
import com.personal.edgeagent.ai.runtime.AgentRuntimeAdapter
import com.personal.edgeagent.ai.runtime.AgentTurn
import com.personal.edgeagent.ai.runtime.InferenceGenerator
import com.personal.edgeagent.ai.runtime.LoopResult
import com.personal.edgeagent.ai.runtime.PromptToolCallingCodec
import com.personal.edgeagent.ai.runtime.limitText
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.suspendRunCatching
import com.personal.edgeagent.domain.tools.ToolInvoker

/** Koog counts every node it runs (ask, run the tool, report back), so a round of tool use costs several steps. */
private const val STEPS_PER_ROUND = 5
private const val CONTEXT_TOKENS = 4_096L

/**
 * Runs an agent turn with JetBrains Koog. Koog's `AIAgent` orchestrates the turn; the model behind it is the app's own
 * [GatewayClient] and the tools behind it are [InvokerTool]s over the turn's invoker, so the framework changes how a
 * turn is driven, never which model runs, which scheduler limits it or which pipeline guards a tool.
 */
class KoogRuntimeAdapter(
    private val generator: InferenceGenerator,
    private val codec: PromptToolCallingCodec = PromptToolCallingCodec(),
) : AgentRuntimeAdapter {
    override val id: String = ID
    override val label: String = "JetBrains Koog"

    override suspend fun runTurn(turn: AgentTurn, invoker: ToolInvoker): LoopResult {
        val record = KoogRecord(turn.requestId, turn.maxToolCalls)
        val client = GatewayClient(
            generator, codec, KoogTurn(turn.requestId, turn.agentId, turn.systemPrompt, turn.tools, turn.priority),
            waiting = { record.waitingFor.get() != null },
        )
        return when (val outcome = suspendRunCatching { drive(turn, client, invoker, record) }) {
            is AppResult.Success -> resultOf(outcome.value, client, record)
            is AppResult.Failure -> failed(outcome, record)
        }
    }

    private suspend fun drive(
        turn: AgentTurn,
        client: GatewayClient,
        invoker: ToolInvoker,
        record: KoogRecord,
    ): String {
        val registry = ToolRegistry.builder().tools(turn.tools.map { InvokerTool(it, invoker, record) }).build()
        val model = LLModel(EDGE_PROVIDER, "edge-local", listOf(LLMCapability.Tools), CONTEXT_TOKENS)
        val agent = AIAgent.builder()
            .promptExecutor(MultiLLMPromptExecutor(client))
            .llmModel(model)
            .systemPrompt(turn.systemPrompt)
            .toolRegistry(registry)
            .maxIterations((turn.maxToolCalls + 2) * STEPS_PER_ROUND)
            .build()
        return try {
            agent.run(turn.userMessage)
        } finally {
            agent.close()
        }
    }

    /** A model that keeps asking past the limit ends Koog's own step budget; that is the limit, not a failure. */
    private fun failed(outcome: AppResult.Failure, record: KoogRecord): LoopResult =
        if (record.limitHit.get()) {
            LoopResult.Stopped(limitText(record.maxCalls), record.executed.toList())
        } else {
            LoopResult.Failed(outcome.error, record.executed.toList())
        }

    private fun resultOf(text: String, client: GatewayClient, record: KoogRecord): LoopResult {
        val executed = record.executed.toList()
        val problem = client.problem.get()
        val waiting = record.waitingFor.get()
        return when {
            problem is ClientProblem.Unavailable -> LoopResult.Unavailable(problem.reason, executed)
            problem is ClientProblem.Failed -> LoopResult.Failed(problem.result.error, executed)
            problem is ClientProblem.Unusable ->
                LoopResult.Stopped("The model's tool call was unusable: ${problem.reason}", executed)
            waiting != null -> LoopResult.AwaitingApproval(waiting, executed)
            record.limitHit.get() -> LoopResult.Stopped(limitText(record.maxCalls), executed)
            text.isBlank() -> LoopResult.Stopped("The model kept calling tools without answering", executed)
            else -> LoopResult.Answer(text, executed)
        }
    }

    companion object {
        const val ID = "koog"
    }
}

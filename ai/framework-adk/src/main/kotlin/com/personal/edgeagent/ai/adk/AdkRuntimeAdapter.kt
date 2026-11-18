package com.personal.edgeagent.ai.adk

import com.google.adk.kt.agents.LlmAgent
import com.google.adk.kt.events.Event
import com.google.adk.kt.runners.InMemoryRunner
import com.google.adk.kt.sessions.SessionKey
import com.google.adk.kt.types.Content
import com.google.adk.kt.types.Part
import com.personal.edgeagent.ai.runtime.AgentRuntimeAdapter
import com.personal.edgeagent.ai.runtime.AgentTurn
import com.personal.edgeagent.ai.runtime.InferenceGenerator
import com.personal.edgeagent.ai.runtime.LoopResult
import com.personal.edgeagent.ai.runtime.PromptToolCallingCodec
import com.personal.edgeagent.ai.runtime.limitText
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.suspendRunCatching
import com.personal.edgeagent.domain.tools.ToolInvoker
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.lastOrNull
import kotlinx.coroutines.flow.filter

private const val USER_ID = "edge-user"
/** Model calls ADK may make beyond the tool calls: the final answer and one for a refused call. */
private const val FINAL_ANSWER_AND_SLACK = 2

/**
 * Runs an agent turn with Google's ADK for Kotlin. ADK's `LlmAgent` and `InMemoryRunner` orchestrate the turn; the
 * model behind it is the app's own [GatewayModel] and the tools behind it are [InvokerTool]s over the turn's invoker.
 * So the framework changes how a turn is driven, never which model runs, which scheduler limits it or which pipeline
 * guards a tool.
 */
class AdkRuntimeAdapter(
    private val generator: InferenceGenerator,
    private val codec: PromptToolCallingCodec = PromptToolCallingCodec(),
) : AgentRuntimeAdapter {
    override val id: String = ID
    override val label: String = "Google ADK"

    override suspend fun runTurn(turn: AgentTurn, invoker: ToolInvoker): LoopResult {
        val record = TurnRecord(turn.requestId, turn.maxToolCalls)
        val gateway = GatewayModel(
            generator, codec, GatewayTurn(turn.requestId, turn.agentId, turn.systemPrompt, turn.tools, turn.priority),
            waiting = { record.waitingFor.get() != null },
        )
        val outcome = suspendRunCatching { drive(turn, gateway, invoker, record) }
        return when (outcome) {
            is AppResult.Success -> resultOf(outcome.value, gateway, record)
            is AppResult.Failure -> LoopResult.Failed(outcome.error, record.executed.toList())
        }
    }

    private suspend fun drive(
        turn: AgentTurn,
        gateway: GatewayModel,
        invoker: ToolInvoker,
        record: TurnRecord,
    ): String {
        val tools = turn.tools.map { InvokerTool(it, invoker, record) }
        val agent = LlmAgent.builder().name(turn.agentId).model(gateway).tools(tools)
            .maxSteps(turn.maxToolCalls + FINAL_ANSWER_AND_SLACK).build()
        val runner = InMemoryRunner(agent)
        val session = runner.sessionService.createSession(SessionKey(runner.appName, USER_ID, turn.requestId))
        val message = Content("user", listOf(Part(text = turn.userMessage)))
        val events: Flow<Event> = runner.runAsync(USER_ID, requireNotNull(session.key.id), newMessage = message)
        return events.filter { it.isFinalResponse }.lastOrNull()?.content?.text().orEmpty()
    }

    private fun resultOf(text: String, gateway: GatewayModel, record: TurnRecord): LoopResult {
        val executed = record.executed.toList()
        val problem = gateway.problem.get()
        val waiting = record.waitingFor.get()
        return when {
            problem is ModelProblem.Unavailable -> LoopResult.Unavailable(problem.reason, executed)
            problem is ModelProblem.Failed -> LoopResult.Failed(problem.result.error, executed)
            problem is ModelProblem.Unusable ->
                LoopResult.Stopped("The model's tool call was unusable: ${problem.reason}", executed)
            waiting != null -> LoopResult.AwaitingApproval(waiting, executed)
            record.limitHit.get() -> LoopResult.Stopped(limitText(record.maxCalls), executed)
            text.isBlank() -> LoopResult.Stopped("The model kept calling tools without answering", executed)
            else -> LoopResult.Answer(text, executed)
        }
    }

    companion object {
        const val ID = "adk"
    }
}

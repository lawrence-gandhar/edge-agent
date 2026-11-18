package com.personal.edgeagent.ai.runtime

import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.domain.security.ApprovalId
import com.personal.edgeagent.domain.tools.ToolCall
import com.personal.edgeagent.domain.tools.ToolInvoker
import com.personal.edgeagent.domain.tools.ToolResult
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

/** Where requests go to be answered: the router, the context fitter, the scheduler and the provider behind one call. */
fun interface InferenceGenerator {
    suspend fun generate(request: InferenceRequest): InferenceResult
}

/** One tool call the model proposed and what the security pipeline did with it (for the screen and the audit). */
data class ExecutedCall(
    val name: String,
    val arguments: JsonObject,
    val outcome: String,
    /** The call's idempotency key, so a call that waited for approval can be retried as the same call. */
    val idempotencyKey: String = "",
)

sealed interface LoopResult {
    val executed: List<ExecutedCall>

    data class Answer(val text: String, override val executed: List<ExecutedCall>) : LoopResult

    /** A proposed call needs a human decision. The loop stops; nothing is executed until the person approves. */
    data class AwaitingApproval(val requestId: ApprovalId, override val executed: List<ExecutedCall>) : LoopResult
    data class Stopped(val reason: String, override val executed: List<ExecutedCall>) : LoopResult
    data class Unavailable(val reason: String, override val executed: List<ExecutedCall>) : LoopResult
    data class Failed(val error: AppError, override val executed: List<ExecutedCall>) : LoopResult
}

private data class Reaction(val round: Int, val mayRepair: Boolean)

private sealed interface Asked {
    data class Said(val text: String) : Asked
    data class Ended(val step: Step.Done) : Asked
}

private sealed interface Step {
    data class Done(val result: LoopResult) : Step
    data class Continue(val request: InferenceRequest) : Step
}

/**
 * The controlled loop: ask the model, and when it proposes a tool call, run it through [ToolInvoker] (the one
 * security pipeline: validation, permissions, risk, policy, approval, audit) and tell the model the outcome. The loop
 * never runs a tool any other way, and it never decides that a call is allowed.
 */
class ToolCallLoop(
    private val generator: InferenceGenerator,
    private val codec: PromptToolCallingCodec,
    private val invoker: ToolInvoker,
    private val maxToolRounds: Int = DEFAULT_MAX_TOOL_ROUNDS,
    /** No more than this many calls are ever executed; a further proposal ends the loop and is not run. */
    private val maxExecutedCalls: Int = Int.MAX_VALUE,
) {
    suspend fun run(request: InferenceRequest): LoopResult {
        val executed = mutableListOf<ExecutedCall>()
        var current = request.copy(systemPrompt = withToolInstructions(request))
        repeat(maxToolRounds + 1) { round ->
            when (val step = step(current, round, executed)) {
                is Step.Done -> return step.result
                is Step.Continue -> current = step.request
            }
        }
        return LoopResult.Stopped("The model kept calling tools after $maxToolRounds rounds", executed)
    }

    private fun withToolInstructions(request: InferenceRequest): String =
        listOf(request.systemPrompt, codec.describe(request.tools)).filter { it.isNotBlank() }.joinToString("\n\n")

    private suspend fun step(request: InferenceRequest, round: Int, executed: MutableList<ExecutedCall>): Step =
        when (val asked = ask(request, executed)) {
            is Asked.Ended -> asked.step
            is Asked.Said -> react(request, asked.text, Reaction(round, mayRepair = true), executed)
        }

    /** One model call: what the model said, or the step that ends the loop because it could not answer. */
    private suspend fun ask(request: InferenceRequest, executed: List<ExecutedCall>): Asked =
        when (val result = generator.generate(request)) {
            is InferenceResult.Text -> Asked.Said(result.text)
            is InferenceResult.Unavailable -> Asked.Ended(Step.Done(LoopResult.Unavailable(result.reason, executed)))
            is InferenceResult.Failed -> Asked.Ended(Step.Done(LoopResult.Failed(result.error, executed)))
        }

    private suspend fun react(
        request: InferenceRequest,
        text: String,
        reaction: Reaction,
        executed: MutableList<ExecutedCall>,
    ): Step = when (val parsed = codec.parse(text, request.tools)) {
        is CodecResult.Reply -> Step.Done(LoopResult.Answer(parsed.text, executed))
        is CodecResult.Call -> runCall(request, text, parsed.request, reaction.round, executed)
        is CodecResult.Malformed -> if (reaction.mayRepair) {
            repair(request, text, parsed, reaction.round, executed)
        } else {
            Step.Done(LoopResult.Stopped("The model's tool call was unusable: ${parsed.reason}", executed))
        }
    }

    /** One repair attempt: the model is told what was wrong. A second bad reply ends the loop. */
    private suspend fun repair(
        request: InferenceRequest,
        badReply: String,
        problem: CodecResult.Malformed,
        round: Int,
        executed: MutableList<ExecutedCall>,
    ): Step {
        val fix = ChatTurn(ChatRole.USER, codec.repairPrompt(problem.reason))
        val retry = request.withTurns(ChatTurn(ChatRole.MODEL, badReply), fix)
        return when (val asked = ask(retry, executed)) {
            is Asked.Ended -> asked.step
            is Asked.Said -> react(retry, asked.text, Reaction(round, mayRepair = false), executed)
        }
    }

    private suspend fun runCall(
        request: InferenceRequest,
        modelText: String,
        proposed: ToolCallRequest,
        round: Int,
        executed: MutableList<ExecutedCall>,
    ): Step = if (executed.size >= maxExecutedCalls) {
        Step.Done(LoopResult.Stopped(limitText(maxExecutedCalls), executed))
    } else {
        execute(request, modelText, proposed, round, executed)
    }

    private suspend fun execute(
        request: InferenceRequest,
        modelText: String,
        proposed: ToolCallRequest,
        round: Int,
        executed: MutableList<ExecutedCall>,
    ): Step {
        val call = ToolCall(proposed.name, proposed.arguments.toArguments(), "${request.requestId}-call-$round")
        val result = invoker.invoke(call)
        executed += ExecutedCall(proposed.name, proposed.arguments, outcomeText(result), call.idempotencyKey)
        if (result is ToolResult.AwaitingApproval) {
            return Step.Done(LoopResult.AwaitingApproval(result.requestId, executed))
        }
        val report = "Tool ${proposed.name} result: ${outcomeText(result)}"
        return Step.Continue(request.withTurns(ChatTurn(ChatRole.MODEL, modelText), ChatTurn(ChatRole.TOOL, report)))
    }

    private fun InferenceRequest.withTurns(vararg turns: ChatTurn) = copy(messages = messages + turns)

    companion object {
        const val DEFAULT_MAX_TOOL_ROUNDS = 4
    }
}

/** The arguments as plain values for the validator, which does the strict type checking. */
fun JsonObject.toArguments(): Map<String, Any?> = mapValues { (_, value) -> plainValue(value) }

private fun plainValue(element: JsonElement): Any? = when {
    element is JsonNull -> null
    element is JsonPrimitive -> primitiveValue(element)
    else -> element.toString()
}

private fun primitiveValue(primitive: JsonPrimitive): Any? = when {
    primitive.isString -> primitive.content
    else -> primitive.booleanOrNull ?: primitive.longOrNull ?: primitive.doubleOrNull ?: primitive.content
}

/** One line saying what became of a tool call, in the words the model and the screens are given. */
fun outcomeText(result: ToolResult): String = when (result) {
    is ToolResult.Success -> "success ${result.data}"
    is ToolResult.Failure -> "failed (${result.code}): ${result.message}"
    is ToolResult.Denied -> "denied: ${result.reason}"
    is ToolResult.AwaitingApproval -> "waiting for the person to approve"
}

/** What a loop says when the model asks for more calls than the turn allows. */
fun limitText(maxCalls: Int): String = "The model asked for more than $maxCalls action(s)"

package com.personal.edgeagent.agents

import com.personal.edgeagent.ai.runtime.ExecutedCall
import com.personal.edgeagent.ai.runtime.LoopResult
import com.personal.edgeagent.domain.agent.AgentInput
import com.personal.edgeagent.domain.agent.AgentOutcome
import com.personal.edgeagent.domain.agent.text
import com.personal.edgeagent.domain.agent.textOrNull
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

private val ACTION_TOOLS = setOf("ui.click", "ui.input", "ui.global_action")
private const val MAX_SCREEN_CHARS = 3_000
private const val ONE_ACTION = 1
private const val TAP_ATTEMPTS = 20
private const val TAP_WAIT_MILLIS = 2_000L
private const val SCROLL_AFTER = 2
private const val NOT_THERE_YET = "No matching element"

/**
 * What the model is shown of a screen: the labels of its controls, one per line, with their ids. The full tree of a
 * busy screen is several thousand tokens and does not fit a small model's window; labels are what `ui.click` matches
 * on anyway. Pure, so the limit is a plain unit test.
 */
internal object ScreenDigest {
    fun of(screen: JsonElement): String {
        val nodes = ((screen as? JsonObject)?.get("n") as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        val lines = nodes.mapNotNull(::line).distinct().joinToString("\n")
        return lines.ifBlank { screen.toString() }.take(MAX_SCREEN_CHARS)
    }

    private fun line(node: JsonObject): String? {
        val label = node.textOrNull("t") ?: node.textOrNull("d") ?: return null
        return node.textOrNull("id")?.let { "$label ($it)" } ?: label
    }
}

/**
 * Reads the screen, then lets the model pick one control. The screen text is untrusted data. The model's pick is a
 * proposal that goes through the same security pipeline as any call (validation, risk, policy, approval), and a
 * proposal that needs approval waits for the person here.
 */
class AndroidAutomationAgent(kit: SpecialistKit) : Specialist(kit, AgentDescriptors.automation) {
    override suspend fun execute(input: AgentInput, run: SpecialistRun): AgentOutcome =
        input.params.textOrNull("click")?.let { tap(it, input.params, run) }
            ?: input.params.textOrNull("goal")?.let { act(it, run) }
            ?: AgentOutcome.Failure("There is no goal for the screen", retryable = false)

    /**
     * A fixed tap, no model: the plan names the control. The app that was just opened needs a moment to draw, so a
     * control that is not there yet is looked for again. Only "not found" repeats; a refusal or a decline ends it.
     */
    private suspend fun tap(label: String, params: JsonObject, run: SpecialistRun): AgentOutcome {
        val first = params.text("first", "false") == "true"
        val avoid = params.textOrNull("avoid")
        val wholeWord = params.text("wholeWord", "false") == "true"
        var result: AgentOutcome = AgentOutcome.Failure("Could not tap '$label'", retryable = false)
        repeat(TAP_ATTEMPTS) { attempt ->
            delay(TAP_WAIT_MILLIS)
            val arguments = mapOf("query" to label, "first" to first, "avoid" to avoid, "wholeWord" to wholeWord)
            val outcome = run.callTool("ui.click", arguments)
            result = when (outcome) {
                is ToolOutcome.Done -> AgentOutcome.Success(tapped(label, outcome))
                is ToolOutcome.Refused -> outcome.asFailure()
            }
            if (outcome !is ToolOutcome.Refused || !outcome.message.startsWith(NOT_THERE_YET)) return result
            // A list longer than the screen (a big ad above the first video): after a few looks, scroll down.
            if (first && attempt >= SCROLL_AFTER) run.callTool("ui.global_action", mapOf("action" to "scroll_forward"))
        }
        return result
    }

    private fun tapped(label: String, outcome: ToolOutcome.Done): JsonObject = buildJsonObject {
        put("performed", JsonArray(listOf(JsonPrimitive("ui.click"))))
        put("summary", "Tapped '$label'")
        outcome.approval?.let { put("approval", it) }
    }

    private suspend fun act(goal: String, run: SpecialistRun): AgentOutcome {
        val screen = when (val read = run.callTool("screen.read", emptyMap())) {
            is ToolOutcome.Done -> ScreenDigest.of(read.data)
            is ToolOutcome.Refused -> return read.asFailure()
        }
        val prompt = "Goal: $goal\nChoose at most one action on this screen.\n${UntrustedData.wrap(screen)}"
        return when (val result = kit.modelTurn(run, prompt, ACTION_TOOLS, maxToolCalls = ONE_ACTION)) {
            is LoopResult.Answer -> AgentOutcome.Success(outputOf(result.executed, result.text))
            is LoopResult.AwaitingApproval -> finishApproved(run, result)
            is LoopResult.Stopped -> stoppedAtTheLimit(result)
            else -> result.failure()
        }
    }

    /** One action per step: when the model asks for more the step ends, having done the one it was allowed. */
    private fun stoppedAtTheLimit(result: LoopResult.Stopped): AgentOutcome =
        if (result.executed.isEmpty()) {
            result.failure()
        } else {
            AgentOutcome.Success(outputOf(result.executed, "Did one action and stopped; the step allows one."))
        }

    private suspend fun finishApproved(run: SpecialistRun, waiting: LoopResult.AwaitingApproval): AgentOutcome =
        when (val outcome = run.finish(waiting.executed.last(), waiting.requestId)) {
            is ToolOutcome.Done -> AgentOutcome.Success(outputOf(waiting.executed, "Done after you approved it."))
            is ToolOutcome.Refused -> outcome.asFailure()
        }

    private fun outputOf(executed: List<ExecutedCall>, answer: String): JsonObject = buildJsonObject {
        put("performed", JsonArray(executed.map { JsonPrimitive(it.name) }))
        put("summary", if (executed.isEmpty()) "No action taken: ${answer.trim()}" else answer.trim())
    }
}

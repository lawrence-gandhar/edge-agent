package com.personal.edgeagent.agents

import com.personal.edgeagent.ai.runtime.ChatRole
import com.personal.edgeagent.ai.runtime.ChatTurn
import com.personal.edgeagent.ai.runtime.InferenceGenerator
import com.personal.edgeagent.ai.runtime.InferencePriority
import com.personal.edgeagent.ai.runtime.InferenceRequest
import com.personal.edgeagent.ai.runtime.InferenceResult
import com.personal.edgeagent.core.common.AppJson
import com.personal.edgeagent.core.common.IdGenerator
import com.personal.edgeagent.domain.agent.AgentSetting
import com.personal.edgeagent.domain.agent.PlanNode
import com.personal.edgeagent.domain.agent.PlanSource
import com.personal.edgeagent.domain.models.ModelReadiness
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

private const val MAX_PLAN_NODES = 6
private const val PLAN_TOKENS = 400
private const val SNIPPET = 160
private val NODE_ID = Regex("[a-z0-9_]{1,24}")

/** Why a model's plan was refused; the message is what the person is told. */
private class PlanProblem(message: String) : Exception(message)

private fun <T> T?.orProblem(reason: String): T = this ?: throw PlanProblem(reason)

private fun JsonElement?.text(): String? = (this as? JsonPrimitive)?.contentOrNull

/**
 * Reads a model's plan strictly: a JSON object with a node list, known agents only, plain-value parameters only, no
 * more than [MAX_PLAN_NODES] steps. Anything else is rejected with a reason; the DAG validator then checks the shape.
 */
internal class PlanParser(private val builder: PlanBuilder) {
    fun parse(reply: String, usable: List<AgentSetting>): PlanOutcome = try {
        PlanOutcome.Planned(builder.plan(nodesOf(reply, usable)), PlanSource.MODEL)
    } catch (problem: PlanProblem) {
        PlanOutcome.NotUnderstood(problem.message.orEmpty())
    }

    private fun nodesOf(reply: String, usable: List<AgentSetting>): List<PlanNode> {
        val root = rootOf(reply).orProblem("The model's plan was not valid JSON: ${reply.trim().take(SNIPPET)}")
        val items = (root["nodes"] as? JsonArray).orProblem("The plan has no node list")
        if (items.isEmpty() || items.size > MAX_PLAN_NODES) {
            throw PlanProblem("The plan must have between 1 and $MAX_PLAN_NODES steps")
        }
        return items.map { nodeOf(it, usable) }
    }

    private fun rootOf(reply: String): JsonObject? {
        val inner = reply.substringAfter('{', "").takeIf { it.isNotEmpty() } ?: return null
        val json = "{" + inner.substringBeforeLast('}') + "}"
        return parseObject(json) ?: parseObject(JsonRepair.balanced("{$inner"))
    }

    private fun parseObject(json: String): JsonObject? =
        runCatching { AppJson.instance.parseToJsonElement(json) }.getOrNull() as? JsonObject

    private fun nodeOf(element: JsonElement, usable: List<AgentSetting>): PlanNode {
        val item = (element as? JsonObject).orProblem("A step in the plan is invalid")
        val id = item["id"].text()?.lowercase()?.takeIf { NODE_ID.matches(it) }.orProblem("A step has an unusable id")
        val agent = usable.firstOrNull { it.descriptor.id == item["agent"].text() }
            .orProblem("A step names an unknown agent")
        val params = (item["params"] as? JsonObject ?: JsonObject(emptyMap()))
            .takeIf { p -> p.values.all { it is JsonPrimitive } }
            .orProblem("A step has parameters that are not plain values")
        val dependsOn = (item["dependsOn"] as? JsonArray).orEmpty().mapNotNull { it.text() }.toSet()
        return builder.node(id, agent.descriptor, params, dependsOn)
    }
}

/**
 * The fallback planner: used only when no template matches. It tells the model which agents exist and what each takes,
 * asks for one JSON plan, and hands the answer to [PlanParser]. When no model can answer the result says so; nothing
 * goes to the cloud.
 */
class LlmPlanner(
    private val generator: InferenceGenerator,
    builder: PlanBuilder,
    private val selector: AgentSelector,
    private val ids: IdGenerator,
    private val readiness: ModelReadiness = ModelReadiness { null },
) : TaskPlanner {
    private val parser = PlanParser(builder)

    override suspend fun plan(request: String, agents: List<AgentSetting>): PlanOutcome {
        val usable = selector.usable(agents).filter { it.descriptor.id != AgentIds.WORKFLOW }
        if (usable.isEmpty()) return PlanOutcome.NotUnderstood("No agent is available for this request")
        val notReady = readiness.ensureReady()
        return if (notReady != null) PlanOutcome.ModelUnavailable(notReady) else ask(request, usable)
    }

    private suspend fun ask(request: String, usable: List<AgentSetting>): PlanOutcome {
        val ask = InferenceRequest(
            requestId = ids.newId(),
            agentId = "supervisor",
            priority = InferencePriority.INTERACTIVE,
            systemPrompt = systemPrompt(usable),
            messages = listOf(ChatTurn(ChatRole.USER, request)),
            maxOutputTokens = PLAN_TOKENS,
        )
        return when (val result = generator.generate(ask)) {
            is InferenceResult.Text -> parser.parse(result.text, usable)
            is InferenceResult.Unavailable -> PlanOutcome.ModelUnavailable(result.reason)
            is InferenceResult.Failed -> PlanOutcome.NotUnderstood("The model could not plan: ${result.error.message}")
        }
    }

    private fun systemPrompt(usable: List<AgentSetting>): String {
        val listing = usable.joinToString("\n") { "- ${it.descriptor.id}: ${it.descriptor.purpose}" }
        return "You plan phone tasks. Available agents:\n$listing\n\n" +
            "Reply with ONLY one JSON object and no other text. Every step has an id, an agent, a dependsOn list " +
            "(empty unless the step needs the result of an earlier step) and params.\n" +
            "Example request: turn on the flashlight and tell me the battery level\n" +
            "Example reply: $EXAMPLE\n" +
            "If no agent can do the request, reply {\"nodes\":[]}."
    }

    private companion object {
        const val EXAMPLE = "{\"nodes\":[{\"id\":\"n1\",\"agent\":\"device\",\"dependsOn\":[]," +
            "\"params\":{\"action\":\"flashlight\",\"enabled\":true}},{\"id\":\"n2\",\"agent\":\"device\"," +
            "\"dependsOn\":[],\"params\":{\"action\":\"status\"}}]}"
    }
}

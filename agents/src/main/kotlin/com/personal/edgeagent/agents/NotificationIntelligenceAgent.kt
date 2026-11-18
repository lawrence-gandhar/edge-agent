package com.personal.edgeagent.agents

import com.personal.edgeagent.ai.runtime.LoopResult
import com.personal.edgeagent.domain.agent.AgentInput
import com.personal.edgeagent.domain.agent.AgentOutcome
import com.personal.edgeagent.domain.agent.number
import com.personal.edgeagent.domain.agent.text
import com.personal.edgeagent.domain.agent.textOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

private const val DEFAULT_COUNT = 10L
private const val MAX_COUNT = 20L
private const val DRAFT_SCAN_COUNT = 20
private const val MAX_REPLY_CHARS = 500

/** The notification list as the model sees it, the plain counts the screen shows, and the step outputs. Pure. */
internal object NotificationView {
    fun parse(data: JsonElement): List<JsonObject> = (data as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()

    fun line(item: JsonObject): String {
        val app = item.text("app", "an app")
        return listOfNotNull(app, item.textOrNull("title"), item.textOrNull("text")).joinToString(": ")
    }

    fun digest(items: List<JsonObject>): String = items.joinToString("\n") { "- ${line(it)}" }

    fun canReply(item: JsonObject): Boolean = item["canReply"]?.jsonPrimitive?.booleanOrNull == true

    private fun countsBy(items: List<JsonObject>, field: String, fallback: String): JsonObject = buildJsonObject {
        items.groupingBy { it.text(field, fallback) }.eachCount().forEach { (name, count) -> put(name, count) }
    }

    fun digestOutput(items: List<JsonObject>, summary: String): JsonObject = buildJsonObject {
        put("count", items.size)
        put("summary", summary.trim())
        put("byApp", countsBy(items, "app", "unknown"))
        put("byCategory", countsBy(items, "category", "none"))
        items.firstOrNull(::canReply)?.let { put("replyTarget", it.text("key", "")) }
    }

    fun emptyOutput(): JsonObject = buildJsonObject {
        put("count", 0)
        put("summary", "There are no notifications to summarise.")
    }

    fun draftOutput(target: JsonObject, text: String): JsonObject = buildJsonObject {
        put("key", target.text("key", ""))
        put("app", target.text("app", ""))
        put("draft", text)
        put("summary", "Drafted a reply for ${target.text("app", "the notification")}: \"$text\"")
    }

    fun sentOutput(draft: String, approval: String?): JsonObject = buildJsonObject {
        put("sent", true)
        put("summary", "Sent the reply \"$draft\" after you approved it.")
        approval?.let { put("approval", it) }
    }
}

private sealed interface Read {
    data class Items(val items: List<JsonObject>) : Read
    data class Problem(val failure: AgentOutcome.Failure) : Read
}

/**
 * Notifications: summarise, draft a reply, send it. The model only ever sees notification text inside a data block
 * and in a turn with no tools, so text in a notification cannot make the agent do anything. Sending always waits for
 * the person (the pipeline asks for approval; this class only waits for the answer).
 */
class NotificationIntelligenceAgent(kit: SpecialistKit) : Specialist(kit, AgentDescriptors.notifications) {
    override suspend fun execute(input: AgentInput, run: SpecialistRun): AgentOutcome =
        when (val mode = input.params.text("mode", "summarize")) {
            "summarize" -> summarize(input, run)
            "draft" -> withItems(run, DRAFT_SCAN_COUNT) { draft(input, it, run) }
            "send" -> send(input, run)
            else -> AgentOutcome.Failure("Unknown mode '$mode'; use summarize, draft or send", retryable = false)
        }

    private suspend fun summarize(input: AgentInput, run: SpecialistRun): AgentOutcome {
        val count = input.params.number("count", DEFAULT_COUNT).coerceIn(1, MAX_COUNT).toInt()
        return withItems(run, count) { items ->
            if (items.isEmpty()) AgentOutcome.Success(NotificationView.emptyOutput()) else describe(items, run)
        }
    }

    private suspend fun describe(items: List<JsonObject>, run: SpecialistRun): AgentOutcome {
        val prompt = "Summarise these notifications in two or three short sentences.\n" +
            UntrustedData.wrap(NotificationView.digest(items))
        val answer = kit.modelTurn(run, prompt)
        val text = (answer as? LoopResult.Answer)?.text ?: return answer.failure()
        return AgentOutcome.Success(NotificationView.digestOutput(items, text))
    }

    private suspend fun draft(input: AgentInput, items: List<JsonObject>, run: SpecialistRun): AgentOutcome {
        val target = pickTarget(input, items)
            ?: return AgentOutcome.Failure("No notification that can be replied to was found", retryable = false)
        val text = input.params.textOrNull("replyText") ?: draftWithModel(run, target)
        return if (text == null) {
            AgentOutcome.Failure("The model could not write a draft", retryable = true)
        } else {
            AgentOutcome.Success(NotificationView.draftOutput(target, text.take(MAX_REPLY_CHARS)))
        }
    }

    private suspend fun draftWithModel(run: SpecialistRun, target: JsonObject): String? {
        val prompt = "Write a short, polite reply (one or two sentences, no quotes) to this notification.\n" +
            UntrustedData.wrap(NotificationView.line(target))
        return (kit.modelTurn(run, prompt) as? LoopResult.Answer)?.text?.trim()?.takeIf { it.isNotEmpty() }
    }

    private suspend fun send(input: AgentInput, run: SpecialistRun): AgentOutcome {
        val draft = input.params.textOrNull("replyText") ?: upstreamValue(input, "draft")
        val key = input.params.textOrNull("key") ?: upstreamValue(input, "key")
        if (draft == null || key == null) return AgentOutcome.Failure("There is no draft to send", retryable = false)
        return when (val outcome = run.callTool("notifications.reply", mapOf("key" to key, "text" to draft))) {
            is ToolOutcome.Done -> AgentOutcome.Success(NotificationView.sentOutput(draft, outcome.approval))
            is ToolOutcome.Refused -> outcome.asFailure()
        }
    }

    private fun pickTarget(input: AgentInput, items: List<JsonObject>): JsonObject? {
        val wanted = input.params.textOrNull("key") ?: upstreamValue(input, "key")
        return items.firstOrNull { it.textOrNull("key") == wanted && NotificationView.canReply(it) }
            ?: items.firstOrNull(NotificationView::canReply)
    }

    private fun upstreamValue(input: AgentInput, name: String): String? =
        input.upstream.values.firstNotNullOfOrNull { it.textOrNull(name) }

    private suspend fun withItems(
        run: SpecialistRun,
        count: Int,
        block: suspend (List<JsonObject>) -> AgentOutcome,
    ): AgentOutcome = when (val read = readNotifications(run, count)) {
        is Read.Items -> block(read.items)
        is Read.Problem -> read.failure
    }

    private suspend fun readNotifications(run: SpecialistRun, count: Int): Read =
        when (val outcome = run.callTool("notifications.read", mapOf("count" to count.toLong()))) {
            is ToolOutcome.Done -> Read.Items(NotificationView.parse(outcome.data))
            is ToolOutcome.Refused -> Read.Problem(outcome.asFailure())
        }
}

/** Why a model turn gave no answer, in words for the screen. */
internal fun LoopResult.failure(): AgentOutcome.Failure = when (this) {
    is LoopResult.Answer -> AgentOutcome.Failure("Unexpected answer", retryable = false)
    is LoopResult.AwaitingApproval -> AgentOutcome.Failure("The model asked for an action", retryable = false)
    is LoopResult.Stopped -> AgentOutcome.Failure(reason, retryable = false)
    is LoopResult.Unavailable -> AgentOutcome.Failure("No local model can answer: $reason", retryable = false)
    is LoopResult.Failed -> AgentOutcome.Failure(error.message, retryable = true)
}

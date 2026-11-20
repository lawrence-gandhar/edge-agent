package com.personal.edgeagent.agents

import com.personal.edgeagent.domain.agent.PlanNode
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

private val OPTIONS = RegexOption.IGNORE_CASE

// "call 9876543210", "phone Ankur", "dial +91 98765 43210", then optionally "and say/tell them/read ...".
private val CALL = Regex(
    """^\s*(?:please\s+)?(?:call|phone|dial|ring)\s+(?:to\s+)?(?!status\b)""" +
        """(\+?\d[\d -]{1,14}\d|[A-Za-z][A-Za-z .'-]{0,60}?)""" +
        """(?:\s+(?:and\s+)?(?:say|saying|tell\s+(?:them|him|her)|read)\s+(.{1,300}?))?\s*$""",
    OPTIONS,
)
private val ANSWER = Regex(
    """\b(?:answer|pick\s*up|accept|receive)\b.{0,15}\b(?:call|phone)\b""" +
        """(?:.{0,10}?\b(?:and\s+)?(?:say|saying|tell\s+(?:them|him|her))\s+(.{1,300}?))?\s*$""",
    OPTIONS,
)
private val END = Regex("""\bhang\s*up\b|\b(?:end|decline|reject|cut)\b.{0,12}\b(?:call|phone)\b""", OPTIONS)
private val READ_SCRIPT = Regex("""\bread\s+(?:out\s+)?(?:the\s+)?(.{1,60}?)\s+script\b""", OPTIONS)

private const val BUSY_SCRIPT = "Busy"
private const val LATER_SCRIPT = "Call you later"

private fun params(vararg pairs: Pair<String, String>) =
    JsonObject(pairs.associate { it.first to JsonPrimitive(it.second) })

/** The two things the owner asks most map to the two saved scripts; any other words are said as they are. */
internal fun sayParams(words: String?): Array<Pair<String, String>> {
    val text = words?.trim()?.trimEnd('.', '!')?.takeIf { it.isNotEmpty() } ?: return emptyArray()
    val lower = text.lowercase()
    return when {
        "later" in lower -> arrayOf("script" to LATER_SCRIPT)
        "busy" in lower -> arrayOf("script" to BUSY_SCRIPT)
        else -> arrayOf("say" to text)
    }
}

private fun callNodes(request: String, builder: PlanBuilder): List<PlanNode>? = CALL.find(request)?.let { call ->
    val number = call.groupValues[1].trim()
    val arguments = arrayOf("action" to "call", "number" to number) + sayParams(call.groupValues[2])
    // A call needs the person's approval each time, so the step may wait for it.
    listOf(builder.node("call", AgentDescriptors.apps, params(*arguments), waitsForPerson = true))
}

private fun answerNodes(request: String, builder: PlanBuilder): List<PlanNode>? =
    ANSWER.find(request)?.let { answer ->
        val arguments = arrayOf("action" to "answer") + sayParams(answer.groupValues[1])
        listOf(builder.node("answer", AgentDescriptors.apps, params(*arguments)))
    }

private fun scriptNodes(request: String, builder: PlanBuilder): List<PlanNode>? =
    READ_SCRIPT.find(request)?.let { read ->
        val arguments = arrayOf("action" to "script", "script" to read.groupValues[1].trim())
        listOf(builder.node("script", AgentDescriptors.apps, params(*arguments)))
    }

private fun hangupNodes(request: String, builder: PlanBuilder): List<PlanNode>? =
    if (END.containsMatchIn(request)) {
        listOf(builder.node("hangup", AgentDescriptors.apps, params("action" to "hangup")))
    } else {
        null
    }

private val PHONE_TEMPLATES: List<(String, PlanBuilder) -> List<PlanNode>?> =
    listOf(::callNodes, ::answerNodes, ::scriptNodes, ::hangupNodes)

/** "call X [and say ...]", "answer the call [and say ...]", "hang up", "read the Busy script". */
internal fun phoneNodes(request: String, builder: PlanBuilder): List<PlanNode> =
    PHONE_TEMPLATES.firstNotNullOfOrNull { it(request, builder) }.orEmpty()

package com.personal.edgeagent.ai.runtime

import com.personal.edgeagent.core.common.AppJson
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/** What a model's reply turned out to be. */
sealed interface CodecResult {
    data class Reply(val text: String) : CodecResult
    data class Call(val request: ToolCallRequest) : CodecResult

    /** The reply tried to call a tool but could not be understood; [reason] is told to the model once to repair it. */
    data class Malformed(val reason: String) : CodecResult
}

private const val CALL_KEY = "tool_call"

/**
 * Tool calling for any model, native or not: the tools are described in the prompt and the model answers either in
 * plain text or with one JSON object `{"tool_call": {"name": "...", "arguments": {...}}}`. Parsing is strict and
 * checks the tool name against the tools it was given; the arguments themselves are validated later by the same
 * validator every tool call goes through, so this class never decides whether a call is allowed.
 */
class PromptToolCallingCodec {
    fun describe(tools: List<ModelTool>): String {
        if (tools.isEmpty()) return ""
        val listing = tools.joinToString("\n") { "- ${it.name}: ${it.description}\n  arguments schema: ${it.schema}" }
        return "You can use these tools:\n$listing\n\n" +
            "To use a tool, reply with ONLY one JSON object and nothing else, like " +
            "{\"$CALL_KEY\": {\"name\": \"<tool name>\", \"arguments\": {<arguments>}}}.\n" +
            "When you do not need a tool, answer in plain text. Use at most one tool per reply."
    }

    fun repairPrompt(reason: String): String =
        "Your last reply could not be used: $reason. Reply again with ONLY a valid " +
            "{\"$CALL_KEY\": {\"name\": ..., \"arguments\": {...}}} JSON object, or with a plain text answer."

    fun parse(reply: String, tools: List<ModelTool>): CodecResult {
        val text = unfenced(reply)
        return if (CALL_KEY in text) parseCall(text, tools) else CodecResult.Reply(reply.trim())
    }

    private fun parseCall(text: String, tools: List<ModelTool>): CodecResult {
        val root = parseObject(text) ?: return CodecResult.Malformed("it was not valid JSON")
        return checkedCall(root, tools)
    }

    private fun parseObject(text: String): JsonObject? {
        val json = text.substring(text.indexOf('{').coerceAtLeast(0), text.lastIndexOf('}') + 1)
        return runCatching { AppJson.instance.parseToJsonElement(json) }.getOrNull() as? JsonObject
    }

    private fun checkedCall(root: JsonObject, tools: List<ModelTool>): CodecResult {
        val call = root[CALL_KEY] as? JsonObject
        val name = call?.get("name")?.let(::textOf)
        val arguments = call?.get("arguments") ?: JsonObject(emptyMap())
        val problem = problemWith(call, name, arguments, tools)
        return if (problem != null) {
            CodecResult.Malformed(problem)
        } else {
            CodecResult.Call(ToolCallRequest(name.orEmpty(), arguments as JsonObject))
        }
    }

    private fun problemWith(call: JsonObject?, name: String?, arguments: JsonElement, tools: List<ModelTool>) = when {
        call == null -> "\"$CALL_KEY\" must be an object"
        name == null -> "the tool name is missing"
        tools.none { it.name == name } -> "there is no tool named \"$name\""
        arguments !is JsonObject -> "\"arguments\" must be an object"
        else -> null
    }

    private fun textOf(element: JsonElement): String? = runCatching { element.jsonPrimitive.contentOrNull }.getOrNull()

    private fun unfenced(reply: String): String =
        reply.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
}

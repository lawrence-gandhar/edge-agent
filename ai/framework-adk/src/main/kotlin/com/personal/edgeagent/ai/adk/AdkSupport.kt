package com.personal.edgeagent.ai.adk

import com.google.adk.kt.tools.BaseTool
import com.google.adk.kt.tools.ToolContext
import com.google.adk.kt.types.FunctionDeclaration
import com.google.adk.kt.types.Schema
import com.google.adk.kt.types.Type
import com.personal.edgeagent.ai.runtime.ExecutedCall
import com.personal.edgeagent.ai.runtime.ModelTool
import com.personal.edgeagent.ai.runtime.outcomeText
import com.personal.edgeagent.domain.security.ApprovalId
import com.personal.edgeagent.domain.tools.ToolCall
import com.personal.edgeagent.domain.tools.ToolInvoker
import com.personal.edgeagent.domain.tools.ToolResult
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/** What happened during one ADK run: the calls made, in order, and the approval a call is waiting for, if any. */
internal class TurnRecord(val requestId: String, val maxCalls: Int) {
    val executed = CopyOnWriteArrayList<ExecutedCall>()
    val limitHit = AtomicBoolean(false)
    val waitingFor = AtomicReference<ApprovalId?>(null)
    private val counter = AtomicInteger()

    fun nextKey(): String = "$requestId-call-${counter.getAndIncrement()}"
}

/**
 * A tool as ADK sees it. Running it is one call to the [ToolInvoker] this turn was given, so ADK has no other way to
 * reach a tool and every call passes the whole security pipeline (validation, permission, risk, policy, approval).
 */
internal class InvokerTool(
    private val tool: ModelTool,
    private val invoker: ToolInvoker,
    private val record: TurnRecord,
) : BaseTool(tool.name, tool.description) {
    override fun declaration(): FunctionDeclaration =
        FunctionDeclaration(tool.name, tool.description, tool.schema.toAdkSchema())

    override suspend fun run(context: ToolContext, args: Map<String, Any?>): Any {
        if (record.executed.size >= record.maxCalls) {
            record.limitHit.set(true)
            return mapOf("result" to "not run: the limit of ${record.maxCalls} action(s) was reached")
        }
        val call = ToolCall(tool.name, args, record.nextKey())
        val result = invoker.invoke(call)
        record.executed += ExecutedCall(tool.name, args.toJsonObject(), outcomeText(result), call.idempotencyKey)
        if (result is ToolResult.AwaitingApproval) record.waitingFor.set(result.requestId)
        return mapOf("result" to outcomeText(result))
    }
}

/** The tool's JSON schema in ADK's own schema type, so ADK can offer it. Unknown shapes become plain strings. */
internal fun JsonObject.toAdkSchema(): Schema = Schema(
    type = adkType(text("type")),
    properties = (this["properties"] as? JsonObject)?.mapValues { (_, value) -> value.toAdkSchema() },
    items = (this["items"] as? JsonObject)?.toAdkSchema(),
    required = (this["required"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull },
    description = text("description"),
    enum = (this["enum"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull },
)

private fun JsonElement.toAdkSchema(): Schema = (this as? JsonObject)?.toAdkSchema() ?: Schema(Type.STRING)

private fun JsonObject.text(name: String): String? = (this[name] as? JsonPrimitive)?.contentOrNull

private fun adkType(name: String?): Type = when (name) {
    "integer" -> Type.INTEGER
    "number" -> Type.NUMBER
    "boolean" -> Type.BOOLEAN
    "array" -> Type.ARRAY
    "object" -> Type.OBJECT
    else -> Type.STRING
}

internal fun Map<String, Any?>.toJsonObject(): JsonObject =
    JsonObject(mapValues { (_, value) -> value.toJsonElement() })

private fun Any?.toJsonElement(): JsonElement = when (this) {
    null -> JsonNull
    is Boolean -> JsonPrimitive(this)
    is Number -> JsonPrimitive(this)
    is String -> JsonPrimitive(this)
    is Map<*, *> -> JsonObject(entries.associate { (key, value) -> key.toString() to value.toJsonElement() })
    is List<*> -> JsonArray(map { it.toJsonElement() })
    else -> JsonPrimitive(toString())
}

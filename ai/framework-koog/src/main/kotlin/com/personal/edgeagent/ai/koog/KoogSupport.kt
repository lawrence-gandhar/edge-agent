package com.personal.edgeagent.ai.koog

import ai.koog.agents.core.tools.Tool
import ai.koog.agents.core.tools.ToolDescriptor
import ai.koog.agents.core.tools.ToolParameterDescriptor
import ai.koog.agents.core.tools.ToolParameterType
import ai.koog.serialization.typeToken
import com.personal.edgeagent.ai.runtime.ExecutedCall
import com.personal.edgeagent.ai.runtime.ModelTool
import com.personal.edgeagent.ai.runtime.outcomeText
import com.personal.edgeagent.ai.runtime.toArguments
import com.personal.edgeagent.domain.security.ApprovalId
import com.personal.edgeagent.domain.tools.ToolCall
import com.personal.edgeagent.domain.tools.ToolInvoker
import com.personal.edgeagent.domain.tools.ToolResult
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/** The calls made during one Koog run, in order, and the approval a call is waiting for, if any. */
internal class KoogRecord(val requestId: String, val maxCalls: Int) {
    val executed = CopyOnWriteArrayList<ExecutedCall>()
    val limitHit = AtomicBoolean(false)
    val waitingFor = AtomicReference<ApprovalId?>(null)
    private val counter = AtomicInteger()

    fun nextKey(): String = "$requestId-call-${counter.getAndIncrement()}"
}

/**
 * A tool as Koog sees it. Koog's tools are typed Kotlin classes; ours are described by a JSON schema, so the argument
 * type is a plain JSON object. Running it is one call to the turn's [ToolInvoker], so Koog has no other way to reach
 * a tool and every call passes the whole security pipeline.
 */
internal class InvokerTool(
    private val spec: ModelTool,
    private val invoker: ToolInvoker,
    private val record: KoogRecord,
) : Tool<JsonObject, String>(
    argsType = typeToken<JsonObject>(),
    resultType = typeToken<String>(),
    descriptor = spec.toDescriptor(),
) {
    override suspend fun execute(args: JsonObject): String {
        if (record.executed.size >= record.maxCalls) {
            record.limitHit.set(true)
            return "not run: the limit of ${record.maxCalls} action(s) was reached"
        }
        val call = ToolCall(spec.name, args.toArguments(), record.nextKey())
        val result = invoker.invoke(call)
        record.executed += ExecutedCall(spec.name, args, outcomeText(result), call.idempotencyKey)
        if (result is ToolResult.AwaitingApproval) record.waitingFor.set(result.requestId)
        return outcomeText(result)
    }
}

private fun ModelTool.toDescriptor(): ToolDescriptor {
    val properties = schema["properties"] as? JsonObject ?: JsonObject(emptyMap())
    val required = (schema["required"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty()
    val described = properties.map { (name, value) ->
        val detail = value as? JsonObject
        ToolParameterDescriptor(name, detail?.text("description").orEmpty(), detail.koogType())
    }
    val (needed, optional) = described.partition { it.name in required }
    return ToolDescriptor(name, description, needed, optional)
}

private fun JsonObject?.koogType(): ToolParameterType = when (this?.text("type")) {
    "integer" -> ToolParameterType.Integer
    "number" -> ToolParameterType.Float
    "boolean" -> ToolParameterType.Boolean
    else -> ToolParameterType.String
}

private fun JsonObject.text(name: String): String? = (this[name] as? JsonPrimitive)?.contentOrNull

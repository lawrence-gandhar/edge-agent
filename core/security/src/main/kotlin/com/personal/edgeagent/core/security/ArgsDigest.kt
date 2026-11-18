package com.personal.edgeagent.core.security

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.security.MessageDigest

/** Deterministic JSON for a tool's arguments: sorted keys, numbers normalised (1, 1L and 1.0 are all `1`). */
object ArgsCanonicalizer {
    fun canonicalize(arguments: Map<String, Any?>): String = toJson(arguments).toString()

    private fun toJson(value: Any?): JsonElement = when (value) {
        null -> JsonNull
        is Boolean -> JsonPrimitive(value)
        is Number -> JsonPrimitive(normalized(value))
        is String -> JsonPrimitive(value)
        is Map<*, *> -> JsonObject(value.entries.associate { it.key.toString() to toJson(it.value) }.toSortedMap())
        is Iterable<*> -> JsonArray(value.map(::toJson))
        is Enum<*> -> JsonPrimitive(value.name)
        else -> JsonPrimitive(value.toString())
    }

    private fun normalized(number: Number): Number {
        val asDouble = number.toDouble()
        val isWhole = asDouble.isFinite() && asDouble == Math.rint(asDouble) && Math.abs(asDouble) < MAX_EXACT
        return if (isWhole) number.toLong() else asDouble
    }

    private const val MAX_EXACT = 9.0e15
}

/** SHA-256 over the tool name and the canonical arguments: what an approval is bound to. */
object ArgsDigester {
    fun digest(toolName: String, arguments: Map<String, Any?>): String {
        val input = toolName + "\n" + ArgsCanonicalizer.canonicalize(arguments)
        return MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }
}

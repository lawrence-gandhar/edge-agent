package com.personal.edgeagent.tools.registry

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Describes a tool's arguments as JSON Schema (object, no extra properties) for a model or for the UI. */
object JsonSchemaGenerator {
    fun schemaOf(tool: AgentTool): JsonObject = buildJsonObject {
        put("title", tool.name)
        put("description", tool.description)
        put("type", "object")
        put("additionalProperties", false)
        put("properties", buildJsonObject { tool.spec.parameters.forEach { put(it.name, propertyOf(it)) } })
        put("required", JsonArray(tool.spec.parameters.filter { it.required }.map { JsonPrimitive(it.name) }))
    }

    private fun propertyOf(param: ToolParam): JsonObject = buildJsonObject {
        put("description", param.description)
        when (param) {
            is ToolParam.Text -> {
                put("type", "string")
                put("maxLength", param.maxLength)
                param.pattern?.let { put("pattern", it.pattern) }
            }
            is ToolParam.Whole -> {
                put("type", "integer")
                put("minimum", param.min)
                put("maximum", param.max)
            }
            is ToolParam.Flag -> put("type", "boolean")
            is ToolParam.Choice -> {
                put("type", "string")
                put("enum", JsonArray(param.values.map(::JsonPrimitive)))
            }
        }
    }
}

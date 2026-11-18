package com.personal.edgeagent.ai

import com.personal.edgeagent.ai.runtime.ModelTool
import com.personal.edgeagent.tools.registry.JsonSchemaGenerator
import com.personal.edgeagent.tools.registry.ToolAccess
import com.personal.edgeagent.tools.registry.ToolRegistry

/**
 * Describes to a model the tools its caller may use, straight from the registry: the schema a model sees is the one
 * the argument validator enforces, and a tool the caller may not use is never mentioned.
 */
fun ToolRegistry.modelToolsFor(access: ToolAccess): List<ModelTool> =
    forAccess(access).map { ModelTool(it.name, it.description, JsonSchemaGenerator.schemaOf(it)) }

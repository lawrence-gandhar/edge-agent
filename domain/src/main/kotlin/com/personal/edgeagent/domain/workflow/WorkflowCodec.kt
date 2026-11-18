package com.personal.edgeagent.domain.workflow

import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.AppJson
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.failure
import com.personal.edgeagent.domain.agent.StepCondition
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put

/**
 * The one text form of a workflow, used for storing it and for the copy a run keeps. Written by hand (there is no
 * serialization plugin in this module) and strict on reading: anything that is not a workflow is an error, not a
 * guess.
 */
object WorkflowCodec {
    fun encode(definition: WorkflowDefinition): String = buildJsonObject {
        put("id", definition.id)
        put("name", definition.name)
        put("description", definition.description)
        put("version", definition.version)
        put("builtIn", definition.builtIn)
        put("steps", JsonArray(definition.steps.map(::stepJson)))
    }.toString()

    fun decode(text: String): AppResult<WorkflowDefinition> = try {
        AppResult.Success(definitionOf(AppJson.instance.parseToJsonElement(text).jsonObject))
    } catch (error: IllegalArgumentException) {
        failure(AppError.InvalidArgument("Not a workflow: ${error.message}"))
    } catch (error: NoSuchElementException) {
        failure(AppError.InvalidArgument("Not a workflow: ${error.message}"))
    }

    private fun stepJson(step: WorkflowStep): JsonObject = buildJsonObject {
        put("stepId", step.stepId)
        put("agentId", step.agentId)
        put("dependsOn", JsonArray(step.dependsOn.sorted().map(::JsonPrimitive)))
        put("params", step.params)
        step.condition?.let { put("condition", conditionJson(it)) }
        put("approvalCheckpoint", step.approvalCheckpoint)
        put("timeoutMillis", step.timeoutMillis)
        put("attempts", step.attempts)
    }

    private fun conditionJson(condition: StepCondition): JsonObject = buildJsonObject {
        when (condition) {
            is StepCondition.OutputEquals -> {
                put("type", EQUALS)
                put("stepId", condition.stepId)
                put("path", condition.path)
                put("value", condition.value)
            }
            is StepCondition.OutputExists -> {
                put("type", EXISTS)
                put("stepId", condition.stepId)
                put("path", condition.path)
            }
            is StepCondition.Not -> {
                put("type", NOT)
                put("inner", conditionJson(condition.inner))
            }
        }
    }

    private fun definitionOf(json: JsonObject) = WorkflowDefinition(
        id = json.getValue("id").jsonPrimitive.content,
        name = json.getValue("name").jsonPrimitive.content,
        description = json.getValue("description").jsonPrimitive.content,
        version = json.getValue("version").jsonPrimitive.int,
        steps = json.getValue("steps").jsonArray.map { stepOf(it.jsonObject) },
        builtIn = json.getValue("builtIn").jsonPrimitive.boolean,
    )

    private fun stepOf(json: JsonObject) = WorkflowStep(
        stepId = json.getValue("stepId").jsonPrimitive.content,
        agentId = json.getValue("agentId").jsonPrimitive.content,
        dependsOn = json.getValue("dependsOn").jsonArray.map { it.jsonPrimitive.content }.toSet(),
        params = json.getValue("params").jsonObject,
        condition = json["condition"]?.let { conditionOf(it.jsonObject) },
        approvalCheckpoint = json.getValue("approvalCheckpoint").jsonPrimitive.boolean,
        timeoutMillis = json.getValue("timeoutMillis").jsonPrimitive.long,
        attempts = json.getValue("attempts").jsonPrimitive.int,
    )

    private fun conditionOf(json: JsonObject): StepCondition {
        val type = json.getValue("type").jsonPrimitive.content
        return when (type) {
            EQUALS -> StepCondition.OutputEquals(text(json, "stepId"), text(json, "path"), text(json, "value"))
            EXISTS -> StepCondition.OutputExists(text(json, "stepId"), text(json, "path"))
            NOT -> StepCondition.Not(conditionOf(json.getValue("inner").jsonObject))
            else -> throw IllegalArgumentException("unknown condition '$type'")
        }
    }

    private fun text(json: JsonObject, key: String) = json.getValue(key).jsonPrimitive.content

    private const val EQUALS = "equals"
    private const val EXISTS = "exists"
    private const val NOT = "not"
}

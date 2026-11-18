package com.personal.edgeagent.workflow

import com.personal.edgeagent.domain.agent.NodeGuard
import com.personal.edgeagent.domain.agent.StepCondition
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Decides a [StepCondition] over the outputs of finished steps. Pure and total: a missing step, a missing key or a
 * value that is not plain text simply makes the test false (and [StepCondition.Not] of it true), never an error.
 */
object ConditionEvaluator : NodeGuard {
    override fun allows(condition: StepCondition, outputs: Map<String, JsonObject>): Boolean = when (condition) {
        is StepCondition.OutputEquals -> valueAt(outputs, condition.stepId, condition.path)?.let { textOf(it) } ==
            condition.value
        is StepCondition.OutputExists -> valueAt(outputs, condition.stepId, condition.path) != null
        is StepCondition.Not -> !allows(condition.inner, outputs)
    }

    /** Walks the dotted [path] through nested objects; null if any key on the way is missing. */
    private fun valueAt(outputs: Map<String, JsonObject>, stepId: String, path: String): JsonElement? =
        path.split('.')
            .fold(outputs[stepId] as JsonElement?) { current, key -> (current as? JsonObject)?.get(key) }
            ?.takeUnless { it is JsonNull }

    private fun textOf(element: JsonElement): String? = (element as? JsonPrimitive)?.content
}

package com.personal.edgeagent.presentation.workflows

import com.personal.edgeagent.domain.agent.StepCondition
import com.personal.edgeagent.domain.workflow.WorkflowDefinition
import com.personal.edgeagent.domain.workflow.WorkflowStep
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** How a step's condition is written in the form. */
enum class ConditionKind(val label: String) {
    NONE("Always"),
    EQUALS("Only if equal"),
    EXISTS("Only if present"),
    MISSING("Only if missing"),
}

/** One step as the person edits it: plain text everywhere, turned into a real step only when saved. */
data class StepDraft(
    val stepId: String = "",
    val agentId: String = "",
    val dependsOn: Set<String> = emptySet(),
    /** One `name=value` per line. */
    val paramsText: String = "",
    val askFirst: Boolean = false,
    val condition: ConditionKind = ConditionKind.NONE,
    val conditionStep: String = "",
    val conditionPath: String = "",
    val conditionValue: String = "",
)

/** A workflow being edited. [id] is null for a new one; the id is made when it is first saved. */
data class WorkflowDraft(
    val id: String? = null,
    val name: String = "",
    val description: String = "",
    val steps: List<StepDraft> = emptyList(),
    val version: Int = 1,
)

/** Why a draft cannot become a workflow yet, in words for the screen. */
class DraftProblem(override val message: String) : Exception(message)

object WorkflowDrafts {
    fun of(definition: WorkflowDefinition) = WorkflowDraft(
        id = definition.id,
        name = definition.name,
        description = definition.description,
        steps = definition.steps.map(::stepDraft),
        version = definition.version,
    )

    /** The definition, or the first problem the person can fix. Agents, cycles and so on are checked on save. */
    fun toDefinition(draft: WorkflowDraft, newId: () -> String): Result<WorkflowDefinition> {
        val steps = draft.steps.map { step -> step to stepOf(step) }
        val problem = steps.firstNotNullOfOrNull { (_, parsed) -> parsed.exceptionOrNull() }
        if (problem != null) return Result.failure(problem)
        val definition = WorkflowDefinition(
            id = draft.id ?: newId(),
            name = draft.name.trim(),
            description = draft.description.trim(),
            version = draft.version,
            steps = steps.map { it.second.getOrThrow() },
        )
        return Result.success(definition)
    }

    /** `name=value` lines. true and false and whole numbers keep their type; anything else is text. */
    fun parseParams(text: String): Result<JsonObject> {
        val pairs = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val parsed = pairs.map { line ->
            val at = line.indexOf('=')
            if (at <= 0) return Result.failure(DraftProblem("'$line' should look like name=value"))
            line.substring(0, at).trim() to primitiveOf(line.substring(at + 1).trim())
        }
        return Result.success(JsonObject(parsed.toMap()))
    }

    fun paramsText(params: JsonObject): String = params.entries.joinToString("\n") { (key, value) ->
        "$key=${(value as? JsonPrimitive)?.content.orEmpty()}"
    }

    private fun primitiveOf(value: String): JsonPrimitive = when {
        value == "true" || value == "false" -> JsonPrimitive(value.toBooleanStrict())
        value.toLongOrNull() != null -> JsonPrimitive(value.toLong())
        else -> JsonPrimitive(value)
    }

    private fun stepOf(draft: StepDraft): Result<WorkflowStep> = parseParams(draft.paramsText).mapCatching { params ->
        WorkflowStep(
            stepId = draft.stepId.trim(),
            agentId = draft.agentId,
            dependsOn = draft.dependsOn,
            params = params,
            condition = conditionOf(draft).getOrThrow(),
            approvalCheckpoint = draft.askFirst,
        )
    }

    private fun conditionOf(draft: StepDraft): Result<StepCondition?> {
        val needsTarget = draft.condition != ConditionKind.NONE
        if (needsTarget && (draft.conditionStep.isBlank() || draft.conditionPath.isBlank())) {
            return Result.failure(DraftProblem("Step '${draft.stepId}': say which step and value the condition reads"))
        }
        val path = draft.conditionPath.trim()
        return Result.success(
            when (draft.condition) {
                ConditionKind.NONE -> null
                ConditionKind.EQUALS -> StepCondition.OutputEquals(draft.conditionStep, path, draft.conditionValue)
                ConditionKind.EXISTS -> StepCondition.OutputExists(draft.conditionStep, path)
                ConditionKind.MISSING -> StepCondition.Not(StepCondition.OutputExists(draft.conditionStep, path))
            },
        )
    }

    private fun stepDraft(step: WorkflowStep): StepDraft {
        val base = StepDraft(
            stepId = step.stepId, agentId = step.agentId, dependsOn = step.dependsOn,
            paramsText = paramsText(step.params), askFirst = step.approvalCheckpoint,
        )
        return when (val condition = step.condition) {
            null -> base
            is StepCondition.OutputEquals -> base.copy(
                condition = ConditionKind.EQUALS, conditionStep = condition.stepId,
                conditionPath = condition.path, conditionValue = condition.value,
            )
            is StepCondition.OutputExists -> base.copy(
                condition = ConditionKind.EXISTS, conditionStep = condition.stepId, conditionPath = condition.path,
            )
            is StepCondition.Not -> notDraft(base, condition)
        }
    }

    /** Only "Not(exists)" can be written in the form; anything else is shown as its inner test. */
    private fun notDraft(base: StepDraft, condition: StepCondition.Not): StepDraft {
        val inner = condition.inner as? StepCondition.OutputExists
            ?: return base
        return base.copy(condition = ConditionKind.MISSING, conditionStep = inner.stepId, conditionPath = inner.path)
    }
}

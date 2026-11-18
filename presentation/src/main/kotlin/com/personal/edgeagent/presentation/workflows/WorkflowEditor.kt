package com.personal.edgeagent.presentation.workflows

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.personal.edgeagent.presentation.components.SectionCard

const val EDITOR_NAME_LABEL = "Workflow name"
const val EDITOR_DESCRIPTION_LABEL = "What it is for"
const val EDITOR_ADD_STEP_LABEL = "Add a step"
const val EDITOR_SAVE_LABEL = "Save workflow"
const val EDITOR_CANCEL_LABEL = "Discard changes"
const val EDITOR_STEP_ID_LABEL = "Step name"
const val EDITOR_PARAMS_LABEL = "Settings (name=value, one per line)"
const val EDITOR_REMOVE_STEP_LABEL = "Remove step"
const val EDITOR_ASK_FIRST_LABEL = "Ask me before this step runs"
const val EDITOR_AFTER_LABEL = "Runs after"
const val EDITOR_AGENT_LABEL = "Agent"
const val EDITOR_CONDITION_STEP_LABEL = "Reads the result of"
const val EDITOR_CONDITION_PATH_LABEL = "Result value name"
const val EDITOR_CONDITION_VALUE_LABEL = "Equals"

/** What the editor reports back; the route wires these to the view model. */
data class EditorActions(
    val onChange: (WorkflowDraft) -> Unit,
    val onSave: () -> Unit,
    val onClose: () -> Unit,
)

@Composable
fun WorkflowEditor(draft: WorkflowDraft, agents: List<AgentChoice>, actions: EditorActions) {
    SectionCard(title = if (draft.id == null) "New workflow" else "Edit workflow") {
        DraftTextField(
            value = draft.name,
            onValueChange = { actions.onChange(draft.copy(name = it)) },
            label = { Text(EDITOR_NAME_LABEL) },
            modifier = Modifier.fillMaxWidth(),
        )
        DraftTextField(
            value = draft.description,
            onValueChange = { actions.onChange(draft.copy(description = it)) },
            label = { Text(EDITOR_DESCRIPTION_LABEL) },
            modifier = Modifier.fillMaxWidth(),
        )
    }
    draft.steps.forEachIndexed { index, step -> key(draft.steps.size, index) {
        val change = { next: StepDraft -> actions.onChange(draft.withStep(index, next)) }
        val remove = { actions.onChange(draft.copy(steps = draft.steps.filterIndexed { i, _ -> i != index })) }
        StepEditor(index, step, StepNeighbours(draft.steps.map { it.stepId }, agents), change, remove)
    } }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { actions.onChange(draft.copy(steps = draft.steps + nextStep(draft))) }) {
            Text(EDITOR_ADD_STEP_LABEL)
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = actions.onSave) { Text(EDITOR_SAVE_LABEL) }
        TextButton(onClick = actions.onClose) { Text(EDITOR_CANCEL_LABEL) }
    }
}

/** A new step starts with a free name, so adding several never makes two with the same one. */
private fun nextStep(draft: WorkflowDraft): StepDraft {
    val taken = draft.steps.map { it.stepId }.toSet()
    val name = generateSequence(1) { it + 1 }.map { "step$it" }.first { it !in taken }
    return StepDraft(stepId = name)
}

private fun WorkflowDraft.withStep(index: Int, next: StepDraft) =
    copy(steps = steps.mapIndexed { i, step -> if (i == index) next else step })

/** What a step is edited against: the names of all steps, and the agents it may use. */
private class StepNeighbours(val stepIds: List<String>, val agents: List<AgentChoice>)

@Composable
private fun StepEditor(
    index: Int,
    step: StepDraft,
    around: StepNeighbours,
    update: (StepDraft) -> Unit,
    remove: () -> Unit,
) {
    SectionCard(title = "Step ${index + 1}") {
        DraftTextField(
            value = step.stepId,
            onValueChange = { update(step.copy(stepId = it)) },
            label = { Text(EDITOR_STEP_ID_LABEL) },
            modifier = Modifier.fillMaxWidth(),
        )
        AgentChips(step, around.agents, update)
        DraftTextField(
            value = step.paramsText,
            onValueChange = { update(step.copy(paramsText = it)) },
            label = { Text(EDITOR_PARAMS_LABEL) },
            modifier = Modifier.fillMaxWidth(),
        )
        AfterChips(step, around.stepIds, update)
        AskFirst(step, update)
        ConditionEditor(step, around.stepIds, update)
        TextButton(onClick = remove) { Text(EDITOR_REMOVE_STEP_LABEL) }
    }
}

@Composable
private fun AgentChips(step: StepDraft, agents: List<AgentChoice>, update: (StepDraft) -> Unit) {
    Text(EDITOR_AGENT_LABEL, style = MaterialTheme.typography.labelLarge)
    agents.chunked(2).forEach { row ->
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            row.forEach { choice ->
                FilterChip(
                    selected = step.agentId == choice.id,
                    onClick = { update(step.copy(agentId = choice.id)) },
                    label = { Text(choice.name) },
                )
            }
        }
    }
}

@Composable
private fun AfterChips(step: StepDraft, stepIds: List<String>, update: (StepDraft) -> Unit) {
    val others = stepIds.filter { it != step.stepId && it.isNotBlank() }
    if (others.isEmpty()) return
    Text(EDITOR_AFTER_LABEL, style = MaterialTheme.typography.labelLarge)
    others.chunked(2).forEach { row ->
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            row.forEach { other ->
                FilterChip(
                    selected = other in step.dependsOn,
                    onClick = {
                        val next = if (other in step.dependsOn) step.dependsOn - other else step.dependsOn + other
                        update(step.copy(dependsOn = next))
                    },
                    label = { Text(other) },
                )
            }
        }
    }
}

@Composable
private fun AskFirst(step: StepDraft, update: (StepDraft) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().toggleable(
            value = step.askFirst, role = Role.Switch, onValueChange = { update(step.copy(askFirst = it)) },
        ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(EDITOR_ASK_FIRST_LABEL, modifier = Modifier.weight(1f))
        Switch(checked = step.askFirst, onCheckedChange = null)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ConditionEditor(step: StepDraft, stepIds: List<String>, update: (StepDraft) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ConditionKind.entries.forEach { kind ->
                FilterChip(
                    selected = step.condition == kind,
                    onClick = { update(step.copy(condition = kind)) },
                    label = { Text(kind.label) },
                )
            }
        }
        if (step.condition != ConditionKind.NONE) ConditionTarget(step, step.dependsOn.filter { it in stepIds }, update)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ConditionTarget(step: StepDraft, sources: List<String>, update: (StepDraft) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            sources.forEach { source ->
                FilterChip(
                    selected = step.conditionStep == source,
                    onClick = { update(step.copy(conditionStep = source)) },
                    label = { Text("$EDITOR_CONDITION_STEP_LABEL $source") },
                )
            }
        }
        DraftTextField(
            value = step.conditionPath,
            onValueChange = { update(step.copy(conditionPath = it)) },
            label = { Text(EDITOR_CONDITION_PATH_LABEL) },
            modifier = Modifier.fillMaxWidth(),
        )
        if (step.condition == ConditionKind.EQUALS) {
            DraftTextField(
                value = step.conditionValue,
                onValueChange = { update(step.copy(conditionValue = it)) },
                label = { Text(EDITOR_CONDITION_VALUE_LABEL) },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/**
 * A text field that keeps its own caret. The draft travels through a view model flow, so the text it hands back
 * arrives a moment late; a field that takes only that text jumps its caret to the start while the person types.
 * The text is read once, so the steps are keyed by their number: adding or removing one starts its fields afresh.
 */
@Composable
private fun DraftTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    var field by remember { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }
    OutlinedTextField(
        value = field,
        onValueChange = {
            val changed = it.text != field.text
            field = it
            if (changed) onValueChange(it.text)
        },
        label = label,
        modifier = modifier,
    )
}

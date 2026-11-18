package com.personal.edgeagent.presentation

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.personal.edgeagent.domain.memory.MemoryEntry
import com.personal.edgeagent.domain.memory.MemoryTier
import com.personal.edgeagent.domain.memory.RetentionSettings
import com.personal.edgeagent.domain.memory.TierSummary
import com.personal.edgeagent.domain.state.TaskStatus
import com.personal.edgeagent.domain.workflow.ReviewItem
import com.personal.edgeagent.domain.workflow.StepState
import com.personal.edgeagent.domain.workflow.WorkflowDefinition
import com.personal.edgeagent.domain.workflow.WorkflowRun
import com.personal.edgeagent.domain.workflow.WorkflowRunStatus
import com.personal.edgeagent.domain.workflow.WorkflowStep
import com.personal.edgeagent.presentation.memory.MEMORY_APPLY_LABEL
import com.personal.edgeagent.presentation.memory.MEMORY_CONFIRM_LABEL
import com.personal.edgeagent.presentation.memory.MEMORY_DELETE_ALL_LABEL
import com.personal.edgeagent.presentation.memory.MEMORY_DELETE_TIER_LABEL
import com.personal.edgeagent.presentation.memory.MEMORY_KEEP_LABEL
import com.personal.edgeagent.presentation.memory.MEMORY_REMEMBER_LABEL
import com.personal.edgeagent.presentation.memory.MEMORY_TAGS_LABEL
import com.personal.edgeagent.presentation.memory.MEMORY_TEXT_LABEL
import com.personal.edgeagent.presentation.memory.MEMORY_VIEW_LABEL
import com.personal.edgeagent.presentation.memory.MemoryActions
import com.personal.edgeagent.presentation.memory.MemoryScreen
import com.personal.edgeagent.presentation.memory.MemoryUiState
import com.personal.edgeagent.presentation.memory.PendingDelete
import com.personal.edgeagent.presentation.memory.retentionLabel
import com.personal.edgeagent.presentation.theme.EdgeAgentTheme
import com.personal.edgeagent.presentation.workflows.AgentChoice
import com.personal.edgeagent.presentation.workflows.EDITOR_ADD_STEP_LABEL
import com.personal.edgeagent.presentation.workflows.EDITOR_CANCEL_LABEL
import com.personal.edgeagent.presentation.workflows.EDITOR_NAME_LABEL
import com.personal.edgeagent.presentation.workflows.EDITOR_SAVE_LABEL
import com.personal.edgeagent.presentation.workflows.EditorActions
import com.personal.edgeagent.presentation.workflows.StepDraft
import com.personal.edgeagent.presentation.workflows.WORKFLOWS_CANCEL_LABEL
import com.personal.edgeagent.presentation.workflows.WORKFLOWS_CLOSE_LABEL
import com.personal.edgeagent.presentation.workflows.WORKFLOWS_COPY_LABEL
import com.personal.edgeagent.presentation.workflows.WORKFLOWS_DELETE_LABEL
import com.personal.edgeagent.presentation.workflows.WORKFLOWS_DETAILS_LABEL
import com.personal.edgeagent.presentation.workflows.WORKFLOWS_EDIT_LABEL
import com.personal.edgeagent.presentation.workflows.WORKFLOWS_NEW_LABEL
import com.personal.edgeagent.presentation.workflows.WORKFLOWS_REVIEW_TITLE
import com.personal.edgeagent.presentation.workflows.WORKFLOWS_RUN_LABEL
import com.personal.edgeagent.presentation.workflows.WorkflowDraft
import com.personal.edgeagent.presentation.workflows.WorkflowsActions
import com.personal.edgeagent.presentation.workflows.WorkflowsScreen
import com.personal.edgeagent.presentation.workflows.WorkflowsUiState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

private val MINE = WorkflowDefinition("mine", "My flow", "Does things", 3, listOf(WorkflowStep("a", "device")))
private val BUILT_IN = WorkflowDefinition(
    "builtin", "Morning Assistant", "Status and notifications", 1,
    listOf(WorkflowStep("a", "device"), WorkflowStep("b", "notifications")), builtIn = true,
)

private fun run(status: WorkflowRunStatus, message: String? = null) =
    WorkflowRun("run-1", "mine", "My flow", status, 1L, null, message, MINE, "p")

class WorkflowsScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private val log = mutableListOf<String>()

    private val actions = WorkflowsActions(
        onRun = { log += "run $it" },
        onCancel = { log += "cancel $it" },
        onDismiss = { log += "dismiss $it" },
        onDismissReview = { log += "dismissReview $it" },
        onDelete = { log += "delete $it" },
        onToggleRun = { log += "toggle $it" },
        onNew = { log += "new" },
        onEdit = { log += "edit ${it.id}" },
        onDuplicate = { log += "duplicate ${it.id}" },
        editor = EditorActions({ log += "change ${it.name}/${it.steps.size}" }, { log += "save" }, { log += "close" }),
    )

    private fun show(state: WorkflowsUiState) = rule.setContent {
        EdgeAgentTheme { WorkflowsScreen(state, {}, actions) }
    }

    /** The editor keeps its draft in the host, as the real screen does, so typing builds on what was typed. */
    private fun showEditing(first: WorkflowDraft, agents: List<AgentChoice>) = rule.setContent {
        var draft by remember { mutableStateOf(first) }
        val editor = EditorActions({ draft = it; log += "change ${it.name}/${it.steps.size}" }, { log += "save" }, { log += "close" })
        EdgeAgentTheme { WorkflowsScreen(WorkflowsUiState(editor = draft, agents = agents), {}, actions.copy(editor = editor)) }
    }

    @Test
    fun eachWorkflowShowsItsStepsAndTheRightButtons() {
        show(WorkflowsUiState(workflows = listOf(BUILT_IN, MINE)))
        rule.onNodeWithText("Morning Assistant").assertIsDisplayed()
        rule.onNodeWithText("2 steps - Built in").assertIsDisplayed()
        rule.onNodeWithText("1 steps - Version 3").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(WORKFLOWS_COPY_LABEL).assertIsDisplayed()
        rule.onNodeWithText(WORKFLOWS_EDIT_LABEL).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(WORKFLOWS_DELETE_LABEL).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun runEditDuplicateAndDeleteReachTheRightWorkflow() {
        show(WorkflowsUiState(workflows = listOf(BUILT_IN, MINE)))
        rule.onNodeWithText(WORKFLOWS_COPY_LABEL).performClick()
        rule.onNodeWithText(WORKFLOWS_EDIT_LABEL).performScrollTo().performClick()
        rule.onNodeWithText(WORKFLOWS_DELETE_LABEL).performScrollTo().performClick()
        assertEquals(listOf("duplicate builtin", "edit mine", "delete mine"), log)
    }

    @Test
    fun newWorkflowAndRunAreOffered() {
        show(WorkflowsUiState(workflows = listOf(MINE)))
        rule.onNodeWithText(WORKFLOWS_NEW_LABEL).performClick()
        rule.onNodeWithText(WORKFLOWS_RUN_LABEL).performScrollTo().performClick()
        assertEquals(listOf("new", "run mine"), log)
    }

    @Test
    fun aRunningRunCanBeCancelledAndItsStepsShownOnRequest() {
        val steps = listOf(StepState("a", "device", TaskStatus.RUNNING, null))
        show(WorkflowsUiState(runs = listOf(run(WorkflowRunStatus.RUNNING)), expandedRun = "run-1", steps = steps))
        rule.onNodeWithText("Running").assertIsDisplayed()
        rule.onNodeWithText("a: running").assertIsDisplayed()
        rule.onNodeWithText(WORKFLOWS_CANCEL_LABEL).performClick()
        assertEquals(listOf("cancel run-1"), log)
    }

    @Test
    fun aRunThatNeedsReviewExplainsWhyAndCanBeClosed() {
        val state = WorkflowsUiState(
            runs = listOf(run(WorkflowRunStatus.NEEDS_REVIEW, "Step effect may already have happened")),
            reviews = listOf(ReviewItem("run-1:effect", "demo.step", "run-1")),
        )
        show(state)
        // The words are both the card title and the status of the run.
        rule.onAllNodesWithText(WORKFLOWS_REVIEW_TITLE).assertCountEquals(2)
        rule.onNodeWithText("Step effect may already have happened").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(WORKFLOWS_DETAILS_LABEL).performScrollTo().performClick()
        assertEquals(listOf("toggle run-1"), log)
    }

    @Test
    fun theReviewListClosesATaskWithoutRunningItAgain() {
        show(WorkflowsUiState(reviews = listOf(ReviewItem("run-1:effect", "demo.step", "run-1"))))
        rule.onNodeWithText("demo.step (run-1:effect)").assertIsDisplayed()
        rule.onNodeWithText(WORKFLOWS_CLOSE_LABEL).performClick()
        assertEquals(listOf("dismissReview run-1:effect"), log)
    }

    @Test
    fun theEditorEditsTheNameAddsAStepAndSavesOrDiscards() {
        val draft = WorkflowDraft(name = "", steps = listOf(StepDraft("step1", "device")))
        showEditing(draft, listOf(AgentChoice("device", "Device Management")))
        rule.onNodeWithText(EDITOR_NAME_LABEL).performTextInput("Mine")
        rule.onNodeWithText(EDITOR_ADD_STEP_LABEL).performScrollTo().performClick()
        rule.onNodeWithText(EDITOR_SAVE_LABEL).performScrollTo().performClick()
        rule.onNodeWithText(EDITOR_CANCEL_LABEL).performScrollTo().performClick()
        assertEquals(listOf("change Mine/1", "change Mine/2", "save", "close"), log)
    }
}

class MemoryScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private val log = mutableListOf<String>()

    private val actions = MemoryActions(
        onOpen = { log += "open $it" },
        onDeleteEntry = { log += "deleteEntry ${it.id}" },
        onAskDeleteTier = { log += "askTier $it" },
        onAskDeleteAll = { log += "askAll" },
        onConfirm = { log += "confirm" },
        onCancelDelete = { log += "cancel" },
        onRemember = { text, tags -> log += "remember $text|$tags" },
        onApplyRetention = { log += "apply" },
        onRetention = { tier, days -> log += "retention $tier $days" },
    )

    private val summaries = listOf(
        TierSummary(MemoryTier.CONVERSATION, 3, 120),
        TierSummary(MemoryTier.LONG_TERM, 1, 2048),
        TierSummary(MemoryTier.EXECUTION, 0, 0),
    )

    private fun show(state: MemoryUiState) = rule.setContent {
        EdgeAgentTheme { MemoryScreen(state, {}, actions) }
    }

    @Test
    fun everyTierShowsItsCountAndSize() {
        show(MemoryUiState(summaries = summaries))
        rule.onNodeWithText("3 items, 120 B").assertIsDisplayed()
        rule.onNodeWithText("1 items, 2.0 KB").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("0 items, 0 B").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun anOpenTierListsItsEntriesAndEachCanBeDeleted() {
        val entry = MemoryEntry("m1", MemoryTier.LONG_TERM, "likes tea", 1L, 9)
        show(MemoryUiState(summaries = summaries, openTier = MemoryTier.LONG_TERM, entries = listOf(entry)))
        rule.onNodeWithText("likes tea").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Delete").performScrollTo().performClick()
        assertEquals(listOf("deleteEntry m1"), log)
    }

    @Test
    fun showItemsAndDeleteTierAreOfferedPerTier() {
        show(MemoryUiState(summaries = summaries))
        rule.onAllNodesWithText(MEMORY_VIEW_LABEL).assertCountEquals(3)
        rule.onAllNodesWithText(MEMORY_DELETE_TIER_LABEL).assertCountEquals(3)
    }

    @Test
    fun deletingNeedsAConfirmationAndNoChoiceHasADifferentEffect() {
        show(MemoryUiState(summaries = summaries, confirm = PendingDelete.Everything))
        rule.onNodeWithText("Delete everything the app remembers?").assertIsDisplayed()
        rule.onNodeWithText(MEMORY_KEEP_LABEL).performClick()
        rule.onNodeWithText(MEMORY_CONFIRM_LABEL).performClick()
        assertEquals(listOf("cancel", "confirm"), log)
    }

    @Test
    fun aTierDeleteNamesTheTierInItsQuestion() {
        show(MemoryUiState(summaries = summaries, confirm = PendingDelete.Tier(MemoryTier.CONVERSATION)))
        rule.onNodeWithText("Delete everything in Conversation?").assertIsDisplayed()
    }

    @Test
    fun deleteEverythingAndApplyRetentionAreOnTheScreen() {
        show(MemoryUiState(summaries = summaries))
        rule.onNodeWithText(MEMORY_APPLY_LABEL).performScrollTo().performClick()
        rule.onNodeWithText(MEMORY_DELETE_ALL_LABEL).performScrollTo().performClick()
        assertEquals(listOf("apply", "askAll"), log)
    }

    @Test
    fun somethingToRememberIsSentWithItsTagsAndTheFieldsClear() {
        show(MemoryUiState(summaries = summaries))
        rule.onNodeWithText(MEMORY_TEXT_LABEL).performScrollTo().performTextInput("likes tea")
        rule.onNodeWithText(MEMORY_TAGS_LABEL).performScrollTo().performTextInput("taste")
        // The words are both the card title and the button; the button is the second of the two.
        rule.onAllNodesWithText(MEMORY_REMEMBER_LABEL)[1].performScrollTo().performClick()
        assertEquals(listOf("remember likes tea|taste"), log)
    }

    @Test
    fun theRetentionChoiceForOneTierIsReported() {
        show(MemoryUiState(summaries = summaries, retention = RetentionSettings(7, null, 30)))
        rule.onNodeWithText(retentionLabel(MemoryTier.CONVERSATION, 1)).performScrollTo().performClick()
        rule.onNodeWithText(retentionLabel(MemoryTier.LONG_TERM, 90)).performScrollTo().performClick()
        assertEquals(listOf("retention CONVERSATION 1", "retention LONG_TERM 90"), log)
    }
}

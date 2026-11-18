package com.personal.edgeagent.presentation.workflows

import app.cash.turbine.ReceiveTurbine
import app.cash.turbine.test
import com.personal.edgeagent.core.testing.FakeAgentManagement
import com.personal.edgeagent.core.testing.FakeIdGenerator
import com.personal.edgeagent.core.testing.FakeWorkflowManager
import com.personal.edgeagent.core.testing.MainDispatcherRule
import com.personal.edgeagent.domain.agent.AgentDescriptor
import com.personal.edgeagent.domain.agent.StepCondition
import com.personal.edgeagent.domain.state.TaskStatus
import com.personal.edgeagent.domain.workflow.ReviewItem
import com.personal.edgeagent.domain.workflow.StepState
import com.personal.edgeagent.domain.workflow.WorkflowDefinition
import com.personal.edgeagent.domain.workflow.WorkflowRun
import com.personal.edgeagent.domain.workflow.WorkflowRunStatus
import com.personal.edgeagent.domain.workflow.WorkflowStep
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

private val DEVICE = AgentDescriptor(
    id = "device", displayName = "Device", purpose = "p", requiredCapabilities = emptySet(),
    allowedTools = emptySet(), usesInference = false, defaultPrompt = "",
)

private fun definition(id: String = "wf", builtIn: Boolean = false) = WorkflowDefinition(
    id, "Morning", "Checks things", 2, listOf(WorkflowStep("status", "device")), builtIn,
)

private fun run(status: WorkflowRunStatus, id: String = "run-1") = WorkflowRun(
    id, "wf", "Morning", status, 1L, null, null, definition(), "p",
)

class WorkflowDraftTest {
    @Test
    fun settingsLinesKeepTheirTypes() {
        val text = "action = status\ncount=10\nenabled=true\n\n  label=hello world "
        val params = WorkflowDrafts.parseParams(text).getOrThrow()
        assertEquals(JsonPrimitive("status"), params["action"])
        assertEquals(JsonPrimitive(10L), params["count"])
        assertEquals(JsonPrimitive(true), params["enabled"])
        assertEquals(JsonPrimitive("hello world"), params["label"])
    }

    @Test
    fun aLineWithoutAnEqualsSignIsExplained() {
        val failure = WorkflowDrafts.parseParams("just words").exceptionOrNull()
        assertTrue(failure!!.message!!.contains("name=value"))
    }

    @Test
    fun aDefinitionBecomesADraftAndBackWithNothingLost() {
        val original = WorkflowDefinition(
            "wf", "Flow", "about", 3,
            listOf(
                WorkflowStep("a", "device", params = WorkflowDrafts.parseParams("action=status").getOrThrow()),
                WorkflowStep(
                    "b", "notifications", setOf("a"), approvalCheckpoint = true,
                    condition = StepCondition.OutputEquals("a", "state", "low"),
                ),
                WorkflowStep("c", "device", setOf("a"), condition = StepCondition.Not(StepCondition.OutputExists("a",
                    "x"))),
                WorkflowStep("d", "device", setOf("a"), condition = StepCondition.OutputExists("a", "y")),
            ),
        )
        val back = WorkflowDrafts.toDefinition(WorkflowDrafts.of(original)) { "unused" }.getOrThrow()
        assertEquals(original, back)
    }

    @Test
    fun aNewDraftGetsAnIdAndAConditionNeedsItsTarget() {
        val draft = WorkflowDraft(name = " Mine ", steps = listOf(StepDraft("a", "device")))
        val made = WorkflowDrafts.toDefinition(draft) { "fresh-id" }.getOrThrow()
        assertEquals("fresh-id", made.id)
        assertEquals("Mine", made.name)
        val broken = draft.copy(steps = listOf(StepDraft("a", "device", condition = ConditionKind.EXISTS)))
        assertTrue(WorkflowDrafts.toDefinition(broken) { "x" }.exceptionOrNull()!!.message!!.contains("which step"))
    }
}

class WorkflowsViewModelTest {
    @get:Rule
    val mainRule = MainDispatcherRule()

    private val manager = FakeWorkflowManager(listOf(definition(), definition("builtin", builtIn = true)))
    private val viewModel by lazy { WorkflowsViewModel(manager, FakeAgentManagement(listOf(DEVICE)),
        FakeIdGenerator("new")) }

    private suspend fun ReceiveTurbine<WorkflowsUiState>.until(check: (WorkflowsUiState) -> Boolean): WorkflowsUiState {
        var state = awaitItem()
        while (!check(state)) state = awaitItem()
        return state
    }

    @Test
    fun theScreenListsWorkflowsRunsReviewsAndAgents() = runTest {
        manager.showRuns(listOf(run(WorkflowRunStatus.NEEDS_REVIEW)))
        manager.reviewItems = listOf(ReviewItem("p:send", "notifications", "p"))
        viewModel.state.test {
            val state = until {
                it.workflows.size == 2 && it.runs.isNotEmpty() && it.reviews.isNotEmpty() && it.agents.isNotEmpty()
            }
            assertEquals(listOf("device"), state.agents.map { it.id })
            assertEquals("p:send", state.reviews.single().taskId)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun runCancelDismissAndDeleteArePassedOn() = runTest {
        viewModel.run("wf")
        viewModel.cancel("run-1")
        viewModel.dismiss("run-1")
        viewModel.dismissReview("p:send")
        viewModel.delete("wf")
        assertEquals(listOf("start wf", "cancel run-1", "dismiss run-1", "dismissReview p:send", "delete wf"),
            manager.calls)
    }

    @Test
    fun openingARunShowsItsStepsAndTappingAgainHidesThem() = runTest {
        manager.showRuns(listOf(run(WorkflowRunStatus.SUCCEEDED)))
        manager.stepStates = listOf(StepState("status", "device", TaskStatus.SUCCEEDED, null))
        viewModel.state.test {
            until { it.runs.isNotEmpty() }
            viewModel.editing.toggleRun("run-1")
            val open = until { it.expandedRun == "run-1" && it.steps.isNotEmpty() }
            assertEquals("status", open.steps.single().stepId)
            viewModel.editing.toggleRun("run-1")
            until { it.expandedRun == null && it.steps.isEmpty() }
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun aNewWorkflowIsBuiltInTheFormAndSaved() = runTest {
        viewModel.editing.newWorkflow()
        viewModel.editing.change(WorkflowDraft(name = "Mine", steps = listOf(StepDraft("a", "device",
            paramsText = "action=status"))))
        viewModel.save()
        assertEquals(listOf("save Mine"), manager.calls)
        viewModel.state.test {
            val state = until { it.workflows.any { w -> w.name == "Mine" } }
            assertNull("the form closes after a save", state.editor)
            assertEquals("Saved", state.message)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun aProblemFoundOnSaveIsShownAndTheFormStaysOpen() = runTest {
        manager.saveProblem = "Step 'a' waits for a step that does not exist"
        viewModel.editing.newWorkflow()
        viewModel.editing.change(WorkflowDraft(name = "Mine", steps = listOf(StepDraft("a", "device"))))
        viewModel.save()
        viewModel.state.test {
            val state = until { it.message != null }
            assertEquals("Step 'a' waits for a step that does not exist", state.message)
            assertEquals("Mine", state.editor?.name)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun aDraftThatCannotBeReadIsExplainedWithoutAskingTheManager() = runTest {
        viewModel.editing.newWorkflow()
        viewModel.editing.change(WorkflowDraft(name = "Mine", steps = listOf(StepDraft("a", "device",
            paramsText = "oops"))))
        viewModel.save()
        assertTrue(manager.calls.isEmpty())
        viewModel.state.test {
            assertTrue(until { it.message != null }.message!!.contains("name=value"))
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun duplicatingABuiltInWorkflowStartsANewDraftWithoutItsId() = runTest {
        viewModel.editing.duplicate(definition("builtin", builtIn = true))
        viewModel.state.test {
            val state = until { it.editor != null }
            assertNull(state.editor!!.id)
            assertEquals("Morning (copy)", state.editor!!.name)
            assertEquals(1, state.editor!!.version)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun editingFillsTheFormAndClosingItDiscardsTheChanges() = runTest {
        viewModel.editing.edit(definition())
        viewModel.state.test {
            assertEquals("wf", until { it.editor != null }.editor!!.id)
            viewModel.editing.close()
            until { it.editor == null }
            cancelAndIgnoreRemainingEvents()
        }
    }
}

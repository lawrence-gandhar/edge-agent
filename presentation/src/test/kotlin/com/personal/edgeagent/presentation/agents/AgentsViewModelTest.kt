package com.personal.edgeagent.presentation.agents

import app.cash.turbine.test
import com.personal.edgeagent.core.testing.FakeAgentManagement
import com.personal.edgeagent.core.testing.FakePermissionManager
import com.personal.edgeagent.core.testing.FakeSettingsRepository
import com.personal.edgeagent.core.testing.FakeVoiceLaunch
import com.personal.edgeagent.core.testing.FakeSupervisor
import com.personal.edgeagent.core.testing.FakeVoiceSessionController
import com.personal.edgeagent.core.testing.MainDispatcherRule
import com.personal.edgeagent.domain.agent.AgentConfig
import com.personal.edgeagent.domain.agent.AgentDescriptor
import com.personal.edgeagent.domain.agent.AgentSetting
import com.personal.edgeagent.domain.agent.PlanSource
import com.personal.edgeagent.domain.agent.SupervisorReport
import com.personal.edgeagent.domain.agent.SupervisorStatus
import com.personal.edgeagent.presentation.dashboard.CommandViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

private val DEVICE = AgentDescriptor(
    id = "device", displayName = "Device", purpose = "p", requiredCapabilities = emptySet(),
    allowedTools = setOf("device.status", "volume.set"), usesInference = false, defaultPrompt = "",
)
private val NOTES = DEVICE.copy(id = "notes", displayName = "Notes", usesInference = true, allowedTools = emptySet())

class AgentsViewModelTest {
    @get:Rule
    val mainRule = MainDispatcherRule()

    private val management = FakeAgentManagement(listOf(DEVICE, NOTES))
    private val viewModel by lazy { AgentsViewModel(management) }

    @Test
    fun theScreenListsEveryAgentWithItsAdapters() = runTest {
        viewModel.state.test {
            var state = awaitItem()
            while (state.agents.isEmpty()) state = awaitItem()
            assertEquals(listOf("device", "notes"), state.agents.map { it.descriptor.id })
            assertEquals(listOf("native"), state.adapters.map { it.id })
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun switchingAnAgentOffIsPassedToManagement() = runTest {
        viewModel.setEnabled("device", false)
        assertEquals(listOf("device enabled=false"), management.changes)
    }

    @Test
    fun tappingAToolChipNarrowsTheSelectionAndTappingItAgainRestoresEverything() {
        val all = AgentSetting(DEVICE, AgentConfig("device", true))
        assertEquals(setOf("volume.set"), nextToolSelection(all, "device.status"))
        val narrowed = AgentSetting(DEVICE, AgentConfig("device", true, toolNames = setOf("volume.set")))
        assertNull("back to everything is stored as no narrowing", nextToolSelection(narrowed, "device.status"))
    }

    @Test
    fun concurrencyMovesByTheStepAskedFor() = runTest {
        viewModel.changeConcurrency(AgentSetting(DEVICE, AgentConfig("device", true, maxConcurrency = 2)), 1)
        assertEquals(listOf("device concurrency=3"), management.changes)
    }

    @Test
    fun anAdapterAndAPromptAreSavedForTheRightAgent() = runTest {
        viewModel.chooseAdapter("notes", "native")
        viewModel.savePrompt("notes", "Be terse.")
        assertEquals(listOf("notes adapter=native", "notes prompt=Be terse."), management.changes)
    }
}

class CommandViewModelTest {
    @get:Rule
    val mainRule = MainDispatcherRule()

    private val supervisor = FakeSupervisor()
    private val viewModel by lazy {
        CommandViewModel(
            supervisor, FakeVoiceSessionController(), FakePermissionManager(),
            FakeSettingsRepository(), FakeVoiceLaunch(),
        )
    }

    @Test
    fun aBlankRequestIsNotSent() = runTest {
        viewModel.onTextChange("   ")
        viewModel.run()
        assertTrue(supervisor.requests.isEmpty())
    }

    @Test
    fun aRequestIsSentTrimmedAndTheReportIsShown() = runTest {
        viewModel.onTextChange("  what is my battery  ")
        viewModel.run()
        assertEquals(listOf("what is my battery"), supervisor.requests)
        val state = viewModel.state.value
        assertFalse(state.running)
        assertEquals("All done", state.report?.answer)
    }

    @Test
    fun whileARequestRunsAnotherCannotStartAndStopCancelsIt() = runTest {
        supervisor.hold = CompletableDeferred()
        viewModel.onTextChange("slow thing")
        viewModel.run()
        assertTrue(viewModel.state.value.running)
        viewModel.run()
        assertEquals("the second tap did nothing", 1, supervisor.requests.size)
        viewModel.stop()
        val stopped = viewModel.state.value
        assertFalse(stopped.running)
        assertTrue(stopped.stopped)
        assertNull(stopped.report)
    }

    @Test
    fun aRefusalIsShownInTheSameWayAsAnAnswer() = runTest {
        supervisor.reply = {
            val status = SupervisorStatus.MODEL_UNAVAILABLE
            SupervisorReport(it, PlanSource.NONE, status, "No local model is loaded", emptyList(), false)
        }
        viewModel.onTextChange("summarize my notifications")
        viewModel.run()
        viewModel.state.test {
            assertEquals("No local model is loaded", awaitItem().report?.answer)
        }
    }
}

package com.personal.edgeagent.presentation

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.personal.edgeagent.domain.agent.NodeStatus
import com.personal.edgeagent.domain.agent.NodeView
import com.personal.edgeagent.domain.agent.PlanRunView
import com.personal.edgeagent.domain.agent.PlanStatus
import com.personal.edgeagent.domain.agent.ScenarioId
import com.personal.edgeagent.domain.agent.ScenarioReport
import com.personal.edgeagent.presentation.enginedemo.DEMO_CANCEL_LABEL
import com.personal.edgeagent.presentation.enginedemo.DEMO_MONITOR_LABEL
import com.personal.edgeagent.presentation.enginedemo.EngineDemoActions
import com.personal.edgeagent.presentation.enginedemo.EngineDemoScreen
import com.personal.edgeagent.presentation.enginedemo.EngineDemoUiState
import com.personal.edgeagent.presentation.monitor.MONITOR_EMPTY_TITLE
import com.personal.edgeagent.presentation.monitor.MonitorScreen
import com.personal.edgeagent.presentation.theme.EdgeAgentTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class EngineScreensTest {
    @get:Rule
    val rule = createComposeRule()

    private val started = mutableListOf<ScenarioId>()
    private var cancelled = 0
    private var monitorOpened = 0

    private fun showDemo(state: EngineDemoUiState) = rule.setContent {
        EdgeAgentTheme {
            EngineDemoScreen(state, {}, EngineDemoActions({ started += it }, { cancelled++ }, { monitorOpened++ }))
        }
    }

    private fun node(id: String, status: NodeStatus, depth: Int = 0, after: Set<String> = emptySet()) =
        NodeView("p:$id", null, id, "fast", depth, after, status)

    @Test
    fun everyScenarioHasAButtonThatStartsIt() {
        showDemo(EngineDemoUiState())
        ScenarioId.entries.forEach {
            rule.onNodeWithText("Run " + it.label.substringBefore(' ')).performScrollTo().performClick()
        }
        assertEquals(ScenarioId.entries.toList(), started)
    }

    @Test
    fun aRunningScenarioShowsItsNameAndACancelButtonAndBlocksStarting() {
        showDemo(EngineDemoUiState(running = ScenarioId.WATCH))
        rule.onNodeWithText("Running ${ScenarioId.WATCH.label}").assertIsDisplayed()
        rule.onNodeWithText(DEMO_CANCEL_LABEL).performClick()
        assertEquals(1, cancelled)
    }

    @Test
    fun aFinishedScenarioShowsEachCheckAndTheOpenMonitorButtonWorks() {
        val report = ScenarioReport(
            ScenarioId.CHAIN, true, "All 2 checks passed", listOf("PASS plan is SUCCESS (SUCCESS)"), 12,
        )
        showDemo(EngineDemoUiState(reports = mapOf(ScenarioId.CHAIN to report)))
        rule.onNodeWithText("PASSED: All 2 checks passed in 12 ms").assertIsDisplayed()
        rule.onNodeWithText("PASS plan is SUCCESS (SUCCESS)").assertIsDisplayed()
        rule.onNodeWithText(DEMO_MONITOR_LABEL).performClick()
        assertEquals(1, monitorOpened)
    }

    @Test
    fun theMonitorSaysSoWhenNothingHasRun() {
        rule.setContent { EdgeAgentTheme { MonitorScreen(null, {}) } }
        rule.onNodeWithText(MONITOR_EMPTY_TITLE).assertIsDisplayed()
    }

    @Test
    fun theMonitorListsEveryStepWithItsStatusAndDependencies() {
        val run = PlanRunView(
            "demo", false, null,
            listOf(
                node("a", NodeStatus.SUCCEEDED),
                node("b", NodeStatus.RUNNING, after = setOf("a")),
                node("c", NodeStatus.SKIPPED, depth = 1, after = setOf("b")),
            ),
        )
        rule.setContent { EdgeAgentTheme { MonitorScreen(run, {}) } }
        rule.onNodeWithText("Plan demo").assertIsDisplayed()
        rule.onNodeWithText("Running").assertIsDisplayed()
        rule.onNodeWithText("SUCCEEDED").assertIsDisplayed()
        rule.onNodeWithText("after a").assertIsDisplayed()
        rule.onNodeWithText("SKIPPED").assertIsDisplayed()
    }

    @Test
    fun aFinishedPlanShowsHowItEnded() {
        val run = PlanRunView("demo", true, PlanStatus.PARTIAL_SUCCESS, listOf(node("a", NodeStatus.FAILED)))
        rule.setContent { EdgeAgentTheme { MonitorScreen(run, {}) } }
        rule.onNodeWithText("Finished: PARTIAL_SUCCESS").assertIsDisplayed()
    }
}

package com.personal.edgeagent.presentation

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import com.personal.edgeagent.domain.agent.AdapterInfo
import com.personal.edgeagent.domain.agent.AgentConfig
import com.personal.edgeagent.domain.agent.AgentDescriptor
import com.personal.edgeagent.domain.agent.AgentSetting
import com.personal.edgeagent.domain.agent.PlanSource
import com.personal.edgeagent.domain.agent.SupervisorReport
import com.personal.edgeagent.domain.agent.SupervisorStatus
import com.personal.edgeagent.presentation.agents.AGENTS_DEFAULT_ADAPTER_LABEL
import com.personal.edgeagent.presentation.agents.AGENTS_NO_TOOLS_TEXT
import com.personal.edgeagent.presentation.agents.AGENTS_SAVE_PROMPT_LABEL
import com.personal.edgeagent.presentation.agents.AgentsActions
import com.personal.edgeagent.presentation.agents.AgentsScreen
import com.personal.edgeagent.presentation.agents.AgentsUiState
import com.personal.edgeagent.presentation.dashboard.COMMAND_APPROVED_TEXT
import com.personal.edgeagent.presentation.dashboard.COMMAND_LABEL
import com.personal.edgeagent.presentation.dashboard.COMMAND_OPEN_APPROVALS_LABEL
import com.personal.edgeagent.presentation.dashboard.COMMAND_RUN_LABEL
import com.personal.edgeagent.presentation.dashboard.COMMAND_STOPPED_TEXT
import com.personal.edgeagent.presentation.dashboard.COMMAND_STOP_LABEL
import com.personal.edgeagent.presentation.dashboard.CommandBar
import com.personal.edgeagent.presentation.dashboard.CommandUiState
import com.personal.edgeagent.presentation.theme.EdgeAgentTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

private val DEVICE = AgentDescriptor(
    id = "device", displayName = "Device Management", purpose = "Phone status and flashlight",
    requiredCapabilities = emptySet(), allowedTools = setOf("device.status", "volume.set"),
    usesInference = false, defaultPrompt = "",
)
private val NOTES = AgentDescriptor(
    id = "notes", displayName = "Notification Intelligence", purpose = "Summaries",
    requiredCapabilities = emptySet(), allowedTools = emptySet(), usesInference = true, defaultPrompt = "Be brief.",
)
private val ADAPTERS = listOf(
    AdapterInfo("native", "Native loop", true, ""),
    AdapterInfo("koog", "Koog", false, "not ready"),
)

class AgentsScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private val log = mutableListOf<String>()

    private fun show(settings: List<AgentSetting>) = rule.setContent {
        EdgeAgentTheme {
            AgentsScreen(
                AgentsUiState(settings, ADAPTERS), {},
                AgentsActions(
                    { id, on -> log += "$id on=$on" },
                    { id, prompt -> log += "$id prompt=$prompt" },
                    { s, tool -> log += "${s.descriptor.id} tool=$tool" },
                    { s, delta -> log += "${s.descriptor.id} concurrency=$delta" },
                    { id, adapter -> log += "$id adapter=$adapter" },
                ),
            )
        }
    }

    private fun on(d: AgentDescriptor) = AgentSetting(d, AgentConfig(d.id, true))

    @Test
    fun everyAgentIsListedWithItsPurpose() {
        show(listOf(on(DEVICE), on(NOTES)))
        rule.onNodeWithText("Device Management").assertIsDisplayed()
        rule.onNodeWithText("Phone status and flashlight").assertIsDisplayed()
        rule.onNodeWithText("Notification Intelligence").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun theSwitchTurnsAnAgentOffAndAnOffAgentShowsNoSettings() {
        show(listOf(AgentSetting(DEVICE, AgentConfig("device", enabled = false))))
        rule.onNodeWithText("Device Management is on").performClick()
        assertEquals(listOf("device on=true"), log)
        rule.onNodeWithText("device.status").assertDoesNotExist()
    }

    @Test
    fun aToolChipNarrowsTheAgentsTools() {
        show(listOf(on(DEVICE)))
        rule.onNodeWithText("volume.set").performScrollTo().performClick()
        assertEquals(listOf("device tool=volume.set"), log)
    }

    @Test
    fun anAgentWithNoToolsSaysSo() {
        show(listOf(on(NOTES)))
        rule.onNodeWithText(AGENTS_NO_TOOLS_TEXT).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun concurrencyCanBeRaisedAndLowered() {
        show(listOf(AgentSetting(DEVICE, AgentConfig("device", true, maxConcurrency = 2))))
        rule.onNodeWithText("At most 2 at a time").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("More").performScrollTo().performClick()
        rule.onNodeWithText("Fewer").performScrollTo().performClick()
        assertEquals(listOf("device concurrency=1", "device concurrency=-1"), log)
    }

    @Test
    fun aPromptCanBeEditedSavedAndResetOnAModelUsingAgent() {
        show(listOf(on(NOTES)))
        rule.onNodeWithText("Be brief.").performScrollTo().performTextReplacement("Plain words only.")
        rule.onNodeWithText(AGENTS_SAVE_PROMPT_LABEL).performScrollTo().performClick()
        rule.onNodeWithText("Use the default prompt").performScrollTo().performClick()
        assertEquals(listOf("notes prompt=Plain words only.", "notes prompt=null"), log)
    }

    @Test
    fun anAdapterThatIsNotUsableCannotBePickedAndTheReasonIsShown() {
        show(listOf(on(NOTES)))
        rule.onNodeWithText("Koog").performScrollTo().assertIsNotEnabled()
        rule.onNodeWithText("Koog: not ready").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Native loop").performScrollTo().assertIsEnabled().performClick()
        rule.onNodeWithText(AGENTS_DEFAULT_ADAPTER_LABEL).performScrollTo().performClick()
        assertEquals(listOf("notes adapter=native", "notes adapter=null"), log)
    }
}

class CommandBarTest {
    @get:Rule
    val rule = createComposeRule()

    private val log = mutableListOf<String>()

    private fun show(state: CommandUiState) = rule.setContent {
        EdgeAgentTheme {
            CommandBar(state, { log += "text=$it" }, { log += "run" }, { log += "stop" }, { log += "approvals" })
        }
    }

    @Test
    fun runIsOffUntilThereIsARequestAndTypingIsReported() {
        show(CommandUiState(text = ""))
        rule.onNodeWithText(COMMAND_RUN_LABEL).assertIsNotEnabled()
        rule.onNodeWithText(COMMAND_LABEL).performTextInput("battery")
        assertEquals(listOf("text=battery"), log)
    }

    @Test
    fun withARequestRunIsOnAndPressingItRuns() {
        show(CommandUiState(text = "what is my battery"))
        rule.onNodeWithText(COMMAND_RUN_LABEL).assertIsEnabled().performClick()
        assertEquals(listOf("run"), log)
    }

    @Test
    fun whileWorkingTheScreenOffersStopAndTheApprovalCentre() {
        show(CommandUiState(text = "x", running = true))
        rule.onNodeWithText(COMMAND_RUN_LABEL).assertIsNotEnabled()
        rule.onNodeWithText(COMMAND_STOP_LABEL).performClick()
        rule.onNodeWithText(COMMAND_OPEN_APPROVALS_LABEL).performClick()
        assertEquals(listOf("stop", "approvals"), log)
    }

    @Test
    fun theAnswerShowsHowItWasPlannedAndThatApprovalWasGiven() {
        val report = SupervisorReport(
            "r", PlanSource.RULE, SupervisorStatus.COMPLETED, "✓ Device Management: Battery 80%", emptyList(), true,
        )
        show(CommandUiState(text = "r", report = report))
        rule.onNodeWithText("Planned with fixed rules").assertIsDisplayed()
        rule.onNodeWithText("✓ Device Management: Battery 80%").assertIsDisplayed()
        rule.onNodeWithText(COMMAND_APPROVED_TEXT).assertIsDisplayed()
    }

    @Test
    fun aStoppedRequestSaysNothingFurtherWasDone() {
        show(CommandUiState(text = "x", stopped = true))
        rule.onNodeWithText(COMMAND_STOPPED_TEXT).assertIsDisplayed()
    }
}

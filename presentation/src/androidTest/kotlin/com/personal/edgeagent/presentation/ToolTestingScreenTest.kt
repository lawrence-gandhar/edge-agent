package com.personal.edgeagent.presentation

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import com.personal.edgeagent.domain.SettingsTarget
import com.personal.edgeagent.presentation.theme.EdgeAgentTheme
import com.personal.edgeagent.domain.security.ApprovalId
import com.personal.edgeagent.domain.security.ApprovalStatus
import com.personal.edgeagent.presentation.tooltesting.TOOL_CANCEL_LABEL
import com.personal.edgeagent.presentation.tooltesting.TOOL_DELAY_LABEL
import com.personal.edgeagent.presentation.tooltesting.TOOL_LIST_TAG
import com.personal.edgeagent.presentation.tooltesting.TOOL_OPEN_APPROVALS_LABEL
import com.personal.edgeagent.presentation.tooltesting.TOOL_RUN_APPROVED_LABEL
import com.personal.edgeagent.presentation.tooltesting.ToolCommand
import com.personal.edgeagent.presentation.tooltesting.ToolTestingScreen
import com.personal.edgeagent.presentation.tooltesting.ToolTestingUiState
import com.personal.edgeagent.presentation.tooltesting.WaitingActions
import com.personal.edgeagent.presentation.tooltesting.WaitingForApproval
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ToolTestingScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private val commands = mutableListOf<ToolCommand>()
    private var runApproved = 0
    private var openApprovals = 0
    private var cancelled = 0
    private var delayed: Boolean? = null
    private val settings = mutableListOf<SettingsTarget>()

    private fun show(state: ToolTestingUiState = ToolTestingUiState()) {
        rule.setContent {
            EdgeAgentTheme {
                ToolTestingScreen(
                    state = state,
                    onBack = {},
                    onRun = { commands += it },
                    onDelayed = { delayed = it },
                    actions = WaitingActions(
                        onOpenApprovals = { openApprovals++ },
                        onRunApproved = { runApproved++ },
                        onCancel = { cancelled++ },
                    ),
                    onOpenSettings = { settings += it },
                )
            }
        }
    }

    private fun click(label: String) {
        rule.onNodeWithTag(TOOL_LIST_TAG).performScrollToNode(hasText(label))
        rule.onNodeWithText(label).performClick()
    }

    @Test
    fun showsTheLatestOutputInTheResultCard() {
        show(ToolTestingUiState(output = """{"pkg":"com.android.settings"}"""))
        rule.onNodeWithText("""{"pkg":"com.android.settings"}""").assertIsDisplayed()
        rule.onNodeWithText("Result").assertIsDisplayed()
    }

    @Test
    fun resultStaysVisibleWhileTheControlsAreScrolledFarDown() {
        show(ToolTestingUiState(output = "visible result"))
        rule.onNodeWithTag(TOOL_LIST_TAG).performScrollToNode(hasText("Panel: WIFI"))
        rule.onNodeWithText("visible result").assertIsDisplayed()
    }

    @Test
    fun runningStateIsVisible() {
        show(ToolTestingUiState(running = true))
        rule.onNodeWithText("Running...").assertIsDisplayed()
    }

    @Test
    fun everyModuleButtonDispatchesItsCommand() {
        show()
        click("Read screen")
        click("Device status")
        click("Open app")
        click("Read recent notifications")
        click("Flashlight on")
        click("Panel: WIFI")
        click("BACK")
        assertEquals(
            listOf(
                ToolCommand.ReadScreen, ToolCommand.DeviceStatus, ToolCommand.OpenApp(""),
                ToolCommand.ReadNotifications("10", ""), ToolCommand.Flashlight(true), ToolCommand.OpenPanel("WIFI"),
                ToolCommand.Global("BACK"),
            ),
            commands,
        )
    }

    @Test
    fun settingsShortcutsOpenTheRightSystemScreens() {
        show()
        click("Open accessibility settings")
        click("Open notification access settings")
        assertEquals(listOf(SettingsTarget.ACCESSIBILITY, SettingsTarget.NOTIFICATION_ACCESS), settings)
    }

    @Test
    fun delaySwitchReportsItsNewValue() {
        show()
        rule.onNodeWithText(TOOL_DELAY_LABEL).assertIsDisplayed()
        rule.onNode(isToggleable()).performClick()
        assertEquals(true, delayed)
    }

    private fun waiting(status: ApprovalStatus?) = ToolTestingUiState(
        waiting = WaitingForApproval(ToolCommand.Click("Send"), "key", ApprovalId("r1"), status),
    )

    @Test
    fun aPendingRequestSendsThePersonToTheApprovalCentreAndCannotBeRunYet() {
        show(waiting(ApprovalStatus.PENDING))
        rule.onNodeWithText("Needs your approval").assertIsDisplayed()
        rule.onNodeWithText("Waiting for you to decide in the Approval Centre.").assertIsDisplayed()
        rule.onNodeWithText(TOOL_RUN_APPROVED_LABEL).assertIsNotEnabled()
        rule.onNodeWithText(TOOL_OPEN_APPROVALS_LABEL).performClick()
        assertEquals(1, openApprovals)
        assertEquals(0, runApproved)
    }

    @Test
    fun anApprovedRequestCanBeRunAndAWaitingCallCanBeCancelled() {
        show(waiting(ApprovalStatus.APPROVED))
        rule.onNodeWithText(TOOL_RUN_APPROVED_LABEL).assertIsEnabled()
        rule.onNodeWithText(TOOL_RUN_APPROVED_LABEL).performClick()
        rule.onNodeWithText(TOOL_CANCEL_LABEL).performClick()
        assertEquals(1, runApproved)
        assertEquals(1, cancelled)
    }

    @Test
    fun aDeniedOrExpiredRequestCannotBeRunAndSaysWhy() {
        show(waiting(ApprovalStatus.DENIED))
        rule.onNodeWithText("You denied this request. Nothing was done.").assertIsDisplayed()
        rule.onNodeWithText(TOOL_RUN_APPROVED_LABEL).assertIsNotEnabled()
    }

    @Test
    fun noWaitingCardWithoutAParkedCall() {
        show()
        assertTrue(rule.onAllNodes(hasText("Needs your approval")).fetchSemanticsNodes().isEmpty())
    }
}

package com.personal.edgeagent.presentation

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.personal.edgeagent.domain.security.ApprovalRequest
import com.personal.edgeagent.domain.security.ApprovalStatus
import com.personal.edgeagent.domain.security.AuditEntry
import com.personal.edgeagent.domain.security.AuditOutcome
import com.personal.edgeagent.domain.security.RiskLevel
import com.personal.edgeagent.presentation.approvals.APPROVE_LABEL
import com.personal.edgeagent.presentation.approvals.ApprovalActions
import com.personal.edgeagent.presentation.approvals.ApprovalsScreen
import com.personal.edgeagent.presentation.approvals.ApprovalsUiState
import com.personal.edgeagent.presentation.approvals.BACK_TO_REVIEW_LABEL
import com.personal.edgeagent.presentation.approvals.CONFIRM_LABEL
import com.personal.edgeagent.presentation.approvals.DENY_LABEL
import com.personal.edgeagent.presentation.approvals.DETAILS_LABEL
import com.personal.edgeagent.presentation.approvals.TAB_AUDIT
import com.personal.edgeagent.presentation.approvals.TAB_HISTORY
import com.personal.edgeagent.presentation.theme.EdgeAgentTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.Instant

class ApprovalsScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private val approved = mutableListOf<String>()
    private val denied = mutableListOf<String>()
    private val start = Instant.parse("2026-01-01T00:00:00Z")

    private fun request(id: String, risk: RiskLevel, status: ApprovalStatus = ApprovalStatus.PENDING) = ApprovalRequest(
        id = com.personal.edgeagent.domain.security.ApprovalId(id), taskId = "task", agentId = "manual-test",
        toolName = "notifications.reply", argsDigest = "d", displaySummary = "Send the reply \"hi\" to notification k",
        argsJson = "{\"text\":\"hi\"}", risk = risk, createdAt = start, expiresAt = start.plusSeconds(102),
        status = status, nonce = "n-$id",
    )

    private fun show(state: ApprovalsUiState) {
        rule.setContent {
            EdgeAgentTheme {
                ApprovalsScreen(
                    state = state,
                    onBack = {},
                    actions = ApprovalActions({ approved += it.id.value }, { denied += it.id.value }),
                )
            }
        }
    }

    @Test
    fun anEmptyCentreSaysNothingIsWaiting() {
        show(ApprovalsUiState())
        rule.onNodeWithText("Nothing waiting").assertIsDisplayed()
    }

    @Test
    fun aPendingRequestShowsRiskAgentSummaryAndACountdown() {
        show(ApprovalsUiState(pending = listOf(request("r1", RiskLevel.HIGH)), nowMillis = start.toEpochMilli()))
        rule.onNodeWithText("notifications.reply").assertIsDisplayed()
        rule.onNodeWithText("High").assertIsDisplayed()
        rule.onNodeWithText("Agent: manual-test").assertIsDisplayed()
        rule.onNodeWithText("Expires 1:42").assertIsDisplayed()
        rule.onNodeWithText("Send the reply \"hi\" to notification k").assertIsDisplayed()
    }

    @Test
    fun aRequestPastItsTimeShowsAsExpired() {
        val late = start.plusSeconds(200).toEpochMilli()
        show(ApprovalsUiState(pending = listOf(request("r1", RiskLevel.HIGH)), nowMillis = late))
        rule.onNodeWithText("Expires expired").assertIsDisplayed()
    }

    @Test
    fun argumentsAreHiddenUntilExpanded() {
        show(ApprovalsUiState(pending = listOf(request("r1", RiskLevel.HIGH)), nowMillis = start.toEpochMilli()))
        assertTrue(rule.onAllNodes(hasText("{\"text\":\"hi\"}")).fetchSemanticsNodes().isEmpty())
        rule.onNodeWithText(DETAILS_LABEL).performClick()
        rule.onNodeWithText("{\"text\":\"hi\"}").assertIsDisplayed()
    }

    @Test
    fun denyIsOneTap() {
        show(ApprovalsUiState(pending = listOf(request("r1", RiskLevel.HIGH)), nowMillis = start.toEpochMilli()))
        rule.onNodeWithText(DENY_LABEL).performClick()
        assertEquals(listOf("r1"), denied)
        assertTrue(approved.isEmpty())
    }

    @Test
    fun approvingAHighRiskRequestNeedsADeliberateSecondTap() {
        show(ApprovalsUiState(pending = listOf(request("r1", RiskLevel.HIGH)), nowMillis = start.toEpochMilli()))
        rule.onNodeWithText(APPROVE_LABEL).performClick()
        assertTrue(approved.isEmpty())
        rule.onNodeWithText("Approve this high-risk action?").assertIsDisplayed()
        rule.onNodeWithText(BACK_TO_REVIEW_LABEL).performClick()
        assertTrue(approved.isEmpty())
        rule.onNodeWithText(APPROVE_LABEL).performClick()
        rule.onNodeWithText(CONFIRM_LABEL).performClick()
        assertEquals(listOf("r1"), approved)
    }

    @Test
    fun aMediumRiskRequestIsApprovedWithASingleTap() {
        show(ApprovalsUiState(pending = listOf(request("r1", RiskLevel.MEDIUM)), nowMillis = start.toEpochMilli()))
        rule.onNodeWithText(APPROVE_LABEL).performClick()
        assertEquals(listOf("r1"), approved)
    }

    @Test
    fun historyListsDecidedRequestsWithTheirStatus() {
        val used = request("r2", RiskLevel.HIGH, ApprovalStatus.CONSUMED)
        show(ApprovalsUiState(history = listOf(used)))
        rule.onNodeWithText(TAB_HISTORY).performClick()
        rule.onNodeWithText("notifications.reply  -  consumed").assertIsDisplayed()
    }

    @Test
    fun auditTabListsEveryOutcomeWithItsReason() {
        val entry = AuditEntry(
            start, "t", "a", "ui.click", "d", RiskLevel.CRITICAL, AuditOutcome.POLICY_DENIED, null, "policy", id = 1,
        )
        show(ApprovalsUiState(audit = listOf(entry)))
        rule.onNodeWithText(TAB_AUDIT).performClick()
        rule.onNode(hasText("policy denied", substring = true)).assertIsDisplayed()
        rule.onNodeWithText("Critical risk: policy").assertIsDisplayed()
    }

    @Test
    fun aMessageFromTheResolverIsShown() {
        show(ApprovalsUiState(message = "The request has expired"))
        rule.onNodeWithText("The request has expired").assertIsDisplayed()
    }
}

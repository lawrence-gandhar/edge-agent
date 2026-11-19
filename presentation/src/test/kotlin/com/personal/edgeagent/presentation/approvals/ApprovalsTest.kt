package com.personal.edgeagent.presentation.approvals

import app.cash.turbine.ReceiveTurbine
import app.cash.turbine.test
import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.testing.FakeApprovalResolver
import com.personal.edgeagent.core.testing.FakeTimeProvider
import com.personal.edgeagent.core.testing.InMemoryStandingApprovals
import com.personal.edgeagent.core.testing.MainDispatcherRule
import com.personal.edgeagent.domain.security.ApprovalDecision
import com.personal.edgeagent.domain.security.ApprovalId
import com.personal.edgeagent.domain.security.ApprovalRequest
import com.personal.edgeagent.domain.security.ApprovalStatus
import com.personal.edgeagent.domain.security.AuditEntry
import com.personal.edgeagent.domain.security.AuditHistory
import com.personal.edgeagent.domain.security.AuditOutcome
import com.personal.edgeagent.domain.security.RiskLevel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.Instant

fun anApprovalRequest(
    id: String = "r1",
    risk: RiskLevel = RiskLevel.HIGH,
    status: ApprovalStatus = ApprovalStatus.PENDING,
    expiresAt: Instant = Instant.parse("2026-01-01T00:02:00Z"),
) = ApprovalRequest(
    id = ApprovalId(id), taskId = "task", agentId = "manual-test", toolName = "notifications.reply",
    argsDigest = "digest", displaySummary = "Send the reply \"hi\" to notification k", argsJson = "{\"text\":\"hi\"}",
    risk = risk, createdAt = Instant.parse("2026-01-01T00:00:00Z"), expiresAt = expiresAt, status = status,
    nonce = "nonce-$id",
)

/** Skips states until one matches: the combined flow emits as each of its inputs settles. */
private suspend fun <T> ReceiveTurbine<T>.awaitUntil(matches: (T) -> Boolean): T {
    while (true) {
        val item = awaitItem()
        if (matches(item)) return item
    }
}

class ApprovalsTest {
    @get:Rule
    val mainRule = MainDispatcherRule()

    private val resolver = FakeApprovalResolver(listOf(anApprovalRequest()))
    private val audit = MutableStateFlow(emptyList<AuditEntry>())
    private val time = FakeTimeProvider()

    private val standing = InMemoryStandingApprovals()

    private fun viewModel() = ApprovalViewModel(resolver, AuditHistory { audit }, time, standing)

    @Test
    fun countdownShowsMinutesAndSecondsThenExpired() {
        assertEquals("1:42", countdownText(expiresAtMillis = 102_000, nowMillis = 0))
        assertEquals("0:05", countdownText(5_000, 0))
        assertEquals("expired", countdownText(0, 0))
        assertEquals("expired", countdownText(1_000, 5_000))
    }

    @Test
    fun onlyHighAndCriticalRequestsNeedAConfirmationTap() {
        assertTrue(anApprovalRequest(risk = RiskLevel.HIGH).needsConfirmation())
        assertTrue(anApprovalRequest(risk = RiskLevel.CRITICAL).needsConfirmation())
        assertFalse(anApprovalRequest(risk = RiskLevel.MEDIUM).needsConfirmation())
    }

    @Test
    fun theStateCombinesPendingHistoryAuditAndTheClock() = runTest(mainRule.dispatcher) {
        resolver.historyList.value = listOf(anApprovalRequest("old", status = ApprovalStatus.CONSUMED))
        audit.value = listOf(
            AuditEntry(
                Instant.EPOCH, "t", "a", "ui.click", "d", RiskLevel.MEDIUM, AuditOutcome.EXECUTED, null, "ok", id = 1,
            ),
        )
        viewModel().state.test {
            val ready = awaitUntil { it.pending.isNotEmpty() && it.audit.isNotEmpty() }
            assertEquals(listOf("r1"), ready.pending.map { it.id.value })
            assertEquals(listOf("old"), ready.history.map { it.id.value })
            assertEquals(time.now().toEpochMilli(), ready.nowMillis)
            cancelAndIgnoreRemainingEvents()
        }
        assertTrue(resolver.sweeps >= 1)
    }

    @Test
    fun approveAlwaysApprovesAndRemembersTheKind() = runTest(mainRule.dispatcher) {
        val viewModel = viewModel()
        viewModel.approveAlways(anApprovalRequest())
        assertEquals(listOf(Triple(ApprovalId("r1"), "nonce-r1", ApprovalDecision.APPROVE)), resolver.resolved)
        assertTrue(standing.covers("notifications.reply", "{}"))
        viewModel.forget("notifications.reply")
        assertFalse(standing.covers("notifications.reply", "{}"))
    }

    @Test
    fun aKindThatCanNeverBeRememberedIsApprovedOnceAndSaysSo() = runTest(mainRule.dispatcher) {
        val viewModel = ApprovalViewModel(resolver, AuditHistory { audit }, time, InMemoryStandingApprovals(false))
        viewModel.approveAlways(anApprovalRequest())
        assertEquals(1, resolver.resolved.size)
        viewModel.state.test {
            assertTrue(awaitUntil { it.message != null }.message!!.contains("never be remembered"))
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun approveAndDenyForwardTheRequestNonceToTheResolver() = runTest(mainRule.dispatcher) {
        val viewModel = viewModel()
        val request = anApprovalRequest()
        viewModel.approve(request)
        viewModel.deny(request)
        assertEquals(
            listOf(
                Triple(ApprovalId("r1"), "nonce-r1", ApprovalDecision.APPROVE),
                Triple(ApprovalId("r1"), "nonce-r1", ApprovalDecision.DENY),
            ),
            resolver.resolved,
        )
    }

    @Test
    fun aRefusedDecisionIsExplainedAndCanBeDismissed() = runTest(mainRule.dispatcher) {
        resolver.result = AppResult.Failure(AppError.Blocked("The request has expired"))
        val viewModel = viewModel()
        viewModel.state.test {
            viewModel.approve(anApprovalRequest())
            val withMessage = awaitUntil { it.message != null }
            assertEquals("The request has expired", withMessage.message)
            viewModel.dismissMessage()
            assertNull(awaitUntil { it.message == null }.message)
            cancelAndIgnoreRemainingEvents()
        }
    }
}

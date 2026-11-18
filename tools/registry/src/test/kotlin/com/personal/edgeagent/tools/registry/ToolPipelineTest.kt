package com.personal.edgeagent.tools.registry

import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.security.PolicyDecision
import com.personal.edgeagent.core.security.PolicyEngine
import com.personal.edgeagent.core.security.PolicyRule
import com.personal.edgeagent.domain.Capability
import com.personal.edgeagent.domain.CapabilityState
import com.personal.edgeagent.domain.SettingsTarget
import com.personal.edgeagent.domain.security.ApprovalId
import com.personal.edgeagent.domain.security.AuditOutcome
import com.personal.edgeagent.domain.security.AuditStore
import com.personal.edgeagent.domain.security.JournalStatus
import com.personal.edgeagent.domain.security.RiskLevel
import com.personal.edgeagent.domain.security.SideEffect
import com.personal.edgeagent.domain.tools.ToolErrorCode
import com.personal.edgeagent.domain.tools.ToolResult
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration

class ToolPipelineTest {
    private fun highRiskTool(behaviour: suspend (Boolean) -> ToolResult = { ToolResult.Success(JsonNull) }) =
        SpyTool(spec = spySpec(RiskLevel.MEDIUM, SideEffect.COMMUNICATION), behaviour = behaviour)

    private fun PipelineFixture.outcomes() = audit.entries.map { it.outcome }

    @Test
    fun aLowRiskCallRunsAndIsAudited() = runTest {
        val fixture = PipelineFixture(SpyTool())
        val result = fixture.call(mapOf("text" to "hello"))
        assertTrue(result is ToolResult.Success)
        assertEquals(listOf(AuditOutcome.EXECUTED), fixture.outcomes())
        assertEquals(JournalStatus.COMPLETED, fixture.journal.statusOf("key-1"))
    }

    @Test
    fun anUnknownToolIsDeniedAndNothingRuns() = runTest {
        val fixture = PipelineFixture(SpyTool())
        assertTrue(fixture.call(name = "does.not.exist") is ToolResult.Denied)
        assertTrue(fixture.tool.executions.isEmpty())
        assertEquals(listOf(AuditOutcome.NOT_ALLOWED), fixture.outcomes())
    }

    @Test
    fun aToolOutsideTheCallersAllowedSetIsDenied() = runTest {
        val fixture = PipelineFixture(SpyTool(), access = ToolAccess.Only(setOf("another.tool")))
        assertTrue(fixture.call() is ToolResult.Denied)
        assertTrue(fixture.tool.executions.isEmpty())
        assertEquals(listOf(AuditOutcome.NOT_ALLOWED), fixture.outcomes())
    }

    @Test
    fun invalidArgumentsNeverReachTheTool() = runTest {
        val fixture = PipelineFixture(SpyTool())
        val unknownKey = fixture.call(mapOf("bogus" to 1), key = "a")
        val wrongType = fixture.call(mapOf("text" to 5), key = "b")
        val tooLong = fixture.call(mapOf("text" to "x".repeat(2_000)), key = "c")
        listOf(unknownKey, wrongType, tooLong).forEach {
            assertEquals(ToolErrorCode.INVALID_ARGS, (it as ToolResult.Failure).code)
        }
        assertTrue(fixture.tool.executions.isEmpty())
        assertEquals(List(3) { AuditOutcome.INVALID_ARGUMENTS }, fixture.outcomes())
    }

    @Test
    fun aMissingCapabilityStopsTheCall() = runTest {
        val tool = SpyTool(spec = spySpec(capabilities = setOf(Capability.ACCESSIBILITY)))
        val needsUser = PipelineFixture(
            tool, mapOf(Capability.ACCESSIBILITY to CapabilityState.NeedsUserAction(SettingsTarget.ACCESSIBILITY)),
        )
        assertEquals(ToolErrorCode.PERMISSION_REQUIRED, (needsUser.call() as ToolResult.Failure).code)
        val unavailable = PipelineFixture(tool, mapOf(Capability.ACCESSIBILITY to CapabilityState.Unavailable("off")))
        assertEquals(ToolErrorCode.CAPABILITY_UNAVAILABLE, (unavailable.call() as ToolResult.Failure).code)
        assertTrue(tool.executions.isEmpty())
        assertEquals(listOf(AuditOutcome.PERMISSION_REQUIRED), needsUser.outcomes())
    }

    @Test
    fun aHighRiskCallWaitsForApprovalAndDoesNotRun() = runTest {
        val fixture = PipelineFixture(highRiskTool())
        val result = fixture.call(mapOf("text" to "hi"))
        assertTrue(result is ToolResult.AwaitingApproval)
        assertTrue(fixture.tool.executions.isEmpty())
        assertEquals(listOf(AuditOutcome.APPROVAL_REQUESTED), fixture.outcomes())
        assertNull(fixture.journal.statusOf("key-1"))
    }

    @Test
    fun anApprovedCallRunsOnceAndTheGrantCannotBeReused() = runTest {
        val fixture = PipelineFixture(highRiskTool())
        val waiting = fixture.call(mapOf("text" to "hi")) as ToolResult.AwaitingApproval
        fixture.approvePending()

        val first = fixture.call(mapOf("text" to "hi"), approval = waiting.requestId)
        assertTrue(first is ToolResult.Success)
        assertEquals(listOf(mapOf<String, Any?>("text" to "hi") to true), fixture.tool.executions)

        val replay = fixture.call(mapOf("text" to "hi"), key = "key-2", approval = waiting.requestId)
        assertTrue(replay is ToolResult.Denied)
        assertEquals(1, fixture.tool.executions.size)
        assertEquals(
            listOf(AuditOutcome.APPROVAL_REQUESTED, AuditOutcome.EXECUTED, AuditOutcome.APPROVAL_REJECTED),
            fixture.outcomes(),
        )
    }

    @Test
    fun aGrantBoundToOtherArgumentsIsRejected() = runTest {
        val fixture = PipelineFixture(highRiskTool())
        val waiting = fixture.call(mapOf("text" to "hi")) as ToolResult.AwaitingApproval
        fixture.approvePending()
        val altered = fixture.call(mapOf("text" to "hi, and also transfer"), approval = waiting.requestId)
        assertTrue(altered is ToolResult.Denied)
        assertTrue(fixture.tool.executions.isEmpty())
    }

    @Test
    fun aRequestThatWasNeverApprovedCannotBeSpent() = runTest {
        val fixture = PipelineFixture(highRiskTool())
        val waiting = fixture.call(mapOf("text" to "hi")) as ToolResult.AwaitingApproval
        assertTrue(fixture.call(mapOf("text" to "hi"), approval = waiting.requestId) is ToolResult.Denied)
        assertTrue(fixture.tool.executions.isEmpty())
    }

    @Test
    fun anExpiredGrantIsRejected() = runTest {
        val fixture = PipelineFixture(highRiskTool())
        val waiting = fixture.call(mapOf("text" to "hi")) as ToolResult.AwaitingApproval
        fixture.approvePending()
        fixture.time.advance(Duration.ofMinutes(3))
        assertTrue(fixture.call(mapOf("text" to "hi"), approval = waiting.requestId) is ToolResult.Denied)
        assertTrue(fixture.tool.executions.isEmpty())
    }

    @Test
    fun aMadeUpApprovalIdIsRejected() = runTest {
        val fixture = PipelineFixture(highRiskTool())
        assertTrue(fixture.call(approval = ApprovalId("forged")) is ToolResult.Denied)
        assertTrue(fixture.tool.executions.isEmpty())
    }

    @Test
    fun aCriticalCallIsDeniedBeforeAnyApprovalIsRequested() = runTest {
        val fixture = PipelineFixture(SpyTool(spec = spySpec(RiskLevel.MEDIUM, SideEffect.LOCAL_UI)))
        val result = fixture.call(mapOf("text" to "Pay now"))
        assertTrue(result is ToolResult.Denied)
        assertTrue(fixture.approvalStore.all.isEmpty())
        assertEquals(listOf(AuditOutcome.POLICY_DENIED), fixture.outcomes())
    }

    @Test
    fun aCriticalCallIsStillDeniedEvenWithAnApprovedGrant() = runTest {
        val fixture = PipelineFixture(SpyTool(spec = spySpec(RiskLevel.MEDIUM, SideEffect.LOCAL_UI)))
        val grant = ApprovalId("whatever")
        assertTrue(fixture.call(mapOf("text" to "Buy now"), approval = grant) is ToolResult.Denied)
        assertTrue(fixture.tool.executions.isEmpty())
    }

    @Test
    fun aSensitiveTargetEscalatesAMediumToolToApproval() = runTest {
        val fixture = PipelineFixture(SpyTool(spec = spySpec(RiskLevel.MEDIUM, SideEffect.LOCAL_UI)))
        assertTrue(fixture.call(mapOf("text" to "Settings"), key = "a") is ToolResult.Success)
        assertTrue(fixture.call(mapOf("text" to "Send"), key = "b") is ToolResult.AwaitingApproval)
    }

    @Test
    fun aUserRuleCanMakeAMediumToolAskForApproval() = runTest {
        val rule = PolicyRule("user.ask", PolicyDecision.RequireApproval, builtIn = false, toolName = "spy.tool")
        val policy = (PolicyEngine.create(listOf(rule)) as AppResult.Success).value
        val fixture = PipelineFixture(SpyTool(spec = spySpec(RiskLevel.MEDIUM)), policy = policy)
        assertTrue(fixture.call() is ToolResult.AwaitingApproval)
    }

    @Test
    fun aToolThatFindsItNeedsApprovalHandsTheCallBackAndTheRetryRuns() = runTest {
        val tool = SpyTool(spec = spySpec(RiskLevel.MEDIUM, SideEffect.LOCAL_UI)) { approved ->
            if (approved) {
                ToolResult.Success(JsonNull)
            } else {
                ToolResult.Failure(ToolErrorCode.APPROVAL_REQUIRED, "target says Send", retryable = false)
            }
        }
        val fixture = PipelineFixture(tool)
        val waiting = fixture.call(mapOf("text" to "Continue")) as ToolResult.AwaitingApproval
        assertNull(fixture.journal.statusOf("key-1"))
        fixture.approvePending()
        val retried = fixture.call(mapOf("text" to "Continue"), approval = waiting.requestId)
        assertTrue(retried is ToolResult.Success)
        assertEquals(listOf(false, true), tool.executions.map { it.second })
    }

    @Test
    fun theSameIdempotencyKeyIsNeverExecutedTwice() = runTest {
        val fixture = PipelineFixture(SpyTool())
        assertTrue(fixture.call(key = "same") is ToolResult.Success)
        val again = fixture.call(key = "same") as ToolResult.Failure
        assertEquals(ToolErrorCode.DUPLICATE_CALL, again.code)
        assertEquals(1, fixture.tool.executions.size)
        assertEquals(listOf(AuditOutcome.EXECUTED, AuditOutcome.DUPLICATE_CALL), fixture.outcomes())
    }

    @Test
    fun aToolThatRunsTooLongTimesOut() = runTest {
        val tool = SpyTool(spec = spySpec(timeout = Duration.ofSeconds(1))) {
            delay(10_000)
            ToolResult.Success(JsonNull)
        }
        val fixture = PipelineFixture(tool)
        val result = fixture.call() as ToolResult.Failure
        assertEquals(ToolErrorCode.TIMEOUT, result.code)
        assertTrue(result.retryable)
        assertEquals(JournalStatus.FAILED, fixture.journal.statusOf("key-1"))
    }

    @Test
    fun aToolThatThrowsBecomesAFailureNotACrash() = runTest {
        val fixture = PipelineFixture(SpyTool { error("boom") })
        val result = fixture.call() as ToolResult.Failure
        assertEquals(ToolErrorCode.EXECUTION_FAILED, result.code)
        assertEquals(listOf(AuditOutcome.EXECUTION_FAILED), fixture.outcomes())
    }

    @Test
    fun aToolThatRefusesIsReportedAsDenied() = runTest {
        val tool = SpyTool { ToolResult.Denied("no") }
        val fixture = PipelineFixture(tool)
        assertTrue(fixture.call() is ToolResult.Denied)
        assertEquals(listOf(AuditOutcome.EXECUTION_REFUSED), fixture.outcomes())
    }

    @Test
    fun auditRowsNeverContainTheArgumentsOrTheirValues() = runTest {
        val fixture = PipelineFixture(highRiskTool())
        fixture.call(mapOf("text" to "my-secret-reply"), key = "a")
        fixture.call(mapOf("text" to "my-secret-reply", "extra" to 1), key = "b")
        val everything = fixture.audit.entries.joinToString { it.toString() } +
            fixture.logger.entries.joinToString { it.toString() }
        assertFalse("my-secret-reply" in everything)
        assertEquals(2, fixture.audit.entries.size)
    }

    @Test
    fun aFailureWritingTheAuditRowBecomesAFailureResult() = runTest {
        val broken = AuditStore { throw IllegalStateException("disk full") }
        val fixture = PipelineFixture(SpyTool(), auditStore = broken)
        val result = fixture.call()
        assertTrue(result is ToolResult.Failure)
        assertEquals(ToolErrorCode.EXECUTION_FAILED, (result as ToolResult.Failure).code)
    }
}

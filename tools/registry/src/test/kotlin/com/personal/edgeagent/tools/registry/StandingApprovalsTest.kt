package com.personal.edgeagent.tools.registry

import com.personal.edgeagent.core.security.ArgsCanonicalizer
import com.personal.edgeagent.domain.security.RiskLevel
import com.personal.edgeagent.domain.security.SideEffect
import com.personal.edgeagent.domain.tools.ToolResult
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Always allow" (ADR-055): remembered per kind of action, never for money or deleting, and revocable. */
class StandingApprovalsTest {
    private fun highRisk(effect: SideEffect = SideEffect.COMMUNICATION) =
        SpyTool(spec = spySpec(risk = RiskLevel.HIGH, effect = effect))

    private fun json(text: String) = ArgsCanonicalizer.canonicalize(mapOf("text" to text))

    @Test
    fun aRememberedKindRunsWithoutAskingAgain() = runTest {
        val fixture = PipelineFixture(highRisk())
        assertTrue(fixture.standing.remember("spy.tool", json("Send")))

        val result = fixture.call(mapOf("text" to "Send"))

        assertTrue(result is ToolResult.Success)
        assertTrue(fixture.approvals.pending().first().isEmpty())
        assertEquals(1, fixture.tool.executions.size)
    }

    @Test
    fun anotherTargetStillAsks() = runTest {
        val fixture = PipelineFixture(highRisk())
        fixture.standing.remember("spy.tool", json("Send"))

        val result = fixture.call(mapOf("text" to "Delete everything"), key = "key-2")

        assertTrue(result is ToolResult.AwaitingApproval)
        assertTrue(fixture.tool.executions.isEmpty())
    }

    @Test
    fun deletingAndMoneyKindsCanNeverBeRemembered() = runTest {
        val destructive = PipelineFixture(highRisk(SideEffect.DESTRUCTIVE))
        assertFalse(destructive.standing.remember("spy.tool", json("x")))
        assertTrue(destructive.call(mapOf("text" to "x")) is ToolResult.AwaitingApproval)

        val financial = PipelineFixture(highRisk(SideEffect.FINANCIAL))
        assertFalse(financial.standing.remember("spy.tool", json("x")))
    }

    @Test
    fun takingItBackAsksAgain() = runTest {
        val fixture = PipelineFixture(highRisk())
        fixture.standing.remember("spy.tool", json("Send"))
        fixture.standing.forget("spy.tool|send")

        assertTrue(fixture.call(mapOf("text" to "Send")) is ToolResult.AwaitingApproval)
        assertTrue(fixture.tool.executions.isEmpty())
    }
}

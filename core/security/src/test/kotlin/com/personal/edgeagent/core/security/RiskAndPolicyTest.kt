package com.personal.edgeagent.core.security

import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.getOrNull
import com.personal.edgeagent.domain.security.RiskLevel
import com.personal.edgeagent.domain.security.SideEffect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RiskAndPolicyTest {
    private val classifier = RiskClassifier()
    private val engine = PolicyEngine.builtIn()

    private fun risk(base: RiskLevel, effect: SideEffect = SideEffect.NONE, vararg targets: String) =
        classifier.classify(RiskInput(base, effect, targets.toList()))

    @Test
    fun neutralLowAndMediumCallsKeepTheirBaseRisk() {
        assertEquals(RiskLevel.LOW, risk(RiskLevel.LOW))
        assertEquals(RiskLevel.MEDIUM, risk(RiskLevel.MEDIUM, SideEffect.LOCAL_UI, "Network & internet"))
    }

    @Test
    fun sideEffectsRaiseTheFloor() {
        assertEquals(RiskLevel.HIGH, risk(RiskLevel.LOW, SideEffect.COMMUNICATION))
        assertEquals(RiskLevel.HIGH, risk(RiskLevel.MEDIUM, SideEffect.DESTRUCTIVE))
        assertEquals(RiskLevel.CRITICAL, risk(RiskLevel.LOW, SideEffect.FINANCIAL))
    }

    @Test
    fun theSensitiveWordListEscalatesTheTarget() {
        assertEquals(RiskLevel.HIGH, risk(RiskLevel.MEDIUM, SideEffect.LOCAL_UI, "Send"))
        assertEquals(RiskLevel.CRITICAL, risk(RiskLevel.MEDIUM, SideEffect.LOCAL_UI, "Pay now"))
    }

    @Test
    fun theResultIsNeverLowerThanTheBaseRisk() {
        assertEquals(RiskLevel.HIGH, risk(RiskLevel.HIGH, SideEffect.NONE, "harmless"))
    }

    @Test
    fun builtInPolicyAllowsLowAndMedium() {
        assertEquals(PolicyDecision.Allow, engine.decide(PolicyInput("a", RiskLevel.LOW)))
        assertEquals(PolicyDecision.Allow, engine.decide(PolicyInput("a", RiskLevel.MEDIUM)))
    }

    @Test
    fun builtInPolicyAsksForHighAndDeniesCritical() {
        assertEquals(PolicyDecision.RequireApproval, engine.decide(PolicyInput("a", RiskLevel.HIGH)))
        assertTrue(engine.decide(PolicyInput("a", RiskLevel.CRITICAL)) is PolicyDecision.Deny)
    }

    @Test
    fun aUserRuleCanTightenAMediumTool() {
        val rule = PolicyRule("user.volume", PolicyDecision.RequireApproval, builtIn = false, toolName = "volume.set")
        val tightened = PolicyEngine.create(listOf(rule)).getOrNull()!!
        assertEquals(PolicyDecision.RequireApproval, tightened.decide(PolicyInput("volume.set", RiskLevel.MEDIUM)))
        assertEquals(PolicyDecision.Allow, tightened.decide(PolicyInput("device.status", RiskLevel.MEDIUM)))
    }

    @Test
    fun aUserRuleCannotLoosenThePolicy() {
        val loosening = PolicyRule("user.allow", PolicyDecision.Allow, builtIn = false, toolName = "ui.click")
        assertTrue(PolicyEngine.create(listOf(loosening)) is AppResult.Failure)
    }

    @Test
    fun aUserRuleCannotPretendToBeBuiltIn() {
        val rule = PolicyRule("user.fake", PolicyDecision.RequireApproval, builtIn = true)
        assertTrue(PolicyEngine.create(listOf(rule)) is AppResult.Failure)
    }

    @Test
    fun aUserRuleCannotUnlockACriticalAction() {
        val rule = PolicyRule("user.ask", PolicyDecision.RequireApproval, builtIn = false, toolName = "ui.click")
        val engine = PolicyEngine.create(listOf(rule)).getOrNull()!!
        assertTrue(engine.decide(PolicyInput("ui.click", RiskLevel.CRITICAL)) is PolicyDecision.Deny)
    }
}

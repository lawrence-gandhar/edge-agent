package com.personal.edgeagent.core.security

import com.personal.edgeagent.domain.security.RiskLevel
import com.personal.edgeagent.domain.security.SideEffect

/** Everything the classifier looks at. [targetTexts] are the argument values that name what will be acted on. */
data class RiskInput(
    val baseRisk: RiskLevel,
    val sideEffect: SideEffect,
    val targetTexts: List<String>,
)

/**
 * Pure and deterministic: the result is the highest of the declared base risk, the floor implied by the side effect,
 * and the floor implied by the sensitive-word list. It is never lower than the base risk.
 */
class RiskClassifier {
    fun classify(input: RiskInput): RiskLevel {
        val floors = listOf(input.baseRisk, floorFor(input.sideEffect)) + input.targetTexts.map(::floorFor)
        return floors.max()
    }

    private fun floorFor(sideEffect: SideEffect): RiskLevel = when (sideEffect) {
        SideEffect.COMMUNICATION, SideEffect.DESTRUCTIVE -> RiskLevel.HIGH
        SideEffect.FINANCIAL -> RiskLevel.CRITICAL
        SideEffect.NONE, SideEffect.LOCAL_UI, SideEffect.EXTERNAL_APP -> RiskLevel.LOW
    }

    private fun floorFor(targetText: String): RiskLevel = when (SensitiveActionLexicon.classify(targetText)) {
        Sensitivity.CRITICAL -> RiskLevel.CRITICAL
        Sensitivity.SENSITIVE -> RiskLevel.HIGH
        Sensitivity.NONE -> RiskLevel.LOW
    }
}

package com.personal.edgeagent.core.security

import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.failure
import com.personal.edgeagent.domain.security.RiskLevel

sealed interface PolicyDecision {
    data object Allow : PolicyDecision
    data object RequireApproval : PolicyDecision
    data class Deny(val reason: String) : PolicyDecision
}

data class PolicyInput(val toolName: String, val risk: RiskLevel)

/**
 * One policy rule as data. It matches a risk range, optionally for one tool. Rules are evaluated in order and the
 * first match wins; nothing matching means deny.
 */
data class PolicyRule(
    val id: String,
    val decision: PolicyDecision,
    val builtIn: Boolean,
    val toolName: String? = null,
    val minRisk: RiskLevel = RiskLevel.LOW,
    val maxRisk: RiskLevel = RiskLevel.CRITICAL,
) {
    fun matches(input: PolicyInput): Boolean =
        (toolName == null || toolName == input.toolName) && input.risk in minRisk..maxRisk
}

/** The rules nobody can remove or reorder. User rules slot in between the first and the rest. */
object BuiltInPolicy {
    val denyCritical = PolicyRule(
        id = "builtin.deny-critical",
        decision = PolicyDecision.Deny("Critical actions (money, account security) are never automated"),
        builtIn = true,
        minRisk = RiskLevel.CRITICAL,
    )
    val approveHigh = PolicyRule(
        id = "builtin.approve-high",
        decision = PolicyDecision.RequireApproval,
        builtIn = true,
        minRisk = RiskLevel.HIGH,
        maxRisk = RiskLevel.HIGH,
    )
    val allowLowAndMedium = PolicyRule(
        id = "builtin.allow-low-medium",
        decision = PolicyDecision.Allow,
        builtIn = true,
        maxRisk = RiskLevel.MEDIUM,
    )
}

/** A user rule may only make things stricter: it can ask for approval or deny, never allow. */
class PolicyRuleValidator {
    fun validate(rule: PolicyRule): AppResult<PolicyRule> = when {
        rule.builtIn -> failure(AppError.InvalidArgument("User rules cannot be marked built-in"))
        rule.decision == PolicyDecision.Allow ->
            failure(AppError.InvalidArgument("Rule '${rule.id}' would loosen the policy; user rules can only tighten"))
        else -> AppResult.Success(rule)
    }
}

class PolicyEngine private constructor(private val rules: List<PolicyRule>) {
    fun decide(input: PolicyInput): PolicyDecision =
        rules.firstOrNull { it.matches(input) }?.decision ?: PolicyDecision.Deny("No policy rule matched")

    companion object {
        /** Built-in rules around [userRules]; fails if any user rule would loosen the policy. */
        fun create(userRules: List<PolicyRule> = emptyList(), validator: PolicyRuleValidator = PolicyRuleValidator()):
            AppResult<PolicyEngine> {
            val rejected = userRules.map(validator::validate).filterIsInstance<AppResult.Failure>().firstOrNull()
            if (rejected != null) return rejected
            val ordered = listOf(BuiltInPolicy.denyCritical) + userRules +
                listOf(BuiltInPolicy.approveHigh, BuiltInPolicy.allowLowAndMedium)
            return AppResult.Success(PolicyEngine(ordered))
        }

        /** The engine with built-in rules only; cannot fail. */
        fun builtIn(): PolicyEngine =
            PolicyEngine(listOf(BuiltInPolicy.denyCritical, BuiltInPolicy.approveHigh, BuiltInPolicy.allowLowAndMedium))
    }
}

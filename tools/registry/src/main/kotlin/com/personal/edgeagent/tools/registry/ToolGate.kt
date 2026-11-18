package com.personal.edgeagent.tools.registry

import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.security.PolicyDecision
import com.personal.edgeagent.core.security.PolicyEngine
import com.personal.edgeagent.core.security.PolicyInput
import com.personal.edgeagent.core.security.RiskClassifier
import com.personal.edgeagent.core.security.RiskInput
import com.personal.edgeagent.domain.security.AuditOutcome
import com.personal.edgeagent.domain.security.RiskLevel
import com.personal.edgeagent.domain.tools.ToolCall
import com.personal.edgeagent.domain.tools.ToolResult

/** What a pipeline stage decided: carry on with the call, or end it now with a result worth auditing. */
sealed interface Verdict {
    data class Proceed(
        val tool: AgentTool,
        val args: ValidatedArgs,
        val risk: RiskLevel,
        val needsApproval: Boolean,
    ) : Verdict

    data class Stop(
        val result: ToolResult,
        val outcome: AuditOutcome,
        val detail: String,
        val risk: RiskLevel? = null,
        val approvalId: String? = null,
    ) : Verdict
}

/**
 * The first half of the pipeline, in order: the tool exists and the caller may use it, the arguments are valid, the
 * capabilities it needs are available, then risk classification and policy. Every stage stops the call on failure.
 */
class ToolGate(
    private val registry: ToolRegistry,
    private val validator: ArgumentValidator,
    private val permissions: PermissionChecker,
    private val classifier: RiskClassifier,
    private val policy: PolicyEngine,
) {
    suspend fun check(principal: ToolPrincipal, call: ToolCall): Verdict {
        val tool = registry.find(call.toolName)?.takeIf { principal.access.permits(it.name) }
            ?: return Verdict.Stop(
                ToolResult.Denied("Tool '${call.toolName}' is not available to this caller"),
                AuditOutcome.NOT_ALLOWED,
                "unknown or not permitted",
            )
        return when (val validated = validator.validate(tool.spec, call.arguments)) {
            is AppResult.Failure -> Verdict.Stop(
                ToolResultMapper.fromError(validated.error),
                AuditOutcome.INVALID_ARGUMENTS,
                validated.error.message,
            )
            is AppResult.Success -> afterValidation(tool, validated.value)
        }
    }

    private suspend fun afterValidation(tool: AgentTool, args: ValidatedArgs): Verdict {
        val missing = permissions.check(tool.spec.requiredCapabilities)
        if (missing != null) return Verdict.Stop(missing, AuditOutcome.PERMISSION_REQUIRED, missing.code.name)
        val risk = classifier.classify(RiskInput(tool.spec.baseRisk, tool.spec.sideEffect, targetTexts(tool, args)))
        return when (val decision = policy.decide(PolicyInput(tool.name, risk))) {
            PolicyDecision.Allow -> Verdict.Proceed(tool, args, risk, needsApproval = false)
            PolicyDecision.RequireApproval -> Verdict.Proceed(tool, args, risk, needsApproval = true)
            is PolicyDecision.Deny ->
                Verdict.Stop(ToolResult.Denied(decision.reason), AuditOutcome.POLICY_DENIED, "policy", risk)
        }
    }

    private fun targetTexts(tool: AgentTool, args: ValidatedArgs): List<String> =
        tool.spec.parameters.filterIsInstance<ToolParam.Text>().filter { it.isTarget }
            .mapNotNull { args.stringOrNull(it.name) }
}

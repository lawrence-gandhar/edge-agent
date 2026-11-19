package com.personal.edgeagent.tools.registry

import com.personal.edgeagent.core.security.ApprovalManager
import com.personal.edgeagent.core.security.ApprovalSealer
import com.personal.edgeagent.core.security.PolicyEngine
import com.personal.edgeagent.core.security.RiskClassifier
import com.personal.edgeagent.core.testing.FakeApprovalAnnouncer
import com.personal.edgeagent.core.testing.FakeCapabilityManager
import com.personal.edgeagent.core.testing.FakeIdGenerator
import com.personal.edgeagent.core.testing.FakeSettingsRepository
import com.personal.edgeagent.core.testing.FakeStructuredLogger
import com.personal.edgeagent.core.testing.FakeTimeProvider
import com.personal.edgeagent.core.testing.InMemoryApprovalStore
import com.personal.edgeagent.core.testing.InMemoryAuditStore
import com.personal.edgeagent.core.testing.InMemoryToolJournal
import com.personal.edgeagent.core.testing.testFieldCipher
import com.personal.edgeagent.domain.Capability
import com.personal.edgeagent.domain.CapabilityState
import com.personal.edgeagent.domain.security.ApprovalDecision
import com.personal.edgeagent.domain.security.ApprovalId
import com.personal.edgeagent.domain.security.AuditStore
import com.personal.edgeagent.domain.security.RiskLevel
import com.personal.edgeagent.domain.security.SideEffect
import com.personal.edgeagent.domain.tools.ToolCall
import com.personal.edgeagent.domain.tools.ToolResult
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.JsonPrimitive
import java.time.Duration

/** A tool that records how often (and with which arguments) it was executed. */
class SpyTool(
    override val name: String = "spy.tool",
    override val spec: ToolSpec = spySpec(),
    private val behaviour: suspend (approved: Boolean) -> ToolResult = { ToolResult.Success(JsonPrimitive("done")) },
) : AgentTool {
    override val description: String = "A tool that counts its executions"
    val executions = mutableListOf<Pair<Map<String, Any?>, Boolean>>()

    override suspend fun execute(arguments: ValidatedArgs, approved: Boolean): ToolResult {
        executions += arguments.toMap() to approved
        return behaviour(approved)
    }
}

fun spySpec(
    risk: RiskLevel = RiskLevel.LOW,
    effect: SideEffect = SideEffect.NONE,
    capabilities: Set<Capability> = emptySet(),
    timeout: Duration = Duration.ofSeconds(5),
    parameters: List<ToolParam> = listOf(ToolParam.Text("text", "Free text", required = false, isTarget = true)),
) = ToolSpec(parameters, risk, capabilities, timeout, idempotent = false, sideEffect = effect)

/** The whole pipeline wired with in-memory fakes, so every stage runs for real. */
class PipelineFixture(
    val tool: SpyTool,
    capabilities: Map<Capability, CapabilityState> = emptyMap(),
    access: ToolAccess = ToolAccess.All,
    policy: PolicyEngine = PolicyEngine.builtIn(),
    auditStore: AuditStore? = null,
) {
    val time = FakeTimeProvider()
    private val ids = FakeIdGenerator("id")
    val approvalStore = InMemoryApprovalStore()
    val audit = InMemoryAuditStore()
    val journal = InMemoryToolJournal()
    val logger = FakeStructuredLogger()
    val approvals = ApprovalManager(
        approvalStore, ApprovalSealer(testFieldCipher(), time, ids), time, ids, FakeApprovalAnnouncer(),
    )
    private val registry = ToolRegistry(listOf(tool))
    val settings = FakeSettingsRepository()
    val standing = SettingsStandingApprovals(registry, settings)
    private val approvalGate = ApprovalGate(approvals, standing)
    private val gate = ToolGate(
        registry, ArgumentValidator(), PermissionChecker(FakeCapabilityManager(capabilities)),
        RiskClassifier(), policy,
    )
    val executor = ToolExecutor(
        gate, approvalGate, ToolRunner(journal, approvalGate, time),
        AuditLogger(auditStore ?: audit, logger, time),
    )
    val principal = ToolPrincipal("task-1", "agent-1", access)
    val invoker = ScopedToolInvoker(principal, executor)

    suspend fun call(
        args: Map<String, Any?> = emptyMap(),
        key: String = "key-1",
        approval: ApprovalId? = null,
        name: String = tool.name,
    ): ToolResult = invoker.invoke(ToolCall(name, args, key, approval))

    /** Plays the Approval Centre: approves the one pending request. */
    suspend fun approvePending(): ApprovalId {
        val request = approvals.pending().first().single()
        approvals.resolve(request.id, request.nonce, ApprovalDecision.APPROVE)
        return request.id
    }
}

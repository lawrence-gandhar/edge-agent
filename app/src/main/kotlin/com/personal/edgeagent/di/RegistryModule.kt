package com.personal.edgeagent.di

import com.personal.edgeagent.core.common.StructuredLogger
import com.personal.edgeagent.core.common.TimeProvider
import com.personal.edgeagent.core.security.PolicyEngine
import com.personal.edgeagent.core.security.RiskClassifier
import com.personal.edgeagent.domain.DeviceCapabilityManager
import com.personal.edgeagent.domain.security.ApprovalRequester
import com.personal.edgeagent.tools.registry.SettingsStandingApprovals
import com.personal.edgeagent.domain.security.StandingApprovals
import com.personal.edgeagent.domain.SettingsRepository
import com.personal.edgeagent.domain.security.AuditStore
import com.personal.edgeagent.domain.security.ToolJournal
import com.personal.edgeagent.domain.tools.ToolInvoker
import com.personal.edgeagent.tools.registry.AgentTool
import com.personal.edgeagent.tools.registry.ApprovalGate
import com.personal.edgeagent.tools.registry.ArgumentValidator
import com.personal.edgeagent.tools.registry.AuditLogger
import com.personal.edgeagent.tools.registry.PermissionChecker
import com.personal.edgeagent.tools.registry.ScopedToolInvoker
import com.personal.edgeagent.tools.registry.ToolAccess
import com.personal.edgeagent.tools.registry.ToolExecutor
import com.personal.edgeagent.tools.registry.ToolGate
import com.personal.edgeagent.tools.registry.ToolPrincipal
import com.personal.edgeagent.tools.registry.ToolRegistry
import com.personal.edgeagent.tools.registry.ToolRunner
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** The tool registry and the security pipeline stages, wired into the one [ToolExecutor]. */
@Module
@InstallIn(SingletonComponent::class)
object RegistryModule {
    /** The Tool Testing screen acts as one fixed, fully permitted principal until agents exist (Phase 5+). */
    private val manualTestPrincipal = ToolPrincipal(taskId = "manual", agentId = "manual-test", access = ToolAccess.All)

    @Provides
    @Singleton
    fun registry(tools: @JvmSuppressWildcards Set<AgentTool>): ToolRegistry = ToolRegistry(tools)

    @Provides
    @Singleton
    fun gate(registry: ToolRegistry, capabilities: DeviceCapabilityManager): ToolGate = ToolGate(
        registry, ArgumentValidator(), PermissionChecker(capabilities), RiskClassifier(), PolicyEngine.builtIn(),
    )

    @Provides
    @Singleton
    fun approvalGate(approvals: ApprovalRequester, standing: StandingApprovals): ApprovalGate =
        ApprovalGate(approvals, standing)

    @Provides
    @Singleton
    fun standingApprovals(registry: ToolRegistry, settings: SettingsRepository): StandingApprovals =
        SettingsStandingApprovals(registry, settings)

    @Provides
    @Singleton
    fun executor(
        gate: ToolGate,
        approvalGate: ApprovalGate,
        journal: ToolJournal,
        auditStore: AuditStore,
        logger: StructuredLogger,
        time: TimeProvider,
    ): ToolExecutor = ToolExecutor(
        gate, approvalGate, ToolRunner(journal, approvalGate, time), AuditLogger(auditStore, logger, time),
    )

    @Provides
    @Singleton
    fun manualInvoker(executor: ToolExecutor): ToolInvoker = ScopedToolInvoker(manualTestPrincipal, executor)
}

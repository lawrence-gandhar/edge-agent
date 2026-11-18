package com.personal.edgeagent.di

import com.personal.edgeagent.agents.AdapterSelector
import com.personal.edgeagent.agents.AgentDescriptors
import com.personal.edgeagent.agents.AgentSelector
import com.personal.edgeagent.agents.AgentSettingsLookup
import com.personal.edgeagent.agents.AgentSettingsRepository
import com.personal.edgeagent.agents.AndroidAutomationAgent
import com.personal.edgeagent.agents.AppIntegrationAgent
import com.personal.edgeagent.agents.DeviceManagementAgent
import com.personal.edgeagent.agents.LlmPlanner
import com.personal.edgeagent.agents.NotificationIntelligenceAgent
import com.personal.edgeagent.agents.PlanBuilder
import com.personal.edgeagent.agents.RuleBasedPlanner
import com.personal.edgeagent.agents.SecurityAgent
import com.personal.edgeagent.agents.SpecialistCatalog
import com.personal.edgeagent.agents.SpecialistKit
import com.personal.edgeagent.agents.SupervisorAgent
import com.personal.edgeagent.agents.TaskPlanner
import com.personal.edgeagent.agents.WorkflowAgent
import com.personal.edgeagent.ai.adk.AdkRuntimeAdapter
import com.personal.edgeagent.ai.koog.KoogRuntimeAdapter
import com.personal.edgeagent.ai.modelToolsFor
import com.personal.edgeagent.ai.runtime.AgentRuntimeAdapter
import com.personal.edgeagent.ai.runtime.InferenceGateway
import com.personal.edgeagent.ai.runtime.NativeRuntimeAdapter
import com.personal.edgeagent.ai.runtime.ToolDescriber
import com.personal.edgeagent.core.common.IdGenerator
import com.personal.edgeagent.core.database.AgentConfigDao
import com.personal.edgeagent.core.database.EdgeAgentDatabase
import com.personal.edgeagent.core.database.RoomAgentConfigStore
import com.personal.edgeagent.domain.DeviceCapabilityManager
import com.personal.edgeagent.domain.agent.AdapterInfo
import com.personal.edgeagent.domain.agent.Agent
import com.personal.edgeagent.domain.agent.AgentCatalog
import com.personal.edgeagent.domain.agent.AgentConfigStore
import com.personal.edgeagent.domain.agent.AgentManagement
import com.personal.edgeagent.domain.agent.AgentSupervisor
import com.personal.edgeagent.domain.agent.CapabilityGate
import com.personal.edgeagent.domain.agent.ExecutionEngine
import com.personal.edgeagent.domain.models.ModelReadiness
import com.personal.edgeagent.domain.security.ApprovalRequester
import com.personal.edgeagent.domain.tools.ToolInvokerFactory
import com.personal.edgeagent.execution.engine.DagValidator
import com.personal.edgeagent.tools.registry.ScopedToolInvoker
import com.personal.edgeagent.tools.registry.ToolAccess
import com.personal.edgeagent.tools.registry.ToolExecutor
import com.personal.edgeagent.tools.registry.ToolPrincipal
import com.personal.edgeagent.tools.registry.ToolRegistry
import com.personal.edgeagent.domain.workflow.WorkflowPlanSource
import com.personal.edgeagent.execution.memory.ConversationRecorder
import com.personal.edgeagent.execution.memory.RecordingSupervisor
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import javax.inject.Singleton

/** The runtime adapters as one object, because Dagger cannot bind a Kotlin List without wildcard trouble. */
class RuntimeAdapters(val all: List<AgentRuntimeAdapter>) {
    fun infos(): List<AdapterInfo> = all.map { AdapterInfo(it.id, it.label, usable = true, note = "") }
}

/**
 * The supervisor, the six specialist agents and their settings (Phase 7). The engine is the one from Phase 5; the
 * specialists plug into its catalog next to the scripted demo agents, and every tool they use goes through the same
 * executor as before, each under a principal limited to that agent's own tools.
 */
@Module
@InstallIn(SingletonComponent::class)
object AgentSettingsModule {
    @Provides
    fun agentConfigDao(database: EdgeAgentDatabase): AgentConfigDao = database.agentConfigDao()

    @Provides
    @Singleton
    fun agentConfigStore(dao: AgentConfigDao): AgentConfigStore = RoomAgentConfigStore(dao)
}

/** The supervisor, the specialists and the runtime adapters; see [AgentSettingsModule] for where settings are kept. */
@Module
@InstallIn(SingletonComponent::class)
object AgentsModule {
    @Provides
    @Singleton
    fun nativeAdapter(gateway: InferenceGateway): NativeRuntimeAdapter = NativeRuntimeAdapter(gateway)

    /** Three ways to drive a turn. All call the same gateway and the same tool pipeline; see ADR-032. */
    @Provides
    @Singleton
    fun adapters(native: NativeRuntimeAdapter, gateway: InferenceGateway): RuntimeAdapters =
        RuntimeAdapters(listOf(native, AdkRuntimeAdapter(gateway), KoogRuntimeAdapter(gateway)))

    @Provides
    @Singleton
    fun settings(
        store: AgentConfigStore,
        adapters: RuntimeAdapters,
        @ApplicationScope scope: CoroutineScope,
    ): AgentSettingsRepository = AgentSettingsRepository(AgentDescriptors.all, store, scope, adapters.infos())

    @Provides
    fun lookup(repository: AgentSettingsRepository): AgentSettingsLookup = repository

    @Provides
    fun management(repository: AgentSettingsRepository): AgentManagement = repository

    /** One invoker per task, limited to the tools that agent is currently granted. */
    @Provides
    @Singleton
    fun invokerFactory(executor: ToolExecutor): ToolInvokerFactory = ToolInvokerFactory { taskId, agentId, tools ->
        ScopedToolInvoker(ToolPrincipal(taskId, agentId, ToolAccess.Only(tools)), executor)
    }

    @Provides
    @Singleton
    fun describer(registry: ToolRegistry): ToolDescriber =
        ToolDescriber { names -> registry.modelToolsFor(ToolAccess.Only(names)) }

    @Provides
    @Singleton
    fun kit(
        settings: AgentSettingsRepository,
        adapters: RuntimeAdapters,
        describer: ToolDescriber,
        approvals: ApprovalRequester,
        ids: IdGenerator,
    ): SpecialistKit = SpecialistKit(
        settings = settings,
        adapters = AdapterSelector(adapters.all, NativeRuntimeAdapter.ID),
        describer = describer,
        approvals = approvals,
        ids = ids,
    )

    @Provides
    @Singleton
    fun specialists(
        kit: SpecialistKit,
        settings: AgentSettingsRepository,
        plans: WorkflowPlanSource,
    ): SpecialistCatalog {
        val agents: List<Agent> = listOf(
            DeviceManagementAgent(kit), NotificationIntelligenceAgent(kit), AppIntegrationAgent(kit),
            AndroidAutomationAgent(kit), SecurityAgent(kit), WorkflowAgent(kit, plans),
        )
        return SpecialistCatalog(agents, settings)
    }

    @Provides
    @Singleton
    fun supervisor(
        settings: AgentSettingsRepository,
        catalog: AgentCatalog,
        gate: CapabilityGate,
        engine: ExecutionEngine,
        gateway: InferenceGateway,
        ids: IdGenerator,
        capabilities: DeviceCapabilityManager,
        readiness: ModelReadiness,
        recorder: ConversationRecorder,
    ): AgentSupervisor {
        val builder = PlanBuilder(ids)
        val planners: List<TaskPlanner> = listOf(
            RuleBasedPlanner(builder),
            LlmPlanner(gateway, builder, AgentSelector(gate), ids, readiness),
        )
        val supervisor = SupervisorAgent(
            planners, settings, DagValidator(catalog, gate), gate, engine,
            refreshCapabilities = { capabilities.refresh() },
            readiness = readiness,
        )
        return RecordingSupervisor(supervisor, recorder)
    }
}

package com.personal.edgeagent.di

import com.personal.edgeagent.agents.AgentSettingsRepository
import com.personal.edgeagent.agents.CompositeCatalog
import com.personal.edgeagent.agents.SpecialistCatalog
import com.personal.edgeagent.core.common.IdGenerator
import com.personal.edgeagent.core.common.TimeProvider
import com.personal.edgeagent.domain.DeviceCapabilityManager
import com.personal.edgeagent.domain.agent.AgentCatalog
import com.personal.edgeagent.domain.agent.CapabilityGate
import com.personal.edgeagent.domain.agent.ExecutionEngine
import com.personal.edgeagent.domain.agent.ExecutionMonitor
import com.personal.edgeagent.domain.agent.ScenarioRunner
import com.personal.edgeagent.domain.agent.ToolEffects
import com.personal.edgeagent.domain.recovery.ProcessIdentity
import com.personal.edgeagent.domain.state.ArtifactStore
import com.personal.edgeagent.domain.state.TaskStore
import com.personal.edgeagent.workflow.ConditionEvaluator
import com.personal.edgeagent.workflow.WorkflowAgents
import com.personal.edgeagent.workflow.WorkflowGrants
import com.personal.edgeagent.domain.tools.ToolInvoker
import com.personal.edgeagent.domain.tools.ToolInvokerFactory
import com.personal.edgeagent.execution.engine.AgentExecutionEngine
import com.personal.edgeagent.execution.resource.AgentScheduler
import com.personal.edgeagent.execution.resource.ScheduledEngine
import com.personal.edgeagent.domain.resource.ResourceBudgets
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import com.personal.edgeagent.execution.engine.DagValidator
import com.personal.edgeagent.execution.engine.EngineParts
import com.personal.edgeagent.execution.engine.NodeRecorder
import com.personal.edgeagent.execution.engine.NodeRunner
import com.personal.edgeagent.execution.engine.RunStateHolder
import com.personal.edgeagent.execution.mock.ConcurrencyProbe
import com.personal.edgeagent.execution.mock.EngineScenarioRunner
import com.personal.edgeagent.execution.mock.MockCatalog
import com.personal.edgeagent.execution.state.EventPublisher
import com.personal.edgeagent.execution.state.SharedStateManager
import com.personal.edgeagent.tools.registry.ScopedToolInvoker
import com.personal.edgeagent.tools.registry.ToolAccess
import com.personal.edgeagent.tools.registry.ToolExecutor
import com.personal.edgeagent.tools.registry.ToolPrincipal
import com.personal.edgeagent.tools.registry.ToolRegistry
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Qualifier
import javax.inject.Singleton

/** The tool invoker agents receive, as opposed to the one the Tool Testing screen uses. */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class AgentTools

/**
 * The execution engine and the scripted agents it is proven with (Phase 5). The engine is the one executor for every
 * plan; real agents replace the scripted catalog in a later phase without touching it.
 */
@Module
@InstallIn(SingletonComponent::class)
object EngineModule {
    @Provides
    @Singleton
    fun runState(): RunStateHolder = RunStateHolder()

    @Provides
    fun monitor(holder: RunStateHolder): ExecutionMonitor = holder

    @Provides
    @Singleton
    fun probe(time: TimeProvider): ConcurrencyProbe = ConcurrencyProbe { time.now().toEpochMilli() }

    @Provides
    @Singleton
    fun catalog(probe: ConcurrencyProbe, specialists: SpecialistCatalog, workflow: WorkflowAgents): AgentCatalog =
        CompositeCatalog(listOf(specialists, workflow, MockCatalog.standard(probe)))

    @Provides
    fun capabilityGate(manager: DeviceCapabilityManager): CapabilityGate =
        CapabilityGate { manager.snapshot.value.isAvailable(it) }

    /** A tool is safe to repeat only if its own spec says so; an unknown tool is treated as unsafe. */
    @Provides
    fun toolEffects(registry: ToolRegistry): ToolEffects =
        ToolEffects { registry.find(it)?.spec?.idempotent == true }

    /** Least privilege: the scripted demo agents may not call any tool through the engine. */
    @Provides
    @Singleton
    @AgentTools
    fun agentInvoker(executor: ToolExecutor): ToolInvoker =
        ScopedToolInvoker(ToolPrincipal("engine", "engine-mock", ToolAccess.Only(emptySet())), executor)

    @Provides
    @Singleton
    fun engineParts(
        catalog: AgentCatalog,
        gate: CapabilityGate,
        effects: ToolEffects,
        tasks: TaskStore,
        events: EventPublisher,
        holder: RunStateHolder,
        state: SharedStateManager,
        @AgentTools tools: ToolInvoker,
        invokers: ToolInvokerFactory,
        settings: AgentSettingsRepository,
        artifacts: ArtifactStore,
        owner: ProcessIdentity,
        time: TimeProvider,
        budgets: ResourceBudgets,
        @ApplicationScope scope: CoroutineScope,
    ): EngineParts = EngineParts(
        catalog = catalog,
        validator = DagValidator(catalog, gate),
        runner = NodeRunner(effects),
        recorder = NodeRecorder(tasks, events, holder, time, owner, artifacts),
        state = state,
        tools = tools,
        clock = { time.now().toEpochMilli() },
        toolsFor = { task ->
            val tools = WorkflowGrants.toolsFor(task.agentId) ?: settings.toolsOf(task.agentId)
            invokers.forAgent(task.id, task.agentId, tools)
        },
        guard = ConditionEvaluator,
        agentBudget = budgets.budget.map { it.maxConcurrentAgents }
            .stateIn(scope, SharingStarted.Eagerly, budgets.budget.value.maxConcurrentAgents),
    )

    @Provides
    @Singleton
    fun engine(parts: EngineParts, holder: RunStateHolder, scheduler: AgentScheduler): ExecutionEngine =
        ScheduledEngine(AgentExecutionEngine(parts, holder), scheduler)

    @Provides
    @Singleton
    fun scenarioRunner(
        engine: ExecutionEngine,
        probe: ConcurrencyProbe,
        state: SharedStateManager,
        ids: IdGenerator,
        time: TimeProvider,
    ): ScenarioRunner = EngineScenarioRunner(engine, probe, state, ids) { time.now().toEpochMilli() }
}

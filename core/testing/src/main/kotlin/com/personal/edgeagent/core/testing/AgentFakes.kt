package com.personal.edgeagent.core.testing

import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.failure
import com.personal.edgeagent.domain.agent.AdapterInfo
import com.personal.edgeagent.domain.agent.AgentConfig
import com.personal.edgeagent.domain.agent.AgentConfigStore
import com.personal.edgeagent.domain.agent.AgentDescriptor
import com.personal.edgeagent.domain.agent.AgentManagement
import com.personal.edgeagent.domain.agent.AgentSetting
import com.personal.edgeagent.domain.agent.AgentSupervisor
import com.personal.edgeagent.domain.agent.ExecutionMonitor
import com.personal.edgeagent.domain.agent.ExecutionPlan
import com.personal.edgeagent.domain.workflow.WorkflowPlanSource
import com.personal.edgeagent.domain.agent.PlanSource
import com.personal.edgeagent.domain.agent.SupervisorReport
import com.personal.edgeagent.domain.agent.SupervisorStatus
import com.personal.edgeagent.domain.agent.PlanRunView
import com.personal.edgeagent.domain.agent.ScenarioId
import com.personal.edgeagent.domain.agent.ScenarioReport
import com.personal.edgeagent.domain.agent.ScenarioRunner
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map

private const val WALL_MILLIS = 42L

/** A monitor the test controls directly. */
class FakeExecutionMonitor(initial: PlanRunView? = null) : ExecutionMonitor {
    val state = MutableStateFlow(initial)

    override val current: StateFlow<PlanRunView?> get() = state
}

/** A scenario runner that records what was asked and can be held open until the test lets it finish. */
class FakeScenarioRunner(
    var hold: CompletableDeferred<Unit>? = null,
    var report: (ScenarioId) -> ScenarioReport = { passingReport(it) },
) : ScenarioRunner {
    val runs = mutableListOf<ScenarioId>()

    override suspend fun run(scenario: ScenarioId): ScenarioReport {
        runs += scenario
        hold?.await()
        return report(scenario)
    }

    companion object {
        fun passingReport(scenario: ScenarioId) =
            ScenarioReport(scenario, true, "All 2 checks passed", listOf("PASS plan is SUCCESS (SUCCESS)"), WALL_MILLIS)
    }
}

/** Settings kept in memory; saving replaces the row for that agent, like the Room store. */
class InMemoryAgentConfigStore(initial: List<AgentConfig> = emptyList()) : AgentConfigStore {
    val rows = MutableStateFlow(initial)

    override fun observeAll(): Flow<List<AgentConfig>> = rows

    override suspend fun save(config: AgentConfig) {
        rows.value = rows.value.filterNot { it.agentId == config.agentId } + config
    }
}

/** An Agent Management the test controls; every change is recorded so a screen test can assert on it. */
class FakeAgentManagement(
    descriptors: List<AgentDescriptor>,
    override val adapters: List<AdapterInfo> = listOf(AdapterInfo("native", "Native loop", true, "")),
) : AgentManagement {
    private val state = MutableStateFlow(descriptors.map { AgentSetting(it, AgentConfig(it.id, it.enabledByDefault)) })
    val changes = mutableListOf<String>()

    override val agents: Flow<List<AgentSetting>> get() = state.map { it }

    override suspend fun setEnabled(agentId: String, enabled: Boolean) = edit(agentId, "enabled=$enabled") {
        it.copy(enabled = enabled)
    }

    override suspend fun setPrompt(agentId: String, prompt: String?) = edit(agentId, "prompt=$prompt") {
        it.copy(promptOverride = prompt)
    }

    override suspend fun setTools(agentId: String, toolNames: Set<String>?) = edit(agentId, "tools=$toolNames") {
        it.copy(toolNames = toolNames)
    }

    override suspend fun setConcurrency(agentId: String, maxConcurrency: Int) =
        edit(agentId, "concurrency=$maxConcurrency") { it.copy(maxConcurrency = maxConcurrency) }

    override suspend fun setAdapter(agentId: String, adapterId: String?) = edit(agentId, "adapter=$adapterId") {
        it.copy(adapterId = adapterId)
    }

    private fun edit(agentId: String, note: String, change: (AgentConfig) -> AgentConfig) {
        changes += "$agentId $note"
        state.value = state.value.map { if (it.descriptor.id == agentId) it.copy(config = change(it.config)) else it }
    }
}

/** A supervisor that answers from [reply] and records the requests; can be held open. */
class FakeSupervisor(
    var hold: CompletableDeferred<Unit>? = null,
    var reply: (String) -> SupervisorReport = { completedReport(it) },
) : AgentSupervisor {
    val requests = mutableListOf<String>()

    override suspend fun handle(request: String): SupervisorReport {
        requests += request
        hold?.await()
        return reply(request)
    }
}

fun completedReport(request: String) = SupervisorReport(
    request = request,
    source = PlanSource.RULE,
    status = SupervisorStatus.COMPLETED,
    answer = "All done",
    steps = emptyList(),
    waitedForApproval = false,
)

/** Saved workflows for agent tests: a plan stored under a name, looked up by name (any letter case) or id. */
class FakeWorkflowPlans : WorkflowPlanSource {
    private val saved = mutableMapOf<String, ExecutionPlan>()

    fun save(name: String, plan: ExecutionPlan) {
        saved[name.lowercase()] = plan
    }

    override suspend fun planFor(nameOrId: String, planId: String): AppResult<ExecutionPlan> =
        saved[nameOrId.lowercase()]?.let { AppResult.Success(it.copy(id = planId)) }
            ?: failure(AppError.InvalidArgument("No saved workflow is called '$nameOrId'"))
}

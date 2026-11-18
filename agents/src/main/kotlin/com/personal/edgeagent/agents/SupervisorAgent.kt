package com.personal.edgeagent.agents

import com.personal.edgeagent.domain.Capability
import com.personal.edgeagent.domain.agent.AgentSetting
import com.personal.edgeagent.domain.agent.AgentSupervisor
import com.personal.edgeagent.domain.agent.CapabilityGate
import com.personal.edgeagent.domain.agent.ExecutionEngine
import com.personal.edgeagent.domain.agent.ExecutionPlan
import com.personal.edgeagent.domain.agent.PlanSource
import com.personal.edgeagent.domain.agent.SupervisorReport
import com.personal.edgeagent.domain.agent.SupervisorStatus
import com.personal.edgeagent.domain.models.ModelReadiness
import com.personal.edgeagent.execution.engine.DagValidator

/** Why a plan was stopped before it started. */
private class Stop(val status: SupervisorStatus, val reason: String)

private const val NO_MODEL_TEXT = "No local model is loaded. Import and load one in Model Management."

/**
 * The supervisor: ask the planners in order, check the plan, hand it to the one engine, report the outcome. It never
 * calls a tool and never touches Android; everything that acts is an agent the engine runs.
 */
class SupervisorAgent(
    private val planners: List<TaskPlanner>,
    private val settings: AgentSettingsLookup,
    private val validator: DagValidator,
    private val gate: CapabilityGate,
    private val engine: ExecutionEngine,
    private val aggregator: ResultAggregator = ResultAggregator(),
    /** Re-reads what the device can do, so a feature switched on a moment ago is not missed (a cheap local check). */
    private val refreshCapabilities: suspend () -> Unit = {},
    /** Loads the local model when a step needs it and none is loaded. */
    private val readiness: ModelReadiness = ModelReadiness { null },
) : AgentSupervisor {
    override suspend fun handle(request: String): SupervisorReport {
        refreshCapabilities()
        val agents = settings.all()
        return when (val outcome = planWith(request, agents)) {
            is PlanOutcome.NotUnderstood -> refusal(request, SupervisorStatus.NOT_UNDERSTOOD, outcome.reason)
            is PlanOutcome.ModelUnavailable -> refusal(request, SupervisorStatus.MODEL_UNAVAILABLE, outcome.reason)
            is PlanOutcome.Planned -> run(request, outcome, agents)
        }
    }

    /** The first planner that understands the request wins; a model that cannot answer ends the search. */
    private suspend fun planWith(request: String, agents: List<AgentSetting>): PlanOutcome {
        var last: PlanOutcome = PlanOutcome.NotUnderstood("No planner is configured")
        for (planner in planners) {
            last = planner.plan(request, agents)
            if (last !is PlanOutcome.NotUnderstood) return last
        }
        return last
    }

    private suspend fun run(
        request: String,
        planned: PlanOutcome.Planned,
        agents: List<AgentSetting>,
    ): SupervisorReport {
        val stop = stopFor(planned.plan, agents) ?: modelStop(planned.plan, agents)
        if (stop != null) return refusal(request, stop.status, stop.reason, planned.source)
        val result = engine.run(planned.plan)
        return aggregator.report(request, planned.source, planned.plan, result, agents)
    }

    /** What stops a plan before it starts: a switched-off agent, no local model for a model step, an invalid plan. */
    private fun stopFor(plan: ExecutionPlan, agents: List<AgentSetting>): Stop? {
        val byId = agents.associateBy { it.descriptor.id }
        val off = plan.nodes.mapNotNull { byId[it.agentId] }.firstOrNull { !it.config.enabled }
        return when {
            off != null -> Stop(SupervisorStatus.INVALID_PLAN, "${off.descriptor.displayName} is switched off")
            needsModel(plan, byId) && !modelAvailable() -> Stop(SupervisorStatus.MODEL_UNAVAILABLE, NO_MODEL_TEXT)
            else -> validator.problem(plan)?.let { Stop(SupervisorStatus.INVALID_PLAN, it) }
        }
    }

    /** A step that needs a model gets one loaded first; if that cannot be done the request says why. */
    private suspend fun modelStop(plan: ExecutionPlan, agents: List<AgentSetting>): Stop? {
        if (!needsModel(plan, agents.associateBy { it.descriptor.id })) return null
        return readiness.ensureReady()?.let { Stop(SupervisorStatus.MODEL_UNAVAILABLE, it) }
    }

    private fun needsModel(plan: ExecutionPlan, byId: Map<String, AgentSetting>): Boolean =
        plan.nodes.any { ModelNeed.of(it, byId[it.agentId]?.descriptor) }

    private fun modelAvailable(): Boolean =
        gate.isAvailable(Capability.LOCAL_MODEL_INSTALLED) || gate.isAvailable(Capability.GEMINI_NANO)

    private fun refusal(
        request: String,
        status: SupervisorStatus,
        reason: String,
        source: PlanSource = PlanSource.NONE,
    ) = SupervisorReport(request, source, status, reason, steps = emptyList(), waitedForApproval = false)
}

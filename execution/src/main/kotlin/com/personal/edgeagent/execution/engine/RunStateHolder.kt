package com.personal.edgeagent.execution.engine

import com.personal.edgeagent.domain.agent.ExecutionMonitor
import com.personal.edgeagent.domain.agent.NodeStatus
import com.personal.edgeagent.domain.agent.NodeView
import com.personal.edgeagent.domain.agent.PlanRunView
import com.personal.edgeagent.domain.agent.PlanStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/** The in-memory view of the plan that started last, for the Execution Monitor. The database holds the history. */
class RunStateHolder : ExecutionMonitor {
    private val state = MutableStateFlow<PlanRunView?>(null)

    override val current: StateFlow<PlanRunView?> get() = state

    fun begin(planId: String) {
        state.value = PlanRunView(planId, finished = false, status = null, nodes = emptyList())
    }

    fun add(rootPlanId: String, nodes: List<NodeView>) = change(rootPlanId) { it.copy(nodes = it.nodes + nodes) }

    fun update(rootPlanId: String, taskId: String, transform: (NodeView) -> NodeView) = change(rootPlanId) { run ->
        run.copy(nodes = run.nodes.map { if (it.taskId == taskId) transform(it) else it })
    }

    fun finish(rootPlanId: String, status: PlanStatus) =
        change(rootPlanId) { it.copy(finished = true, status = status) }

    /** Marks everything that has not finished, used when a plan is cancelled or runs out of time. */
    fun cut(rootPlanId: String, status: NodeStatus, message: String) = change(rootPlanId) { run ->
        run.copy(nodes = run.nodes.map { if (it.status.isOpen()) it.copy(status = status, message = message) else it })
    }

    private fun change(rootPlanId: String, transform: (PlanRunView) -> PlanRunView) =
        state.update { run -> if (run != null && run.planId == rootPlanId) transform(run) else run }

    private fun NodeStatus.isOpen(): Boolean = this == NodeStatus.PENDING || this == NodeStatus.RUNNING
}

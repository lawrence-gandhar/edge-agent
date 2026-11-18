package com.personal.edgeagent.execution.engine

import com.personal.edgeagent.domain.agent.ExecutionPlan
import com.personal.edgeagent.domain.agent.NodeStatus
import com.personal.edgeagent.domain.agent.PlanNode

/** Pure scheduling decisions over the plan and the statuses so far; no coroutines, no side effects. */
object ReadySetCalculator {
    /** Pending nodes whose dependencies all succeeded, highest priority first (then plan order). */
    fun ready(plan: ExecutionPlan, statuses: Map<String, NodeStatus>): List<PlanNode> =
        plan.nodes
            .filter { statuses[it.nodeId] == NodeStatus.PENDING }
            .filter { node -> node.dependsOn.all { statuses[it] == NodeStatus.SUCCEEDED } }
            .sortedByDescending { it.priority }

    /** Pending nodes that can never run because something they depend on failed, was skipped or was cut short. */
    fun blocked(plan: ExecutionPlan, statuses: Map<String, NodeStatus>): List<PlanNode> =
        plan.nodes
            .filter { statuses[it.nodeId] == NodeStatus.PENDING }
            .filter { node -> node.dependsOn.any { endedWithoutSuccess(statuses[it]) } }

    private fun endedWithoutSuccess(status: NodeStatus?): Boolean = when (status) {
        null, NodeStatus.PENDING, NodeStatus.RUNNING, NodeStatus.SUCCEEDED -> false
        else -> true
    }
}

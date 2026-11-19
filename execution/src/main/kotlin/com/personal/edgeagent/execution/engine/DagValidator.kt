package com.personal.edgeagent.execution.engine

import com.personal.edgeagent.domain.agent.AgentCatalog
import com.personal.edgeagent.domain.agent.CapabilityGate
import com.personal.edgeagent.domain.agent.ExecutionPlan
import com.personal.edgeagent.domain.agent.PlanNode

/** Rejects a plan before any node runs. Returns the first problem found, or null when the plan is sound. */
class DagValidator(private val catalog: AgentCatalog, private val capabilities: CapabilityGate) {
    fun problem(plan: ExecutionPlan): String? =
        sizeProblem(plan) ?: idProblem(plan) ?: referenceProblem(plan) ?: capabilityProblem(plan) ?: cycleProblem(plan)

    private fun sizeProblem(plan: ExecutionPlan): String? = when {
        plan.nodes.isEmpty() -> "The plan has no nodes"
        plan.nodes.size > plan.limits.maxNodes ->
            "The plan has ${plan.nodes.size} nodes; the limit is ${plan.limits.maxNodes}"
        plan.limits.maxConcurrentAgents < 1 -> "maxConcurrentAgents must be at least 1"
        else -> null
    }

    private fun idProblem(plan: ExecutionPlan): String? {
        val duplicate = plan.nodes.groupBy { it.nodeId }.filterValues { it.size > 1 }.keys.firstOrNull()
        return duplicate?.let { "Node id '$it' is used more than once" }
    }

    private fun referenceProblem(plan: ExecutionPlan): String? {
        val ids = plan.nodes.map { it.nodeId }.toSet()
        return plan.nodes.firstNotNullOfOrNull { nodeProblem(it, ids) }
    }

    private fun nodeProblem(node: PlanNode, ids: Set<String>): String? {
        val unknown = (node.dependsOn + node.runsAfter).firstOrNull { it !in ids }
        return when {
            unknown != null -> "Node '${node.nodeId}' depends on unknown node '$unknown'"
            node.nodeId in node.dependsOn + node.runsAfter -> "Node '${node.nodeId}' depends on itself"
            catalog.find(node.agentId) == null -> "Node '${node.nodeId}' uses unknown agent '${node.agentId}'"
            else -> guardProblem(node)
        }
    }

    /** A condition may only look at steps the node waits for, so its answer cannot depend on timing. */
    private fun guardProblem(node: PlanNode): String? {
        val outside = node.guard?.stepIds()?.firstOrNull { it !in node.dependsOn } ?: return null
        return "Node '${node.nodeId}' has a condition on '$outside', which it does not depend on"
    }

    private fun capabilityProblem(plan: ExecutionPlan): String? {
        for (node in plan.nodes) {
            val missing = node.requiredCapabilities.firstOrNull { !capabilities.isAvailable(it) }
            if (missing != null) return "Node '${node.nodeId}' needs $missing, which is not available"
        }
        return null
    }

    /** Kahn's algorithm: whatever cannot be taken off the graph is part of a cycle. */
    private fun cycleProblem(plan: ExecutionPlan): String? {
        val remaining = plan.nodes.associate { it.nodeId to (it.dependsOn + it.runsAfter).toMutableSet() }
            .toMutableMap()
        while (remaining.isNotEmpty()) {
            val free = remaining.filterValues { it.isEmpty() }.keys.toSet()
            if (free.isEmpty()) return "The plan has a cycle among ${remaining.keys.sorted()}"
            free.forEach { remaining.remove(it) }
            remaining.values.forEach { it.removeAll(free) }
        }
        return null
    }
}

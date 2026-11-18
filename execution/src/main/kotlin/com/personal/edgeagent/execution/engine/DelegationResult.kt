package com.personal.edgeagent.execution.engine

import com.personal.edgeagent.domain.agent.NodeResult
import com.personal.edgeagent.domain.agent.NodeStatus
import com.personal.edgeagent.domain.agent.PlanNode
import com.personal.edgeagent.domain.agent.PlanResult
import com.personal.edgeagent.domain.agent.PlanStatus
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject

/** Turns the outcome of a delegated sub-plan back into the result of the node that delegated it. */
internal object DelegationResult {
    fun of(node: PlanNode, child: PlanResult, attempts: Int): NodeResult {
        if (child.status != PlanStatus.SUCCESS) {
            val reason = child.message ?: firstCause(child) ?: "the sub-plan ended as ${child.status}"
            val message = "Delegated work failed: $reason"
            return NodeResult(node.nodeId, NodeStatus.FAILED, message = message, attempts = attempts)
        }
        val merged = merge(child)
        val problem = OutputSchemaChecker.problem(node, merged)
        val status = if (problem == null) NodeStatus.SUCCEEDED else NodeStatus.FAILED
        return NodeResult(node.nodeId, status, merged.takeIf { problem == null }, problem, attempts)
    }

    /** The message of the first node that failed or ran out of time, so the real cause reaches the top. */
    private fun firstCause(child: PlanResult): String? = child.nodes.values
        .firstOrNull { it.status == NodeStatus.FAILED || it.status == NodeStatus.TIMED_OUT }
        ?.message

    /** The sub-plan's outputs, one entry per node that produced one. */
    private fun merge(child: PlanResult): JsonObject = buildJsonObject {
        child.nodes.forEach { (id, result) -> result.output?.let { put(id, it) } }
    }
}

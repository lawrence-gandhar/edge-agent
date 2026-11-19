package com.personal.edgeagent.agents

import com.personal.edgeagent.domain.agent.AgentDescriptor
import com.personal.edgeagent.domain.agent.PlanNode
import com.personal.edgeagent.domain.agent.text
import com.personal.edgeagent.domain.agent.textOrNull

/**
 * Whether one step really needs a language model. An agent that can use one does not always: replying with text the
 * person already supplied, or sending a drafted reply, never asks a model, so those steps work with no model loaded.
 */
object ModelNeed {
    fun of(node: PlanNode, descriptor: AgentDescriptor?): Boolean {
        if (descriptor == null || !descriptor.usesInference) return false
        return when (descriptor.id) {
            AgentIds.NOTIFICATIONS -> notificationStepNeedsModel(node)
            AgentIds.AUTOMATION -> node.params.textOrNull("click") == null
            else -> true
        }
    }

    private fun notificationStepNeedsModel(node: PlanNode): Boolean = when (node.params.text("mode", "summarize")) {
        "draft" -> node.params.textOrNull("replyText") == null
        "send" -> false
        else -> true
    }
}

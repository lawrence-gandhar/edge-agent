package com.personal.edgeagent.workflow

import com.personal.edgeagent.domain.agent.Agent
import com.personal.edgeagent.domain.agent.AgentInput
import com.personal.edgeagent.domain.agent.AgentOutcome
import com.personal.edgeagent.domain.agent.AgentRunContext
import com.personal.edgeagent.domain.agent.flag
import com.personal.edgeagent.domain.agent.number
import com.personal.edgeagent.domain.agent.text
import com.personal.edgeagent.domain.tools.ToolCall
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** The id of the step agent the Recovery Demo workflow uses. */
const val DEMO_STEP_AGENT_ID = "demo.step"

/** The harmless, not-repeatable action the demo's effect step performs; it changes nothing on the phone. */
const val DEMO_MARKER_TOOL = "demo.marker"

/**
 * A step with no use besides showing recovery. It counts its own runs in the run's shared state (stored, so the count
 * survives a restart), optionally records one marker action that must never happen twice, and then waits so that the
 * process can be stopped while the step is still running. It is not offered to the planner or to Agent Management.
 */
class DemoStepAgent : Agent {
    override val id: String = DEMO_STEP_AGENT_ID

    override suspend fun run(input: AgentInput, context: AgentRunContext): AgentOutcome {
        val label = input.params.text("label", input.nodeId)
        val runs = countRun(context, label)
        if (input.params.flag("effect", false)) {
            val refusal = recordMarker(context, label)
            if (refusal != null) return AgentOutcome.Failure(refusal, retryable = false)
        }
        delay(input.params.number("delayMillis", 0L))
        return AgentOutcome.Success(buildJsonObject { put("label", label); put("runs", runs) })
    }

    /** One more run of this step, counted where a restart can see it. */
    private suspend fun countRun(context: AgentRunContext, label: String): Long {
        val updated = context.state.update("runs.$label") { current ->
            JsonPrimitive(((current as? JsonPrimitive)?.content?.toLongOrNull() ?: 0L) + 1)
        }
        return (updated as? com.personal.edgeagent.core.common.AppResult.Success)
            ?.value?.value?.let { (it as JsonPrimitive).content.toLong() } ?: 0L
    }

    private suspend fun recordMarker(context: AgentRunContext, label: String): String? {
        val call = ToolCall(DEMO_MARKER_TOOL, mapOf("label" to label), "marker-$label")
        val outcome = context.tools.invoke(call)
        return if (outcome is com.personal.edgeagent.domain.tools.ToolResult.Success) null else "The marker was refused"
    }
}

/** Convenience for tests and the demo workflow: the parameters of one demo step. */
fun demoParams(label: String, delayMillis: Long = 0L, effect: Boolean = false): JsonObject = buildJsonObject {
    put("label", label)
    put("delayMillis", delayMillis)
    put("effect", effect)
}

/** The tools the workflow module's own agents may use: the demo step may record its marker, nothing else may. */
object WorkflowGrants {
    fun toolsFor(agentId: String): Set<String>? = if (agentId == DEMO_STEP_AGENT_ID) setOf(DEMO_MARKER_TOOL) else null
}

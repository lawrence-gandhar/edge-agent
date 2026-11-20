package com.personal.edgeagent.agents

import com.personal.edgeagent.ai.runtime.toArguments
import com.personal.edgeagent.domain.agent.AgentDescriptor
import com.personal.edgeagent.domain.agent.AgentInput
import com.personal.edgeagent.domain.agent.AgentOutcome
import com.personal.edgeagent.domain.agent.text
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

private const val ACTION = "action"

/**
 * An agent whose job is "do this one tool call". The arguments come from the plan, and the model is not involved, so
 * the result is the same every time. One class for the shape; the two agents below only say which actions exist.
 */
abstract class DirectToolAgent(
    kit: SpecialistKit,
    descriptor: AgentDescriptor,
    private val actions: Map<String, String>,
    private val defaultAction: String,
) : Specialist(kit, descriptor) {
    override suspend fun execute(input: AgentInput, run: SpecialistRun): AgentOutcome {
        val action = input.params.text(ACTION, defaultAction)
        val tool = actions[action]
            ?: return AgentOutcome.Failure("Unknown action '$action'; use one of ${actions.keys}", retryable = false)
        val arguments = JsonObject(input.params.filterKeys { it != ACTION })
        return when (val outcome = run.callTool(tool, arguments.toArguments())) {
            is ToolOutcome.Done -> AgentOutcome.Success(resultOf(tool, arguments, outcome))
            is ToolOutcome.Refused -> outcome.asFailure()
        }
    }

    private fun resultOf(tool: String, arguments: JsonObject, outcome: ToolOutcome.Done): JsonObject =
        buildJsonObject {
            put("tool", tool)
            put("result", outcome.data)
            put("summary", ToolSummaries.of(tool, arguments, outcome.data))
            outcome.approval?.let { put("approval", it) }
        }
}

class DeviceManagementAgent(kit: SpecialistKit) : DirectToolAgent(
    kit,
    AgentDescriptors.device,
    actions = mapOf(
        "status" to "device.status",
        "flashlight" to "flashlight.toggle",
        "volume" to "volume.set",
        "brightness" to "brightness.set",
        "settings" to "settings.open",
    ),
    defaultAction = "status",
)

class AppIntegrationAgent(kit: SpecialistKit) : DirectToolAgent(
    kit,
    AgentDescriptors.apps,
    actions = mapOf(
        "open" to "app.open",
        "sms" to "sms.draft",
        "alarm" to "alarm.set",
        "camera" to "camera.open",
        "web" to "web.search",
        "youtube" to "youtube.search",
        "call" to "phone.call",
        "answer" to "phone.answer",
        "hangup" to "phone.end",
        "script" to "phone.script.read",
    ),
    defaultAction = "open",
)

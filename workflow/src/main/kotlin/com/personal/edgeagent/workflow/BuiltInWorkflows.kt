package com.personal.edgeagent.workflow

import com.personal.edgeagent.domain.workflow.WorkflowDefinition
import com.personal.edgeagent.domain.workflow.WorkflowStep
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** The workflows that ship with the app. They cannot be changed or deleted; "Duplicate" makes an editable copy. */
object BuiltInWorkflows {
    const val MORNING_ID = "builtin.morning"
    const val RECOVERY_DEMO_ID = "builtin.recovery-demo"

    private const val NOTIFICATION_COUNT = 10
    private const val SHORT_MILLIS = 500L
    private const val LONG_MILLIS = 20_000L

    /** Phone status and a notification summary, side by side (they do not wait for each other). */
    val morning = WorkflowDefinition(
        id = MORNING_ID,
        name = "Morning Assistant",
        description = "Reads the phone status and summarises recent notifications, both at the same time.",
        version = 1,
        builtIn = true,
        steps = listOf(
            WorkflowStep("status", "device", params = obj("action" to "status")),
            WorkflowStep(
                "notifications", "notifications", timeoutMillis = NOTIFICATIONS_TIMEOUT_MILLIS,
                params = JsonObject(
                    mapOf("mode" to JsonPrimitive("summarize"), "count" to JsonPrimitive(NOTIFICATION_COUNT)),
                ),
            ),
        ),
    )

    /**
     * Shows recovery: stop the app while it runs. The first step is finished (never repeated), "wait" can safely run
     * again, "effect" has recorded an action that must not happen twice (so it is left for the person), and "finish"
     * needs both.
     */
    val recoveryDemo = WorkflowDefinition(
        id = RECOVERY_DEMO_ID,
        name = "Recovery Demo",
        description = "Four demo steps for stopping the app on purpose. Nothing on the phone is changed.",
        version = 1,
        builtIn = true,
        steps = listOf(
            WorkflowStep("prepare", DEMO_STEP_AGENT_ID, params = demoParams("prepare", SHORT_MILLIS)),
            WorkflowStep(
                "wait", DEMO_STEP_AGENT_ID, setOf("prepare"), demoParams("wait", LONG_MILLIS),
            ),
            WorkflowStep(
                "effect", DEMO_STEP_AGENT_ID, setOf("prepare"), demoParams("effect", LONG_MILLIS, effect = true),
            ),
            WorkflowStep("finish", DEMO_STEP_AGENT_ID, setOf("wait", "effect"), demoParams("finish")),
        ),
    )

    val all: List<WorkflowDefinition> = listOf(morning, recoveryDemo)

    private const val NOTIFICATIONS_TIMEOUT_MILLIS = 120_000L

    private fun obj(vararg pairs: Pair<String, String>) =
        JsonObject(pairs.associate { it.first to JsonPrimitive(it.second) })
}

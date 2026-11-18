package com.personal.edgeagent.execution.mock

import com.personal.edgeagent.domain.agent.ExecutionPlan
import com.personal.edgeagent.domain.agent.PlanNode
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

private fun params(vararg pairs: Pair<String, Any>): JsonObject = JsonObject(
    pairs.associate { (name, value) ->
        name to (if (value is Number) JsonPrimitive(value) else JsonPrimitive(value.toString()))
    },
)

/** The shapes of the five mandatory scenarios, built once and used by the tests and by the Engine Demo. */
object MockPlans {
    const val PARALLEL_DELAY_MILLIS = 1_000L
    const val CHAIN_RESULT = "start-a-b-c"
    const val HYBRID_RESULT = "x12+y1"
    const val WRITERS = 5
    private const val BRANCH_MILLIS = 200L
    private const val SIDE_BRANCH_MILLIS = 300L
    private const val FAIL_MILLIS = 100L
    private const val SIBLING_MILLIS = 300L
    private const val WATCH_STEP_MILLIS = 4_000L
    private const val WATCH_SIDE_MILLIS = 6_000L
    const val INCREMENTS_EACH = 100

    /** A: three independent agents of one second each. */
    fun parallel(id: String, delayMillis: Long = PARALLEL_DELAY_MILLIS) = ExecutionPlan(
        id,
        listOf("p1", "p2", "p3").map {
            PlanNode(it, "fast", params = params("delayMillis" to delayMillis, "text" to it))
        },
    )

    /** B: A then B then C, each passing its output on. */
    fun chain(id: String) = ExecutionPlan(
        id,
        listOf(
            PlanNode("a", "echo", params = params("text" to "start", "suffix" to "-a")),
            PlanNode("b", "echo", dependsOn = setOf("a"), params = params("suffix" to "-b")),
            PlanNode("c", "echo", dependsOn = setOf("b"), params = params("suffix" to "-c")),
        ),
    )

    /** C: (a1 then a2) beside b1, merged by m. */
    fun hybrid(id: String) = ExecutionPlan(
        id,
        listOf(
            PlanNode("a1", "echo", params = params("text" to "x", "suffix" to "1", "delayMillis" to BRANCH_MILLIS)),
            PlanNode(
                "a2", "echo", dependsOn = setOf("a1"),
                params = params("suffix" to "2", "delayMillis" to BRANCH_MILLIS),
            ),
            PlanNode(
                "b1", "echo",
                params = params("text" to "y", "suffix" to "1", "delayMillis" to SIDE_BRANCH_MILLIS),
            ),
            PlanNode("m", "echo", dependsOn = setOf("a2", "b1")),
        ),
    )

    /** D: one node fails, two siblings succeed, and a node that needs the failed one cannot run. */
    fun failureIsolation(id: String) = ExecutionPlan(
        id,
        listOf(
            PlanNode("a", "fail", params = params("message" to "scripted failure", "delayMillis" to FAIL_MILLIS)),
            PlanNode("b", "fast", params = params("delayMillis" to SIBLING_MILLIS)),
            PlanNode("c", "fast", params = params("delayMillis" to SIBLING_MILLIS)),
            PlanNode("d", "fast", dependsOn = setOf("a")),
        ),
    )

    /** E: five writers increment the same shared key. */
    fun sharedState(id: String, writers: Int = WRITERS, times: Int = INCREMENTS_EACH) = ExecutionPlan(
        id,
        (1..writers).map { PlanNode("w$it", "writer", params = params("key" to COUNTER_KEY, "times" to times)) },
    )

    const val COUNTER_KEY = "counter"

    /** W: slow enough to watch on the Execution Monitor and to cancel: a three-step chain beside a longer step. */
    fun watch(id: String) = ExecutionPlan(
        id,
        listOf(
            PlanNode("step1", "fast", params = params("delayMillis" to WATCH_STEP_MILLIS)),
            PlanNode("step2", "fast", dependsOn = setOf("step1"), params = params("delayMillis" to WATCH_STEP_MILLIS)),
            PlanNode("step3", "fast", dependsOn = setOf("step2"), params = params("delayMillis" to WATCH_STEP_MILLIS)),
            PlanNode("side", "slow", params = params("delayMillis" to WATCH_SIDE_MILLIS)),
            PlanNode("report", "echo", dependsOn = setOf("step3", "side"), params = params("suffix" to "-done")),
        ),
    )
}

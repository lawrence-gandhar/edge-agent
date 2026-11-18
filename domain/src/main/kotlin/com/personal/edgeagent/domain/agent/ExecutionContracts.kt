package com.personal.edgeagent.domain.agent

import kotlinx.coroutines.flow.StateFlow

/** Runs a plan to the end. Cancelling the calling coroutine cancels every running node. */
interface ExecutionEngine {
    suspend fun run(plan: ExecutionPlan): PlanResult
}

/** One node as the Execution Monitor shows it. */
data class NodeView(
    val taskId: String,
    val parentTaskId: String?,
    val nodeId: String,
    val agentId: String,
    val depth: Int,
    val dependsOn: Set<String>,
    val status: NodeStatus,
    val attempts: Int = 0,
    val message: String? = null,
    val durationMillis: Long? = null,
)

data class PlanRunView(
    val planId: String,
    val finished: Boolean,
    val status: PlanStatus?,
    val nodes: List<NodeView>,
)

/** What the Monitor screen watches: the most recently started plan. */
interface ExecutionMonitor {
    val current: StateFlow<PlanRunView?>
}

enum class ScenarioId(val label: String) {
    PARALLEL("A  Parallel"),
    CHAIN("B  Chain"),
    HYBRID("C  Hybrid"),
    FAILURE_ISOLATION("D  Failure isolation"),
    SHARED_STATE("E  Shared state"),
    WATCH("W  Watch it run (12 s)"),
}

/** The verdict on one demo scenario, with the numbers that justify it. */
data class ScenarioReport(
    val scenario: ScenarioId,
    val passed: Boolean,
    val summary: String,
    val detail: List<String>,
    val wallMillis: Long,
)

/** Runs a demo scenario through the real engine with scripted agents. No model is involved. */
interface ScenarioRunner {
    suspend fun run(scenario: ScenarioId): ScenarioReport
}

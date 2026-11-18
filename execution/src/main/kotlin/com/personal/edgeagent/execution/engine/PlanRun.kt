package com.personal.edgeagent.execution.engine

import com.personal.edgeagent.core.common.PriorityGate
import com.personal.edgeagent.domain.agent.Agent
import com.personal.edgeagent.domain.agent.AgentCatalog
import com.personal.edgeagent.domain.agent.AgentRunContext
import com.personal.edgeagent.domain.agent.ExecutionLimits
import com.personal.edgeagent.domain.agent.ExecutionPlan
import com.personal.edgeagent.domain.agent.NodeGuard
import com.personal.edgeagent.domain.agent.NodeResult
import com.personal.edgeagent.domain.agent.NodeStatus
import com.personal.edgeagent.domain.agent.PlanNode
import com.personal.edgeagent.domain.agent.PlanResult
import com.personal.edgeagent.domain.agent.isFinished
import com.personal.edgeagent.domain.state.AgentTask
import com.personal.edgeagent.domain.state.StateAccessGrant
import com.personal.edgeagent.domain.state.StateScope
import com.personal.edgeagent.domain.state.TaskStatus
import com.personal.edgeagent.domain.tools.ToolInvoker
import com.personal.edgeagent.execution.state.SharedStateManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** An agent and the parameters it was given; two nodes with the same pair on one delegation chain are a loop. */
data class AncestorKey(val agentId: String, val paramsHash: Int)

/** What every plan in one run shares: the limits, the concurrency gate, and where the run sits in the chain. */
data class RunScope(
    val rootPlanId: String,
    val limits: ExecutionLimits,
    val gate: PriorityGate,
    val depth: Int = 0,
    val parentTaskId: String? = null,
    val ancestors: List<AncestorKey> = emptyList(),
) {
    fun child(parentTaskId: String, ancestor: AncestorKey) =
        copy(depth = depth + 1, parentTaskId = parentTaskId, ancestors = ancestors + ancestor)
}

/** The collaborators a plan run needs. */
class EngineParts(
    val catalog: AgentCatalog,
    val validator: DagValidator,
    val runner: NodeRunner,
    val recorder: NodeRecorder,
    val state: SharedStateManager,
    val tools: ToolInvoker,
    val clock: () -> Long,
    /**
     * Gives one task its own invoker (for real agents: limited to the tools that agent is granted). The engine still
     * wraps it to record calls, so the rule "never repeat a node whose tool call may have had an effect" holds for
     * every agent. When null, every task gets [tools].
     */
    val toolsFor: ((AgentTask) -> ToolInvoker)? = null,
    /** Decides a node's guard condition. A node that has a guard when none is set fails instead of running. */
    val guard: NodeGuard? = null,
    /** How many agents the phone can afford now, followed while a plan runs. Null: no limit beyond the plan. */
    val agentBudget: StateFlow<Int>? = null,
)

private const val SKIPPED_MESSAGE = "A step before it did not succeed"

private class Completion(val nodeId: String, val result: NodeResult)

/**
 * Why a node cannot start. The plan was valid when it began, but an agent can be switched off while it runs: that
 * fails this step only and never the engine.
 */
private fun startProblem(node: PlanNode, inLoop: Boolean, agentMissing: Boolean): String? = when {
    inLoop -> "Delegation loop: '${node.agentId}' is already running"
    agentMissing -> "The agent '${node.agentId}' is no longer available"
    else -> null
}

private fun failed(node: PlanNode, message: String) = NodeResult(node.nodeId, NodeStatus.FAILED, message = message)

/** What the agent of one node is given: its task, its plan-scoped shared state and the one way to run a tool. */
private fun contextOf(place: NodePlace, scope: RunScope, parts: EngineParts): AgentRunContext {
    val grant = StateAccessGrant(StateScope.Plan(scope.rootPlanId), place.node.agentId)
    val now = parts.clock()
    val node = place.node
    val task = AgentTask(
        place.taskId, scope.rootPlanId, place.parentTaskId, node.agentId, node.params.toString(),
        TaskStatus.RUNNING, now, now,
    )
    return AgentRunContext(task, parts.state.accessFor(grant), parts.toolsFor?.invoke(task) ?: parts.tools, scope.depth)
}

/**
 * One execution of one plan. A single coordinator owns all the bookkeeping, so there is no shared mutable state:
 * each node runs in its own coroutine and reports back through a channel. A failed node never cancels its siblings.
 */
internal class PlanRun(
    private val plan: ExecutionPlan,
    private val scope: RunScope,
    private val parts: EngineParts,
    private val delegate: suspend (ExecutionPlan, RunScope) -> PlanResult,
    /** Steps that finished before a restart: they are taken as they ended and never run again. */
    private val restored: Map<String, NodeResult> = emptyMap(),
) {
    private val statuses = plan.nodes
        .associate { it.nodeId to (restored[it.nodeId]?.status ?: NodeStatus.PENDING) }.toMutableMap()
    private val settled = linkedMapOf<String, NodeResult>().apply { putAll(restored) }
    private val outputs = restored.mapNotNull { (id, result) -> result.output?.let { id to it } }.toMap().toMutableMap()
    private val completions = Channel<Completion>(Channel.UNLIMITED)
    private val startedAt = mutableMapOf<String, Long>()
    private var running = 0

    /** What has been decided so far; read after a timeout, when [playOut] was cut short. */
    val results: Map<String, NodeResult> get() = settled

    suspend fun playOut(): PlanResult {
        parts.recorder.created(plan.nodes.map(::placeOf), restored)
        try {
            supervisorScope { drive(this) }
        } catch (cut: CancellationException) {
            withContext(NonCancellable) { cutShort(cut) }
            throw cut
        }
        return ResultAggregator.aggregate(plan.id, settled)
    }

    private suspend fun drive(coroutines: CoroutineScope) {
        while (true) {
            skipBlocked()
            launchReady(coroutines)
            if (running == 0) return
            absorb(completions.receive())
        }
    }

    private suspend fun skipBlocked() {
        var blocked = ReadySetCalculator.blocked(plan, statuses)
        while (blocked.isNotEmpty()) {
            blocked.forEach { settle(it, NodeResult(it.nodeId, NodeStatus.SKIPPED, message = SKIPPED_MESSAGE)) }
            blocked = ReadySetCalculator.blocked(plan, statuses)
        }
    }

    private fun launchReady(coroutines: CoroutineScope) {
        for (node in ReadySetCalculator.ready(plan, statuses)) {
            statuses[node.nodeId] = NodeStatus.RUNNING
            running++
            coroutines.launch { completions.send(Completion(node.nodeId, runNode(node))) }
        }
    }

    private suspend fun absorb(done: Completion) {
        running--
        done.result.output?.let { outputs[done.nodeId] = it }
        settle(plan.nodes.first { it.nodeId == done.nodeId }, done.result)
    }

    private suspend fun settle(node: PlanNode, result: NodeResult) {
        statuses[node.nodeId] = result.status
        settled[node.nodeId] = result
        // A finished step shows what it said (its summary) on the Monitor; this is in memory only, never stored.
        val shown = result.message ?: result.output?.get("summary")?.let { (it as? JsonPrimitive)?.contentOrNull }
        parts.recorder.finished(
            placeOf(node), result.status, shown, result.attempts, startedAt[node.nodeId], result.output,
        )
    }

    private suspend fun runNode(node: PlanNode): NodeResult {
        val key = AncestorKey(node.agentId, node.params.hashCode())
        val agent = parts.catalog.find(node.agentId)
        val refusal = NodeGuards.verdict(node, outputs.toMap(), parts.guard)
            ?: startProblem(node, key in scope.ancestors, agent == null)?.let { failed(node, it) }
        return refusal ?: execute(node, key, requireNotNull(agent))
    }

    private suspend fun execute(node: PlanNode, key: AncestorKey, agent: Agent): NodeResult {
        val place = placeOf(node)
        val input = NodeInputAssembler.assemble(node, outputs.toMap())
        val outcome = parts.runner.run(node, agent, input, contextOf(place, scope, parts), scope.gate) {
            startedAt[node.nodeId] = parts.clock()
            parts.recorder.started(place)
        }
        return when (outcome) {
            is RunOutcome.Finished -> outcome.result
            is RunOutcome.Delegation -> delegated(node, place, key, outcome)
        }
    }

    private suspend fun delegated(
        node: PlanNode,
        place: NodePlace,
        key: AncestorKey,
        outcome: RunOutcome.Delegation,
    ): NodeResult {
        if (scope.depth + 1 > scope.limits.maxDelegationDepth) {
            return failed(node, "Delegation is deeper than the limit of ${scope.limits.maxDelegationDepth}")
        }
        val child = delegate(outcome.plan, scope.child(place.taskId, key))
        return DelegationResult.of(node, child, outcome.attempts)
    }

    private fun placeOf(node: PlanNode) = NodePlace(scope.rootPlanId, plan.id, node, scope.depth, scope.parentTaskId)

    /** Plan cancelled or out of time: everything that had not finished is marked, and the monitor is told. */
    private suspend fun cutShort(cause: CancellationException) {
        val status = if (cause is TimeoutCancellationException) NodeStatus.TIMED_OUT else NodeStatus.CANCELLED
        val reason = if (status == NodeStatus.TIMED_OUT) "The plan ran out of time" else "The plan was cancelled"
        for (node in plan.nodes.filter { !statuses.getValue(it.nodeId).isFinished() }) {
            settle(node, NodeResult(node.nodeId, status, message = reason))
        }
    }
}

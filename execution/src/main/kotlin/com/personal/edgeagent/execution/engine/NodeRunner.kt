package com.personal.edgeagent.execution.engine

import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.PriorityGate
import com.personal.edgeagent.core.common.withRetry
import com.personal.edgeagent.core.common.withTimeoutResult
import com.personal.edgeagent.domain.agent.Agent
import com.personal.edgeagent.domain.agent.AgentInput
import com.personal.edgeagent.domain.agent.AgentOutcome
import com.personal.edgeagent.domain.agent.AgentRunContext
import com.personal.edgeagent.domain.agent.ExecutionPlan
import com.personal.edgeagent.domain.agent.NodeResult
import com.personal.edgeagent.domain.agent.NodeStatus
import com.personal.edgeagent.domain.agent.PlanNode
import com.personal.edgeagent.domain.agent.ToolEffects
import kotlinx.coroutines.CancellationException

/** What running one node produced: a final result, or a sub-plan the engine must run before the node can finish. */
sealed interface RunOutcome {
    data class Finished(val result: NodeResult) : RunOutcome
    data class Delegation(val plan: ExecutionPlan, val attempts: Int) : RunOutcome
}

/** A failure the agent marked as worth another try; never leaves this file. */
private class RetryableFailure(message: String) : Exception(message)

/**
 * Runs one node: waits for a permit, applies the timeout, retries only what is safe to retry, calls the agent and
 * checks its output. The permit is released before a delegated sub-plan runs, so children can never starve for one.
 */
class NodeRunner(private val effects: ToolEffects) {
    suspend fun run(
        node: PlanNode,
        agent: Agent,
        input: AgentInput,
        context: AgentRunContext,
        gate: PriorityGate,
        onStart: suspend () -> Unit,
    ): RunOutcome = gate.run {
        onStart()
        runWithRetry(node, agent, input, context)
    }

    private suspend fun runWithRetry(
        node: PlanNode,
        agent: Agent,
        input: AgentInput,
        context: AgentRunContext,
    ): RunOutcome {
        val tools = RecordingToolInvoker(context.tools, effects, context.task.id)
        val guarded = context.copy(tools = tools)
        var attempts = 0
        return try {
            withRetry(node.retry, isRetryable = { it is RetryableFailure && !tools.attemptedUnsafeCall }) { attempt ->
                attempts = attempt
                attemptOnce(node, agent, input, guarded, attempt)
            }
        } catch (failure: RetryableFailure) {
            finished(node.nodeId, NodeStatus.FAILED, attempts, failure.message)
        }
    }

    private suspend fun attemptOnce(
        node: PlanNode,
        agent: Agent,
        input: AgentInput,
        context: AgentRunContext,
        attempt: Int,
    ): RunOutcome = when (val timed = withTimeoutResult(node.timeoutMillis) { callAgent(agent, input, context) }) {
        is AppResult.Failure ->
            finished(node.nodeId, NodeStatus.TIMED_OUT, attempt, "Timed out after ${node.timeoutMillis} ms")
        is AppResult.Success -> classify(node, timed.value, attempt)
    }

    private fun classify(node: PlanNode, outcome: AgentOutcome, attempt: Int): RunOutcome = when (outcome) {
        is AgentOutcome.Delegate -> RunOutcome.Delegation(outcome.subPlan, attempt)
        is AgentOutcome.Failure -> failed(node, outcome, attempt)
        is AgentOutcome.Success -> succeeded(node, outcome, attempt)
    }

    private fun failed(node: PlanNode, outcome: AgentOutcome.Failure, attempt: Int): RunOutcome {
        if (outcome.retryable) throw RetryableFailure(outcome.message)
        return finished(node.nodeId, NodeStatus.FAILED, attempt, outcome.message)
    }

    private fun succeeded(node: PlanNode, outcome: AgentOutcome.Success, attempt: Int): RunOutcome {
        val problem = OutputSchemaChecker.problem(node, outcome.output)
            ?: return RunOutcome.Finished(NodeResult(node.nodeId, NodeStatus.SUCCEEDED, outcome.output, null, attempt))
        return finished(node.nodeId, NodeStatus.FAILED, attempt, problem)
    }

    private fun finished(nodeId: String, status: NodeStatus, attempts: Int, message: String?): RunOutcome.Finished =
        RunOutcome.Finished(NodeResult(nodeId, status, null, message, attempts))

    // Agents are third-party-shaped code; whatever they throw becomes a failed node, except cancellation.
    @Suppress("TooGenericExceptionCaught")
    private suspend fun callAgent(agent: Agent, input: AgentInput, context: AgentRunContext): AgentOutcome =
        try {
            agent.run(input, context)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            AgentOutcome.Failure(error.message ?: error::class.simpleName.orEmpty(), retryable = false)
        }
}

package com.personal.edgeagent.execution.mock

import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.domain.agent.Agent
import com.personal.edgeagent.domain.agent.AgentInput
import com.personal.edgeagent.domain.agent.AgentOutcome
import com.personal.edgeagent.domain.agent.AgentRunContext
import com.personal.edgeagent.domain.agent.ExecutionPlan
import com.personal.edgeagent.domain.agent.PlanNode
import com.personal.edgeagent.domain.agent.flag
import com.personal.edgeagent.domain.agent.number
import com.personal.edgeagent.domain.agent.text
import com.personal.edgeagent.domain.tools.ToolCall
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

private const val FAST_DELAY_MILLIS = 100L
private const val SLOW_DELAY_MILLIS = 2_000L

/** Succeeds after `delayMillis` (a node parameter) and reports its `text` parameter, or its own node id. */
open class FastAgent(
    override val id: String = "fast",
    private val probe: ConcurrencyProbe,
    private val defaultDelayMillis: Long = FAST_DELAY_MILLIS,
) : Agent {
    val received = CopyOnWriteArrayList<AgentInput>()

    override suspend fun run(input: AgentInput, context: AgentRunContext): AgentOutcome {
        received += input
        return probe.track(input.nodeId) {
            delay(input.params.number("delayMillis", defaultDelayMillis))
            AgentOutcome.Success(buildJsonObject { put("text", input.params.text("text", input.nodeId)) })
        }
    }
}

/** The same as [FastAgent] with a two second default, for timing and timeout checks. */
class SlowAgent(probe: ConcurrencyProbe) : FastAgent("slow", probe, SLOW_DELAY_MILLIS)

/**
 * Fails with `message`. With `failTimes` = N it fails its first N runs of a node and then succeeds, which is how
 * the retry rules are exercised. `retryable` is the hint the agent gives the engine.
 */
class FailingAgent(private val probe: ConcurrencyProbe) : Agent {
    override val id: String = "fail"
    private val runs = ConcurrentHashMap<String, AtomicInteger>()

    override suspend fun run(input: AgentInput, context: AgentRunContext): AgentOutcome {
        val attempt = runs.getOrPut(input.nodeId) { AtomicInteger() }.incrementAndGet()
        return probe.track(input.nodeId) {
            delay(input.params.number("delayMillis", 0))
            if (attempt > input.params.number("failTimes", Long.MAX_VALUE)) {
                AgentOutcome.Success(buildJsonObject { put("text", "recovered") })
            } else {
                val message = input.params.text("message", "scripted failure")
                AgentOutcome.Failure(message, input.params.flag("retryable", false))
            }
        }
    }
}

/** Never finishes, to test timeouts and cancellation. It only stops when the engine cancels it. */
class HangingAgent(private val probe: ConcurrencyProbe) : Agent {
    override val id: String = "hang"

    override suspend fun run(input: AgentInput, context: AgentRunContext): AgentOutcome =
        probe.track(input.nodeId) {
            CompletableDeferred<Unit>().await()
            AgentOutcome.Failure("unreachable")
        }
}

/**
 * Passes its input through: `text` is the upstream texts (in dependency order, joined with `+`), or its own `text`
 * parameter when it has no upstream, followed by its `suffix`. Used to check that chains pass exact outputs.
 */
class EchoAgent(private val probe: ConcurrencyProbe) : Agent {
    override val id: String = "echo"
    val received = CopyOnWriteArrayList<AgentInput>()

    override suspend fun run(input: AgentInput, context: AgentRunContext): AgentOutcome {
        received += input
        return probe.track(input.nodeId) {
            delay(input.params.number("delayMillis", 0))
            val upstream = input.upstream.values.joinToString("+") { it.text("text", "") }
            val base = upstream.ifEmpty { input.params.text("text", "") }
            AgentOutcome.Success(buildJsonObject { put("text", base + input.params.text("suffix", "")) })
        }
    }
}

/** Adds 1 to the plan-scoped `key` (default "counter") `times` times through the shared-state CAS loop. */
class StateWriterAgent(private val probe: ConcurrencyProbe) : Agent {
    override val id: String = "writer"

    override suspend fun run(input: AgentInput, context: AgentRunContext): AgentOutcome =
        probe.track(input.nodeId) {
            val key = input.params.text("key", "counter")
            val problems = (1..input.params.number("times", 1)).mapNotNull { increment(context, key) }
            problems.firstOrNull()?.let { AgentOutcome.Failure(it) }
                ?: AgentOutcome.Success(buildJsonObject { put("text", "wrote") })
        }

    /** One increment through the shared CAS loop; returns the problem, or null when it was stored. */
    private suspend fun increment(context: AgentRunContext, key: String): String? {
        val result = context.state.update(key) { current -> JsonPrimitive((current?.asLong() ?: 0L) + 1) }
        return (result as? AppResult.Failure)?.error?.message
    }

    private fun JsonElement.asLong(): Long = jsonPrimitive.longOrNull ?: 0L
}

/**
 * Hands its work to a sub-plan of one node. `childAgent` names the agent that runs it (default "fast"); with
 * `selfLoop` it delegates to itself with the same parameters (a loop), and with `recurse` it delegates to itself
 * with a higher `level` each time (a chain that only the depth limit stops).
 */
class DelegatingAgent(private val probe: ConcurrencyProbe) : Agent {
    override val id: String = "delegator"

    override suspend fun run(input: AgentInput, context: AgentRunContext): AgentOutcome =
        probe.track(input.nodeId) { AgentOutcome.Delegate(childPlan(input)) }

    private fun childPlan(input: AgentInput): ExecutionPlan {
        val level = input.params.number("level", 0)
        return ExecutionPlan("${input.nodeId}-sub-$level", listOf(childNode(input, level)))
    }

    private fun childNode(input: AgentInput, level: Long): PlanNode = when {
        input.params.flag("selfLoop", false) -> PlanNode("child", id, params = input.params)
        input.params.flag("recurse", false) ->
            PlanNode("child", id, params = JsonObject(input.params + ("level" to JsonPrimitive(level + 1))))
        else -> PlanNode(
            "child",
            input.params.text("childAgent", "fast"),
            params = JsonObject(mapOf("text" to JsonPrimitive("child of ${input.nodeId}"))),
        )
    }
}

/**
 * Calls the tools named in `tools` (comma separated) through the real tool invoker, then fails with a retryable
 * error for its first `failTimes` runs. Shows that a node that attempted a tool unsafe to repeat is never retried.
 */
class ToolCallingMockAgent(private val probe: ConcurrencyProbe) : Agent {
    override val id: String = "tooling"
    private val runs = ConcurrentHashMap<String, AtomicInteger>()

    override suspend fun run(input: AgentInput, context: AgentRunContext): AgentOutcome {
        val attempt = runs.getOrPut(input.nodeId) { AtomicInteger() }.incrementAndGet()
        return probe.track(input.nodeId) {
            input.params.text("tools", "").split(',').filter { it.isNotBlank() }.forEach { tool ->
                context.tools.invoke(ToolCall(tool.trim(), emptyMap(), "${input.nodeId}-$tool-$attempt"))
            }
            if (attempt <= input.params.number("failTimes", 0)) {
                AgentOutcome.Failure("scripted failure after the tool call", retryable = true)
            } else {
                AgentOutcome.Success(buildJsonObject { put("text", "done after $attempt run(s)") })
            }
        }
    }
}

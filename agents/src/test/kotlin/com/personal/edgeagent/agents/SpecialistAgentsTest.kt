package com.personal.edgeagent.agents

import com.personal.edgeagent.core.common.RetryPolicy
import com.personal.edgeagent.domain.agent.AgentConfig
import com.personal.edgeagent.domain.agent.AgentDescriptor
import com.personal.edgeagent.domain.agent.ExecutionPlan
import com.personal.edgeagent.domain.agent.NodeStatus
import com.personal.edgeagent.domain.agent.PlanNode
import com.personal.edgeagent.domain.agent.PlanResult
import com.personal.edgeagent.domain.agent.PlanStatus
import com.personal.edgeagent.domain.agent.textOrNull
import com.personal.edgeagent.domain.tools.ToolErrorCode
import com.personal.edgeagent.domain.tools.ToolResult
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private fun TestScope.fixture(configs: List<AgentConfig> = emptyList()) =
    AgentsFixture(backgroundScope, { testScheduler.currentTime }, configs)

private fun params(vararg pairs: Pair<String, Any>) = JsonObject(
    pairs.associate { (k, v) ->
        k to when (v) {
            is Boolean -> JsonPrimitive(v)
            is Number -> JsonPrimitive(v)
            else -> JsonPrimitive(v.toString())
        }
    },
)

private fun AgentsFixture.single(nodeId: String, agent: AgentDescriptor, p: JsonObject) =
    ExecutionPlan("p-$nodeId", listOf(builder.node(nodeId, agent, p)))

private fun PlanResult.output(nodeId: String) = nodes.getValue(nodeId).output!!

class SpecialistAgentsTest {
    @Test
    fun theDeviceAgentReadsStatusThroughItsOwnToolAndSummarisesIt() = runTest {
        val fx = fixture()
        fx.invokers.handler = {
            ToolResult.Success(
                buildJsonObject {
                    put("network", "wifi")
                    put("battery", buildJsonObject { put("percent", 82); put("charging", true) })
                },
            )
        }
        val result = fx.engine.run(fx.single("s", AgentDescriptors.device, params("action" to "status")))
        assertEquals(PlanStatus.SUCCESS, result.status)
        assertEquals("Battery 82% (charging), network wifi", result.output("s").textOrNull("summary"))
        assertEquals(listOf("device.status"), fx.invokers.calls.map { it.toolName })
    }

    @Test
    fun theFlashlightArgumentsComeFromThePlanAndNothingElse() = runTest {
        val fx = fixture()
        fx.engine.run(fx.single("f", AgentDescriptors.device, params("action" to "flashlight", "enabled" to false)))
        val call = fx.invokers.calls.single()
        assertEquals("flashlight.toggle", call.toolName)
        assertEquals(mapOf<String, Any?>("enabled" to false), call.arguments)
    }

    @Test
    fun eachAgentGetsAnInvokerLimitedToItsOwnToolsAndTheTaskItRunsIn() = runTest {
        val fx = fixture()
        fx.engine.run(fx.single("a", AgentDescriptors.apps, params("action" to "web", "query" to "weather")))
        val (taskId, agentId, allowed) = fx.invokers.grants.single()
        assertEquals("apps", agentId)
        assertTrue(taskId.isNotBlank())
        assertEquals(AgentDescriptors.apps.allowedTools, allowed)
        assertFalse("flashlight.toggle" in allowed)
    }

    @Test
    fun aToolOutsideTheAgentsGrantIsDeniedAndShowsAsAFailedStep() = runTest {
        val fx = fixture(listOf(AgentConfig("device", enabled = true, toolNames = setOf("device.status"))))
        runCurrent()
        val result = fx.engine.run(fx.single("f", AgentDescriptors.device, params("action" to "flashlight")))
        assertEquals(NodeStatus.FAILED, result.nodes.getValue("f").status)
        assertTrue(result.nodes.getValue("f").message!!.contains("Not allowed"))
    }

    @Test
    fun aFailedToolSurfacesItsMessageAndTheOtherStepStillSucceeds() = runTest {
        val fx = fixture()
        fx.invokers.handler = { call ->
            if (call.toolName == "volume.set") ToolResult.Failure(ToolErrorCode.EXECUTION_FAILED, "no audio", false)
            else ToolResult.Success(JsonPrimitive("ok"))
        }
        val plan = ExecutionPlan(
            "p",
            listOf(
                fx.builder.node("vol", AgentDescriptors.device, params("action" to "volume", "percent" to 30)),
                fx.builder.node("web", AgentDescriptors.apps, params("action" to "web", "query" to "x")),
            ),
        )
        val result = fx.engine.run(plan)
        assertEquals(PlanStatus.PARTIAL_SUCCESS, result.status)
        assertEquals("no audio", result.nodes.getValue("vol").message)
        assertEquals(NodeStatus.SUCCEEDED, result.nodes.getValue("web").status)
    }

    @Test
    fun anUnknownActionIsAFailureNotACrash() = runTest {
        val fx = fixture()
        val result = fx.engine.run(fx.single("x", AgentDescriptors.device, params("action" to "reboot")))
        assertEquals(NodeStatus.FAILED, result.nodes.getValue("x").status)
        assertTrue(fx.invokers.calls.isEmpty())
    }

    @Test
    fun aToolThatMayHaveHadAnEffectIsNotRetriedEvenWhenTheNodeAllowsIt() = runTest {
        val fx = fixture()
        fx.invokers.handler = { ToolResult.Failure(ToolErrorCode.TIMEOUT, "slow", retryable = true) }
        val node = fx.builder.node("v", AgentDescriptors.device, params("action" to "volume", "percent" to 10))
            .copy(retry = RetryPolicy(maxAttempts = 3, initialDelayMillis = 1))
        val result = fx.engine.run(ExecutionPlan("p", listOf(node)))
        assertEquals(1, fx.invokers.calls.size)
        assertEquals(NodeStatus.FAILED, result.nodes.getValue("v").status)
    }

    @Test
    fun theWorkflowAgentIsOnByDefaultAndHandsTheSavedPlanToTheEngine() = runTest {
        val fx = fixture()
        runCurrent()
        assertTrue(fx.setting("workflow").config.enabled)
        fx.plans.save("Morning", ExecutionPlan("saved", listOf(PlanNode("inner", AgentIds.DEVICE,
            params = params("action" to "status")))))
        val node = PlanNode("run", AgentIds.WORKFLOW, params = params("workflow" to "morning"))
        val result = fx.engine.run(ExecutionPlan("p", listOf(node)))
        assertEquals(NodeStatus.SUCCEEDED, result.nodes.getValue("run").status)
        assertEquals(1, fx.invokers.calls.size)
    }

    @Test
    fun theWorkflowAgentRefusesAnUnknownWorkflowWithAReason() = runTest {
        val fx = fixture()
        runCurrent()
        val node = PlanNode("run", AgentIds.WORKFLOW, params = params("workflow" to "nothing"))
        val result = fx.engine.run(ExecutionPlan("p", listOf(node))).nodes.getValue("run")
        assertEquals(NodeStatus.FAILED, result.status)
        assertTrue(result.message.orEmpty().contains("nothing"))
    }

    @Test
    fun anAgentConfiguredForOneRunAtATimeNeverOverlapsWithItself() = runTest {
        val fx = fixture()
        val peak = peakOverlap(fx, permits = 1, runs = 3)
        assertEquals(1, peak)
        assertEquals(300L, testScheduler.currentTime)
    }

    @Test
    fun twoPermitsLetTwoRunsOverlap() = runTest {
        assertEquals(2, peakOverlap(fixture(), permits = 2, runs = 4))
    }

    private suspend fun TestScope.peakOverlap(fx: AgentsFixture, permits: Int, runs: Int): Int {
        var running = 0
        var peak = 0
        val jobs = List(runs) {
            async {
                fx.kit.limiter.limited("device", permits) {
                    running++
                    peak = maxOf(peak, running)
                    delay(RUN_MILLIS)
                    running--
                }
            }
        }
        advanceUntilIdle()
        jobs.awaitAll()
        return peak
    }
}

private const val RUN_MILLIS = 100L

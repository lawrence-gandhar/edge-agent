package com.personal.edgeagent.execution.engine

import com.personal.edgeagent.core.common.RetryPolicy
import com.personal.edgeagent.core.common.getOrNull
import com.personal.edgeagent.domain.Capability
import com.personal.edgeagent.domain.agent.Agent
import com.personal.edgeagent.domain.agent.AgentCatalog
import com.personal.edgeagent.domain.agent.AgentInput
import com.personal.edgeagent.domain.agent.AgentOutcome
import com.personal.edgeagent.domain.agent.AgentRunContext
import com.personal.edgeagent.domain.agent.CapabilityGate
import com.personal.edgeagent.domain.agent.ExecutionLimits
import com.personal.edgeagent.domain.agent.ExecutionPlan
import com.personal.edgeagent.domain.agent.NodeStatus
import com.personal.edgeagent.domain.agent.PlanNode
import com.personal.edgeagent.domain.agent.PlanStatus
import com.personal.edgeagent.domain.agent.ToolEffects
import com.personal.edgeagent.domain.state.DomainEvent
import com.personal.edgeagent.domain.state.TaskStatus
import com.personal.edgeagent.execution.state.EventPublisher
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

private fun TestScope.fixture() = EngineFixture({ testScheduler.currentTime })

private fun params(vararg pairs: Pair<String, Any>) = JsonObject(
    pairs.associate { (name, value) ->
        name to (if (value is Number) JsonPrimitive(value) else JsonPrimitive(value.toString()))
    },
)

private fun node(id: String, agent: String, vararg pairs: Pair<String, Any>, after: Set<String> = emptySet()) =
    PlanNode(id, agent, dependsOn = after, params = params(*pairs))

/** An agent whose output carries a one-line summary, as the real agents' outputs do. */
private object Summarising : Agent {
    override val id = "summariser"

    override suspend fun run(input: AgentInput, context: AgentRunContext): AgentOutcome =
        AgentOutcome.Success(JsonObject(mapOf("summary" to JsonPrimitive("All is well"))))
}

private class SingleAgent(private val agent: Agent) : AgentCatalog {
    override fun find(agentId: String): Agent? = agent.takeIf { it.id == agentId }
}

/** A catalog that has lost every agent. */
private object NoAgents : AgentCatalog {
    override fun find(agentId: String): Agent? = null
}

private val RETRY = RetryPolicy(maxAttempts = 3, initialDelayMillis = 10, factor = 1.0)

class EngineBehaviourTest {
    @Test
    fun anAgentSwitchedOffAfterValidationFailsItsStepAndDoesNotCrashTheEngine() = runTest {
        val fx = fixture()
        val events = EventPublisher(fx.eventStore, fx.time)
        val parts = EngineParts(
            catalog = NoAgents, // every agent is gone by the time a step starts
            validator = DagValidator(fx.catalog, CapabilityGate { true }),
            runner = NodeRunner(ToolEffects { false }),
            recorder = NodeRecorder(fx.tasks, events, fx.monitor, fx.time),
            state = fx.state,
            tools = fx.tools,
            clock = { testScheduler.currentTime },
        )
        val plan = ExecutionPlan("p", listOf(node("a", "fast"), node("b", "fast")))
        val result = AgentExecutionEngine(parts, fx.monitor).run(plan)
        assertEquals(PlanStatus.FAILED, result.status)
        assertEquals(NodeStatus.FAILED, result.nodes.getValue("a").status)
        assertTrue(result.nodes.getValue("a").message!!.contains("no longer available"))
    }

    @Test
    fun theMonitorShowsWhatAFinishedStepSaid() = runTest {
        val fx = fixture()
        val events = EventPublisher(fx.eventStore, fx.time)
        val catalog = SingleAgent(Summarising)
        val parts = EngineParts(
            catalog = catalog,
            validator = DagValidator(catalog, CapabilityGate { true }),
            runner = NodeRunner(ToolEffects { false }),
            recorder = NodeRecorder(fx.tasks, events, fx.monitor, fx.time),
            state = fx.state,
            tools = fx.tools,
            clock = { testScheduler.currentTime },
        )
        AgentExecutionEngine(parts, fx.monitor).run(ExecutionPlan("p", listOf(node("a", "summariser"))))
        val shown = fx.monitor.current.value!!.nodes.single()
        assertEquals(NodeStatus.SUCCEEDED, shown.status)
        assertEquals("All is well", shown.message)
    }

    @Test
    fun cancellingThePlanCancelsEveryRunningNodeAndRecordsIt() = runTest {
        val fx = fixture()
        val nodes = listOf(node("h1", "hang"), node("h2", "hang"), node("h3", "hang", after = setOf("h1")))
        val plan = ExecutionPlan("cancel", nodes)
        val job = launch { fx.engine.run(plan) }
        advanceTimeBy(100)
        runCurrent()
        job.cancel()
        job.join()
        assertEquals(100L, testScheduler.currentTime)
        val view = fx.monitor.current.value!!
        assertTrue(view.finished)
        assertEquals(PlanStatus.CANCELLED, view.status)
        assertTrue(view.nodes.all { it.status == NodeStatus.CANCELLED })
        val stored = fx.tasks.byPlan("cancel").getOrNull()!!
        assertTrue(stored.all { it.status == TaskStatus.CANCELLED })
    }

    @Test
    fun aHangingNodeTimesOutAtItsOwnLimitAndItsDependentIsSkipped() = runTest {
        val fx = fixture()
        val hang = PlanNode("h", "hang", timeoutMillis = 2_000)
        val after = node("after", "fast", after = setOf("h"))
        val side = node("side", "fast")
        val result = fx.engine.run(ExecutionPlan("timeout", listOf(hang, after, side)))
        assertEquals(2_000L, testScheduler.currentTime)
        assertEquals(NodeStatus.TIMED_OUT, result.nodes.getValue("h").status)
        assertEquals(NodeStatus.SKIPPED, result.nodes.getValue("after").status)
        assertEquals(NodeStatus.SUCCEEDED, result.nodes.getValue("side").status)
        assertEquals(PlanStatus.PARTIAL_SUCCESS, result.status)
    }

    @Test
    fun aStepThatRunsAfterAnotherWaitsForItAndStillRunsWhenItFailed() = runTest {
        val fx = fixture()
        val first = node("first", "fail", "message" to "scripted failure", "delayMillis" to 1_000)
        val turn = PlanNode("turn", "fast", runsAfter = setOf("first"))
        val needs = node("needs", "fast", after = setOf("first"))
        val result = fx.engine.run(ExecutionPlan("turns", listOf(turn, first, needs)))
        assertEquals(NodeStatus.FAILED, result.nodes.getValue("first").status)
        assertEquals(NodeStatus.SUCCEEDED, result.nodes.getValue("turn").status)
        assertEquals(NodeStatus.SKIPPED, result.nodes.getValue("needs").status)
        // It took its turn only after the first had finished (the failing agent takes a second).
        assertTrue(fx.probe.intervals.getValue("turn").startMillis >= 1_000)
    }

    @Test
    fun aTurnTakingCycleIsRefusedLikeAnyOther() = runTest {
        val loop = listOf(PlanNode("a", "fast", runsAfter = setOf("b")), PlanNode("b", "fast", runsAfter = setOf("a")))
        val verdict = fixture().engine.run(ExecutionPlan("loop", loop))
        assertEquals(PlanStatus.INVALID, verdict.status)
        assertTrue(verdict.message!!.contains("cycle"))
    }

    @Test
    fun thePlanTimeoutStopsEverythingAndMarksWhatWasCutShort() = runTest {
        val fx = fixture()
        val limits = ExecutionLimits(planTimeoutMillis = 1_000)
        val plan = ExecutionPlan("slow", listOf(node("h", "hang"), node("n", "fast", after = setOf("h"))), limits)
        val result = fx.engine.run(plan)
        assertEquals(1_000L, testScheduler.currentTime)
        assertEquals(PlanStatus.TIMED_OUT, result.status)
        assertEquals(NodeStatus.TIMED_OUT, result.nodes.getValue("h").status)
        assertEquals(NodeStatus.TIMED_OUT, result.nodes.getValue("n").status)
        assertEquals(PlanStatus.TIMED_OUT, fx.monitor.current.value!!.status)
    }

    @Test
    fun anAgentThatDelegatesToItselfWithTheSameParametersIsStopped() = runTest {
        val fx = fixture()
        val result = fx.engine.run(ExecutionPlan("loop", listOf(node("root", "delegator", "selfLoop" to true))))
        val root = result.nodes.getValue("root")
        assertEquals(NodeStatus.FAILED, root.status)
        assertTrue(root.message!!, root.message!!.contains("loop"))
    }

    @Test
    fun delegationDeeperThanTheLimitIsRefused() = runTest {
        val fx = fixture()
        val result = fx.engine.run(ExecutionPlan("deep", listOf(node("root", "delegator", "recurse" to true))))
        val root = result.nodes.getValue("root")
        assertEquals(NodeStatus.FAILED, root.status)
        assertTrue(root.message!!, root.message!!.contains("deeper"))
        val depths = fx.monitor.current.value!!.nodes.map { it.depth }
        assertEquals(listOf(0, 1, 2, 3), depths.sorted())
    }

    @Test
    fun delegatedWorkRunsAsChildTasksWithTheirParentAndDepth() = runTest {
        val fx = fixture()
        val result = fx.engine.run(ExecutionPlan("parent", listOf(node("root", "delegator"))))
        assertEquals(PlanStatus.SUCCESS, result.status)
        val nodes = fx.monitor.current.value!!.nodes
        val root = nodes.first { it.nodeId == "root" }
        val child = nodes.first { it.nodeId == "child" }
        assertEquals(0, root.depth)
        assertEquals(1, child.depth)
        assertEquals(root.taskId, child.parentTaskId)
        assertEquals(root.taskId, fx.tasks.find(child.taskId).getOrNull()!!.parentId)
        assertNotNull(result.nodes.getValue("root").output!!["child"])
    }

    @Test
    fun tenNodesWithACapOfFourNeverRunMoreThanFourAtOnce() = runTest {
        val fx = fixture()
        val nodes = (1..10).map { node("n$it", "fast", "delayMillis" to 100) }
        val result = fx.engine.run(ExecutionPlan("cap", nodes, ExecutionLimits(maxConcurrentAgents = 4)))
        assertEquals(PlanStatus.SUCCESS, result.status)
        assertEquals(4, fx.probe.maxObserved)
        assertEquals(300L, testScheduler.currentTime)
    }

    @Test
    fun higherPriorityNodesGetTheFreePermitFirst() = runTest {
        val fx = fixture()
        val nodes = listOf(
            node("low", "fast", "delayMillis" to 100),
            PlanNode("high", "fast", priority = 5, params = params("delayMillis" to 100)),
        )
        fx.engine.run(ExecutionPlan("priority", nodes, ExecutionLimits(maxConcurrentAgents = 1)))
        assertTrue(fx.probe.intervals.getValue("high").startMillis < fx.probe.intervals.getValue("low").startMillis)
    }

    @Test
    fun aRetryableFailureIsRetriedUntilItSucceeds() = runTest {
        val fx = fixture()
        val flaky = PlanNode("f", "fail", retry = RETRY, params = params("retryable" to true, "failTimes" to 2))
        val result = fx.engine.run(ExecutionPlan("retry", listOf(flaky)))
        assertEquals(NodeStatus.SUCCEEDED, result.nodes.getValue("f").status)
        assertEquals(3, result.nodes.getValue("f").attempts)
    }

    @Test
    fun aFailureThatIsNotRetryableIsNotRetried() = runTest {
        val fx = fixture()
        val once = PlanNode("f", "fail", retry = RETRY, params = params("retryable" to false, "failTimes" to 1))
        val result = fx.engine.run(ExecutionPlan("noretry", listOf(once)))
        assertEquals(NodeStatus.FAILED, result.nodes.getValue("f").status)
        assertEquals(1, result.nodes.getValue("f").attempts)
    }

    @Test
    fun aNodeThatMayHaveHadAnEffectIsNeverRetried() = runTest {
        val fx = fixture()
        val unsafe = PlanNode("u", "tooling", retry = RETRY, params = params("tools" to "send.thing", "failTimes" to 1))
        val result = fx.engine.run(ExecutionPlan("unsafe", listOf(unsafe)))
        assertEquals(NodeStatus.FAILED, result.nodes.getValue("u").status)
        assertEquals(1, result.nodes.getValue("u").attempts)
        assertEquals(1, fx.toolCalls.count { it.toolName == "send.thing" })
    }

    @Test
    fun aNodeThatOnlyReadAnIdempotentToolMayBeRetried() = runTest {
        val fx = fixture()
        val safe = PlanNode("s", "tooling", retry = RETRY, params = params("tools" to "read.thing", "failTimes" to 1))
        val result = fx.engine.run(ExecutionPlan("safe", listOf(safe)))
        assertEquals(NodeStatus.SUCCEEDED, result.nodes.getValue("s").status)
        assertEquals(2, result.nodes.getValue("s").attempts)
        assertEquals(2, fx.toolCalls.count { it.toolName == "read.thing" })
    }

    @Test
    fun anOutputMissingARequiredKeyFailsTheNodeBeforeDependentsStart() = runTest {
        val fx = fixture()
        val strict = PlanNode("a", "fast", requiredOutputKeys = setOf("answer"))
        val result = fx.engine.run(ExecutionPlan("schema", listOf(strict, node("b", "fast", after = setOf("a")))))
        assertEquals(NodeStatus.FAILED, result.nodes.getValue("a").status)
        assertTrue(result.nodes.getValue("a").message!!.contains("answer"))
        assertEquals(NodeStatus.SKIPPED, result.nodes.getValue("b").status)
    }

    @Test
    fun anInvalidPlanIsRejectedBeforeAnyNodeRuns() = runTest {
        val fx = fixture()
        fx.unavailable = setOf(Capability.FLASHLIGHT)
        val loop = listOf(node("a", "fast", after = setOf("b")), node("b", "fast", after = setOf("a")))
        val cycle = ExecutionPlan("c", loop)
        val unknownAgent = ExecutionPlan("u", listOf(node("a", "nobody")))
        val unknownDependency = ExecutionPlan("d", listOf(node("a", "fast", after = setOf("ghost"))))
        val torch = PlanNode("a", "fast", requiredCapabilities = setOf(Capability.FLASHLIGHT))
        val needsTorch = ExecutionPlan("t", listOf(torch))
        val duplicate = ExecutionPlan("x", listOf(node("a", "fast"), node("a", "fast")))
        val tooBig = ExecutionPlan("big", (1..5).map { node("n$it", "fast") }, ExecutionLimits(maxNodes = 4))
        val plans = listOf(cycle, unknownAgent, unknownDependency, needsTorch, duplicate, tooBig)
        val verdicts = plans.map { fx.engine.run(it) }
        assertTrue(verdicts.all { it.status == PlanStatus.INVALID && it.message != null })
        assertTrue(verdicts[0].message!!.contains("cycle"))
        assertTrue(verdicts[3].message!!.contains("FLASHLIGHT"))
        assertTrue(fx.probe.intervals.isEmpty())
        assertEquals(0, fx.eventStore.recent(1000).size)
    }

    @Test
    fun taskRowsAndEventsAreRecordedWithIdentifiersOnly() = runTest {
        val fx = fixture()
        fx.engine.run(MockPlans0.single("rec"))
        val tasks = fx.tasks.byPlan("rec").getOrNull()!!
        assertEquals(listOf(TaskStatus.SUCCEEDED), tasks.map { it.status })
        val events = fx.eventStore.recent(1000).map { it.event }
        assertTrue(events.any { it is DomainEvent.TaskAssigned })
        assertTrue(events.any { it is DomainEvent.TaskCompleted && it.success })
        assertFalse(events.joinToString().contains("secret-parameter"))
    }
}

private object MockPlans0 {
    fun single(id: String) = ExecutionPlan(id, listOf(node("only", "fast", "text" to "secret-parameter")))
}

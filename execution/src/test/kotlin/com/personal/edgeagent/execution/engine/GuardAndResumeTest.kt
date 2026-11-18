package com.personal.edgeagent.execution.engine

import com.personal.edgeagent.core.testing.InMemoryArtifactStore
import com.personal.edgeagent.core.common.getOrNull
import com.personal.edgeagent.domain.agent.CapabilityGate
import com.personal.edgeagent.domain.agent.ExecutionPlan
import com.personal.edgeagent.domain.agent.NodeGuard
import com.personal.edgeagent.domain.agent.NodeResult
import com.personal.edgeagent.domain.agent.NodeStatus
import com.personal.edgeagent.domain.agent.PlanNode
import com.personal.edgeagent.domain.agent.PlanStatus
import com.personal.edgeagent.domain.agent.StepCondition
import com.personal.edgeagent.domain.agent.ToolEffects
import com.personal.edgeagent.domain.recovery.ProcessIdentity
import com.personal.edgeagent.domain.state.TaskStatus
import com.personal.edgeagent.execution.state.EventPublisher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

private fun TestScope.fixture() = EngineFixture({ testScheduler.currentTime })

private fun text(value: String) = JsonObject(mapOf("text" to JsonPrimitive(value)))

private val onTrue = StepCondition.OutputExists("a", "text")
private val alwaysAllow = NodeGuard { _, _ -> true }
private val neverAllow = NodeGuard { _, _ -> false }

private fun TestScope.engineWith(fx: EngineFixture, guard: NodeGuard?, artifacts: InMemoryArtifactStore? = null) =
    AgentExecutionEngine(
        EngineParts(
            catalog = fx.catalog,
            validator = DagValidator(fx.catalog, CapabilityGate { true }),
            runner = NodeRunner(ToolEffects { false }),
            recorder = NodeRecorder(
                fx.tasks, EventPublisher(fx.eventStore, fx.time), fx.monitor, fx.time,
                ProcessIdentity { "process-a" }, artifacts,
            ),
            state = fx.state,
            tools = fx.tools,
            clock = { testScheduler.currentTime },
            guard = guard,
        ),
        fx.monitor,
    )

class TaskStateMachineTest {
    private val legal = mapOf(
        TaskStatus.PENDING to setOf(
            TaskStatus.RUNNING, TaskStatus.SKIPPED, TaskStatus.CANCELLED, TaskStatus.FAILED, TaskStatus.TIMED_OUT,
        ),
        TaskStatus.RUNNING to setOf(
            TaskStatus.SUCCEEDED, TaskStatus.FAILED, TaskStatus.CANCELLED, TaskStatus.TIMED_OUT, TaskStatus.INTERRUPTED,
        ),
        TaskStatus.INTERRUPTED to setOf(TaskStatus.PENDING, TaskStatus.NEEDS_REVIEW, TaskStatus.FAILED),
        TaskStatus.NEEDS_REVIEW to setOf(TaskStatus.PENDING, TaskStatus.CANCELLED),
    )

    @Test
    fun everyPairOfStatusesIsAllowedOnlyWhenTheTableSaysSo() {
        for (from in TaskStatus.entries) {
            for (to in TaskStatus.entries) {
                val expected = from == to || to in legal[from].orEmpty()
                assertEquals("$from to $to", expected, TaskStateMachine.canMove(from, to))
            }
        }
    }

    @Test
    fun aFinishedTaskNeverComesBackAndAnIllegalMoveRaisesAnError() {
        val finished = listOf(TaskStatus.SUCCEEDED, TaskStatus.FAILED, TaskStatus.CANCELLED, TaskStatus.SKIPPED)
        for (status in finished) assertFalse(TaskStateMachine.canMove(status, TaskStatus.RUNNING))
        val error = runCatching { TaskStateMachine.require(TaskStatus.SUCCEEDED, TaskStatus.RUNNING) }.exceptionOrNull()
        assertTrue(error is IllegalStateException)
        assertTrue(error?.message.orEmpty().contains("SUCCEEDED"))
        TaskStateMachine.require(TaskStatus.RUNNING, TaskStatus.RUNNING)
    }

    @Test
    fun nothingGoesStraightFromWaitingToFinishedWithoutRunning() {
        assertFalse(TaskStateMachine.canMove(TaskStatus.PENDING, TaskStatus.SUCCEEDED))
        assertFalse(TaskStateMachine.canMove(TaskStatus.RUNNING, TaskStatus.PENDING))
        assertFalse(TaskStateMachine.canMove(TaskStatus.NEEDS_REVIEW, TaskStatus.SUCCEEDED))
    }
}

class GuardTest {
    @Test
    fun aStepWhoseConditionIsFalseIsSkippedAndSoIsEverythingThatWaitsForIt() = runTest {
        val fx = fixture()
        val nodes = listOf(
            PlanNode("a", "fast", params = text("x")),
            PlanNode("b", "fast", setOf("a"), guard = onTrue),
            PlanNode("c", "fast", setOf("b")),
            PlanNode("d", "fast", setOf("a")),
        )
        val result = engineWith(fx, neverAllow).run(ExecutionPlan("p", nodes))
        assertEquals(NodeStatus.SUCCEEDED, result.nodes.getValue("a").status)
        assertEquals(NodeStatus.SKIPPED, result.nodes.getValue("b").status)
        assertEquals("Its condition was not met", result.nodes.getValue("b").message)
        assertEquals(NodeStatus.SKIPPED, result.nodes.getValue("c").status)
        assertEquals("a step with no condition still runs", NodeStatus.SUCCEEDED, result.nodes.getValue("d").status)
        assertEquals(PlanStatus.PARTIAL_SUCCESS, result.status)
        assertEquals(TaskStatus.SKIPPED, fx.tasks.find("p:b").getOrNull()?.status)
    }

    @Test
    fun aStepWhoseConditionIsTrueRunsWithTheOutputsItWaitedFor() = runTest {
        val fx = fixture()
        var seen: Map<String, JsonObject> = emptyMap()
        val guard = NodeGuard { _, outputs -> seen = outputs; true }
        val nodes = listOf(PlanNode("a", "fast", params = text("x")), PlanNode("b", "fast", setOf("a"), guard = onTrue))
        val result = engineWith(fx, guard).run(ExecutionPlan("p", nodes))
        assertEquals(PlanStatus.SUCCESS, result.status)
        assertEquals(setOf("a"), seen.keys)
    }

    @Test
    fun aConditionWithNothingToJudgeItFailsTheStepInsteadOfRunningIt() = runTest {
        val fx = fixture()
        val nodes = listOf(PlanNode("a", "fast", params = text("x")), PlanNode("b", "fast", setOf("a"), guard = onTrue))
        val result = engineWith(fx, guard = null).run(ExecutionPlan("p", nodes))
        assertEquals(NodeStatus.FAILED, result.nodes.getValue("b").status)
        assertTrue(result.nodes.getValue("b").message!!.contains("nothing can judge"))
    }

    @Test
    fun aConditionOnAStepTheNodeDoesNotWaitForIsAnInvalidPlan() = runTest {
        val fx = fixture()
        val nodes = listOf(PlanNode("a", "fast"), PlanNode("b", "fast", guard = onTrue))
        val result = engineWith(fx, alwaysAllow).run(ExecutionPlan("p", nodes))
        assertEquals(PlanStatus.INVALID, result.status)
        assertTrue(result.message!!.contains("does not depend on"))
    }
}

class ResumeTest {
    @Test
    fun aStepThatAlreadyFinishedIsNotRunAgainAndItsOutputFeedsTheStepsAfterIt() = runTest {
        val fx = fixture()
        val before = NodeResult("a", NodeStatus.SUCCEEDED, buildJsonObject { put("text", "stored") })
        val nodes = listOf(
            PlanNode("a", "echo", params = text("recomputed")),
            PlanNode("b", "echo", setOf("a"), params = text("")),
        )
        val result = engineWith(fx, null).resume(ExecutionPlan("p", nodes), mapOf("a" to before))
        assertEquals(PlanStatus.SUCCESS, result.status)
        assertEquals("a was not computed again", listOf("b"),
            (fx.catalog.find("echo") as com.personal.edgeagent.execution.mock.EchoAgent).received.map { it.nodeId })
        assertEquals("b received the stored output", "stored",
            fx.echoInput("b").upstream.getValue("a")["text"]?.let { (it as JsonPrimitive).content })
        assertEquals(NodeStatus.SUCCEEDED, result.nodes.getValue("a").status)
    }

    @Test
    fun aStepHandedToThePersonStaysFailedSoItsDependentsAreSkippedAndNothingRunsItAgain() = runTest {
        val fx = fixture()
        val review = NodeResult("a", NodeStatus.FAILED, message = "needs review")
        val nodes = listOf(PlanNode("a", "fast"), PlanNode("b", "fast", setOf("a")), PlanNode("c", "fast"))
        val result = engineWith(fx, null).resume(ExecutionPlan("p", nodes), mapOf("a" to review))
        assertEquals(NodeStatus.FAILED, result.nodes.getValue("a").status)
        assertEquals(NodeStatus.SKIPPED, result.nodes.getValue("b").status)
        assertEquals(NodeStatus.SUCCEEDED, result.nodes.getValue("c").status)
        assertNotNull(fx.monitor.current.value)
    }

    @Test
    fun restoredStepsKeepTheirStoredRowsAndOnlyNewWorkIsWritten() = runTest {
        val fx = fixture()
        val artifacts = InMemoryArtifactStore(fx.tasks)
        val engine = engineWith(fx, null, artifacts)
        val first = ExecutionPlan("p", listOf(PlanNode("a", "fast", params = text("x"))))
        engine.run(first)
        val stored = artifacts.byTask("p:a").getOrNull()!!
        assertEquals("the output is kept with its task", 1, stored.size)
        val createdAt = fx.tasks.find("p:a").getOrNull()!!.createdAtMillis
        fx.time.advance(java.time.Duration.ofSeconds(5))
        val again = ExecutionPlan("p", listOf(PlanNode("a", "fast"), PlanNode("b", "fast", setOf("a"))))
        engine.resume(again, mapOf("a" to NodeResult("a", NodeStatus.SUCCEEDED, JsonObject(emptyMap()))))
        assertEquals("the finished row was not rewritten", createdAt,
            fx.tasks.find("p:a").getOrNull()!!.createdAtMillis)
        assertEquals(TaskStatus.SUCCEEDED, fx.tasks.find("p:b").getOrNull()!!.status)
    }

    @Test
    fun everyTaskTheEngineWritesIsStampedWithTheProcessThatWroteIt() = runTest {
        val fx = fixture()
        engineWith(fx, null).run(ExecutionPlan("p", listOf(PlanNode("a", "fast"))))
        assertEquals("process-a", fx.tasks.find("p:a").getOrNull()!!.ownerProcess)
    }
}

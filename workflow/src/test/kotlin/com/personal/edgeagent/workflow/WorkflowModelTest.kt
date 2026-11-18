package com.personal.edgeagent.workflow

import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.domain.agent.ExecutionPlan
import com.personal.edgeagent.domain.agent.StepCondition
import com.personal.edgeagent.domain.workflow.WorkflowCodec
import com.personal.edgeagent.domain.workflow.WorkflowDefinition
import com.personal.edgeagent.domain.workflow.WorkflowStep
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private fun definition(vararg steps: WorkflowStep) = WorkflowDefinition("wf", "Flow", "about", 1, steps.toList())

private fun compiled(definition: WorkflowDefinition): ExecutionPlan =
    (WorkflowCompiler.compile(definition, "run-1") as AppResult.Success).value

private fun problemOf(definition: WorkflowDefinition): String? = WorkflowCompiler.problem(definition)

class WorkflowCodecTest {
    @Test
    fun aDefinitionWithEveryFeatureSurvivesAWriteAndRead() {
        val original = WorkflowDefinition(
            "wf", "Full", "every field", 3,
            listOf(
                WorkflowStep("a", "device", params = buildJsonObject { put("action", "status") }),
                WorkflowStep(
                    "b", "notifications", setOf("a"),
                    condition = StepCondition.Not(StepCondition.OutputEquals("a", "battery.state", "low")),
                    approvalCheckpoint = true, timeoutMillis = 1234, attempts = 2,
                ),
                WorkflowStep("c", "device", setOf("a", "b"), condition = StepCondition.OutputExists("a", "x")),
            ),
            builtIn = true,
        )
        val restored = (WorkflowCodec.decode(WorkflowCodec.encode(original)) as AppResult.Success).value
        assertEquals(original, restored)
    }

    @Test
    fun textThatIsNotAWorkflowIsRefusedNotGuessedAt() {
        assertTrue(WorkflowCodec.decode("not json") is AppResult.Failure)
        assertTrue(WorkflowCodec.decode("{}") is AppResult.Failure)
        val unknown = WorkflowCodec.encode(definition(WorkflowStep("a", "device")))
            .replace("\"steps\":[", "\"steps\":[{\"stepId\":\"z\",\"agentId\":\"d\",\"dependsOn\":[],\"params\":{}," +
                "\"condition\":{\"type\":\"eval\"},\"approvalCheckpoint\":false,\"timeoutMillis\":1,\"attempts\":1},")
        assertTrue("an unknown condition type is an error", WorkflowCodec.decode(unknown) is AppResult.Failure)
    }
}

class WorkflowCompilerTest {
    @Test
    fun eachStepBecomesOneNodeWithItsDependenciesAndParameters() {
        val params = JsonObject(mapOf("action" to JsonPrimitive("status")))
        val plan = compiled(
            definition(
                WorkflowStep("a", "device", params = params),
                WorkflowStep("b", "device", setOf("a"), timeoutMillis = 5000, attempts = 3),
            ),
        )
        assertEquals("run-1", plan.id)
        assertEquals(listOf("a", "b"), plan.nodes.map { it.nodeId })
        assertEquals(params, plan.nodes[0].params)
        assertEquals(setOf("a"), plan.nodes[1].dependsOn)
        assertEquals(5000L, plan.nodes[1].timeoutMillis)
        assertEquals(3, plan.nodes[1].retry.maxAttempts)
    }

    @Test
    fun anApprovalCheckpointAddsAStepThatTheGuardedStepWaitsFor() {
        val plan = compiled(
            definition(
                WorkflowStep("a", "device"),
                WorkflowStep("send", "notifications", setOf("a"), approvalCheckpoint = true),
            ),
        )
        val checkpoint = plan.nodes.first { it.nodeId == "send.approval" }
        val send = plan.nodes.first { it.nodeId == "send" }
        assertEquals(CHECKPOINT_AGENT_ID, checkpoint.agentId)
        assertEquals(setOf("a"), checkpoint.dependsOn)
        assertEquals(setOf("a", "send.approval"), send.dependsOn)
    }

    @Test
    fun aConditionIsKeptOnTheNodeAndOnItsCheckpointSoThePersonIsNotAskedForASkippedStep() {
        val condition = StepCondition.OutputExists("a", "x")
        val plan = compiled(
            definition(
                WorkflowStep("a", "device"),
                WorkflowStep("b", "device", setOf("a"), condition = condition, approvalCheckpoint = true),
            ),
        )
        assertEquals(condition, plan.nodes.first { it.nodeId == "b" }.guard)
        assertEquals(condition, plan.nodes.first { it.nodeId == "b.approval" }.guard)
    }

    @Test
    fun definitionsThatCannotRunAreRefusedWithAReason() {
        assertNotNull(problemOf(definition(WorkflowStep("a", "device")).copy(name = " ")))
        assertNotNull(problemOf(definition()))
        assertNotNull("duplicate id", problemOf(definition(WorkflowStep("a", "d"), WorkflowStep("a", "d"))))
        assertNotNull("bad id", problemOf(definition(WorkflowStep("a b", "d"))))
        assertNotNull("reserved suffix", problemOf(definition(WorkflowStep("x.approval", "d"))))
        assertNotNull("unknown dependency", problemOf(definition(WorkflowStep("a", "d", setOf("zzz")))))
        assertNotNull("self dependency", problemOf(definition(WorkflowStep("a", "d", setOf("a")))))
        assertNotNull("attempts", problemOf(definition(WorkflowStep("a", "d", attempts = 9))))
        assertNotNull("time limit", problemOf(definition(WorkflowStep("a", "d", timeoutMillis = 0))))
        val onOther = definition(
            WorkflowStep("a", "d"),
            WorkflowStep("b", "d", condition = StepCondition.OutputExists("a", "x")),
        )
        assertNotNull("a condition must look only at steps it waits for", problemOf(onOther))
        assertNull(problemOf(definition(WorkflowStep("a", "d"))))
        assertTrue(WorkflowCompiler.compile(onOther, "r") is AppResult.Failure)
    }

    @Test
    fun theBuiltInWorkflowsCompile() {
        BuiltInWorkflows.all.forEach { assertNull(it.name, problemOf(it)) }
        val morning = compiled(BuiltInWorkflows.morning)
        assertTrue("the two morning steps do not wait for each other", morning.nodes.all { it.dependsOn.isEmpty() })
    }
}

class ConditionEvaluatorTest {
    private val outputs = mapOf(
        "a" to buildJsonObject {
            put("state", "low")
            put("count", 3)
            put("battery", buildJsonObject { put("level", "12") })
        },
    )

    private fun allows(condition: StepCondition) = ConditionEvaluator.allows(condition, outputs)

    @Test
    fun equalsComparesTheTextOfAValueFoundByADottedPath() {
        assertTrue(allows(StepCondition.OutputEquals("a", "state", "low")))
        assertTrue(allows(StepCondition.OutputEquals("a", "battery.level", "12")))
        assertTrue("numbers compare by their text", allows(StepCondition.OutputEquals("a", "count", "3")))
        assertFalse(allows(StepCondition.OutputEquals("a", "state", "ok")))
    }

    @Test
    fun existsAndNotAreTotalSoAMissingThingIsFalseNotAnError() {
        assertTrue(allows(StepCondition.OutputExists("a", "battery.level")))
        assertFalse(allows(StepCondition.OutputExists("a", "battery.missing")))
        assertFalse(allows(StepCondition.OutputExists("missing", "state")))
        assertFalse(allows(StepCondition.OutputExists("a", "state.deeper")))
        assertTrue(allows(StepCondition.Not(StepCondition.OutputExists("a", "nothing"))))
        assertFalse(allows(StepCondition.Not(StepCondition.OutputEquals("a", "state", "low"))))
        assertFalse("an object is not plain text", allows(StepCondition.OutputEquals("a", "battery", "x")))
    }
}

package com.personal.edgeagent.agents

import com.personal.edgeagent.core.testing.FakeIdGenerator
import com.personal.edgeagent.domain.Capability
import com.personal.edgeagent.domain.agent.AgentConfig
import com.personal.edgeagent.domain.agent.CapabilityGate
import com.personal.edgeagent.domain.agent.NodeResult
import com.personal.edgeagent.domain.agent.NodeStatus
import com.personal.edgeagent.domain.agent.PlanResult
import com.personal.edgeagent.domain.agent.PlanSource
import com.personal.edgeagent.domain.agent.PlanStatus
import com.personal.edgeagent.domain.agent.SupervisorStatus
import com.personal.edgeagent.domain.models.ModelReadiness
import com.personal.edgeagent.domain.tools.ToolResult
import com.personal.edgeagent.execution.engine.DagValidator
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private fun TestScope.fixture(configs: List<AgentConfig> = emptyList()) =
    AgentsFixture(backgroundScope, { testScheduler.currentTime }, configs).also { runCurrent() }

private fun AgentsFixture.supervisor(): SupervisorAgent {
    val builder = PlanBuilder(FakeIdGenerator("plan"))
    val planners = listOf(
        RuleBasedPlanner(builder),
        LlmPlanner(model, builder, AgentSelector(gate), FakeIdGenerator("llm")),
    )
    return SupervisorAgent(planners, settings, validator, gate, engine)
}

private fun AgentsFixture.serveEverything() {
    invokers.handler = { call ->
        when (call.toolName) {
            "device.status" -> ToolResult.Success(
                buildJsonObject {
                    put("network", "wifi")
                    put("battery", buildJsonObject { put("percent", 64); put("charging", false) })
                },
            )
            "notifications.read" -> ToolResult.Success(notificationsJson(anItem("k1")))
            else -> ToolResult.Success(JsonNull)
        }
    }
}

class SupervisorTest {
    @Test
    fun theTwoPartRequestRunsDeviceAndNotificationAgentsAndAggregatesBoth() = runTest {
        val fx = fixture()
        fx.serveEverything()
        fx.model.say("One chat message from Sam.")
        val report = fx.supervisor().handle("Check my phone status and prepare a notification summary")
        assertEquals(SupervisorStatus.COMPLETED, report.status)
        assertEquals(PlanSource.RULE, report.source)
        assertEquals(setOf("Device Management", "Notification Intelligence"), report.steps.map { it.agentName }.toSet())
        assertTrue(report.answer.contains("Battery 64%"))
        assertTrue(report.answer.contains("One chat message from Sam."))
        assertEquals("the model was used only for the summary, not for planning", 1, fx.model.requests.size)
    }

    @Test
    fun aRequestNoTemplateKnowsIsPlannedByTheModelAndStillRunsOnTheSameEngine() = runTest {
        val fx = fixture()
        fx.serveEverything()
        fx.model.say("""{"nodes":[{"id":"s","agent":"device","dependsOn":[],"params":{"action":"status"}}]}""")
        val report = fx.supervisor().handle("how is my phone doing")
        assertEquals(SupervisorStatus.COMPLETED, report.status)
        assertEquals(PlanSource.MODEL, report.source)
    }

    @Test
    fun withNoLocalModelAModelDependentRequestIsRefusedBeforeAnythingRuns() = runTest {
        val fx = fixture()
        fx.unavailable = setOf(Capability.LOCAL_MODEL_INSTALLED, Capability.GEMINI_NANO)
        fx.serveEverything()
        val report = fx.supervisor().handle("summarize my notifications")
        assertEquals(SupervisorStatus.MODEL_UNAVAILABLE, report.status)
        assertTrue(fx.invokers.calls.isEmpty())
        assertTrue(fx.model.requests.isEmpty())
    }

    @Test
    fun capabilitiesAreRefreshedOncePerRequestBeforeAnythingIsDecided() = runTest {
        val fx = fixture()
        val order = mutableListOf<String>()
        val builder = PlanBuilder(FakeIdGenerator("plan"))
        val gate = CapabilityGate { order += "gate"; true }
        val supervisor = SupervisorAgent(
            listOf(RuleBasedPlanner(builder)), fx.settings, DagValidator(fx.catalog, gate), gate, fx.engine,
            refreshCapabilities = { order += "refresh" },
        )
        fx.serveEverything()
        supervisor.handle("what is my battery")
        assertEquals(listOf("refresh"), order.filter { it == "refresh" })
        assertEquals("refresh", order.first())
    }

    @Test
    fun aStepThatNeedsTheModelAsksForItToBeReadyAndATestRefusalExplainsWhy() = runTest {
        val fx = fixture()
        fx.serveEverything()
        var asked = 0
        val builder = PlanBuilder(FakeIdGenerator("plan"))
        val supervisor = SupervisorAgent(
            listOf(RuleBasedPlanner(builder)), fx.settings, fx.validator, fx.gate, fx.engine,
            readiness = ModelReadiness { asked++; "Could not load Gemma: out of memory" },
        )
        val refused = supervisor.handle("prepare a notification summary")
        assertEquals(SupervisorStatus.MODEL_UNAVAILABLE, refused.status)
        assertEquals("Could not load Gemma: out of memory", refused.answer)
        assertTrue(fx.invokers.calls.isEmpty())
        supervisor.handle("what is my battery")
        assertEquals("a request with no model step never asks for a model", 1, asked)
    }

    @Test
    fun aReplyWithTextThePersonSuppliedNeedsNoModelAtAll() = runTest {
        val fx = fixture()
        fx.unavailable = setOf(Capability.LOCAL_MODEL_INSTALLED, Capability.GEMINI_NANO)
        fx.invokers.handler = { call ->
            if (call.toolName == "notifications.read") ToolResult.Success(notificationsJson(anItem("k1")))
            else ToolResult.Success(JsonNull)
        }
        val report = fx.supervisor().handle("Reply to my latest notification saying \"On my way\"")
        assertEquals(SupervisorStatus.COMPLETED, report.status)
        assertTrue(fx.model.requests.isEmpty())
    }

    @Test
    fun aReplyThatNeedsADraftFromTheModelIsRefusedWhenThereIsNoModel() = runTest {
        val fx = fixture()
        fx.unavailable = setOf(Capability.LOCAL_MODEL_INSTALLED, Capability.GEMINI_NANO)
        val report = fx.supervisor().handle("Reply to my latest notification")
        assertEquals(SupervisorStatus.MODEL_UNAVAILABLE, report.status)
        assertTrue(fx.invokers.calls.isEmpty())
    }

    @Test
    fun aRequestOnlyTheModelCouldPlanReportsModelUnavailableInsteadOfGuessing() = runTest {
        val fx = fixture()
        fx.model.unavailable = "No model is loaded"
        val report = fx.supervisor().handle("organise my afternoon")
        assertEquals(SupervisorStatus.MODEL_UNAVAILABLE, report.status)
        assertEquals("No model is loaded", report.answer)
    }

    @Test
    fun aDeterministicRequestStillWorksWithNoModelAtAll() = runTest {
        val fx = fixture()
        fx.unavailable = setOf(Capability.LOCAL_MODEL_INSTALLED, Capability.GEMINI_NANO)
        fx.model.unavailable = "No model is loaded"
        fx.serveEverything()
        val report = fx.supervisor().handle("what is my battery")
        assertEquals(SupervisorStatus.COMPLETED, report.status)
        assertTrue(fx.model.requests.isEmpty())
    }

    @Test
    fun aMissingDeviceFeatureStopsThePlanWithTheFeatureNamed() = runTest {
        val fx = fixture()
        fx.unavailable = setOf(Capability.NOTIFICATION_ACCESS)
        val report = fx.supervisor().handle("summarize my notifications")
        assertEquals(SupervisorStatus.INVALID_PLAN, report.status)
        assertTrue(report.answer.contains("NOTIFICATION_ACCESS"))
        assertTrue(fx.invokers.calls.isEmpty())
    }

    @Test
    fun aSwitchedOffAgentIsNamedAndNothingRuns() = runTest {
        val fx = fixture(listOf(AgentConfig("device", enabled = false)))
        val report = fx.supervisor().handle("what is my battery")
        assertEquals(SupervisorStatus.INVALID_PLAN, report.status)
        assertTrue(report.answer.contains("Device Management is switched off"))
        assertTrue(fx.invokers.calls.isEmpty())
    }

    @Test
    fun aCyclicPlanFromTheModelIsRejectedByTheValidatorBeforeItRuns() = runTest {
        val fx = fixture()
        fx.model.say(
            """{"nodes":[{"id":"a","agent":"device","dependsOn":["b"],"params":{}},""" +
                """{"id":"b","agent":"device","dependsOn":["a"],"params":{}}]}""",
        )
        val report = fx.supervisor().handle("something odd")
        assertEquals(SupervisorStatus.INVALID_PLAN, report.status)
        assertTrue(report.answer.contains("cycle"))
        assertTrue(fx.invokers.calls.isEmpty())
    }

    @Test
    fun aFailedStepShowsInTheAnswerWhileTheOtherStepStillReports() = runTest {
        val fx = fixture()
        fx.invokers.handler = { call ->
            if (call.toolName == "notifications.read") {
                ToolResult.Denied("listener is off")
            } else {
                ToolResult.Success(buildJsonObject { put("network", "wifi") })
            }
        }
        val report = fx.supervisor().handle("Check my phone status and prepare a notification summary")
        assertEquals(SupervisorStatus.PARTIAL, report.status)
        assertTrue(report.answer.contains("✓ Device Management"))
        assertTrue(report.answer.contains("✗ Notification Intelligence"))
        assertTrue(report.answer.contains("listener is off"))
    }

    @Test
    fun theSupervisorItselfNeverCallsATool() = runTest {
        val fx = fixture()
        fx.serveEverything()
        fx.supervisor().handle("organise my afternoon")
        assertFalse(fx.invokers.calls.any { it.toolName.isNotEmpty() })
    }
}

class ResultAggregatorTest {
    private val builder = PlanBuilder(FakeIdGenerator("a"))
    private val noParams = JsonObject(emptyMap())
    private val plan = builder.plan(
        listOf(
            builder.node("one", AgentDescriptors.device, noParams),
            builder.node("two", AgentDescriptors.apps, noParams),
        ),
    )

    private fun result(status: PlanStatus, vararg nodes: NodeResult) =
        PlanResult("p", status, nodes.associateBy { it.nodeId })

    private val agents get() = AgentDescriptors.all.map {
        com.personal.edgeagent.domain.agent.AgentSetting(it, AgentConfig(it.id, true))
    }

    @Test
    fun everyPlanStatusMapsToOneSupervisorStatus() {
        val aggregator = ResultAggregator()
        val expected = mapOf(
            PlanStatus.SUCCESS to SupervisorStatus.COMPLETED,
            PlanStatus.PARTIAL_SUCCESS to SupervisorStatus.PARTIAL,
            PlanStatus.FAILED to SupervisorStatus.FAILED,
            PlanStatus.TIMED_OUT to SupervisorStatus.FAILED,
            PlanStatus.INVALID to SupervisorStatus.INVALID_PLAN,
            PlanStatus.CANCELLED to SupervisorStatus.CANCELLED,
        )
        assertEquals(PlanStatus.entries.toSet(), expected.keys)
        expected.forEach { (planStatus, supervisorStatus) ->
            val report = aggregator.report("r", PlanSource.RULE, plan, result(planStatus), agents)
            assertEquals(supervisorStatus, report.status)
        }
    }

    @Test
    fun stepsFollowPlanOrderAndUseTheAgentsDisplayName() {
        val report = ResultAggregator().report(
            "r", PlanSource.RULE, plan,
            result(
                PlanStatus.PARTIAL_SUCCESS,
                NodeResult("two", NodeStatus.FAILED, message = "no handler"),
                NodeResult("one", NodeStatus.SUCCEEDED, buildJsonObject { put("summary", "Battery 50%") }),
            ),
            agents,
        )
        assertEquals(listOf("one", "two"), report.steps.map { it.nodeId })
        assertEquals("✓ Device Management: Battery 50%\n✗ App Integration: no handler", report.answer)
    }

    @Test
    fun aStepThatNeverRanIsReportedAsSuch() {
        val report = ResultAggregator().report("r", PlanSource.RULE, plan, result(PlanStatus.FAILED), agents)
        assertEquals(NodeStatus.PENDING, report.steps.first().status)
        assertEquals("Did not run", report.steps.first().summary)
    }

    @Test
    fun anApprovedStepIsFlaggedSoTheScreenCanSayThePersonWasAsked() {
        val output = buildJsonObject { put("approval", JsonPrimitive("approved")) }
        val approved = NodeResult("one", NodeStatus.SUCCEEDED, output)
        val report = ResultAggregator().report("r", PlanSource.RULE, plan, result(PlanStatus.SUCCESS, approved), agents)
        assertTrue(report.waitedForApproval)
    }
}

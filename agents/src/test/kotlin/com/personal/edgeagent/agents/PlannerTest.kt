package com.personal.edgeagent.agents

import com.personal.edgeagent.core.testing.FakeIdGenerator
import com.personal.edgeagent.domain.Capability
import com.personal.edgeagent.domain.agent.PlanSource
import com.personal.edgeagent.domain.models.ModelReadiness
import com.personal.edgeagent.domain.agent.textOrNull
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private fun TestScope.fixture(unavailable: Set<Capability> = emptySet()) =
    AgentsFixture(backgroundScope, { testScheduler.currentTime }).also { it.unavailable = unavailable }

private suspend fun rule(request: String): PlanOutcome =
    RuleBasedPlanner(PlanBuilder(FakeIdGenerator("p"))).plan(request, emptyList())

private fun PlanOutcome.planned(): PlanOutcome.Planned = this as PlanOutcome.Planned

class RuleBasedPlannerTest {
    @Test
    fun aPhoneStatusRequestIsOneDeviceStep() = runTest {
        val plan = rule("What's my phone status?").planned()
        assertEquals(PlanSource.RULE, plan.source)
        val node = plan.plan.nodes.single()
        assertEquals("device", node.agentId)
        assertEquals("status", node.params.textOrNull("action"))
    }

    @Test
    fun theTwoPartRequestBecomesTwoIndependentParallelSteps() = runTest {
        val nodes = rule("Check my phone status and prepare a notification summary").planned().plan.nodes
        assertEquals(setOf("device", "notifications"), nodes.map { it.agentId }.toSet())
        assertTrue("no step waits for another", nodes.all { it.dependsOn.isEmpty() })
    }

    @Test
    fun aReplyIsAChainOfDraftThenAdviceThenSendAndTheSendWaitsForThePerson() = runTest {
        val nodes = rule("Reply to my latest notification saying \"On my way\"").planned().plan.nodes
        assertEquals(listOf("draft", "advice", "send"), nodes.map { it.nodeId })
        assertEquals(setOf("draft", "advice"), nodes.last().dependsOn)
        assertEquals("On my way", nodes.last().params.textOrNull("replyText"))
        assertEquals(FailurePolicy.PERSON_WAIT_MILLIS, nodes.last().timeoutMillis)
        assertEquals(1, nodes.last().retry.maxAttempts)
    }

    @Test
    fun aReplyTextCanFollowTheWordSayingWithoutQuotes() = runTest {
        val nodes = rule("reply to my last message saying thanks, see you at 8").planned().plan.nodes
        assertEquals("thanks, see you at 8", nodes.last().params.textOrNull("replyText"))
    }

    @Test
    fun theFlashlightVolumeAlarmOpenAndSearchTemplatesFillInTheirArguments() = runTest {
        val flash = rule("turn off the flashlight").planned().plan.nodes.single()
        assertEquals("false", flash.params.textOrNull("enabled"))
        assertEquals("true", rule("flashlight on please").planned().plan.nodes.single().params.textOrNull("enabled"))
        val volume = rule("set the media volume to 40").planned().plan.nodes.single()
        assertEquals("40", volume.params.textOrNull("percent"))
        val alarm = rule("set an alarm for 7:30").planned().plan.nodes.single()
        assertEquals("7", alarm.params.textOrNull("hour"))
        assertEquals("30", alarm.params.textOrNull("minute"))
        assertEquals("Calculator", rule("open Calculator").planned().plan.nodes.single().params.textOrNull("name"))
        val search = rule("search for rain tomorrow").planned().plan.nodes.single()
        assertEquals("rain tomorrow", search.params.textOrNull("query"))
    }

    @Test
    fun outOfRangeValuesAreNotTurnedIntoAPlan() = runTest {
        assertTrue(rule("set volume to 400") is PlanOutcome.NotUnderstood)
        assertTrue(rule("alarm at 25:61") is PlanOutcome.NotUnderstood)
    }

    @Test
    fun aRequestNoTemplateKnowsIsNotUnderstoodSoTheModelPlannerCanTry() = runTest {
        assertTrue(rule("write me a poem about autumn") is PlanOutcome.NotUnderstood)
    }

    @Test
    fun everyAgentStepCarriesTheCapabilitiesItNeedsAndTheOutputContract() = runTest {
        val node = rule("summarize my notifications").planned().plan.nodes.single()
        assertEquals(setOf(Capability.NOTIFICATION_ACCESS), node.requiredCapabilities)
        assertEquals(setOf("summary"), node.requiredOutputKeys)
    }
}

class LlmPlannerTest {
    private fun TestScope.planner(fx: AgentsFixture) =
        LlmPlanner(fx.model, fx.builder, AgentSelector(fx.gate), FakeIdGenerator("llm"))

    @Test
    fun aWellFormedPlanFromTheModelBecomesAPlanMarkedAsModelMade() = runTest {
        val fx = fixture()
        runCurrent()
        fx.model.say(
            """Sure: {"nodes":[{"id":"a","agent":"device","dependsOn":[],"params":{"action":"status"}},""" +
                """{"id":"b","agent":"apps","dependsOn":["a"],"params":{"action":"web","query":"battery tips"}}]}""",
        )
        val outcome = planner(fx).plan("find battery tips if my battery is low", fx.settings.all()).planned()
        assertEquals(PlanSource.MODEL, outcome.source)
        assertEquals(listOf("a", "b"), outcome.plan.nodes.map { it.nodeId })
        assertEquals(setOf("a"), outcome.plan.nodes[1].dependsOn)
    }

    @Test
    fun repliesWithAMissingClosingBraceAreRepairedAndStillCheckedStrictly() = runTest {
        val fx = fixture()
        runCurrent()
        // Word for word what the local model answered on the emulator: the step object is never closed.
        val slips = mapOf(
            """{"nodes":[{"id":"n1","agent":"apps","dependsOn":[],"params":{"action":"alarm","hour":6,"minute":45}]}"""
                to "apps",
            """{"nodes":[{"id":"n1","agent":"apps","dependsOn":[],"params":{"action":"web","query":"x"}]}"""
                to "apps",
            """{"nodes":[{"id":"n1","agent":"device","dependsOn":[],"params":{"action":"status"}""" to "device",
        )
        slips.forEach { (reply, agent) ->
            fx.model.say(reply)
            val outcome = planner(fx).plan("anything", fx.settings.all()).planned()
            assertEquals(listOf(agent), outcome.plan.nodes.map { it.agentId })
        }
        fx.model.say("""{"nodes":[{"id":"n1","agent":"ghost","dependsOn":[],"params":{}]}""")
        assertTrue("a repaired reply naming an unknown agent is still refused",
            planner(fx).plan("anything", fx.settings.all()) is PlanOutcome.NotUnderstood)
    }

    @Test
    fun aPlanWrappedInAMarkdownFenceIsStillRead() = runTest {
        val fx = fixture()
        runCurrent()
        // Word for word what the local model answered on the phone for "how much memory is available".
        fx.model.say(
            "```json\n" +
                """{"nodes":[{"id":"n1","agent":"device","dependsOn":[],"params":{"action":"status"}}]}""" +
                "\n```",
        )
        val outcome = planner(fx).plan("how much memory is available", fx.settings.all()).planned()
        assertEquals(listOf("device"), outcome.plan.nodes.map { it.agentId })
    }

    @Test
    fun theRepairClosesOnlyWhatIsOpenAndLeavesGoodJsonAlone() {
        val good = """{"a":[1,2,{"b":"x]}"}],"c":true}"""
        assertEquals("text inside a string is not a bracket", good, JsonRepair.balanced(good))
        assertEquals("""{"a":[{"b":1}]}""", JsonRepair.balanced("""{"a":[{"b":1]}"""))
        assertEquals("""{"a":[1,2]}""", JsonRepair.balanced("""{"a":[1,2"""))
        assertEquals("""{"a":"cut"}""", JsonRepair.balanced("""{"a":"cut"""))
        assertEquals("a stray closer is dropped", """{"a":1}""", JsonRepair.balanced("""{"a":1}}"""))
    }

    @Test
    fun theModelIsOnlyToldAboutAgentsThatAreOnAndUsable() = runTest {
        val fx = fixture(unavailable = setOf(Capability.NOTIFICATION_ACCESS))
        runCurrent()
        fx.model.say("""{"nodes":[]}""")
        planner(fx).plan("anything", fx.settings.all())
        val prompt = fx.model.requests.single().systemPrompt
        assertTrue(prompt.contains("device:"))
        assertFalse("notification agent needs a capability that is missing", prompt.contains("notifications:"))
        assertFalse("saved workflows are started by a fixed phrase, not offered to the model",
            prompt.contains("workflow:"))
    }

    @Test
    fun plansThatBreakTheRulesAreRefusedWithAReason() = runTest {
        val fx = fixture()
        runCurrent()
        val bad = listOf(
            "not json at all",
            """{"nodes":[{"id":"a","agent":"ghost","params":{}}]}""",
            """{"nodes":[{"id":"a","agent":"device","params":{"nested":{"x":1}}}]}""",
            """{"nodes":[{"id":"BAD ID!","agent":"device","params":{}}]}""",
            """{"nodes":[]}""",
            """{"nodes":[""" + (1..7).joinToString(",") { """{"id":"n$it","agent":"device","params":{}}""" } + "]}",
        )
        bad.forEach { reply ->
            fx.model.say(reply)
            val outcome = planner(fx).plan("do something", fx.settings.all())
            assertTrue("accepted: $reply", outcome is PlanOutcome.NotUnderstood)
        }
    }

    @Test
    fun whenNoLocalModelCanAnswerThePlannerSaysSoAndNothingIsTriedElsewhere() = runTest {
        val fx = fixture()
        runCurrent()
        fx.model.unavailable = "No model is loaded"
        val outcome = planner(fx).plan("do something", fx.settings.all())
        assertEquals(PlanOutcome.ModelUnavailable("No model is loaded"), outcome)
        assertEquals(1, fx.model.requests.size)
    }

    @Test
    fun aModelThatCannotBeMadeReadyEndsPlanningWithItsReasonAndIsNeverAsked() = runTest {
        val fx = fixture()
        runCurrent()
        val planner = LlmPlanner(
            fx.model, fx.builder, AgentSelector(fx.gate), FakeIdGenerator("llm"),
            ModelReadiness { "No model is imported" },
        )
        val outcome = planner.plan("anything", fx.settings.all())
        assertEquals(PlanOutcome.ModelUnavailable("No model is imported"), outcome)
        assertTrue(fx.model.requests.isEmpty())
    }

    @Test
    fun aModelFailureIsNotUnderstoodNotACrash() = runTest {
        val fx = fixture()
        runCurrent()
        fx.model.failFirst = 1
        assertTrue(planner(fx).plan("do something", fx.settings.all()) is PlanOutcome.NotUnderstood)
    }
}

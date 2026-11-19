package com.personal.edgeagent.agents

import com.personal.edgeagent.domain.agent.ExecutionPlan
import com.personal.edgeagent.domain.agent.NodeStatus
import com.personal.edgeagent.domain.agent.textOrNull
import com.personal.edgeagent.domain.security.ApprovalId
import com.personal.edgeagent.domain.security.ApprovalStatus
import com.personal.edgeagent.domain.tools.ToolErrorCode
import com.personal.edgeagent.domain.tools.ToolResult
import kotlinx.coroutines.async
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private const val CLICK = """{"tool_call": {"name": "ui.click", "arguments": {"query": "Network"}}}"""

private fun TestScope.fixture() = AgentsFixture(backgroundScope, { testScheduler.currentTime })

private fun screen(vararg labels: String): JsonObject = buildJsonObject {
    put("p", "com.android.settings")
    put("n", JsonArray(labels.map { label -> buildJsonObject { put("t", label); put("b", "0,0,1,1") } }))
}

private fun AgentsFixture.plan(): ExecutionPlan {
    val goal = JsonObject(mapOf("goal" to JsonPrimitive("Open Network")))
    return ExecutionPlan("auto", listOf(builder.node("auto", AgentDescriptors.automation, goal)))
}

/** The screen answers `screen.read`; every other call succeeds. */
private fun AgentsFixture.serveScreen(vararg labels: String) {
    invokers.handler = { call ->
        val shown = if (call.toolName == "screen.read") screen(*labels) else JsonPrimitive("ok")
        ToolResult.Success(shown)
    }
}

class AutomationAgentTest {
    @Test
    fun theModelSeesTheLabelsOfTheScreenInsideADataBlockAndItsPickRunsThroughItsOwnInvoker() = runTest {
        val fx = fixture()
        fx.serveScreen("Network", "Display")
        fx.model.say(CLICK, "Opened Network.")
        val result = fx.engine.run(fx.plan())
        assertEquals(NodeStatus.SUCCEEDED, result.nodes.getValue("auto").status)
        assertEquals(listOf("screen.read", "ui.click"), fx.invokers.calls.map { it.toolName })
        val ask = fx.model.requests.first()
        assertTrue(ask.messages.single().text.contains("<data>"))
        assertTrue(ask.messages.single().text.contains("Network"))
        assertEquals(setOf("ui.click", "ui.input", "ui.global_action"), ask.tools.map { it.name }.toSet())
    }

    @Test
    fun aClickThatNeedsApprovalWaitsForThePersonAndIsSentOnlyAfterIt() = runTest {
        val fx = fixture()
        fx.invokers.handler = { call ->
            when {
                call.toolName == "screen.read" -> ToolResult.Success(screen("Network"))
                call.approvalId == null -> ToolResult.AwaitingApproval(ApprovalId("a1"))
                else -> ToolResult.Success(JsonPrimitive("ok"))
            }
        }
        fx.model.say(CLICK)
        val run = async { fx.engine.run(fx.plan()) }
        runCurrent()
        assertTrue("waiting", run.isActive)
        assertEquals(1, fx.invokers.calls.count { it.toolName == "ui.click" })
        fx.approvals.set("a1", ApprovalStatus.APPROVED)
        advanceUntilIdle()
        val node = run.await().nodes.getValue("auto")
        assertEquals(NodeStatus.SUCCEEDED, node.status)
        assertEquals(2, fx.invokers.calls.count { it.toolName == "ui.click" })
        assertEquals(ApprovalId("a1"), fx.invokers.calls.last().approvalId)
        val performed = (node.output!!["performed"] as JsonArray).map { (it as JsonPrimitive).content }
        assertEquals(listOf("ui.click"), performed)
    }

    private fun AgentsFixture.tapPlan(): ExecutionPlan {
        val params = JsonObject(mapOf("click" to JsonPrimitive("play video"), "first" to JsonPrimitive(true)))
        return ExecutionPlan("tap", listOf(builder.node("tap", AgentDescriptors.automation, params)))
    }

    @Test
    fun aFixedTapWaitsForTheControlToAppearAndNeedsNoModel() = runTest {
        val fx = fixture()
        var misses = 2
        fx.invokers.handler = {
            if (misses-- > 0) {
                ToolResult.Failure(ToolErrorCode.CAPABILITY_UNAVAILABLE, "No matching element for 'play video'", true)
            } else {
                ToolResult.Success(JsonPrimitive("ok"))
            }
        }
        val node = fx.engine.run(fx.tapPlan()).nodes.getValue("tap")
        assertEquals(NodeStatus.SUCCEEDED, node.status)
        assertEquals(listOf("ui.click", "ui.click", "ui.click"), fx.invokers.calls.map { it.toolName })
        assertEquals(true, fx.invokers.calls.first().arguments["first"])
        assertTrue(fx.model.requests.isEmpty())
    }

    @Test
    fun aListLongerThanTheScreenIsScrolledUntilTheControlShowsUp() = runTest {
        val fx = fixture()
        var misses = 4
        fx.invokers.handler = { call ->
            if (call.toolName == "ui.click" && misses-- > 0) {
                ToolResult.Failure(ToolErrorCode.CAPABILITY_UNAVAILABLE, "No matching element for 'play video'", true)
            } else {
                ToolResult.Success(JsonPrimitive("ok"))
            }
        }
        val node = fx.engine.run(fx.tapPlan()).nodes.getValue("tap")
        assertEquals(NodeStatus.SUCCEEDED, node.status)
        val names = fx.invokers.calls.map { it.toolName }
        assertEquals(5, names.count { it == "ui.click" })
        assertTrue("scrolls after the first misses", names.count { it == "ui.global_action" } >= 2)
        val scroll = fx.invokers.calls.first { it.toolName == "ui.global_action" }
        assertEquals("scroll_forward", scroll.arguments["action"])
    }

    @Test
    fun aFixedTapThatIsRefusedIsNotRepeated() = runTest {
        val fx = fixture()
        fx.invokers.handler = { ToolResult.Failure(ToolErrorCode.PERMISSION_REQUIRED, "Accessibility is off", false) }
        val node = fx.engine.run(fx.tapPlan()).nodes.getValue("tap")
        assertEquals(NodeStatus.FAILED, node.status)
        assertEquals(1, fx.invokers.calls.size)
    }

    @Test
    fun aStepWithoutAGoalFailsInsteadOfGuessing() = runTest {
        val fx = fixture()
        val bare = fx.builder.node("auto", AgentDescriptors.automation, JsonObject(emptyMap()))
        assertEquals(NodeStatus.FAILED, fx.engine.run(ExecutionPlan("p", listOf(bare))).nodes.getValue("auto").status)
        assertTrue(fx.invokers.calls.isEmpty())
    }

    @Test
    fun aBusyScreenIsCutDownToWhatFitsAWindowAndKeepsLabelsOnly() {
        val busy = screen(*Array(400) { "Item number $it" })
        val digest = ScreenDigest.of(busy)
        assertTrue(digest.length <= 3_000)
        assertTrue(digest.startsWith("Item number 0"))
        assertEquals("duplicates collapse", "A\nB", ScreenDigest.of(screen("A", "B", "A")))
        val withId = buildJsonObject {
            put("n", JsonArray(listOf(buildJsonObject { put("t", "Wi-Fi"); put("id", "switch") })))
        }
        assertEquals("label then id", "Wi-Fi (switch)", ScreenDigest.of(withId))
    }

    @Test
    fun theOutputNamesWhatWasDone() = runTest {
        val fx = fixture()
        fx.serveScreen("Network")
        fx.model.say(CLICK, "Opened Network.")
        val output = fx.engine.run(fx.plan()).nodes.getValue("auto").output!!
        assertEquals("Opened Network.", output.textOrNull("summary"))
    }
}

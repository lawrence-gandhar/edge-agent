package com.personal.edgeagent.ai.runtime

import com.personal.edgeagent.core.testing.FAKE_CAPABILITIES
import kotlinx.serialization.json.buildJsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RoutingAndWindowTest {
    private val litert = ProviderId.LITERT_LM
    private val nano = ProviderId.GEMINI_NANO
    private val router = ModelRouter(listOf(nano, litert))

    private fun state(id: ProviderId, availability: ProviderAvailability) = ProviderState(id, availability)

    private fun request(system: String = "sys", vararg turns: String, tools: List<ModelTool> = emptyList()) =
        InferenceRequest(
            "r", "agent", InferencePriority.INTERACTIVE, system,
            turns.map { ChatTurn(ChatRole.USER, it) }, tools, maxOutputTokens = 100,
        )

    @Test
    fun theFirstAvailableProviderInPreferenceOrderWins() {
        val states = listOf(
            state(litert, ProviderAvailability.Available(FAKE_CAPABILITIES)),
            state(nano, ProviderAvailability.Available(FAKE_CAPABILITIES)),
        )
        assertEquals(nano, (router.route(states) as Route.Use).provider)
    }

    @Test
    fun anUnavailableProviderIsSkippedInFavourOfTheNext() {
        val states = listOf(
            state(nano, ProviderAvailability.Unavailable("AICore missing")),
            state(litert, ProviderAvailability.Available(FAKE_CAPABILITIES)),
        )
        assertEquals(litert, (router.route(states) as Route.Use).provider)
    }

    @Test
    fun whenNothingIsAvailableTheReasonsAreReportedAndNothingElseIsTried() {
        val states = listOf(
            state(nano, ProviderAvailability.Unavailable("AICore missing")),
            state(litert, ProviderAvailability.NeedsModel("no model loaded")),
            state(ProviderId("cloud"), ProviderAvailability.Available(FAKE_CAPABILITIES)),
        )
        val route = router.route(states) as Route.NoProvider
        assertEquals(listOf("gemini-nano: AICore missing", "litert-lm: no model loaded"), route.reasons)
    }

    @Test
    fun aProviderOutsideThePreferenceListIsNeverChosen() {
        val route = router.route(listOf(state(ProviderId("other"), ProviderAvailability.Available(FAKE_CAPABILITIES))))
        assertTrue(route is Route.NoProvider)
    }

    @Test
    fun aRequestThatFitsIsLeftAlone() {
        val fit = ContextWindowManager().fit(request("sys", "a", "b"), 1_000) as FitResult.Fits
        assertEquals(2, fit.request.messages.size)
        assertEquals(0, fit.droppedTurns)
    }

    @Test
    fun theOldestTurnsAreDroppedFirstAndTheNewestIsKept() {
        val old = "x".repeat(700)
        val fit = ContextWindowManager().fit(request("sys", old, old, "newest"), 330) as FitResult.Fits
        assertEquals(listOf("newest"), fit.request.messages.map { it.text }.takeLast(1))
        assertTrue(fit.droppedTurns >= 1)
        assertEquals("newest", fit.request.messages.last().text)
    }

    @Test
    fun aSystemPromptThatCanNeverFitIsRefused() {
        val result = ContextWindowManager().fit(request("s".repeat(10_000), "hi"), 1_000)
        assertTrue(result is FitResult.TooLarge)
    }

    @Test
    fun toolDescriptionsCountTowardsTheWindow() {
        val tool = ModelTool("big", "d".repeat(5_000), buildJsonObject { })
        assertTrue(ContextWindowManager().fit(request("sys", "hi", tools = listOf(tool)), 1_000) is FitResult.TooLarge)
    }
}

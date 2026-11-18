package com.personal.edgeagent.ai.runtime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The preference is read on every request, so a change of mode applies at once and nothing falls back (ADR-050). */
class ModelRouterModeTest {
    private val caps = ModelCapabilities(4_096, false, false, 0)
    private val available = ProviderAvailability.Available(caps)
    private val states = listOf(
        ProviderState(ProviderId.LITERT_LM, available),
        ProviderState(ProviderId.OLLAMA_REMOTE, available),
    )

    @Test
    fun thePreferenceIsReadAtEveryRoute() {
        var preference = listOf(ProviderId.LITERT_LM)
        val router = ModelRouter { preference }
        assertEquals(ProviderId.LITERT_LM, (router.route(states) as Route.Use).provider)
        preference = listOf(ProviderId.OLLAMA_REMOTE)
        assertEquals(ProviderId.OLLAMA_REMOTE, (router.route(states) as Route.Use).provider)
    }

    @Test
    fun aProviderOutsideTheActiveModeIsNeverUsedEvenWhenTheOnlyOneAvailable() {
        val router = ModelRouter(listOf(ProviderId.OLLAMA_REMOTE))
        val onlyLocal = listOf(
            ProviderState(ProviderId.LITERT_LM, available),
            ProviderState(ProviderId.OLLAMA_REMOTE, ProviderAvailability.Unavailable("server down")),
        )
        val route = router.route(onlyLocal)
        assertTrue("no fallback to the phone", route is Route.NoProvider)
        assertTrue((route as Route.NoProvider).reasons.single().contains("server down"))
    }
}

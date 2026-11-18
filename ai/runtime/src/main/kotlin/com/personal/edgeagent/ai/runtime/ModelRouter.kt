package com.personal.edgeagent.ai.runtime

/** What one provider reported when probed. */
data class ProviderState(val id: ProviderId, val availability: ProviderAvailability)

sealed interface Route {
    data class Use(val provider: ProviderId, val capabilities: ModelCapabilities) : Route

    /** Nothing in the active mode can answer. There is no fallback, so the reasons go to the person. */
    data class NoProvider(val reasons: List<String>) : Route
}

/**
 * Chooses which provider answers. A pure decision over probe results: the first provider in the preference that is
 * available wins. Providers that are not in the list are never considered. The preference is read on every request
 * so the person's choice of mode (on this phone, or their own server) takes effect at once; there is never a
 * fallback from one to the other and no provider is a third-party cloud (ADR-050).
 */
class ModelRouter(private val preference: () -> List<ProviderId>) {
    constructor(preference: List<ProviderId>) : this({ preference })

    fun route(states: List<ProviderState>): Route {
        val byId = states.associateBy { it.id }
        val ordered = preference().mapNotNull { byId[it] }
        ordered.forEach { state ->
            val availability = state.availability
            if (availability is ProviderAvailability.Available) return Route.Use(state.id, availability.capabilities)
        }
        val reasons = ordered.map { reasonOf(it) }.ifEmpty { listOf("No provider is installed for this mode") }
        return Route.NoProvider(reasons)
    }

    private fun reasonOf(state: ProviderState): String = when (val a = state.availability) {
        is ProviderAvailability.Available -> "${state.id.value}: available"
        is ProviderAvailability.NeedsModel -> "${state.id.value}: ${a.reason}"
        is ProviderAvailability.Unavailable -> "${state.id.value}: ${a.reason}"
    }
}

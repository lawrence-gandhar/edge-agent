package com.personal.edgeagent.capability

import com.personal.edgeagent.core.common.DispatcherProvider
import com.personal.edgeagent.core.common.TimeProvider
import com.personal.edgeagent.core.common.fold
import com.personal.edgeagent.core.common.suspendRunCatching
import com.personal.edgeagent.domain.Capability
import com.personal.edgeagent.domain.CapabilityProbe
import com.personal.edgeagent.domain.CapabilitySnapshot
import com.personal.edgeagent.domain.CapabilityState
import com.personal.edgeagent.domain.DeviceCapabilityManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

/**
 * Aggregates one probe per capability. It owns no capability logic itself, so adding a capability only
 * requires registering another [CapabilityProbe]. A capability without a probe is reported as unavailable.
 */
class DefaultDeviceCapabilityManager(
    probes: Set<CapabilityProbe>,
    private val time: TimeProvider,
    private val dispatchers: DispatcherProvider,
) : DeviceCapabilityManager {
    private val probeByCapability = probes.associateBy { it.capability }
    private val state = MutableStateFlow(snapshotOf(Capability.entries.associateWith { NOT_PROBED }))

    override val snapshot: StateFlow<CapabilitySnapshot> get() = state

    override suspend fun refresh() {
        val states = withContext(dispatchers.default) {
            Capability.entries.associateWith { stateOf(it) }
        }
        state.value = snapshotOf(states)
    }

    private suspend fun stateOf(capability: Capability): CapabilityState {
        val probe = probeByCapability[capability] ?: return NO_PROBE
        return suspendRunCatching { probe.probe() }.fold(
            onSuccess = { it },
            onFailure = { CapabilityState.Unavailable("Probe failed: ${it.message}") },
        )
    }

    private fun snapshotOf(states: Map<Capability, CapabilityState>) = CapabilitySnapshot(states, time.now())

    private companion object {
        val NOT_PROBED = CapabilityState.Unavailable("Not probed yet")
        val NO_PROBE = CapabilityState.Unavailable("Not implemented until a later phase")
    }
}

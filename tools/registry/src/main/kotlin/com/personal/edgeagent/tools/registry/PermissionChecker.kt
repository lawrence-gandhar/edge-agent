package com.personal.edgeagent.tools.registry

import com.personal.edgeagent.domain.Capability
import com.personal.edgeagent.domain.CapabilityState
import com.personal.edgeagent.domain.DeviceCapabilityManager
import com.personal.edgeagent.domain.tools.ToolErrorCode
import com.personal.edgeagent.domain.tools.ToolResult

/** Checks that what a tool needs (an enabled service, a hardware feature, an installed handler) is available now. */
class PermissionChecker(private val capabilities: DeviceCapabilityManager) {
    /** Null when everything required is available; otherwise the failure to return. */
    suspend fun check(required: Set<Capability>): ToolResult.Failure? {
        if (required.isEmpty()) return null
        // The user may have just enabled a service in Settings, so look again instead of trusting an old snapshot.
        capabilities.refresh()
        val snapshot = capabilities.snapshot.value
        return required.firstNotNullOfOrNull { failureFor(it, snapshot.stateOf(it)) }
    }

    private fun failureFor(capability: Capability, state: CapabilityState): ToolResult.Failure? = when (state) {
        CapabilityState.Available -> null
        is CapabilityState.NeedsUserAction -> ToolResult.Failure(
            ToolErrorCode.PERMISSION_REQUIRED,
            "$capability needs your action in Settings (${state.target})",
            retryable = false,
        )
        is CapabilityState.Unavailable -> ToolResult.Failure(
            ToolErrorCode.CAPABILITY_UNAVAILABLE,
            "$capability is unavailable: ${state.reason}",
            retryable = false,
        )
    }
}

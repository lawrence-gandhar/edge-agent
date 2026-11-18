package com.personal.edgeagent.domain

import kotlinx.coroutines.flow.StateFlow
import java.time.Instant

/** Device or runtime features the supervisor must verify before planning (spec section 15). */
enum class Capability {
    ACCESSIBILITY,
    NOTIFICATION_ACCESS,
    POST_NOTIFICATIONS,
    FLASHLIGHT,
    CAMERA_HARDWARE,
    GEMINI_NANO,
    LOCAL_MODEL_RUNTIME,
    LOCAL_MODEL_INSTALLED,
    NETWORK_AVAILABLE,
    STORAGE_FOR_MODELS,
    FOREGROUND_SERVICE,
    SET_ALARM_HANDLER,
    SMS_HANDLER,
    WEB_SEARCH_HANDLER,
    THERMAL_API,
    MICROPHONE,
    VOICE_STT_INSTALLED,
    VOICE_TTS_INSTALLED,
}

/** Where the user must go to enable something that cannot be granted programmatically. */
enum class SettingsTarget { ACCESSIBILITY, NOTIFICATION_ACCESS, APP_NOTIFICATIONS, APP_DETAILS, WIFI, BLUETOOTH }

sealed interface CapabilityState {
    data object Available : CapabilityState
    data class Unavailable(val reason: String) : CapabilityState
    data class NeedsUserAction(val target: SettingsTarget) : CapabilityState
}

data class CapabilitySnapshot(
    val states: Map<Capability, CapabilityState>,
    val takenAt: Instant,
) {
    fun stateOf(capability: Capability): CapabilityState =
        states[capability] ?: CapabilityState.Unavailable("Not probed")

    fun isAvailable(capability: Capability): Boolean = stateOf(capability) == CapabilityState.Available

    val availableCount: Int get() = states.values.count { it == CapabilityState.Available }
}

/** One probe per capability, so adding a capability never touches existing probes. */
interface CapabilityProbe {
    val capability: Capability
    suspend fun probe(): CapabilityState
}

interface DeviceCapabilityManager {
    val snapshot: StateFlow<CapabilitySnapshot>
    suspend fun refresh()
}

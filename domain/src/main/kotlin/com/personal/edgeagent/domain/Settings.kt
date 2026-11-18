package com.personal.edgeagent.domain

import com.personal.edgeagent.domain.inference.InferenceMode
import com.personal.edgeagent.domain.inference.RemoteInferenceSettings
import kotlinx.coroutines.flow.Flow

/** Controls the only optional external activity: browser searches (docs/OFFLINE_OPERATION.md). */
enum class NetworkPolicy { DISABLED, ASK_EACH_TIME, ALLOWED }

data class AppSettings(
    val networkPolicy: NetworkPolicy = NetworkPolicy.ASK_EACH_TIME,
    val maxConcurrentAgents: Int = DEFAULT_MAX_AGENTS,
    val maxConcurrentInference: Int = DEFAULT_MAX_INFERENCE,
    val executionRetentionDays: Int = DEFAULT_RETENTION_DAYS,
    val conversationRetentionDays: Int = DEFAULT_CONVERSATION_DAYS,
    /** 0 means "until the person deletes it". */
    val longTermRetentionDays: Int = KEEP_FOREVER,
    /** Off by default: after a restart of the phone, check for work that was cut off. */
    val recoverOnBoot: Boolean = false,
    /** Answers to spoken requests are read aloud (needs an imported voice). */
    val speakReplies: Boolean = true,
    /** Off by default: a spoken request is shown for the person to read and run. On runs it at once. */
    val runSpokenRequests: Boolean = false,
    /** How fast the voice talks, in percent of normal (see [SPEED_RANGE]). */
    val speechSpeedPercent: Int = DEFAULT_SPEED,
    /** Off by default. On means the phone listens for the wake phrase (needs [wakeWordConsented]). */
    val wakeWordEnabled: Boolean = false,
    /** Set only by the consent screen, and cleared when the person turns the wake word off. */
    val wakeWordConsented: Boolean = false,
    /** The hours (0 to 24) in which the wake word listens; equal values mean all day. */
    val wakeWordFromHour: Int = 0,
    val wakeWordToHour: Int = HOURS_PER_DAY,
    /** Where the models run: on this phone (default) or on the person's own server (ADR-050). */
    val inferenceMode: InferenceMode = InferenceMode.LOCAL,
    val remote: RemoteInferenceSettings = RemoteInferenceSettings(),
) {
    companion object {
        const val DEFAULT_SPEED = 100
        const val HOURS_PER_DAY = 24
        val SPEED_RANGE = 70..150
        const val KEEP_FOREVER = 0
        const val DEFAULT_CONVERSATION_DAYS = 7
        const val DEFAULT_MAX_AGENTS = 4
        const val DEFAULT_MAX_INFERENCE = 1
        const val DEFAULT_RETENTION_DAYS = 30
    }
}

interface SettingsRepository {
    val settings: Flow<AppSettings>

    /** Atomically applies [transform] to the stored settings (single update entry point). */
    suspend fun update(transform: (AppSettings) -> AppSettings)
}

data class BatteryStatus(val percent: Int, val charging: Boolean, val health: String? = null)

/** Reads the current battery state on demand (no polling). */
fun interface BatteryReader {
    fun read(): BatteryStatus?
}

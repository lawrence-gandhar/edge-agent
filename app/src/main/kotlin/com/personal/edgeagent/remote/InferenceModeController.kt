package com.personal.edgeagent.remote

import com.personal.edgeagent.ai.runtime.ModelManager
import com.personal.edgeagent.domain.AppSettings
import com.personal.edgeagent.domain.SettingsRepository
import com.personal.edgeagent.domain.inference.ConnectionHealth
import com.personal.edgeagent.domain.inference.ConnectionReport
import com.personal.edgeagent.domain.inference.ConnectionState
import com.personal.edgeagent.domain.inference.InferenceMode
import com.personal.edgeagent.domain.inference.InferenceModeController
import com.personal.edgeagent.domain.inference.RemoteInferenceSettings
import com.personal.edgeagent.domain.inference.SwitchResult
import com.personal.edgeagent.domain.inference.hostOf
import com.personal.edgeagent.remote.ollama.RemoteConfigSource
import com.personal.edgeagent.remote.ollama.ConnectionTester
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn

/**
 * The latest settings, readable without suspending. Starts as the defaults (LOCAL, nothing consented), so until the
 * stored settings arrive nothing can reach the network.
 */
class LiveSettings(repository: SettingsRepository, scope: CoroutineScope) {
    val value: StateFlow<AppSettings> = repository.settings.stateIn(scope, SharingStarted.Eagerly, AppSettings())

    val mode: InferenceMode get() = value.value.inferenceMode

    /** The server settings only while Server mode is on and the person agreed to these addresses; otherwise null. */
    fun activeRemote(): RemoteInferenceSettings? =
        value.value.takeIf { it.inferenceMode == InferenceMode.REMOTE && it.remote.isConsented }?.remote
}

fun LiveSettings.asConfigSource(): RemoteConfigSource = RemoteConfigSource { activeRemote() }

/**
 * Switches between the phone and the person's server, one at a time, for the language model and for speech together.
 * It never falls back: an unreachable server leaves the mode as chosen and says so.
 */
class DefaultInferenceModeController(
    private val repository: SettingsRepository,
    live: LiveSettings,
    private val manager: ModelManager,
    private val checker: ConnectionTester,
    scope: CoroutineScope,
) : InferenceModeController {
    private val status = MutableStateFlow(ConnectionHealth.UNKNOWN to "")

    override val state: StateFlow<ConnectionState> = combine(live.value, status) { settings, (health, detail) ->
        stateOf(settings, health, detail)
    }.stateIn(scope, SharingStarted.Eagerly, ConnectionState())

    override suspend fun switchTo(mode: InferenceMode): SwitchResult {
        val current = repository.settings.first()
        return when {
            mode == InferenceMode.REMOTE && !hasUsableAddress(current.remote) ->
                SwitchResult.Refused("Enter your server address (http:// or https://) in Settings first")
            mode == InferenceMode.REMOTE && !current.remote.isConsented ->
                SwitchResult.NeedsConsent(hostOf(current.remote.baseUrl))
            else -> apply(mode)
        }
    }

    override suspend fun grantConsent() {
        repository.update { it.copy(remote = it.remote.copy(consentedTo = it.remote.consentKey)) }
    }

    override suspend fun check() {
        val settings = repository.settings.first()
        if (settings.inferenceMode != InferenceMode.REMOTE || !settings.remote.isConsented) return
        status.value = ConnectionHealth.CHECKING to ""
        status.value = healthOf(checker.run(settings.remote))
    }

    override suspend fun test(): ConnectionReport = checker.run(repository.settings.first().remote)

    private suspend fun apply(mode: InferenceMode): SwitchResult {
        status.value = ConnectionHealth.UNKNOWN to ""
        repository.update { it.copy(inferenceMode = mode) }
        if (mode == InferenceMode.REMOTE) {
            manager.unload()
            check()
        }
        return SwitchResult.Switched
    }

    private fun hasUsableAddress(remote: RemoteInferenceSettings): Boolean =
        listOf(remote.baseUrl, remote.speechBaseUrl.ifBlank { remote.baseUrl }).all { address ->
            address.trim().let { it.startsWith("http://") || it.startsWith("https://") }
        }

    private fun healthOf(report: ConnectionReport): Pair<ConnectionHealth, String> = when {
        !report.languageOk -> ConnectionHealth.UNREACHABLE to report.languageProblem.orEmpty()
        else -> ConnectionHealth.CONNECTED to (report.speechProblem?.let { "Speech: $it" } ?: "")
    }

    private fun stateOf(settings: AppSettings, health: ConnectionHealth, detail: String): ConnectionState = when {
        settings.inferenceMode == InferenceMode.LOCAL -> ConnectionState()
        !settings.remote.isConsented ->
            ConnectionState(
                InferenceMode.REMOTE, hostOf(settings.remote.baseUrl), ConnectionHealth.UNREACHABLE,
                "Agree to the new server address",
            )
        else -> ConnectionState(InferenceMode.REMOTE, hostOf(settings.remote.baseUrl), health, detail)
    }
}

package com.personal.edgeagent.presentation.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.personal.edgeagent.domain.AppPermission
import com.personal.edgeagent.domain.PermissionManager
import com.personal.edgeagent.domain.PermissionStatus
import com.personal.edgeagent.domain.AppSettings
import com.personal.edgeagent.domain.SettingsRepository
import com.personal.edgeagent.domain.agent.AgentSupervisor
import com.personal.edgeagent.domain.agent.SupervisorReport
import com.personal.edgeagent.domain.voice.SpokenReply
import com.personal.edgeagent.domain.voice.VoiceLaunch
import com.personal.edgeagent.domain.voice.isCapturing
import com.personal.edgeagent.domain.voice.VoiceSessionController
import com.personal.edgeagent.domain.voice.VoiceState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * What the command bar shows. [voice] is the state of a spoken request (it only fills the text box; running it is still
 * the Run button). [askMicPermission] asks the screen to show the system dialog; [micDenied] says it was refused.
 */
data class CommandUiState(
    val text: String = "",
    val running: Boolean = false,
    val stopped: Boolean = false,
    val report: SupervisorReport? = null,
    val voice: VoiceState = VoiceState.Idle,
    val askMicPermission: Boolean = false,
    val micDenied: Boolean = false,
)

/** The Dashboard command bar: one sentence in (typed or spoken), the supervisor's report out. Stop cancels it. */
@HiltViewModel
class CommandViewModel @Inject constructor(
    private val supervisor: AgentSupervisor,
    private val voice: VoiceSessionController,
    private val permissions: PermissionManager,
    settings: SettingsRepository,
    private val launch: VoiceLaunch,
) : ViewModel() {
    private val own = MutableStateFlow(CommandUiState())
    private var job: Job? = null
    private var spoken = false
    private val voiceSettings = settings.settings.stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

    val state: StateFlow<CommandUiState> = combine(own, voice.state) { typed, voiceState ->
        typed.copy(voice = voiceState)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, CommandUiState())

    init {
        viewModelScope.launch { voice.transcripts.collect(::onTranscript) }
        viewModelScope.launch { launch.pending.collect { onLaunchRequest() } }
    }

    /**
     * A spoken request lands in the text box for the person to read, change and run. With the setting on it runs at
     * once; the supervisor still applies every rule and approval, so a misheard request can do no more than typed one.
     */
    private fun onTranscript(text: String) {
        spoken = true
        own.update { it.copy(text = text) }
        if (voiceSettings.value.runSpokenRequests) run()
    }

    fun onTextChange(text: String) = own.update { it.copy(text = text) }

    fun run() {
        val request = own.value.text.trim()
        if (request.isEmpty() || own.value.running) return
        voice.cancel()
        val answerAloud = spoken && voiceSettings.value.speakReplies
        spoken = false
        own.update { it.copy(running = true, stopped = false, report = null, micDenied = false) }
        job = viewModelScope.launch { finish(request, answerAloud) }
    }

    fun stop() {
        job?.cancel()
        voice.cancel()
        own.update { it.copy(running = false, stopped = true, report = null) }
    }

    /** The Speak button: stops listening when it is listening, otherwise starts (asking for the microphone first). */
    fun onSpeak() {
        permissions.refresh()
        when {
            voice.state.value.let { it.isCapturing || it is VoiceState.Speaking } -> voice.cancel()
            micGranted() -> startListening()
            else -> own.update { it.copy(askMicPermission = true, micDenied = false) }
        }
    }

    /**
     * The tile, the headset button or an assistant gesture asked to listen. Unlike the Speak button this never stops a
     * session that is already listening (asking twice must not cancel the first), and it waits for a running request.
     */
    private fun onLaunchRequest() {
        if (own.value.running || voice.state.value.isCapturing) return
        permissions.refresh()
        if (micGranted()) startListening() else own.update { it.copy(askMicPermission = true, micDenied = false) }
    }

    /** The system dialog is over: listen if the microphone was allowed, otherwise say it is off. */
    fun onMicPermissionResult() {
        permissions.refresh()
        val granted = micGranted()
        own.update { it.copy(askMicPermission = false, micDenied = !granted) }
        if (granted) startListening()
    }

    private fun startListening() {
        own.update { it.copy(micDenied = false) }
        voice.start()
    }

    private fun micGranted() = permissions.statuses.value[AppPermission.RECORD_AUDIO] == PermissionStatus.GRANTED

    private suspend fun finish(request: String, answerAloud: Boolean) {
        try {
            val report = supervisor.handle(request)
            own.update { it.copy(running = false, report = report) }
            if (answerAloud) voice.speak(SpokenReply.of(report))
        } catch (cancellation: CancellationException) {
            own.update { it.copy(running = false) }
            throw cancellation
        }
    }
}

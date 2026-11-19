package com.personal.edgeagent.presentation.dashboard

import com.personal.edgeagent.core.testing.FakePermissionManager
import com.personal.edgeagent.core.testing.FakeSettingsRepository
import com.personal.edgeagent.core.testing.FakeVoiceLaunch
import com.personal.edgeagent.core.testing.FakeSupervisor
import com.personal.edgeagent.core.testing.FakeVoiceSessionController
import com.personal.edgeagent.core.testing.MainDispatcherRule
import com.personal.edgeagent.domain.AppPermission
import com.personal.edgeagent.domain.AppSettings
import com.personal.edgeagent.domain.PermissionStatus
import com.personal.edgeagent.domain.voice.VoiceError
import com.personal.edgeagent.domain.voice.VoiceState
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Speaking a request: the microphone permission, the live text, and the final text landing in the box. */
class CommandVoiceTest {
    @get:Rule
    val mainRule = MainDispatcherRule()

    private val voice = FakeVoiceSessionController()
    private val permissions = FakePermissionManager()
    private val supervisor = FakeSupervisor()
    private val settings = FakeSettingsRepository(AppSettings(runSpokenRequests = false))
    private val viewModel by lazy { CommandViewModel(supervisor, voice, permissions, settings, FakeVoiceLaunch()) }

    private fun grantMicrophone() =
        permissions.set(mapOf(AppPermission.RECORD_AUDIO to PermissionStatus.GRANTED))

    @Test
    fun speakingWithTheMicrophoneAllowedStartsListening() = runTest {
        grantMicrophone()
        viewModel.onSpeak()
        assertEquals(1, voice.starts)
        assertTrue(viewModel.state.value.voice is VoiceState.Listening)
        assertFalse(viewModel.state.value.askMicPermission)
    }

    @Test
    fun speakingWithoutTheMicrophoneAsksForItFirst() = runTest {
        viewModel.onSpeak()
        assertEquals(0, voice.starts)
        assertTrue(viewModel.state.value.askMicPermission)
        assertTrue("the permission list was re-read first", permissions.refreshCount > 0)
    }

    @Test
    fun allowingTheMicrophoneStartsListeningAndDenyingSaysItIsOff() = runTest {
        viewModel.onSpeak()
        grantMicrophone()
        viewModel.onMicPermissionResult()
        assertEquals(1, voice.starts)
        assertFalse(viewModel.state.value.askMicPermission)

        voice.cancel()
        permissions.set(mapOf(AppPermission.RECORD_AUDIO to PermissionStatus.DENIED))
        viewModel.onMicPermissionResult()
        assertEquals(1, voice.starts)
        assertTrue(viewModel.state.value.micDenied)
        assertEquals(COMMAND_MIC_DENIED_TEXT, voiceStatusText(viewModel.state.value))
    }

    @Test
    fun tappingWhileListeningStopsIt() = runTest {
        grantMicrophone()
        viewModel.onSpeak()
        val cancelsBefore = voice.cancels
        viewModel.onSpeak()
        assertEquals(cancelsBefore + 1, voice.cancels)
        assertEquals(1, voice.starts)
    }

    @Test
    fun theFinalTextLandsInTheBoxAndIsNotRunByItself() = runTest {
        viewModel.state.value
        voice.say("open the settings")
        assertEquals("open the settings", viewModel.state.value.text)
        assertTrue(supervisor.requests.isEmpty())
    }

    @Test
    fun runningARequestStopsAnyListening() = runTest {
        grantMicrophone()
        viewModel.onTextChange("what is my battery")
        viewModel.onSpeak()
        viewModel.run()
        assertTrue(voice.cancels >= 1)
        assertEquals(listOf("what is my battery"), supervisor.requests)
    }

    @Test
    fun theStatusLineSaysWhatIsHeardOrWhyItStopped() {
        fun status(voice: VoiceState, micDenied: Boolean = false) =
            voiceStatusText(CommandUiState(voice = voice, micDenied = micDenied))
        assertEquals(COMMAND_LISTENING_TEXT, status(VoiceState.Listening()))
        assertEquals("open the", status(VoiceState.Listening("open the")))
        assertEquals(COMMAND_FINISHING_TEXT, status(VoiceState.Transcribing()))
        assertEquals("I did not hear anything. Try again.", status(VoiceState.Error(VoiceError.NO_SPEECH)))
        assertNull(status(VoiceState.Idle))
        VoiceError.entries.forEach { assertTrue(voiceErrorText(it).isNotBlank()) }
    }

    @Test
    fun theButtonSaysSpeakOrStopListening() {
        assertEquals(COMMAND_SPEAK_LABEL, speakLabel(VoiceState.Idle))
        assertEquals(COMMAND_STOP_LISTENING_LABEL, speakLabel(VoiceState.Listening()))
        assertEquals(COMMAND_STOP_LISTENING_LABEL, speakLabel(VoiceState.Transcribing()))
        assertEquals(COMMAND_SPEAK_LABEL, speakLabel(VoiceState.Error(VoiceError.TIMEOUT)))
    }
}

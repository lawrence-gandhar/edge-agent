package com.personal.edgeagent.presentation.dashboard

import com.personal.edgeagent.core.testing.FakePermissionManager
import com.personal.edgeagent.core.testing.FakeSettingsRepository
import com.personal.edgeagent.core.testing.FakeVoiceLaunch
import com.personal.edgeagent.core.testing.FakeSupervisor
import com.personal.edgeagent.core.testing.FakeVoiceSessionController
import com.personal.edgeagent.core.testing.MainDispatcherRule
import com.personal.edgeagent.core.testing.completedReport
import com.personal.edgeagent.domain.AppSettings
import com.personal.edgeagent.domain.voice.VoiceLines
import com.personal.edgeagent.domain.voice.VoiceState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** The answer to a spoken request is read aloud; the setting that runs a spoken request at once; barge-in. */
class CommandSpokenReplyTest {
    @get:Rule
    val mainRule = MainDispatcherRule()

    private val voice = FakeVoiceSessionController()
    private val supervisor = FakeSupervisor()
    private var settings = FakeSettingsRepository()
    private val viewModel by lazy {
        CommandViewModel(supervisor, voice, FakePermissionManager(), settings, FakeVoiceLaunch())
    }

    @Test
    fun aSpokenRequestThatIsRunHasItsAnswerSpoken() = runTest {
        viewModel.state.value
        voice.say("what is my battery")
        viewModel.run()
        assertEquals(listOf("All done"), voice.spoken)
    }

    @Test
    fun aTypedRequestIsNotSpoken() = runTest {
        viewModel.onTextChange("what is my battery")
        viewModel.run()
        assertEquals(listOf("what is my battery"), supervisor.requests)
        assertTrue(voice.spoken.isEmpty())
    }

    @Test
    fun theSpokenFlagIsUsedUpByTheRunThatFollows() = runTest {
        viewModel.state.value
        voice.say("first")
        viewModel.run()
        viewModel.onTextChange("second, typed")
        viewModel.run()
        assertEquals("only the spoken request was answered aloud", 1, voice.spoken.size)
    }

    @Test
    fun turningRepliesOffKeepsTheAnswerOnScreenOnly() = runTest {
        settings = FakeSettingsRepository(AppSettings(speakReplies = false))
        viewModel.state.value
        voice.say("what is my battery")
        viewModel.run()
        assertTrue(voice.spoken.isEmpty())
        assertEquals("All done", viewModel.state.value.report?.answer)
    }

    @Test
    fun aRequestThatWaitedForApprovalSpeaksOnlyTheFixedLine() = runTest {
        supervisor.reply = {
            completedReport(it).copy(answer = "Say yes to approve the text", waitedForApproval = true)
        }
        viewModel.state.value
        voice.say("send a text to mum")
        viewModel.run()
        assertEquals(listOf(VoiceLines.APPROVAL_NEEDED), voice.spoken)
    }

    @Test
    fun withTheSettingOffASpokenRequestWaitsInTheBoxAndIsNotRun() = runTest {
        settings = FakeSettingsRepository(AppSettings(runSpokenRequests = false))
        viewModel.state.value
        voice.say("delete everything")
        assertTrue(supervisor.requests.isEmpty())
        assertEquals("delete everything", viewModel.state.value.text)
    }

    @Test
    fun withTheSettingOnASpokenRequestRunsAtOnceAndIsAnsweredAloud() = runTest {
        settings = FakeSettingsRepository(AppSettings(runSpokenRequests = true))
        viewModel.state.value
        voice.say("what is my battery")
        assertEquals(listOf("what is my battery"), supervisor.requests)
        assertEquals(listOf("All done"), voice.spoken)
    }

    @Test
    fun tappingSpeakWhileTheAnswerIsSpokenStopsIt() = runTest {
        viewModel.state.value
        voice.set(VoiceState.Speaking("All done"))
        val before = voice.cancels
        viewModel.onSpeak()
        assertEquals(before + 1, voice.cancels)
        assertEquals(0, voice.starts)
    }

    @Test
    fun stopCancelsTheSpeechAsWellAsTheRun() = runTest {
        supervisor.hold = CompletableDeferred()
        viewModel.onTextChange("slow one")
        viewModel.run()
        val before = voice.cancels
        viewModel.stop()
        assertTrue(voice.cancels > before)
    }

    @Test
    fun theButtonAndStatusFollowTheSpeech() {
        assertEquals(COMMAND_STOP_SPEAKING_LABEL, speakLabel(VoiceState.Speaking("x")))
        assertEquals(COMMAND_SPEAKING_TEXT, voiceStatusText(CommandUiState(voice = VoiceState.Speaking("x"))))
    }
}

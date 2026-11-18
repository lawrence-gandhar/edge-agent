package com.personal.edgeagent.remote

import com.personal.edgeagent.ai.runtime.InferenceScheduler
import com.personal.edgeagent.ai.runtime.ModelManager
import com.personal.edgeagent.core.testing.FakeModelStore
import com.personal.edgeagent.core.testing.FakePermissionStatusSource
import com.personal.edgeagent.core.testing.FakeSettingsRepository
import com.personal.edgeagent.domain.AppPermission
import com.personal.edgeagent.domain.AppSettings
import com.personal.edgeagent.domain.PermissionStatus
import com.personal.edgeagent.domain.inference.ConnectionHealth
import com.personal.edgeagent.domain.inference.ConnectionReport
import com.personal.edgeagent.domain.inference.InferenceMode
import com.personal.edgeagent.domain.inference.RemoteInferenceSettings
import com.personal.edgeagent.domain.inference.SwitchResult
import com.personal.edgeagent.domain.models.ModelReadiness
import com.personal.edgeagent.domain.voice.PcmFormat
import com.personal.edgeagent.domain.voice.SpeechEvent
import com.personal.edgeagent.domain.voice.SpeechToText
import com.personal.edgeagent.domain.voice.VoiceError
import com.personal.edgeagent.remote.ollama.ConnectionTester
import com.personal.edgeagent.voice.runtime.VoicePreconditions
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class InferenceModeControllerTest {
    private val scope = TestScope(UnconfinedTestDispatcher())
    private val repository = FakeSettingsRepository(
        AppSettings(
            remote = RemoteInferenceSettings(baseUrl = "http://10.0.2.2:11434", speechBaseUrl = "http://10.0.2.2:8000"),
        ),
    )
    private val live = LiveSettings(repository, scope)
    private var report = ConnectionReport(null, null)
    private var tests = 0
    private val tester = ConnectionTester { tests++; report }
    private val manager = ModelManager(emptyList(), FakeModelStore(), InferenceScheduler(), scope)
    private val controller = DefaultInferenceModeController(repository, live, manager, tester, scope)

    private suspend fun agree() = controller.grantConsent()

    @Test
    fun theDefaultIsLocalWithNothingContacted() = runTest(scope.testScheduler) {
        assertEquals(InferenceMode.LOCAL, controller.state.value.mode)
        assertEquals(InferenceMode.LOCAL, live.mode)
        assertNull(live.activeRemote())
        assertEquals(0, tests)
    }

    @Test
    fun turningTheServerOnAsksForAgreementFirstAndStaysLocal() = runTest(scope.testScheduler) {
        val result = controller.switchTo(InferenceMode.REMOTE)
        assertEquals(SwitchResult.NeedsConsent("10.0.2.2:11434"), result)
        assertEquals(InferenceMode.LOCAL, controller.state.value.mode)
        assertNull(live.activeRemote())
        assertEquals(0, tests)
    }

    @Test
    fun afterAgreementTheSwitchWorksAndTheServerIsChecked() = runTest(scope.testScheduler) {
        agree()
        assertEquals(SwitchResult.Switched, controller.switchTo(InferenceMode.REMOTE))
        val state = controller.state.value
        assertEquals(InferenceMode.REMOTE, state.mode)
        assertEquals("10.0.2.2:11434", state.host)
        assertEquals(ConnectionHealth.CONNECTED, state.health)
        assertEquals(1, tests)
        assertEquals(InferenceMode.REMOTE, live.mode)
        assertTrue(live.activeRemote() != null)
    }

    @Test
    fun anUnreachableServerIsShownAndNeverFallsBackToLocal() = runTest(scope.testScheduler) {
        report = ConnectionReport("Cannot reach the server", null)
        agree()
        controller.switchTo(InferenceMode.REMOTE)
        val state = controller.state.value
        assertEquals(InferenceMode.REMOTE, state.mode)
        assertEquals(ConnectionHealth.UNREACHABLE, state.health)
        assertEquals("Cannot reach the server", state.detail)
    }

    @Test
    fun aSpeechProblemIsShownButTheServerStaysConnected() = runTest(scope.testScheduler) {
        report = ConnectionReport(null, "The speech server has not downloaded: x")
        agree()
        controller.switchTo(InferenceMode.REMOTE)
        assertEquals(ConnectionHealth.CONNECTED, controller.state.value.health)
        assertTrue(controller.state.value.detail.startsWith("Speech:"))
    }

    @Test
    fun switchingBackIsInstantAndContactsNothing() = runTest(scope.testScheduler) {
        agree()
        controller.switchTo(InferenceMode.REMOTE)
        val before = tests
        assertEquals(SwitchResult.Switched, controller.switchTo(InferenceMode.LOCAL))
        assertEquals(InferenceMode.LOCAL, controller.state.value.mode)
        assertEquals(ConnectionHealth.UNKNOWN, controller.state.value.health)
        assertNull(live.activeRemote())
        assertEquals(before, tests)
    }

    @Test
    fun pointingAtAnotherAddressWhileOnWithdrawsTheAgreement() = runTest(scope.testScheduler) {
        agree()
        controller.switchTo(InferenceMode.REMOTE)
        repository.update { it.copy(remote = it.remote.copy(baseUrl = "http://192.168.1.50:11434")) }
        assertNull("no request may go to an address that was not agreed", live.activeRemote())
        assertEquals(ConnectionHealth.UNREACHABLE, controller.state.value.health)
        assertEquals(SwitchResult.NeedsConsent("192.168.1.50:11434"), controller.switchTo(InferenceMode.REMOTE))
    }

    @Test
    fun noAddressMeansNothingToSwitchTo() = runTest(scope.testScheduler) {
        repository.update { it.copy(remote = RemoteInferenceSettings()) }
        assertTrue(controller.switchTo(InferenceMode.REMOTE) is SwitchResult.Refused)
    }

    @Test
    fun theSpeechAddressIsOptional() = runTest(scope.testScheduler) {
        repository.update { it.copy(remote = RemoteInferenceSettings(baseUrl = "https://x.ngrok-free.app")) }
        assertEquals(SwitchResult.NeedsConsent("x.ngrok-free.app"), controller.switchTo(InferenceMode.REMOTE))
        agree()
        assertEquals(SwitchResult.Switched, controller.switchTo(InferenceMode.REMOTE))
    }

    @Test
    fun anAddressWithoutAnHttpSchemeIsRefused() = runTest(scope.testScheduler) {
        repository.update { it.copy(remote = RemoteInferenceSettings(baseUrl = "10.0.2.2:11434")) }
        assertTrue(controller.switchTo(InferenceMode.REMOTE) is SwitchResult.Refused)
    }

    @Test
    fun theConnectionTestWorksInEitherModeWithoutSwitching() = runTest(scope.testScheduler) {
        report = ConnectionReport("nope", null)
        assertEquals("nope", controller.test().languageProblem)
        assertEquals(InferenceMode.LOCAL, repository.settings.first().inferenceMode)
    }

    @Test
    fun speechFollowsTheModeAtTheMomentOfUse() = runTest(scope.testScheduler) {
        val local = SpeechToText { _, _ -> flowOf(SpeechEvent.Final("local")) }
        val remote = SpeechToText { _, _ -> flowOf(SpeechEvent.Final("remote")) }
        val speech = ModeSpeechToText(local, remote) { live.mode }
        assertEquals(listOf<SpeechEvent>(SpeechEvent.Final("local")), heard(speech))
        agree()
        controller.switchTo(InferenceMode.REMOTE)
        assertEquals(listOf<SpeechEvent>(SpeechEvent.Final("remote")), heard(speech))
    }

    private suspend fun heard(speech: SpeechToText) = speech.transcribe(emptyFlow(), PcmFormat.SPEECH_16K).toList()

    @Test
    fun onTheServerListeningNeedsOnlyTheMicrophoneNotAnImportedModel() = runTest(scope.testScheduler) {
        val microphone = FakePermissionStatusSource(mapOf(AppPermission.RECORD_AUDIO to PermissionStatus.GRANTED))
        val local = VoicePreconditions { VoiceError.MODEL_MISSING }
        val preconditions = ModePreconditions(local, microphone) { live.mode }
        assertEquals("local mode still needs its model", VoiceError.MODEL_MISSING, preconditions.check())
        agree()
        controller.switchTo(InferenceMode.REMOTE)
        assertNull(preconditions.check())
        microphone.statuses = mapOf(AppPermission.RECORD_AUDIO to PermissionStatus.DENIED)
        assertEquals(VoiceError.PERMISSION_DENIED, preconditions.check())
    }

    @Test
    fun onTheServerNoLocalModelIsLoaded() = runTest(scope.testScheduler) {
        val local = ModelReadiness { "would load a local model" }
        val readiness = ModeReadiness(local) { live.mode }
        assertEquals("would load a local model", readiness.ensureReady())
        agree()
        controller.switchTo(InferenceMode.REMOTE)
        assertNull(readiness.ensureReady())
    }
}

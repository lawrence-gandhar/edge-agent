package com.personal.edgeagent.presentation.dashboard

import com.personal.edgeagent.core.testing.FakePermissionManager
import com.personal.edgeagent.core.testing.FakeSettingsRepository
import com.personal.edgeagent.core.testing.FakeSupervisor
import com.personal.edgeagent.core.testing.FakeVoiceLaunch
import com.personal.edgeagent.core.testing.FakeVoiceSessionController
import com.personal.edgeagent.core.testing.MainDispatcherRule
import com.personal.edgeagent.domain.AppPermission
import com.personal.edgeagent.domain.PermissionStatus
import com.personal.edgeagent.domain.voice.VoiceState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** The tile, the headset button and an assistant gesture ask the Dashboard to listen (Phase 15). */
class CommandLaunchTest {
    @get:Rule
    val mainRule = MainDispatcherRule()

    private val voice = FakeVoiceSessionController()
    private val permissions = FakePermissionManager()
    private val supervisor = FakeSupervisor()
    private val launch = FakeVoiceLaunch()
    private val viewModel by lazy { CommandViewModel(supervisor, voice, permissions, FakeSettingsRepository(), launch) }

    private fun grantMicrophone() = permissions.set(mapOf(AppPermission.RECORD_AUDIO to PermissionStatus.GRANTED))

    @Test
    fun aLaunchRequestStartsListeningWhenTheMicrophoneIsAllowed() = runTest {
        grantMicrophone()
        viewModel.state.value
        launch.request()
        assertEquals(1, voice.starts)
        assertTrue(viewModel.state.value.voice is VoiceState.Listening)
    }

    @Test
    fun aLaunchRequestAsksForTheMicrophoneFirstWhenItIsNotAllowed() = runTest {
        viewModel.state.value
        launch.request()
        assertEquals(0, voice.starts)
        assertTrue(viewModel.state.value.askMicPermission)
    }

    @Test
    fun aRequestMadeBeforeTheDashboardExistsIsTakenWhenItAppears() = runTest {
        grantMicrophone()
        launch.request()
        assertEquals("nobody has listened yet", 0, voice.starts)
        viewModel.state.value
        assertEquals(1, voice.starts)
    }

    @Test
    fun askingWhileAlreadyListeningNeverStopsTheSession() = runTest {
        grantMicrophone()
        viewModel.state.value
        launch.request()
        val cancels = voice.cancels
        launch.request()
        assertEquals("it did not cancel the session the way the Speak button would", cancels, voice.cancels)
        assertEquals(1, voice.starts)
    }

    @Test
    fun aRequestIsIgnoredWhileARequestIsRunning() = runTest {
        grantMicrophone()
        supervisor.hold = CompletableDeferred()
        viewModel.onTextChange("slow one")
        viewModel.run()
        launch.request()
        assertEquals(0, voice.starts)
        assertFalse(viewModel.state.value.askMicPermission)
    }
}

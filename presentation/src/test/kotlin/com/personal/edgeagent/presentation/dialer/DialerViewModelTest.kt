package com.personal.edgeagent.presentation.dialer

import app.cash.turbine.test
import com.personal.edgeagent.core.testing.FakeCallAssistant
import com.personal.edgeagent.core.testing.FakeCallController
import com.personal.edgeagent.core.testing.FakeCallPlacer
import com.personal.edgeagent.core.testing.FakeDialerRole
import com.personal.edgeagent.core.testing.FakePermissionManager
import com.personal.edgeagent.core.testing.FakeScriptStore
import com.personal.edgeagent.core.testing.MainDispatcherRule
import com.personal.edgeagent.domain.AppPermission
import com.personal.edgeagent.domain.PermissionStatus
import com.personal.edgeagent.domain.telecom.CallInfo
import com.personal.edgeagent.domain.telecom.CallScript
import com.personal.edgeagent.domain.telecom.CallState
import com.personal.edgeagent.domain.telecom.SayRequest
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class DialerViewModelTest {
    @get:Rule
    val mainRule = MainDispatcherRule()

    private val placer = FakeCallPlacer()
    private val controller = FakeCallController()
    private val role = FakeDialerRole()
    private val assistant = FakeCallAssistant()
    private val permissions = FakePermissionManager()
    private val busy = CallScript("busy", "Busy", "I am busy.")
    private val viewModel by lazy {
        DialerViewModel(placer, controller, role, assistant, permissions, FakeScriptStore(listOf(busy)))
    }

    private fun grantCalls() = permissions.set(mapOf(AppPermission.CALL_PHONE to PermissionStatus.GRANTED))

    @Test
    fun keysAppendAndBackspaceRemovesTheLastOne() {
        assertEquals("12*", pressKey(pressKey(pressKey("", '1'), '2'), '*'))
        assertEquals("1", backspace("12"))
        assertEquals("", backspace(""))
        assertEquals("the pad stops at its limit", 32, pressKey("1".repeat(32), '2').length)
    }

    @Test
    fun anOutsideNumberOnlyFillsThePadAndNeverDials() = runTest {
        viewModel.prefill("+91 98765-43210")
        assertTrue(placer.placed.isEmpty())
        viewModel.ui.test {
            var ui = awaitItem()
            while (ui.digits.isEmpty()) ui = awaitItem()
            assertEquals("+919876543210", ui.digits)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun callDialsTheTypedNumberAndABlankPadDialsNothing() = runTest {
        viewModel.call()
        assertTrue(placer.placed.isEmpty())
        viewModel.press('5')
        viewModel.press('5')
        viewModel.call()
        assertEquals(listOf("55"), placer.placed)
    }

    @Test
    fun theCallButtonIsOfferedOnlyOnceCallsAreAllowed() = runTest {
        viewModel.ui.test {
            assertFalse(awaitItem().canCall)
            grantCalls()
            var ui = awaitItem()
            while (!ui.canCall) ui = awaitItem()
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun theRoleCardAsksTheSystemAndNothingElse() = runTest {
        viewModel.requestRole()
        assertEquals(1, role.requests)
    }

    @Test
    fun answeringWithAScriptAnswersThenStartsTheAssistantOnThatCall() = runTest {
        controller.setCalls(listOf(CallInfo("c1", "5551234", CallState.RINGING)))
        viewModel.commands.answerWithScript("c1", busy)
        runCurrent()
        assertEquals(listOf("answer:c1"), controller.log)
        assertEquals(listOf<Pair<String?, SayRequest>>("c1" to SayRequest(scriptName = "Busy")), assistant.requests)
    }

    @Test
    fun hangingUpStopsTheAssistantFirst() = runTest {
        controller.setCalls(listOf(CallInfo("c1", "5551234", CallState.ACTIVE)))
        viewModel.commands.hangUp("c1")
        assertEquals(1, assistant.stopped)
        assertEquals(listOf("hangUp:c1"), controller.log)
    }

    @Test
    fun aFailureIsShownAndTheNextSuccessClearsIt() = runTest {
        controller.setCalls(listOf(CallInfo("c1", "5551234", CallState.ACTIVE)))
        viewModel.ui.test {
            awaitItem()
            viewModel.commands.hangUp("missing")
            var ui = awaitItem()
            while (ui.message == null) ui = awaitItem()
            assertEquals("no such call", ui.message)
            viewModel.commands.mute(true)
            while (ui.message != null) ui = awaitItem()
            cancelAndIgnoreRemainingEvents()
        }
    }
}

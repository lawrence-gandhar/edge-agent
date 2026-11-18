package com.personal.edgeagent.tools.appactions

import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.errorOrNull
import com.personal.edgeagent.core.common.failure
import com.personal.edgeagent.core.common.getOrNull
import com.personal.edgeagent.core.testing.FakeActivityLauncher
import com.personal.edgeagent.core.testing.FakeLaunchableApps
import com.personal.edgeagent.core.testing.FakeSettingsRepository
import com.personal.edgeagent.domain.AppSettings
import com.personal.edgeagent.domain.NetworkPolicy
import com.personal.edgeagent.domain.tools.LaunchRequest
import com.personal.edgeagent.domain.tools.LaunchableApp
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppActionExecutorTest {
    private val launcher = FakeActivityLauncher()
    private val apps = FakeLaunchableApps(listOf(LaunchableApp("Settings", "com.android.settings")))

    private fun executor(policy: NetworkPolicy = NetworkPolicy.ASK_EACH_TIME) =
        AppActionExecutor(apps, launcher, FakeSettingsRepository(AppSettings(networkPolicy = policy)))

    @Test
    fun launchAppResolvesNameAndReturnsPackage() = runTest {
        assertEquals("com.android.settings", executor().launchApp("settings").getOrNull())
        assertEquals(listOf<LaunchRequest>(LaunchRequest.OpenApp("com.android.settings")), launcher.requests)
    }

    @Test
    fun unknownAppDoesNotLaunchAnything() = runTest {
        assertTrue(executor().launchApp("nope").errorOrNull() is AppError.Unavailable)
        assertTrue(launcher.requests.isEmpty())
        assertFalse(executor().openApp("nope"))
    }

    @Test
    fun launcherFailureIsSurfaced() = runTest {
        launcher.result = failure(AppError.Unavailable("no activity"))
        assertFalse(executor().openApp("settings"))
    }

    @Test
    fun draftMessageOpensComposerOnlyAndTrimsNumber() = runTest {
        assertTrue(executor().draftSmsOrMessage(" +15551234567 ", "On my way"))
        val expected = LaunchRequest.ComposeMessage("+15551234567", "On my way")
        assertEquals(listOf<LaunchRequest>(expected), launcher.requests)
    }

    @Test
    fun invalidMessageArgumentsNeverReachTheLauncher() = runTest {
        assertTrue(executor().draftMessage("abc", "hi").errorOrNull() is AppError.InvalidArgument)
        assertTrue(executor().draftMessage("+15551234567", " ").errorOrNull() is AppError.InvalidArgument)
        assertTrue(launcher.requests.isEmpty())
    }

    @Test
    fun alarmValidatesAndLaunches() = runTest {
        assertTrue(executor().setAlarm(7, 30, "Gym"))
        assertEquals(listOf<LaunchRequest>(LaunchRequest.SetAlarm(7, 30, "Gym")), launcher.requests)
        assertFalse(executor().setAlarm(25, 0, ""))
        assertEquals(1, launcher.requests.size)
    }

    @Test
    fun searchIsBlockedWhenPolicyIsDisabled() = runTest {
        val error = executor(NetworkPolicy.DISABLED).search("weather", approved = true).errorOrNull()
        assertTrue(error is AppError.Blocked)
        assertTrue(launcher.requests.isEmpty())
    }

    @Test
    fun searchAsksEachTimeAndThenProceedsWhenApproved() = runTest {
        assertTrue(executor().search("weather").errorOrNull() is AppError.ApprovalRequired)
        assertFalse(executor().searchWeb("weather"))
        assertTrue(launcher.requests.isEmpty())
        assertTrue(executor().search("  weather  ", approved = true).getOrNull() != null)
        assertEquals(listOf<LaunchRequest>(LaunchRequest.WebSearch("weather")), launcher.requests)
    }

    @Test
    fun searchProceedsWithoutApprovalWhenPolicyAllows() = runTest {
        assertTrue(executor(NetworkPolicy.ALLOWED).searchWeb("weather"))
        assertEquals(1, launcher.requests.size)
    }

    @Test
    fun emptySearchQueryIsInvalidRegardlessOfPolicy() = runTest {
        assertTrue(executor(NetworkPolicy.ALLOWED).search("").errorOrNull() is AppError.InvalidArgument)
    }
}

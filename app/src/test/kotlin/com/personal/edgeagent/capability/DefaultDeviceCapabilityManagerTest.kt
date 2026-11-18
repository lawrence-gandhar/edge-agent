package com.personal.edgeagent.capability

import app.cash.turbine.test
import com.personal.edgeagent.core.testing.FakeCapabilityProbe
import com.personal.edgeagent.core.testing.FakePermissionStatusSource
import com.personal.edgeagent.core.testing.FakeTimeProvider
import com.personal.edgeagent.core.testing.TestDispatcherProvider
import com.personal.edgeagent.domain.AppPermission
import com.personal.edgeagent.domain.Capability
import com.personal.edgeagent.domain.CapabilityState
import com.personal.edgeagent.domain.PermissionStatus
import com.personal.edgeagent.domain.SettingsTarget
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration

class DefaultDeviceCapabilityManagerTest {
    private val time = FakeTimeProvider()

    private fun kotlinx.coroutines.test.TestScope.manager(vararg probes: FakeCapabilityProbe) =
        DefaultDeviceCapabilityManager(
            probes = probes.toSet(),
            time = time,
            dispatchers = TestDispatcherProvider(StandardTestDispatcher(testScheduler)),
        )

    @Test
    fun startsWithEveryCapabilityMarkedNotProbed() = runTest {
        val snapshot = manager().snapshot.value
        assertEquals(Capability.entries.size, snapshot.states.size)
        assertTrue(snapshot.states.values.all { it == CapabilityState.Unavailable("Not probed yet") })
    }

    @Test
    fun refreshReportsEachProbeResult() = runTest {
        val manager = manager(
            FakeCapabilityProbe(Capability.NETWORK_AVAILABLE, CapabilityState.Available),
            FakeCapabilityProbe(Capability.FLASHLIGHT, CapabilityState.Unavailable("No flash")),
        )
        manager.refresh()
        val snapshot = manager.snapshot.value
        assertTrue(snapshot.isAvailable(Capability.NETWORK_AVAILABLE))
        assertEquals(CapabilityState.Unavailable("No flash"), snapshot.stateOf(Capability.FLASHLIGHT))
        assertEquals(1, snapshot.availableCount)
    }

    @Test
    fun capabilityWithoutProbeIsUnavailable() = runTest {
        val manager = manager()
        manager.refresh()
        val state = manager.snapshot.value.stateOf(Capability.GEMINI_NANO)
        assertTrue(state is CapabilityState.Unavailable)
    }

    @Test
    fun failingProbeIsReportedNotThrown() = runTest {
        val failure = IllegalStateException("camera service down")
        val broken = FakeCapabilityProbe(Capability.CAMERA_HARDWARE, failure = failure)
        val manager = manager(broken)
        manager.refresh()
        val state = manager.snapshot.value.stateOf(Capability.CAMERA_HARDWARE)
        assertEquals(CapabilityState.Unavailable("Probe failed: camera service down"), state)
    }

    @Test
    fun refreshPublishesNewSnapshotWithTimestamp() = runTest {
        val manager = manager(FakeCapabilityProbe(Capability.NETWORK_AVAILABLE))
        manager.snapshot.test {
            awaitItem()
            time.advance(Duration.ofMinutes(1))
            manager.refresh()
            assertEquals(time.now(), awaitItem().takenAt)
        }
    }

    @Test
    fun permissionProbeAsksUserToEnableInSettingsWhenMissing() = runTest {
        val source = FakePermissionStatusSource(AppPermission.entries.associateWith { PermissionStatus.DENIED })
        val probe = PermissionProbe(Capability.ACCESSIBILITY, AppPermission.ACCESSIBILITY, source)
        assertEquals(CapabilityState.NeedsUserAction(SettingsTarget.ACCESSIBILITY), probe.probe())

        source.statuses = AppPermission.entries.associateWith { PermissionStatus.GRANTED }
        assertEquals(CapabilityState.Available, probe.probe())
    }

    @Test
    fun predicateProbeMapsBooleanToState() = runTest {
        assertEquals(CapabilityState.Available, PredicateProbe(Capability.THERMAL_API, "no") { true }.probe())
        assertEquals(CapabilityState.Unavailable("no"), PredicateProbe(Capability.THERMAL_API, "no") { false }.probe())
    }
}

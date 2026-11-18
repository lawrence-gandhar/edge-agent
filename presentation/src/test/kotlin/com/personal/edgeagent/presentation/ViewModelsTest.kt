package com.personal.edgeagent.presentation

import com.personal.edgeagent.core.testing.FakeWakeWordController
import com.personal.edgeagent.core.testing.FakeBatteryReader
import com.personal.edgeagent.core.testing.FakeCapabilityManager
import com.personal.edgeagent.core.testing.FakePermissionManager
import com.personal.edgeagent.core.testing.FakeSettingsOpener
import com.personal.edgeagent.core.testing.FakeSettingsRepository
import com.personal.edgeagent.core.testing.MainDispatcherRule
import com.personal.edgeagent.domain.AppPermission
import com.personal.edgeagent.domain.BatteryStatus
import com.personal.edgeagent.domain.Capability
import com.personal.edgeagent.domain.CapabilityState
import com.personal.edgeagent.domain.NetworkPolicy
import com.personal.edgeagent.domain.PermissionStatus
import com.personal.edgeagent.domain.SettingsTarget
import com.personal.edgeagent.presentation.dashboard.DashboardViewModel
import com.personal.edgeagent.presentation.permissions.PermissionsViewModel
import com.personal.edgeagent.presentation.settings.SettingsViewModel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ViewModelsTest {
    @get:Rule
    val mainRule = MainDispatcherRule()

    @Test
    fun dashboardMapsCapabilitiesAndBattery() = runTest {
        val capabilities = mapOf(
            Capability.FLASHLIGHT to CapabilityState.Unavailable("No flash-capable camera"),
            Capability.NETWORK_AVAILABLE to CapabilityState.Available,
        )
        val battery = FakeBatteryReader(BatteryStatus(55, true))
        val viewModel = DashboardViewModel(FakeCapabilityManager(capabilities), battery)
        val state = viewModel.state.first()
        assertEquals(2, state.capabilities.size)
        assertEquals(1, state.availableCount)
        assertEquals("Flashlight", state.capabilities.first().name)
        assertEquals("No flash-capable camera", state.capabilities.first().detail)
        assertEquals(BatteryStatus(55, true), state.battery)
        assertTrue(state.localOnly)
    }

    @Test
    fun dashboardRefreshRereadsBattery() = runTest(mainRule.dispatcher) {
        val battery = FakeBatteryReader(BatteryStatus(80, false))
        val viewModel = DashboardViewModel(FakeCapabilityManager(), battery)
        val collector = viewModel.state.onEach { }.launchIn(backgroundScope)
        battery.status = BatteryStatus(10, false)
        viewModel.refresh()
        assertEquals(10, viewModel.state.value.battery?.percent)
        collector.cancel()
    }

    @Test
    fun permissionsRowsReflectStatusAndInAppRequestSupport() = runTest {
        val manager = FakePermissionManager(
            mapOf(
                AppPermission.POST_NOTIFICATIONS to PermissionStatus.DENIED,
                AppPermission.ACCESSIBILITY to PermissionStatus.GRANTED,
                AppPermission.NOTIFICATION_ACCESS to PermissionStatus.DENIED,
            ),
        )
        val rows = PermissionsViewModel(manager, FakeSettingsOpener()).rows.first().associateBy { it.permission }
        assertFalse(rows.getValue(AppPermission.POST_NOTIFICATIONS).granted)
        assertTrue(rows.getValue(AppPermission.POST_NOTIFICATIONS).canRequestInApp)
        assertTrue(rows.getValue(AppPermission.ACCESSIBILITY).granted)
        assertFalse(rows.getValue(AppPermission.ACCESSIBILITY).canRequestInApp)
        assertFalse(rows.getValue(AppPermission.NOTIFICATION_ACCESS).canRequestInApp)
    }

    @Test
    fun permissionsOpenSettingsUsesThePermissionsTarget() {
        val opener = FakeSettingsOpener()
        val viewModel = PermissionsViewModel(FakePermissionManager(), opener)
        viewModel.openSettings(AppPermission.ACCESSIBILITY)
        viewModel.openSettings(AppPermission.NOTIFICATION_ACCESS)
        assertEquals(listOf(SettingsTarget.ACCESSIBILITY, SettingsTarget.NOTIFICATION_ACCESS), opener.opened)
    }

    @Test
    fun permissionsRefreshDelegatesToManager() {
        val manager = FakePermissionManager()
        PermissionsViewModel(manager, FakeSettingsOpener()).refresh()
        assertEquals(1, manager.refreshCount)
    }

    @Test
    fun settingsViewModelPersistsNetworkPolicy() = runTest(mainRule.dispatcher) {
        val repository = FakeSettingsRepository()
        val viewModel = SettingsViewModel(repository, FakeWakeWordController())
        val collector = viewModel.settings.onEach { }.launchIn(backgroundScope)
        viewModel.setNetworkPolicy(NetworkPolicy.DISABLED)
        assertEquals(NetworkPolicy.DISABLED, repository.settings.first().networkPolicy)
        assertEquals(NetworkPolicy.DISABLED, viewModel.settings.value.networkPolicy)
        collector.cancel()
    }

    @Test
    fun settingsViewModelPersistsTheRestartRecoveryChoiceAndItIsOffByDefault() = runTest(mainRule.dispatcher) {
        val repository = FakeSettingsRepository()
        val viewModel = SettingsViewModel(repository, FakeWakeWordController())
        assertFalse(repository.settings.first().recoverOnBoot)
        viewModel.setRecoverOnBoot(true)
        assertTrue(repository.settings.first().recoverOnBoot)
        viewModel.setRecoverOnBoot(false)
        assertFalse(repository.settings.first().recoverOnBoot)
    }

    @Test
    fun theWakeWordIsOffByDefaultAndOnlyTheConsentedTurnOnSwitchesItOn() = runTest(mainRule.dispatcher) {
        val repository = FakeSettingsRepository()
        val viewModel = SettingsViewModel(repository, FakeWakeWordController())
        assertFalse(repository.settings.first().wakeWordEnabled)
        assertFalse(repository.settings.first().wakeWordConsented)
        viewModel.turnWakeWordOn()
        assertTrue(repository.settings.first().wakeWordEnabled)
        assertTrue("switching on and agreeing are one act", repository.settings.first().wakeWordConsented)
        viewModel.turnWakeWordOff()
        assertFalse(repository.settings.first().wakeWordEnabled)
        assertFalse("turning it off takes the consent back", repository.settings.first().wakeWordConsented)
    }

    @Test
    fun theWakeHoursAreKeptInsideTheDay() = runTest(mainRule.dispatcher) {
        val repository = FakeSettingsRepository()
        val viewModel = SettingsViewModel(repository, FakeWakeWordController())
        viewModel.setWakeHours(-3, 40)
        assertEquals(0, repository.settings.first().wakeWordFromHour)
        assertEquals(24, repository.settings.first().wakeWordToHour)
    }
}

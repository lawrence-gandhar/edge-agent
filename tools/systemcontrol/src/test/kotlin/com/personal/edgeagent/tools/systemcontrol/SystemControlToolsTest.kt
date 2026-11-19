package com.personal.edgeagent.tools.systemcontrol

import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.errorOrNull
import com.personal.edgeagent.core.common.failure
import com.personal.edgeagent.core.common.getOrNull
import com.personal.edgeagent.core.testing.FakeBrightnessControl
import com.personal.edgeagent.core.testing.FakeDeviceStatusSource
import com.personal.edgeagent.core.testing.FakeSettingsOpener
import com.personal.edgeagent.core.testing.FakeTorchControl
import com.personal.edgeagent.core.testing.FakeVolumeControl
import com.personal.edgeagent.domain.SettingsTarget
import com.personal.edgeagent.domain.tools.VolumeRange
import com.personal.edgeagent.domain.tools.VolumeStream
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SystemControlToolsTest {
    private val statusSource = FakeDeviceStatusSource()
    private val volume = FakeVolumeControl(VolumeStream.entries.associateWith { VolumeRange(0, 10) })
    private val torch = FakeTorchControl()
    private val settings = FakeSettingsOpener()
    private val brightness = FakeBrightnessControl()
    private val tools = SystemControlTools(statusSource, volume, torch, settings, brightness)

    @Test
    fun brightnessIsSetInPercentAndRefusedOutsideTheRange() = runTest {
        assertTrue(tools.setBrightness(70) is AppResult.Success)
        assertEquals(listOf(70), brightness.calls)
        assertTrue(tools.setBrightness(101) is AppResult.Failure)
        assertEquals("a refused level never reaches the control", listOf(70), brightness.calls)
    }

    @Test
    fun aMissingBrightnessPermissionIsReportedNotHidden() = runTest {
        brightness.result = failure(AppError.PermissionRequired("Allow Modify system settings"))
        val error = tools.setBrightness(50).errorOrNull()
        assertTrue(error is AppError.PermissionRequired)
    }

    @Test
    fun deviceStatusJsonHasEveryRequiredField() = runTest {
        val json = Json.parseToJsonElement(tools.deviceStatus().getOrNull().orEmpty()).jsonObject
        val battery = json.getValue("battery").jsonObject
        assertEquals(76, battery.getValue("percent").jsonPrimitive.int)
        assertTrue(battery.getValue("charging").jsonPrimitive.boolean)
        assertEquals("GOOD", battery.getValue("health").jsonPrimitive.content)
        assertEquals("NORMAL", json.getValue("ringerMode").jsonPrimitive.content)
        assertEquals(5, json.getValue("volumePercent").jsonObject.size)
        assertEquals("WIFI", json.getValue("network").jsonPrimitive.content)
        assertTrue(json.getValue("wifiEnabled").jsonPrimitive.boolean)
        assertEquals("Test Phone", json.getValue("deviceModel").jsonPrimitive.content)
        assertEquals("15 (API 35)", json.getValue("androidVersion").jsonPrimitive.content)
    }

    @Test
    fun unavailableFieldsAreOmittedNotInvented() = runTest {
        statusSource.status = statusSource.status.copy(battery = null, wifiEnabled = null)
        val json = Json.parseToJsonElement(tools.getDeviceStatus()).jsonObject
        assertNull(json["battery"])
        assertNull(json["wifiEnabled"])
    }

    @Test
    fun batteryHealthIsOptional() = runTest {
        statusSource.status = statusSource.status.copy(battery = statusSource.status.battery?.copy(health = null))
        val battery = Json.parseToJsonElement(tools.getDeviceStatus()).jsonObject.getValue("battery").jsonObject
        assertNull(battery["health"])
    }

    @Test
    fun setVolumeConvertsPercentForEachStreamAndAcceptsAnyCase() = runTest {
        assertTrue(tools.setVolume("music", 50))
        assertTrue(tools.setVolume("RING", 100))
        assertTrue(tools.setVolume("Alarm", 0))
        assertEquals(5, volume.indices[VolumeStream.MUSIC])
        assertEquals(10, volume.indices[VolumeStream.RING])
        assertEquals(0, volume.indices[VolumeStream.ALARM])
    }

    @Test
    fun setVolumeRejectsBadStreamAndPercentWithoutTouchingTheDevice() = runTest {
        assertTrue(tools.changeVolume("voice", 50).errorOrNull() is AppError.InvalidArgument)
        assertTrue(tools.changeVolume("MUSIC", 101).errorOrNull() is AppError.InvalidArgument)
        assertTrue(tools.changeVolume("MUSIC", -1).errorOrNull() is AppError.InvalidArgument)
        assertTrue(volume.indices.isEmpty())
    }

    @Test
    fun volumePermissionFailureIsReportedNotHidden() = runTest {
        volume.failure = AppError.PermissionRequired("Do Not Disturb access is required")
        assertTrue(tools.changeVolume("RING", 10).errorOrNull() is AppError.PermissionRequired)
        assertFalse(tools.setVolume("RING", 10))
    }

    @Test
    fun flashlightSuccessAndUnavailableHardware() = runTest {
        assertTrue(tools.toggleFlashlight(true))
        assertEquals(listOf(true), torch.calls)
        torch.result = failure(AppError.Unavailable("This device has no flash-capable camera"))
        assertFalse(tools.toggleFlashlight(false))
        assertTrue(tools.setTorch(true).errorOrNull() is AppError.Unavailable)
    }

    @Test
    fun settingsPanelsMapToTargetsCaseInsensitively() = runTest {
        listOf("WIFI", "bluetooth", "Accessibility", "NOTIFICATION_ACCESS", " app_settings ").forEach {
            assertTrue("panel $it", tools.openSpecificSettingsPanel(it))
        }
        assertEquals(
            listOf(
                SettingsTarget.WIFI, SettingsTarget.BLUETOOTH, SettingsTarget.ACCESSIBILITY,
                SettingsTarget.NOTIFICATION_ACCESS, SettingsTarget.APP_DETAILS,
            ),
            settings.opened,
        )
    }

    @Test
    fun unknownPanelIsRejected() = runTest {
        assertTrue(tools.openSettings("DISPLAY").errorOrNull() is AppError.InvalidArgument)
        assertTrue(settings.opened.isEmpty())
    }

    @Test
    fun networkAndRingerLabelsCoverAllCases() {
        assertEquals("WIFI", networkLabelFor(hasWifi = true, hasCellular = true, hasEthernet = false))
        assertEquals("ETHERNET", networkLabelFor(hasWifi = false, hasCellular = false, hasEthernet = true))
        assertEquals("CELLULAR", networkLabelFor(hasWifi = false, hasCellular = true, hasEthernet = false))
        assertEquals("NONE", networkLabelFor(hasWifi = false, hasCellular = false, hasEthernet = false))
    }
}

package com.personal.edgeagent.tools

import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.errorOrNull
import com.personal.edgeagent.core.common.getOrNull
import com.personal.edgeagent.domain.tools.VolumeStream
import com.personal.edgeagent.tools.systemcontrol.AndroidTorchControl
import com.personal.edgeagent.tools.systemcontrol.AndroidVolumeControl
import com.personal.edgeagent.tools.systemcontrol.VolumeMapper
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Module 4 against the real device (volume, torch, status, Settings panels). */
class SystemControlDeviceTest {
    private val system = tools().systemControl()

    @Test
    fun deviceStatusReportsRealValues() = runBlocking {
        val json = Json.parseToJsonElement(system.deviceStatus().getOrNull().orEmpty()).jsonObject
        val percent = json.getValue("battery").jsonObject.getValue("percent").jsonPrimitive.int
        assertTrue("battery $percent", percent in 0..100)
        assertTrue(json.getValue("ringerMode").jsonPrimitive.content in setOf("NORMAL", "VIBRATE", "SILENT"))
        assertEquals(VolumeStream.entries.map { it.name }.toSet(), json.getValue("volumePercent").jsonObject.keys)
        assertTrue(json.getValue("volumePercent").jsonObject.values.all { it.jsonPrimitive.int in 0..100 })
        assertTrue(json.getValue("network").jsonPrimitive.content in setOf("WIFI", "CELLULAR", "ETHERNET", "NONE"))
        assertTrue(json.getValue("deviceModel").jsonPrimitive.content.isNotBlank())
        assertTrue(json.getValue("androidVersion").jsonPrimitive.content.contains("API"))
    }

    @Test
    fun setVolumeChangesTheRealMusicStream() = runBlocking {
        val control = AndroidVolumeControl(targetContext())
        val original = control.current(VolumeStream.MUSIC)
        try {
            assertEquals(Unit, system.changeVolume("MUSIC", 40).getOrNull())
            val expected = VolumeMapper.toIndex(40, control.range(VolumeStream.MUSIC))
            assertEquals(expected, control.current(VolumeStream.MUSIC))
            system.changeVolume("music", 100)
            assertEquals(control.range(VolumeStream.MUSIC).max, control.current(VolumeStream.MUSIC))
        } finally {
            control.set(VolumeStream.MUSIC, original)
        }
    }

    @Test
    fun volumeRangesAreSane() {
        val control = AndroidVolumeControl(targetContext())
        VolumeStream.entries.forEach {
            val range = control.range(it)
            assertTrue("$it $range", range.min >= 0 && range.max > range.min)
        }
    }

    @Test
    fun invalidVolumeArgumentsAreRejectedBeforeTouchingTheDevice() = runBlocking {
        val before = AndroidVolumeControl(targetContext()).current(VolumeStream.MUSIC)
        assertTrue(system.changeVolume("MUSIC", 150).errorOrNull() is AppError.InvalidArgument)
        assertTrue(system.changeVolume("voice", 10).errorOrNull() is AppError.InvalidArgument)
        assertEquals(before, AndroidVolumeControl(targetContext()).current(VolumeStream.MUSIC))
    }

    @Test
    fun flashlightSucceedsOrFailsGracefullyWithoutThrowing() = runBlocking {
        val torch = AndroidTorchControl(targetContext())
        val result = torch.set(true)
        // Emulators may or may not model a torch; either outcome is acceptable, a crash is not.
        if (result.getOrNull() != null) {
            assertEquals(Unit, torch.set(false).getOrNull())
        } else {
            assertTrue(result.errorOrNull() is AppError.Unavailable)
        }
    }

    @Test
    fun settingsPanelsOpenAndUnknownPanelsAreRejected() = runBlocking {
        listOf("WIFI", "BLUETOOTH", "ACCESSIBILITY", "NOTIFICATION_ACCESS", "APP_SETTINGS").forEach { panel ->
            val result = system.openSettings(panel)
            if (result.getOrNull() == null) {
                // A device without that Settings screen (some emulator images have no Bluetooth page) must fail
                // gracefully rather than crash.
                assertTrue("panel $panel: $result", panel == "BLUETOOTH" && result.errorOrNull() is AppError.Unavailable)
            } else {
                eventually("a system window to take focus for $panel") { APP_ID !in DeviceShell.focusedWindow() }
                DeviceShell.run("input keyevent KEYCODE_BACK")
            }
        }
        assertFalse(system.openSettings("DISPLAY").getOrNull() != null)
    }
}

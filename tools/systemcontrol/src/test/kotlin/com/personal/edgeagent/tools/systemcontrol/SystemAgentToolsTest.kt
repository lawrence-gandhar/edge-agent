package com.personal.edgeagent.tools.systemcontrol

import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.getOrNull
import com.personal.edgeagent.core.testing.FakeSystemControl
import com.personal.edgeagent.domain.Capability
import com.personal.edgeagent.domain.tools.ToolErrorCode
import com.personal.edgeagent.domain.tools.ToolResult
import com.personal.edgeagent.tools.registry.AgentTool
import com.personal.edgeagent.tools.registry.ArgumentValidator
import com.personal.edgeagent.tools.registry.ValidatedArgs
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SystemAgentToolsTest {
    private val system = FakeSystemControl()

    private fun args(tool: AgentTool, vararg pairs: Pair<String, Any?>): ValidatedArgs =
        ArgumentValidator().validate(tool.spec, mapOf(*pairs)).getOrNull()!!

    @Test
    fun deviceStatusReturnsTheJsonDocument() = runTest {
        val tool = DeviceStatusTool(system)
        val result = tool.execute(args(tool), approved = false) as ToolResult.Success
        assertEquals("{\"deviceModel\":\"x\"}", result.data.toString())
    }

    @Test
    fun volumeAcceptsEveryStreamAndAPercentageOnly() = runTest {
        val tool = VolumeSetTool(system)
        tool.execute(args(tool, "stream" to "MUSIC", "percent" to "40"), approved = false)
        assertEquals(listOf("volume:music:40"), system.calls)
        val validator = ArgumentValidator()
        assertTrue(validator.validate(tool.spec, mapOf("stream" to "ring", "percent" to 101)) is AppResult.Failure)
        assertTrue(validator.validate(tool.spec, mapOf("stream" to "voice", "percent" to 10)) is AppResult.Failure)
    }

    @Test
    fun flashlightNeedsTheFlashlightCapabilityAndAFlag() = runTest {
        val tool = FlashlightTool(system)
        assertEquals(setOf(Capability.FLASHLIGHT), tool.spec.requiredCapabilities)
        tool.execute(args(tool, "enabled" to true), approved = false)
        assertEquals(listOf("torch:true"), system.calls)
    }

    @Test
    fun aFlashlightFailureKeepsItsReason() = runTest {
        system.unitResult = AppResult.Failure(AppError.Unavailable("no flash unit"))
        val tool = FlashlightTool(system)
        val result = tool.execute(args(tool, "enabled" to true), approved = false) as ToolResult.Failure
        assertEquals(ToolErrorCode.CAPABILITY_UNAVAILABLE, result.code)
        assertEquals("no flash unit", result.message)
    }

    @Test
    fun settingsOpenOffersExactlyTheFacadesPanels() = runTest {
        val tool = SettingsOpenTool(system)
        tool.execute(args(tool, "panel" to "wifi"), approved = false)
        assertEquals(listOf("panel:WIFI"), system.calls)
        val choice = tool.spec.parameters.single() as com.personal.edgeagent.tools.registry.ToolParam.Choice
        assertEquals(SETTINGS_PANELS.keys.toList(), choice.values)
        assertTrue(ArgumentValidator().validate(tool.spec, mapOf("panel" to "developer_options")) is AppResult.Failure)
    }

    @Test
    fun brightnessTakesAPercentageOnly() = runTest {
        val tool = BrightnessSetTool(system)
        tool.execute(args(tool, "percent" to "70"), approved = false)
        assertEquals(listOf("brightness:70"), system.calls)
        assertTrue(ArgumentValidator().validate(tool.spec, mapOf("percent" to 101)) is AppResult.Failure)
    }

    @Test
    fun theModuleContributesAllFiveTools() {
        val names = SystemToolsModule.tools(system).map { it.name }.toSet()
        val expected = setOf("device.status", "volume.set", "brightness.set", "flashlight.toggle", "settings.open")
        assertEquals(expected, names)
    }
}

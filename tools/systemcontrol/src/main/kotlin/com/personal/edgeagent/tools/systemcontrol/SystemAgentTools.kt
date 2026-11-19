package com.personal.edgeagent.tools.systemcontrol

import com.personal.edgeagent.domain.Capability
import com.personal.edgeagent.domain.security.RiskLevel
import com.personal.edgeagent.domain.security.SideEffect
import com.personal.edgeagent.domain.tools.SystemControl
import com.personal.edgeagent.domain.tools.ToolResult
import com.personal.edgeagent.domain.tools.VolumeStream
import com.personal.edgeagent.tools.registry.AgentTool
import com.personal.edgeagent.tools.registry.STANDARD_TOOL_TIMEOUT
import com.personal.edgeagent.tools.registry.ToolParam
import com.personal.edgeagent.tools.registry.ToolResultMapper
import com.personal.edgeagent.tools.registry.ToolSpec
import com.personal.edgeagent.tools.registry.ValidatedArgs
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.ElementsIntoSet

private const val PERCENT_MAX = 100

/** `device.status`: battery, ringer, volumes, network, model and Android version. */
class DeviceStatusTool(private val system: SystemControl) : AgentTool {
    override val name = "device.status"
    override val description = "Read battery, charging, ringer mode, volumes, network and device information."
    override val spec = ToolSpec(
        parameters = emptyList(),
        baseRisk = RiskLevel.LOW,
        requiredCapabilities = emptySet(),
        timeout = STANDARD_TOOL_TIMEOUT,
        idempotent = true,
        sideEffect = SideEffect.NONE,
    )

    override suspend fun execute(arguments: ValidatedArgs, approved: Boolean): ToolResult =
        ToolResultMapper.fromJsonText(system.deviceStatus())
}

/** `volume.set`: sets one volume stream to a percentage of its range. */
class VolumeSetTool(private val system: SystemControl) : AgentTool {
    override val name = "volume.set"
    override val description = "Set a volume stream to a percentage."
    override val spec = ToolSpec(
        parameters = listOf(
            ToolParam.Choice("stream", "Which stream", VolumeStream.entries.map { it.name.lowercase() }),
            ToolParam.Whole("percent", "Volume, 0-$PERCENT_MAX", min = 0, max = PERCENT_MAX),
        ),
        baseRisk = RiskLevel.MEDIUM,
        requiredCapabilities = emptySet(),
        timeout = STANDARD_TOOL_TIMEOUT,
        idempotent = true,
        sideEffect = SideEffect.LOCAL_UI,
    )

    override suspend fun execute(arguments: ValidatedArgs, approved: Boolean): ToolResult =
        ToolResultMapper.fromUnit(system.changeVolume(arguments.string("stream"), arguments.int("percent")))
}

/** `brightness.set`: sets the screen brightness to a percentage. Needs the "Modify system settings" permission. */
class BrightnessSetTool(private val system: SystemControl) : AgentTool {
    override val name = "brightness.set"
    override val description = "Set the screen brightness to a percentage."
    override val spec = ToolSpec(
        parameters = listOf(ToolParam.Whole("percent", "Brightness, 0-$PERCENT_MAX", min = 0, max = PERCENT_MAX)),
        baseRisk = RiskLevel.MEDIUM,
        requiredCapabilities = emptySet(),
        timeout = STANDARD_TOOL_TIMEOUT,
        idempotent = true,
        sideEffect = SideEffect.LOCAL_UI,
    )

    override suspend fun execute(arguments: ValidatedArgs, approved: Boolean): ToolResult =
        ToolResultMapper.fromUnit(system.setBrightness(arguments.int("percent")))
}

/** `flashlight.toggle`: switches the camera torch on or off (no camera permission is needed for the torch). */
class FlashlightTool(private val system: SystemControl) : AgentTool {
    override val name = "flashlight.toggle"
    override val description = "Turn the flashlight on or off."
    override val spec = ToolSpec(
        parameters = listOf(ToolParam.Flag("enabled", "True to turn it on")),
        baseRisk = RiskLevel.MEDIUM,
        requiredCapabilities = setOf(Capability.FLASHLIGHT),
        timeout = STANDARD_TOOL_TIMEOUT,
        idempotent = true,
        sideEffect = SideEffect.LOCAL_UI,
    )

    override suspend fun execute(arguments: ValidatedArgs, approved: Boolean): ToolResult =
        ToolResultMapper.fromUnit(system.setTorch(arguments.boolean("enabled")))
}

/** `settings.open`: opens one Settings page. It only opens the page; it never changes a protected setting. */
class SettingsOpenTool(private val system: SystemControl) : AgentTool {
    override val name = "settings.open"
    override val description = "Open a Settings page for the person to use."
    override val spec = ToolSpec(
        parameters = listOf(ToolParam.Choice("panel", "Which page", SETTINGS_PANELS.keys.toList())),
        baseRisk = RiskLevel.MEDIUM,
        requiredCapabilities = emptySet(),
        timeout = STANDARD_TOOL_TIMEOUT,
        idempotent = true,
        sideEffect = SideEffect.EXTERNAL_APP,
    )

    override suspend fun execute(arguments: ValidatedArgs, approved: Boolean): ToolResult =
        ToolResultMapper.fromUnit(system.openSettings(arguments.string("panel")))
}

/** Contributes this module's tools to the registry's `Set<AgentTool>`. */
@Module
@InstallIn(SingletonComponent::class)
object SystemToolsModule {
    @Provides
    @ElementsIntoSet
    fun tools(system: SystemControl): Set<AgentTool> = setOf(
        DeviceStatusTool(system),
        VolumeSetTool(system),
        BrightnessSetTool(system),
        FlashlightTool(system),
        SettingsOpenTool(system),
    )
}

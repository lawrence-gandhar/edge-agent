package com.personal.edgeagent.tools.systemcontrol

import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.andThen
import com.personal.edgeagent.core.common.failure
import com.personal.edgeagent.core.common.fold
import com.personal.edgeagent.core.common.isSuccess
import com.personal.edgeagent.core.common.suspendRunCatching
import com.personal.edgeagent.domain.SettingsOpener
import com.personal.edgeagent.domain.SettingsTarget
import com.personal.edgeagent.domain.tools.BrightnessControl
import com.personal.edgeagent.domain.tools.DeviceStatusSource
import com.personal.edgeagent.domain.tools.SystemControl
import com.personal.edgeagent.domain.tools.TorchControl
import com.personal.edgeagent.domain.tools.VolumeControl
import com.personal.edgeagent.domain.tools.VolumeStream
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

private const val PERCENT_MAX = 100

/** Panel names accepted by [SystemControlTools.openSettings]. The spec's APP_SETTINGS is this app's detail page. */
internal val SETTINGS_PANELS: Map<String, SettingsTarget> = mapOf(
    "WIFI" to SettingsTarget.WIFI,
    "BLUETOOTH" to SettingsTarget.BLUETOOTH,
    "ACCESSIBILITY" to SettingsTarget.ACCESSIBILITY,
    "NOTIFICATION_ACCESS" to SettingsTarget.NOTIFICATION_ACCESS,
    "APP_SETTINGS" to SettingsTarget.APP_DETAILS,
)

/**
 * Module 4: device status, volume, flashlight and Settings panels. Respects protected settings: it never
 * changes a protected setting and reports a missing permission instead of working around it.
 * Rich results come from [SystemControl]; the four spec signatures below are thin wrappers.
 */
class SystemControlTools(
    private val status: DeviceStatusSource,
    private val volume: VolumeControl,
    private val torch: TorchControl,
    private val settings: SettingsOpener,
    private val brightness: BrightnessControl,
) : SystemControl {
    override suspend fun deviceStatus(): AppResult<String> =
        suspendRunCatching { DeviceStatusJson.format(status.read()) }

    override suspend fun changeVolume(streamType: String, levelPercent: Int): AppResult<Unit> =
        parseStream(streamType).andThen { stream ->
            checkPercent(levelPercent).andThen {
                volume.set(stream, VolumeMapper.toIndex(levelPercent, volume.range(stream)))
            }
        }

    override suspend fun setTorch(enable: Boolean): AppResult<Unit> = torch.set(enable)

    override suspend fun setBrightness(levelPercent: Int): AppResult<Unit> =
        checkPercent(levelPercent).andThen { brightness.set(levelPercent) }

    override suspend fun openSettings(panelType: String): AppResult<Unit> =
        parsePanel(panelType).andThen { settings.open(it) }

    // --- Spec signatures ---

    suspend fun getDeviceStatus(): String = deviceStatus().fold(
        onSuccess = { it },
        onFailure = { buildJsonObject { put("error", it.message) }.toString() },
    )

    suspend fun setVolume(streamType: String, levelPercent: Int): Boolean =
        changeVolume(streamType, levelPercent).isSuccess

    suspend fun toggleFlashlight(enable: Boolean): Boolean = setTorch(enable).isSuccess

    suspend fun openSpecificSettingsPanel(panelType: String): Boolean = openSettings(panelType).isSuccess
}

private fun parseStream(name: String): AppResult<VolumeStream> =
    VolumeStream.parse(name)?.let { AppResult.Success(it) }
        ?: failure(AppError.InvalidArgument("Unknown stream '$name'. Use ${VolumeStream.entries.joinToString()}"))

private fun checkPercent(percent: Int): AppResult<Unit> =
    if (percent in 0..PERCENT_MAX) {
        AppResult.Success(Unit)
    } else {
        failure(AppError.InvalidArgument("Level must be 0-$PERCENT_MAX, got $percent"))
    }

private fun parsePanel(name: String): AppResult<SettingsTarget> =
    SETTINGS_PANELS[name.trim().uppercase()]?.let { AppResult.Success(it) }
        ?: failure(AppError.InvalidArgument("Unknown panel '$name'. Use ${SETTINGS_PANELS.keys.joinToString()}"))

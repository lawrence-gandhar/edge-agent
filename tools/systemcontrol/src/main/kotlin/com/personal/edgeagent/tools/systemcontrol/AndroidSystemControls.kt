package com.personal.edgeagent.tools.systemcontrol

import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.provider.Settings
import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.failure
import com.personal.edgeagent.core.platform.IntentLauncher
import com.personal.edgeagent.core.platform.Sdk
import com.personal.edgeagent.domain.tools.BrightnessControl
import com.personal.edgeagent.domain.tools.TorchControl
import com.personal.edgeagent.domain.tools.VolumeControl
import com.personal.edgeagent.domain.tools.VolumeRange
import com.personal.edgeagent.domain.tools.VolumeStream

private const val API_STREAM_MIN_VOLUME = 28

private val STREAM_IDS: Map<VolumeStream, Int> = mapOf(
    VolumeStream.MUSIC to AudioManager.STREAM_MUSIC,
    VolumeStream.RING to AudioManager.STREAM_RING,
    VolumeStream.ALARM to AudioManager.STREAM_ALARM,
    VolumeStream.NOTIFICATION to AudioManager.STREAM_NOTIFICATION,
    VolumeStream.SYSTEM to AudioManager.STREAM_SYSTEM,
)

class AndroidVolumeControl(context: Context) : VolumeControl {
    private val audio = context.getSystemService(AudioManager::class.java)

    override fun range(stream: VolumeStream): VolumeRange {
        val id = STREAM_IDS.getValue(stream)
        val min = if (Sdk.atLeast(API_STREAM_MIN_VOLUME)) audio.getStreamMinVolume(id) else 0
        return VolumeRange(min, audio.getStreamMaxVolume(id))
    }

    override fun current(stream: VolumeStream): Int = audio.getStreamVolume(STREAM_IDS.getValue(stream))

    override fun set(stream: VolumeStream, index: Int): AppResult<Unit> =
        try {
            audio.setStreamVolume(STREAM_IDS.getValue(stream), index, 0)
            AppResult.Success(Unit)
        } catch (_: SecurityException) {
            // Changing ring/notification volume under Do Not Disturb needs notification-policy access.
            failure(
                AppError.PermissionRequired("Do Not Disturb access is required to change the ${stream.name} volume"),
            )
        }
}

private const val BRIGHTNESS_MAX = 255
private const val PERCENT_MAX = 100
private const val MODE_MANUAL = Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL

/**
 * Screen brightness through `Settings.System`. Android lets an app write it only after the person allows
 * "Modify system settings" for the app; when that is missing this opens that exact page and reports it.
 */
class AndroidBrightnessControl(private val context: Context, private val launcher: IntentLauncher) : BrightnessControl {
    override fun set(percent: Int): AppResult<Unit> {
        if (!Settings.System.canWrite(context)) return askForPermission()
        // Never fully black (0 would make the screen unusable), and manual mode so auto-brightness does not undo it.
        val level = (percent * BRIGHTNESS_MAX / PERCENT_MAX).coerceAtLeast(1)
        val resolver = context.contentResolver
        Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS_MODE, MODE_MANUAL)
        Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS, level)
        return AppResult.Success(Unit)
    }

    private fun askForPermission(): AppResult<Unit> {
        val page = Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.fromParts("package", context.packageName, null))
        launcher.launch(page)
        return failure(AppError.PermissionRequired("Allow \"Modify system settings\" for Edge Agent, then ask again"))
    }
}

/** Flashlight through CameraManager. Torch mode needs no CAMERA permission. */
class AndroidTorchControl(context: Context) : TorchControl {
    private val manager = context.getSystemService(CameraManager::class.java)

    override fun set(enabled: Boolean): AppResult<Unit> =
        try {
            val id = flashCameraId()
            if (id == null) {
                failure(AppError.Unavailable("This device has no flash-capable camera"))
            } else {
                manager.setTorchMode(id, enabled)
                AppResult.Success(Unit)
            }
        } catch (error: CameraAccessException) {
            failure(AppError.Unavailable("Camera is not available: ${error.message}"))
        }

    private fun flashCameraId(): String? =
        manager.cameraIdList.firstOrNull {
            manager.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        }
}

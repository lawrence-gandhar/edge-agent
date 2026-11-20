package com.personal.edgeagent.tools.telecom

import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.telecom.TelecomManager
import androidx.annotation.RequiresApi
import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.failure
import com.personal.edgeagent.core.platform.IntentLauncher
import com.personal.edgeagent.domain.telecom.DialerRole

/** `ROLE_DIALER` through RoleManager on Android 10+, the older change-default-dialer dialog below that. */
class AndroidDialerRole(private val context: Context, private val launcher: IntentLauncher) : DialerRole {
    private val telecom get() = context.getSystemService(TelecomManager::class.java)

    override fun isAvailable(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            roles().isRoleAvailable(RoleManager.ROLE_DIALER)
        } else {
            telecom != null
        }

    override fun isHeld(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            roles().isRoleHeld(RoleManager.ROLE_DIALER)
        } else {
            telecom?.defaultDialerPackage == context.packageName
        }

    override fun request(): AppResult<Unit> =
        if (isAvailable()) launcher.launch(requestIntent()) else failure(AppError.Unavailable(UNAVAILABLE))

    private fun requestIntent(): Intent =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            roles().createRequestRoleIntent(RoleManager.ROLE_DIALER)
        } else {
            Intent(TelecomManager.ACTION_CHANGE_DEFAULT_DIALER)
                .putExtra(TelecomManager.EXTRA_CHANGE_DEFAULT_DIALER_PACKAGE_NAME, context.packageName)
        }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun roles(): RoleManager = context.getSystemService(RoleManager::class.java)

    private companion object {
        const val UNAVAILABLE = "This phone does not let apps become the phone app"
    }
}

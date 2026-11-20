package com.personal.edgeagent.tools.telecom

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.telecom.TelecomManager
import android.telephony.PhoneNumberUtils
import androidx.core.content.ContextCompat
import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.failure
import com.personal.edgeagent.domain.telecom.CallPlacer

/** Places the call with `TelecomManager.placeCall`, the way the docs tell a replacement phone app to (ADR-056). */
class AndroidCallPlacer(private val context: Context) : CallPlacer {
    override fun place(number: String): AppResult<Unit> {
        val telecom = context.getSystemService(TelecomManager::class.java)
        return when {
            ContextCompat.checkSelfPermission(context, Manifest.permission.CALL_PHONE) !=
                PackageManager.PERMISSION_GRANTED ->
                failure(AppError.PermissionRequired("Allow Phone calls for this app in Settings first"))
            telecom == null -> failure(AppError.Unavailable("This device has no phone service"))
            else -> dial(telecom, number)
        }
    }

    private fun dial(telecom: TelecomManager, number: String): AppResult<Unit> = try {
        telecom.placeCall(Uri.fromParts("tel", PhoneNumberUtils.stripSeparators(number), null), Bundle())
        AppResult.Success(Unit)
    } catch (e: SecurityException) {
        failure(AppError.PermissionRequired(e.message ?: "The phone refused the call"))
    }
}

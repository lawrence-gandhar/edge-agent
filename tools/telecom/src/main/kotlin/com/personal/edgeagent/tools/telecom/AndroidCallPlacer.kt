package com.personal.edgeagent.tools.telecom

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.telecom.PhoneAccount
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
        telecom.placeCall(Uri.fromParts("tel", PhoneNumberUtils.stripSeparators(number), null), extrasFor(telecom))
        AppResult.Success(Unit)
    } catch (e: SecurityException) {
        failure(AppError.PermissionRequired(e.message ?: "The phone refused the call"))
    }

    /**
     * On a two-SIM phone with no default calling SIM, Telecom parks the call in "select phone account" until the phone
     * app picks one. This app has no chooser yet, so it uses the default SIM, else the first one (L162).
     */
    // The default phone app may read call accounts without READ_PHONE_STATE; otherwise it throws and `dial` reports it.
    @SuppressLint("MissingPermission")
    private fun extrasFor(telecom: TelecomManager): Bundle {
        val account = telecom.getDefaultOutgoingPhoneAccount(PhoneAccount.SCHEME_TEL)
            ?: telecom.callCapablePhoneAccounts.firstOrNull()
        return Bundle().apply { account?.let { putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, it) } }
    }
}

package com.personal.edgeagent.tools.appactions

import android.app.SearchManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.AlarmClock
import androidx.core.net.toUri
import com.personal.edgeagent.domain.tools.LaunchRequest

/** Builds the standard Android Intent for each [LaunchRequest]. Pure construction, no side effects. */
class IntentFactory(private val packageManager: PackageManager) {
    /** Null only for [LaunchRequest.OpenApp] when the package has no launcher activity. */
    fun create(request: LaunchRequest): Intent? = when (request) {
        is LaunchRequest.OpenApp -> packageManager.getLaunchIntentForPackage(request.packageName)
        is LaunchRequest.ComposeMessage -> composeMessage(request)
        is LaunchRequest.SetAlarm -> setAlarm(request)
        is LaunchRequest.WebSearch -> Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, request.query)
    }

    // ACTION_SENDTO with an smsto: URI opens a composer; the user must press Send in the messaging app.
    private fun composeMessage(request: LaunchRequest.ComposeMessage): Intent =
        Intent(Intent.ACTION_SENDTO, ("smsto:" + Uri.encode(request.phoneNumber)).toUri())
            .putExtra("sms_body", request.body)

    // EXTRA_SKIP_UI=false keeps the clock app visible so the user sees and confirms the alarm.
    private fun setAlarm(request: LaunchRequest.SetAlarm): Intent =
        Intent(AlarmClock.ACTION_SET_ALARM)
            .putExtra(AlarmClock.EXTRA_HOUR, request.hour)
            .putExtra(AlarmClock.EXTRA_MINUTES, request.minute)
            .putExtra(AlarmClock.EXTRA_MESSAGE, request.label)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, false)
}

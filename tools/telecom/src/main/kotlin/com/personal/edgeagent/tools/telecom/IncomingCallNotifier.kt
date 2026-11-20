package com.personal.edgeagent.tools.telecom

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.content.ContextCompat
import com.personal.edgeagent.domain.telecom.CallInfo
import com.personal.edgeagent.domain.telecom.ACTION_SHOW_CALL
import com.personal.edgeagent.domain.telecom.CallState

private const val CHANNEL_ID = "incoming_calls"
private const val NOTIFICATION_ID = 2101
private const val API_POST_NOTIFICATIONS = 33
private const val PENDING_FLAGS = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT

/**
 * The incoming-call notification. The service declares IN_CALL_SERVICE_RINGING, so the ring is this channel's sound
 * (usage "notification ringtone"), as the docs require. One notification: it shows the first ringing call and goes
 * away when nothing rings.
 */
class IncomingCallNotifier(private val context: Context) {
    private val manager = NotificationManagerCompat.from(context)

    fun refresh(calls: List<CallInfo>) {
        val ringing = calls.firstOrNull { it.state == CallState.RINGING }
        if (ringing == null) manager.cancel(NOTIFICATION_ID) else show(ringing)
    }

    // POST_NOTIFICATIONS is checked first in notificationsAllowed(); lint cannot follow that through.
    @SuppressLint("MissingPermission")
    private fun show(call: CallInfo) {
        if (!notificationsAllowed()) return
        createChannel()
        val caller = Person.Builder().setName(call.number.ifBlank { "Unknown number" }).setImportant(true).build()
        val style = NotificationCompat.CallStyle.forIncomingCall(
            caller,
            action(call, CallActionReceiver.ACTION_DECLINE),
            action(call, CallActionReceiver.ACTION_ANSWER),
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.sym_call_incoming)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setOngoing(true)
            .setContentIntent(showCall())
            .setFullScreenIntent(showCall(), true)
            .setStyle(style)
            .build()
        manager.notify(NOTIFICATION_ID, notification)
    }

    private fun notificationsAllowed(): Boolean =
        Build.VERSION.SDK_INT < API_POST_NOTIFICATIONS ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

    private fun showCall(): PendingIntent = PendingIntent.getActivity(
        context,
        0,
        Intent(ACTION_SHOW_CALL).setPackage(context.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PENDING_FLAGS,
    )

    private fun action(call: CallInfo, name: String): PendingIntent = PendingIntent.getBroadcast(
        context,
        name.hashCode(),
        Intent(name).setClass(context, CallActionReceiver::class.java)
            .putExtra(CallActionReceiver.EXTRA_CALL_ID, call.id),
        PENDING_FLAGS,
    )

    private fun createChannel() {
        val sound = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE).build()
        val channel = NotificationChannel(CHANNEL_ID, "Incoming calls", NotificationManager.IMPORTANCE_HIGH).apply {
            setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE), sound)
            enableVibration(true)
        }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }
}

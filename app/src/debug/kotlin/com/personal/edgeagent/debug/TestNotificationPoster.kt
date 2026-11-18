package com.personal.edgeagent.debug

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import java.util.concurrent.CopyOnWriteArrayList

internal const val TEST_CHANNEL_ID = "debug_test"
internal const val REPLY_KEY = "reply_text"

/** Debug-only: records replies delivered through the test notification's RemoteInput action. */
object ReplyRecorder {
    val replies = CopyOnWriteArrayList<String>()
    fun clear() = replies.clear()
}

/** A notification posted by [TestNotificationPoster]; keep [replyIntent] to cancel it and simulate expiry. */
class PostedTestNotification(val id: Int, val replyIntent: PendingIntent)

/**
 * Debug-only. Posts a messaging-style notification with a reply action, the same shape real chat apps use, so
 * the notification tools can be exercised end to end on an emulator without a third-party app.
 */
object TestNotificationPoster {
    @SuppressLint("InlinedApi")
    fun post(
        context: Context,
        id: Int,
        title: String,
        text: String,
        channelId: String = TEST_CHANNEL_ID,
    ): PostedTestNotification {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(channelId, "Debug test", NotificationManager.IMPORTANCE_DEFAULT),
        )
        val replyIntent = PendingIntent.getBroadcast(
            context,
            id,
            Intent(context, ReplyRecorderReceiver::class.java),
            // RemoteInput results are written into the PendingIntent's Intent, so it must be mutable (API 31+).
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
        )
        val remoteInput = RemoteInput.Builder(REPLY_KEY).setLabel("Reply").build()
        val action = Notification.Action.Builder(android.R.drawable.ic_menu_send, "Reply", replyIntent)
            .addRemoteInput(remoteInput)
            .build()
        val notification = Notification.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_email)
            .setContentTitle(title)
            .setContentText(text)
            .setCategory(Notification.CATEGORY_MESSAGE)
            .addAction(action)
            .build()
        manager.notify(id, notification)
        return PostedTestNotification(id, replyIntent)
    }

    fun cancel(context: Context, id: Int) {
        context.getSystemService(NotificationManager::class.java).cancel(id)
    }
}

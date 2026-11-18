package com.personal.edgeagent.tools.notifications

import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Bundle
import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.failure

/** Sends a reply through the notification's own RemoteInput action, exactly as the system reply box would. */
class NotificationReplier(private val context: Context) {
    fun reply(notification: Notification, text: String): AppResult<Unit> {
        val action = replyAction(notification)
            ?: return failure(AppError.Unavailable("No reply action on that notification"))
        val inputs = action.remoteInputs
        val results = Bundle().apply { inputs.forEach { putCharSequence(it.resultKey, text) } }
        val fillIn = Intent().also { RemoteInput.addResultsToIntent(inputs, it, results) }
        return try {
            action.actionIntent.send(context, 0, fillIn)
            AppResult.Success(Unit)
        } catch (_: PendingIntent.CanceledException) {
            failure(AppError.Unavailable("The reply action has expired"))
        }
    }
}

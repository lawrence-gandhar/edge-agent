package com.personal.edgeagent.tools.notifications

import android.content.ComponentName
import android.service.notification.NotificationListenerService
import android.util.Log
import android.service.notification.StatusBarNotification
import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.ConnectedService
import com.personal.edgeagent.core.common.failure
import com.personal.edgeagent.domain.tools.NotificationActions
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

private const val TAG = "EA/Notifications"

/**
 * Captures notifications into the in-memory buffer while the user has granted notification access. It acts on
 * live notifications only: a missing or expired notification is reported, never guessed.
 */
@AndroidEntryPoint
class AgentNotificationListener : NotificationListenerService(), NotificationActions {
    @Inject
    lateinit var buffer: NotificationBuffer

    @Inject
    lateinit var extractor: NotificationExtractor

    @Inject
    lateinit var connection: ConnectedService<NotificationActions>

    @Inject
    lateinit var replier: NotificationReplier

    override fun onListenerConnected() {
        super.onListenerConnected()
        Log.d(TAG, "listener connected")
        connection.connect(this)
        buffer.replaceAll(activeNotifications.orEmpty().mapNotNull(extractor::extract).sortedBy { it.postedAtMillis })
    }

    override fun onListenerDisconnected() {
        Log.d(TAG, "listener disconnected")
        connection.disconnect(this)
        requestRebind(ComponentName(this, AgentNotificationListener::class.java))
        super.onListenerDisconnected()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val captured = extractor.extract(sbn)
        // Package and key only: notification text is never logged (docs/NOTIFICATION_SERVICE.md).
        Log.d(TAG, "posted pkg=${sbn.packageName} captured=${captured != null}")
        captured?.let(buffer::upsert)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        buffer.remove(sbn.key)
    }

    override suspend fun reply(key: String, text: String): AppResult<Unit> {
        val live = liveNotification(key)
            ?: return failure(AppError.Unavailable("That notification is no longer active"))
        return replier.reply(live.notification, text)
    }

    override suspend fun dismiss(key: String): AppResult<Unit> {
        if (liveNotification(key) == null) return failure(AppError.Unavailable("That notification is no longer active"))
        cancelNotification(key)
        return AppResult.Success(Unit)
    }

    // Asking the system for the key also verifies the notification still exists.
    private fun liveNotification(key: String): StatusBarNotification? =
        getActiveNotifications(arrayOf(key)).orEmpty().firstOrNull()
}

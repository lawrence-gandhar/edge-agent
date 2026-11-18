package com.personal.edgeagent.tools.notifications

import android.app.Notification
import android.service.notification.StatusBarNotification
import com.personal.edgeagent.core.platform.AppLabelResolver
import com.personal.edgeagent.domain.tools.CapturedNotification

/** Channel-id prefix for this app's own functional notifications (agent service, approvals): never captured. */
internal const val OWN_CHANNEL_PREFIX = "ea_"

/** Turns a platform notification into the in-memory [CapturedNotification]. */
class NotificationExtractor(
    private val labels: AppLabelResolver,
    private val ownPackage: String,
    private val redaction: RedactionDetector = RedactionDetector(),
) {
    /** Null for this app's own functional notifications. */
    fun extract(sbn: StatusBarNotification): CapturedNotification? {
        val notification = sbn.notification
        if (isOwnFunctional(sbn, notification)) return null
        val extras = notification.extras
        val text = (
            extras.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: extras.getCharSequence(Notification.EXTRA_TEXT)
        )?.toString()
        return CapturedNotification(
            key = sbn.key,
            packageName = sbn.packageName,
            appName = labels.label(sbn.packageName),
            title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString(),
            text = text,
            postedAtMillis = sbn.postTime,
            category = notification.category,
            actions = notification.actions.orEmpty().map { it.title.toString() },
            canReply = replyAction(notification) != null,
            contentHidden = redaction.isRedacted(text),
        )
    }

    private fun isOwnFunctional(sbn: StatusBarNotification, notification: Notification): Boolean =
        sbn.packageName == ownPackage && notification.channelId.orEmpty().startsWith(OWN_CHANNEL_PREFIX)
}

/** The first action that accepts typed input, if any. */
internal fun replyAction(notification: Notification): Notification.Action? =
    notification.actions.orEmpty().firstOrNull { !it.remoteInputs.isNullOrEmpty() }

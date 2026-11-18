package com.personal.edgeagent.tools.notifications

import com.personal.edgeagent.domain.tools.CapturedNotification
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** JSON for the notification list returned to agents (the only place where notification text leaves the buffer). */
internal object NotificationJson {
    fun format(notifications: List<CapturedNotification>): String =
        JsonArray(notifications.map(::item)).toString()

    private fun item(notification: CapturedNotification): JsonObject = buildJsonObject {
        put("key", notification.key)
        put("package", notification.packageName)
        put("app", notification.appName)
        notification.title?.let { put("title", it) }
        notification.text?.let { put("text", it) }
        put("postedAt", notification.postedAtMillis)
        notification.category?.let { put("category", it) }
        put("actions", JsonArray(notification.actions.map(::JsonPrimitive)))
        put("canReply", notification.canReply)
        if (notification.contentHidden) put("contentHidden", true)
    }
}

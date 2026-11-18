package com.personal.edgeagent.tools.notifications

import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.ConnectedService
import com.personal.edgeagent.core.common.andThen
import com.personal.edgeagent.core.common.failure
import com.personal.edgeagent.core.common.fold
import com.personal.edgeagent.core.common.isSuccess
import com.personal.edgeagent.domain.tools.CapturedNotification
import com.personal.edgeagent.domain.tools.NotificationActions
import com.personal.edgeagent.domain.tools.NotificationSource
import com.personal.edgeagent.domain.tools.NotificationTools
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

private const val MAX_REPLY_LENGTH = 500

private fun errorJson(error: AppError): String = buildJsonObject { put("error", error.message) }.toString()

/**
 * Module 3: reads, replies to and dismisses notifications captured by the listener service.
 * Replying always needs explicit approval. Rich results come from [NotificationTools]; the three spec signatures
 * below are thin wrappers (their reply wrapper therefore never replies without going through approval).
 */
class AgentNotificationTools(
    private val source: NotificationSource,
    private val connection: ConnectedService<NotificationActions>,
) : NotificationTools {
    override suspend fun listRecent(count: Int, packageFilter: String?): AppResult<String> =
        connectedActions().andThen {
            val limit = count.coerceIn(1, NotificationBuffer.DEFAULT_CAPACITY)
            val matching = source.notifications.value.asReversed().filter { matchesPackage(it, packageFilter) }
            AppResult.Success(NotificationJson.format(matching.take(limit)))
        }

    override suspend fun reply(key: String, replyText: String, approved: Boolean): AppResult<Unit> =
        connectedActions().andThen { actions ->
            checkReply(key, replyText, approved).andThen { actions.reply(key, replyText) }
        }

    override suspend fun dismiss(key: String): AppResult<Unit> =
        connectedActions().andThen { actions -> actions.dismiss(key) }

    // --- Spec signatures ---

    suspend fun getRecentNotifications(count: Int, packageFilter: String?): String =
        listRecent(count, packageFilter).fold(onSuccess = { it }, onFailure = ::errorJson)

    suspend fun replyToNotification(notificationKey: String, replyText: String): Boolean =
        reply(notificationKey, replyText, approved = false).isSuccess

    suspend fun dismissNotification(notificationKey: String): Boolean = dismiss(notificationKey).isSuccess

    private fun connectedActions(): AppResult<NotificationActions> =
        connection.current?.let { AppResult.Success(it) }
            ?: failure(AppError.PermissionRequired("Notification access is not granted. Enable it in Settings."))

    private fun checkReply(key: String, text: String, approved: Boolean): AppResult<Unit> {
        val notification = source.notifications.value.firstOrNull { it.key == key }
        return when {
            text.isBlank() -> failure(AppError.InvalidArgument("Reply text is empty"))
            text.length > MAX_REPLY_LENGTH ->
                failure(AppError.InvalidArgument("Reply is longer than $MAX_REPLY_LENGTH characters"))
            notification == null -> failure(AppError.Unavailable("That notification is no longer available"))
            !notification.canReply -> failure(AppError.Unavailable("That notification does not accept replies"))
            !approved -> failure(AppError.ApprovalRequired("Replying to '${notification.title}' needs your approval"))
            else -> AppResult.Success(Unit)
        }
    }

    private fun matchesPackage(notification: CapturedNotification, packageFilter: String?): Boolean =
        packageFilter.isNullOrBlank() || notification.packageName.equals(packageFilter.trim(), ignoreCase = true)
}

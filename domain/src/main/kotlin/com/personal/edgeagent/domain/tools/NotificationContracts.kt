package com.personal.edgeagent.domain.tools

import com.personal.edgeagent.core.common.AppResult
import kotlinx.coroutines.flow.StateFlow

/** A notification as captured in memory. Never persisted; never logged (see Redactor). */
data class CapturedNotification(
    val key: String,
    val packageName: String,
    val appName: String,
    val title: String?,
    val text: String?,
    val postedAtMillis: Long,
    val category: String?,
    val actions: List<String>,
    val canReply: Boolean,
    /**
     * True when Android replaced the real title/text with its "sensitive content hidden" placeholder (Android 15+
     * does this for untrusted listeners unless the user allows RECEIVE_SENSITIVE_NOTIFICATIONS).
     */
    val contentHidden: Boolean = false,
)

/** Last notifications held in memory, newest last. */
interface NotificationSource {
    val notifications: StateFlow<List<CapturedNotification>>
}

/** Operations that need the live listener service. */
interface NotificationActions {
    suspend fun reply(key: String, text: String): AppResult<Unit>
    suspend fun dismiss(key: String): AppResult<Unit>
}

interface NotificationTools {
    /** Newest first, JSON. [packageFilter] limits to one app. */
    suspend fun listRecent(count: Int, packageFilter: String?): AppResult<String>

    /** Replying always needs explicit approval ([approved]). */
    suspend fun reply(key: String, replyText: String, approved: Boolean = false): AppResult<Unit>
    suspend fun dismiss(key: String): AppResult<Unit>
}

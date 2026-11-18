package com.personal.edgeagent.tools.notifications

import android.annotation.SuppressLint
import android.content.res.Resources

private const val FALLBACK_MESSAGE = "Sensitive notification content hidden"

/**
 * Detects the placeholder Android puts in a notification when it hides sensitive content from a listener that is
 * not allowed to see it (Android 15+, notifications such as message replies). The placeholder is localized, so the
 * text is read from the system's own resources and only falls back to English if it cannot be found.
 * When the content is hidden, agents must be told so instead of treating the placeholder as the message.
 */
class RedactionDetector(private val placeholder: String = systemPlaceholder()) {
    fun isRedacted(text: String?): Boolean = text != null && text == placeholder
}

// Looking up a non-public system string by name is the only way to get the localized placeholder.
@SuppressLint("DiscouragedApi")
private fun systemPlaceholder(): String {
    val system = Resources.getSystem()
    val id = system.getIdentifier("redacted_notification_message", "string", "android")
    return if (id != 0) system.getString(id) else FALLBACK_MESSAGE
}

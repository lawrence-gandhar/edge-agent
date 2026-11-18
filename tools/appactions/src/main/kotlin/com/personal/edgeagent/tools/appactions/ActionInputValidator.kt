package com.personal.edgeagent.tools.appactions

import com.personal.edgeagent.core.common.AppError

private const val MAX_HOUR = 23
private const val MAX_MINUTE = 59
private const val MAX_LABEL = 100
private const val MAX_MESSAGE = 1_000
private const val MAX_QUERY = 500
private const val MIN_PHONE_DIGITS = 3
private const val MAX_PHONE_DIGITS = 15

// Only phone characters: digits, one optional leading +, spaces, parentheses and dashes.
private val PHONE_CHARACTERS = Regex("^\\+?[0-9 ()\\-]+$")

/** Argument checks for the app actions. Each returns an [AppError] describing the problem, or null when valid. */
object ActionInputValidator {
    fun phoneNumber(value: String): AppError? {
        val trimmed = value.trim()
        val digits = trimmed.count { it.isDigit() }
        val valid = PHONE_CHARACTERS.matches(trimmed) && digits in MIN_PHONE_DIGITS..MAX_PHONE_DIGITS
        return if (valid) null else AppError.InvalidArgument("'$value' is not a valid phone number")
    }

    fun message(value: String): AppError? = when {
        value.isBlank() -> AppError.InvalidArgument("Message is empty")
        value.length > MAX_MESSAGE -> AppError.InvalidArgument("Message is longer than $MAX_MESSAGE characters")
        else -> null
    }

    fun alarm(hour: Int, minute: Int, label: String): AppError? = when {
        hour !in 0..MAX_HOUR -> AppError.InvalidArgument("Hour must be 0-$MAX_HOUR, got $hour")
        minute !in 0..MAX_MINUTE -> AppError.InvalidArgument("Minute must be 0-$MAX_MINUTE, got $minute")
        label.length > MAX_LABEL -> AppError.InvalidArgument("Alarm label is longer than $MAX_LABEL characters")
        else -> null
    }

    fun searchQuery(value: String): AppError? = when {
        value.isBlank() -> AppError.InvalidArgument("Search query is empty")
        value.length > MAX_QUERY -> AppError.InvalidArgument("Search query is longer than $MAX_QUERY characters")
        else -> null
    }
}

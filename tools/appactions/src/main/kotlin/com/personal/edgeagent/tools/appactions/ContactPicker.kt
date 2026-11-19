package com.personal.edgeagent.tools.appactions

import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.failure
import com.personal.edgeagent.domain.tools.ContactNumber

private const val MAX_LISTED = 5

/** Chooses the one number a spoken or typed name means. Pure, so every rule is a plain unit test. */
object ContactPicker {
    fun pick(wanted: String, found: List<ContactNumber>): AppResult<String> {
        val byName = found.groupBy { it.name.trim().lowercase() }
        val exact = byName.filterKeys { it == wanted.trim().lowercase() }
        val chosen = when {
            byName.isEmpty() -> null
            byName.size == 1 -> byName
            exact.size == 1 -> exact
            else -> emptyMap()
        }
        return when {
            byName.isEmpty() -> failure(AppError.Unavailable("No contact named '$wanted'"))
            chosen.isNullOrEmpty() -> failure(AppError.InvalidArgument(ambiguous(wanted, found)))
            else -> AppResult.Success(chosen.values.first().first().number)
        }
    }

    private fun ambiguous(wanted: String, found: List<ContactNumber>): String {
        val names = found.map { it.name }.distinct().take(MAX_LISTED).joinToString()
        return "'$wanted' matches several contacts ($names). Say the full name or use the number."
    }
}

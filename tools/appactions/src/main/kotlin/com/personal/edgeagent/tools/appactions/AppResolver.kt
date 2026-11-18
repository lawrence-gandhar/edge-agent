package com.personal.edgeagent.tools.appactions

import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.failure
import com.personal.edgeagent.domain.tools.LaunchableApp

private const val MAX_LISTED_CANDIDATES = 5

/**
 * Maps what the user or an agent typed to exactly one installed app: exact package, then exact name, then a
 * unique partial name. Several candidates are rejected (with the candidates listed) instead of guessing.
 */
class AppResolver {
    fun resolve(query: String, apps: List<LaunchableApp>): AppResult<LaunchableApp> {
        val wanted = query.trim()
        if (wanted.isEmpty()) return failure(AppError.InvalidArgument("App name or package is empty"))
        val hits = tiers(wanted).firstNotNullOfOrNull { matches -> matches(apps).takeIf { it.isNotEmpty() } }
        return when {
            hits == null -> failure(AppError.Unavailable("No installed app matches '$wanted'"))
            hits.size == 1 -> AppResult.Success(hits.single())
            else -> failure(AppError.InvalidArgument(ambiguityMessage(wanted, hits)))
        }
    }

    private fun tiers(wanted: String): List<(List<LaunchableApp>) -> List<LaunchableApp>> = listOf(
        { apps -> apps.filter { it.packageName.equals(wanted, ignoreCase = true) } },
        { apps -> apps.filter { it.label.equals(wanted, ignoreCase = true) } },
        { apps -> apps.filter { it.label.contains(wanted, ignoreCase = true) } },
    )

    private fun ambiguityMessage(wanted: String, hits: List<LaunchableApp>): String =
        "'$wanted' matches ${hits.size} apps (${hits.take(MAX_LISTED_CANDIDATES).joinToString { it.label }}). Be more specific."
}

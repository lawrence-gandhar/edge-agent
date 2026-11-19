package com.personal.edgeagent.tools.accessibility

import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.ConnectedService
import com.personal.edgeagent.core.common.andThen
import com.personal.edgeagent.core.common.failure
import com.personal.edgeagent.domain.tools.AccessibilityGateway
import com.personal.edgeagent.domain.tools.UiNode
import com.personal.edgeagent.domain.tools.UiSnapshot
import kotlinx.coroutines.delay

private const val MAX_LISTED_CANDIDATES = 5

// An approval is decided on this app's own screen; the target app comes back to the front a moment later.
private const val OWN_APP_WAIT_MILLIS = 8_000L
private const val OWN_APP_POLL_MILLIS = 500L

/** Shared plumbing for every accessibility tool: connection check, own-app guard, and unambiguous lookup. */
internal class ScreenTargets(
    private val connection: ConnectedService<AccessibilityGateway>,
    private val matcher: NodeMatcher,
    private val ownPackage: String,
) {
    suspend fun <T> withGateway(block: suspend (AccessibilityGateway) -> AppResult<T>): AppResult<T> {
        val gateway = connection.current
            ?: return failure(
                AppError.PermissionRequired("Accessibility service is not enabled. Turn it on in Settings."),
            )
        return block(gateway)
    }

    /** Never a snapshot of this app's own screen: waits a few seconds for another app to come forward, then refuses. */
    suspend fun snapshot(gateway: AccessibilityGateway): AppResult<UiSnapshot> {
        var waited = 0L
        while (true) {
            val result = gateway.snapshot()
            if (result !is AppResult.Success || result.value.packageName != ownPackage) return result
            if (waited >= OWN_APP_WAIT_MILLIS) {
                return failure(AppError.Blocked("Agents may not read or operate this app's own screens"))
            }
            delay(OWN_APP_POLL_MILLIS)
            waited += OWN_APP_POLL_MILLIS
        }
    }

    suspend fun find(
        gateway: AccessibilityGateway,
        query: String,
        first: Boolean = false,
        accept: (UiNode) -> Boolean,
    ): AppResult<UiNode> =
        snapshot(gateway).andThen { snapshot -> toNode(matcher.match(snapshot.nodes, query, accept), query, first) }

    private fun toNode(result: MatchResult, query: String, first: Boolean): AppResult<UiNode> = when (result) {
        is MatchResult.Unique -> AppResult.Success(result.node)
        is MatchResult.Ambiguous ->
            if (first) {
                AppResult.Success(result.candidates.first())
            } else {
                failure(AppError.InvalidArgument(ambiguityMessage(query, result.candidates)))
            }
        MatchResult.NotFound -> failure(AppError.Unavailable("No matching element for '$query'"))
    }

    private fun ambiguityMessage(query: String, candidates: List<UiNode>): String {
        val listed = candidates.take(MAX_LISTED_CANDIDATES).joinToString { "'${it.label}'" }
        return "'$query' is ambiguous: ${candidates.size} elements match ($listed). Be more specific."
    }
}

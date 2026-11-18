package com.personal.edgeagent.tools.accessibility

import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.ConnectedService
import com.personal.edgeagent.core.common.andThen
import com.personal.edgeagent.core.common.failure
import com.personal.edgeagent.domain.tools.AccessibilityGateway
import com.personal.edgeagent.domain.tools.UiNode
import com.personal.edgeagent.domain.tools.UiSnapshot

private const val MAX_LISTED_CANDIDATES = 5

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

    suspend fun snapshot(gateway: AccessibilityGateway): AppResult<UiSnapshot> =
        gateway.snapshot().andThen { snapshot ->
            if (snapshot.packageName == ownPackage) {
                failure(AppError.Blocked("Agents may not read or operate this app's own screens"))
            } else {
                AppResult.Success(snapshot)
            }
        }

    suspend fun find(gateway: AccessibilityGateway, query: String, accept: (UiNode) -> Boolean): AppResult<UiNode> =
        snapshot(gateway).andThen { snapshot -> toNode(matcher.match(snapshot.nodes, query, accept), query) }

    private fun toNode(result: MatchResult, query: String): AppResult<UiNode> = when (result) {
        is MatchResult.Unique -> AppResult.Success(result.node)
        is MatchResult.Ambiguous -> failure(AppError.InvalidArgument(ambiguityMessage(query, result.candidates)))
        MatchResult.NotFound -> failure(AppError.Unavailable("No matching element for '$query'"))
    }

    private fun ambiguityMessage(query: String, candidates: List<UiNode>): String {
        val listed = candidates.take(MAX_LISTED_CANDIDATES).joinToString { "'${it.label}'" }
        return "'$query' is ambiguous: ${candidates.size} elements match ($listed). Be more specific."
    }
}

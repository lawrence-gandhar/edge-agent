package com.personal.edgeagent.domain.tools

import com.personal.edgeagent.core.common.AppResult

data class UiBounds(val left: Int, val top: Int, val right: Int, val bottom: Int)

/**
 * One on-screen element. [clickable] is effective: true when the node or an ancestor accepts clicks, so a label
 * inside a clickable row can be targeted. [path] is the child-index route from the window root, used to re-find
 * the live node when acting on it.
 */
data class UiNode(
    val index: Int,
    val path: List<Int>,
    val className: String?,
    val resourceId: String?,
    val text: String?,
    val contentDescription: String?,
    val bounds: UiBounds,
    val clickable: Boolean,
    val editable: Boolean,
    val focused: Boolean,
    val enabled: Boolean,
    val scrollable: Boolean,
    val password: Boolean = false,
) {
    /** Resource id without its package/type prefix ("com.x:id/search" -> "search"). */
    val shortId: String? get() = resourceId?.substringAfterLast('/')

    /** Everything a human would read on the control; used for sensitivity checks. */
    val label: String get() = listOfNotNull(text, contentDescription, shortId).joinToString(" ")
}

data class UiSnapshot(val packageName: String, val nodes: List<UiNode>, val truncated: Boolean)

enum class GlobalAction {
    BACK, HOME, RECENTS, SCROLL_FORWARD, SCROLL_BACKWARD;

    companion object {
        /** Accepts "back", "BACK", "scroll forward", "SCROLL_FORWARD". */
        fun parse(name: String): GlobalAction? {
            val normalized = name.trim().uppercase().replace(' ', '_')
            return entries.firstOrNull { it.name == normalized }
        }
    }
}

/** The seam between tool logic and the Android accessibility service. */
interface AccessibilityGateway {
    suspend fun snapshot(): AppResult<UiSnapshot>
    suspend fun click(node: UiNode): AppResult<Unit>
    suspend fun setText(node: UiNode, text: String): AppResult<Unit>
    suspend fun perform(action: GlobalAction): AppResult<Unit>
}

/**
 * Accessibility automation as seen by the rest of the app. Results are rich ([AppResult]); the classes that
 * implement this also expose the spec's Boolean/String signatures as thin wrappers.
 * [approved] is set only after a human confirmed the action; sensitive targets are refused without it, and
 * critical (financial) ones are refused even with it.
 */
interface AccessibilityAutomation {
    suspend fun readScreen(): AppResult<String>
    /**
     * With [first] a query that matches several controls taps the first one instead of failing as ambiguous. [avoid]
     * names text a control must not contain (for example "Sponsored"), so an ad is never the one tapped. With
     * [wholeWord] only a control whose text or description has [query] as a whole word is considered.
     */
    suspend fun click(
        query: String,
        approved: Boolean = false,
        first: Boolean = false,
        avoid: String? = null,
        wholeWord: Boolean = false,
    ): AppResult<Unit>
    suspend fun typeText(query: String, text: String): AppResult<Unit>
    suspend fun globalAction(name: String): AppResult<Unit>
}

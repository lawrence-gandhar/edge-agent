package com.personal.edgeagent.tools.accessibility

import android.graphics.Rect
import android.os.Bundle
import android.view.accessibility.AccessibilityNodeInfo
import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.failure
import com.personal.edgeagent.domain.tools.UiNode

private const val STALE_TARGET = "The screen changed since the element was found; read the screen again"

/** Performs actions on live nodes. Every action re-finds and re-verifies its target first. */
class NodeActionPerformer {
    fun click(root: AccessibilityNodeInfo, target: UiNode): AppResult<Unit> =
        onLiveNode(root, target) { clickNearestClickable(it) }

    fun setText(root: AccessibilityNodeInfo, target: UiNode, text: String): AppResult<Unit> =
        onLiveNode(root, target) { node ->
            val arguments = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
            }
            outcome(node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments), "set text")
        }

    fun scroll(root: AccessibilityNodeInfo, forward: Boolean): AppResult<Unit> {
        val action = if (forward) {
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
        } else {
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        }
        val scrollable = largestScrollable(root, action)
            ?: return failure(AppError.Unavailable("Nothing on screen can scroll in that direction"))
        return scrollable.use { outcome(it.performAction(action), "scroll") }
    }

    private fun <T> onLiveNode(
        root: AccessibilityNodeInfo,
        target: UiNode,
        block: (AccessibilityNodeInfo) -> AppResult<T>,
    ): AppResult<T> {
        val live = resolve(root, target.path) ?: return failure(AppError.Unavailable(STALE_TARGET))
        return live.use { node ->
            if (matches(node, target)) block(node) else failure(AppError.Unavailable(STALE_TARGET))
        }
    }

    /** Follows [path] from [root]; the returned node is owned by the caller. */
    private fun resolve(root: AccessibilityNodeInfo, path: List<Int>): AccessibilityNodeInfo? {
        var current = root.copyRef()
        for (index in path) {
            val child = current.getChild(index)
            current.use { }
            current = child ?: return null
        }
        return current
    }

    private fun matches(node: AccessibilityNodeInfo, target: UiNode): Boolean =
        node.viewIdResourceName == target.resourceId &&
            node.text?.toString() == target.text &&
            node.className?.toString() == target.className

    /** Clicks the node, or its closest clickable ancestor (a label inside a clickable row). */
    private fun clickNearestClickable(node: AccessibilityNodeInfo): AppResult<Unit> {
        var candidate: AccessibilityNodeInfo? = node.copyRef()
        while (candidate != null) {
            val current = candidate
            if (current.isClickable) {
                return current.use { outcome(it.performAction(AccessibilityNodeInfo.ACTION_CLICK), "click") }
            }
            candidate = current.parent
            current.use { }
        }
        return failure(AppError.Unavailable("No clickable element found"))
    }

    /**
     * Screens can hold several scrollables (a tab strip above a list). The main content is the biggest one that can
     * currently move in the requested direction (a list at its top no longer offers "scroll backward").
     */
    private fun largestScrollable(root: AccessibilityNodeInfo, action: Int): AccessibilityNodeInfo? {
        val candidates = mutableListOf<AccessibilityNodeInfo>()
        collectScrollables(root, action, candidates)
        val best = candidates.maxByOrNull(::areaOf)
        candidates.filter { it !== best }.forEach { it.use { } }
        return best
    }

    private fun collectScrollables(node: AccessibilityNodeInfo, action: Int, into: MutableList<AccessibilityNodeInfo>) {
        if (node.isScrollable && node.actionList.any { it.id == action }) into += node.copyRef()
        for (index in 0 until node.childCount) {
            node.getChild(index)?.use { collectScrollables(it, action, into) }
        }
    }

    private fun areaOf(node: AccessibilityNodeInfo): Int {
        val bounds = Rect().also { node.getBoundsInScreen(it) }
        return bounds.width() * bounds.height()
    }
}

internal fun outcome(done: Boolean, what: String): AppResult<Unit> =
    if (done) AppResult.Success(Unit) else failure(AppError.Unavailable("Android did not perform the $what action"))

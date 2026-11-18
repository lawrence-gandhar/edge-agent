package com.personal.edgeagent.tools.accessibility

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import com.personal.edgeagent.domain.tools.UiBounds
import com.personal.edgeagent.domain.tools.UiNode
import com.personal.edgeagent.domain.tools.UiSnapshot

data class ReadLimits(val maxDepth: Int = DEFAULT_MAX_DEPTH, val maxNodes: Int = DEFAULT_MAX_NODES) {
    companion object {
        const val DEFAULT_MAX_DEPTH = 25
        const val DEFAULT_MAX_NODES = 300
    }
}

/** Converts a live window tree into plain [UiNode] data, within depth and node limits. */
class AccessibilityTreeReader(private val limits: ReadLimits = ReadLimits()) {
    fun read(root: AccessibilityNodeInfo): UiSnapshot {
        val walk = TreeWalk(limits)
        walk.visit(root, path = emptyList(), depth = 0, ancestorClickable = false)
        return UiSnapshot(root.packageName?.toString().orEmpty(), walk.nodes, walk.truncated)
    }
}

private class TreeWalk(private val limits: ReadLimits) {
    val nodes = mutableListOf<UiNode>()
    var truncated = false
        private set

    fun visit(node: AccessibilityNodeInfo, path: List<Int>, depth: Int, ancestorClickable: Boolean) {
        val clickable = ancestorClickable || node.isClickable
        if (isWorthReporting(node)) nodes += node.toUiNode(nodes.size, path, clickable)
        visitChildren(node, path, depth, clickable)
    }

    private fun visitChildren(node: AccessibilityNodeInfo, path: List<Int>, depth: Int, clickable: Boolean) {
        when {
            node.childCount == 0 -> Unit
            depth >= limits.maxDepth -> truncated = true
            else -> visitEachChild(node, path, depth, clickable)
        }
    }

    private fun visitEachChild(node: AccessibilityNodeInfo, path: List<Int>, depth: Int, clickable: Boolean) {
        for (index in 0 until node.childCount) {
            if (nodes.size >= limits.maxNodes) {
                truncated = true
                break
            }
            // Each child reference is released as soon as it has been read.
            node.getChild(index)?.use { visit(it, path + index, depth + 1, clickable) }
        }
    }

    // Pure layout containers add noise; keep nodes that say something or can be acted on.
    private fun isWorthReporting(node: AccessibilityNodeInfo): Boolean =
        !node.text.isNullOrBlank() || !node.contentDescription.isNullOrBlank() || node.viewIdResourceName != null ||
            node.isClickable || node.isEditable || node.isScrollable
}

private fun AccessibilityNodeInfo.toUiNode(index: Int, path: List<Int>, clickable: Boolean): UiNode {
    val rect = Rect().also { getBoundsInScreen(it) }
    return UiNode(
        index = index,
        path = path,
        className = className?.toString(),
        resourceId = viewIdResourceName,
        text = text?.toString(),
        contentDescription = contentDescription?.toString(),
        bounds = UiBounds(rect.left, rect.top, rect.right, rect.bottom),
        clickable = clickable,
        editable = isEditable,
        focused = isFocused,
        enabled = isEnabled,
        scrollable = isScrollable,
        password = isPassword,
    )
}

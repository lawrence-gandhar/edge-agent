package com.personal.edgeagent.tools.accessibility

import android.view.accessibility.AccessibilityNodeInfo

/**
 * The single place that releases [AccessibilityNodeInfo] references. Before Android 13 every node obtained from
 * the framework must be recycled or the pool leaks; on newer versions recycle() is a harmless no-op.
 */
@Suppress("DEPRECATION")
internal inline fun <T> AccessibilityNodeInfo.use(block: (AccessibilityNodeInfo) -> T): T =
    try {
        block(this)
    } finally {
        recycle()
    }

/** An independent copy that the caller owns (and must release with [use]). */
@Suppress("DEPRECATION")
internal fun AccessibilityNodeInfo.copyRef(): AccessibilityNodeInfo = AccessibilityNodeInfo.obtain(this)

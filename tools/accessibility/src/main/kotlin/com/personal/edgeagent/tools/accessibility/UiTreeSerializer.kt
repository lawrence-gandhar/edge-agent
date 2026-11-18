package com.personal.edgeagent.tools.accessibility

import com.personal.edgeagent.domain.tools.UiBounds
import com.personal.edgeagent.domain.tools.UiNode
import com.personal.edgeagent.domain.tools.UiSnapshot
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

private const val MAX_TEXT_LENGTH = 120
private const val PASSWORD_MASK = "•"

/**
 * Token-efficient JSON for a screen: short keys, simple class names, packed flags, and only the nodes that carry
 * text or can be acted on. Password fields are masked.
 *
 * Keys: pkg, n[] {i index, c class, id, t text, d description, b [l,t,r,b], f flags}, trunc (when limits cut the tree).
 * Flags: c clickable, e enabled, d editable, f focused, s scrollable.
 */
object UiTreeSerializer {
    fun serialize(snapshot: UiSnapshot): String = buildJsonObject {
        put("pkg", snapshot.packageName)
        put("n", JsonArray(snapshot.nodes.map(::nodeJson)))
        if (snapshot.truncated) put("trunc", true)
    }.toString()

    private fun nodeJson(node: UiNode): JsonObject = buildJsonObject {
        put("i", node.index)
        node.className?.substringAfterLast('.')?.let { put("c", it) }
        node.shortId?.let { put("id", it) }
        visibleText(node)?.let { put("t", it) }
        node.contentDescription?.takeIf { it.isNotBlank() }?.let { put("d", it.take(MAX_TEXT_LENGTH)) }
        put("b", boundsJson(node.bounds))
        flags(node).takeIf { it.isNotEmpty() }?.let { put("f", it) }
    }

    private fun boundsJson(bounds: UiBounds): JsonArray =
        JsonArray(listOf(bounds.left, bounds.top, bounds.right, bounds.bottom).map(::JsonPrimitive))

    private fun visibleText(node: UiNode): String? =
        if (node.password) PASSWORD_MASK else node.text?.takeIf { it.isNotBlank() }?.take(MAX_TEXT_LENGTH)

    private fun flags(node: UiNode): String = buildString {
        if (node.clickable) append('c')
        if (node.enabled) append('e')
        if (node.editable) append('d')
        if (node.focused) append('f')
        if (node.scrollable) append('s')
    }
}

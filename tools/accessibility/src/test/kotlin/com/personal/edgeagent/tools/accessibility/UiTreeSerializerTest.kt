package com.personal.edgeagent.tools.accessibility

import com.personal.edgeagent.core.common.AppJson
import com.personal.edgeagent.core.testing.aNode
import com.personal.edgeagent.core.testing.aSnapshot
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UiTreeSerializerTest {
    private fun parse(json: String): JsonObject = AppJson.instance.parseToJsonElement(json).jsonObject

    private fun nodes(json: String): JsonArray = parse(json).getValue("n").jsonArray

    @Test
    fun emitsPackageAndCompactNodeFields() {
        val node = aNode(
            index = 3, text = "Search", id = "com.settings:id/search", desc = "Search settings",
            className = "android.widget.Button", clickable = true,
        )
        val json = parse(UiTreeSerializer.serialize(aSnapshot(node, pkg = "com.android.settings")))
        assertEquals("com.android.settings", json.getValue("pkg").jsonPrimitive.content)
        val first = nodes(json.toString()).first().jsonObject
        assertEquals(3, first.getValue("i").jsonPrimitive.int)
        assertEquals("Button", first.getValue("c").jsonPrimitive.content)
        assertEquals("search", first.getValue("id").jsonPrimitive.content)
        assertEquals("Search", first.getValue("t").jsonPrimitive.content)
        assertEquals("Search settings", first.getValue("d").jsonPrimitive.content)
        assertEquals("ce", first.getValue("f").jsonPrimitive.content)
        assertEquals(4, first.getValue("b").jsonArray.size)
    }

    @Test
    fun flagsPackAllStates() {
        val node = aNode(clickable = true, editable = true, scrollable = true).copy(focused = true)
        val first = nodes(UiTreeSerializer.serialize(aSnapshot(node))).first().jsonObject
        val flags = first.getValue("f").jsonPrimitive.content
        assertEquals("cedfs", flags)
    }

    @Test
    fun omitsEmptyOptionalFields() {
        val bare = aNode(text = null, id = null, desc = null, className = null, enabled = false)
        val first = nodes(UiTreeSerializer.serialize(aSnapshot(bare))).first().jsonObject
        listOf("c", "id", "t", "d", "f").forEach { assertNull("key $it", first[it]) }
    }

    @Test
    fun passwordTextIsMaskedAndNeverLeaks() {
        val secret = aNode(text = "hunter2", password = true, editable = true)
        val output = UiTreeSerializer.serialize(aSnapshot(secret))
        assertFalse(output.contains("hunter2"))
        assertEquals("•", nodes(output).first().jsonObject.getValue("t").jsonPrimitive.content)
    }

    @Test
    fun longTextIsTruncatedTo120Characters() {
        val output = UiTreeSerializer.serialize(aSnapshot(aNode(text = "x".repeat(500))))
        assertEquals(120, nodes(output).first().jsonObject.getValue("t").jsonPrimitive.content.length)
    }

    @Test
    fun truncationFlagIsReportedOnlyWhenSet() {
        val truncated = parse(UiTreeSerializer.serialize(aSnapshot(truncated = true)))
        assertTrue(truncated.getValue("trunc").jsonPrimitive.boolean)
        assertNull(parse(UiTreeSerializer.serialize(aSnapshot()))["trunc"])
    }

    @Test
    fun outputIsCompactJsonWithoutPrettyPrinting() {
        val output = UiTreeSerializer.serialize(aSnapshot(aNode(text = "A")))
        assertFalse(output.contains("\n"))
        assertFalse(output.contains(": "))
    }
}

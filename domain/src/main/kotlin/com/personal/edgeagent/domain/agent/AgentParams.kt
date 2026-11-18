package com.personal.edgeagent.domain.agent

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/** Reads a node parameter as text, or [default]. One reader for scripted and real agents alike. */
fun JsonObject.text(name: String, default: String): String = this[name]?.jsonPrimitive?.content ?: default

fun JsonObject.textOrNull(name: String): String? = this[name]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }

fun JsonObject.number(name: String, default: Long): Long = this[name]?.jsonPrimitive?.longOrNull ?: default

fun JsonObject.flag(name: String, default: Boolean): Boolean = this[name]?.jsonPrimitive?.booleanOrNull ?: default

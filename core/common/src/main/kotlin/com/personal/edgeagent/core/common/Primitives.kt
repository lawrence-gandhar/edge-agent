package com.personal.edgeagent.core.common

import kotlinx.serialization.json.Json
import java.time.Instant
import java.util.UUID

/** Injectable clock so tests control expiry, timeouts and timestamps. */
interface TimeProvider {
    fun now(): Instant
}

object SystemTimeProvider : TimeProvider {
    override fun now(): Instant = Instant.now()
}

/** Injectable identifier source. */
interface IdGenerator {
    fun newId(): String
}

object UuidIdGenerator : IdGenerator {
    override fun newId(): String = UUID.randomUUID().toString()
}

/** The one JSON configuration used across the app. */
object AppJson {
    val instance: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }
}

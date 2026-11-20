package com.personal.edgeagent.domain.telecom

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put

/**
 * One text form for a transcript: it is what the database seals and what the training export writes, one JSON
 * object per line (JSONL). One codec, so the two can never disagree.
 */
object TranscriptJson {
    fun encode(transcript: CallTranscript): String = buildJsonObject {
        put("call", transcript.id)
        put("number", transcript.number)
        put("startedAt", transcript.startedAtMillis)
        put("turns", JsonArray(transcript.turns.map(::turnToJson)))
    }.toString()

    fun decode(text: String): CallTranscript? = runCatching {
        val root = Json.parseToJsonElement(text).jsonObject
        CallTranscript(
            id = root.getValue("call").jsonPrimitive.content,
            number = root.getValue("number").jsonPrimitive.content,
            startedAtMillis = root.getValue("startedAt").jsonPrimitive.long,
            turns = root.getValue("turns").jsonArray.map { turnFromJson(it.jsonObject) },
        )
    }.getOrNull()

    /** The training export: one transcript per line. */
    fun exportJsonl(transcripts: List<CallTranscript>): String = transcripts.joinToString("\n") { encode(it) }

    private fun turnToJson(turn: TranscriptTurn): JsonObject = buildJsonObject {
        put("speaker", turn.speaker.name.lowercase())
        put("text", JsonPrimitive(turn.text))
        put("at", turn.atMillis)
    }

    private fun turnFromJson(json: JsonObject) = TranscriptTurn(
        speaker = TurnSpeaker.valueOf(json.getValue("speaker").jsonPrimitive.content.uppercase()),
        text = json["text"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        atMillis = json.getValue("at").jsonPrimitive.long,
    )
}

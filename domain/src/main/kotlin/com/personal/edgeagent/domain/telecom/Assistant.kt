package com.personal.edgeagent.domain.telecom

import com.personal.edgeagent.core.common.AppResult
import kotlinx.coroutines.flow.Flow

/** A saved thing the assistant says on a call. [text] is read as written; with [useModel] the model words replies. */
data class CallScript(
    val id: String,
    val name: String,
    val text: String,
    val useModel: Boolean = false,
    val prompt: String = "",
)

/**
 * What to say: a saved script by name, or free words. At most one is set; neither means "just answer".
 * With [endCallAfter] the call is hung up once the words are said and the other side has had a chance to reply.
 */
data class SayRequest(val scriptName: String? = null, val text: String? = null, val endCallAfter: Boolean = true) {
    val isEmpty: Boolean get() = scriptName.isNullOrBlank() && text.isNullOrBlank()
}

interface ScriptStore {
    val scripts: Flow<List<CallScript>>

    suspend fun findByName(name: String): CallScript?
    suspend fun save(script: CallScript)
    suspend fun delete(id: String)

    /** Adds "Busy" and "Call you later" when the person has no scripts yet. Never overwrites. */
    suspend fun seedDefaults()
}

enum class TurnSpeaker { ASSISTANT, OTHER }

data class TranscriptTurn(val speaker: TurnSpeaker, val text: String, val atMillis: Long)

/** The words of one call, text only: audio is never stored (ADR-056). */
data class CallTranscript(
    val id: String,
    val number: String,
    val startedAtMillis: Long,
    val turns: List<TranscriptTurn>,
)

interface TranscriptStore {
    val transcripts: Flow<List<CallTranscript>>

    suspend fun save(transcript: CallTranscript)
    suspend fun delete(id: String)
    suspend fun deleteAll()
}

/**
 * Speaks for the person on a call (speakerphone bridge, ADR-056). Used only after a typed, spoken or tapped request.
 */
interface CallAssistant {
    /**
     * Starts [request] on [callId]. With a null [callId] it waits for the next outgoing call to connect.
     * Fails at once when the named script does not exist, so nothing is dialled for a script that is missing.
     */
    suspend fun assist(callId: String?, request: SayRequest): AppResult<Unit>

    /** Cancels a waiting request and ends the session on a running call. */
    fun stop()
}

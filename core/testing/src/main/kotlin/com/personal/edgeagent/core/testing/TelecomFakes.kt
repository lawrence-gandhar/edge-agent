package com.personal.edgeagent.core.testing

import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.failure
import com.personal.edgeagent.domain.telecom.CallAssistant
import com.personal.edgeagent.domain.telecom.CallController
import com.personal.edgeagent.domain.telecom.CallInfo
import com.personal.edgeagent.domain.telecom.CallPlacer
import com.personal.edgeagent.domain.telecom.CallScript
import com.personal.edgeagent.domain.telecom.CallState
import com.personal.edgeagent.domain.telecom.DialerRole
import com.personal.edgeagent.domain.telecom.CallTranscript
import com.personal.edgeagent.domain.telecom.SayRequest
import com.personal.edgeagent.domain.telecom.ScriptStore
import com.personal.edgeagent.domain.telecom.TranscriptStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

/** Calls the test sets by hand; every command is logged in [log] and changes the state the way Telecom would. */
class FakeCallController(initial: List<CallInfo> = emptyList()) : CallController {
    private val state = MutableStateFlow(initial)
    val log = mutableListOf<String>()

    override val calls: StateFlow<List<CallInfo>> get() = state

    fun setCalls(calls: List<CallInfo>) {
        state.value = calls
    }

    private fun change(id: String, event: String, update: (CallInfo) -> CallInfo): AppResult<Unit> {
        log += "$event:$id"
        if (state.value.none { it.id == id }) return failure(AppError.Unavailable("no such call"))
        state.update { calls -> calls.map { if (it.id == id) update(it) else it } }
        return AppResult.Success(Unit)
    }

    override fun answer(id: String) = change(id, "answer") { it.copy(state = CallState.ACTIVE) }
    override fun reject(id: String) = change(id, "reject") { it.copy(state = CallState.DISCONNECTED) }
    override fun hangUp(id: String) = change(id, "hangUp") { it.copy(state = CallState.DISCONNECTED) }
    override fun hold(id: String, on: Boolean) =
        change(id, "hold:$on") { it.copy(state = if (on) CallState.HOLDING else CallState.ACTIVE) }

    override fun setMuted(on: Boolean): AppResult<Unit> = AppResult.Success(Unit).also { log += "mute:$on" }
    override fun setSpeaker(on: Boolean): AppResult<Unit> = AppResult.Success(Unit).also { log += "speaker:$on" }
}

class FakeCallPlacer(var result: AppResult<Unit> = AppResult.Success(Unit)) : CallPlacer {
    val placed = mutableListOf<String>()
    override fun place(number: String): AppResult<Unit> = result.also { placed += number }
}

/** Records what it was asked to say; [result] lets a test make it refuse (a missing script). */
class FakeCallAssistant(var result: AppResult<Unit> = AppResult.Success(Unit)) : CallAssistant {
    val requests = mutableListOf<Pair<String?, SayRequest>>()
    var stopped = 0
        private set

    override suspend fun assist(callId: String?, request: SayRequest): AppResult<Unit> =
        result.also { requests += callId to request }

    override fun stop() {
        stopped++
    }
}

class FakeScriptStore(initial: List<CallScript> = emptyList()) : ScriptStore {
    private val state = MutableStateFlow(initial)
    override val scripts: Flow<List<CallScript>> get() = state

    override suspend fun findByName(name: String): CallScript? =
        state.value.firstOrNull { it.name.equals(name.trim(), ignoreCase = true) }

    override suspend fun save(script: CallScript) =
        state.update { all -> all.filterNot { it.id == script.id } + script }

    override suspend fun delete(id: String) = state.update { all -> all.filterNot { it.id == id } }

    override suspend fun seedDefaults() =
        state.update { it.ifEmpty { listOf(CallScript("busy", "Busy", "I am busy.")) } }
}

class FakeTranscriptStore : TranscriptStore {
    private val state = MutableStateFlow<List<CallTranscript>>(emptyList())
    override val transcripts: Flow<List<CallTranscript>> get() = state.map { it }

    override suspend fun save(transcript: CallTranscript) =
        state.update { all -> all.filterNot { it.id == transcript.id } + transcript }

    override suspend fun delete(id: String) = state.update { all -> all.filterNot { it.id == id } }
    override suspend fun deleteAll() {
        state.value = emptyList()
    }
}

class FakeDialerRole(var available: Boolean = true, var held: Boolean = false) : DialerRole {
    var requests = 0
        private set

    override fun isAvailable() = available
    override fun isHeld() = held
    override fun request(): AppResult<Unit> = AppResult.Success(Unit).also { requests++ }
}

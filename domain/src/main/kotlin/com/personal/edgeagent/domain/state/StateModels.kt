package com.personal.edgeagent.domain.state

import com.personal.edgeagent.core.common.AppResult
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.JsonElement

/**
 * Where a piece of shared state lives. An agent is handed access to exactly one scope, so one plan can never read or
 * write another plan's state.
 */
sealed interface StateScope {
    /** The stable text stored in the database. */
    val id: String

    data class Plan(val planId: String) : StateScope {
        override val id: String get() = "plan:$planId"
    }

    data class Workflow(val workflowId: String) : StateScope {
        override val id: String get() = "workflow:$workflowId"
    }

    data object Global : StateScope {
        override val id: String get() = "global"
    }
}

/** One value with its version. Values are immutable JSON, so nothing mutable is ever shared between agents. */
data class StateEntry(
    val scope: StateScope,
    val key: String,
    val value: JsonElement,
    val version: Long,
    val updatedBy: String,
    val updatedAtMillis: Long,
)

sealed interface CasResult {
    data class Ok(val entry: StateEntry) : CasResult

    /** Someone else changed the entry first; [current] is what is stored now (null if it does not exist). */
    data class Conflict(val current: StateEntry?) : CasResult
}

/** What an agent may touch. Writing [Global] state needs [globalWrite]; reading it never does. */
data class StateAccessGrant(val scope: StateScope, val agentId: String, val globalWrite: Boolean = false)

/**
 * What an agent receives. Versions start at 1; `expectedVersion = 0` means "must not exist yet". [update] is the only
 * retry loop in the code base: it re-reads on conflict and gives up after a bounded number of attempts.
 */
interface SharedStateAccess {
    val scope: StateScope

    suspend fun read(key: String): AppResult<StateEntry?>
    suspend fun compareAndSet(key: String, expectedVersion: Long, value: JsonElement): AppResult<CasResult>
    suspend fun update(key: String, transform: (JsonElement?) -> JsonElement): AppResult<StateEntry>

    /** Global state is readable by everyone... */
    suspend fun readGlobal(key: String): AppResult<StateEntry?>

    /** ...and writable only with the `globalWrite` grant; otherwise this is refused. */
    suspend fun updateGlobal(key: String, transform: (JsonElement?) -> JsonElement): AppResult<StateEntry>
}

/** The in-memory view the UI observes. It is rebuilt from the database after a process restart. */
data class LiveState(
    val entries: Map<String, StateEntry> = emptyMap(),
    val tasksByStatus: Map<TaskStatus, Int> = emptyMap(),
) {
    fun entry(scope: StateScope, key: String): StateEntry? = entries[liveKey(scope, key)]

    companion object {
        fun liveKey(scope: StateScope, key: String): String = "${scope.id}/$key"
    }
}

interface LiveStateSource {
    val live: StateFlow<LiveState>

    /** Replaces the live view with what is persisted. Called at start-up, so nothing depends on process lifetime. */
    suspend fun rebuildFromPersistence()
}

/** Outcome of the State Lab simulation: simulated agents increment one counter at the same time. */
data class StateLabReport(
    val writers: Int,
    val incrementsEach: Int,
    val expected: Long,
    val actual: Long,
    val succeeded: Int,
    val gaveUp: Int,
    val conflicts: Int,
    val durationMillis: Long,
) {
    /** Every successful update is in the final value and nothing else is: no lost or invented update. */
    val consistent: Boolean get() = actual == succeeded.toLong()
}

/** Runs the simulation. The implementation lives with the state manager; the screen only sees this. */
interface StateLab {
    suspend fun run(writers: Int, incrementsEach: Int): AppResult<StateLabReport>
}

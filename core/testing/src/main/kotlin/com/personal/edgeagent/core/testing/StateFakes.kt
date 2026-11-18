package com.personal.edgeagent.core.testing

import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.failure
import com.personal.edgeagent.domain.state.AgentArtifact
import com.personal.edgeagent.domain.state.AgentTask
import com.personal.edgeagent.domain.state.ArtifactStore
import com.personal.edgeagent.domain.state.CasResult
import com.personal.edgeagent.domain.state.DomainEvent
import com.personal.edgeagent.domain.state.EventStore
import com.personal.edgeagent.domain.state.LiveState
import com.personal.edgeagent.domain.state.LiveStateSource
import com.personal.edgeagent.domain.state.StateLab
import com.personal.edgeagent.domain.state.StateLabReport
import com.personal.edgeagent.domain.state.SharedStateStore
import com.personal.edgeagent.domain.state.StateEntry
import com.personal.edgeagent.domain.state.StateScope
import com.personal.edgeagent.domain.state.StoredEvent
import com.personal.edgeagent.domain.state.TaskStatus
import com.personal.edgeagent.domain.state.TaskStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonElement

/**
 * In-memory twin of the Room shared-state store with the same compare-and-set rules: the mutex makes each step atomic,
 * so two writers can never both win a version.
 */
class InMemorySharedStateStore : SharedStateStore {
    private val rows = mutableMapOf<String, StateEntry>()
    private val lock = Mutex()

    /** When set, the next write fails after nothing was stored, to prove that no one sees uncommitted state. */
    var failNextWrite: Boolean = false

    override suspend fun read(scope: StateScope, key: String): AppResult<StateEntry?> =
        lock.withLock { AppResult.Success(rows[slot(scope, key)]) }

    override suspend fun compareAndSet(
        scope: StateScope,
        key: String,
        expectedVersion: Long,
        value: JsonElement,
        updatedBy: String,
        nowMillis: Long,
    ): AppResult<CasResult> = lock.withLock {
        if (failNextWrite) {
            failNextWrite = false
            return@withLock failure(AppError.Unavailable("disk full"))
        }
        val current = rows[slot(scope, key)]
        if ((current?.version ?: 0L) != expectedVersion) return@withLock AppResult.Success(CasResult.Conflict(current))
        val next = StateEntry(scope, key, value, expectedVersion + 1, updatedBy, nowMillis)
        rows[slot(scope, key)] = next
        AppResult.Success(CasResult.Ok(next))
    }

    override suspend fun all(): AppResult<List<StateEntry>> = lock.withLock { AppResult.Success(rows.values.toList()) }

    private fun slot(scope: StateScope, key: String) = "${scope.id}/$key"
}

class InMemoryTaskStore : TaskStore {
    private val tasks = MutableStateFlow<Map<String, AgentTask>>(emptyMap())

    override suspend fun upsert(task: AgentTask): AppResult<Unit> {
        tasks.value += task.id to task
        return AppResult.Success(Unit)
    }

    override suspend fun find(id: String): AppResult<AgentTask?> = AppResult.Success(tasks.value[id])

    override suspend fun byPlan(planId: String): AppResult<List<AgentTask>> =
        AppResult.Success(tasks.value.values.filter { it.planId == planId })

    override suspend fun byStatus(status: TaskStatus): AppResult<List<AgentTask>> =
        AppResult.Success(tasks.value.values.filter { it.status == status })

    override suspend fun countsByStatus(): Map<TaskStatus, Int> =
        tasks.value.values.groupingBy { it.status }.eachCount()

    override suspend fun delete(id: String) {
        tasks.value -= id
    }

    fun exists(id: String): Boolean = id in tasks.value
}

class InMemoryArtifactStore(private val tasks: InMemoryTaskStore) : ArtifactStore {
    private val items = mutableListOf<AgentArtifact>()

    override suspend fun insert(artifact: AgentArtifact): AppResult<Unit> {
        if (!tasks.exists(artifact.taskId)) return failure(AppError.InvalidArgument("Unknown task ${artifact.taskId}"))
        items += artifact
        return AppResult.Success(Unit)
    }

    override suspend fun byTask(taskId: String): AppResult<List<AgentArtifact>> =
        AppResult.Success(items.filter { it.taskId == taskId })

    /** Test helper: forget every stored output, as if the rows were lost. */
    fun clear() = items.clear()
}

class InMemoryEventStore : EventStore {
    private val rows = MutableStateFlow<List<StoredEvent>>(emptyList())
    private val lock = Mutex()

    override suspend fun append(event: DomainEvent, atMillis: Long): StoredEvent = lock.withLock {
        StoredEvent(rows.value.size + 1L, atMillis, event).also { rows.value += it }
    }

    override suspend fun recent(limit: Int): List<StoredEvent> = rows.value.asReversed().take(limit)

    override fun observeRecent(limit: Int): Flow<List<StoredEvent>> = rows.map { it.asReversed().take(limit) }
}

class FakeLiveStateSource(initial: LiveState = LiveState()) : LiveStateSource {
    private val state = MutableStateFlow(initial)
    var rebuilds = 0
        private set

    override val live: StateFlow<LiveState> get() = state

    override suspend fun rebuildFromPersistence() {
        rebuilds++
    }

    fun set(value: LiveState) {
        state.value = value
    }
}

class FakeStateLab(
    var result: AppResult<StateLabReport> = AppResult.Failure(AppError.Unavailable("not set")),
) : StateLab {
    val runs = mutableListOf<Pair<Int, Int>>()

    override suspend fun run(writers: Int, incrementsEach: Int): AppResult<StateLabReport> {
        runs += writers to incrementsEach
        return result
    }
}

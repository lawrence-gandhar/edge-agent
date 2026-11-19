package com.personal.edgeagent.core.testing

import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.security.AesGcmFieldCipher
import com.personal.edgeagent.core.security.FieldCipher
import com.personal.edgeagent.domain.security.ApprovalAnnouncer
import com.personal.edgeagent.domain.security.ApprovalDecision
import com.personal.edgeagent.domain.security.ApprovalDraft
import com.personal.edgeagent.domain.security.ApprovalId
import com.personal.edgeagent.domain.security.ApprovalRequest
import com.personal.edgeagent.domain.security.ApprovalRequester
import com.personal.edgeagent.domain.security.ApprovalResolver
import com.personal.edgeagent.domain.security.ApprovalStatus
import com.personal.edgeagent.domain.security.ApprovalStore
import com.personal.edgeagent.domain.security.AuditEntry
import com.personal.edgeagent.domain.security.AuditHistory
import com.personal.edgeagent.domain.security.AuditStore
import com.personal.edgeagent.domain.security.JournalCall
import com.personal.edgeagent.domain.security.JournalStatus
import com.personal.edgeagent.domain.security.RiskLevel
import com.personal.edgeagent.domain.security.StandingApprovals
import com.personal.edgeagent.domain.security.StoredApproval
import com.personal.edgeagent.domain.security.ToolJournal
import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.domain.tools.ToolCall
import com.personal.edgeagent.domain.tools.ToolInvoker
import com.personal.edgeagent.domain.tools.ToolResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonNull
import javax.crypto.spec.SecretKeySpec

/** Real AES-GCM with a fixed key: tests exercise the production cipher, not a stand-in. */
fun testFieldCipher(): FieldCipher = AesGcmFieldCipher { SecretKeySpec(ByteArray(KEY_BYTES) { it.toByte() }, "AES") }

private const val KEY_BYTES = 32

/**
 * In-memory [ApprovalStore] with the same compare-and-set rules as the Room implementation: the mutex makes each
 * state change atomic, so concurrent callers cannot both win.
 */
class InMemoryApprovalStore : ApprovalStore {
    private val rows = MutableStateFlow<List<StoredApproval>>(emptyList())
    private val lock = Mutex()

    val all: List<StoredApproval> get() = rows.value

    override suspend fun insert(approval: StoredApproval) = lock.withLock { rows.value += approval }

    override suspend fun findPending(taskId: String, agentId: String, argsDigest: String, nowMillis: Long) =
        rows.value.firstOrNull {
            it.taskId == taskId && it.agentId == agentId && it.argsDigest == argsDigest &&
                it.status == ApprovalStatus.PENDING.name && it.expiresAtMillis > nowMillis
        }

    override suspend fun resolve(id: String, nonce: String, newStatus: ApprovalStatus, nowMillis: Long): Boolean =
        change({ it.id == id && it.nonce == nonce && it.status == ApprovalStatus.PENDING.name && it.live(nowMillis) }) {
            it.copy(status = newStatus.name)
        } == 1

    override suspend fun consume(id: String, toolName: String, argsDigest: String, nowMillis: Long): Boolean =
        change({
            it.id == id && it.toolName == toolName && it.argsDigest == argsDigest &&
                it.status == ApprovalStatus.APPROVED.name && it.live(nowMillis)
        }) { it.copy(status = ApprovalStatus.CONSUMED.name) } == 1

    override suspend fun expireDue(nowMillis: Long): Int =
        change({ it.status in OPEN && !it.live(nowMillis) }) { it.copy(status = ApprovalStatus.EXPIRED.name) }

    override suspend fun expireAllPending(): Int =
        change({ it.status in OPEN }) { it.copy(status = ApprovalStatus.EXPIRED.name) }

    override fun observe(statuses: Set<ApprovalStatus>, limit: Int): Flow<List<StoredApproval>> =
        rows.map { list ->
            list.filter { ApprovalStatus.valueOf(it.status) in statuses }.sortedByDescending { it.createdAtMillis }
                .take(limit)
        }

    override fun observeStatus(id: String): Flow<ApprovalStatus?> =
        rows.map { list -> list.firstOrNull { it.id == id }?.let { ApprovalStatus.valueOf(it.status) } }

    private suspend fun change(match: (StoredApproval) -> Boolean, update: (StoredApproval) -> StoredApproval): Int =
        lock.withLock {
            var changed = 0
            rows.value = rows.value.map { row ->
                if (match(row)) update(row).also { changed++ } else row
            }
            changed
        }

    private fun StoredApproval.live(nowMillis: Long) = expiresAtMillis > nowMillis

    private companion object {
        val OPEN = setOf(ApprovalStatus.PENDING.name, ApprovalStatus.APPROVED.name)
    }
}

class InMemoryAuditStore : AuditStore, AuditHistory {
    private val rows = MutableStateFlow<List<AuditEntry>>(emptyList())
    val entries: List<AuditEntry> get() = rows.value

    override suspend fun append(entry: AuditEntry) {
        rows.value += entry.copy(id = rows.value.size + 1L)
    }

    override fun observeRecent(limit: Int): Flow<List<AuditEntry>> = rows.map { it.asReversed().take(limit) }
}

class InMemoryToolJournal : ToolJournal {
    private data class Row(val status: JournalStatus, val tool: String, val digest: String)

    private val rows = mutableMapOf<String, Row>()
    private val lock = Mutex()

    override suspend fun begin(key: String, toolName: String, argsDigest: String, nowMillis: Long): Boolean =
        lock.withLock {
            if (key in rows) return@withLock false
            rows[key] = Row(JournalStatus.STARTED, toolName, argsDigest)
            true
        }

    override suspend fun finish(key: String, status: JournalStatus, resultCode: String, nowMillis: Long) {
        lock.withLock { rows[key]?.let { rows[key] = it.copy(status = status) } }
    }

    override suspend fun release(key: String) {
        lock.withLock { rows.remove(key) }
    }

    override suspend fun statusOf(key: String): JournalStatus? = lock.withLock { rows[key]?.status }

    override suspend fun callsOf(taskId: String): List<JournalCall> = lock.withLock {
        rows.filterKeys { it.startsWith("$taskId|") }.values.map { JournalCall(it.tool, it.status) }
    }

    /** Test helper: a call that began (and was never finished) as if the process died during it. */
    suspend fun leaveStarted(taskId: String, key: String, toolName: String) {
        begin("$taskId|$key", toolName, "digest", 0L)
    }
}

class FakeApprovalAnnouncer : ApprovalAnnouncer {
    val announced = mutableListOf<Pair<String, RiskLevel>>()
    override fun announce(toolName: String, risk: RiskLevel) {
        announced += toolName to risk
    }
}

/** A [FieldCipher] that always fails, for the "key lost" paths. */
class BrokenFieldCipher : FieldCipher {
    override fun encrypt(plain: String, context: String): AppResult<String> = failure()
    override fun decrypt(token: String, context: String): AppResult<String> = failure()

    private fun failure() = AppResult.Failure(AppError.Unavailable("key lost"))
}

/** Records every call and answers from [handler]; for tests of code that sits in front of the pipeline. */
class FakeToolInvoker(var handler: (ToolCall) -> ToolResult = { ToolResult.Success(JsonNull) }) : ToolInvoker {
    val calls = mutableListOf<ToolCall>()
    override suspend fun invoke(call: ToolCall): ToolResult = handler(call).also { calls += call }
}

/** Lets a test play the person: change a request's status and watch the code under test follow it. */
class FakeApprovalRequester : ApprovalRequester {
    val statuses = MutableStateFlow<Map<String, ApprovalStatus>>(emptyMap())

    override suspend fun request(draft: ApprovalDraft): AppResult<ApprovalId> = AppResult.Success(ApprovalId("req-1"))

    override fun statusOf(id: ApprovalId): Flow<ApprovalStatus?> = statuses.map { it[id.value] }

    override suspend fun consume(id: ApprovalId, toolName: String, argsDigest: String): AppResult<Unit> =
        AppResult.Success(Unit)

    override suspend fun expireAllPending() = Unit

    fun set(id: String, status: ApprovalStatus) {
        statuses.value += id to status
    }
}

class FakeApprovalResolver(
    initialPending: List<ApprovalRequest> = emptyList(),
    initialHistory: List<ApprovalRequest> = emptyList(),
) : ApprovalResolver {
    val pendingList = MutableStateFlow(initialPending)
    val historyList = MutableStateFlow(initialHistory)
    val resolved = mutableListOf<Triple<ApprovalId, String, ApprovalDecision>>()
    var result: AppResult<Unit> = AppResult.Success(Unit)
    var sweeps = 0

    override fun pending(): Flow<List<ApprovalRequest>> = pendingList
    override fun history(): Flow<List<ApprovalRequest>> = historyList

    override suspend fun resolve(id: ApprovalId, nonce: String, decision: ApprovalDecision): AppResult<Unit> {
        resolved += Triple(id, nonce, decision)
        return result
    }

    override suspend fun sweepExpired() {
        sweeps++
    }
}

/** Remembers the (tool) it is told to, so a screen test can see "always allow" without the real registry. */
class InMemoryStandingApprovals(private val canRemember: Boolean = true) : StandingApprovals {
    private val keys = MutableStateFlow<Set<String>>(emptySet())
    override val remembered: Flow<List<String>> = keys.map { it.sorted() }

    override suspend fun covers(toolName: String, argsJson: String) = toolName in keys.value

    override suspend fun remember(toolName: String, argsJson: String): Boolean {
        if (canRemember) keys.value += toolName
        return canRemember
    }

    override suspend fun forget(key: String) {
        keys.value -= key
    }
}

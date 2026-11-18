package com.personal.edgeagent.core.database

import com.personal.edgeagent.domain.security.ApprovalStatus
import com.personal.edgeagent.domain.security.ApprovalStore
import com.personal.edgeagent.domain.security.AuditEntry
import com.personal.edgeagent.domain.security.AuditHistory
import com.personal.edgeagent.domain.security.AuditOutcome
import com.personal.edgeagent.domain.security.AuditStore
import com.personal.edgeagent.domain.security.JournalCall
import com.personal.edgeagent.domain.security.JournalStatus
import com.personal.edgeagent.domain.security.RiskLevel
import com.personal.edgeagent.domain.security.StoredApproval
import com.personal.edgeagent.domain.security.ToolJournal
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.Instant

private const val NOT_CREATED = -1L

class RoomApprovalStore(private val dao: ApprovalDao) : ApprovalStore {
    override suspend fun insert(approval: StoredApproval) = dao.insert(approval.toEntity())

    override suspend fun findPending(taskId: String, agentId: String, argsDigest: String, nowMillis: Long) =
        dao.findPending(taskId, agentId, argsDigest, nowMillis)?.toStored()

    override suspend fun resolve(id: String, nonce: String, newStatus: ApprovalStatus, nowMillis: Long): Boolean =
        dao.resolve(id, nonce, newStatus.name, nowMillis) == 1

    override suspend fun consume(id: String, toolName: String, argsDigest: String, nowMillis: Long): Boolean =
        dao.consume(id, toolName, argsDigest, nowMillis) == 1

    override suspend fun expireDue(nowMillis: Long): Int = dao.expireDue(nowMillis)

    override suspend fun expireAllPending(): Int = dao.expireAllOpen()

    override fun observe(statuses: Set<ApprovalStatus>, limit: Int): Flow<List<StoredApproval>> =
        dao.observe(statuses.map { it.name }, limit).map { rows -> rows.map { it.toStored() } }

    override fun observeStatus(id: String): Flow<ApprovalStatus?> =
        dao.observeStatus(id).map { name -> name?.let { ApprovalStatus.valueOf(it) } }
}

class RoomAuditStore(private val dao: AuditDao) : AuditStore, AuditHistory {
    override suspend fun append(entry: AuditEntry) {
        dao.insert(entry.toEntity())
    }

    override fun observeRecent(limit: Int): Flow<List<AuditEntry>> =
        dao.observeRecent(limit).map { rows -> rows.map { it.toDomain() } }
}

class RoomToolJournal(private val dao: ToolJournalDao) : ToolJournal {
    override suspend fun begin(key: String, toolName: String, argsDigest: String, nowMillis: Long): Boolean {
        val entity = ToolJournalEntity(key, toolName, argsDigest, JournalStatus.STARTED.name, nowMillis, null, null)
        return dao.begin(entity) != NOT_CREATED
    }

    override suspend fun finish(key: String, status: JournalStatus, resultCode: String, nowMillis: Long) {
        dao.finish(key, status.name, resultCode, nowMillis)
    }

    override suspend fun release(key: String) {
        dao.release(key)
    }

    override suspend fun statusOf(key: String): JournalStatus? = dao.statusOf(key)?.let { JournalStatus.valueOf(it) }

    override suspend fun callsOf(taskId: String): List<JournalCall> =
        dao.callsWithPrefix("$taskId|").map { JournalCall(it.toolName, JournalStatus.valueOf(it.status)) }
}

private fun StoredApproval.toEntity() = ApprovalEntity(
    id, taskId, agentId, toolName, argsDigest, encryptedSummary, encryptedArgs, risk,
    createdAtMillis, expiresAtMillis, status, nonce,
)

private fun ApprovalEntity.toStored() = StoredApproval(
    id, taskId, agentId, toolName, argsDigest, encryptedSummary, encryptedArgs, risk,
    createdAtMillis, expiresAtMillis, status, nonce,
)

private fun AuditEntry.toEntity() = AuditEntity(
    timestampMillis = timestamp.toEpochMilli(),
    taskId = taskId,
    agentId = agentId,
    toolName = toolName,
    argsDigest = argsDigest,
    risk = risk?.name,
    outcome = outcome.name,
    approvalId = approvalId,
    detail = detail,
)

private fun AuditEntity.toDomain() = AuditEntry(
    timestamp = Instant.ofEpochMilli(timestampMillis),
    taskId = taskId,
    agentId = agentId,
    toolName = toolName,
    argsDigest = argsDigest,
    risk = risk?.let { RiskLevel.valueOf(it) },
    outcome = AuditOutcome.valueOf(outcome),
    approvalId = approvalId,
    detail = detail,
    id = id,
)

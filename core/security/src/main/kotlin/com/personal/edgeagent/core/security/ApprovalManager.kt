package com.personal.edgeagent.core.security

import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.IdGenerator
import com.personal.edgeagent.core.common.TimeProvider
import com.personal.edgeagent.core.common.failure
import com.personal.edgeagent.core.common.map
import com.personal.edgeagent.domain.security.ApprovalAnnouncer
import com.personal.edgeagent.domain.security.ApprovalDecision
import com.personal.edgeagent.domain.security.ApprovalDraft
import com.personal.edgeagent.domain.security.ApprovalId
import com.personal.edgeagent.domain.security.ApprovalRequest
import com.personal.edgeagent.domain.security.ApprovalRequester
import com.personal.edgeagent.domain.security.ApprovalResolver
import com.personal.edgeagent.domain.security.ApprovalStatus
import com.personal.edgeagent.domain.security.ApprovalStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private const val HISTORY_LIMIT = 100
private const val PENDING_LIMIT = 50
private const val NOT_USABLE = "The approval is missing, was not approved, has expired, was already used, " +
    "or was granted for different arguments"
private const val NOT_RESOLVABLE = "The request is unknown, already decided, expired, or the confirmation code is wrong"

/**
 * Implements both sides of approval over one store: [ApprovalRequester] for the pipeline and [ApprovalResolver] for
 * the Approval Centre. The digest and status stay readable so the store can enforce argument binding, expiry and
 * single use atomically; everything a person reads is encrypted ([ApprovalSealer]).
 */
class ApprovalManager(
    private val store: ApprovalStore,
    private val sealer: ApprovalSealer,
    private val time: TimeProvider,
    private val ids: IdGenerator,
    private val announcer: ApprovalAnnouncer,
) : ApprovalRequester, ApprovalResolver {

    override suspend fun request(draft: ApprovalDraft): AppResult<ApprovalId> {
        val existing = store.findPending(draft.taskId, draft.agentId, draft.argsDigest, nowMillis())
        if (existing != null) return AppResult.Success(ApprovalId(existing.id))
        val id = ids.newId()
        return sealer.seal(draft, id).map { stored ->
            store.insert(stored)
            announcer.announce(draft.toolName, draft.risk)
            ApprovalId(id)
        }
    }

    override fun statusOf(id: ApprovalId): Flow<ApprovalStatus?> = store.observeStatus(id.value)

    override suspend fun consume(id: ApprovalId, toolName: String, argsDigest: String): AppResult<Unit> =
        store.consume(id.value, toolName, argsDigest, nowMillis()).asResult(NOT_USABLE)

    override suspend fun expireAllPending() {
        store.expireAllPending()
    }

    override fun pending(): Flow<List<ApprovalRequest>> =
        store.observe(setOf(ApprovalStatus.PENDING), PENDING_LIMIT).map { rows -> rows.map(sealer::open) }

    override fun history(): Flow<List<ApprovalRequest>> =
        store.observe(ApprovalStatus.entries.toSet() - ApprovalStatus.PENDING, HISTORY_LIMIT)
            .map { rows -> rows.map(sealer::open) }

    override suspend fun resolve(id: ApprovalId, nonce: String, decision: ApprovalDecision): AppResult<Unit> {
        val status = if (decision == ApprovalDecision.APPROVE) ApprovalStatus.APPROVED else ApprovalStatus.DENIED
        return store.resolve(id.value, nonce, status, nowMillis()).asResult(NOT_RESOLVABLE)
    }

    override suspend fun sweepExpired() {
        store.expireDue(nowMillis())
    }

    private fun nowMillis(): Long = time.now().toEpochMilli()

    private fun Boolean.asResult(message: String): AppResult<Unit> =
        if (this) AppResult.Success(Unit) else failure(AppError.Blocked(message))
}

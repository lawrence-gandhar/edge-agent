package com.personal.edgeagent.core.security

import app.cash.turbine.test
import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.errorOrNull
import com.personal.edgeagent.core.common.getOrNull
import com.personal.edgeagent.core.testing.BrokenFieldCipher
import com.personal.edgeagent.core.testing.FakeApprovalAnnouncer
import com.personal.edgeagent.core.testing.FakeIdGenerator
import com.personal.edgeagent.core.testing.FakeTimeProvider
import com.personal.edgeagent.core.testing.InMemoryApprovalStore
import com.personal.edgeagent.core.testing.testFieldCipher
import com.personal.edgeagent.domain.security.ApprovalDecision
import com.personal.edgeagent.domain.security.ApprovalDraft
import com.personal.edgeagent.domain.security.ApprovalId
import com.personal.edgeagent.domain.security.ApprovalStatus
import com.personal.edgeagent.domain.security.RiskLevel
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration

class ApprovalManagerTest {
    private val time = FakeTimeProvider()
    private val store = InMemoryApprovalStore()
    private val announcer = FakeApprovalAnnouncer()
    private val ids = FakeIdGenerator("a")
    private val manager = ApprovalManager(store, ApprovalSealer(testFieldCipher(), time, ids), time, ids, announcer)

    private fun draft(args: String = "{\"text\":\"hi\"}", digest: String = "digest-1") = ApprovalDraft(
        taskId = "task", agentId = "agent", toolName = "notifications.reply", argsDigest = digest,
        displaySummary = "Reply \"hi\"", argsJson = args, risk = RiskLevel.HIGH,
    )

    private suspend fun requested(draft: ApprovalDraft = draft()): ApprovalId = manager.request(draft).getOrNull()!!

    private suspend fun approve(id: ApprovalId) {
        val nonce = manager.pending().first().single { it.id == id }.nonce
        assertTrue(manager.resolve(id, nonce, ApprovalDecision.APPROVE) is AppResult.Success)
    }

    @Test
    fun aRequestIsPendingAndAnnouncedWithoutItsContent() = runTest {
        val id = requested()
        assertEquals(ApprovalStatus.PENDING, manager.statusOf(id).first())
        assertEquals(listOf("notifications.reply" to RiskLevel.HIGH), announcer.announced)
    }

    @Test
    fun summaryAndArgumentsAreEncryptedAtRestAndReadableThroughTheManager() = runTest {
        val id = requested()
        val row = store.all.single()
        assertTrue("hi" !in row.encryptedSummary && "hi" !in row.encryptedArgs)
        val shown = manager.pending().first().single { it.id == id }
        assertEquals("Reply \"hi\"", shown.displaySummary)
        assertEquals("{\"text\":\"hi\"}", shown.argsJson)
    }

    @Test
    fun anIdenticalPendingRequestIsReusedInsteadOfDuplicated() = runTest {
        assertEquals(requested(), requested())
        assertEquals(1, store.all.size)
        assertEquals(1, announcer.announced.size)
    }

    @Test
    fun anUnapprovedRequestCannotBeConsumed() = runTest {
        val id = requested()
        assertTrue(manager.consume(id, "notifications.reply", "digest-1") is AppResult.Failure)
    }

    @Test
    fun anApprovedRequestIsConsumedExactlyOnce() = runTest {
        val id = requested()
        approve(id)
        assertTrue(manager.consume(id, "notifications.reply", "digest-1") is AppResult.Success)
        val replay = manager.consume(id, "notifications.reply", "digest-1")
        assertTrue(replay.errorOrNull() is AppError.Blocked)
        assertEquals(ApprovalStatus.CONSUMED, manager.statusOf(id).first())
    }

    @Test
    fun anApprovalForDifferentArgumentsOrAnotherToolIsRejected() = runTest {
        val id = requested()
        approve(id)
        assertTrue(manager.consume(id, "notifications.reply", "other-digest") is AppResult.Failure)
        assertTrue(manager.consume(id, "notifications.dismiss", "digest-1") is AppResult.Failure)
        assertTrue(manager.consume(id, "notifications.reply", "digest-1") is AppResult.Success)
    }

    @Test
    fun anExpiredApprovalCannotBeConsumed() = runTest {
        val id = requested()
        approve(id)
        time.advance(Duration.ofMinutes(3))
        assertTrue(manager.consume(id, "notifications.reply", "digest-1") is AppResult.Failure)
    }

    @Test
    fun anExpiredRequestCannotBeApproved() = runTest {
        val id = requested()
        val nonce = manager.pending().first().single().nonce
        time.advance(Duration.ofMinutes(3))
        assertTrue(manager.resolve(id, nonce, ApprovalDecision.APPROVE) is AppResult.Failure)
    }

    @Test
    fun sweepingMovesExpiredRequestsOutOfThePendingList() = runTest {
        requested()
        time.advance(Duration.ofMinutes(3))
        manager.sweepExpired()
        manager.pending().test {
            assertTrue(awaitItem().isEmpty())
            cancelAndIgnoreRemainingEvents()
        }
        assertEquals(ApprovalStatus.EXPIRED, manager.history().first().single().status)
    }

    @Test
    fun resolvingNeedsTheCorrectNonce() = runTest {
        val id = requested()
        val result = manager.resolve(id, "guess", ApprovalDecision.APPROVE)
        assertTrue(result.errorOrNull() is AppError.Blocked)
        assertEquals(ApprovalStatus.PENDING, manager.statusOf(id).first())
    }

    @Test
    fun theNonceIsNotKnowableFromTheRequesterSide() = runTest {
        val id = requested()
        val nonce = manager.pending().first().single().nonce
        assertNotEquals(id.value, nonce)
        assertFalse(id.value.contains(nonce))
    }

    @Test
    fun aDeniedRequestCannotBeApprovedLater() = runTest {
        val id = requested()
        val nonce = manager.pending().first().single().nonce
        assertTrue(manager.resolve(id, nonce, ApprovalDecision.DENY) is AppResult.Success)
        assertTrue(manager.resolve(id, nonce, ApprovalDecision.APPROVE) is AppResult.Failure)
        assertTrue(manager.consume(id, "notifications.reply", "digest-1") is AppResult.Failure)
    }

    @Test
    fun twoConcurrentConsumesHaveExactlyOneWinner() = runTest {
        val id = requested()
        approve(id)
        val results = (1..8).map { async { manager.consume(id, "notifications.reply", "digest-1") } }.awaitAll()
        assertEquals(1, results.count { it is AppResult.Success })
    }

    @Test
    fun aRestartExpiresEverythingStillWaiting() = runTest {
        val pending = requested()
        val approved = requested(draft(digest = "digest-2"))
        approve(approved)
        manager.expireAllPending()
        assertEquals(ApprovalStatus.EXPIRED, manager.statusOf(pending).first())
        assertTrue(manager.consume(approved, "notifications.reply", "digest-2") is AppResult.Failure)
    }

    @Test
    fun aLostKeyFailsTheRequestClosedAndNothingIsStored() = runTest {
        val broken = ApprovalManager(store, ApprovalSealer(BrokenFieldCipher(), time, ids), time, ids, announcer)
        assertTrue(broken.request(draft()) is AppResult.Failure)
        assertTrue(store.all.isEmpty())
        assertTrue(announcer.announced.isEmpty())
    }

    @Test
    fun anUnreadableRowIsShownAsUnreadableNotAsEmpty() = runTest {
        requested()
        val broken = ApprovalManager(store, ApprovalSealer(BrokenFieldCipher(), time, ids), time, ids, announcer)
        assertTrue(broken.pending().first().single().displaySummary.startsWith("Unreadable"))
    }
}

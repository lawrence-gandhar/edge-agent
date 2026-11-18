package com.personal.edgeagent.core.database

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.getOrNull
import com.personal.edgeagent.core.security.ApprovalManager
import com.personal.edgeagent.core.security.ApprovalSealer
import com.personal.edgeagent.core.testing.FakeApprovalAnnouncer
import com.personal.edgeagent.core.testing.FakeIdGenerator
import com.personal.edgeagent.core.testing.FakeTimeProvider
import com.personal.edgeagent.core.testing.testFieldCipher
import com.personal.edgeagent.domain.security.ApprovalDecision
import com.personal.edgeagent.domain.security.ApprovalDraft
import com.personal.edgeagent.domain.security.ApprovalId
import com.personal.edgeagent.domain.security.ApprovalStatus
import com.personal.edgeagent.domain.security.AuditEntry
import com.personal.edgeagent.domain.security.AuditOutcome
import com.personal.edgeagent.domain.security.JournalStatus
import com.personal.edgeagent.domain.security.RiskLevel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Duration
import java.time.Instant

/** Runs the real SQL: the compare-and-set rules must hold in Room exactly as they do in the in-memory fake. */
@RunWith(AndroidJUnit4::class)
class SecurityStoresTest {
    private lateinit var database: EdgeAgentDatabase
    private val time = FakeTimeProvider()
    private val ids = FakeIdGenerator("id")
    private lateinit var manager: ApprovalManager

    @Before
    fun open() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, EdgeAgentDatabase::class.java).build()
        manager = ApprovalManager(
            RoomApprovalStore(database.approvalDao()), ApprovalSealer(testFieldCipher(), time, ids), time, ids,
            FakeApprovalAnnouncer(),
        )
    }

    @After
    fun close() = database.close()

    private fun draft(digest: String = "d1") = ApprovalDraft(
        "task", "agent", "notifications.reply", digest, "Reply \"secret words\"", "{\"text\":\"secret words\"}",
        RiskLevel.HIGH,
    )

    private suspend fun requested(digest: String = "d1"): ApprovalId = manager.request(draft(digest)).getOrNull()!!

    private suspend fun approve(id: ApprovalId) {
        val nonce = manager.pending().first().single { it.id == id }.nonce
        assertTrue(manager.resolve(id, nonce, ApprovalDecision.APPROVE) is AppResult.Success)
    }

    @Test
    fun approvalTextIsEncryptedInTheDatabaseFile() = runBlocking {
        requested()
        val row = database.approvalDao().observe(listOf("PENDING"), 10).first().single()
        assertFalse("secret" in row.encryptedSummary + row.encryptedArgs)
        assertEquals("Reply \"secret words\"", manager.pending().first().single().displaySummary)
    }

    @Test
    fun aDuplicatePendingRequestIsReused() = runBlocking {
        assertEquals(requested(), requested())
        assertEquals(1, manager.pending().first().size)
    }

    @Test
    fun anApprovalIsSpentExactlyOnceUnderConcurrency() = runBlocking {
        val id = requested()
        approve(id)
        val results = (1..16).map {
            async(Dispatchers.IO) { manager.consume(id, "notifications.reply", "d1") }
        }.awaitAll()
        assertEquals(1, results.count { it is AppResult.Success })
        assertEquals(ApprovalStatus.CONSUMED, manager.statusOf(id).first())
    }

    @Test
    fun differentArgumentsOrAnotherToolCannotSpendTheGrant() = runBlocking {
        val id = requested()
        approve(id)
        assertTrue(manager.consume(id, "notifications.reply", "other") is AppResult.Failure)
        assertTrue(manager.consume(id, "notifications.dismiss", "d1") is AppResult.Failure)
        assertTrue(manager.consume(id, "notifications.reply", "d1") is AppResult.Success)
    }

    @Test
    fun expiryIsEnforcedInSqlForBothApprovingAndSpending() = runBlocking {
        val first = requested("d1")
        val nonce = manager.pending().first().single().nonce
        time.advance(Duration.ofMinutes(3))
        assertTrue(manager.resolve(first, nonce, ApprovalDecision.APPROVE) is AppResult.Failure)

        val second = requested("d2")
        approve(second)
        time.advance(Duration.ofMinutes(3))
        assertTrue(manager.consume(second, "notifications.reply", "d2") is AppResult.Failure)
    }

    @Test
    fun theWrongNonceCannotResolveARequest() = runBlocking {
        val id = requested()
        assertTrue(manager.resolve(id, "guess", ApprovalDecision.APPROVE) is AppResult.Failure)
        assertEquals(ApprovalStatus.PENDING, manager.statusOf(id).first())
    }

    @Test
    fun aRestartExpiresEverythingStillOpen() = runBlocking {
        val pending = requested("d1")
        val approved = requested("d2")
        approve(approved)
        manager.expireAllPending()
        assertEquals(ApprovalStatus.EXPIRED, manager.statusOf(pending).first())
        assertEquals(ApprovalStatus.EXPIRED, manager.statusOf(approved).first())
        assertEquals(2, manager.history().first().size)
    }

    @Test
    fun theJournalLetsExactlyOneCallerStartAKey() = runBlocking {
        val journal = RoomToolJournal(database.toolJournalDao())
        val starts = (1..16).map { async(Dispatchers.IO) { journal.begin("key", "tool", "digest", 1L) } }.awaitAll()
        assertEquals(1, starts.count { it })
        journal.finish("key", JournalStatus.COMPLETED, "ok", 2L)
        assertEquals(JournalStatus.COMPLETED, journal.statusOf("key"))
        journal.release("key")
        assertEquals(JournalStatus.COMPLETED, journal.statusOf("key"))
    }

    @Test
    fun releasingAStartedKeyAllowsTheRetry() = runBlocking {
        val journal = RoomToolJournal(database.toolJournalDao())
        assertTrue(journal.begin("k", "tool", "digest", 1L))
        assertFalse(journal.begin("k", "tool", "digest", 2L))
        journal.release("k")
        assertNull(journal.statusOf("k"))
        assertTrue(journal.begin("k", "tool", "digest", 3L))
    }

    @Test
    fun auditRowsRoundTripNewestFirstAndHoldNoArguments() = runBlocking {
        val audit = RoomAuditStore(database.auditDao())
        fun entry(second: Long, outcome: AuditOutcome) = AuditEntry(
            Instant.ofEpochSecond(second), "t", "a", "ui.click", "digest", RiskLevel.HIGH, outcome, "ap-1", "waiting",
        )
        audit.append(entry(1, AuditOutcome.APPROVAL_REQUESTED))
        audit.append(entry(2, AuditOutcome.EXECUTED))
        val rows = audit.observeRecent(10).first()
        assertEquals(listOf(AuditOutcome.EXECUTED, AuditOutcome.APPROVAL_REQUESTED), rows.map { it.outcome })
        assertEquals(RiskLevel.HIGH, rows.first().risk)
        assertEquals("ap-1", rows.first().approvalId)
    }

    @Test
    fun theAuditDaoOffersNoWayToChangeOrRemoveRows() {
        val methods = AuditDao::class.java.methods.map { it.name.lowercase() }
        assertTrue(methods.none { "update" in it || "delete" in it || "remove" in it || "clear" in it })
    }
}

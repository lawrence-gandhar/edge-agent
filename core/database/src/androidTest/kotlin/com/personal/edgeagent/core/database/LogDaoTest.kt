package com.personal.edgeagent.core.database

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.personal.edgeagent.core.common.LogEntry
import com.personal.edgeagent.core.common.LogStatus
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant

@RunWith(AndroidJUnit4::class)
class LogDaoTest {
    private lateinit var database: EdgeAgentDatabase
    private lateinit var logger: RoomStructuredLogger

    @Before
    fun createDatabase() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, EdgeAgentDatabase::class.java).build()
        logger = RoomStructuredLogger(database.logDao())
    }

    @After
    fun closeDatabase() = database.close()

    private fun entry(second: Long, message: String = "m$second") =
        LogEntry(timestamp = Instant.ofEpochSecond(second), status = LogStatus.SUCCEEDED, message = message)

    @Test
    fun loggedEntryRoundTripsAllFields() = runTest {
        val full = LogEntry(
            timestamp = Instant.ofEpochSecond(100), status = LogStatus.DENIED, message = "tool blocked",
            taskId = "t1", agentId = "a1", parentTaskId = "p1", toolName = "ui.click", durationMillis = 12,
            error = "policy", modelName = "gemma", tokenUsage = 7, approvalStatus = "DENIED",
        )
        logger.log(full)
        assertEquals(listOf(full), database.logDao().observeRecent(10).first().map { it.toDomain() })
    }

    @Test
    fun recentEntriesAreNewestFirstAndLimited() = runTest {
        listOf(1L, 3L, 2L).forEach { logger.log(entry(it)) }
        val recent = database.logDao().observeRecent(2).first().map { it.message }
        assertEquals(listOf("m3", "m2"), recent)
    }

    @Test
    fun deleteOlderThanRemovesOnlyExpiredRows() = runTest {
        listOf(1L, 2L, 10L).forEach { logger.log(entry(it)) }
        val removed = database.logDao().deleteOlderThan(cutoffMillis = Instant.ofEpochSecond(5).toEpochMilli())
        assertEquals(2, removed)
        assertEquals(1, database.logDao().count())
    }

    @Test
    fun unknownStatusStringFallsBackToInfo() {
        val entity = entry(1).toEntity().copy(status = "SOMETHING_NEW")
        assertEquals(LogStatus.INFO, entity.toDomain().status)
    }

    private fun history() = RoomExecutionHistory(
        database.taskDao(), database.eventDao(), database.workflowRunDao(), database.sharedStateDao(),
        database.logDao(),
    )

    @Test
    fun theExecutionHistoryTierAgesOutOldLogsAndKeepsNewOnes() = runTest {
        listOf(10L, 20L, 5_000L).forEach { logger.log(entry(it)) }
        history().deleteOlderThan(Instant.ofEpochSecond(100).toEpochMilli())
        assertEquals(listOf("m5000"), database.logDao().observeRecent(10).first().map { it.message })
    }

    @Test
    fun deletingTheExecutionHistoryTierDeletesTheLogsToo() = runTest {
        listOf(1L, 2L).forEach { logger.log(entry(it)) }
        history().deleteAll()
        assertEquals(0, database.logDao().count())
    }
}

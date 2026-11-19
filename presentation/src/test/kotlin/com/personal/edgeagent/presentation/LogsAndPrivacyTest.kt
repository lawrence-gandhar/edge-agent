package com.personal.edgeagent.presentation

import com.personal.edgeagent.core.common.LogEntry
import com.personal.edgeagent.core.common.LogStatus
import com.personal.edgeagent.domain.NetworkPolicy
import com.personal.edgeagent.domain.memory.MemoryTier
import com.personal.edgeagent.domain.memory.RetentionSettings
import com.personal.edgeagent.domain.memory.TierSummary
import com.personal.edgeagent.domain.privacy.KeyProtectionLevel
import com.personal.edgeagent.domain.privacy.PrivacyFacts
import com.personal.edgeagent.presentation.logs.LogFilter
import com.personal.edgeagent.presentation.logs.LogText
import com.personal.edgeagent.presentation.logs.LogWindow
import com.personal.edgeagent.presentation.privacy.PrivacyInputs
import com.personal.edgeagent.presentation.privacy.PrivacyText
import com.personal.edgeagent.presentation.privacy.VOICE_AUDIO_LINE
import com.personal.edgeagent.presentation.privacy.WAKE_WORD_OFF_LINE
import com.personal.edgeagent.presentation.privacy.WAKE_WORD_ON_LINE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

class LogsAndPrivacyTest {
    private val now = Instant.parse("2026-11-15T12:00:00Z")

    private fun entry(
        status: LogStatus = LogStatus.SUCCEEDED,
        agent: String? = "mail",
        tool: String? = "sendSms",
        task: String? = "task-1",
        age: Duration = Duration.ZERO,
    ) = LogEntry(now - age, status, "message", taskId = task, agentId = agent, toolName = tool)

    @Test
    fun anEmptyFilterKeepsEverythingAndIsNotActive() {
        val all = listOf(entry(), entry(LogStatus.FAILED))
        assertFalse(LogFilter().isActive)
        assertEquals(all, LogFilter().apply(all, now))
    }

    @Test
    fun statusAgentToolAndTaskNarrowTheList() {
        val all = listOf(entry(), entry(LogStatus.FAILED, agent = "calendar", tool = "openApp", task = "task-2"))
        assertEquals(1, LogFilter(status = LogStatus.FAILED).apply(all, now).size)
        assertEquals(1, LogFilter(agent = "CAL").apply(all, now).size)
        assertEquals(1, LogFilter(tool = "sendsms").apply(all, now).size)
        assertEquals(1, LogFilter(task = "task-2").apply(all, now).size)
        assertTrue(LogFilter(task = "nope").apply(all, now).isEmpty())
    }

    @Test
    fun anEntryWithoutTheFieldNeverMatchesATextFilterOnIt() {
        assertTrue(LogFilter(tool = "x").apply(listOf(entry(tool = null)), now).isEmpty())
    }

    @Test
    fun theTimeWindowDropsOlderEntries() {
        val ages = listOf(Duration.ofMinutes(5), Duration.ofHours(3), Duration.ofDays(2))
        val all = ages.map { entry(age = it) }
        assertEquals(1, LogFilter(window = LogWindow.HOUR).apply(all, now).size)
        assertEquals(2, LogFilter(window = LogWindow.DAY).apply(all, now).size)
        assertEquals(3, LogFilter(window = LogWindow.ALL).apply(all, now).size)
    }

    @Test
    fun filtersCombine() {
        val all = listOf(entry(), entry(LogStatus.FAILED), entry(LogStatus.FAILED, agent = "other"))
        assertEquals(1, LogFilter(status = LogStatus.FAILED, agent = "mail").apply(all, now).size)
    }

    @Test
    fun aLogLineShowsModelTokensDurationAndError() {
        val line = LogText.of(
            LogEntry(
                now, LogStatus.FAILED, "inference litert-lm: Failed", agentId = "writer", durationMillis = 42,
                error = "timeout", modelName = "litert-lm", tokenUsage = 120,
            ),
            ZoneOffset.UTC,
        )
        assertEquals("Failed: inference litert-lm: Failed", line.title)
        assertEquals(
            "Nov 15, 12:00:00 · agent writer · model litert-lm · about 120 tokens · 42 ms · error: timeout",
            line.details,
        )
    }

    @Test
    fun theCountSaysWhenTheListIsNarrowed() {
        assertEquals("7 entries", LogText.count(7, 7, filtered = false))
        assertEquals("Showing 2 of 7 entries", LogText.count(2, 7, filtered = true))
    }

    private fun inputs(internet: Boolean = false, protection: KeyProtectionLevel = KeyProtectionLevel.HARDWARE) =
        PrivacyInputs(
            PrivacyFacts(internet, listOf("android.permission.POST_NOTIFICATIONS"), protection, false, 2_048),
            NetworkPolicy.ASK_EACH_TIME,
            listOf(TierSummary(MemoryTier.CONVERSATION, 3, 512)),
            RetentionSettings(conversationDays = 7, longTermDays = null, executionDays = 30),
            modelBytes = 3 * 1_048_576L,
        )

    @Test
    fun theWakeWordStateIsOnTheScreenAndItDefaultsToOff() {
        assertTrue(WAKE_WORD_OFF_LINE in PrivacyText.report(inputs()).storage)
        assertTrue(WAKE_WORD_ON_LINE in PrivacyText.report(inputs().copy(wakeWordOn = true)).storage)
    }

    @Test
    fun theVerdictFollowsTheNetworkPermission() {
        assertEquals("Local only: this app cannot use the network", PrivacyText.report(inputs()).verdict)
        assertEquals(
            "Local only right now. The app can reach the network only if you turn on My server",
            PrivacyText.report(inputs(internet = true)).verdict,
        )
        val server = PrivacyText.report(inputs(internet = true).copy(serverHost = "10.0.2.2:11434"))
        assertEquals("My server is ON: your requests and voice are sent to 10.0.2.2:11434", server.verdict)
        assertTrue("Models run: on your server, 10.0.2.2:11434" in server.network)
        assertTrue(server.storage.any { it.startsWith("Voice: while you speak, sound is sent to 10.0.2.2:11434") })
    }

    @Test
    fun theUpdateHostIsNamedOnlyWhenUpdatesAreSetUp() {
        assertTrue("App updates: not set up" in PrivacyText.report(inputs(internet = true)).network)
        val set = PrivacyText.report(inputs(internet = true).copy(updateHost = "my-box.ngrok-free.app"))
        assertTrue(set.network.any { it.startsWith("App updates: looks for new versions at my-box.ngrok-free.app") })
    }

    @Test
    fun theReportShowsPolicyStorageRetentionAndEncryption() {
        val report = PrivacyText.report(inputs())
        assertTrue("Web search from agents: asks you each time" in report.network)
        assertTrue("Database: 2.0 KB" in report.storage)
        assertTrue("Imported models: 3.0 MB" in report.storage)
        assertTrue("Conversation: 3 items, 512 B" in report.storage)
        assertTrue("the microphone promise is on the screen", VOICE_AUDIO_LINE in report.storage)
        assertEquals(
            listOf(
                "Conversation: kept 7 days",
                "Long-term memory: kept until you delete it",
                "Execution history: kept 30 days",
            ),
            report.retention,
        )
        assertTrue("Key protection: hardware-backed" in report.encryption)
        assertTrue("Backups: off, your data does not leave the phone" in report.encryption)
        assertEquals(listOf("POST_NOTIFICATIONS"), report.permissions)
    }

    @Test
    fun anEmulatorKeyIsSaidToBeSoftwareOnly() {
        val report = PrivacyText.report(inputs(protection = KeyProtectionLevel.SOFTWARE))
        assertTrue(report.encryption.any { it.contains("software only") })
    }
}

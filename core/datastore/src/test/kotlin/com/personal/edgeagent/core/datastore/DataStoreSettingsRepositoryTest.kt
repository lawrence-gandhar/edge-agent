@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.personal.edgeagent.core.datastore

import com.personal.edgeagent.domain.AppSettings
import com.personal.edgeagent.domain.NetworkPolicy
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class DataStoreSettingsRepositoryTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun TestScope.repository(file: File): DataStoreSettingsRepository {
        val scope = kotlinx.coroutines.CoroutineScope(UnconfinedTestDispatcher(testScheduler))
        return DataStoreSettingsRepository(createSettingsDataStore(file, scope))
    }

    @Test
    fun returnsDefaultsWhenNothingStored() = runTest {
        val repo = repository(folder.newFile("a.preferences_pb").also { it.delete() })
        assertEquals(AppSettings(), repo.settings.first())
    }

    @Test
    fun updatePersistsAndEmits() = runTest {
        val repo = repository(folder.newFile("b.preferences_pb").also { it.delete() })
        repo.update { it.copy(networkPolicy = NetworkPolicy.DISABLED, maxConcurrentAgents = 2) }
        val stored = repo.settings.first()
        assertEquals(NetworkPolicy.DISABLED, stored.networkPolicy)
        assertEquals(2, stored.maxConcurrentAgents)
        assertEquals(AppSettings.DEFAULT_MAX_INFERENCE, stored.maxConcurrentInference)
    }

    @Test
    fun settingsSurviveRecreatingTheStore() = runTest {
        val file = folder.newFile("c.preferences_pb").also { it.delete() }
        repository(file).update { it.copy(executionRetentionDays = 7) }
        // A second DataStore over the same file simulates an app restart.
        val reopened = DataStoreSettingsRepository(
            createSettingsDataStore(
                File(folder.root, "c2.preferences_pb").also { file.copyTo(it, overwrite = true) },
                kotlinx.coroutines.CoroutineScope(UnconfinedTestDispatcher(testScheduler)),
            ),
        )
        assertEquals(7, reopened.settings.first().executionRetentionDays)
    }

    @Test
    fun voiceDefaultsAreSafeAndVoiceChoicesPersist() = runTest {
        val repo = repository(folder.newFile("v.preferences_pb").also { it.delete() })
        val defaults = repo.settings.first()
        assertEquals("spoken replies are on by default", true, defaults.speakReplies)
        assertEquals("a spoken request waits for the person by default", false, defaults.runSpokenRequests)
        assertEquals(AppSettings.DEFAULT_SPEED, defaults.speechSpeedPercent)
        repo.update { it.copy(speakReplies = false, runSpokenRequests = true, speechSpeedPercent = 120) }
        val stored = repo.settings.first()
        assertEquals(false, stored.speakReplies)
        assertEquals(true, stored.runSpokenRequests)
        assertEquals(120, stored.speechSpeedPercent)
    }

    @Test
    fun aSpeedAboveTheRangeIsBroughtBackIntoIt() = runTest {
        val repo = repository(folder.newFile("w.preferences_pb").also { it.delete() })
        repo.update { it.copy(speechSpeedPercent = 900) }
        assertEquals(AppSettings.SPEED_RANGE.last, repo.settings.first().speechSpeedPercent)
    }

    @Test
    fun aSpeedBelowTheRangeIsBroughtBackIntoIt() = runTest {
        val repo = repository(folder.newFile("x.preferences_pb").also { it.delete() })
        repo.update { it.copy(speechSpeedPercent = 1) }
        assertEquals(AppSettings.SPEED_RANGE.first, repo.settings.first().speechSpeedPercent)
    }
}

package com.personal.edgeagent

import com.lemonappdev.konsist.api.verify.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Test

/** Which foreground services exist and who may start them (Phases 9, 15 and 16). */
class ServiceArchitectureTest {
    /** Phase 15 widened "one coordinator starts the service" on purpose, and Phase 16 added the wake word by name. */
    @Test
    fun theCoordinatorStartsOnlyTheAgentTheMicrophoneAndTheWakeWordServices() {
        val coordinator = productionFiles.single { it.normalizedPath.endsWith("/background/Foreground.kt") }
        val starts = Regex("""launch\((\w+)::class\.java\)""").findAll(coordinator.text)
        val started = starts.map { it.groupValues[1] }.toSet()
        assertEquals(
            setOf("AgentForegroundService", "VoiceForegroundService", "WakeWordForegroundService"),
            started,
        )
    }

    /** Off means off: the wake word's microphone belongs to a runner that only its own service creates. */
    @Test
    fun theWakeWordRunnerIsCreatedOnlyByTheWakeWordService() {
        val creators = productionFiles.filter { "assembly.start(" in it.text || "WakeWordRunner(" in it.text }
        check(creators.isNotEmpty()) { "Expected the wake word service to start the runner" }
        creators.assertTrue {
            it.normalizedPath.endsWith("/background/WakeWordForegroundService.kt") ||
                it.normalizedPath.endsWith("/voice/WakeWordSupport.kt") ||
                it.normalizedPath.contains("/voice/runtime/")
        }
    }
}

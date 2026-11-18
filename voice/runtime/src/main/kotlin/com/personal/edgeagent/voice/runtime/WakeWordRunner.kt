package com.personal.edgeagent.voice.runtime

import com.personal.edgeagent.domain.voice.AudioSource
import com.personal.edgeagent.domain.voice.WakeConditions
import com.personal.edgeagent.domain.voice.WakeDecision
import com.personal.edgeagent.domain.voice.WakePolicy
import com.personal.edgeagent.domain.voice.WakeWordController
import com.personal.edgeagent.domain.voice.WakeWordDetector
import com.personal.edgeagent.domain.voice.WakeWordStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Keeps the wake word in step with [conditions]. The microphone is opened only while [WakePolicy] says Run: any other
 * answer (off, paused, the microphone busy with push to talk) cancels the collection, which releases it. It reacts to
 * changes as they come; there is no timer. A hit is reported once through [onHit] and listening goes on; the person's
 * session, which takes the microphone, then pauses it.
 */
class WakeWordRunner(
    private val source: AudioSource,
    private val detector: WakeWordDetector,
    conditions: Flow<WakeConditions>,
    private val onHit: () -> Unit,
    scope: CoroutineScope,
) : WakeWordController {
    private val current = MutableStateFlow<WakeWordStatus>(WakeWordStatus.Off)
    override val status: StateFlow<WakeWordStatus> = current

    init {
        scope.launch { conditions.map(WakePolicy::decide).distinctUntilChanged().collectLatest(::apply) }
    }

    private suspend fun apply(decision: WakeDecision) {
        when (decision) {
            WakeDecision.Off -> current.value = WakeWordStatus.Off
            is WakeDecision.Pause -> current.value = WakeWordStatus.Paused(decision.reason)
            WakeDecision.Run -> listen()
        }
    }

    // A failing microphone or engine must end this listening, not the app: it is shown as Failed. The detail is
    // dropped on purpose: nothing about what was heard may reach a log (ADR-045).
    @Suppress("TooGenericExceptionCaught", "SwallowedException")
    private suspend fun listen() {
        current.value = WakeWordStatus.Listening
        try {
            detector.hits(source.frames(), source.format).collect { onHit() }
            current.value = WakeWordStatus.Failed
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            current.value = WakeWordStatus.Failed
        }
    }
}

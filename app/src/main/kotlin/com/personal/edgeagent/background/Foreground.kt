package com.personal.edgeagent.background

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.ContextCompat
import com.personal.edgeagent.ai.runtime.ModelManager
import com.personal.edgeagent.domain.agent.ExecutionMonitor
import com.personal.edgeagent.domain.agent.NodeStatus
import com.personal.edgeagent.domain.agent.PlanRunView
import com.personal.edgeagent.domain.resource.ActiveWork
import com.personal.edgeagent.domain.voice.VoiceSessionController
import com.personal.edgeagent.domain.voice.isCapturing
import com.personal.edgeagent.execution.resource.AgentScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicInteger

private const val TAG = "AgentForeground"
private const val SHUTDOWN_WAIT_MILLIS = 8_000L

/** What the notification says: how many plans run, which step is going, and how far the newest plan has got. */
data class ForegroundProgress(val plans: Int, val step: String?, val done: Int, val total: Int) {
    val text: String
        get() = buildString {
            append(if (plans == 1) "1 task running" else "$plans tasks running")
            step?.let { append(" - ").append(it) }
        }
}

object ProgressText {
    fun of(plans: Int, view: PlanRunView?): ForegroundProgress {
        val nodes = view?.takeIf { !it.finished }?.nodes.orEmpty()
        val running = nodes.firstOrNull { it.status == NodeStatus.RUNNING }
        val step = running?.let { "${it.nodeId} (${it.agentId})" }
        val done = nodes.count { it.status != NodeStatus.PENDING && it.status != NodeStatus.RUNNING }
        return ForegroundProgress(plans, step, done, nodes.size)
    }
}

/** The notification's content as a stream, from the scheduler's count and the execution monitor. */
class ForegroundProgressSource(private val active: ActiveWork, private val monitor: ExecutionMonitor) {
    val progress: Flow<ForegroundProgress> = combine(active.count, monitor.current, ProgressText::of)
}

/**
 * What the Stop action does: stop every plan (each records itself as cancelled), then give the model's memory back.
 * It does not stop the process; nothing is left running to keep it alive.
 */
class AgentShutdown(private val scheduler: AgentScheduler, private val models: ModelManager) {
    suspend fun shutdown() {
        scheduler.cancelAll("Stopped from the notification")
        withTimeoutOrNull(SHUTDOWN_WAIT_MILLIS) { scheduler.count.first { it == 0 } }
        models.unload()
    }
}

/**
 * Starts the foreground service whenever work begins (and the microphone and wake word services on their own
 * events); the service ends itself when the work ends (stopping it from outside right after starting it is what
 * makes Android raise "did not call startForeground"). It is started from here, which happens in step with a
 * person's action, so Android allows it; if Android refuses (the app is in the background and nothing exempts it),
 * the plan runs on without the service and the refusal is counted, never raised.
 */
class ForegroundCoordinator(
    private val context: Context,
    private val active: ActiveWork,
    private val voice: VoiceSessionController,
    private val wakeWanted: Flow<Boolean>,
    private val microphoneAllowed: () -> Boolean,
    private val scope: CoroutineScope,
) {
    private val refused = AtomicInteger()
    private val started = AtomicInteger()

    val refusals: Int get() = refused.get()
    val starts: Int get() = started.get()

    fun start() {
        scope.launch {
            active.count.map { it > 0 }.distinctUntilChanged()
                .collect { if (it) launch(AgentForegroundService::class.java) }
        }
        // The microphone service, only while the microphone is open: started in step with the person's tap on Speak or
        // on the tile, with the app on screen, which is what Android 14 requires of a microphone service.
        scope.launch {
            voice.state.map { it.isCapturing }.distinctUntilChanged()
                .collect { if (it) launch(VoiceForegroundService::class.java) }
        }
        // The wake word service, only while it is switched on and agreed to (Phase 16).
        scope.launch { wakeWanted.distinctUntilChanged().collect { if (it) startWakeWord() } }
    }

    /**
     * Called when the app comes on screen: a wake word service Android refused to start earlier (the process was
     * started in the background, after a restart of the phone) is started now, while starting it is allowed.
     */
    fun resumeWakeWord() {
        scope.launch { if (wakeWanted.first()) startWakeWord() }
    }

    // Without the microphone permission Android refuses a microphone service outright, so it is not even tried.
    private fun startWakeWord() {
        if (microphoneAllowed()) launch(WakeWordForegroundService::class.java)
    }

    // Android signals a refused start with several exception types (illegal state, security); all mean "not now".
    @Suppress("TooGenericExceptionCaught")
    private fun launch(service: Class<*>) {
        try {
            ContextCompat.startForegroundService(context, Intent(context, service))
            started.incrementAndGet()
        } catch (refusal: RuntimeException) {
            refused.incrementAndGet()
            Log.w(TAG, "The foreground service was not allowed to start: ${refusal.message}")
        }
    }
}

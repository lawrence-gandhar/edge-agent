package com.personal.edgeagent.domain.voice

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow

/**
 * A request, from outside the screen (the Quick Settings tile, the headset button, an assistant gesture), to start
 * listening. The app is already on screen when it is made; one request waits until the Dashboard takes it, and asking
 * twice before that is the same as asking once. Nothing here opens the microphone: the screen does, as for Speak.
 */
interface VoiceLaunch {
    fun request()
    val pending: Flow<Unit>
}

/** The one implementation: a conflated channel, so a request made before anyone listens is kept, once. */
class ChannelVoiceLaunch : VoiceLaunch {
    private val channel = Channel<Unit>(Channel.CONFLATED)

    override fun request() {
        channel.trySend(Unit)
    }

    override val pending: Flow<Unit> = channel.receiveAsFlow()
}

/** True while the microphone is open: the states in which the app must be allowed to keep it open (Phase 15). */
val VoiceState.isCapturing: Boolean get() = this is VoiceState.Listening || this is VoiceState.Transcribing

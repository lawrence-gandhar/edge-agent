package com.personal.edgeagent.voice.runtime

import com.personal.edgeagent.domain.voice.PcmChunk
import com.personal.edgeagent.domain.voice.SpeechSynthesizer
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/** A loaded voice: it makes speech and gives its memory back when closed. */
interface LoadedVoice : SpeechSynthesizer, AutoCloseable

/**
 * The voice as the rest of the app sees it: the model is loaded the first time something is said, kept while speech is
 * going on and given back after it has been idle (see [IdleResource]). A missing voice surfaces when the flow is
 * collected, as the loader's own [com.personal.edgeagent.domain.voice.VoiceException].
 */
class LazySpeechSynthesizer(private val voice: IdleResource<LoadedVoice>) : SpeechSynthesizer {
    override fun synthesize(text: String): Flow<PcmChunk> = flow {
        voice.use { loaded -> loaded.synthesize(text).collect { emit(it) } }
    }
}

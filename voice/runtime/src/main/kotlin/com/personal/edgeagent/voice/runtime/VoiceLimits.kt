package com.personal.edgeagent.voice.runtime

/** The bounds of one listening session, so a stuck microphone or a long silence always ends (used from Phase 13). */
data class VoiceLimits(
    val maxUtteranceMillis: Long = 30_000,
    val endOfSpeechSilenceMillis: Long = 1_200,
    val noSpeechTimeoutMillis: Long = 8_000,
) {
    init {
        require(maxUtteranceMillis > 0 && endOfSpeechSilenceMillis > 0 && noSpeechTimeoutMillis > 0) {
            "Voice limits must be positive"
        }
    }
}

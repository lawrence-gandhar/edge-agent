package com.personal.edgeagent.domain.voice

/**
 * The only sentences voice says that the model did not write. Fixed so a model answer can never talk the person into
 * approving something by voice (ADR-044): about approvals, voice says one thing and sends them to the screen.
 */
object VoiceLines {
    const val APPROVAL_NEEDED = "This needs your approval in the app."
    const val COULD_NOT_FINISH = "I could not finish that."
    const val DID_NOT_UNDERSTAND = "I did not understand that."
}

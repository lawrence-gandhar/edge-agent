package com.personal.edgeagent.domain.voice

import com.personal.edgeagent.domain.agent.SupervisorReport
import com.personal.edgeagent.domain.agent.SupervisorStatus

/**
 * What is said for a finished request. A request that waited for approval gets one fixed sentence, whatever the model
 * wrote (ADR-044): voice never describes, offers or resolves an approval. A failure gets a fixed sentence too; only a
 * request that completed has its own answer read out.
 */
object SpokenReply {
    fun of(report: SupervisorReport): String = when {
        report.waitedForApproval -> VoiceLines.APPROVAL_NEEDED
        else -> byStatus(report)
    }

    private fun byStatus(report: SupervisorReport): String = when (report.status) {
        SupervisorStatus.COMPLETED, SupervisorStatus.PARTIAL -> report.answer
        SupervisorStatus.NOT_UNDERSTOOD -> VoiceLines.DID_NOT_UNDERSTAND
        SupervisorStatus.CANCELLED -> ""
        SupervisorStatus.FAILED, SupervisorStatus.MODEL_UNAVAILABLE, SupervisorStatus.INVALID_PLAN ->
            VoiceLines.COULD_NOT_FINISH
    }
}

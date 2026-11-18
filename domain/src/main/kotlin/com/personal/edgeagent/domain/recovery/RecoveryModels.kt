package com.personal.edgeagent.domain.recovery

import com.personal.edgeagent.domain.security.JournalCall

/** Names this run of the app. A task written by a different identity and still RUNNING was interrupted. */
fun interface ProcessIdentity {
    fun id(): String
}

/** What recovery decided for one interrupted task. */
enum class RecoveryAction {
    /** Nothing it did can have an effect twice: run it again. */
    RERUN,

    /** A call that is not safe to repeat was started: the person decides. */
    NEEDS_REVIEW,
}

data class TaskRecoveryInput(val taskId: String, val calls: List<JournalCall>)

/** Counts of what one recovery pass did, shown in the Workflow screen and the logs. */
data class RecoveryReport(
    val tasksFound: Int,
    val resumedRuns: Int,
    val tasksRerun: Int,
    val tasksNeedingReview: Int,
    val tasksAbandoned: Int,
) {
    companion object {
        val NONE = RecoveryReport(0, 0, 0, 0, 0)
    }
}

interface Recovery {
    suspend fun recover(): RecoveryReport
}

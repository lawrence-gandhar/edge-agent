package com.personal.edgeagent.domain.state

import kotlinx.serialization.json.JsonElement

/**
 * [INTERRUPTED] is a task that was running when the process died, until recovery decides; [NEEDS_REVIEW] is one whose
 * side effect may already have happened, so only the person may decide what to do with it.
 */
enum class TaskStatus {
    PENDING, RUNNING, SUCCEEDED, FAILED, CANCELLED, SKIPPED, TIMED_OUT, INTERRUPTED, NEEDS_REVIEW
}

/** One unit of work assigned to an agent inside a plan. */
data class AgentTask(
    val id: String,
    val planId: String,
    val parentId: String?,
    val agentId: String,
    val goal: String,
    val status: TaskStatus,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
    /** The process that wrote this task; a RUNNING task owned by another process is an interrupted one. */
    val ownerProcess: String? = null,
)

/** A message between agents. The content is private text, so it is never logged. */
data class AgentMessage(
    val id: String,
    val taskId: String,
    val fromAgent: String,
    val toAgent: String?,
    val content: String,
    val atMillis: Long,
)

data class AgentResult(
    val taskId: String,
    val agentId: String,
    val success: Boolean,
    val output: JsonElement?,
    val error: String? = null,
)

/** Something an agent produced (a summary, a draft). The content is encrypted at rest. */
data class AgentArtifact(
    val id: String,
    val taskId: String,
    val name: String,
    val mimeType: String,
    val content: String,
    val createdAtMillis: Long,
)

/** Everything an agent is given when it starts. Phase 5 fills in more; today it carries the scoped state. */
data class AgentExecutionContext(
    val task: AgentTask,
    val state: SharedStateAccess,
)

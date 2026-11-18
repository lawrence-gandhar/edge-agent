package com.personal.edgeagent.domain.state

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put

/**
 * Something that happened, for the UI and for history. Events carry identifiers and counters only, never values or
 * message text, so they can be stored and shown without protection.
 */
sealed interface DomainEvent {
    val type: String

    /** The fields beyond [type]; the one place the wire format is defined. */
    fun payload(): JsonObject

    data class TaskAssigned(val taskId: String, val agentId: String) : DomainEvent {
        override val type: String get() = "task.assigned"
        override fun payload() = buildJsonObject { put("taskId", taskId); put("agentId", agentId) }
    }

    data class TaskCompleted(val taskId: String, val agentId: String, val success: Boolean) : DomainEvent {
        override val type: String get() = "task.completed"
        override fun payload() =
            buildJsonObject { put("taskId", taskId); put("agentId", agentId); put("success", success) }
    }

    data class StateUpdated(
        val scope: String,
        val key: String,
        val version: Long,
        val updatedBy: String,
    ) : DomainEvent {
        override val type: String get() = "state.updated"
        override fun payload() = buildJsonObject {
            put("scope", scope)
            put("key", key)
            put("version", version)
            put("updatedBy", updatedBy)
        }
    }

    data class ApprovalRequested(val approvalId: String, val toolName: String) : DomainEvent {
        override val type: String get() = "approval.requested"
        override fun payload() = buildJsonObject { put("approvalId", approvalId); put("toolName", toolName) }
    }

    data class ApprovalResolved(val approvalId: String, val status: String) : DomainEvent {
        override val type: String get() = "approval.resolved"
        override fun payload() = buildJsonObject { put("approvalId", approvalId); put("status", status) }
    }

    data class ExecutionFailed(val taskId: String, val reason: String) : DomainEvent {
        override val type: String get() = "execution.failed"
        override fun payload() = buildJsonObject { put("taskId", taskId); put("reason", reason) }
    }
}

/** An event as stored: a sequence number gives every reader the same total order. */
data class StoredEvent(val sequence: Long, val atMillis: Long, val event: DomainEvent)

/** Turns a stored type and payload back into an event; unknown types return null and are skipped by the caller. */
object DomainEventCodec {
    fun decode(type: String, payload: JsonObject): DomainEvent? = when (type) {
        "task.assigned" -> DomainEvent.TaskAssigned(text(payload, "taskId"), text(payload, "agentId"))
        "task.completed" -> DomainEvent.TaskCompleted(
            text(payload, "taskId"), text(payload, "agentId"), payload.getValue("success").jsonPrimitive.boolean,
        )
        "state.updated" -> DomainEvent.StateUpdated(
            text(payload, "scope"), text(payload, "key"), payload.getValue("version").jsonPrimitive.long,
            text(payload, "updatedBy"),
        )
        "approval.requested" -> DomainEvent.ApprovalRequested(text(payload, "approvalId"), text(payload, "toolName"))
        "approval.resolved" -> DomainEvent.ApprovalResolved(text(payload, "approvalId"), text(payload, "status"))
        "execution.failed" -> DomainEvent.ExecutionFailed(text(payload, "taskId"), text(payload, "reason"))
        else -> null
    }

    private fun text(payload: JsonObject, name: String): String = payload.getValue(name).jsonPrimitive.content
}

package com.personal.edgeagent.execution.engine

import com.personal.edgeagent.core.common.TimeProvider
import com.personal.edgeagent.domain.agent.NodeResult
import com.personal.edgeagent.domain.agent.NodeStatus
import com.personal.edgeagent.domain.agent.NodeView
import com.personal.edgeagent.domain.agent.PlanNode
import com.personal.edgeagent.domain.recovery.ProcessIdentity
import com.personal.edgeagent.domain.state.AgentArtifact
import com.personal.edgeagent.domain.state.AgentTask
import com.personal.edgeagent.domain.state.ArtifactStore
import com.personal.edgeagent.domain.state.DomainEvent
import com.personal.edgeagent.domain.state.TaskStatus
import com.personal.edgeagent.execution.state.EventPublisher
import com.personal.edgeagent.domain.state.TaskStore
import kotlinx.serialization.json.JsonObject
import java.util.concurrent.ConcurrentHashMap

/** Where one node sits in the run: its place in the plan and in the delegation chain. */
data class NodePlace(
    val rootPlanId: String,
    val planId: String,
    val node: PlanNode,
    val depth: Int,
    val parentTaskId: String?,
) {
    val taskId: String get() = "$planId:${node.nodeId}"
}

/**
 * Records a node's life in three places at once: the task row, the event stream and the monitor. A failure to
 * write history never stops a run; the monitor and the returned result still tell the truth for this session.
 */
class NodeRecorder(
    private val tasks: TaskStore,
    private val events: EventPublisher,
    private val monitor: RunStateHolder,
    private val time: TimeProvider,
    private val owner: ProcessIdentity = ProcessIdentity { LOCAL_OWNER },
    /** Where a node's output is kept so a restarted run can reuse it; when null, outputs are not stored. */
    private val artifacts: ArtifactStore? = null,
) {
    private val last = ConcurrentHashMap<String, TaskStatus>()

    /**
     * Writes the new tasks. Nodes in [restored] finished before a restart: they are shown as they ended and their
     * stored rows are left alone.
     */
    suspend fun created(places: List<NodePlace>, restored: Map<String, NodeResult> = emptyMap()) {
        monitor.add(places.first().rootPlanId, places.map { viewOf(it, restored[it.node.nodeId]) })
        places.filter { it.node.nodeId !in restored }.forEach { place ->
            last[place.taskId] = TaskStatus.PENDING
            tasks.upsert(taskOf(place, TaskStatus.PENDING))
            events.publish(DomainEvent.TaskAssigned(place.taskId, place.node.agentId))
        }
    }

    suspend fun started(place: NodePlace) = change(place, NodeStatus.RUNNING, null, attempts = 1)

    suspend fun finished(
        place: NodePlace,
        status: NodeStatus,
        message: String?,
        attempts: Int,
        startedAt: Long?,
        output: JsonObject? = null,
    ) {
        val took = startedAt?.let { time.now().toEpochMilli() - it }
        change(place, status, message, attempts, took)
        if (status == NodeStatus.SUCCEEDED && output != null) keep(place, output)
        events.publish(DomainEvent.TaskCompleted(place.taskId, place.node.agentId, status == NodeStatus.SUCCEEDED))
        if (status != NodeStatus.SUCCEEDED) events.publish(DomainEvent.ExecutionFailed(place.taskId, status.name))
    }

    private suspend fun change(
        place: NodePlace,
        status: NodeStatus,
        message: String?,
        attempts: Int,
        took: Long? = null,
    ) {
        val to = status.toTaskStatus()
        last[place.taskId]?.let { TaskStateMachine.require(it, to) }
        last[place.taskId] = to
        monitor.update(place.rootPlanId, place.taskId) {
            it.copy(status = status, message = message, attempts = attempts, durationMillis = took)
        }
        tasks.upsert(taskOf(place, to))
    }

    /** A step's output, encrypted with its task, is what lets a restarted run carry on without repeating the step. */
    private suspend fun keep(place: NodePlace, output: JsonObject) {
        val now = time.now().toEpochMilli()
        val stored = AgentArtifact(outputId(place.taskId), place.taskId, OUTPUT_NAME, JSON_TYPE, output.toString(), now)
        artifacts?.insert(stored)
    }

    private fun viewOf(place: NodePlace, restored: NodeResult? = null) = NodeView(
        taskId = place.taskId,
        parentTaskId = place.parentTaskId,
        nodeId = place.node.nodeId,
        agentId = place.node.agentId,
        depth = place.depth,
        dependsOn = place.node.dependsOn,
        status = restored?.status ?: NodeStatus.PENDING,
        message = restored?.message,
    )

    private fun taskOf(place: NodePlace, status: TaskStatus): AgentTask {
        val now = time.now().toEpochMilli()
        return AgentTask(
            id = place.taskId,
            planId = place.rootPlanId,
            parentId = place.parentTaskId,
            agentId = place.node.agentId,
            goal = place.node.params.toString(),
            status = status,
            createdAtMillis = now,
            updatedAtMillis = now,
            ownerProcess = owner.id(),
        )
    }

    companion object {
        const val OUTPUT_NAME = "output"
        const val JSON_TYPE = "application/json"
        private const val LOCAL_OWNER = "local"

        fun outputId(taskId: String) = "$taskId:$OUTPUT_NAME"
    }

    private fun NodeStatus.toTaskStatus(): TaskStatus = when (this) {
        NodeStatus.PENDING -> TaskStatus.PENDING
        NodeStatus.RUNNING -> TaskStatus.RUNNING
        NodeStatus.SUCCEEDED -> TaskStatus.SUCCEEDED
        NodeStatus.FAILED -> TaskStatus.FAILED
        NodeStatus.SKIPPED -> TaskStatus.SKIPPED
        NodeStatus.CANCELLED -> TaskStatus.CANCELLED
        NodeStatus.TIMED_OUT -> TaskStatus.TIMED_OUT
    }
}

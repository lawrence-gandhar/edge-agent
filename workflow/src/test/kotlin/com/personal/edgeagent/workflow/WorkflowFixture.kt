package com.personal.edgeagent.workflow

import com.personal.edgeagent.core.testing.FakeApprovalRequester
import com.personal.edgeagent.core.testing.FakeIdGenerator
import com.personal.edgeagent.core.testing.FakeProcessIdentity
import com.personal.edgeagent.core.testing.FakeTimeProvider
import com.personal.edgeagent.core.testing.InMemoryArtifactStore
import com.personal.edgeagent.core.testing.InMemoryEventStore
import com.personal.edgeagent.core.testing.InMemorySharedStateStore
import com.personal.edgeagent.core.testing.InMemoryTaskStore
import com.personal.edgeagent.core.testing.InMemoryToolJournal
import com.personal.edgeagent.core.testing.InMemoryWorkflowRepository
import com.personal.edgeagent.core.testing.InMemoryWorkflowRunStore
import com.personal.edgeagent.domain.Capability
import com.personal.edgeagent.domain.agent.CapabilityGate
import com.personal.edgeagent.domain.agent.ToolEffects
import com.personal.edgeagent.domain.security.JournalStatus
import com.personal.edgeagent.domain.tools.ToolCall
import com.personal.edgeagent.domain.tools.ToolInvoker
import com.personal.edgeagent.domain.tools.ToolResult
import com.personal.edgeagent.execution.engine.AgentExecutionEngine
import com.personal.edgeagent.execution.engine.DagValidator
import com.personal.edgeagent.execution.engine.EngineParts
import com.personal.edgeagent.execution.engine.NodeRecorder
import com.personal.edgeagent.execution.engine.NodeRunner
import com.personal.edgeagent.execution.engine.RunStateHolder
import com.personal.edgeagent.execution.state.CasUpdater
import com.personal.edgeagent.execution.state.EventPublisher
import com.personal.edgeagent.execution.state.LiveStateHolder
import com.personal.edgeagent.execution.state.SharedStateManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.serialization.json.JsonNull

/** What survives "the app stopped": every store. A second [WorkflowFixture] over the same stores is the next start. */
class Stores {
    val time = FakeTimeProvider()
    val tasks = InMemoryTaskStore()
    val artifacts = InMemoryArtifactStore(tasks)
    val journal = InMemoryToolJournal()
    val events = InMemoryEventStore()
    val shared = InMemorySharedStateStore()
    val runs = InMemoryWorkflowRunStore()
    val repository = InMemoryWorkflowRepository()
}

/** The real engine, runner, recovery and workflow service over in-memory stores and the demo agent. */
class WorkflowFixture(
    scope: CoroutineScope,
    clock: () -> Long,
    val stores: Stores = Stores(),
    processName: String = "process-1",
    /** Tools that are safe to repeat; everything else (including the demo marker) is not. */
    idempotentTools: Set<String> = setOf("read.thing"),
) {
    val owner = FakeProcessIdentity(processName)
    val approvals = FakeApprovalRequester()
    val toolCalls = mutableListOf<ToolCall>()

    /** Records each call in the journal the way the real tool runner does, so recovery has something to read. */
    private val tools = ToolInvoker { call ->
        toolCalls += call
        stores.journal.begin(call.idempotencyKey, call.toolName, "digest", 0L)
        stores.journal.finish(call.idempotencyKey, JournalStatus.COMPLETED, "ok", 0L)
        ToolResult.Success(JsonNull)
    }
    val monitor = RunStateHolder()
    val effects = ToolEffects { it in idempotentTools }
    private val agents = WorkflowAgents(approvals)

    private val publisher = EventPublisher(stores.events, stores.time)
    private val state = SharedStateManager(
        stores.shared, CasUpdater(stores.shared), publisher, LiveStateHolder(stores.shared, stores.tasks), stores.time,
    )
    private val gate = CapabilityGate { _: Capability -> true }

    private val parts = EngineParts(
        catalog = agents,
        validator = DagValidator(agents, gate),
        runner = NodeRunner(effects),
        recorder = NodeRecorder(stores.tasks, publisher, monitor, stores.time, owner, stores.artifacts),
        state = state,
        tools = tools,
        clock = clock,
        guard = ConditionEvaluator,
    )
    val engine = AgentExecutionEngine(parts, monitor)

    val runner = WorkflowRunner(
        engine, engine, stores.runs, owner, stores.time, FakeIdGenerator("run"), scope,
    )
    val service = WorkflowService(
        stores.repository, stores.runs, runner, DagValidator(agents, gate), RunReviews(stores.tasks, stores.runs),
    )
    val recovery = recoveryCoordinator(
        stores.tasks, stores.artifacts, stores.journal, stores.runs, runner, effects, owner,
    )
}

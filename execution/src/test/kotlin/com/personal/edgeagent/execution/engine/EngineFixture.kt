package com.personal.edgeagent.execution.engine

import com.personal.edgeagent.core.testing.FakeTimeProvider
import com.personal.edgeagent.core.testing.FakeToolInvoker
import com.personal.edgeagent.core.testing.InMemoryEventStore
import com.personal.edgeagent.core.testing.InMemorySharedStateStore
import com.personal.edgeagent.core.testing.InMemoryTaskStore
import com.personal.edgeagent.domain.Capability
import com.personal.edgeagent.domain.agent.CapabilityGate
import com.personal.edgeagent.domain.agent.ToolEffects
import com.personal.edgeagent.domain.tools.ToolCall
import com.personal.edgeagent.execution.mock.ConcurrencyProbe
import com.personal.edgeagent.execution.mock.EchoAgent
import com.personal.edgeagent.execution.mock.MockCatalog
import com.personal.edgeagent.execution.state.CasUpdater
import com.personal.edgeagent.execution.state.EventPublisher
import com.personal.edgeagent.execution.state.LiveStateHolder
import com.personal.edgeagent.execution.state.SharedStateManager

/** The real engine over in-memory stores and the scripted agents, on whatever clock the test passes in. */
class EngineFixture(
    clock: () -> Long,
    idempotentTools: Set<String> = setOf("read.thing"),
    agentBudget: kotlinx.coroutines.flow.StateFlow<Int>? = null,
) {
    val time = FakeTimeProvider()
    val probe = ConcurrencyProbe(clock)
    val tasks = InMemoryTaskStore()
    val eventStore = InMemoryEventStore()
    val monitor = RunStateHolder()
    val tools = FakeToolInvoker()
    val toolCalls = mutableListOf<ToolCall>()
    var unavailable: Set<Capability> = emptySet()

    private val store = InMemorySharedStateStore()
    private val events = EventPublisher(eventStore, time)
    val state = SharedStateManager(store, CasUpdater(store), events, LiveStateHolder(store, tasks), time)
    val catalog = MockCatalog.standard(probe)

    private val parts = EngineParts(
        catalog = catalog,
        validator = DagValidator(catalog, CapabilityGate { it !in unavailable }),
        runner = NodeRunner(ToolEffects { it in idempotentTools }),
        recorder = NodeRecorder(tasks, events, monitor, time),
        state = state,
        tools = tools,
        clock = clock,
        agentBudget = agentBudget,
    )

    val engine = AgentExecutionEngine(parts, monitor)

    /** What the echo agent was given for a node, to check exactly what a chain passed on. */
    fun echoInput(nodeId: String) = (catalog.find("echo") as EchoAgent).received.first { it.nodeId == nodeId }

    init {
        tools.handler = { call ->
            toolCalls += call
            com.personal.edgeagent.domain.tools.ToolResult.Success(kotlinx.serialization.json.JsonNull)
        }
    }
}

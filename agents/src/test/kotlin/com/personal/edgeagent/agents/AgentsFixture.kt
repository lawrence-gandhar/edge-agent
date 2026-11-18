package com.personal.edgeagent.agents

import com.personal.edgeagent.ai.runtime.AgentRuntimeAdapter
import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.ai.runtime.InferenceGenerator
import com.personal.edgeagent.ai.runtime.InferenceRequest
import com.personal.edgeagent.ai.runtime.InferenceResult
import com.personal.edgeagent.ai.runtime.ModelTool
import com.personal.edgeagent.ai.runtime.NativeRuntimeAdapter
import com.personal.edgeagent.ai.runtime.ToolDescriber
import com.personal.edgeagent.core.testing.FakeApprovalRequester
import com.personal.edgeagent.core.testing.FakeIdGenerator
import com.personal.edgeagent.core.testing.FakeTimeProvider
import com.personal.edgeagent.core.testing.FakeWorkflowPlans
import com.personal.edgeagent.core.testing.InMemoryAgentConfigStore
import com.personal.edgeagent.core.testing.InMemoryEventStore
import com.personal.edgeagent.core.testing.InMemorySharedStateStore
import com.personal.edgeagent.core.testing.InMemoryTaskStore
import com.personal.edgeagent.domain.Capability
import com.personal.edgeagent.domain.agent.AdapterInfo
import com.personal.edgeagent.domain.agent.Agent
import com.personal.edgeagent.domain.agent.AgentConfig
import com.personal.edgeagent.domain.agent.AgentSetting
import com.personal.edgeagent.domain.agent.CapabilityGate
import com.personal.edgeagent.domain.agent.ToolEffects
import com.personal.edgeagent.domain.tools.ToolCall
import com.personal.edgeagent.domain.tools.ToolInvoker
import com.personal.edgeagent.domain.tools.ToolInvokerFactory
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
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Settings backed by the real repository over an in-memory store, so tests exercise the real merge rules. */
fun testSettings(scope: CoroutineScope, configs: List<AgentConfig> = emptyList()): AgentSettingsRepository =
    AgentSettingsRepository(
        AgentDescriptors.all,
        InMemoryAgentConfigStore(configs),
        scope,
        listOf(AdapterInfo("native", "Native loop", true, ""), AdapterInfo("off", "Off", false, "not here")),
    )

/** An invoker that enforces its allow-list the way the real scoped invoker does, then answers from [handler]. */
class ScopedFake(
    private val allowed: Set<String>,
    private val handler: (ToolCall) -> ToolResult,
    private val log: MutableList<ToolCall>,
) : ToolInvoker {
    override suspend fun invoke(call: ToolCall): ToolResult {
        log += call
        return if (call.toolName in allowed) handler(call) else ToolResult.Denied("not granted: ${call.toolName}")
    }
}

/** Hands out [ScopedFake]s and records what each agent asked for, so least privilege is checked, not assumed. */
class FakeInvokerFactory : ToolInvokerFactory {
    val calls = mutableListOf<ToolCall>()
    val grants = mutableListOf<Triple<String, String, Set<String>>>()
    var handler: (ToolCall) -> ToolResult = { ToolResult.Success(JsonNull) }

    override fun forAgent(taskId: String, agentId: String, allowedTools: Set<String>): ToolInvoker {
        grants += Triple(taskId, agentId, allowedTools)
        return ScopedFake(allowedTools, { handler(it) }, calls)
    }
}

/** A model that answers from a script and remembers what it was asked. */
class ScriptedModel(private val replies: ArrayDeque<String> = ArrayDeque()) : InferenceGenerator {
    val requests = mutableListOf<InferenceRequest>()
    var unavailable: String? = null

    /** How many of the first calls fail before the model starts answering. */
    var failFirst: Int = 0

    fun say(vararg text: String) = replies.addAll(text)

    override suspend fun generate(request: InferenceRequest): InferenceResult {
        requests += request
        val unusable = unavailable
        return when {
            unusable != null -> InferenceResult.Unavailable(unusable)
            requests.size <= failFirst -> InferenceResult.Failed(AppError.Unknown("model crashed"))
            else -> InferenceResult.Text(replies.removeFirstOrNull() ?: "OK", usage = null)
        }
    }
}

val describer = ToolDescriber { names -> names.sorted().map { ModelTool(it, "tool $it", JsonObject(emptyMap())) } }

fun notificationsJson(vararg items: JsonObject): JsonArray = JsonArray(items.toList())

fun anItem(
    key: String,
    app: String = "Chat",
    title: String = "Sam",
    text: String = "Are you free tonight?",
    canReply: Boolean = true,
): JsonObject = buildJsonObject {
    put("key", key)
    put("app", app)
    put("title", title)
    put("text", text)
    put("canReply", canReply)
}

/** Everything the agent tests share: the real engine, the real settings, a scripted model and fake tool access. */
class AgentsFixture(scope: CoroutineScope, clock: () -> Long, configs: List<AgentConfig> = emptyList()) {
    val settings = testSettings(scope, configs)
    val invokers = FakeInvokerFactory()
    val model = ScriptedModel()
    val approvals = FakeApprovalRequester()
    val plans = FakeWorkflowPlans()
    var unavailable: Set<Capability> = setOf()

    val kit = SpecialistKit(
        settings = settings,
        adapters = AdapterSelector(listOf<AgentRuntimeAdapter>(NativeRuntimeAdapter(model)), "native"),
        describer = describer,
        approvals = approvals,
        ids = FakeIdGenerator("req"),
    )

    val agents: List<Agent> = listOf(
        DeviceManagementAgent(kit), NotificationIntelligenceAgent(kit), AppIntegrationAgent(kit),
        AndroidAutomationAgent(kit), SecurityAgent(kit), WorkflowAgent(kit, plans),
    )
    val catalog = SpecialistCatalog(agents, settings)
    val gate = CapabilityGate { it !in unavailable }
    val validator = DagValidator(catalog, gate)

    private val time = FakeTimeProvider()
    private val tasks = InMemoryTaskStore()
    private val store = InMemorySharedStateStore()
    private val events = EventPublisher(InMemoryEventStore(), time)
    private val state = SharedStateManager(store, CasUpdater(store), events, LiveStateHolder(store, tasks), time)
    val monitor = RunStateHolder()

    val engine = AgentExecutionEngine(
        EngineParts(
            catalog = catalog,
            validator = validator,
            runner = NodeRunner(ToolEffects { it == "device.status" || it == "notifications.read" }),
            recorder = NodeRecorder(tasks, events, monitor, time),
            state = state,
            tools = FakeInvokerFactory().forAgent("t", "engine", emptySet()),
            clock = clock,
            toolsFor = { task -> invokers.forAgent(task.id, task.agentId, grantFor(task.agentId)) },
        ),
        monitor,
    )

    private fun grantFor(agentId: String): Set<String> =
        if (agentId in AgentDescriptors.all.map { it.id }) settings.settingFor(agentId).tools else emptySet()

    fun setting(agentId: String): AgentSetting = settings.settingFor(agentId)

    fun ids(): FakeIdGenerator = FakeIdGenerator("id")

    val builder get() = PlanBuilder(FakeIdGenerator("plan"))

    fun text(value: String) = JsonPrimitive(value)
}

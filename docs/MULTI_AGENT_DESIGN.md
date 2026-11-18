# Multi-Agent Design

**Modules:** `:domain` (contracts), `:agents` (implementations), `:core:testing` (mock agents) · **Phases:** 5 (contracts + mocks), 7 (real agents)

## 1. Agent contract

```kotlin
interface Agent {
    val descriptor: AgentDescriptor
    suspend fun execute(input: AgentInput, context: AgentExecutionContext): AgentResult
}

data class AgentDescriptor(
    val id: AgentId,
    val displayName: String,
    val purpose: String,                       // used by the supervisor for selection
    val requiredCapabilities: Set<Capability>,
    val allowedTools: Set<String>,             // tool names; the registry filters by this
    val inputSchema: JsonSchema,
    val outputSchema: JsonSchema,
    val usesInference: Boolean,
)
```

- `AgentInput` holds only the **structured outputs of dependency nodes** plus the node's own parameters. It never contains whole conversation histories (spec §7.2).
- An agent sees only `AgentExecutionContext`: its input, a **scoped** state accessor, a `ToolInvoker` limited to `allowedTools`, a budget (time, tool calls, delegation depth) and a logger. It never gets an Android `Context`.

## 2. Registration and extensibility
`AgentCatalog` collects agents through a Hilt multibinding (`@IntoSet Agent`). To add an agent you add one class plus one `@Binds @IntoSet` line. No existing agent changes (spec §6.2: "addable without changing existing agents").

The user can enable or disable agents and set their prompts, tools and concurrency in Agent Management. These settings are stored as `AgentConfig` rows. `AgentCatalog.active()` merges the descriptor with the config. A config can only **narrow** `allowedTools`, never widen it.

## 3. Supervisor Agent

```mermaid
sequenceDiagram
    participant UI
    participant SUP as SupervisorAgent
    participant CAP as DeviceCapabilityManager
    participant PL as Planner (LLM or rule)
    participant DV as DagValidator
    participant ENG as AgentExecutionEngine
    UI->>SUP: UserRequest(text)
    SUP->>CAP: snapshot()
    SUP->>PL: plan(request, availableAgents, capabilities)
    PL-->>SUP: ExecutionPlan (JSON, schema-validated)
    SUP->>DV: validate(plan)  // cycles, depth, unknown agents, capabilities
    SUP->>ENG: run(plan)
    ENG-->>SUP: Flow<ExecutionEvent> + PlanResult
    SUP-->>UI: Aggregated result
```

Each supervisor responsibility is split into its own single-purpose class:

| Responsibility | Class |
|---|---|
| Intent → plan | `TaskPlanner` (interface). `RuleBasedPlanner` matches deterministic keywords/templates (Phase 5/7, no LLM); `LlmPlanner` is used in Phase 7 |
| Choose agents | `AgentSelector` (descriptor `purpose` + capability filter) |
| Validate plan | `DagValidator` (shared with the workflow engine) |
| Run plan | `AgentExecutionEngine` (Phase 5) |
| Aggregate results | `ResultAggregator` (pure) |
| Failure policy | `FailurePolicy` (retry eligible / skip / abort) |

The supervisor **never** calls tools or Android APIs. The planner tries the deterministic path first (spec rule 26). The LLM planner is used only when no template matches.

## 4. Specialist agents (Phase 7)

| Agent | Allowed tools | Uses inference |
|---|---|---|
| `AndroidAutomationAgent` | `screen.read`, `ui.click`, `ui.input`, `ui.global_action` | Yes (element choice) |
| `NotificationIntelligenceAgent` | `notifications.read`, `notifications.reply`, `notifications.dismiss` | Yes (categorise, summarise, draft) |
| `AppIntegrationAgent` | `app.open`, `sms.draft`, `alarm.set`, `web.search` | Optional (argument extraction) |
| `DeviceManagementAgent` | `device.status`, `volume.set`, `flashlight.toggle`, `settings.open` | No (deterministic) |
| `SecurityAgent` | none (advisory only) | Optional (explains risk in natural language) |
| `WorkflowAgent` | `workflow.run`, `workflow.status` | No |

**SecurityAgent is advisory.** It can add risk notes to the approval UI. It cannot change a `PolicyDecision`. The deterministic `PolicyEngine` is authoritative (spec §6.2, ADR-005).

## 5. Mock agents (Phase 5, `:core:testing` + debug source set for the dashboard demo)
`ScriptedAgent(id, behaviour: MockBehaviour)`, where `MockBehaviour` is one of:
`Succeed(output, delay)`, `Fail(error, delay)`, `Hang` (for timeout/cancel), `Echo` (passes its input through, for chain checks), `StateWriter(key, delta)` (concurrent shared-state writes), `Delegate(childPlan)` (for depth/loop limits).
These are reused unchanged by the Phase 7 regression tests.

## 6. Delegation
An agent may return `AgentResult.Delegate(subPlan)`. The engine runs the sub-plan as child tasks with `parentTaskId` set and `depth + 1`. Limits:
- `maxDelegationDepth` (default 3)
- Loop detection: refuse if the `(agentId, inputHash)` pair already appears on the ancestor chain
- Children inherit the parent's remaining budget, never a fresh one

## 7. Tests
Selector picks by capability, a disabled agent is never selected, config cannot widen tools, the supervisor rejects invalid plans, delegation limits, deterministic planner templates, and SecurityAgent cannot change the policy outcome.

## 8. Mock agents as built (Phase 5)
Eight deterministic agents in `:execution/mock` (not `:core:testing`, so the app's Engine Demo and the tests share one copy): `fast` (succeeds after `delayMillis`), `slow` (2 s default), `fail` (`message`, `retryable`, `failTimes` to fail the first N runs), `hang` (never finishes), `echo` (joins upstream `text`, adds `suffix`), `writer` (increments a plan-scoped key `times` times through the shared CAS loop), `delegator` (`selfLoop`, `recurse`, or a one-node child plan) and `tooling` (calls the tools in `tools`, then fails retryably `failTimes` times). Behaviour comes from node parameters, so one agent serves many tests. `ConcurrencyProbe` records peak concurrency and each node's start and end. These are reused unchanged by the Phase 7 regression tests.

## 9. As built in Phase 7

**Modules:** `:agents` (new, plain Kotlin over `:domain`, `:ai:runtime` and `:execution`), `:ai:framework-adk`, `:ai:framework-koog`, `:core:database` (`agent_configs`, schema 5), `:presentation` (Agent Management, Dashboard command bar), `:app` (`AgentsModule`).

**The six agents** (`AgentDescriptors`). Device Management and App Integration are deterministic (one `DirectToolAgent` shape: the plan's parameters become one tool call). Notification Intelligence summarises, drafts and sends (three modes). Android Automation reads the screen, then lets the model pick one control. Security Advisor adds risk notes only. Workflow is a placeholder, off by default, until Phase 8.

**Agents act only through their own invoker.** The engine builds each task's `ToolInvoker` (ADR-033) from the agent's current settings: a `ScopedToolInvoker` limited to that agent's tools, so the executor, audit log and approval flow are the ones every caller uses. A person can narrow an agent's tools (never widen them); the narrowing applies to the next run. A tool outside the grant is refused by the real pipeline and appears in the audit log as `NOT_ALLOWED`.

**Planning.** `RuleBasedPlanner` (fixed templates: status, notification summary, reply, flashlight, volume, alarm, open app, web search) runs first and needs no model; "Check my phone status and prepare a notification summary" becomes two independent steps. `LlmPlanner` runs only when no template matches: it lists the usable agents and what each takes, shows one worked example, and asks for one JSON plan. `PlanParser` reads it strictly (known agents, plain parameters, at most six steps, a valid id) after `JsonRepair` closes brackets the model left open (the local model dropped a closing brace in 6 of the first 11 test prompts; with the worked example and the repair it produced a valid plan for 11 of 11). The engine's `DagValidator` then checks the shape (cycles, capabilities). `AgentSelector` offers a model only agents that are on and whose device features are available now.

**The supervisor** (`SupervisorAgent`) refreshes what the device can do, plans, checks (agent switched off, model needed, invalid plan), asks `ModelReadiness` to load the local model if a step needs one and none is loaded, runs the plan on the one engine, and lets the pure `ResultAggregator` write the answer. It never calls a tool. `ModelNeed` decides per step whether a model is really needed (a reply with supplied text is not).

**Approval.** A step that needs approval (a reply) waits inside its node for the person to decide in the Approval Centre and then retries the very same call with the approval; the agent can read an approval's status but not change it (Konsist: agents never see the resolver). A declined or expired approval ends the step without sending. The Dashboard says while it waits and offers Stop, which cancels the whole plan.

**Prompt injection.** Notification and screen text reaches a model only inside a `<data>` block, with a system note that it is data, and (for notifications) in a turn that offers no tools, so text in a notification cannot make an agent call anything. The tests include a notification that says to turn on the flashlight and a model that obeys it: no call is made.

**Runtime adapters.** `NativeRuntimeAdapter` (Phase 6 loop), `AdkRuntimeAdapter` and `KoogRuntimeAdapter` all implement `AgentRuntimeAdapter.runTurn` over the same gateway and tool pipeline (ADR-032). Each agent can be set to any adapter in Agent Management; the default is the native loop.

**Settings** (`AgentSettingsRepository`): enabled, prompt, narrowed tools, concurrency 1 to 4 (a per-agent limiter), adapter. A change is visible to the next request the moment it is saved.

## 10. Deviations from the Phase 7 plan
See `docs/phases/PHASE_07_MULTI_AGENT_AI.md` section 14.

## 11. Phase 8: the Workflow agent and saved workflows
The Workflow agent (on by default, no tools, no model) runs a saved workflow by name inside a request: `run Morning Assistant workflow` is planned by a fixed rule (`run <name> workflow`, `start workflow <name>`) to one step that returns the workflow's compiled plan as a delegation. The engine runs it as a child plan, under the same delegation depth limit, with the same recording. It is not offered to the model planner. A workflow started from the Workflow Manager is a run of its own (it can be resumed after a restart); one run through this agent is part of the request (it cannot, L75).

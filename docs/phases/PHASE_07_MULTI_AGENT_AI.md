# Phase 7 — Multi-Agent AI Integration

## 1. Goal and exit gate
Connect local inference to the validated execution engine: a supervisor that plans, and specialist agents that act through tools. Add the ADK and Koog adapters.
**Exit gate:** *Demonstrate a complete multi-agent workflow on the emulator using local inference.*

## 2. Status
`AWAITING_APPROVAL`

## 3. Prerequisites
Phases 5 and 6 `APPROVED`.

## 4. Scope
**In:** `SupervisorAgent`, `TaskPlanner` (`RuleBasedPlanner`, `LlmPlanner`), `AgentSelector`, `FailurePolicy`, the six specialist agents (MULTI_AGENT_DESIGN §4), `AgentRuntimeAdapter` + `NativeRuntimeAdapter`, `AdkRuntimeAdapter`, `KoogRuntimeAdapter` (if compatible), agent configs (enable/disable, prompt, tools, concurrency, adapter), a Command bar on the Dashboard, and the Agent Management screen.
**Out:** Persisted reusable workflows and recovery (P8). Background execution (P9).

## 5. Gradle modules touched
New: `:ai:framework-adk`, `:ai:framework-koog`. Modified: `:agents`, `:presentation` (Dashboard command bar, Agents screen), `:app`, `:core:database` (agent_configs used).

## 6. Components
See MULTI_AGENT_DESIGN §3–4 and LLM_RUNTIME §5.

## 7. Reuse from earlier phases
- **`AgentExecutionEngine` unchanged** (P5). The supervisor only produces an `ExecutionPlan`. No new scheduler.
- `DagValidator` (P5) validates LLM-produced plans
- `ToolCallLoop`, `InferenceScheduler`, `ModelRouter` (P6) inside `NativeRuntimeAdapter`; frameworks reuse `ToolInvoker` (P3) for every tool
- `JsonSchemaGenerator` (P3) → ADK/Koog tool definitions
- Mock-agent scenario suite (P5) re-run as regression, plus mock specialists for deterministic supervisor tests
- `DeviceCapabilityManager` (P1) for capability-based selection

## 8. Implementation steps
1. `AgentRuntimeAdapter` interface + `NativeRuntimeAdapter`.
2. Deterministic specialists first: `DeviceManagementAgent`, `WorkflowAgent` (stub until P8), `AppIntegrationAgent` (rule-based argument extraction, LLM optional).
3. LLM-using specialists: `NotificationIntelligenceAgent` (categorise, summarise, draft → reply requires approval), `AndroidAutomationAgent` (screen JSON → choose element → act).
4. `SecurityAgent` (advisory notes only; a test proves it can't change decisions).
5. `RuleBasedPlanner` templates (e.g. "phone status + notification summary" → parallel plan) → `LlmPlanner` (plan JSON via schema + `DagValidator`) → `SupervisorAgent`.
6. `AdkRuntimeAdapter`: verify the ADK Kotlin 1.x Android artifact + LiteRT-LM backend API. Wrap tools so they call `ToolInvoker`.
7. `KoogRuntimeAdapter`: verify the Koog LiteRT executor. If it's incompatible (version conflict or missing tool support), document it and ship the adapter disabled with the reason, per spec "where compatible".
8. Agent Management screen; Dashboard command bar; Monitor shows agent outputs.
9. Compare the adapters on the same task (latency, success rate) and record the results to choose the default adapter.

## 9. Test plan
| Test | Level |
|---|---|
| Natural-language interpretation: rule templates exact; LLM planner with `FakeLlmProvider` scripted plans; real Gemma on a fixed prompt set (≥ 10 prompts, success rate recorded, not asserted at 100 %) | Unit + emulator |
| Agent selection by purpose/capability; disabled agent excluded | Unit |
| Parallel specialist execution: "Check my phone status and prepare a notification summary" → Device ∥ Notification → aggregate | Emulator E2E |
| Sequential delegation: Notification → classify → draft → security note → approval | Emulator E2E |
| Structured result aggregation schema | Unit |
| Tool calling through every adapter hits `ToolExecutor` (spy) | Unit |
| Approval enforcement: drafted reply waits for approval; the LLM can't approve | Unit + emulator |
| Failed inference → FailurePolicy (no blind retry of tool-performing nodes) | Unit |
| Failed tool execution surfaces in the aggregate | Unit |
| Offline operation of the full E2E | Emulator |
| Regression: Phase 5 A–E, Phase 3 security suite | All |

## 10. Acceptance criteria
- [x] The E2E multi-agent request completes on `Agent_API35` with local inference, offline, with screenshots (`acceptance-phase7.ps1`, screenshots `phase7-exit-gate`, `phase7-approved`, `phase7-status`)
- [x] Approval required and honoured for the reply step (device tests and acceptance: waits, sends only after approval, nothing when declined or stopped)
- [x] ADK adapter works through the local model (LiteRT-LM via the shared gateway, ADR-032); Koog works too (both pass the 12-case contract and ran with the real model)
- [x] Planner falls back to `Unavailable` (not cloud) when no model fits
- [x] All regression suites green (Phase 5 scenarios, Phase 3 security suite, Phase 6 model tests)

## 11. Physical-device validation pending
Gemini Nano-backed agents, real notification reply in third-party apps, accessibility automation across OEM apps, latency on device.

## 12. Risks and mitigations
| Risk | Mitigation |
|---|---|
| Small local models plan poorly | Rule-based planner first; LLM plan validated strictly; fixed templates for common intents |
| ADK/Koog APIs evolve | Isolated adapters; Native adapter as reference |
| Prompt injection from screen/notification text | Content delimited as data; all actions pass policy + approval (SECURITY_MODEL §6) |

## 13. Docs to update
MULTI_AGENT_DESIGN, LLM_RUNTIME (§5 adapter results), ARCHITECTURE_DECISIONS (ADR-002 → Accepted, default adapter ADR), TEST_RESULTS, KNOWN_LIMITATIONS, IMPLEMENTATION_STATUS.

## 14. Deviations from this plan (as built)
- **The frameworks drive a turn over this app's runtime; their own LiteRT-LM models are not used** (ADR-032). ADK's `LiteRtLmModel` and Koog's `LiteRTLLMClient` each load their own engine, a second copy of the weights outside the scheduler, and pin older LiteRT-LM versions. The adapters implement ADK's `Model` and Koog's `LLMClient` over `InferenceGateway`, and give each framework one tool per allowed tool whose body is a call to the turn's `ToolInvoker`. Both work; both pass the same 12-case contract as the native loop. Koog was compatible, so it ships enabled, not documented as incompatible.
- `AgentRuntimeAdapter` lives in `:ai:runtime`, not `:agents`, because the framework modules may not depend on `:agents`. The six agents, planners and supervisor live in the new `:agents` module.
- **The engine gained two small additive things** (ADR-033): an optional per-task invoker (`toolsFor`) so each agent has its own least-privilege invoker while the engine still records calls, and the Monitor shows a finished step's summary (in memory only). A step whose agent was switched off after validation now fails that step instead of throwing (found by a device test).
- The catalog is the list in `AgentsModule`, not a Hilt multibinding (`@IntoSet`) as MULTI_AGENT_DESIGN section 2 sketched; adding an agent is still one class and one line.
- Mock specialists for supervisor tests were not written: the supervisor tests run the real specialists with a scripted model and a fake tool layer, which also tests the specialists.
- Added beyond the plan: `ModelReadiness` (a model that unloaded itself is loaded again when a step needs it), `ModelNeed` (a reply with supplied text needs no model), a capability refresh before every request, `JsonRepair` for the model planner, `ScreenDigest` (the model sees a screen's labels, not its whole tree, which did not fit the window), a per-turn cap on executed tool calls, and a worked example in the planner prompt.
- **Defects found and fixed during the phase:** a retried step reused tool-call keys and was refused as a duplicate; agent settings were visible to the next request only after the database echoed them back; an agent switched off mid-plan crashed the engine; the automation prompt overflowed a 4,096-token window; a model that kept proposing actions was allowed five; the planner returned invalid JSON for 7 of 11 prompts. All have unit tests.
- Acceptance criteria are ticked in section 10 only for what ran on the emulator. Gemini Nano agents, real third-party apps and phone speed stay pending (L62, L67, L54).

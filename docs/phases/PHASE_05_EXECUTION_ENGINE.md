# Phase 5 — Agent Execution Engine (Mock Agents First)

## 1. Goal and exit gate
Build the single DAG execution engine and prove parallel, chained and hybrid execution, failure isolation and shared-state consistency **using deterministic mock agents only. No LLM.**
**Exit gate:** *All five scenarios must pass automated tests and be demonstrated through the emulator dashboard.* Only after approval may real LLM integration begin.

## 2. Status
`AWAITING_APPROVAL` (implemented and verified on API 35, 26 and 37, 2026-11-14). Only the owner can set `APPROVED`.

## 3. Prerequisites
Phase 4 `APPROVED` (state, events). Phase 3 (ToolInvoker for mock tool calls).

## 4. Scope
**In:** `Agent`, `AgentDescriptor`, `AgentInput`, `AgentExecutionContext` (complete), `ExecutionPlan`, `PlanNode`, `ExecutionLimits`, `RetryPolicy`, `DagValidator`, `ReadySetCalculator`, `NodeInputAssembler`, `OutputSchemaChecker`, `NodeRunner`, `AgentExecutionEngine`, delegation (depth + loop detection), cancellation, timeouts, concurrency limits, `ResultAggregator`, `AgentCatalog`, ≥ 5 `ScriptedAgent` configurations, the Execution Monitor screen (DAG view), and a debug Engine Demo with scenarios A–E.
**Out:** Supervisor/planner and real agents (P7), workflows (P8).

## 5. Gradle modules touched
`:execution` (engine packages), `:domain`, `:agents` (new: `AgentCatalog` only), `:core:testing` (mock agents, `ConcurrencyProbe`), `:presentation` (Monitor, Engine Demo), `:core:common` (`AdjustableSemaphore`).

## 6. Components
See PARALLEL_EXECUTION §2. Mock agents: MULTI_AGENT_DESIGN §5.

Mock agent set (minimum):
| Mock | Behaviour |
|---|---|
| `FastAgent` | Succeed, 100 ms |
| `SlowAgent` | Succeed, 2 s |
| `FailingAgent` | Fail (retryable flag configurable) |
| `HangingAgent` | Never completes (timeout/cancel) |
| `EchoAgent` | Output = transformed input (chain checks) |
| `StateWriterAgent` | CAS-increments a shared key N times |
| `DelegatingAgent` | Returns `Delegate(subPlan)` (depth/loop) |
| `ToolCallingMockAgent` | Calls a fake LOW tool and a non-idempotent tool through `ToolInvoker` (retry rules) |

## 7. Reuse from earlier phases
- `SharedStateManager`, `SharedStateAccess`, `CasUpdater`, `EventPublisher`, `LiveStateHolder` (P4). **The engine adds no state store of its own.**
- `ToolInvoker`/`ToolExecutor` + `tool_journal` (P3) for agent tool calls and the retry eligibility check
- `withRetry`, `withTimeoutResult`, `DispatcherProvider` (P1)
- `ArgumentValidator`'s JSON-schema subset (P3) is reused by `OutputSchemaChecker`. No second schema validator.
- `tasks`/`node_runs` tables (P4)

## 8. Implementation steps
1. Contracts in `:domain`.
2. `DagValidator` (cycles, unknown nodes, max nodes, capabilities via `DeviceCapabilityManager`).
3. `ReadySetCalculator` (pure), `NodeInputAssembler`, `OutputSchemaChecker`.
4. `AdjustableSemaphore` + `NodeRunner` (permit → timeout → retry policy with idempotency guard → run → schema check → persist).
5. `AgentExecutionEngine` with `supervisorScope`, dependents-of-failed → SKIPPED, cancellation, plan timeout, events.
6. Delegation: child tasks, `parentTaskId`, depth limit, `(agentId, inputHash)` ancestor loop check.
7. `ResultAggregator` (Success / PartialSuccess / Failed).
8. Mock agents + `ConcurrencyProbe` + plan builders in `:core:testing`.
9. Execution Monitor (live DAG, node status colours, outputs, failures, queue) + debug Engine Demo with scenarios A–E buttons.
10. Benchmarks: scheduling latency, parallel wall time vs sum, cancellation latency.

## 9. Test plan
| Test | Assertion |
|---|---|
| **A Parallel** | 3 × 1 s agents finish in ≈ 1 s virtual time; intervals overlap; 3 outputs aggregated |
| **B Chain** | A→B→C structured outputs passed exactly; no extra context |
| **C Hybrid** | Two branches merge into M; M starts after both |
| **D Failure isolation** | Failing node doesn't cancel siblings; dependents SKIPPED; PartialSuccess |
| **E Shared state** | 5 writers × 100 = 500 exactly |
| Cancellation | Plan cancel → all running nodes CANCELLED; persisted status correct |
| Timeout | Hanging node → TIMED_OUT at node timeout; plan timeout respected |
| Loop detection | Self-delegation rejected; depth > max rejected |
| Max concurrency | 10 nodes, cap 4 → observed max = 4 |
| Retry safety | Retryable failure retried; a node that made a non-idempotent tool call is **not** retried |
| Parent-child tracking | Child tasks carry `parentTaskId` and depth; Monitor shows the hierarchy |
| Invalid DAG | Cycle / unknown agent / missing capability rejected before any node runs |
| Emulator | Run A–E from Engine Demo on API 35; screenshots of the DAG at mid-run and completion; logcat timings; same A–E as instrumented tests |

## 10. Acceptance criteria
- [x] Scenarios A–E pass as unit tests (virtual time) **and** instrumented tests (real time, with tolerances)
- [x] All additional tests above pass
- [x] Scenarios are visibly demonstrated on the emulator dashboard (screenshots in TEST_RESULTS)
- [x] Benchmarks recorded as the baseline
- [x] No LLM code exists in any module touched

## 11. Physical-device validation pending
Real-time scheduling latency on the device (baseline comparison only).

## 12. Risks and mitigations
| Risk | Mitigation |
|---|---|
| Engine coordinator becomes complex | Split: ReadySet (pure), NodeRunner, Aggregator; coordinator only loops; complexity ≤ 10 enforced |
| Flaky real-time instrumented tests | Generous tolerances; overlap asserted via the probe, not wall clock alone |

## 13. Docs to update
PARALLEL_EXECUTION, MULTI_AGENT_DESIGN, TESTING (mock strategy as built), TEST_RESULTS (+ baseline), IMPLEMENTATION_STATUS, KNOWN_LIMITATIONS.

## 14. Deviations from this plan (as built)
- No `:agents` module: `AgentCatalog` is a `:domain` interface and the scripted catalog is in `:execution/mock`. The mock agents live there too (not `:core:testing`) so the Engine Demo and the tests share one copy.
- No `node_runs` table: nodes are `tasks` rows (statuses extended with SKIPPED and TIMED_OUT) plus events (L42).
- `OutputSchemaChecker` checks required keys only; the JSON-schema validator is in `:tools:registry`, which `:execution` must not import (L45).
- A plain `Semaphore` caps concurrency; `AdjustableSemaphore` waits for Phase 9 (L46).
- A sixth demo scenario W (watch and cancel) was added for the mid-run screenshot and cancel demonstration.
- The CAS retry bound default rose from 25 to 200 with a capped backoff, after scenario E lost 13 of 500 updates on a device.
- Architecture sources became Gradle test inputs (ADR-027) after the negative proof showed the cache could hide a violation.
- Real-time scheduling latency on a physical phone is not measured.

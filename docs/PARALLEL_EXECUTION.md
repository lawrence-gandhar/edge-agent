# Parallel Execution, Chaining and Hybrid DAGs

**Module:** `:execution` · **Phase:** 5 (validated only with mock agents), reused unchanged in 7–9

## 1. One model for all modes
Parallel, sequential and hybrid execution are all **one DAG executor**. The modes differ only in the shape of the edges. This avoids three code paths (DRY):

- Parallel = nodes with no edges between them
- Sequential chain = a linear path A→B→C
- Hybrid = any DAG
- Turn taking = `runsAfter` edges (Phase 20): a node starts once the nodes it names have *finished*, whatever their outcome, and gets none of their output. `dependsOn` still means "needs it, and is skipped if it failed". Use `runsAfter` when steps share one thing (the single Messages screen) and one failure must not cancel the others. Validated like `dependsOn` (unknown ids, self reference, cycles).

```kotlin
data class ExecutionPlan(val id: PlanId, val nodes: List<PlanNode>, val limits: ExecutionLimits)

data class PlanNode(
    val nodeId: NodeId,
    val agentId: AgentId,
    val dependsOn: Set<NodeId>,
    val priority: Int,
    val timeout: Duration,
    val retryPolicy: RetryPolicy,
    val requiredCapabilities: Set<Capability>,
    val outputSchema: JsonSchema,
    val approval: ApprovalRequirement,     // NONE | BEFORE_RUN | TOOL_LEVEL
    val params: JsonObject,
)

data class ExecutionLimits(
    val maxConcurrentAgents: Int = 4,
    val maxDelegationDepth: Int = 3,
    val maxNodes: Int = 32,
    val planTimeout: Duration = 5.minutes,
)
```

## 2. Components (one job each)

| Class | Job |
|---|---|
| `DagValidator` | Reject cycles (Kahn's algorithm), unknown agents/nodes, `maxNodes` overflow, unmet capabilities |
| `ReadySetCalculator` | Pure: given completed/failed sets, return runnable nodes ordered by priority |
| `NodeInputAssembler` | Builds `AgentInput` from dependency outputs (structured only) |
| `OutputSchemaChecker` | Validates agent output against `outputSchema` |
| `NodeRunner` | Runs one node: semaphore permit → timeout → retry → agent call → schema check |
| `AgentExecutionEngine` | Coordinates: loops ready sets, launches `NodeRunner`s, collects results, emits events |
| `ExecutionEventBus` | Emits `ExecutionEvent`s (SharedFlow + persisted, see SHARED_STATE) |

## 3. Execution algorithm

```
run(plan):
  DagValidator.validate(plan) or return Invalid
  supervisorScope {                               // failure isolation
    while (pending nonEmpty):
      ready = ReadySetCalculator.next(state)
      ready.forEach { launch { results[it] = NodeRunner.run(it) ; signal() } }
      await next completion signal
      mark dependents of FAILED nodes as SKIPPED (unless node marked continueOnFailure)
  }
  return ResultAggregator.aggregate(results)
```

- **`supervisorScope`**: one node's failure does not cancel its siblings (spec scenario D).
- **`Semaphore(maxConcurrentAgents)`** is acquired inside `NodeRunner`. Inference has a *separate* semaphore in `InferenceScheduler` (ADR-004).
- **Cancellation**: cancelling the plan's `Job` propagates to every running node. Nodes observe it at suspension points. A `NonCancellable` block is used only to persist the final status.
- **Timeouts**: per-node `withTimeout(node.timeout)`, and the whole plan is wrapped in `withTimeout(limits.planTimeout)`. A timeout becomes `AgentResult.TimedOut`.
- **Retries**: `withRetry(policy)` from `:core:common`. A node is retried **only if** its result is `retryable` **and** it performed no non-idempotent tool calls (spec rule 15: never blindly retry uncertain actions). `NodeRunner` tracks this through the `ToolInvoker` journal.
- **Loop detection and depth**: see MULTI_AGENT_DESIGN §6.

## 4. Result types

```kotlin
sealed interface AgentResult {
    data class Success(val output: JsonObject, val artifacts: List<AgentArtifact> = emptyList()) : AgentResult
    data class Failure(val error: AgentError, val retryable: Boolean) : AgentResult
    data class Delegate(val subPlan: ExecutionPlan) : AgentResult
    data object Cancelled : AgentResult
    data object TimedOut : AgentResult
}
enum class NodeStatus { PENDING, READY, RUNNING, SUCCEEDED, FAILED, SKIPPED, CANCELLED, TIMED_OUT, AWAITING_APPROVAL }
```

## 5. Mandatory scenarios (spec §22 Phase 5)

| ID | Scenario | Plan shape | Assertion |
|---|---|---|---|
| A | Parallel | 3 independent `Succeed(delay=1s)` | Virtual time ≈ 1s, not 3s. Recorded `[start,end]` intervals overlap. Aggregate has 3 outputs |
| B | Chain | `Echo` A → B → C | B's input equals A's output, and C's equals B's (structured equality) |
| C | Hybrid | (A1→A2) ∥ (B1) → M | M receives both branch outputs. M starts after both finish |
| D | Failure isolation | A `Fail`, B and C `Succeed`, D depends on A | B and C succeed, D is SKIPPED, the plan result is `PartialSuccess` |
| E | Shared state | 5 `StateWriter` agents increment the same key 100× | Final value = 500. Conflicts are retried, never lost |

Plus: cancellation (`Hang` + cancel → all nodes CANCELLED within 100 ms of virtual time), timeout (`Hang` + 2 s timeout → TIMED_OUT), concurrency cap (10 nodes with cap 4 → `maxObservedConcurrency == 4`), loop detection, and parent/child tracking.

## 6. Observability
Each node transition emits `ExecutionEvent(planId, nodeId, taskId, parentTaskId, agentId, status, timestamp, durationMs, error?)`. The Execution Monitor screen renders the DAG with node colours bound to `NodeStatus`.

## 7. As built (Phase 5)
- **Where:** contracts in `:domain/agent`, engine in `:execution/engine`, scripted agents and scenarios in `:execution/mock`, Monitor and Engine Demo in `:presentation`, wiring in `:app` (`EngineModule`).
- **One coordinator:** `PlanRun` owns the status map, outputs and results. Nodes run in their own coroutines inside `supervisorScope` and report through a channel (ADR-023). `ReadySetCalculator` is pure and picks the ready set by priority; `blocked` finds pending nodes that can never run because a dependency failed, so they are SKIPPED.
- **Per node (`NodeRunner`):** wait for a permit, then timeout, then `withRetry` (only when the agent says retryable and no unsafe tool was attempted, ADR-024), then the agent call, then the required-output-keys check (L45). Whatever an agent throws becomes a FAILED node, except cancellation.
- **Plan timeout and cancel:** the engine wraps the run in `withTimeoutResult`; on timeout every unfinished node is TIMED_OUT, on cancel CANCELLED, recorded in a `NonCancellable` block so the database and the monitor agree.
- **Delegation:** see ADR-025. Child plans share the root plan's state scope, limits and semaphore.
- **Recording:** `NodeRecorder` writes the task row, the event and the monitor view together. Events carry identifiers and the status name only; messages and parameters never reach an event.
- **Capabilities:** a plan naming a capability that is not available is INVALID before any node starts.
- **Observed on the emulator (API 35):** about 13 ms of engine cost per step including the database writes, 3 x 1 s steps in 1.05 s instead of 3.05 s, cancel in 31 ms (TEST_RESULTS has API 26 and 37).

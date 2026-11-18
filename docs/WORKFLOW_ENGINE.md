# Workflow Engine

**Module:** `:workflow` · **Phase:** 8 · **Reuses:** `:execution` engine (Phase 5), security pipeline (Phase 3)

## 1. Principle
A workflow is a **persisted, reusable template that compiles to an `ExecutionPlan`**. The workflow engine has **no scheduler of its own**. It reuses `AgentExecutionEngine`. That gives one execution path, one set of tests, and no way for workflows to skip security, because their tool calls go through the same `ToolExecutor`.

## 2. Definition model

```kotlin
@Serializable data class WorkflowDefinition(
    val id: WorkflowId, val name: String, val version: Int,
    val steps: List<WorkflowStep>, val trigger: WorkflowTrigger = WorkflowTrigger.Manual,
)
@Serializable data class WorkflowStep(
    val stepId: String, val agentId: AgentId, val dependsOn: Set<String> = emptySet(),
    val params: JsonObject = JsonObject(emptyMap()),
    val condition: StepCondition? = null,            // conditional execution
    val approvalCheckpoint: Boolean = false,
    val timeout: Duration = 60.seconds, val retry: RetryPolicy = RetryPolicy.None,
)
@Serializable sealed interface StepCondition {        // deterministic, no code eval
    data class OutputEquals(val stepId: String, val jsonPath: String, val value: JsonPrimitive) : StepCondition
    data class OutputExists(val stepId: String, val jsonPath: String) : StepCondition
    data class Not(val inner: StepCondition) : StepCondition
}
```

## 3. Components
| Class | Job |
|---|---|
| `WorkflowCompiler` | `WorkflowDefinition` → `ExecutionPlan` (step → `PlanNode`) |
| `ConditionEvaluator` | Pure evaluation of `StepCondition` against completed outputs. False → node SKIPPED |
| `WorkflowRunner` | Starts a run, persists the `WorkflowRun` row, delegates to the engine |
| `WorkflowRepository` | CRUD of definitions (Room, JSON column) |
| `ApprovalCheckpointAgent` | Built-in agent that suspends until an approval is resolved (Phase 3 `ApprovalManager`) |

Conditional nodes need one addition to the engine: an optional `PlanNode.guard`. The engine evaluates it through an injected `NodeGuard` interface, so the engine stays generic.

## 4. Built-in example: Morning Assistant
```mermaid
flowchart LR
    S[device.status] --> B[Briefing]
    N[notifications.read] --> C[Categorise] --> B
    B --> P[Present]
```
`device.status` and `notifications.read` run in parallel. `Categorise` depends on `notifications.read`, and `Briefing` merges both branches.

## 5. Run lifecycle
`CREATED → RUNNING → (AWAITING_APPROVAL ⇄ RUNNING) → SUCCEEDED | PARTIAL | FAILED | CANCELLED | INTERRUPTED`. `INTERRUPTED` is set during recovery (see TASK_RECOVERY).

## 6. Tests
Persistence round-trip, compile correctness, conditional skip, parallel nodes, cancellation, approval checkpoint blocks until resolved, approval denial ends the run, and a workflow cannot call a tool outside its agents' `allowedTools`.

## 7. As built (Phase 8)
- **Module:** `:workflow` (plain Kotlin). Models and the text form (`WorkflowCodec`, written by hand: the domain has no serialization plugin) are in `:domain`; storage is `workflows` and `workflow_runs` (Room v6, definitions encrypted).
- **`WorkflowCompiler`** (definition to plan, with its own checks: unique ids of letters, digits, dots, dashes; at most 20 steps; 1 to 5 attempts; conditions only on steps the step waits for; step ids may not end in `.approval`) and `ConditionEvaluator` (a `NodeGuard`). `WorkflowService` (save checks the workflow as hard as running it: it must compile and pass the engine's `DagValidator`, built-ins cannot be changed or deleted, a changed workflow gets the next version, an unchanged one keeps its version) and `WorkflowRunner` (writes the run row, hands the plan to the engine in the application scope, records how it ended; a run keeps its own copy of the definition it started with).
- **Run lifecycle:** `RUNNING` then `SUCCEEDED`, `PARTIAL`, `FAILED`, `CANCELLED` or `NEEDS_REVIEW`. `INTERRUPTED` exists for a run whose process died and is never final: recovery either resumes it or ends it. `AWAITING_APPROVAL` from the sketch was not added as a state: a checkpoint is a step that waits, shown as the step's own status.
- **Built-ins:** the Morning Assistant (`device` status and the notification summary, side by side) and the Recovery Demo (four demo steps: `prepare`, `wait`, `effect`, `finish`; nothing on the phone changes). The sketch's Categorise, Briefing and Present steps were not built: the notification agent already groups, and the screen shows each step's result (L70).
- **Demo agent and tool:** `demo.step` counts its runs in the run's shared state and, for `effect`, records one marker through the tool `demo.marker` (risk LOW, not safe to repeat, no effect on the device) before it waits. Only the demo agent is granted the tool. Neither is offered to the planner or to Agent Management.
- **Screens:** the Workflow Manager lists workflows (Run, Edit or Duplicate, Delete), shows recent runs with their steps while they change, cancels a run, and lists steps that need review. The editor is a structured form: name, description, steps (name, agent, settings as `name=value` lines, "runs after" chips, "ask me before this step runs", and a condition: always, only if equal, only if present, only if missing).

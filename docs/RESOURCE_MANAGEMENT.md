# Resource Management and Background Execution

**Modules:** `:execution` (scheduler limits), `:ai:runtime` (model lifecycle), `:app` (ResourceManager impl, AgentForegroundService, WorkManager) · **Phase:** 9 (limits exist from Phase 5/6 as constants)

## 1. Signals (event-driven, no polling loops)

| Signal | Source | API level |
|---|---|---|
| Available RAM / low-memory flag | `ActivityManager.getMemoryInfo` (read on demand) + `ComponentCallbacks2.onTrimMemory` | 26+ |
| Battery %, charging | `ACTION_BATTERY_CHANGED` sticky broadcast (read on demand) + `BatteryManager` | 26+ |
| Power save | `PowerManager.isPowerSaveMode` + `ACTION_POWER_SAVE_MODE_CHANGED` | 26+ |
| Thermal | `PowerManager.addThermalStatusListener` / `currentThermalStatus` | 29+ (26–28 → `UNKNOWN`) |
| Active inference / agents | Our own semaphores' counters | — |
| CPU | `Runtime.availableProcessors()` only. Per-process CPU usage is not reliably accessible, so it is documented rather than faked | — |

`ResourceMonitor` turns these into a `StateFlow<ResourceSnapshot>`. Listeners are registered only while the engine has active work or the dashboard is visible.

## 2. ResourcePolicy (pure)
```kotlin
data class ResourceBudget(val maxConcurrentAgents: Int, val maxConcurrentInference: Int, val allowModelLoad: Boolean, val allowBackgroundInference: Boolean)
fun ResourcePolicy.budgetFor(snapshot: ResourceSnapshot, userLimits: UserLimits): ResourceBudget
```
| Condition | Effect |
|---|---|
| Thermal ≥ SEVERE | Agents 1, inference 0 (queue holds), unload model |
| Thermal MODERATE | Agents 2, inference 1 |
| Battery < 15 % and not charging, or power save | Deferrable (background) tasks postponed; interactive allowed |
| Low memory / `TRIM_MEMORY_RUNNING_LOW` | Unload model, no new load until recovered |
| Normal | User-configured limits (defaults: agents 4, inference 1) |

The engine's semaphores become **resizable** (`AdjustableSemaphore` in `:core:common`, a single implementation), so a budget change affects only new acquisitions. Running nodes are never killed for budget reasons. Only the user's cancel or a timeout stops them.

## 3. Priorities
`InferencePriority` and node `priority`: `INTERACTIVE` > `USER_WORKFLOW` > `BACKGROUND`. Both queues use the same `PriorityDispatchQueue` helper.

## 4. AgentForegroundService (Phase 9)
- Type: `specialUse` (Android 14+), with `<property android:name="android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE" android:value="on-device AI agent task execution"/>`. On API 26–33 the type attribute is ignored and `FOREGROUND_SERVICE` applies.
- Permissions: `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE`, `POST_NOTIFICATIONS` (runtime, 33+).
- Started only from a **user-visible** action (Android 12+ background-start restrictions). The service is not a daemon. It runs while a plan is active and stops itself when the queue empties.
- Persistent notification: running task count, current step, and a Stop action.
- Android 15: `dataSync`/`mediaProcessing` FGS have a 6 h timeout; `specialUse` is not subject to it. This is verified in Phase 9 against the current docs and the behaviour recorded. **No guarantee of indefinite execution** (KNOWN_LIMITATIONS D6).
- Graceful shutdown: on Stop or `onTimeout`, cancel the plans → nodes persist their status as CANCELLED/INTERRUPTED → unload the model → `stopSelf()`.

## 5. WorkManager
- `RecoveryWorker` (one-time, on app start / boot via `RECEIVE_BOOT_COMPLETED`, if the user enables it).
- `ScheduledWorkflowWorker` for scheduled workflows. Constraints come from `ResourcePolicy` (battery not low, device idle optional). It does no inference unless the selected provider `supportsBackground`, which Gemini Nano never does.

## 6. Benchmarks (recorded per phase in TEST_RESULTS)
App cold start, scheduling latency (ready → running), parallel plan wall time vs sum of node times, Room op latency, PSS memory (`dumpsys meminfo`), model load time, tokens/s, cancellation latency, and `dumpsys batterystats` deltas where measurable.

## 7. Android rules verified for Phase 9 (checked against developer.android.com on 2026-11-14)
- **Type and permissions.** From Android 14 every foreground service declares a type and the permission for it. This app declares `android:foregroundServiceType="specialUse"`, `FOREGROUND_SERVICE` and `FOREGROUND_SERVICE_SPECIAL_USE`, and the free-text `PROPERTY_SPECIAL_USE_FGS_SUBTYPE` ("on-device AI agent task execution"), which the Play Console reviews. `specialUse` has no runtime prerequisite. On Android 8 to 13 only `FOREGROUND_SERVICE` applies; `startForeground` is then called without a type (a type that the older system does not know is refused).
- **No timeout for `specialUse`.** Android 15 gives `dataSync` and `mediaProcessing` a time limit and calls `Service.onTimeout(startId, fgsType)`; `specialUse` is not among them. `onTimeout` is implemented anyway and does the same as the Stop action, so a future rule change ends the work cleanly instead of in an ANR.
- **Starting from the background.** An app that targets Android 12 or later cannot start a foreground service from the background (`ForegroundServiceStartNotAllowedException`) except in listed cases: coming from a visible activity, tapping something in a notification, the user turning off battery optimisation, a boot receiver (not for the restricted types, and `specialUse` is not one of them), and a few more. A foreground service that needs a while-in-use permission (camera, microphone, location) cannot be created in the background at all; `specialUse` needs none.
- **WorkManager is not exempt.** A worker started by the system's job scheduler is not "visible", so it cannot start the service. The app therefore does not depend on it: a plan started by a worker runs inside the worker's own window (the system keeps the process alive while a worker runs, up to 10 minutes), and the refusal is logged. Measured on the emulator: "startForegroundService() not allowed due to mAllowStartForeground false", the scheduled workflow ran to the end regardless.

## 8. As built (Phase 9)
- **One limiter.** `PriorityGate` in `:core:common` replaced every other limit in the app: the engine's per-plan node gate (`kotlinx` `Semaphore` before), the inference scheduler's queue, the per-agent concurrency limiter, and the new plan scheduler. It is resizable while work runs (smaller means new work waits; running work is never stopped), hands out the lowest priority number first, is safe against cancellation, and can let one request through a closed gate when nothing else holds a permit (that is how a model is unloaded while new inference is held). A Konsist rule forbids building another semaphore. The plan said "AdjustableSemaphore"; the class is the same idea with a priority queue, so it replaces the queue helper as well.
- **Signals, no loops.** `AndroidResourceMonitor` listens: `ACTION_BATTERY_CHANGED`, `ACTION_POWER_SAVE_MODE_CHANGED`, `PowerManager.addThermalStatusListener` (Android 10 and later; below that heat reads as normal), `ComponentCallbacks2.onTrimMemory`. Charging is the "plugged" reading, not the status text (found on the emulator: the status text lagged an unplug). Memory has no "all clear" event, so low memory is read from the system whenever any event arrives, and a trim warning raises it until then. The listeners are registered once for the life of the process; they do nothing while nothing changes, so the plan's "only while work is active" was not needed. A Konsist rule forbids `while (true)`, `delay`, `Thread.sleep` and timers in the resource code.
- **Policy (pure).** `ResourcePolicy.budgetFor(snapshot, limits)` is the table in section 2, each condition only lowering what the person's limits allow; the worst wins. Severe or critical heat: one agent, inference held at zero, no model load, no scheduled work, model given back. Moderate heat: two agents, one inference. Low memory: model given back and not loaded. Battery under 15 percent and not charging, or battery saver: scheduled work waits (what a person asks for is never slowed by the battery).
- **Applying it.** `ResourceGovernor` combines the monitor and the person's limits into a `StateFlow<ResourceBudget>`. The engine follows the agent number while a plan runs (`EngineParts.agentBudget`); `AgentScheduler` sizes how many plans run at once and delays `BACKGROUND` plans; `ModelResourceGuard` unloads the model first (waiting for a reply in progress) and narrows the inference gate after; `ModelManager.load` refuses with the reason while the budget says no.
- **Priorities.** `PlanPriority` INTERACTIVE (the command bar) before USER_WORKFLOW (the Run button, recovery) before BACKGROUND (scheduled workflows). The priority travels in the coroutine context (`PlanPriorityElement`), so `ScheduledEngine` needs no extra parameter; it only wraps the engine, which stays the only executor.
- **Foreground service.** `ForegroundCoordinator` starts `AgentForegroundService` when the first plan begins; the service ends itself when the last one ends (stopping it from outside right after starting it makes Android raise "did not call startForeground": a crash found on the API 37 emulator). The service puts itself in the foreground in `onCreate` (Android needs that within seconds), shows "N tasks running - step (agent)" with a progress bar and a Stop action, and stops itself when the count reaches zero. Stop and `onTimeout` call `AgentShutdown`: cancel every plan (each records itself as cancelled), wait for them, unload the model. A service that ends for any other reason does not cancel plans: they belong to the app, not to the service (a defect found by the regression run).
- **Workers.** `RecoveryWorker` (the Phase 8 recovery, then waits until the work it resumed has ended), `ScheduledWorkflowWorker` (retries when the budget says scheduled work waits; otherwise starts the workflow as background work, waits for it, stops the run if the worker is stopped), `RetentionWorker` (daily, battery not low). WorkManager starts on demand with a worker factory, because the start-up library would run before the app's graph exists (the manifest removes only its initializer).
- **Restart.** `BootReceiver` is switched off in the manifest and switched on and off by the setting "Check for interrupted work after the phone restarts" (off by default), so with the setting off the system never starts the app at boot. It only enqueues `RecoveryWorker`.
- **Dashboard.** The Phone resources card: heat, battery, battery saver, memory, what is allowed at once, whether scheduled work waits, whether a model may be loaded, and the reason when the budget is not the full one.

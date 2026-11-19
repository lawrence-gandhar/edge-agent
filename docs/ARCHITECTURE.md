# Architecture

**Owner phase:** 0 (defined), refined every phase · **Related:** [ARCHITECTURE_DECISIONS](../ARCHITECTURE_DECISIONS.md), [CODING_STANDARDS](CODING_STANDARDS.md)

## 1. Purpose
This document defines the overall structure: layers, Gradle modules, dependency rules, runtime flow and the shared vocabulary of types that every other doc uses.

## 2. Layered runtime flow

```mermaid
flowchart TD
    U[User / Compose UI] --> SUP[Supervisor Agent]
    SUP -->|ExecutionPlan DAG| ENG[AgentExecutionEngine]
    ENG -->|parallel / sequential / hybrid| AG[Specialist Agents]
    ENG <--> SS[SharedStateManager]
    AG -->|ToolCall| REG[ToolRegistry]
    REG --> VAL[ArgumentValidator]
    VAL --> PERM[PermissionChecker]
    PERM --> RISK[RiskClassifier]
    RISK --> POL[PolicyEngine]
    POL --> APR[ApprovalManager]
    APR --> EXE[ToolExecutor]
    EXE --> NAT[Native Android Toolkit]
    NAT --> OS[(Android OS)]
    EXE --> AUD[AuditLogger]
    AG -. inference .-> INF[InferenceScheduler] --> RT[ModelRouter] --> LLM[LLMProvider: LiteRT-LM / Gemini Nano]
    SS --> DB[(Room + DataStore, encrypted fields)]
```

Key properties:
- The **supervisor plans**. It never calls Android APIs or tools directly.
- The **engine schedules**. It knows nothing about LLMs. Agents are opaque `Agent` implementations, so mock agents and real ones are interchangeable (Phase 5 → Phase 7).
- **Every** side effect goes through the tool pipeline. No agent holds an Android `Context`.
- Inference is a shared, rate-limited resource behind `InferenceScheduler`.

## 3. Module layout

```
android-agent/ (repo root = d:\android_apps\kotlin_ai_agents)
├── app/                     :app                 Application, MainActivity, NavHost, Hilt graph, AgentForegroundService
├── presentation/            :presentation        Compose screens (package per screen) + shared components
├── domain/                  :domain              Pure Kotlin models, interfaces, use cases
├── core/common/             :core:common         AppResult, error types, DispatcherProvider, TimeProvider, IdGenerator, Json (pure JVM)
├── core/platform/           :core:platform       Shared Android helpers: Sdk.atLeast, IntentLauncher, AppLabelResolver, Redactor
├── core/database/           :core:database       Room DB, entities, DAOs, migrations, EncryptedString converter
├── core/datastore/          :core:datastore      DataStore-backed settings repositories
├── core/security/           :core:security       FieldCipher (Keystore), PolicyEngine, RiskClassifier, ApprovalManager, AuditLogger
├── core/testing/            :core:testing        Fakes, fixtures, MainDispatcherRule, mock agents, test builders
├── tools/registry/          :tools:registry      AgentTool, ToolSpec, ToolResult, ToolRegistry, schema, ArgumentValidator, ToolExecutor
├── tools/accessibility/     :tools:accessibility AccessibilityAutomationService, UiTreeSerializer, NodeMatcher, tools
├── tools/appactions/        :tools:appactions    AppActionExecutor, IntentFactory, AppResolver, tools
├── tools/notifications/     :tools:notifications AgentNotificationListener, NotificationBuffer, tools
├── tools/systemcontrol/     :tools:systemcontrol SystemControlTools, VolumeMapper, DeviceStatusReader, tools
├── execution/               :execution           AgentExecutionEngine, DagValidator, NodeRunner, SharedStateManager, Recovery
├── workflow/                :workflow            WorkflowDefinition, WorkflowCompiler (→ ExecutionPlan), WorkflowRepository
├── agents/                  :agents              SupervisorAgent, specialist agents, AgentCatalog
├── ai/runtime/              :ai:runtime          LLMProvider, ModelManager, ModelRouter, InferenceScheduler, ToolCallLoop
├── ai/provider-litert/      :ai:provider-litert  LiteRT-LM adapter
├── ai/provider-gemini/      :ai:provider-gemini  ML Kit GenAI Prompt API adapter
├── ai/framework-adk/        :ai:framework-adk    ADK for Kotlin AgentRuntimeAdapter
├── ai/framework-koog/       :ai:framework-koog   Koog AgentRuntimeAdapter
├── build-logic/             convention plugins (android-library, kotlin-jvm, hilt, compose, detekt)
├── docs/, scripts/
```

The spec's `services/foreground` lives in `:app` and `data/repository` lives in `:core:database` / `:core:datastore`, so no near-empty modules are created (spec: "avoid unnecessary module proliferation"). Memory (spec `ai/memory`) lives in `:execution` (shared/working) and `:core:database` (persistence). It only gets its own module if Phase 8 shows it is needed.

## 4. Dependency rules

```mermaid
flowchart BT
    domain[":domain (pure JVM)"]
    common[":core:common (pure JVM)"]
    domain --> common
    db[":core:database"] --> domain
    ds[":core:datastore"] --> domain
    sec[":core:security"] --> domain
    reg[":tools:registry"] --> domain
    reg --> sec
    plat[":core:platform (Android helpers)"] --> common
    t1[":tools:accessibility / appactions / notifications / systemcontrol"] --> reg
    t1 --> plat
    exec[":execution"] --> domain
    exec --> db
    wf[":workflow"] --> exec
    rt[":ai:runtime"] --> domain
    p1[":ai:provider-litert / provider-gemini"] --> rt
    f1[":ai:framework-adk / framework-koog"] --> rt
    agents[":agents"] --> exec
    agents --> rt
    agents --> reg
    pres[":presentation"] --> domain
    app[":app"] --> pres
    app --> agents
    app --> wf
    app --> t1
    app --> p1
    app --> f1
    app --> ds
```

Rules (enforced by Konsist tests in `:core:testing`'s architecture test suite):
1. `:domain` and `:core:common` have **no Android dependencies**.
2. Tool modules never depend on other tool modules, `:ai:*` or `:agents`.
3. Providers and frameworks never depend on each other or on `:tools:*`.
4. `:execution` never depends on `:ai:*` (keeps the engine LLM-agnostic).
5. `:presentation` depends on `:domain` interfaces only. Implementations are bound in `:app` via Hilt.
6. Only `:app` sees every module (it is the composition root).

## 5. Shared vocabulary (defined in `:domain`)

| Type | Purpose | Doc |
|---|---|---|
| `AgentId`, `TaskId`, `NodeId`, `WorkflowId` | `@JvmInline value class` identifiers | — |
| `Agent`, `AgentDescriptor` | Agent contract + metadata (capabilities, allowed tools, output schema) | MULTI_AGENT_DESIGN |
| `AgentTask`, `AgentMessage`, `AgentResult`, `AgentArtifact` | Execution data | PARALLEL_EXECUTION |
| `AgentExecutionContext` | Scoped view given to an agent: input, state accessor, tool invoker, budget | PARALLEL_EXECUTION |
| `AgentSharedState`, `StateEntry`, `StateVersion` | Versioned shared state | SHARED_STATE |
| `ExecutionPlan`, `PlanNode`, `RetryPolicy` | DAG definition | PARALLEL_EXECUTION |
| `ToolCall`, `ToolSpec`, `ToolResult`, `RiskLevel` | Tool contracts | TOOL_REGISTRY |
| `PolicyDecision`, `ApprovalRequest`, `ApprovalGrant` | Security | SECURITY_MODEL, APPROVAL_ENGINE |
| `Capability`, `CapabilitySnapshot` | Device capability state | ANDROID_PERMISSIONS |
| `InferenceRequest`, `InferenceResult`, `ModelCapabilities` | Inference contracts | LLM_RUNTIME |
| `AppResult<T>` | Single success/failure wrapper (in `:core:common`) used everywhere instead of ad-hoc nullable/boolean returns | CODING_STANDARDS |

The spec's tool functions return `Boolean`/`String` (e.g. `suspend fun openApp(...): Boolean`). These **public signatures are kept** on the four tool classes. Internally each one delegates to a function returning `AppResult`, and the `AgentTool` wrappers use the rich result. This avoids two implementations.

## 6. Cross-cutting concerns

| Concern | Single owner |
|---|---|
| Coroutine dispatchers | `DispatcherProvider` (`:core:common`), injected |
| Time | `TimeProvider` (`:core:common`), so tests control expiry and timeouts |
| IDs | `IdGenerator` (UUIDv4 / ULID) |
| JSON | One `Json` instance (`AppJson`) configured in `:core:common` |
| Logging | `StructuredLogger` (`:core:common` interface, Room-backed impl in `:core:database`) |
| Retry/timeout | `withRetry(policy)` + `withTimeoutResult(ms)` helpers in `:core:common` |
| Encryption | `FieldCipher` (`:core:security`) |
| Capability checks | `DeviceCapabilityManager` (`:app`-bound, interface in `:domain`) |
| Launching intents, API-level checks, app labels | `IntentLauncher`, `Sdk.atLeast`, `AppLabelResolver` (`:core:platform`) |

## 7. Threading model
- UI: `Dispatchers.Main` (Compose state collection only).
- Engine and agents: `DispatcherProvider.default`, with node concurrency limited by `Semaphore(agentPermits)`.
- Room/DataStore/IPC: `DispatcherProvider.io`.
- Inference: a dedicated single-thread dispatcher owned by `InferenceScheduler` (`Semaphore(inferencePermits)`).
- Accessibility node access: on the service's thread, via a `Mutex`-guarded adapter.

## 8. Modules implemented so far (after Phase 1)
| Module | Phase | Notes |
|---|---|---|
| `:app` | 0, 1 | Hilt graph (`CoreModule`, `PlatformModule`, `CapabilityModule`, `DeviceProbesModule`, `HandlerProbesModule`), `DefaultDeviceCapabilityManager`, probes |
| `:presentation` | 1 | Theme, shared components, `Destination`, `AppNavHost`, dashboard/permissions/settings screens and view models |
| `:domain` | 1 | Capability, permission, settings contracts (pure JVM) |
| `:core:common` | 1 | `AppResult`, dispatchers, time, ids, JSON, retry/timeout, `StructuredLogger` contract (pure JVM) |
| `:core:platform` | 1 | `Sdk`, `Redactor`, `IntentLauncher`, `SettingsDeepLinker`, permission source/manager, battery reader |
| `:core:datastore` | 1 | `DataStoreSettingsRepository` |
| `:core:database` | 1 | Room v1 (`log_entries`), `RoomStructuredLogger` |
| `:core:testing` | 1 | Shared fakes, `MainDispatcherRule` |
| `build-logic` | 0, 1 | Conventions: android application/library/compose, jvm library, hilt, room, detekt |

Layer rules for these are enforced by `ArchitectureTest` (Konsist). Rules 2 to 4 of section 4 start to bite once tool, AI and execution modules exist.

## 9. Open questions (resolved in Phase 0 build)
- compileSdk 35 vs 36 (dependency-driven, ADR-008).
- Exact ADK/Koog artifact coordinates and their transitive `litertlm` versions.

## 10. Modules added in Phase 2
| Module | Notes |
|---|---|
| `:core:security` (pure JVM) | `SensitiveActionLexicon` (Sensitivity: NONE / SENSITIVE / CRITICAL). The Phase 3 risk classifier reuses it |
| `:tools:accessibility` | Service, reader, matcher, serializer, performer, facade; Hilt module |
| `:tools:appactions` | Resolver, validator, Intent factory, launchers, facade; Hilt module |
| `:tools:notifications` | Listener, buffer, extractor, replier, redaction detector, facade; Hilt module |
| `:tools:systemcontrol` | Volume/torch/status controls, mapper, status JSON, facade; Hilt module |
| `:domain` `tools` package | Tool contracts and gateway seams (UiNode, LaunchRequest, CapturedNotification, DeviceStatus...) |
| `:app` debug source set | Test notification poster, reply recorder, `ToolsEntryPoint` |

Tool modules depend only on `:domain`, `:core:common`, `:core:platform` (and `:core:security` for accessibility); none depends on another tool module, persistence, or the UI layer (compile-time via the module graph, plus Konsist rules).

## 11. Modules and rules added in Phase 3
| Module | Notes |
|---|---|
| `:tools:registry` (pure JVM) | Tool contracts, validator, registry, schema, pipeline stages and executor. Depends on `:domain` and `:core:security` only; knows no tool module and no persistence |
| `:core:security` (pure JVM, now with logic) | `RiskClassifier`, `PolicyEngine`, `ArgsCanonicalizer`/`ArgsDigester`, `FieldCipher`, `ApprovalManager`/`ApprovalSealer`, plus the Phase 2 lexicon |
| `:domain` `security` package | `RiskLevel`, `SideEffect`, approval, audit and journal contracts; `ToolCall`/`ToolResult`/`ToolInvoker` in the `tools` package |
| `:core:database` v2 | `approvals`, `audit_log`, `tool_journal`, DAOs and Room-backed stores |
| `:core:platform` | `KeystoreSecretKeyProvider` |
| `:presentation` | Approval Centre, `SecureScreen`, `RouteRequest` (notification deep link) |
| `:app` | `SecurityDaoModule`, `SecurityModule`, `RegistryModule`, `NotificationApprovalAnnouncer` |

Dependency direction: tool modules depend on `:tools:registry` (for `AgentTool`); `:app` wires the registry, the stores and the pipeline; screens reach tools only through `ToolInvoker` in `:domain`.

New Konsist rules (negative-proven): the registry imports no tool module, persistence or UI; only allow-listed packages reference `ApprovalResolver`; no file outside the registry calls `.execute(`; no screen or agent imports a tool facade; Tool Testing reaches tools only through the invoker. `:tools:registry` is also covered by the "no Android imports" rule.

## 12. Modules and rules added in Phase 4
| Module | Contents | May depend on |
|---|---|---|
| `:execution` (pure JVM, new) | `CasUpdater`, `EventPublisher`, `LiveStateHolder`, `SharedStateManager`, `StateLabSimulation` | `:domain` only (`:core:testing` in tests) |
| `:domain` (`state/`) | `StateScope`, `StateEntry`, `CasResult`, `SharedStateAccess`, `LiveState`, `AgentTask`, `AgentArtifact`, `DomainEvent`, store interfaces | nothing Android |
| `:core:database` | Room v3: `shared_state`, `tasks`, `artifacts`, `events` and their `Room*Store` implementations | `:domain`, `:core:security` |

Konsist rule added: `:execution` must not import database, datastore, platform, tools, presentation or Room. See ADR-019 to ADR-022.

## 13. Modules and rules added in Phase 5
| Where | Contents | Rule |
|---|---|---|
| `:domain/agent` | `Agent`, `AgentCatalog`, `ExecutionPlan`, `PlanNode`, `NodeStatus`, `PlanResult`, `ExecutionEngine`, `ExecutionMonitor`, `ScenarioRunner` | No Android, no model code |
| `:execution/engine` | `DagValidator`, `ReadySetCalculator`, `NodeRunner`, `PlanRun`, `AgentExecutionEngine`, `NodeRecorder`, `RunStateHolder`, `RecordingToolInvoker`, `DelegationResult` | Must not import `:execution/mock`; `:execution` stays pure JVM and domain-only |
| `:execution/mock` | Scripted agents, `ConcurrencyProbe`, `MockPlans`, `ScenarioJudge`, `EngineScenarioRunner` | Replaced by real agents in Phase 7 without touching the engine |
| `:app` `EngineModule` | Engine wiring, the agent-scoped tool invoker (`@AgentTools`, no tools permitted) | Agents never receive the Tool Testing invoker |

Konsist: 2 new rules (engine does not know the scripted agents; no model runtime or agent framework imported). See ADR-023 to ADR-027.

## 14. Modules and rules added in Phase 6
- New modules: `:ai:runtime` (pure Kotlin, depends on `:domain` and `:core:common` only), `:ai:provider-litert` and `:ai:provider-gemini` (Android libraries; each owns one model runtime and depends on the runtime). 18 modules in total.
- `:domain` gained the model contracts (`ModelDescriptor`, `ModelStore`, `ModelManagement`) so the database and the screens need not import the runtime. `:core:database` gained the `models` table (version 4).
- The glue lives in `:app` (`ai` package and `InferenceModule`): the importer, `DefaultModelManagement`, the registry-to-model tool descriptions, and the `@ModelTools` invoker with its short allow-list.
- Konsist rules (20): the model libraries are used only by their own provider module; nothing under `:ai` may import `java.net`, `android.net`, OkHttp, Ktor or Firebase; the runtime imports no Android, adapter, tool, database or UI code; the providers know neither each other nor the tools; the screens and the engine know nothing of `:ai`; the agent frameworks (ADK, Koog) are still unused.

## 15. Modules and rules added in Phase 7
- **`:agents`** (plain Kotlin): `SupervisorAgent`, planners, the six specialists, settings, `ResultAggregator`. It depends on `:domain`, `:ai:runtime` and `:execution` only.
- **`:ai:framework-adk` / `:ai:framework-koog`** (Android libraries): one `AgentRuntimeAdapter` each, over `:ai:runtime` only.
- **Engine hook:** `EngineParts.toolsFor` gives each task its own invoker; the engine still records calls (ADR-033).
- **New Konsist rules** (24 in all): a framework is imported only inside its own adapter module; adapters use no cloud model or client class; adapters know only the runtime and the domain; `:agents` cannot reach `core.security`, the tool modules, Android, a framework or the network; no agent or adapter holds the approval resolver or the tool executor; screens and the engine do not know `:agents`. Negative proof: three planted violations each failed the intended rule and passing returned when they were removed.

## 16. Phase 8: workflows, memory and recovery
- **New module `:workflow`** (plain Kotlin): `WorkflowCompiler`, `ConditionEvaluator`, `WorkflowRunner`, `WorkflowService`, `RunReviews`, the recovery classes, the approval checkpoint agent, the built-in workflows and the demo agent. It depends on `:domain`, `:execution` and `:core:security` (only for the argument digest an approval is bound to). A Konsist rule keeps it away from tools, models, storage, screens, the scripted agents and the approval resolver.
- **`:execution` gained** `TaskStateMachine`, the engine's `guard` and `resume`, and the `memory` package (`MemoryWriter`, `MemoryReader`, `ConversationRecorder`, `RecordingSupervisor`, `RetentionPolicy`, `MemoryService`).
- **`:domain` gained** the workflow, recovery and memory contracts, `StepCondition`/`NodeGuard`/`PlanResumer`, two task statuses (INTERRUPTED, NEEDS_REVIEW) and `ProcessIdentity`.
- **`:core:database`** is at Room version 6: `workflows`, `workflow_runs`, `memory_items`, `conversation_turns`, and `tasks.ownerProcess`.
- **Startup (`AgentApplication`)**: expire waiting approvals, rebuild the live state, store the built-in workflows, run recovery, apply retention. All on the application scope, never on the main thread.
- **Dependency rule additions** (all enforced by `ArchitectureTest`, 27 rules): the workflow module knows only the domain, the engine and the approval requester; screens and agents do not know it; long-term memory is stored only through `MemoryWriter`; every class that writes a task goes through `TaskStateMachine`.

## 17. Phase 9: background execution and resource management
- **`:core:common`** gained `PriorityGate`, the one limiter. **`:domain`** gained `resource/` (snapshot, budget, monitor, budgets, status, active work, background scheduling). **`:execution`** gained `resource/` (`ResourcePolicy`, `ResourceGovernor`, `AgentScheduler`, `ScheduledEngine`, `ResourceStatusFlow`); the engine follows an optional agent budget. **`:ai:runtime`** gained `ModelResourceGuard`; `ModelManager.load` honours the budget.
- **`:app`** gained `resource/AndroidResourceMonitor`, `background/` (`AgentForegroundService`, `ForegroundCoordinator`, `AgentShutdown`, the workers, `WorkManagerScheduling`, `BootReceiver`) and the DI modules `BackgroundModule` and `ForegroundModule`. **`:presentation`** gained the Phone resources card and the restart-recovery setting.
- **Rules (Konsist, 30 in all):** one limiter; no polling or loops in resource code; the foreground service is started only by its coordinator.

## 18. Phase 10: the last two screens, observability and the reviews
- **Logs and Observability.** The screen reads through `LogHistory` (`:core:common`, implemented by `RoomLogHistory`); no screen holds the write side `StructuredLogger` (architecture rule). Filters (status, agent, tool, task, time window) are one pure class, `LogFilter`, so they are unit tested without a screen. Two writers fill the log: `AuditLogger` (one row per tool call) and the new `InferenceRecorder` (`:ai:runtime`), which `InferenceGateway` calls once per model request: which provider answered, how long it took, and the provider's token estimate (null when it gives none). The prompt and the reply are never logged, only sizes (architecture rule: only the recorder writes model rows).
- **Privacy Dashboard.** `PrivacyInspector` (`:domain`) reads facts from the system: the installed app's requested permissions (is `INTERNET` among them), whether backups are allowed, the size of the database files and where the Keystore key lives (hardware or software). `AndroidPrivacyInspector` is the only Android class; `PrivacyText` turns the facts, the network policy, the memory tiers, the retention periods and the imported model sizes into the words on the screen. One `KeystoreSecretKeyProvider` is now shared by the field cipher and the inspector.
- **No placeholders remain.** `Destination.ownerPhase` and `PlaceholderScreen` were removed: all 12 screens of the spec are real, plus the two developer screens.
- **Coverage gate.** Kover merges the unit tests of every JVM module into one root report filtered to the four modules with a target (`./gradlew koverVerify`, minimum 80 percent of lines).
- **Dependency review.** The module graph was re-read from the build files: it is acyclic; `:domain` knows only `:core:common`; `:execution`, `:presentation` and `:core:security` know only `:domain`; the four tool modules know only the domain, the registry, security or platform and never each other; providers and frameworks know only `:ai:runtime`; only `:app` sees everything. 32 Konsist rules enforce it.

## 19. Voice extension (Phases 11 to 16)
New modules `:voice:runtime` (pure Kotlin over `:domain` and `:core:common`) and `:voice:provider-sherpa` (the only module that imports the speech engine). Contracts and the `VoiceSession` reducer live in `:domain` (`domain.voice`). `:app` owns the Android audio adapters and DI. Rules: voice imports no `execution`, `tools`, `core.security`, `ApprovalResolver` or `java.net`; `:agents`, `:execution` and `:presentation` import no voice implementation; `android.media.AudioRecord` and `android.speech` only in `:app`. Full design in VOICE_ARCHITECTURE.md.

Phase 12 added: `domain.voice` asset contracts, the `voice_assets` table (database version 7), `Sha256` and `SafeZip` in `:core:common`, `VoiceAssetImporter` and `DefaultVoiceAssetManagement` in `:app`, and the Voice Models screen in `:presentation`. Voice screens use `VoiceAssetManagement` only.

## 20. Phase 18: versioned releases and over-the-air update (ADR-051)
New module `:update` (Android library over `:domain` and `:core:common`; OkHttp). It is the only network code besides `:remote:ollama` and only `:app` knows it (Konsist `RemoteArchitectureTest`). Contracts live in `:domain` (`domain.update`: `AppUpdater`, `UpdateOffer`, `UpdateSettings`, `UpdateState`); `UpdateSettings` is part of `AppSettings` and persisted by `:core:datastore`. `:update` holds `VersionManifest`, `UpdateHttp` (redirects refused), `ApkChecks`, `DefaultAppUpdater`, `PackageArchiveInspector`, `PackageInstallerGateway` and `InstallResultReceiver`. `:app` owns the DI (`UpdateModule`), the daily check (`UpdateCheckWorker`, `UpdateScheduling`, `UpdateAnnouncer`, `UpdateNotifier`) and the open-the-app check in `MainActivity`; `:presentation` owns the Settings card and the "Version X is available" dialog and sees only `AppUpdater`. The release version comes from `version.properties` (`major.minor.release`); `scripts/publish-update.ps1` raises `release`, builds, and writes `version.json` for the person's server.

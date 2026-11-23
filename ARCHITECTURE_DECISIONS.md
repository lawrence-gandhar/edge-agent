# Architecture Decision Records

Format: Context → Decision → Consequences. Status: `Accepted` (built and verified in the phase it belongs to, and that phase was approved by the owner), `Superseded` or `Open` (needs an owner answer).

---

## ADR-001 Local-only operation; strictOffline build without INTERNET
**Status:** Accepted (built and verified in its phase; approved with that phase)
**Context:** The spec forbids cloud inference, remote storage, telemetry and transmission of agent state. Web search must remain possible on explicit request.
**Decision:** The default product flavor `strictOffline` declares **no `INTERNET` permission**. `searchWeb` builds an `ACTION_WEB_SEARCH`/`ACTION_VIEW` Intent that hands **only the user-confirmed query string** to an external browser app. A user-controlled `NetworkPolicy` (`DISABLED` / `ASK_EACH_TIME` / `ALLOWED`, default `ASK_EACH_TIME`) gates it. Model files are side-loaded with `adb push` or imported through the Storage Access Framework, never downloaded by the app.
**Consequences:** The OS guarantees that no in-app network I/O can happen. Model download from the app is not possible. That is accepted, and documented in OFFLINE_OPERATION.md.

## ADR-002 The platform owns orchestration; frameworks are per-turn adapters
**Status:** Accepted in Phase 7 (built and measured, see ADR-032)
**Context:** The spec requires ADK (primary), Koog (alternative), mock-agent validation before any LLM, and reuse of the Phase 5 engine in Phase 7.
**Decision:** `AgentExecutionEngine` (our code: DAG, coroutines, semaphores, persistence) is the single orchestrator. ADK and Koog live behind an `AgentRuntimeAdapter` interface and are used **inside one agent node** for model invocation and tool binding. They are never the top-level scheduler.
**Consequences:** Orchestration is testable without an LLM. Frameworks are swappable. ADK's own multi-agent primitives (e.g. sequential/parallel agents) are deliberately not used for top-level orchestration, to avoid two competing schedulers.

## ADR-003 Inference backends: LiteRT-LM primary, Gemini Nano optional
**Status:** Accepted (built and verified in Phase 6; approved with that phase)
**Context:** Research (Nov 2026): the LiteRT-LM Kotlin API is stable and supports tool calling. The ML Kit GenAI Prompt API reaches Gemini Nano through AICore. Its function calling requires Gemini Nano 4 (PREVIEW) on supported devices, and it has battery quotas and no background execution. The ADK ML Kit backend does not yet support tools. Gemini Nano is very unlikely to be available on an x86_64 emulator.
**Decision:** LiteRT-LM + a Gemma model is the **primary, emulator-verifiable** backend and is used for all tool-calling agents. The Gemini Nano adapter is optional. `ModelRouter` selects it only when `CapabilityProbe` reports it available, and enables tool calling only when Nano 4 is detected. **No cloud fallback.** When nothing fits, the result is `ModelUnavailable(reason)`.
**Consequences:** Gemini Nano validation stays pending until tested on a physical device.

## ADR-004 One shared model runtime
**Status:** Accepted (built and verified in Phase 6; approved with that phase)
**Decision:** Logical agents share a single loaded model instance managed by `ModelManager`. `InferenceScheduler` uses its own `Semaphore` (default permits = 1), separate from the tool/agent semaphore (default 4). Priority queue ordering puts interactive requests first.
**Consequences:** "Parallel agents" overlap on tool I/O and deterministic work, while inference is serialised. Throughput is measured, not assumed (spec rule 31).

## ADR-005 Deterministic security pipeline
**Status:** Accepted (built and verified in Phase 3; approved with that phase)
**Decision:** Every tool call passes `ToolRegistry → ArgumentValidator → PermissionChecker → RiskClassifier → PolicyEngine → ApprovalManager → ToolExecutor → AuditLogger`. Default is deny. Approvals are bound to `SHA-256(toolName + canonicalJson(args))`, expire (default 2 min), are single-use (nonce consumed in a DB transaction) and are idempotency-keyed against duplicate execution. Approval can be granted only from a UI event originating from user touch, never from an agent or LLM code path. CRITICAL financial actions are **always blocked**: approval does not unlock them.
**Consequences:** Some convenience is lost. This is intentional.

## ADR-006 Gradle module layout
**Status:** Accepted (built and verified in its phase; approved with that phase)
**Decision:** The 22 modules listed in [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md#module-layout). Dependencies point inward to `:domain` / `:core:*`. `:domain` is pure Kotlin/JVM. Providers, frameworks and tool modules never depend on each other. Konsist tests enforce these layer rules.
**Consequences:** Some modules are small at first. They are kept because the spec mandates independent adapters and tool modules. Convention plugins in `build-logic/` keep per-module build files to a few lines (DRY).

## ADR-007 Encryption at rest: field-level AES-GCM with an Android Keystore key
**Status:** Accepted (owner delegated the choice on 2026-11-15: "follow the best method"; field-level AES-GCM chosen, SQLCipher rejected for this app). Built in Phase 3 and verified since. One change from the text below: no Room `TypeConverter`, encryption is explicit (ADR-016)
**Decision:** A single `FieldCipher` (AES-256-GCM, Keystore-held non-exportable key) encrypts sensitive columns: notification text, memory content, artifacts, prompts and approval arguments. A Room `TypeConverter` applies it through an `EncryptedString` value class. Also: `android:allowBackup="false"` and `dataExtractionRules` that exclude everything.
**Alternatives:** SQLCipher encrypts the whole database but adds a native dependency and a passphrase-management layer.
**Why field-level, not SQLCipher (decision of 2026-11-15):** (1) The threats this app can stop are a lost or stolen phone and another app reading the files. Android file-based encryption already protects the files of a locked phone, backups are off, and the app's data is private to its user id, so SQLCipher would add little against those; against malware running as the app, or a rooted phone while the app is open, both approaches fail equally because the key is in use. (2) Every field that holds the person's content is already encrypted with an authenticated key bound to its row: goals, conversation and memory text, node outputs, workflow definitions, approval arguments and summaries. The audit log holds digests only. (3) The key is non-exportable and Keystore-held in both designs; SQLCipher still needs its own passphrase protected by that same Keystore key. (4) SQLCipher adds a native library for each CPU type (several MB on top of an already 92 MB debug and 68 MB release APK), a Room integration to maintain, and a migration of every existing database, with a real risk of losing data on a phone that already has some. (5) Queryable non-sensitive metadata keeps recovery, retention and the Logs filters simple. **What this leaves plaintext** (recorded as L101): ids, timestamps, statuses, tool and agent names, workflow names, memory tags and intents, agent prompt overrides and log messages (the log carries no free text by rule). **Revisit** if a threat model ever includes someone who can read the database file of an unlocked, rooted phone.
**Consequences:** Non-sensitive metadata (IDs, timestamps, status) stays queryable. Encrypted columns can't be searched with SQL `LIKE`.

## ADR-008 SDK levels and toolchain
**Status:** Accepted (built and verified in its phase; approved with that phase)
**Decision:** minSdk 26, targetSdk 35 (per spec). Pinned in Phase 0 (verified against Maven 2026-11-13): JDK 17, Kotlin 2.4.21, AGP 9.5.1, Gradle 9.6.0 (AGP's minimum; 9.9.1 was 3 days old), Compose BOM 2026.09.00, **compileSdk 37** (Compose 1.12 requires it; compileSdk does not change runtime behaviour, targetSdk stays 35). Every dependency is pinned in `gradle/libs.versions.toml`, with no dynamic versions.
**Consequences:** `platforms;android-37.0` must stay installed. Kotlin ≥ 2.3.0 (ML Kit GenAI requirement) is satisfied.
**Open risk (Phase 6/7):** ADK `google-adk-kotlin-litertlm-android:1.5.0` depends on `litertlm-android` 0.16.1 and Koog `prompt-executor-litert-client:1.3.0-beta` on 0.11.0, while 0.19.1 is the latest. Read from POMs only, not yet resolved in a build. Plan: pin one `litertlm` version in the catalog, test both adapters against it, and ship an adapter disabled if it breaks.

## ADR-009 Static quality gates enforce coding standards
**Status:** Accepted (built and verified in its phase; approved with that phase)
**Decision:** detekt **2.0.0-alpha.6** (`dev.detekt`, a pre-release; stable 1.23.8 was not tested) with `CognitiveComplexMethod` allowed 10, `LongMethod` 30, `NestedBlockDepth` 3, `ComplexCondition` 3, `LargeClass` 300, and `ForbiddenImport` for `kotlinx.coroutines.GlobalScope`. `@Composable` functions are exempt from FunctionNaming. Verified in Phase 0 that a complexity-23 function fails the build. Android Lint has `warningsAsErrors` for the security and correctness categories. Konsist architecture tests run as unit tests.
**Consequences:** Builds fail on violations. Any suppression needs a written justification comment.


---

## ADR-010 Tool interfaces return rich results; the spec's Boolean/String signatures are thin wrappers
**Status:** Accepted (built and verified in its phase; approved with that phase)
**Context:** The spec fixes public signatures such as `openApp(...): Boolean` and `getScreenContent(): String`. A Boolean cannot say *why* something failed, and Phase 3 needs reasons (permission missing, approval required, blocked, ambiguous).
**Decision:** Each module exposes a rich interface in `:domain` returning `AppResult`; the implementation class also provides the spec signatures as one-line wrappers over the rich method. One implementation, two entry points. Wrappers always pass `approved = false`, so they can never bypass approval.
**Consequences:** Phase 3 `AgentTool` wrappers use the rich methods. The Boolean wrappers are for spec compliance and manual use.

## ADR-011 Android 15 notification redaction is detected and reported, not worked around
**Status:** Accepted (built and verified in its phase; approved with that phase)
**Context:** On Android 15+, untrusted listeners receive reply-capable notifications with placeholder content. This is a platform privacy control.
**Decision:** The tool detects the placeholder and sets `contentHidden`; agents must not treat it as a message. The only way to see the content is the user allowing the `RECEIVE_SENSITIVE_NOTIFICATIONS` app-op themselves (documented adb command), which is the platform's own mechanism. The app never grants it and never tries to bypass the redaction.
**Consequences:** On a device where the user has not allowed it, the notification agent can still list and reply, but cannot summarise hidden content. Physical-device validation is required.

## ADR-012 Device tests are centralised in `:app` against the real graph
**Status:** Accepted (built and verified in its phase; approved with that phase)
**Context:** The tools depend on the manifest (`<queries>`, services), the Hilt graph and system services that a library module's test APK does not have.
**Decision:** All real-service tests live in `:app` and use a debug-only `ToolsEntryPoint`. Test-only shell helpers enable the services; the app itself never grants anything.
**Consequences:** Realistic coverage with one setup; the Compose-based tests still cannot run on API 37 (library issue), so API 35 is the Compose target.

## ADR-013 Sensitive action labels are decided by one word list
**Status:** Accepted (built and verified in its phase; approved with that phase)
**Decision:** `SensitiveActionLexicon` (in `:core:security`) is the only place that decides whether a control label is sensitive (needs approval) or critical (always refused). It over-blocks on purpose. The Phase 3 risk classifier reuses it.

---

## ADR-014 `AgentTool.execute` takes `ValidatedArgs` and an `approved` flag
**Status:** Accepted (built and verified in its phase; approved with that phase)
**Context:** The spec and TOOL_REGISTRY sketch `execute(arguments: Map<String, Any?>)`. A map says nothing about whether it was validated, and a tool cannot tell whether a person approved this exact call.
**Decision:** `execute(arguments: ValidatedArgs, approved: Boolean)`. `ValidatedArgs` has an internal constructor, so only `ArgumentValidator` can create one: a tool can never receive unchecked input, and the type proves it. `approved` is true only when the pipeline spent a valid grant for this exact call; the facades' own checks (the matched button says "Send") still apply on top.
**Consequences:** Wrappers are about ten lines. Tests create arguments through the validator. A spec-literal `Map` signature can be added as an extension if the spec requires it.

## ADR-015 A tool may discover at run time that a call needs approval
**Status:** Accepted (built and verified in its phase; approved with that phase)
**Context:** The pipeline classifies risk from the arguments, but the real target is sometimes known only at run time (a click on "Continue" that matches a control labelled "Send"; web search under an "ask each time" network policy).
**Decision:** The facade returns `ApprovalRequired`; the runner releases the idempotency key, asks `ApprovalGate` for a request and returns `AwaitingApproval`. The retry carries the grant, which the executor **always spends when one is presented**, then runs the tool with `approved = true`. A `Blocked` result is a denial even with a grant.
**Consequences:** Policy and facade checks are layered, not duplicated. Spending a grant on a call the policy had already allowed is harmless and keeps the round trip uniform.

## ADR-016 Approval privacy: the manager encrypts explicitly, the audit log stores digests only
**Status:** Accepted (built and verified in its phase; approved with that phase)
**Context:** ADR-007 proposed a Room `TypeConverter` (`EncryptedString`). Converters have no access to injected services, and they would hide which columns are ciphertext.
**Decision:** `ApprovalSealer` encrypts the summary and arguments (AAD = column and row id, so values cannot be swapped between rows) before the store sees them. The digest, tool name, status, expiry and nonce stay plain so SQL can enforce binding, expiry and single use atomically. `audit_log` and `tool_journal` hold digests and short codes only, never arguments or results.
**Consequences:** One cipher, one place, visible in code. Approval arguments cannot be searched with SQL, which nothing needs.

## ADR-017 Approving is structurally separate from requesting
**Status:** Accepted (built and verified in its phase; approved with that phase)
**Decision:** `ApprovalRequester` (ask, check status, spend a grant) is the only approval interface agent-facing code can hold. `ApprovalResolver` (decide) is held only by the Approval Centre's view model, and deciding needs the request's nonce, which is never returned to requesters. Konsist fails the build if any other package references `ApprovalResolver` (allow-list: its declaration, implementation, fake, DI binding, and a debug-only test hook). The approval notification has no Approve button.
**Consequences:** An agent or LLM code path has no object that can approve, and nothing to replay.

## ADR-018 Room auto-migration for version 1 to 2
**Status:** Accepted (built and verified in its phase; approved with that phase)
**Decision:** `AutoMigration(1, 2)` (three new tables, no change to existing ones), proven by `MigrationTest` with the exported schemas. Hand-written migrations are reserved for changes auto-migration cannot express.
**Consequences:** No SQL to keep in sync with the entities.

## ADR-019 Compare-and-set is one SQL statement; one retry loop
**Status:** Accepted (built and verified in its phase; approved with that phase)
**Decision:** A conditional write is a single `UPDATE ... WHERE version = ?` (or `INSERT OR IGNORE` when `expectedVersion = 0`). It matches the version or changes nothing, so no wrapping transaction is needed, and a lost race returns `CasResult.Conflict` with the current entry. `CasUpdater` is the only loop that retries a conflict, with a bounded random backoff that grows per lost race; it is deliberately not the general `withRetry`, because a lost race is an expected outcome, not a fault.
**Consequences:** Two writers can never both win; a hot key under heavy contention can exhaust the bound and report `StateContention` (L37).

## ADR-020 Live state is updated only after commit and never goes backwards
**Status:** Accepted (built and verified in its phase; approved with that phase)
**Decision:** `LiveStateHolder` publishes an entry only after the database accepted it and only if its version is higher than the one already held, so the UI never shows uncommitted state and out-of-order completion cannot roll it back. On start the live view is rebuilt from the database, so nothing depends on process lifetime.
**Consequences:** Process death loses nothing; the State Lab proves it by killing the process.

## ADR-021 Events carry identifiers, never values
**Status:** Accepted (built and verified in its phase; approved with that phase)
**Decision:** Domain events store plaintext identifiers (task id, key, version, status) ordered by an autoincrement sequence under a `Mutex`. Values, goals and artifacts are encrypted columns and never appear in an event.
**Consequences:** Events are cheap to query and safe to log; the cost is that the key names and timing are visible to someone who has the file (L40).

## ADR-022 State logic lives in a pure-JVM `:execution` module
**Status:** Accepted (built and verified in its phase; approved with that phase)
**Decision:** `:execution` depends only on `:domain` (and test fakes). Storage is reached through the store interfaces; Room implementations live in `:core:database` and are wired in `:app`. Konsist fails the build if `:execution` imports Room, a tool module, the database or the UI.
**Consequences:** The engine of Phase 5 is unit-testable on the JVM with in-memory stores.

## ADR-023 One engine for every plan shape, one coordinator that owns all the bookkeeping
**Status:** Accepted (built and verified in its phase; approved with that phase)
**Decision:** Parallel, chained and hybrid runs are the same DAG executor; only the edges differ. A plan run has a single coordinator (`PlanRun`) that owns the status map, outputs and results; each node runs in its own coroutine inside a `supervisorScope` and reports through a channel. Nothing shared is mutated from two coroutines, so there are no locks. A failed node never cancels its siblings; only its dependents become SKIPPED.
**Consequences:** No race conditions to reason about; scheduling decisions (`ReadySetCalculator`) are pure and unit-tested without coroutines.

## ADR-024 Retry only what is provably safe
**Status:** Accepted (built and verified in its phase; approved with that phase)
**Decision:** A node is retried only if the agent marked the failure retryable **and** `RecordingToolInvoker` saw no attempt at a tool that `ToolEffects` does not call idempotent. An attempt counts even if it failed or timed out, because the effect may still have happened. Unknown tools count as unsafe. The retry loop is the existing `withRetry`.
**Consequences:** An uncertain action is never repeated silently (spec rule 15). The cost is that some safe retries are skipped when a tool's idempotency is unknown.

## ADR-025 Delegation inherits the parent's budget and releases its permit
**Status:** Accepted (built and verified in its phase; approved with that phase)
**Decision:** A delegated sub-plan runs as child tasks (`parentTaskId`, depth + 1) under the root's limits and the root's concurrency gate. The delegating node releases its permit before the sub-plan runs, so children can never starve. Depth beyond `maxDelegationDepth` is refused; a node whose `(agentId, params)` already appears on its ancestor chain is a loop and fails. A failed sub-plan reports its first real cause to the delegating node.
**Consequences:** Bounded recursion with a clear message at every level.

## ADR-026 The Monitor shows the last plan; history lives in the database
**Status:** Accepted (built and verified in its phase; approved with that phase)
**Decision:** `RunStateHolder` keeps only the most recently started plan in memory (`StateFlow`). Task rows and events are the history. A cancelled or timed-out plan is closed in a `NonCancellable` block, so the monitor never shows a finished plan as running.
**Consequences:** Simple, cheap UI state; a run-history screen is a later addition (L44).

## ADR-027 Architecture tests declare the sources they read
**Status:** Accepted (built and verified in its phase; approved with that phase)
**Decision:** Konsist scans every module's source files, so they are declared as inputs of the app unit-test task. Without this, Gradle's build cache could return a green result for a source change that does not alter bytecode (for example an unused forbidden import). New layer rules are only accepted with a negative proof: a planted violation must fail them.
**Consequences:** The architecture tests rerun whenever any production source changes (a few seconds).

## ADR-028 Verify with the smallest ungated Gemma; the provider takes any `.litertlm`
**Status:** Accepted (built and verified in its phase; approved with that phase)
**Context:** The owner chose a small Gemma variant. The smallest, Gemma 3 1B (584 MB), is license-gated on Hugging Face: downloading needs the owner's own acceptance of Google's license and a token, which an agent must not do for them. Gemma 4 E2B (2.6 GB) is ungated.
**Decision:** Verification used Gemma 4 E2B. `LiteRtLmProvider` loads whatever `.litertlm` file is imported and makes no assumption about the variant, so Gemma 3 1B (or any other small model) is used by importing it. The context window is fixed at 4,096 tokens in the engine configuration.
**Consequences:** The numbers in TEST_RESULTS are for a 2.6 GB model and will be better (faster, smaller) for Gemma 3 1B. A 1B model follows tool-call formats less reliably (L56), which Phase 7 will measure.

## ADR-029 Remove the `INTERNET` permission that ML Kit brings in
**Status:** Accepted (built and verified in its phase; approved with that phase)
**Context:** `com.google.mlkit:genai-prompt` depends on Google's data-transport library, whose manifest declares `INTERNET` and which uploads usage telemetry. The app's central guarantee is that it has no network permission. The manifest check found the permission only at the end of the phase.
**Decision:** The app manifest removes the permission (`tools:node="remove"`). The guarantee is verified three ways: the merged-manifest check, the installed app's requested permissions, and a real socket attempt that the OS refuses (EPERM). The telemetry code stays in the APK but cannot send.
**Consequences:** The Gemini Nano provider still works (the probe is local). Any future Google library must pass the manifest check. Excluding the dependency was rejected because ML Kit requires it.

## ADR-030 One tool-calling path: the prompt codec, with the security pipeline as the only executor
**Status:** Accepted (built and verified in its phase; approved with that phase)
**Context:** LiteRT-LM has native tool calling and Gemini Nano 4 will; both would add framework-specific paths that run tools themselves.
**Decision:** Providers are text in, text out. Tools are described in the prompt from the registry's own schema and parsed by `PromptToolCallingCodec` (strict JSON, checked against the tools the model was told about, one repair attempt). `ToolCallLoop` runs each proposal through `ToolInvoker` (the same pipeline as every other call) under a dedicated least-privilege principal, stops when a call needs approval, and caps the rounds. A model is only told about tools it may use, and the pipeline's allow-list refuses the rest even if it was wrongly told.
**Consequences:** One path to test and audit. Native tool calling can be added later behind the same contracts. The model never executes anything: it only proposes.

## ADR-031 One scheduler guards the model; load and unload go through it
**Status:** Accepted (built and verified in its phase; approved with that phase)
**Context:** A small model runs one request at a time, and unloading it while it is answering would crash the native engine.
**Decision:** `InferenceScheduler` (a priority queue over a fixed number of permits, default one) is the only way to reach a provider. `ModelManager` loads and unloads through the same scheduler, so they wait for a running reply; it keeps one model loaded and unloads it after an idle timeout. A waiting request that is cancelled leaves the queue without losing anyone else's turn.
**Consequences:** "Parallel agents" still overlap on tools and deterministic work while inference is serialised, as ADR-004 intended; the device test shows two simultaneous requests answered one after the other.

## ADR-032 Frameworks plug in as the model and the tools of one turn, over the shared runtime
**Status:** Accepted (built and verified in its phase; approved with that phase)
**Context:** ADK for Kotlin 1.5.0 and Koog 1.3.0 both ship a LiteRT-LM model (`google-adk-kotlin-litertlm-android`, `prompt-executor-litert-client-android`). Each creates its own LiteRT-LM engine, so using them would load a second copy of the 2.6 GB weights outside the scheduler and the model manager (ADR-004, ADR-031). They also pin older runtimes than this app (ADK 0.16.1, Koog 0.11.0, against 0.19.1), and ADK's JVM LiteRT-LM module needs JDK 21.
**Decision:** The frameworks run the turn; this app supplies everything underneath. `AgentRuntimeAdapter.runTurn(turn, invoker)` is the only seam. `AdkRuntimeAdapter` implements ADK's `Model` over `InferenceGateway` and gives `LlmAgent` an ADK `BaseTool` per allowed tool; `KoogRuntimeAdapter` implements Koog's `LLMClient` over the same gateway and gives `AIAgent` a `Tool<JsonObject, String>` per allowed tool. Every tool body is one call to the turn's `ToolInvoker`, so the security pipeline is the only way to act. Neither framework's LiteRT artifacts are used. `NativeRuntimeAdapter` (the Phase 6 loop) is the reference. One 12-case contract suite (`AgentRuntimeAdapterContract`) runs against all three, including "a call that needs approval stops the turn without another model call" and "a tool the model was not offered is never run".
**Consequences:** One model in memory, one scheduler and one pipeline whichever adapter runs. The cost is the frameworks' own dependencies: ADK brings the Gemini/Google-auth/OpenTelemetry client code, Koog brings Ktor client and server, kotlin-reflect and SLF4J (the debug APK grew from 68.6 to 91.8 MB). They stay inert: the `INTERNET` permission is still removed, and Konsist (ADR-027) forbids any cloud model class in the adapter modules. Each framework is confined to its own module by a rule that was proven to fail when violated.

## ADR-033 One additive hook in the engine: a tool invoker per task
**Status:** Accepted (built and verified in its phase; approved with that phase)
**Context:** Phase 5 made the engine refuse to repeat a node whose tool call may have had an effect. It knows this because it wraps `context.tools` in a recording invoker. Real agents need a different, least-privilege invoker each (only their own tools). An invoker an agent builds for itself would bypass the recorder: a unit test written for this showed a failed `volume.set` being retried three times.
**Decision:** `EngineParts` gets an optional `toolsFor: (AgentTask) -> ToolInvoker`. When set, the engine builds each task's invoker from it and still wraps it in the recorder. When null, every task gets `tools` as before. Nothing else in the engine changed: Phase 5 scenarios A to E and every engine test pass untouched.
**Consequences:** The "no blind retry after an effect" guarantee holds for every agent, and each agent's grants are enforced by the same executor, audit log and approval flow as every other caller. The engine still knows no agent by name.

## ADR-034 The supervisor decides per step whether a model is needed
**Status:** Accepted (built and verified in its phase; approved with that phase)
**Context:** An agent that can use a model does not always need one: replying with text the person typed, or sending an already drafted reply, never asks a model. Refusing every notification step when no model is loaded would make those work only by luck.
**Decision:** `ModelNeed.of(node, descriptor)` is the one rule: model-using agents need a model unless the step is a send, or a draft with the text supplied. The supervisor checks it before anything runs and answers `MODEL_UNAVAILABLE` with the reason (never a cloud call). Plans from the fixed templates therefore work with no model for everything deterministic.
**Consequences:** Rules first (project rule 26) is real: "what is my battery", "turn off the flashlight" and "reply ... saying X" need no model; "summarize my notifications" and a reply without text do.

## ADR-035 The native loop is the default adapter; ADK and Koog are selectable per agent
**Status:** Accepted (built and verified in its phase; approved with that phase)
**Context:** The plan asked for the adapters to be compared on the same task to choose a default. On the Android 35 emulator (CPU, Gemma 4 E2B), the same notification-summary request, three runs each: native 6.1 to 6.6 s, ADK 6.2 to 6.5 s, Koog 6.1 to 6.9 s, all 3 of 3 successful; a model-proposed `device.status` call reached the pipeline once through each. The difference is the model's time, not the framework's. The contract suite passes for all three.
**Decision:** The native loop is the default: it has no extra dependencies, it is the reference the contract is written against, and it is the only adapter that also serves the Phase 6 Models screen. ADK and Koog stay available per agent in Agent Management for anyone who prefers their orchestration. Nothing in the app requires either.
**Consequences:** The APK carries about 23 MB of framework code that the default path does not use (L64). Removing a framework is one module and one line in `AgentsModule`. A later phase can remove either if it is never chosen.

## ADR-036 Workflows are templates that compile to the engine's plans; the engine gained a guard and a resume
**Status:** Accepted (built and verified in its phase; approved with that phase)
**Context:** The plan asked for a workflow engine without a second scheduler. Phase 5's engine already runs any plan, records every task and enforces the "no blind retry after an effect" rule. A workflow needs three things the engine did not have: a condition on a step, a way to wait for the person before a step, and a way to start a plan again with some steps already finished.
**Decision:** `WorkflowCompiler` turns a `WorkflowDefinition` into an `ExecutionPlan`; nothing else runs a workflow. A step's condition becomes `PlanNode.guard`, decided by an injected `NodeGuard` (`ConditionEvaluator`: equals, exists, not, over the dotted path of a finished step's output; no expressions, no code). A false guard skips the step, and everything that waits for it. An approval checkpoint compiles to an extra node (`<step>.approval`, the built-in `ApprovalCheckpointAgent`) that the guarded step waits for; declining or letting it expire fails the checkpoint, so the guarded step and its dependents are skipped. The checkpoint asks through `ApprovalRequester` and can only read the answer. A condition may only look at steps the node waits for (the validator and the compiler both check it), so its answer cannot depend on timing. `PlanResumer.resume(plan, completed)` runs a plan with some nodes taken as they ended. The Workflow agent runs a saved workflow inside a request by returning its compiled plan as a delegation.
**Consequences:** One execution path, one set of tests, and no way for a workflow to skip security: its tool calls go through the same executor, audit log and approval flow. The Phase 5 scenarios did not change. The cost is two small additive engine features (guard, resume), both optional.

## ADR-037 Recovery decides from the tool journal; a task with any unrepeatable call goes to the person
**Status:** Accepted (built and verified in its phase; approved with that phase)
**Context:** After the process dies, nobody can tell whether a call that was in flight had its effect. Re-running the step with a fresh idempotency key would repeat it, because the journal can only refuse the same key. The journal has no task column.
**Decision:** The engine prefixes every idempotency key with the task that made the call (`<taskId>|<key>`, in `RecordingToolInvoker`, so every agent gets it); duplicate prevention is unchanged because the same call keeps the same key. Every task row carries the process that wrote it (`ownerProcess`, a fresh identity per start). At start-up, after waiting approvals are expired, `RecoveryCoordinator` finds RUNNING tasks owned by another process and applies `RecoveryClassifier`, a pure table: a task whose journal shows any call to a tool that is not safe to repeat (`ToolSpec.idempotent`, unknown counts as unsafe), whatever its status, becomes NEEDS_REVIEW; every other task is run again. This is slightly stricter than TASK_RECOVERY section 3, which treated a finished unsafe call as "resume from the next node": the finished call belongs to a node that did not finish, and a new attempt would repeat it. A workflow run is resumed (its stored definition is recompiled, finished steps keep their stored outputs, a step in review is treated as failed so its dependents are skipped, and nothing runs it again). A request without a stored workflow cannot be rebuilt: its tasks are closed, or handed to the person, and waiting ones are cancelled. Every status change goes through `TaskStateMachine`.
**Consequences:** No new journal. After a restart no unrepeatable action happens twice (verified by killing the process on the emulator). The price is that a person has to look at a step whose action probably did happen; "Close it" cancels it and nothing runs again. Node outputs are stored (encrypted) with their task so a resumed run can feed them to later steps; they follow the execution tier's retention.

## ADR-038 Long-term memory is written only through `MemoryWriter`, with a reason; retention and deletion are per tier
**Status:** Accepted (built and verified in its phase; approved with that phase)
**Context:** The privacy rule is minimal collection: nothing accumulates silently. Memory needs a visible, deletable place.
**Decision:** Three tiers can be inspected: conversation (the request and the supervisor's answer, at most 40 turns per session, 7 days by default), long-term (`memory_items`, only written with an intent: the person asked, or a workflow declared it; kept until deleted by default) and execution history (finished tasks, their outputs, events, finished runs and plan-scoped shared state; 30 days by default; work that is pending, running or waiting for review is never touched). Content columns are encrypted; tags and times are plain. `MemoryService` is the one class the Shared Memory screen uses; "Delete everything" is followed by `VACUUM`. A Konsist rule keeps `MemoryItemStore` writes inside the writer. The audit log is not part of the tiers: it is append-only by design.
**Consequences:** The retention logic is complete and tested here; it runs at start-up and from the Shared Memory screen. Scheduling it daily (idle and charging) is Phase 9's WorkManager job.

## ADR-039 No vector retrieval in this phase
**Status:** Accepted (built and verified in its phase; approved with that phase)
**Context:** The plan said to add vector retrieval only if an agent need is demonstrated.
**Decision:** None is. No agent reads long-term memory today; recent-first and by-tag retrieval (`MemoryReader`) are enough for what the screen and a workflow need. No embedding model, vector column or similarity code was added.
**Consequences:** Smaller app, no second model to load. If a later agent needs semantic recall, it is a new reader over the same store (a local embedding model through LiteRT and brute-force cosine over a small table, as MEMORY_ARCHITECTURE section 2 sketches), not a change of the tiers.

## ADR-040 One resizable limiter, and a pure budget that every limit obeys
**Status:** Accepted (built and verified in its phase; approved with that phase)
**Context:** Four things limited concurrency in four ways (the engine's semaphore, the inference queue, the per-agent limiter, nothing for plans). A budget from battery, heat and memory has to reach all of them, change while work runs, and never kill work that already holds a permit.
**Decision:** `PriorityGate` is the only limiter. `ResourcePolicy` is a pure table from the phone's condition and the person's limits to a `ResourceBudget`; `ResourceGovernor` publishes it; the engine, the plan scheduler and the model guard each follow it. Work that holds a permit is never stopped for a budget change; only a person's cancel or a timeout stops it. Inference at zero holds new requests and does not fail them; a model is unloaded through a request that bypasses the closed gate once nothing else holds a permit.
**Consequences:** One place to test the rule "a budget change affects only new permits". Hot, low-memory and low-battery behaviour is a table that is tested without a phone and exercised on the emulator through the real operating-system signals (`cmd thermalservice`, `dumpsys battery`, `am send-trim-memory`).

## ADR-041 A foreground service of type `specialUse`, started only by the coordinator, and never needed for correctness
**Status:** Accepted (built and verified in its phase; approved with that phase)
**Context:** Android keeps a process alive for visible work and for a foreground service, and refuses to start the service from the background in most cases. The person may also have denied notifications.
**Decision:** `AgentForegroundService` (`specialUse`, with the Play subtype property) is started by exactly one class, `ForegroundCoordinator`, while the scheduler's active count is above zero, and stops itself at zero. If Android refuses the start, the refusal is logged and counted and the plan runs on: correctness never depends on the service. The Stop action and `onTimeout` cancel every plan, record them as cancelled and give the model back; a service that ends any other way cancels nothing. Plans started by workers run inside the worker's own window.
**Consequences:** The service is a courtesy that keeps the process alive and gives the person a Stop button, not a second executor. On hardware, phone makers may still end the process; recovery (ADR-037) is the answer to that, not the service.

## ADR-042 WorkManager on demand; the restart wake-up is a component the setting switches
**Status:** Accepted (built and verified in its phase; approved with that phase)
**Context:** The workers need the application's dependency graph, which does not exist when WorkManager's start-up initializer runs. A boot receiver that is always on would start the app at every boot whatever the person chose.
**Decision:** The manifest removes only WorkManager's initializer; the application provides the configuration and a worker factory that looks dependencies up when a worker is created. `BootReceiver` is disabled in the manifest and enabled by `BootRecoverySwitch` while the setting is on. `SerialRecovery` makes the start-up recovery and the worker safe to meet.
**Consequences:** With the setting off, the app never starts at boot; with it on, a run cut off by a restart is picked up without the screen. Scheduling workflows has no screen yet (Phase 10); the worker and the scheduling API are built and tested.

## ADR-043 sherpa-onnx as the single offline speech engine, vendored at a pinned release
**Status:** Accepted for Phase 11; confirmed or amended in Phase 13 when the API is verified
**Context:** The voice layer needs streaming speech-to-text, text-to-speech and voice activity detection with no network. Android's `SpeechRecognizer` and system TTS can be network-backed. sherpa-onnx (Apache-2.0) covers all three plus keyword spotting, but has no official Maven Central artifact; the only one found is a third-party repackage.
**Decision:** One engine, imported in exactly one module (`:voice:provider-sherpa`). The pinned release (v1.13.8; v2.x is too new) is taken from the project's own GitHub release: its Kotlin API sources and only the arm64-v8a and x86_64 `.so` files are vendored, with the archive's SHA-256 recorded. The domain contracts are engine-neutral, so replacing the engine touches that module only.
**Consequences:** A supply-chain check by hash instead of a repository; a manual upgrade step; APK growth measured in Phase 13. Details in VOICE_MODELS.md.

## ADR-044 Voice never touches approvals
**Status:** Accepted (owner decision, 2026-11-15)
**Context:** Speech can be misheard, replayed or spoofed, and an approval is the one control an LLM and a request can never satisfy themselves (SECURITY_MODEL).
**Decision:** The voice modules cannot import `ApprovalResolver` (a Konsist rule). A spoken request goes through `AgentSupervisor` like a typed one. When the report says it waited for approval, the assistant speaks one fixed line ("This needs your approval in the app") and no summary of the action. Granting stays a tap in the Approval Centre.
**Consequences:** No change to the approval engine. Hands-free approval is not offered.

## ADR-045 No audio at rest, transcripts not logged
**Status:** Accepted for Phase 11
**Context:** Audio and transcripts are the most sensitive data the app would handle.
**Decision:** Microphone audio is held in a bounded in-memory buffer and dropped when the session ends; nothing is written to disk, logged or sent. Logs and the audit trail hold sizes, timings and a voice tag, never text. Conversation memory keeps the existing capped turns, tagged as voice. Phase 13 proves it with a scan for audio files.
**Consequences:** No replay of a misrecognised utterance; accepted. Privacy Dashboard states the rule.

## ADR-046 Streaming speech: full-precision model, beam search, and silence either side of every utterance
**Status:** Accepted (measured on the emulator with the real model in Phase 13)
**Context:** The chosen streaming model (a 20M-parameter transducer) lost the first words of an utterance, and sometimes the whole utterance with the int8 encoder, when speech began soon after the audio started; the last word was also cut short. The loss depended on the exact lead-in (0.25 s and 0.75 s lost words; 0.5 s and 1 s did not) and was the same whether the audio was fed whole or in 20, 40 or 100 ms pieces, so it is the model, not the feeding.
**Decision:** The full-precision encoder is used (the int8 one is only a fallback), the search is `modified_beam_search`, and `StreamingSpeechToText` feeds 0.5 s of silence before the first sample and 0.5 s after the last. The model's family (`zipformer`) comes from the bundle. The engine's own "nothing was said" endpoint is set past the session's limit so the session, which knows why, ends first.
**Consequences:** About 46 MB more in the APK and a 78 MB model, 110 MB of native memory while loaded (about 15 MB after unload). A person who waits 3 s or more before speaking may still lose a first word (L109). A different or larger model is a bundle change, not a code change.

## ADR-047 Spoken replies: fixed lines for approvals and failures, confirm before run by default, an on-device voice
**Status:** Accepted (Phase 14)
**Context:** Voice now answers aloud. A model answer can contain markup, links and long numbers, can describe or invite an approval, and a misheard request is more likely than a mistyped one.
**Decision:** (1) What is spoken for a request is chosen by `SpokenReply` in the domain, from the report's status and `waitedForApproval`, not by the model: an approval wait is always the one sentence "This needs your approval in the app", failures and misunderstandings are fixed sentences. Voice has no way to approve (ADR-044 unchanged; the Konsist rule still forbids the import). (2) `SpokenText` removes code, links, markup and long digit runs before the voice reads anything and caps the length. (3) A spoken request waits in the text box for the person to run (`runSpokenRequests` is off by default); with it on, the request runs at once but the supervisor's rules, policy and approvals still apply, so a misheard request can do no more than a typed one. (4) Typed requests are never read aloud. (5) The voice is an imported model run on the device by the same engine as speech to text, through the same gate, budget and hash check; nothing is downloaded.
**Consequences:** The model's own wording of an answer is shown but not heard for failures. A person who wants hands-free running turns on one setting and accepts the same security pipeline as typing. The engine's phonemiser data is GPL-3.0 (L116).

## ADR-048 Hands-free voice entry points always open the visible app
**Status:** Accepted (Phase 15)
**Context:** The owner wants to start a voice session without opening the app first. Android 14 forbids creating a microphone foreground service from the background, Android 15 refuses audio focus to an app that is not on screen, and a microphone opened by a background process is the thing a privacy-minded user is most worried about.
**Decision:** The Quick Settings tile, the headset button (`VOICE_COMMAND`) and the assistant gesture (`ASSIST`) each open `MainActivity` on the Dashboard with a request to listen, so listening always starts with the app on screen and the on-screen state shows it. A microphone foreground service (created from that visible state, started only by `ForegroundCoordinator`) keeps the microphone alive only if the person then leaves the app, with a notification that says the microphone is on and has Stop. There is no standing notification and no always-on listener (the wake word, Phase 16, is optional and off by default). On a locked phone with a screen lock the tile asks for the unlock first.
**Consequences:** A hands-free request shows the app for a moment (a deliberate trade of convenience for an accurate microphone indicator). The service type and the entry points need no special permission. A person who wants a standing notification button, or a wake word, gets it only through Phase 16's explicit consent.

## ADR-049 The wake word is optional, off by default, and structurally off when off
**Status:** Accepted (Phase 16)
**Context:** A wake word means a microphone that is open while nobody is talking to the app, which is the thing a privacy-minded owner is most wary of. Android 14 also limits starting a microphone service from the background, and Android 15 refuses audio focus to an app that is not on screen.
**Decision:** (1) Off by default; turning it on shows a consent screen that says what is listened for, that nothing is recorded, kept or sent, the battery cost, the pauses and how to turn it off; the consent is stored with the setting and taken back when it is turned off. (2) The microphone belongs to a `WakeWordRunner` that only `WakeWordForegroundService` creates, so while that service is not running there is no runner and no microphone (a Konsist rule names the one place, and a device check reads the audio service's recording log). (3) The service is a microphone foreground service with a persistent notification and a Turn off action, started only by `ForegroundCoordinator`, with the app on screen: when the setting is on it is started when the person turns it on and again whenever the app comes on screen; after a restart of the phone, or if Android refuses, it stays off until the app is opened. (4) A pure `WakePolicy` decides run or pause from the setting, consent, microphone permission, model, resource budget (battery saver, low battery, heat, low memory), active hours and push to talk; it reacts to changes, with no timer. (5) A hit never answers from the background: with the app on screen it opens the Dashboard listening (the tile's path); with the app away it posts "Heard you - tap to speak", because Android only lets the person's own tap open the app and its microphone (ADR-048). (6) The detector keeps no audio: each frame goes to the engine and is dropped, so nothing said before the phrase is kept (ADR-045). (7) `AndroidAudioSource` serves one listener at a time, so the wake word and push to talk hand the microphone over without coordinating.
**Consequences:** The wake word costs a persistent notification and some battery, and is not available until the app has been opened after a restart. It cannot be a hands-free path that works with the phone asleep in a pocket without the person's tap when the app is away. The phrase is defined by the model bundle's `keywords.txt` (default "Hey computer", measured best on the shipped model); a different phrase needs its tokens made with the model's `bpe.model`.

## ADR-050 Optional Server mode: the models may run on the person's own server
**Status:** Accepted (Phase 17, requested by the owner on 2026-11-17)
**Context:** No suitable phone is available yet for on-device Gemma, speech recognition and speech synthesis, and some people will prefer to run models on their own PC or server. The owner runs Ollama (and a speech server) in Docker and wants to use it from the app, in testing and in production, and to switch between it and the phone at any time.
**Decision:** (1) Two modes, `InferenceMode.LOCAL` (default) and `REMOTE` ("My server"). Exactly one is active, and it covers the language model, speech to text and text to speech together; there is no mixing and no fallback in either direction (an unreachable server is shown, never silently replaced). (2) One new module, `:remote:ollama`, is the only code that opens a connection (Konsist rule `RemoteArchitectureTest`); `:ai`, `:voice`, `:execution`, `:agents` and the tools keep their network bans, and only `:app` may import the module. It talks to Ollama (`/api/chat`, `/api/tags`) and to an OpenAI-compatible speech server such as Speaches (`/v1/audio/transcriptions`, `/v1/audio/speech`), because Ollama has no speech-to-text endpoint. (3) The mode switch is one place, `InferenceModeController`; a `ConnectionChip` on the Dashboard always shows where the models run (Local-only, or Server: host with a connected or not-reachable mark) and opens a one-tap switch. The router's preference, the speech implementations, the voice preconditions and the model readiness all read the same mode at the moment of use. (4) Turning the server on shows a consent dialog naming the host and what is sent (requests, tool results, speech while the person speaks); the agreement covers the two addresses entered and is withdrawn when either changes. No request is made before agreement; the "Test connection" button only lists the servers' models. (5) Only the entered addresses are contacted: redirects are refused; an optional bearer token is sent when set. (6) The manifest now declares `INTERNET` (this supersedes ADR-029's removal and ADR-001's "no network permission"), with a network security config that permits cleartext because self-hosted servers are usually plain HTTP on a private network; Settings warns before plain `http://` to a public address. (7) Approvals stay deterministic local Kotlin and never depend on server output (ADR-044); no audio is written to disk (ADR-045). (8) The Privacy Dashboard reports the mode, the host and that voice goes to it.
**Consequences:** The guarantees "no network permission" and "no transmission of agent state" are no longer true of the build; they are true while the person has not turned Server mode on, and the Privacy Dashboard says which applies. ML Kit's telemetry transport (the reason for ADR-029) can now use the permission the app holds; this is recorded as L138. The person's server sees their prompts, and an unauthenticated Docker server is open to anyone on the network (the compose README says how to restrict it). A server is slower to answer than to start and needs the phone to reach it.

## ADR-051 Versioned releases and over-the-air update from the person's own server
**Status:** Proposed (Phase 18, requested by the owner on 2026-11-18 and revised the same day; not built until Phase 17 is approved and the owner says start)
**Context:** Updating the app meant downloading an APK, uninstalling, installing and re-entering the settings. Same package, same signing key and a rising `versionCode` already make Android install a new APK as an update that keeps all data (L146); what is missing is a version per release, telling the person about it, and installing it without a PC.
**Decision:** (1) Every published release gets a new `versionName` (`major.minor.release`, release bumped by `publish-update.ps1` from `version.properties`) and a rising `versionCode`. (2) The app checks once a day (Wi-Fi, battery not low) and posts a notification "Version X is available. Update?"; Yes starts the update, Not now and Skip this version are offered. The check is off until the person saves an HTTPS address (their own server or ngrok) and agrees to the named host; redirects are refused (the ADR-050 pattern). (3) The server offers `version.json` and the signed APK; the app downloads it, checks size and sha256, then checks with `PackageManager` that package name and signing certificate equal the running app's and the version is higher; the signature, not the checksum, is the trust anchor. (4) Install goes through `PackageInstaller`; Android shows its own confirmation (later updates may skip it on Android 12 and later), no FileProvider. (5) New module `:update` holds the network, file and worker code; only `:app` knows it; the Konsist rule on connections allows `:update` and `:remote:ollama` only. (6) Settings stay in DataStore and Room and are never touched by an update; the signing key must never change; any Room schema change must ship a migration. (7) `REQUEST_INSTALL_PACKAGES` is declared; the Privacy Dashboard names the update host when one is saved.
**Consequences:** One tap on a notification replaces download, uninstall, install and reconfiguration. The build that first holds the updater must be installed by hand once. A lost or changed key forces one manual reinstall. The app gains a second outbound destination and a daily background check, both shown to the person and off until they agree.

## ADR-052 Run changes settings and opens the camera by itself
**Status:** Accepted (Phase 19, requested by the owner on 2026-11-18)
**Context:** The owner expects a plain request in "Ask your agents" to be carried out (take a picture, set the volume, set the brightness) with no manual settings work. Volume already existed but was broken by a stream-name mismatch (`media` vs `music`). Camera capture and brightness did not exist.
**Decision:** Add two tools behind the existing agents and registry: `camera.open` (system still-photo camera intent, the camera app saves the photo, no permission) and `brightness.set` (`Settings.System`, needs the special permission WRITE_SETTINGS, which the tool opens the grant page for when missing). Both go through the normal risk policy and audit. Silent mode, Wi-Fi and Bluetooth stay out: Android requires notification-policy access or forbids apps from toggling them.
**Alternatives rejected:** an in-app CameraX preview (needs the CAMERA permission and more UI for no gain, the system camera does it); `ACTION_IMAGE_CAPTURE` with a result (needs result plumbing through the Activity to learn the photo was taken, deferred).
**Consequences:** "Take a picture" and the brightness and volume requests work from Run. Brightness needs a one-time grant. The app does not know whether the photo was taken.

## ADR-053 Run plays a YouTube song and sends a message through the Accessibility agent
**Status:** Accepted (Phase 20, requested by the owner on 2026-11-18)
**Context:** The owner wants "play <song> on YouTube" and "write and send a message" to finish without manual taps, typed or spoken. The YouTube app has no official play-this-song call, and Android gives apps no silent SMS send without `SEND_SMS`, which this app does not declare.
**Decision:** Open YouTube Music on the song (its play-from-search request) or the SMS draft with a normal intent, then let the existing Accessibility agent press Play or the Send button. (Changed on the phone: the YouTube app's results put ads above the first video.) The tap is a fixed step (a label, no model), retried while the screen loads. `ui.click` gets optional `first`, `avoid` and `wholeWord`. The Send tap keeps its sensitive-label rule, so it needs the owner's approval, and voice never grants an approval (ADR-044): a spoken send waits for a tap on Approve.
**Alternatives rejected:** `SEND_SMS` (a banned permission here, `verify-manifest.ps1`); YouTube Music's play-from-search intent (not the owner's choice).
**Consequences:** Needs the Accessibility service on. Breaks if YouTube or Messages rename their controls. The app does not learn that the song plays or the message arrived.

## ADR-054 The voice models ship inside the APK and load themselves
**Status:** Accepted (Phase 20, requested by the owner on 2026-11-18)
**Context:** Voice needs three model bundles (speech to text, voice, wake word). Importing them by hand from a file picker failed the owner's expectation that the app just works, and the files had only ever lived in a temporary work folder.
**Decision:** Pack the three zips in `assets/voice-models` (stored uncompressed) and have `BundledVoiceModels` import any that are missing at each start, using the existing `VoiceAssetImporter` (safe unzip, hash, manifest). The wake word still needs the person's opt-in and consent; only the model files are automatic. Nothing is downloaded.
**Consequences:** The APK grows by about 110 MB (debug 254 MB, release 230 MB), so the first install and each over-the-air update are bigger. The voice bundle contains the eSpeak NG data, which is GPL-3.0 (L116): the owner must decide before the APK is shared with anyone else.


## ADR-055 "Always allow": a person can stop being asked about one kind of action
**Status:** Accepted (Phase 20, requested by the owner on 2026-11-19: "should not ask for approvals again and again")
**Context:** Sending a message needs an approval each time (the Send tap is a sensitive label). One approval is single-use and bound to the exact arguments (ADR-044), so a second message asked again.
**Decision:** The Approval Centre's confirm dialog gets "Always allow this". A tap there approves the request and stores a kind in the settings store: the tool name, plus the lower-cased label of the control it acts on when the tool has one (`ui.click|send`; `sms.draft`). `ApprovalGate` skips asking when a call's kind is stored. Never storable: tools whose side effect is destructive or financial; critical risk is denied by policy before the gate. The "Always allowed" tab lists every kind with a Remove button. Only `presentation.approvals` writes it (Konsist: `StandingApprovals` is referenced only from the registry, the Approval Centre, DI and fakes); agents and workflows can only ask whether a kind is covered.
**Alternatives rejected:** Remember per tool name only (one tap on "ui.click" would allow every high-risk click, "Delete" included); remember per recipient (the owner chose per kind of action); a time limit (not requested).
**Consequences:** A spoken request for a remembered kind runs without a card. Voice still can never approve (ADR-044); the person's earlier tap did. The owner can revoke any kind in the Approval Centre. Related change: a tap now waits up to 8 s for the target app to be in front instead of refusing at once, and the Approval Centre steps aside when its last request is decided, so the Messages draft is in front for the Send tap.

## ADR-056 Default phone app and call-answering assistant (speakerphone bridge)
**Status:** Accepted (Phase 21, requested by the owner on 2026-11-20)
**Context:** The owner wants this app to be the phone app and the agent to place and answer calls and say a script. Android gives no third-party app, even the default dialer, access to call audio: speech cannot be injected into the call and the far end cannot be recorded.
**Decision:** (a) The dialer is a UI shell over Telecom (`InCallService`, `RoleManager.ROLE_DIALER`, `TelecomManager.placeCall`); only `:tools:telecom` imports `android.telecom`. (b) The assistant uses the speakerphone: speaker on, the script is played aloud, the microphone hears the other person, the offline speech model transcribes; it never listens while speaking. (c) Call transcripts are text only, never audio, encrypted with the existing `FieldCipher`, off by default, with delete and JSONL export; this supersedes ADR-045 for calls only, and a spoken notice plays first when they are on. (d) The agent answers only on a typed, spoken or tapped request, never by rule. `phone.call` is HIGH risk and needs an approval each time (ADR-044, ADR-055); voice and the model never approve.
**Alternatives rejected:** Auto-answer rules (owner chose "only when told"); call-audio capture or injection (not available to apps); storing audio.
**Consequences:** Quality depends on the phone's speaker, microphone and room (a spike decides what ships). The other person hears the room. Recording-consent law is the owner's responsibility.

## ADR-057 Phase 21A: two-way SIM call audio is not available to an ordinary app
**Status:** Proposed (Phase 21A, owner brief 2026-11-20; final once the in-call probe and the Bluetooth test are recorded)
**Context:** The owner wants a local AI that hears and speaks on a real SIM call. The speakerphone bridge failed (L158). The phone is a locked, unrooted user build.
**Decision:** Do not build 21B to 21G on the phone's own call audio. Reading call audio needs `CAPTURE_AUDIO_OUTPUT` (system apps), and no API lets an app speak into the uplink. The only routes left are a second device over Bluetooth HFP, or a system-level change the owner has not approved.
**Alternatives rejected:** Speakerphone bridge (measured: fails); VoIP instead of the SIM (needs approval); cloud audio; root or custom ROM (owner decision).
**Consequences:** The assistant stays local speech plus transcripts until the owner picks an alternative architecture.

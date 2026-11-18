# Coding Standards

These rules are **standing project requirements** set by the owner: *always reuse existing functionality, follow DRY, keep cognitive complexity low, one function does one job.* Tooling enforces them wherever it can.

## 1. Reuse first (DRY)

Before you write a new class, function, fake or extension:

1. Search `:core:common` (results, errors, dispatchers, time, IDs, JSON, retry/timeout).
2. Search `:domain` (models and interfaces).
3. Search `:core:testing` (fakes, builders, rules, mock agents).
4. Search the module of every earlier phase listed in the current phase plan's **"Reuse from earlier phases"** section.
5. If something close exists, **extend or generalise it**. Don't copy it.

### Single implementations (never duplicate these)

| Concept | One home |
|---|---|
| Success/failure return | `AppResult<T>` + `AppError` (`:core:common`) |
| Retry and timeout | `withRetry`, `withTimeoutResult` (`:core:common`) |
| JSON config | `AppJson` (`:core:common`) |
| Tool argument validation | `ArgumentValidator` (`:tools:registry`) |
| Tool result mapping | `ToolResultMapper` (`:tools:registry`) |
| Risk/policy decision | `RiskClassifier`, `PolicyEngine` (`:core:security`) |
| Encryption | `FieldCipher` (`:core:security`) |
| Sensitive-word matching (Pay/Delete/Send…) | `SensitiveActionLexicon` (`:core:security`), used by both accessibility and policy |
| Capability checks | `DeviceCapabilityManager` |
| Intent launching, API-level checks, app labels, log redaction | `IntentLauncher`, `Sdk.atLeast`, `AppLabelResolver`, `Redactor` (`:core:platform`) |
| Structured logging | `StructuredLogger` |
| Test fakes | `:core:testing` only, never re-declared per module |
| Compose building blocks | `presentation/components` (status chip, section card, empty state, list row) |

Shared **build** configuration lives in `build-logic/` convention plugins. Per-module `build.gradle.kts` files only declare the plugin ID, namespace and dependencies.

## 2. One function, one job (SRP)
- A function does one thing at one level of abstraction. If you need "and" to describe it, split it.
- Target **≤ 30 lines** per function (detekt `LongMethod` = 30).
- Separate **decision** from **effect**. For example, `RiskClassifier.classify()` is pure and `ToolExecutor.execute()` performs the effect.
- Separate **mapping** from **I/O**. For example, `UiTreeSerializer` (pure) is separate from `AccessibilityTreeReader` (touches `AccessibilityNodeInfo`).
- A class has one reason to change. Prefer several small collaborators to one manager.

## 3. Cognitive complexity
- **≤ 10 per function** (detekt `CognitiveComplexMethod`, threshold 10).
- Nesting depth **≤ 3** (`NestedBlockDepth`).
- Conditions with **≤ 3** boolean terms (`ComplexCondition`). Extract a named predicate otherwise.
- Techniques:
  - Use early returns / guard clauses instead of nested `if`.
  - Use `when` over sealed types instead of flag combinations.
  - Use table-driven mapping (`Map<String, Int>`) instead of long `when` chains for static lookups (e.g. stream names → `AudioManager` constants).
  - Name intermediate predicates: `val isAmbiguous = matches.size > 1`.
  - Use collection operators (`filter`, `firstOrNull`, `partition`) instead of manual loops with flags.

## 4. Kotlin and coroutines
- Structured concurrency only. `GlobalScope` is a forbidden import.
- Inject `DispatcherProvider`. Never hard-code `Dispatchers.IO` in production classes.
- Never block Main. No `runBlocking` outside tests.
- `CancellationException` is always rethrown. `runCatching` around suspend calls must use the `suspendRunCatching` helper (`:core:common`), which rethrows cancellation.
- Expose `StateFlow`/`SharedFlow`, never `MutableStateFlow`, from public APIs.
- Use immutable data classes for state. Use `copy()` for updates.

## 5. Android
- Keep Android APIs behind interfaces in `:domain` or the tool module's `api` package, so pure logic is JVM-testable.
- Release `AccessibilityNodeInfo` references (API < 33 requires `recycle()`) through one helper, `NodeRef.use {}`.
- Check the API level through one helper, `Sdk.atLeast(level)`. It is annotated `@ChecksSdkIntAtLeast(parameter = 0)` so Android Lint recognises it as a guard; without the annotation lint reports `NewApi` errors on correct code (found in Phase 2). Never use inline magic numbers.
- Never request or attempt to grant protected permissions programmatically. Deep-link to Settings.

## 6. Security coding rules
- No tool executes outside `ToolExecutor`.
- No logging of notification bodies, message text or typed input unless the user enables debug content logging. Redaction goes through `Redactor`.
- An LLM output is **data**, never a command for the security layer.

## 7. Testing rules
- Write tests alongside code, in the same phase.
- Fakes come from `:core:testing`. Mocks (MockK) are only for verifying interactions with Android framework classes.
- Use Turbine for Flow assertions and `runTest` with virtual time for timeouts and delays.
- Never weaken or delete an assertion to get a pass.

## 8. Enforcement

| Rule | Tool | Setting |
|---|---|---|
| Cognitive complexity | detekt `CognitiveComplexMethod` | threshold 10 |
| Function length | detekt `LongMethod` | 30 |
| Nesting | detekt `NestedBlockDepth` | 3 |
| Condition size | detekt `ComplexCondition` | 3 |
| Class size | detekt `LargeClass` | 300 |
| No GlobalScope | detekt `ForbiddenImport` | `kotlinx.coroutines.GlobalScope` |
| Layer boundaries | Konsist architecture tests | see ARCHITECTURE §4 |
| Android correctness and security | Android Lint | `warningsAsErrors` for Security/Correctness |
| Formatting | detekt-formatting (ktlint rules) | default |

A suppression (`@Suppress`) needs a comment that explains why and links to an issue or ADR.

## Appendix A — Spec engineering rules (verbatim, §25)
1 Idiomatic Kotlin · 2 Structured concurrency · 3 Never GlobalScope · 4 Never block main · 5 DI · 6 Android APIs behind interfaces · 7 AI independent of native tools · 8 Framework adapters independent · 9 Validate every tool argument · 10 Security before execution · 11 LLM never approves its own actions · 12 Never silently send messages · 13 Never silently execute destructive operations · 14 Never bypass permissions · 15 Never blindly retry uncertain actions · 16 Encrypt sensitive persisted data · 17 Avoid unnecessary sensitive-data collection · 18 No external transmission of internal data · 19 Structured logging · 20 Tests alongside implementation · 21 Keep the app buildable · 22 Document SDK limitations · 23 No fabricated APIs · 24 No circular dependencies · 25 Avoid unnecessary abstractions · 26 Prefer deterministic execution · 27 Never skip emulator validation · 28 No new phase without approval · 29 Mock agents before real LLM · 30 Distinguish emulator from physical validation · 31 Measure resources · 32 Preserve approved functionality.

## 9. Lessons applied in Phase 2
- One result type, one chaining helper: `AppResult` with `map`, `fold` and `andThen` (first failure short-circuits). Facades are a few lines of chained steps; helpers that would push a class over detekt's 11-function limit move into small collaborators (`ScreenTargets`, `AppResolver`, `ActionInputValidator`).
- Rich interface in `:domain`, spec-named wrappers on the class: one implementation, two entry points, no duplicated logic.
- Platform-version differences are verified on the matching emulator and stated in the test (assert on the version where it was observed, skip with a reason elsewhere); never silently weaken an assertion.
- Debug-only code lives in `src/debug` and is never referenced from `src/main`.

## 10. Lessons applied in Phase 3
- **Split a stage, not a method:** the executor grew from one idea to four small classes (`ToolGate`, `ApprovalGate`, `ToolRunner`, `ToolExecutor`) so each stays under the complexity limit and can be tested alone. The first draft of `ToolRunner.run` had three returns; it became a sequence of named steps.
- **Use the type system as a gate:** `ValidatedArgs` has an internal constructor, so "arguments were validated" is a compile-time fact, not a convention.
- **One rulebook, two implementations:** when a fake must mimic persistence (the approval store), give it the same compare-and-set rules and test both against the same scenarios.
- **Hilt modules count towards the 11-function limit:** split modules by concern (`SecurityDaoModule`, `SecurityModule`) instead of suppressing the rule.
- **Do not hide security in a converter:** explicit encryption in one class (`ApprovalSealer`) beats a Room `TypeConverter` that cannot receive its dependencies.
- **Fix layout defects at the root:** controls that must all stay reachable go in a column; a Compose test must click the last control, not just the first.
- **Heredoc and quoting:** long scripts and multi-line edits go in a file written with the editor tool and run, not inline in a shell command.

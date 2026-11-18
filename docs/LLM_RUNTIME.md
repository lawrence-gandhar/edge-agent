# Local LLM Runtime

**Modules:** `:ai:runtime`, `:ai:provider-litert`, `:ai:provider-gemini`, `:ai:framework-adk`, `:ai:framework-koog` · **Phases:** 6 (providers), 7 (frameworks)

## 1. Constraints
- **On-device only.** There is no cloud provider class anywhere in the codebase, so there is nothing to fall back to.
- If no suitable model is available, return `InferenceResult.Unavailable(reason)` and surface it in the UI.
- Prefer deterministic Kotlin. Inference is used only where language understanding is actually required.

## 2. Research findings (Nov 2026; exact versions pinned and re-verified in Phase 0 build)

| Runtime | Access | Tool calling | Emulator | Notes |
|---|---|---|---|---|
| **LiteRT-LM** | `com.google.ai.edge.litertlm:litertlm-android`; Kotlin API stable; `Engine(EngineConfig(modelPath, backend))`, must be `close()`d | **Yes**: Kotlin `@Tool` ToolSet or OpenAPI tool specs | CPU backend expected to work on x86_64 AVD (to be verified) | Primary backend. Gemma `.litertlm` model files are side-loaded |
| **Gemini Nano** via ML Kit GenAI Prompt API | `com.google.mlkit:genai-prompt` (beta); routed through AICore; needs Kotlin ≥ 2.3.0 | **Only Gemini Nano 4 (PREVIEW release stage)** on supported devices | Not expected | Battery quotas; no background use; availability is checked at runtime, never assumed from API level |
| **ADK for Kotlin / Android** | 1.0 (Sep 2026); KMP core, backend-agnostic | LiteRT-LM backend: yes. ML Kit backend: **not yet** | Via LiteRT-LM | Used as a per-turn adapter (ADR-002) |
| **JetBrains Koog** | 1.0; `prompt-executor-litert-client` for on-device | Via LiteRT | Via LiteRT-LM | Alternative adapter; isolated module |

**Unverified items (Phase 0 build/Phase 6):** exact artifact coordinates and versions, whether ADK and Koog bundle conflicting `litertlm` versions, the emulator CPU backend's behaviour, and the Gemma model variant that fits in 8 GB AVD RAM.

## 3. Contracts (`:ai:runtime`)

```kotlin
interface LLMProvider {
    val id: ProviderId
    suspend fun probe(): ProviderAvailability            // Available(caps) | Downloadable | Unavailable(reason)
    suspend fun load(model: ModelDescriptor): AppResult<LoadedModel>
    suspend fun unload()
    suspend fun generate(request: InferenceRequest): InferenceResult
}

data class ModelCapabilities(
    val contextWindowTokens: Int, val supportsToolCalling: Boolean,
    val supportsStreaming: Boolean, val supportsBackground: Boolean, val approxRamMb: Int,
)

data class InferenceRequest(
    val requestId: RequestId, val agentId: AgentId, val priority: InferencePriority,
    val systemPrompt: String, val messages: List<ChatTurn>,
    val tools: List<ToolSpec> = emptyList(), val maxOutputTokens: Int, val timeout: Duration,
)

sealed interface InferenceResult {
    data class Text(val text: String, val usage: TokenUsage?) : InferenceResult
    data class ToolCalls(val calls: List<ToolCallRequest>, val usage: TokenUsage?) : InferenceResult
    data class Unavailable(val reason: String) : InferenceResult
    data class Failed(val error: AppError) : InferenceResult
}
```

## 4. Components (one job each)

| Class | Job |
|---|---|
| `ModelRouter` | Chooses a provider and model for a request (see MODEL_MANAGEMENT §3). Pure decision over a `RoutingContext` snapshot |
| `InferenceScheduler` | Priority queue + `Semaphore(inferencePermits=1)` + per-request timeout. The only entry point to providers |
| `ContextWindowManager` | Fits system prompt, tool specs and messages into the window: truncate oldest turns, then summarise placeholder. Counts with the provider tokenizer when exposed, otherwise a conservative chars/3.5 estimate |
| `ToolCallLoop` | Controlled loop: generate → parse `ToolCalls` → `ToolInvoker` (security pipeline) → append results → repeat. Bounded by `maxToolRounds` (default 4) |
| `PromptToolCallingCodec` | For models **without** native tool calling: renders tool schemas into the prompt and parses a strict JSON reply, with schema validation and one repair attempt, then failure |
| `LiteRtLmProvider` | Adapter over the LiteRT-LM `Engine` / `Conversation` |
| `GeminiNanoProvider` | Adapter over the ML Kit `GenerativeModel`. Reports `supportsToolCalling=true` only when the Nano 4 preview model is confirmed |

The tool-call loop **never** executes a tool directly. It goes through the same `ToolInvoker` as everything else, so a model proposing a HIGH-risk call triggers the normal approval flow. A model's output can't approve anything.

## 5. Framework adapters (Phase 7)

```kotlin
interface AgentRuntimeAdapter {          // implemented by :ai:framework-adk and :ai:framework-koog
    val id: String
    suspend fun runTurn(agent: AgentDescriptor, input: AgentInput, ctx: AgentExecutionContext): AgentResult
}
```
- `AdkRuntimeAdapter` builds an ADK agent bound to the LiteRT-LM backend and wraps our authorised tools as ADK tools. Each wrapped tool calls `ctx.tools.invoke(...)`, so the security pipeline still applies.
- `KoogRuntimeAdapter` does the same with Koog's LiteRT executor.
- `NativeRuntimeAdapter` (our `ToolCallLoop`) is the reference implementation and the fallback when a framework is disabled.
- The adapter is chosen per agent in Agent Management. Its default is decided in Phase 7 from measured results.

## 6. Tests (Phase 6)
Provider probe → `Unavailable` handling, the router never returns a provider that failed its probe, there is no network call (strictOffline has no INTERNET permission, so instrumented tests also assert `SecurityException`-free operation with networking disabled), context truncation, malformed tool JSON → repair → failure, scheduler priority and permit limits, timeout, load/unload memory release, and real inference on `Agent_API35` with a small Gemma model.

## 7. As built in Phase 6
Verified against the real artifacts (versions pinned in `gradle/libs.versions.toml`): `com.google.ai.edge.litertlm:litertlm-android` **0.19.1** (Kotlin 2.4 metadata, ships `arm64-v8a` and `x86_64` libraries only) and `com.google.mlkit:genai-prompt` **1.0.0-beta5**. The signatures used were read from the AARs, not from documentation.

| Piece | What it is |
|---|---|
| `LLMProvider` | `probe()`, `load(model): AppResult<Long>` (milliseconds), `unload()`, `generate(request)`. Text in, text out: **there is no `ToolCalls` result and no native tool calling** (ADR-030); `supportsNativeToolCalling` is false for both providers |
| `LiteRtLmProvider` | `Engine(EngineConfig(modelPath, Backend.CPU(), maxNumTokens = 4096, cacheDir))`. A fresh `Conversation` per request, built from the request's turns (user and model turns are merged so they alternate, as Gemma's template needs); the reply is collected from `sendMessageAsync`; the conversation is cancelled and closed in `finally`, so cancelling the coroutine stops generation (23 to 68 ms on API 35) |
| `GeminiNanoProvider` | `Generation.getClient().checkStatus()` decides availability (`AVAILABLE` only); everything else, and any exception, is Unavailable with a reason. Generation uses `generateContent(String)` over a transcript. Never run on a device with AICore |
| `ModelRouter` | A preference order (`litert-lm`, then `gemini-nano`) over the providers that reported Available. Nothing outside the list is ever considered |
| `InferenceScheduler` | Priority queue (interactive before background, then first come first served) over a fixed number of permits (default 1). A cancelled waiter leaves the queue |
| `ContextWindowManager` | Drops oldest turns first; refuses a request whose system prompt, tools and newest turn alone do not fit. Token counts are an estimate (L55) |
| `PromptToolCallingCodec` | Describes the tools (from the registry's own schemas) and parses `{"tool_call": {"name", "arguments"}}`; checks the name against the tools the model was told about; produces one repair prompt |
| `ToolCallLoop` | Generate, parse, run through `ToolInvoker`, report the outcome to the model, repeat. Stops on approval needed, on a second malformed reply, and at the round limit (4). Every proposal is audited by the pipeline under the principal `model-loop`, which is allowed only `device.status`, `flashlight.toggle` and `ui.click` |
| `ModelManager` | One loaded model; load and unload go through the scheduler; idle unload (5 minutes) |
| `InferenceGateway` | Router, context fitting, scheduler and the request's timeout behind one call; `Unavailable` carries every provider's reason |

Flow of one request: `ModelsScreen` (or an agent in Phase 7) -> `ToolCallLoop` -> `InferenceGateway` -> `ModelRouter` -> `ContextWindowManager` -> `InferenceScheduler` -> `LiteRtLmProvider` -> LiteRT-LM engine. A proposed tool call returns to `ToolCallLoop` -> `ToolInvoker` -> the Phase 3 pipeline.

Measured with Gemma 4 E2B on the CPU backend: see TEST_RESULTS (Phase 6 baseline). The ADK/Koog dependency-conflict question (ADR-008) is still open and belongs to Phase 7.

## 8. Adapter results (Phase 7)
The three `AgentRuntimeAdapter`s (native loop, Google ADK 1.5.0, JetBrains Koog 1.3.0) were run with the real model on the same task. Each framework's own LiteRT-LM model was **not** used: it would load a second copy of the weights outside the scheduler and pin an older runtime (ADR-032). Instead ADK's `Model` and Koog's `LLMClient` are implemented over `InferenceGateway`, and each framework's tool type is a thin wrapper over the turn's `ToolInvoker`.

| Measure (API 35 emulator, CPU, Gemma 4 E2B) | Native | ADK | Koog |
|---|---|---|---|
| Contract suite (13 cases) | pass | pass | pass |
| Notification summary, 3 runs | 6.1, 6.2, 6.6 s | 6.2, 6.2, 6.5 s | 6.1, 6.9, 6.2 s |
| A model-proposed `device.status` reaches the pipeline | yes | yes | yes |
| Extra dependencies | none | Google GenAI/auth/OpenTelemetry client code | Ktor client and server, kotlin-reflect, SLF4J |
| Release APK growth | none | together about +14.5 MB | |

The model's time dominates, so the adapters are equivalent on speed; the native loop is the default (ADR-035). A turn is capped at a number of executed tool calls (`AgentTurn.maxToolCalls`) in every adapter; the Automation agent allows one.

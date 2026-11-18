# Phase 6 — Local AI Inference

## 1. Goal and exit gate
Add provider-independent, on-device inference with routing, scheduling, context management and a controlled tool-calling loop.
**Exit gate:** *At least one verified local inference backend must operate successfully on the configured test environment.* If Gemini Nano is unavailable on the emulator, test LiteRT-LM and document that Gemini Nano still needs physical-device validation.

## 2. Status
`AWAITING_APPROVAL` (implemented and verified on API 35, 26 and 37, 2026-11-14). Only the owner can set `APPROVED`. Owner decision: use a small Gemma variant; the smallest ungated one was verified (see section 14).

## 3. Prerequisites
Phase 5 `APPROVED`. A Gemma `.litertlm` model file is on the host (the owner picks the variant; it must fit in 8 GB AVD RAM).

## 4. Scope
**In:** `LLMProvider`, `ModelCapabilities`, `InferenceRequest/Result`, `ModelManager`, `ModelRouter`, `InferenceScheduler`, `ContextWindowManager`, `ToolCallLoop`, `PromptToolCallingCodec`, `LiteRtLmProvider`, `GeminiNanoProvider`, model import (SAF/adb) with SHA-256, `models` table (migration), capability probes `GEMINI_NANO`, `LOCAL_MODEL_RUNTIME`, `LOCAL_MODEL_INSTALLED`, and a basic Model Management screen (list, import, load/unload, test prompt).
**Out:** ADK/Koog adapters and real agents (P7). Resource-aware throttling beyond static limits (P9).

## 5. Gradle modules touched
New: `:ai:runtime`, `:ai:provider-litert`, `:ai:provider-gemini`. Modified: `:core:database` (models), `:app` (bindings, probes), `:presentation` (Models), `:core:testing` (`FakeLlmProvider`).

## 6. Components
See LLM_RUNTIME §3–4 and MODEL_MANAGEMENT §2–3.

## 7. Reuse from earlier phases
- `ToolInvoker` (P3) is the **only** execution path for `ToolCallLoop`
- `JsonSchemaGenerator` (P3) produces tool specs for providers and the prompt codec
- `ArgumentValidator` (P3) validates model-proposed arguments (it already runs inside `ToolExecutor`; the codec doesn't re-validate)
- `CapabilityProbe` pattern + `DeviceCapabilityManager` (P1)
- `AdjustableSemaphore` (P5) for inference permits
- `withTimeoutResult` (P1), `AppResult` (P1), migration harness (P3/P4)
- `FakeLlmProvider` follows the `ScriptedAgent` style (P5) for scripted responses

## 8. Implementation steps
1. Verify the current LiteRT-LM and ML Kit Prompt API docs/signatures and pin versions (record in ADR-008).
2. `:ai:runtime` contracts + `ModelRouter` (pure predicates) + `InferenceScheduler` + `ContextWindowManager`.
3. `ToolCallLoop` + `PromptToolCallingCodec` (strict JSON, one repair attempt).
4. `LiteRtLmProvider` (Engine lifecycle, CPU backend on the emulator, native tool calling where supported).
5. `GeminiNanoProvider` (availability probe → `Unavailable` on the emulator; tool calling only if Nano 4 is detected).
6. `ModelManager` (single loaded model, Mutex, idle unload) + import with hash.
7. Models screen + "test prompt" box (runs through the scheduler).
8. `adb push` the model to the AVD and import it; run inference; record load time, tokens/s and PSS.

## 9. Test plan
| Test | Level |
|---|---|
| Capability detection per provider (fakes); Gemini probe on emulator → Unavailable | Unit + emulator |
| Model unavailable → `InferenceResult.Unavailable` with reasons; **no other provider attempted beyond local ones** | Unit |
| No cloud fallback: dependency check (no cloud SDK), merged manifest has no INTERNET, no provider class performs network I/O (Konsist: no `java.net`/OkHttp imports in `:ai:*`) | Build + architecture |
| Inference success (FakeLlmProvider + real LiteRT on emulator) | Unit + emulator |
| Inference failure / timeout / cancellation | Unit |
| Context limits: truncation order, oversize system prompt rejected | Unit |
| Tool-calling adapter: native and prompt-codec paths; malformed JSON → repair → fail; HIGH-risk proposal → AwaitingApproval | Unit + emulator |
| Resource management: one model loaded; switch unloads first; idle unload | Unit + emulator (PSS drops after unload) |
| Offline inference: Wi-Fi/data disabled, prompt still answered | Emulator |

## 10. Acceptance criteria
- [x] LiteRT-LM + Gemma produces correct-shaped output on `Agent_API35` offline
- [x] A tool call proposed by the model executes only through the security pipeline
- [x] Gemini Nano detection degrades gracefully; physical validation marked PENDING
- [x] Load time, latency, tokens/s and memory recorded
- [x] Phase 5 scenario suite still green (regression)

## 11. Physical-device validation pending
Gemini Nano availability, Nano 4 tool calling, GPU/NPU LiteRT backends, real inference latency/thermal behaviour.

## 12. Risks and mitigations
| Risk | Mitigation |
|---|---|
| Emulator CPU inference too slow / OOM | Smallest Gemma variant; generous timeouts in emulator tests; document latency as non-representative (L8) |
| LiteRT-LM API differs from docs | Verify against the published sample/source before coding; adapter isolates changes |
| Small model produces invalid tool JSON | Codec repair + schema validation; deterministic paths preferred |

## 13. Docs to update
LLM_RUNTIME, MODEL_MANAGEMENT, OFFLINE_OPERATION, KNOWN_LIMITATIONS (L1/L2/L8 evidence), TEST_RESULTS (+ inference baseline), ARCHITECTURE_DECISIONS (ADR-003/004 → Accepted), IMPLEMENTATION_STATUS.

## 14. Deviations from this plan (as built)
- Models: the plan assumed the owner would pick a Gemma `.litertlm` file. The owner chose a small variant. Gemma 3 1B (584 MB) is license-gated on Hugging Face, so a download needs the owner's own acceptance; the smallest ungated Gemma, **Gemma 4 E2B (2.6 GB)**, was used for every verification. The provider takes any `.litertlm` file, so Gemma 3 1B drops in unchanged once the owner has downloaded it.
- No native tool calling: both providers are text in, text out and tools go through `PromptToolCallingCodec` (one path, tested with a real model). `InferenceResult` therefore has no `ToolCalls` case.
- `LLMProvider.load` returns the load time (`AppResult<Long>`); `ModelDescriptor`, `ModelStore` and `ModelManagement` live in `:domain`.
- `AdjustableSemaphore` was not used; the scheduler owns a fixed permit count and a priority queue.
- `ModelRouter` is a preference order over available providers (resource-aware routing is Phase 9).
- Import offers the system file picker and the app's models folder (the `adb push` route). SHA-256 is computed and shown, not compared with an entered value.
- Capability probes were added to the existing probe set (one class per capability).
- The Gemini Nano provider was written against the real 1.0.0-beta5 signatures but has never run on a device with AICore.
- Extra: a debug-only entry point, `scripts/push-model.ps1`, and `scripts/acceptance-phase6.ps1`.

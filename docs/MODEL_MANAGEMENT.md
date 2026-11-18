# Model Management

**Module:** `:ai:runtime` · **Phase:** 6 (core), 9 (resource-aware load/unload), 10 (UI)

## 1. Model inventory
- Model files live in app-private storage: `filesDir/models/<modelId>/`.
- Import paths (strictOffline): `adb push` to the app's external files directory followed by **Import** in the UI, or a SAF document picker. The app copies the file and verifies its SHA-256 against the user-entered or catalog value.
- `ModelDescriptor(id, displayName, providerId, filePath?, sizeBytes, sha256, capabilities, minRamMb)` is persisted in Room (`models` table).
- Gemini Nano has no file. Its descriptor is synthesised from the ML Kit availability probe.

## 2. ModelManager (one job: lifecycle of the single loaded model)
```kotlin
interface ModelManager {
    val state: StateFlow<ModelRuntimeState>   // Unloaded | Loading(id) | Loaded(id, loadMs, ramMb) | Failed(id, error)
    suspend fun ensureLoaded(id: ModelId): AppResult<LoadedModel>
    suspend fun unload(reason: UnloadReason)
}
```
- At most **one** large model is loaded at a time (ADR-004).
- `ensureLoaded` is `Mutex`-guarded. Switching models unloads first.
- An idle timeout (default 5 min without requests) triggers unload. Memory-pressure signals (`onTrimMemory`) and the ResourceManager also trigger unload.
- Load time and resident memory are measured and recorded in `TEST_RESULTS.md` baselines.

## 3. ModelRouter decision
Inputs come from `RoutingContext`: available models (probe results), load state, the request's needs (`requiresTools`, `estimatedTokens`, `background`), and the ResourceSnapshot (free RAM, battery %, charging, thermal status).

Decision steps, each a small pure predicate function (keeps cognitive complexity low):
1. `meetsCapabilities`: tool calling if required, context window ≥ estimate, background support if needed.
2. `fitsResources`: `minRamMb ≤ availRam − safetyMargin`; thermal < SEVERE; battery ≥ 15 % or charging.
3. `rank`: already loaded > Gemini Nano (no RAM cost to app) > smallest sufficient LiteRT model.
4. No candidate → `RouteDecision.Unavailable(reasons)`. Every rejected candidate records why, and the UI shows those reasons.

## 4. UI (Phase 10 Model Management screen)
Installed models, availability per provider, capabilities, size, runtime state, load/unload buttons, import, delete (with confirmation), and the last measured load time and latency.

## 5. Tests
Router table tests (capability/resource combinations), the Mutex prevents a double load, the idle unload timer under virtual time, an import with a bad hash is rejected, and Gemini Nano absent → its descriptor is marked unavailable without crashing.

## 6. As built in Phase 6
- **Where models live:** `filesDir/models/<file>.litertlm` (app-private). Only `.litertlm` files are accepted. The `models` table (database version 4) stores id, name, path, size, SHA-256 and provider id; the weights are never in the database.
- **Two ways in.** *Import a model file* opens the system file picker; the file is copied into the models folder and hashed in one pass. *Import from the models folder* registers files already placed there: on the emulator, `scripts/push-model.ps1 -Model <file>` does the `adb push` and `run-as` copy. Importing never downloads anything.
- **Verification:** the SHA-256 is shown on the model's card (first 16 characters) so it can be compared with the one published with the model. The acceptance script compares it with a hash computed on the host.
- **Screen:** On-device runtime card (loaded model and load time, import buttons, unload), one card per model (size, provider, hash, Load, Delete), and a test prompt that runs through the same scheduler an agent would use and reports the time and an estimated speed. While an action runs, the other buttons are disabled.
- **Idle unload:** 5 minutes without a request. **Load and unload wait for a running reply** (they go through the scheduler).
- **Routing:** fixed preference, not resource-aware (L59); Phase 9 adds battery, thermal and RAM.
- **Choosing a model:** the smallest that is good enough. Gemma 3 1B (int4, 584 MB, `Gemma3-1B-IT_multi-prefill-seq_q4_ekv4096.litertlm` on `litert-community/Gemma3-1B-IT`) needs you to accept Google's license on Hugging Face first (L51). Gemma 4 E2B (2.6 GB, `litert-community/gemma-4-E2B-it-litert-lm`) is ungated and is what was verified.

## 7. Phase 7 addition: load on demand
A model unloads itself after five idle minutes (ADR-031). When an agent step needs a model and none is loaded, `ModelReadiness` loads the first imported model (or reports why it could not) before the plan runs; the Models screen's own test prompt still says "no model is loaded" so loading stays explicit there. With no model imported and Gemini Nano unavailable, a model-dependent request is refused with the reason; a request that needs no model (most fixed-rule plans, a reply with supplied text) runs regardless. Measured: a request after an unload completed in 6.6 s (API 35), 13.6 s (API 37), 79 s (API 26, 2 GB).

## 8. Voice models (Phase 12)
Voice bundles (speech-to-text, text-to-speech, voice activity, later wake word) are handled beside, not inside, this manager: `VoiceAssetStore` and `VoiceAssetManagement` in `:domain`, the `voice_assets` table (database v7), the folder `files/voice-models/`, and the Voice Models screen. They share the hashing (`Sha256` in `:core:common`) and file-name helpers with `ModelFileImporter`. A bundle is a `.zip` unpacked safely (`SafeZip`) or a folder with an `asset.properties` file; one hash covers every file in it, and Verify compares it with the hash taken at import. The one-loaded-model rule and idle unload here do not apply to them. See VOICE_MODELS.md.

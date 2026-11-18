# Phase 17 — Optional Server mode (Ollama and speech server)

## 1. Goal and exit gate
Let the person run the language model, speech to text and text to speech on their own server (Ollama in Docker, plus a speech server) instead of on the phone, switch between the two at any time, and always see which one is in use. Added by the owner on 2026-11-17 because no suitable phone exists yet for on-device models.
**Exit gate:** all gates green; in Server mode a typed request is answered by Gemma on the server and a spoken request is transcribed and answered aloud by the server; switching back to the phone sends nothing; a fresh install is in "On this phone" and makes no network call. Then STOP for owner approval and tell the owner to run /compact.

## 2. Status
`AWAITING_APPROVAL` (see IMPLEMENTATION_STATUS.md)

## 3. Prerequisites
Phases 0 to 16 `APPROVED`. ADR-050.

## 4. Scope
**In:** `:remote:ollama` (`OllamaLlmProvider`, `RemoteSpeechToText`, `RemoteSpeechSynthesizer`, `RemoteHttp`, `RemoteHealthCheck`, WAV and endpointing helpers); domain `InferenceMode`, `RemoteInferenceSettings`, `InferenceModeController`; one mode switch with a Dashboard chip and bottom sheet; consent dialog; Settings card for the addresses with "Save and test connection"; mode-aware router, speech, voice preconditions and model readiness; manifest `INTERNET` and network security config; Privacy Dashboard text; Konsist rules; the Docker compose gains a `speaches` service (STT and TTS). **Out:** streaming replies, native tool calling on the server, cloud providers, wake word on the server (it stays on the phone), encrypting the token (L139), HTTPS pinning.

## 5. Implementation steps
1. Docs and decision (this file, ADR-050).
2. Docker: Ollama plus Speaches, models pulled, endpoints smoke-tested by hand.
3. `:remote:ollama` with MockWebServer tests.
4. Domain contracts and settings in DataStore.
5. Mode controller, router and speech wiring in `:app`.
6. UI: chip, sheet, consent, Settings card, Privacy Dashboard.
7. Architecture rules with a planted-violation proof.
8. Gates, emulator acceptance, docs.

## 6. Test plan
MockWebServer unit tests (success, model missing, timeout, malformed JSON, redirect refused, token, WAV, endpointing, health check); controller tests (consent first, no fallback, withdrawal on address change, switch back sends nothing); router preference test; Konsist; real-server smoke test against the Docker stack; emulator acceptance `acceptance-phase17.ps1`.

## 7. Common acceptance criteria
- [x] compile, detekt, lint, Konsist, `verify-manifest.ps1` clean
- [x] unit tests pass; instrumented run limited to `RemoteServerDeviceTest` on API 35 (L144)
- [x] real Docker server round trip (text, speech to text, text to speech)
- [x] emulator check: device test plus UI screenshots (no acceptance script, see TEST_RESULTS)
- [x] IMPLEMENTATION_STATUS, TEST_RESULTS, KNOWN_LIMITATIONS and this plan's as-built notes updated; status AWAITING_APPROVAL

## 8. Risks
Plain-HTTP servers on open networks; an unauthenticated Docker server; Ollama and Speaches API changes; slow CPU inference on the server; the INTERNET permission letting a library's telemetry run (L138).

## 9. Design
See ADR-050 for the decisions. **Modes.** `InferenceMode {LOCAL, REMOTE}` in `AppSettings` (default LOCAL). `LiveSettings` (in `:app`) holds the latest settings as a `StateFlow` that starts at the defaults, so until stored settings arrive nothing can reach the network; `activeRemote()` returns the server settings only in REMOTE mode with agreement for the current addresses. **Providers.** `OllamaLlmProvider` (id `ollama-remote`) answers only when `RemoteConfigSource.current()` is non-null; otherwise `probe()` says Unavailable without a request. Text in, text out through `/api/chat` with `stream=false`; tool calls are still read from text by `PromptToolCallingCodec`. The probe is cached for 10 s. **Speech.** The server transcribes a finished recording, so `RemoteSpeechToText` ends the utterance itself with `EnergyEndpointer` (quiet level learnt from the first 300 ms, speech above 3 times it, 900 ms pause ends, 60 s limit) and uploads one WAV; a recording of only quiet is never uploaded. `RemoteSpeechSynthesizer` asks for WAV and reads the sample rate from its header (Kokoro answers 24 kHz). **Switching.** `DefaultInferenceModeController`: REMOTE needs usable addresses and agreement (`NeedsConsent(host)`), then unloads the on-device model and checks the server; LOCAL just flips the setting. `ModelRouter` takes its preference as a function read per request (REMOTE: only `ollama-remote`; LOCAL: LiteRT-LM then Gemini Nano). `ModeSpeechToText`, `ModeSpeechSynthesizer`, `ModePreconditions` and `ModeReadiness` follow the same mode at the moment of use; in REMOTE mode listening needs only the microphone permission.

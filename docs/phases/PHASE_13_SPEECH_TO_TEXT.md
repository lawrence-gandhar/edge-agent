# Phase 13 — Speech to text, push-to-talk

## 1. Goal and exit gate
Capture microphone audio on request and turn it into text fully offline.
**Exit gate:** a recorded WAV is transcribed with Wi-Fi and data off, no INTERNET permission, and no audio file exists on disk afterwards. Then STOP for owner approval; the owner runs /compact before the next phase.

## 2. Status
`AWAITING_APPROVAL`

## 3. Prerequisites
The previous voice phase `APPROVED`. See VOICE_ARCHITECTURE.md and ADR-043 to 045.

## 4. Scope
**In:** `RECORD_AUDIO` as an `AppPermission`, `MICROPHONE` probe, Permissions and Privacy wording; `AndroidAudioSource` (16 kHz mono PCM, in `:app`); vendored engine in `:voice:provider-sherpa` (pin v1.13.8, ADR-043); `SherpaSpeechToText` streaming with partial and final events; VAD endpointing, silence and maximum-length limits; `VoiceResourceGuard` and `PriorityGate`; on-demand load and idle unload; mic button with live transcript that fills the command bar (no auto-run). **Out:** running the supervisor, speaking.

## 5. Implementation steps
1. Verify the API signatures against the vendored sources; record deviations.
2. Engine adapter behind `SpeechToText`; contract test shared with the fake.
3. Audio source adapter; permission flow incl. denied and revoked mid-session.
4. Guard and gate; load and unload.
5. UI; acceptance script.

## 6. Test plan
Fake-audio unit tests, WAV fixture device test through the real engine with a word-error-rate threshold, latency and memory baselines, permission denied and revoked, scan proving no audio file is written, cancel under 100 ms.

## 7. Common acceptance criteria
- [x] compile, detekt, lint, Konsist, `verify-manifest.ps1` (no INTERNET) clean
- [x] unit, instrumented (API 35 and 26, API 37 smoke) and the phase acceptance script pass with Wi-Fi and data off
- [x] Kover at or above 80 % on the pure voice logic added
- [x] IMPLEMENTATION_STATUS, TEST_RESULTS, KNOWN_LIMITATIONS and this plan's as-built notes updated; status AWAITING_APPROVAL

## 8. Risks
Engine API differs from the contract (record a deviation); 2 GB devices (small model, unload first); emulator has no real microphone (WAV fixtures plus the physical-device list).

## 9. As built
Built as planned with these deviations: the engine's own endpointing replaces a separate voice activity detector (so no VAD model is needed in this phase); the speech model's full-precision encoder is used instead of the smaller int8 one (accuracy, see VOICE_MODELS.md); beam search is the default decoding and 0.5 s of silence is fed before and after each utterance (the model drops the first words without it); a bundle can declare `modelType` and `decodingMethod` in `asset.properties`; the integrity check runs at load, not at every session. Tests: 743 unit, API 35 and API 26 instrumented, `acceptance-phase13.ps1`, `SpeechDeviceTest` with real recordings. See IMPLEMENTATION_STATUS (Phase 13).

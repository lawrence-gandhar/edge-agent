# Phase 14 — Voice to agents and spoken replies

## 1. Goal and exit gate
Complete the round trip: speech in, supervisor, speech out.
**Exit gate:** a spoken-request round trip completes offline on API 35 and 26, and every security rule is unchanged and green. Then STOP for owner approval; the owner runs /compact before the next phase.

## 2. Status
`AWAITING_APPROVAL` (Phase 13 approved by the owner on 2026-11-15)

## 3. Prerequisites
The previous voice phase `APPROVED`. See VOICE_ARCHITECTURE.md and ADR-043 to 045.

## 4. Scope
**In:** `VoiceSession` orchestrator (transcript to `AgentSupervisor.handle` to `SupervisorReport.answer` to speech); `SherpaSpeechSynthesizer` with sentence-chunked streaming; audio focus, ducking, interruption, barge-in; DataStore settings (voice, speed, confirm-before-run); the spoken-text sanitiser; the fixed approval line (ADR-044); voice log rows (timings only) and a voice tag in audit detail and memory; spoken-input injection fixtures. **Out:** surfaces outside the app, wake word.

## 5. Implementation steps
1. Orchestrator over the reducer, all transitions and cancellation.
2. TTS adapter and `AudioSink`.
3. Sanitiser and approval line.
4. Observability and memory tagging.
5. Dashboard integration; acceptance script with the real model.

## 6. Test plan
Orchestrator unit tests with fakes, sanitiser tests, contract tests, device test WAV to agent to captured TTS audio, real-model run, injection fixtures, Konsist rules unchanged and green.

## 7. Common acceptance criteria
- [x] compile, detekt, lint, Konsist, `verify-manifest.ps1` (no INTERNET) clean
- [x] unit, instrumented (API 35 and 26, API 37 smoke) and the phase acceptance script pass with Wi-Fi and data off
- [x] Kover at or above 80 % on the pure voice logic added
- [x] IMPLEMENTATION_STATUS, TEST_RESULTS, KNOWN_LIMITATIONS and this plan's as-built notes updated; status AWAITING_APPROVAL

## 8. Risks
A model answer containing markup or links read aloud; a misheard command (confirm-before-run is the default); audio focus fights with other apps.

## 9. Detailed design (written before the code, 2026-11-15)
- **Voice (TTS) model**: `vits-piper-en_US-ljspeech-medium-int8` from the engine project's `tts-models` release. 21 MB archive, archive SHA-256 `24dc3bd7...4b67f4b6b` equals GitHub's published digest. Voice data is the LJ Speech dataset (public domain, model card). One speaker, 22.05 kHz. **Finding for the owner**: every English model of the engine reads the phonemiser data `espeak-ng-data` (about 18 MB, GPL-3.0 licensed project), and the engine library we already ship in Phase 13 links the eSpeak NG code. It is noted as L116 and in VOICE_MODELS.md; a personal build is not affected, a distributed one needs the owner's licence decision.
- **Domain**: `AppSettings` gains `speakReplies` (default on), `runSpokenRequests` (default off = confirm before run) and `speechSpeedPercent`. `VoiceSessionController.speak(text)` and `VoiceEvent.SpeakRequested` (Idle or Error to Speaking; blank text stays Idle). New `VoiceError.VOICE_MODEL_MISSING`. `VoiceLines.APPROVAL_NEEDED` is the one fixed sentence spoken when a request waited for approval (ADR-044).
- **Runtime (pure)**: `SpokenText` (strips markup, links and long digit runs, splits into sentences, caps the length), `SpokenReply.of(report)` (fixed line for approvals, a fixed line for a failure, otherwise the sanitised answer), `SpeechPlayer` (synthesis one sentence ahead of playback, cancel stops the sink at once, timings reported), `DictationSession.speak`.
- **Provider**: vendored `Tts.kt`, `SherpaTtsLayout`, `SherpaSpeechSynthesizer` (streams chunks through the engine's callback; cancelling stops generation).
- **App**: `AndroidAudioSink` (`AudioTrack`, transient audio focus with ducking, focus loss stops speech), the voice model loader (hash check at load, as for speech to text), `SynthesisModule`, DataStore keys, `VoiceTelemetry` rows (timings only, source voice) in the log.
- **UI**: Dashboard: Speak is also Stop while speaking; a spoken request still lands in the text box (default) or runs at once (setting), and the answer is spoken when the request was spoken. Settings: three voice controls.
- **Not done on purpose**: no audio at rest, no transcript or answer text in logs, voice cannot resolve approvals. Memory tagging as voice is not added (it would need a schema change); noted as a deviation.

## 10. As built
Built as designed in section 9, with these differences: memory is not tagged as voice (L120); the engine's audio callback had to be a real class (found by the first run); the speaker is cut by a watcher because the engine cannot be interrupted inside a sentence (L118); Android 15 audio-focus behaviour is documented for Phase 15 (L117); the GPL phonemiser finding is L116. Tests: 794 unit, API 35 and API 26 instrumented, 16 real-engine device tests, `acceptance-phase14.ps1` 23/23 on both. See IMPLEMENTATION_STATUS (Phase 14).

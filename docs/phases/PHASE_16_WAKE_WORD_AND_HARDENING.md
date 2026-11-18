# Phase 16 — Optional wake word and hardening

## 1. Goal and exit gate
Offer an always-on wake word as an explicit, off-by-default option, then harden the whole voice layer.
**Exit gate:** all gates green and, with the wake word off, no microphone is open (proved by a test). Then STOP for owner approval; the owner runs /compact before the next phase.

## 2. Status
`APPROVED` by the owner on 2026-11-17, reply "approved" (Phase 15 approved by the owner on 2026-11-16, reply "start")

## 3. Prerequisites
The previous voice phase `APPROVED`. See VOICE_ARCHITECTURE.md and ADR-043 to 045.

## 4. Scope
**In:** keyword spotting with the engine; consent screen; persistent listening notification; microphone service; automatic pause on battery saver, heat and low battery via `ResourceBudget`; active hours; one-tap off; audio before a hit is discarded. Hardening: false-accept and false-reject on fixtures, soak test, leak check, Kover gate, concurrency stress (voice with LLM and workflows), Privacy Dashboard update, release (R8) build with keep rules for the engine's JNI, APK size report, final `acceptance.ps1`, physical-device checklist. **Out:** new features.

## 5. Implementation steps
1. Detector behind `WakeWordDetector`.
2. Consent, setting and notification.
3. Budget integration.
4. Hardening runs and reviews.
5. Final reports.

## 6. Test plan
Detector fixtures, off-means-off test, soak and stress runs, full acceptance across phases 1 to 16, regression of every Konsist rule.

## 7. Common acceptance criteria
- [x] compile, detekt, lint, Konsist, `verify-manifest.ps1` (no INTERNET) clean
- [x] unit, instrumented (API 35 and 26, API 37 smoke) and the phase acceptance script pass with Wi-Fi and data off
- [x] Kover at or above 80 % on the pure voice logic added
- [x] IMPLEMENTATION_STATUS, TEST_RESULTS, KNOWN_LIMITATIONS and this plan's as-built notes updated; status AWAITING_APPROVAL

## 8. Risks
Battery and heat on real hardware (owner checklist); false triggers; Android 14 background microphone start rules.

## 9. Design (written before the code)
**Engine and model (verified 2026-11-16).** sherpa-onnx v1.13.8 `KeywordSpotter` (Kotlin API from the same tag, Apache-2.0, vendored like the rest). Model `sherpa-onnx-kws-zipformer-gigaspeech-3.3M-2024-01-01-mobile` (English, about 3.3 M parameters, 15.7 MB archive, Apache-2.0): archive SHA-256 `2e6ac2577310bfa2f4b6b5fab0478b868c9d0b2cb2c51b3e13b50581b588864d` equals the release's `checksum.txt`. The phrase is a keywords file line (`▁HE Y ▁S I RI` style BPE tokens); the person's phrase is spelled out by the app from plain words only for the phrases the model's BPE can spell (the default phrase is fixed; free-text phrases are out of scope and listed as a limit).
**Contracts (`:domain`).** `WakeWordDetector.hits(audio, format): Flow<Unit>` (cold, cancelling stops it); `WakeWordStatus` (Off, Listening, Paused(reason), Failed); `WakeWordController` (`status`, `enable()`, `disable()`); pure `WakePolicy.decide(enabled, consented, budget, hourOfDay, window, microphoneBusy, modelInstalled, microphoneAllowed)` giving Run or Pause(reason) (unit-tested table). Settings: `wakeWordEnabled` (false), `wakeWordConsented` (false, set only by the consent screen), `wakeWordFromHour`/`wakeWordToHour` (0 to 24 = all day).
**Runtime (`:voice:runtime`).** `WakeWordRunner`: reacts to changes of the decision (no timers); while the decision is Run it collects `AudioSource.frames()` through the detector and, on a hit, tells `onHit` once, then waits (the frames before the hit are never kept: the detector keeps only its own streaming state and the runner holds no buffer). While a push-to-talk session is capturing the decision is Pause(MICROPHONE_BUSY), so there is never a second microphone open. Off or paused means the flow is not collected, so no `AudioRecord` exists (proved by a test with a counting `AudioSource`).
**Provider (`:voice:provider-sherpa`).** `SherpaWakeWordDetector` (+ `SherpaKeywordLayout`), the only code touching `KeywordSpotter`. **App.** `WakeWordForegroundService` (type microphone, ongoing "Wake word is on" notification with Turn off), started only by `ForegroundCoordinator` when the setting is on and consent is recorded, stopped when it turns off; a hit while the app is on screen calls `VoiceLaunch.request()`; a hit with the app away posts a high-priority notification "Heard you - tap to speak" whose tap opens the app listening (ADR-048 holds: the microphone for a request is only opened by the visible app, and a notification tap is an allowed start). `WakeWordModelLoader` verifies the bundle hash like the other loaders. Import: the Voice Models screen gains the KWS import button. **UI.** Settings "Wake word" card: off switch; turning it on shows the consent dialog (what is listened for, that audio is not kept or sent, the persistent notification, battery cost, how to turn off); status line (Listening / Paused: reason); active hours; Privacy Dashboard shows microphone state and wake word state, retention none.
**Android rules.** The service is created from the visible app when the person turns the switch on. After a restart of the phone, or if Android refuses the start from the background, the wake word stays off until the person opens the app (the refusal is counted and logged, L-number below). The tile, headset button and push-to-talk are unchanged.
**Hardening list.** false-accept/false-reject measured on the model's test WAVs and generated near-miss speech; soak (several minutes of silence and speech on the emulator, memory and open-handle deltas); leak check (service and detector released on off); concurrency stress (voice with LLM and workflow); Kover; Privacy Dashboard; release (R8) run with `KeywordSpotter`'s JNI names kept; APK size report; API 37 smoke; full `acceptance.ps1`; physical-device checklist.

## 10. As built
Built as designed in section 9. Differences and findings: the default phrase is **"Hey computer"** (measured best, section 2c of VOICE_MODELS.md; "Hey agent" was heard 4/9 to 9/9 depending on the run); the `-mobile` model archive aborts the engine and is not used; the microphone hand-over between push to talk and the wake word is a mutex inside `AndroidAudioSource` (no coordination code); a hit with the app away posts a notification (it never answers from the background). Hardening done: false-accept/false-reject measurement, 18-minute soak, 8-cycle leak check, concurrency stress with real threads, Konsist rule with planted violation, release (R8) run on the emulator with the real models, APK size report, API 37 smoke, `acceptance.ps1` extended to phases 1 to 16, Privacy Dashboard line. Not done and why: battery and heat on a phone, a real voice and noise, phone makers' background rules (owner checklist, L129, L133); the voice in the release build (L134). See IMPLEMENTATION_STATUS (Phase 16).

## 11. Owner checklist for a physical phone (the part the emulator cannot show)
1. Install `dist/edge-agent-release.apk`, import the three model folders as zips under Voice Models.
2. Push to talk: say a request, see the transcript, run it, hear the answer; pull the headset button and the assistant gesture; add the tile.
3. Wake word: turn it on (read the consent text), say "Hey computer" at arm's length, across a room, with a TV on; say near misses ("hey Siri", "my computer is slow"); leave it on overnight and read the battery use; turn on battery saver and see it pause; tap Turn off in the notification.
4. Restart the phone, confirm the wake word waits until the app is opened (L128).
5. Hear a spoken answer on the release build (L134); lock the phone with a PIN and try the tile (L124); Bluetooth headset (L125).
6. Decide the eSpeak NG GPL-3.0 question before giving the app to anyone (L116).

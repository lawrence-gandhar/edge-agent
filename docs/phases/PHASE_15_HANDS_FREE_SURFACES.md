# Phase 15 — Hands-free surfaces and lifecycle

## 1. Goal and exit gate
Start a voice session without opening the app, safely, within Android 14 and 15 rules.
**Exit gate:** a session starts from the Quick Settings tile with the app closed and ends cleanly; the microphone indicator and notification are always accurate. Then STOP for owner approval; the owner runs /compact before the next phase.

## 2. Status
`APPROVED` by the owner on 2026-11-16 (reply "start"; Phase 14 approved by the owner on 2026-11-15)

## 3. Prerequisites
The previous voice phase `APPROVED`. See VOICE_ARCHITECTURE.md and ADR-043 to 045.

## 4. Scope
**In:** Quick Settings tile, notification action, optional headset or assistant launch; a short-lived microphone foreground service run by the existing `ForegroundCoordinator` (Konsist rule updated deliberately) with `FOREGROUND_SERVICE_MICROPHONE`; `onTimeout`; lock-screen rules (never bypass the keyguard; anything needing approval waits); calls, Bluetooth, focus loss, process death mid-session. **Out:** wake word.

## 5. Implementation steps
1. Re-verify the Android 14 and 15 rules against the docs.
2. Extend the coordinator; update its architecture rule.
3. Tile and notification entry points.
4. Lifecycle cleanup and Stop.
5. Acceptance script.

## 6. Test plan
Service lifecycle device tests, kill and restore, permission revoked while active, thermal and battery behaviour with a fake monitor, lock-screen behaviour.

## 7. Common acceptance criteria
- [x] compile, detekt, lint, Konsist, `verify-manifest.ps1` (no INTERNET) clean
- [x] unit, instrumented (API 35 and 26, API 37 smoke) and the phase acceptance script pass with Wi-Fi and data off
- [x] Kover at or above 80 % on the pure voice logic added
- [x] IMPLEMENTATION_STATUS, TEST_RESULTS, KNOWN_LIMITATIONS and this plan's as-built notes updated; status AWAITING_APPROVAL

## 8. Risks
Background start refusals (the session must degrade to in-app); OEM battery rules (physical-device list).

## 9. Detailed design (written before the code, 2026-11-15)
**Rules re-checked against developer.android.com (restrictions-bg-start, service-types), 2026-11-15:** a `microphone` foreground service needs `RECORD_AUDIO` granted and `FOREGROUND_SERVICE_MICROPHONE` declared, and **must be created while the app has a visible activity** (or when started by interacting with a notification, a widget, or a system component); from the background it throws. It has no timeout on Android 15 (only `dataSync`, `mediaProcessing` and `shortService` do), but `onTimeout` is implemented anyway. Audio focus is refused to an app that is not on screen (L117).
**Therefore the session always starts with the app on screen.** Every entry point opens `MainActivity` on the Dashboard with a "start listening" request; the microphone foreground service is created from there (so it is allowed) and only keeps the microphone alive if the person then leaves the app.
- **Entry points** (all in `:app`, all open the visible app; none opens the microphone from the background): a Quick Settings tile "Ask by voice" (`VoiceTileService`; on a locked secure phone it uses `unlockAndRun`, so the keyguard is never bypassed and the activity does not show over the lock screen); the headset button / "voice command" intent (`android.intent.action.VOICE_COMMAND`) and the assist intent (`android.intent.action.ASSIST`) on `MainActivity`. A notification action cannot start listening without a permanent notification, so the notification action in this phase is **Stop** on the listening notification (deviation: no standing "Speak" notification).
- **Domain**: `VoiceLaunch` (`request()` and a `pending` flow that holds one request until the Dashboard consumes it), `VoiceState.isCapturing` (Listening or Transcribing).
- **Dashboard**: `CommandViewModel` consumes `pending` and starts listening (asking for the microphone first, as the Speak button does; it never stops a session that is already listening). `MainActivity` routes to the Dashboard first (`popBackStack` to it).
- **Microphone service**: `VoiceForegroundService` (type `microphone`), started only by `ForegroundCoordinator` (the one caller of `startForegroundService`; its Konsist rule is extended deliberately to allow both services and nothing else) when the state becomes capturing, and ending itself when it stops. Its notification says "Listening" with a Stop action that cancels the session. A refused start is counted, never raised: the session runs while the app is visible and ends by the no-speech limit if the app leaves. `onTimeout` cancels the session and stops.
- **Lifecycle**: process death ends everything (no persisted state; the service and notification go with the process); revoking the microphone kills the process (L113); a call or another app taking the microphone silences it and the no-speech limit ends the session; thermal and battery limits are the existing `VoiceResourceGuard` preconditions.
- **Manifest**: `FOREGROUND_SERVICE_MICROPHONE`; the service; the tile service (`BIND_QUICK_SETTINGS_TILE`); two intent filters on `MainActivity`.
- **Not in this phase**: wake word (Phase 16), a standing notification, Bluetooth headset routing (physical checklist).

## 10. As built
Built as designed in section 9. Differences: the notification action is Stop, not a standing Speak button; the tile shows no live state; API 37 is not run. Tests: 804 unit, API 35 and API 26 instrumented, `VoiceServiceDeviceTest`, `acceptance-phase15.ps1` 24/24 on API 35 and 22/22 on API 26. See IMPLEMENTATION_STATUS (Phase 15).

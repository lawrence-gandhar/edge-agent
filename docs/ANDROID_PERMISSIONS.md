# Android Permissions and Capability Detection

**Modules:** `:app` (manifest), `:presentation/permissions`, capability implementation bound in `:app` · **Phases:** 1 (manager + detection), 2 (service declarations), 9 (FGS)

## 1. Manifest permissions

| Permission | Type | Why | Phase |
|---|---|---|---|
| `ACCESS_NETWORK_STATE` | normal | Network status in `device.status` | 2 |
| `POST_NOTIFICATIONS` | runtime (33+) | FGS + approval notifications | 1 |
| `FOREGROUND_SERVICE` | normal | Agent foreground service | 9 |
| `FOREGROUND_SERVICE_SPECIAL_USE` | normal (34+) | FGS type `specialUse` | 9 |
| `com.android.alarm.permission.SET_ALARM` | normal | `AlarmClock.ACTION_SET_ALARM` | 2 |
| `RECEIVE_BOOT_COMPLETED` | normal | Optional recovery after reboot (user toggle) | 9 |
| `INTERNET` | — | **Not declared** (strictOffline) | — |
| `CAMERA` | — | **Not needed.** `setTorchMode` doesn't require it | — |
| `SEND_SMS`, `QUERY_ALL_PACKAGES` | — | **Never declared** | — |

The `<queries>` element declares launcher, SENDTO smsto, SET_ALARM and WEB_SEARCH intents for package visibility (API 30+).

## 2. Special access (user-granted in Settings only)

| Access | Grant path | Detection |
|---|---|---|
| Accessibility service | `Settings.ACTION_ACCESSIBILITY_SETTINGS` | `Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES` contains our component, plus `ServiceConnectionHolder` connected |
| Notification listener | `Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS` | `NotificationManagerCompat.getEnabledListenerPackages()` |
| Do Not Disturb policy (optional, for RING volume under DND) | `Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS` | `NotificationManager.isNotificationPolicyAccessGranted` |

**Android 13+ restricted settings:** for sideloaded APKs, Android may grey out the accessibility and notification-listener toggles until the user opens *App info → ⋮ → Allow restricted settings*. The Permissions screen detects a not-granted state and shows these steps. We **never** try to grant protected permissions programmatically. Emulator test scripts may use `adb` to enable services; that is test-only and documented in TESTING.

## 3. PermissionManager (Phase 1)
- `PermissionStatusReader`: reads the current state of each `AppPermission`.
- `PermissionRequestLauncher`: runtime permission requests (Compose `rememberLauncherForActivityResult`).
- `SettingsDeepLinker`: the single place that builds the Settings intents above (reuses `IntentLauncher`).
- Status is refreshed on `ON_RESUME`, not polled.

## 4. DeviceCapabilityManager (spec §15)

```kotlin
enum class Capability { ACCESSIBILITY, NOTIFICATION_ACCESS, POST_NOTIFICATIONS, FLASHLIGHT, CAMERA_HARDWARE,
    GEMINI_NANO, LOCAL_MODEL_RUNTIME, LOCAL_MODEL_INSTALLED, NETWORK_AVAILABLE, STORAGE_FOR_MODELS,
    FOREGROUND_SERVICE, SET_ALARM_HANDLER, SMS_HANDLER, WEB_SEARCH_HANDLER, THERMAL_API }
data class CapabilitySnapshot(val states: Map<Capability, CapabilityState>, val takenAt: Instant)
sealed interface CapabilityState { data object Available; data class Unavailable(val reason: String); data class NeedsUserAction(val action: SettingsTarget) }
```
- One `CapabilityProbe` per capability (`@IntoMap` multibinding). The manager only aggregates, so adding a capability doesn't touch existing probes.
- The supervisor and `DagValidator` check `requiredCapabilities` against the snapshot **before** planning or execution.
- Gemini Nano is probed through ML Kit availability (Phase 6). It is **never inferred from the Android version.**

## 5. Tests
Each probe is tested with fakes (granted / denied / hardware absent). Compose test: the Permissions screen shows the correct state and the deep-link intents. Emulator: deny/grant `POST_NOTIFICATIONS` via `adb shell pm revoke/grant` and check the UI updates on resume.

## 6. Added in Phase 2

| Item | Where | Notes |
|---|---|---|
| `com.android.alarm.permission.SET_ALARM` | `:tools:appactions` manifest | Needed by `AlarmClock.ACTION_SET_ALARM` |
| `ACCESS_WIFI_STATE`, `ACCESS_NETWORK_STATE` | `:tools:systemcontrol` manifest | Read Wi-Fi and network state |
| `BIND_ACCESSIBILITY_SERVICE` | `AccessibilityAutomationService` | System-bound; the user enables it in Settings |
| `BIND_NOTIFICATION_LISTENER_SERVICE` | `AgentNotificationListener` | System-bound; the user enables it in Settings |
| `RECEIVE_SENSITIVE_NOTIFICATIONS` (app-op, Android 15+) | Not a manifest permission | Without it Android hides reply notifications from this listener. The user allows it once with adb (see NOTIFICATION_SERVICE section 7); the app never grants it. Status is not yet shown on the Permissions screen (Phase 10 follow-up) |
| `EXECUTE_APP_FUNCTIONS` | Not requested | Privileged; cannot be held by a sideloaded app |

Never declared: `INTERNET`, `SEND_SMS`, `QUERY_ALL_PACKAGES`, `CAMERA` (the flashlight needs none).

## 7. Added in Phase 3

| Item | Where | Notes |
|---|---|---|
| Approval notification channel `ea_approvals` | `NotificationApprovalAnnouncer` | Needs the existing `POST_NOTIFICATIONS` permission to be shown. Without it Android drops the notification silently and the request remains in the Approval Centre. The `ea_` prefix keeps it out of the notification tools' view |
| Android Keystore key `edge_agent_field_key_v1` | `KeystoreSecretKeyProvider` | No permission. AES-256, non-exportable. Excluded from backups with the rest of the app data (`allowBackup=false`) |
| `FLAG_SECURE` | Approval Centre window | No permission; blocks screenshots, screen recording and the Recents thumbnail on that screen |

No manifest permission was added in this phase. Never declared: `INTERNET`, `SEND_SMS`, `QUERY_ALL_PACKAGES`, `CAMERA`.

## 8. Added in Phase 6
- **No new permission is requested.** The ML Kit GenAI library adds `com.google.android.apps.aicore.service.BIND_SERVICE` (to talk to Google's AICore service) and a `<queries>` entry for `com.google.android.aicore`; both are harmless without AICore. It also adds `INTERNET` through its telemetry transport, which the app manifest **removes** (ADR-029).
- Capability probes: `GEMINI_NANO` (asks AICore through the Prompt API, never inferred from the Android version), `LOCAL_MODEL_RUNTIME` (the device has an `arm64-v8a` or `x86_64` ABI), `LOCAL_MODEL_INSTALLED` (at least one model is imported).
- The file picker needs no storage permission: the system grants access to the one file the person picks.

## 9. Added in Phase 7
No new permission. ADK and Koog pull in libraries that could declare network access; the app manifest still removes `INTERNET`, and the manifest check, the installed app's requested permissions and an operating-system refusal of a socket are the evidence (ADR-029, ADR-032). Notification access (for the Notification agent) and the accessibility service (for the Automation agent) are enabled by the person in Settings as before; the Dashboard re-reads them before every request.

## 10. Added in Phase 9

| Item | Where | Notes |
|---|---|---|
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE` | `:app` manifest | The service is type `specialUse` with the subtype property "on-device AI agent task execution" (reviewed by Google Play). It runs only while a plan runs. No while-in-use permission is involved |
| `RECEIVE_BOOT_COMPLETED` | `:app` manifest | The receiver is switched off in the manifest and enabled only by the setting "Check for interrupted work after the phone restarts" (off by default). It only enqueues the recovery worker |
| Notification channel `ea_background` | `AgentForegroundService` | "Agents at work", low importance. Needs `POST_NOTIFICATIONS` to be shown; without it the service still runs but its notification is not shown (the Stop action is then only available from the app) |
| WorkManager (library) | `:app` | Adds its own receivers and a job service; no new permission. Its start-up initializer is removed from the manifest (on-demand start) |

## Added in the voice extension
`RECORD_AUDIO` (runtime, added in Phase 13 and listed on the Permissions screen; asked for in-app by the Speak button; push to talk only, so the microphone is open only while a session is listening; `uses-feature microphone` is not required, so the app installs on a phone without one), `FOREGROUND_SERVICE_MICROPHONE` (Phase 15, a normal install-time permission; the microphone service exists only while a session is listening and is created while the app is on screen, because Android 14+ refuses a microphone service created from the background). Never `INTERNET`. See VOICE_ARCHITECTURE.md section 6.

Phase 14 adds no permission: playing speech needs none, and audio focus is requested without one (Android 15 refuses it to an app that is not on screen, L117). `RECORD_AUDIO` is still the only voice permission.

Phase 15: `FOREGROUND_SERVICE_MICROPHONE` is declared; `VoiceForegroundService` has type `microphone`. The Quick Settings tile service uses the system permission `BIND_QUICK_SETTINGS_TILE` (held by the system, not requested by the app). `MainActivity` also answers `VOICE_COMMAND` and `ASSIST` (headset button and assistant gesture); each only opens the visible app listening. The Permissions screen is unchanged. Rules checked against developer.android.com on 2026-11-15: a microphone foreground service needs `RECORD_AUDIO` granted and must be created while the app has a visible activity (or from a notification interaction); it has no Android 15 timeout.

Phase 16: no new permission. The wake word uses `RECORD_AUDIO` and the microphone foreground-service type already declared; `WakeWordForegroundService` has type `microphone` and is started only when the person has switched the wake word on and agreed on its consent screen, and only with `RECORD_AUDIO` granted (without it Android refuses a microphone service, so it is not tried). Android 14 and 15 limits that matter: a microphone service must be created while the app is visible, so after a restart of the phone the wake word stays off until the app is opened; audio focus is refused to an app that is not on screen, which the wake word does not need because a hit only opens the app or posts a notification.

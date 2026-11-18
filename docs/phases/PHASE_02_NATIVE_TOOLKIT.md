# Phase 2 — Native Android Toolkit

## 1. Goal and exit gate
Implement the four native modules independently, behind interfaces, each with fakes and fixtures.
**Exit gate:** *All four modules must pass their relevant automated tests and emulator integration tests.*

## 2. Status
`APPROVED` (owner, 2026-11-13). Implementation and all tests are complete; results are in TEST_RESULTS.md.

## 3. Prerequisites
Phase 1 `APPROVED`. `:core:platform`, `:core:common`, the capability manager and `:core:testing` exist.

## 4. Scope
**In:** `AccessibilityAutomationService`, `AppActionExecutor`, `AgentNotificationListener`, `SystemControlTools` with the spec's public signatures; manifest/service declarations; the **Tool Testing screen** (manual buttons per module); a debug-only `TestNotificationPoster`; capability probes for ACCESSIBILITY and NOTIFICATION_ACCESS.
**Out:** `AgentTool` wrappers and the security pipeline (P3). Until P3, the Tool Testing screen calls the modules directly in **debug builds only**, and P3 reroutes it through `ToolExecutor`. Sensitive actions on this screen (reply, click) show a confirmation dialog even in P2.

## 5. Gradle modules touched
New: `:tools:accessibility`, `:tools:appactions`, `:tools:notifications`, `:tools:systemcontrol`. Modified: `:app` (manifest, bindings), `:presentation` (Tool Testing), `:core:testing` (fakes), `:core:security` (new: `SensitiveActionLexicon` only).

## 6. Components
See ACCESSIBILITY_SERVICE §1, NOTIFICATION_SERVICE §1 and TOOL_REGISTRY §4–5. Each module exposes:
- `api` package: interfaces (`AccessibilityGateway`, `NotificationSource`, `DeviceStatusReader`, …)
- `internal` implementations (Android-bound)
- Pure helpers (`UiTreeSerializer`, `NodeMatcher`, `NotificationBuffer`, `NotificationExtractor`, `IntentFactory`, `AppResolver` logic, `VolumeMapper`, `GlobalActionMapper`)

## 7. Reuse from earlier phases
- `IntentLauncher`, `AppLabelResolver`, `Sdk`, `Redactor` (`:core:platform`) are used by appactions, systemcontrol and notifications. **No module re-implements them.**
- `AppResult`/`AppError`, `DispatcherProvider`, `TimeProvider` (`:core:common`)
- `SettingsDeepLinker` (P1) for `openSpecificSettingsPanel` NOTIFICATION_ACCESS/ACCESSIBILITY/APP_SETTINGS. `SettingsPanelLauncher` delegates to it instead of duplicating intent construction.
- `CapabilityProbe` pattern (P1) for the two new probes
- Shared Compose components (P1) for the Tool Testing screen

## 8. Implementation steps
1. `SensitiveActionLexicon` in `:core:security` (pure, tested).
2. System control: `VolumeMapper` → `DeviceStatusReader` → `VolumeController` → `TorchController` → `SettingsPanelLauncher` → `SystemControlTools` facade.
3. App actions: `IntentFactory` → `AppResolver` → `AppActionExecutor` facade; `<queries>` in the manifest; `NetworkPolicy` read from settings for `searchWeb`.
4. Notifications: `NotificationExtractor` → `NotificationBuffer` → `ActionHandleStore` → `NotificationReplier`/`Dismisser` → listener + facade.
5. Accessibility: `UiNode` model → `UiTreeSerializer` → `NodeMatcher` → `AccessibilityTreeReader` (NodeRef.use) → `NodeActionPerformer` → `GlobalActionMapper` → service + `ServiceConnectionHolder` + facade. Config XML.
6. Fakes in `:core:testing`. Fixture JSON trees and notifications.
7. Tool Testing screen with a section per module.
8. Emulator scripts: `grant-test-access.ps1`.
9. AppFunctions investigation → document the outcome in TOOL_REGISTRY §4 and KNOWN_LIMITATIONS.

## 9. Test plan
| Area | Unit | Emulator / instrumented |
|---|---|---|
| UI hierarchy parser | Serializer output, depth/node limits, truncation flag, password masking | Read the Settings app tree; node count bounded; no leak after 100 reads |
| Accessibility matching | Exact-before-partial, ambiguity rejection, id stripping | Click "Network & internet"; input into search; BACK/HOME/RECENTS; scroll |
| Notification buffer | Capacity 50, eviction order, dedup by key, 100 concurrent posts | TestNotificationPoster → captured; reply delivered to the test receiver; dismiss removes it; expired action handled |
| Intent creation | Each `IntentFactory` builder field-by-field | Open Settings by name; alarm created in the Clock app; SMS composer opens prefilled (never sent); web search blocked when policy=DISABLED |
| Device status | JSON shape and field mapping with fakes | Real values on the emulator are sane (battery via `adb shell dumpsys battery set level 42`) |
| Volume conversion | min/max/rounding table tests per stream | Set MUSIC 50 % → `dumpsys audio` index matches |
| Flashlight | No-flash → `CAPABILITY_UNAVAILABLE` | Emulator returns unavailable gracefully |
| Permission handling | Service not connected → `PERMISSION_REQUIRED` | Revoke listener/accessibility → tools fail gracefully, UI shows the reason |
| Privacy | — | Log table has no notification title/text after the tests |

## 10. Acceptance criteria
- [x] All 4 modules implemented with the spec signatures; no tool module depends on another (compile-time + Konsist)
- [x] All unit tests green (157); instrumented tests green on API 35 (55/55) and every real-service test green on API 26 and API 37
- [x] Every row of the emulator column passes, or is documented as a platform limitation (flashlight, Bluetooth page, Android 15 notification redaction)
- [x] API 26 run: device status, volume, open app, settings panels (and the rest)
- [x] No notification content persisted or logged (the module has no persistence dependency, enforced; listener logs package and key only)
- [x] Emulator acceptance through the real Tool Testing screen: 10/10
- [x] AppFunctions investigated and the outcome documented
- [x] **Owner approval** (2026-11-13)

## 11. Physical-device validation pending
Flashlight on/off, notification reply in real messaging apps (WhatsApp/SMS), OEM accessibility quirks, restricted-settings flow on a sideloaded install.

## 12. Risks and mitigations
| Risk | Mitigation |
|---|---|
| Accessibility tree differs across apps/OEMs | Matching uses id → text → desc with ambiguity rejection; fixture tests from several apps |
| `AccessibilityNodeInfo` leaks on API < 33 | Single `NodeRef.use {}` helper; leak test on API 26 |
| Clock/SMS apps absent on the image | Capability probe reports the handler as missing; test asserts graceful failure |

## 13. Docs to update
ACCESSIBILITY_SERVICE, NOTIFICATION_SERVICE, TOOL_REGISTRY (actual behaviour), ANDROID_PERMISSIONS, KNOWN_LIMITATIONS, TROUBLESHOOTING, TEST_RESULTS, IMPLEMENTATION_STATUS.

## 14. Deviations from this plan (recorded after implementation)
| Plan said | What was built | Why |
|---|---|---|
| Tool Testing in debug builds only | Available in all builds; sensitive actions always show an approval dialog | Phase 3 moves it behind the security pipeline; documented as L23 |
| `SensitiveActionLexicon` in `:core:security` only | New pure-JVM `:core:security` module | The lexicon needs a home that Android-free modules can use |
| Tests inside each tool module | Device tests centralised in `:app` | They then run against the real manifest (`<queries>`), Hilt graph and system services |
| Gateways in tool module `api` packages | Contracts in `:domain` (`tools` package) | Fakes in `:core:testing` cannot depend on Android modules |
| `ServiceConnectionHolder` per service | One `ConnectedService<T>` in `:core:common` | DRY across both services |
| Own notifications excluded by package | Excluded by `ea_` channel prefix only | The debug poster and tests need to capture this app's test notifications |
| `ActionHandleStore` | Live lookup with `getActiveNotifications(key)` | Simpler and proves the notification still exists |
| AppFunctions "integrate if supported" | Investigated: not available to a sideloaded app | `EXECUTE_APP_FUNCTIONS` is privileged (L15) |
| Not in plan | `contentHidden` flag and docs for Android 15 notification redaction | Found on the device; real-world impact on the notification agent |
| Not in plan | `@ChecksSdkIntAtLeast` on `Sdk.atLeast` | Lint did not recognise the helper as a guard |
| Not in plan | Result card pinned above controls, whole-row switch | Usability defects found while driving the screen |

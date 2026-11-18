# Tool Registry and Native Tool Modules

**Modules:** `:tools:registry` (Phase 3), `:tools:appactions`, `:tools:systemcontrol` (Phase 2) · Accessibility and notifications have their own docs.

## 1. Tool contract
The spec interface is kept as is, and a declarative `spec` is added so validation, risk and schema logic live in one place:

```kotlin
interface AgentTool {
    val name: String
    val description: String
    val spec: ToolSpec
    suspend fun execute(arguments: Map<String, Any?>): ToolResult   // called ONLY by ToolExecutor
}

data class ToolSpec(
    val parameters: List<ToolParam>,           // drives JSON schema + validation
    val baseRisk: RiskLevel,                   // LOW | MEDIUM | HIGH | CRITICAL
    val requiredCapabilities: Set<Capability>, // e.g. ACCESSIBILITY_ENABLED
    val timeout: Duration,
    val idempotent: Boolean,                   // used by retry + recovery
    val sideEffect: SideEffect,                // NONE | LOCAL_UI | EXTERNAL_APP | COMMUNICATION | DESTRUCTIVE | FINANCIAL
)

sealed interface ToolParam { val name: String; val required: Boolean; val description: String
    data class Str(..., val maxLength: Int, val pattern: Regex? = null) : ToolParam
    data class IntRange(..., val min: Int, val max: Int) : ToolParam
    data class Bool(...) : ToolParam
    data class Enum(..., val values: Set<String>) : ToolParam
}

sealed interface ToolResult {
    data class Success(val data: JsonElement) : ToolResult
    data class Failure(val code: ToolErrorCode, val message: String, val retryable: Boolean) : ToolResult
    data class Denied(val reason: String) : ToolResult
    data class AwaitingApproval(val requestId: ApprovalId) : ToolResult
}
```

## 2. Registry components (one job each)

| Class | Job |
|---|---|
| `ToolRegistry` | Holds tools from the Hilt `@IntoSet` multibinding. Rejects duplicate names at construction. `find(name)`, `all()`, `forAgent(descriptor)` (filters by `allowedTools`) |
| `JsonSchemaGenerator` | `ToolSpec` → JSON Schema (draft 2020-12 subset) for LLM tool specs and the UI |
| `ArgumentValidator` | Validates raw arguments against `ToolParam`s: unknown keys rejected, types coerced strictly, bounds checked. Returns `ValidatedArgs` |
| `ToolInvoker` | The agent-facing facade: `invoke(ToolCall): ToolResult`. Bound to one agent's authorised tool set |
| `ToolExecutor` | Runs the security pipeline (SECURITY_MODEL §3), journals, applies the timeout, calls `execute` |
| `ToolResultMapper` | `AppResult<T>` → `ToolResult` (the single mapping) |
| `LlmToolAdapter`s | In `:ai:framework-*`: convert `ToolSpec`/`JsonSchema` into ADK/Koog/LiteRT tool definitions |

`AgentTool.execute` is `internal`-scoped by convention and only reachable through `ToolExecutor`. A Konsist test asserts no other caller exists outside `:tools:registry`.

## 3. Tool catalogue (initial)

| Tool name | Module | Base risk | Idempotent |
|---|---|---|---|
| `screen.read` | accessibility | LOW | yes |
| `ui.click` | accessibility | MEDIUM (raised to HIGH/CRITICAL by lexicon) | no |
| `ui.input` | accessibility | MEDIUM | no |
| `ui.global_action` | accessibility | MEDIUM | no |
| `app.open` | appactions | MEDIUM | yes |
| `sms.draft` | appactions | HIGH (opens composer prefilled; user presses Send in the SMS app) | no |
| `alarm.set` | appactions | MEDIUM | no |
| `web.search` | appactions | MEDIUM + NetworkPolicy gate | yes |
| `notifications.read` | notifications | LOW | yes |
| `notifications.reply` | notifications | HIGH | no |
| `notifications.dismiss` | notifications | MEDIUM | yes |
| `device.status` | systemcontrol | LOW | yes |
| `volume.set` | systemcontrol | MEDIUM | yes |
| `flashlight.toggle` | systemcontrol | MEDIUM | yes |
| `settings.open` | systemcontrol | MEDIUM | yes |

## 4. AppActionExecutor (Module 2)
The public spec signatures are kept (`openApp`, `draftSmsOrMessage`, `setAlarm`, `searchWeb`, returning `Boolean`). Each delegates to a collaborator:

| Collaborator | Job |
|---|---|
| `AppResolver` | Name or package → launchable package. Exact package match, then exact label, then a unique case-insensitive label; ambiguous → failure listing candidates. Uses `PackageManager.queryIntentActivities(MAIN/LAUNCHER)` |
| `IntentFactory` | Pure builders: launch, `ACTION_SENDTO smsto:` + `sms_body`, `AlarmClock.ACTION_SET_ALARM` (+ `EXTRA_HOUR/MINUTES/MESSAGE`, `EXTRA_SKIP_UI=false`), `ACTION_WEB_SEARCH` (+ `SearchManager.QUERY`) |
| `IntentLauncher` (`:core:platform`, shared with `SettingsPanelLauncher`) | `resolveActivity` check → `startActivity` with `FLAG_ACTIVITY_NEW_TASK`; maps `ActivityNotFoundException` |

- **Package visibility (API 30+):** a manifest `<queries>` with `MAIN/LAUNCHER`, `SENDTO smsto`, `SET_ALARM` and `WEB_SEARCH` intents. **No `QUERY_ALL_PACKAGES`**.
- **SMS is never sent.** Only the composer is opened. There is no `SEND_SMS` permission.
- `searchWeb` consults `NetworkPolicy` first. Only the query string leaves the app, through the user's browser.
- **AppFunctions:** `androidx.appfunctions` is investigated in Phase 2. Executing other apps' functions requires a privileged permission (expected to be unavailable to a sideloaded app). If confirmed, it is documented as unavailable rather than faked.

## 5. SystemControlTools (Module 4)

| Collaborator | Job |
|---|---|
| `DeviceStatusReader` | Battery %, charging, health (`BatteryManager.EXTRA_HEALTH`), ringer mode, volumes per stream, network/Wi-Fi state (`ConnectivityManager.getNetworkCapabilities`), model, Android version → `DeviceStatus` (serialised compact JSON) |
| `VolumeMapper` | Pure: stream name → `AudioManager.STREAM_*` (table) and percent ↔ index using `getStreamMinVolume` (API 28+) / `getStreamMaxVolume` |
| `VolumeController` | `setStreamVolume`. Catches the `SecurityException` thrown when Do Not Disturb blocks RING/NOTIFICATION changes without notification-policy access, and reports `PERMISSION_REQUIRED` |
| `TorchController` | Finds a camera with `FLASH_INFO_AVAILABLE`, `CameraManager.setTorchMode`. **No CAMERA permission needed** for torch. No flash → `CAPABILITY_UNAVAILABLE` |
| `SettingsPanelLauncher` | WIFI → `Settings.Panel.ACTION_WIFI` (29+) else `ACTION_WIFI_SETTINGS`; BLUETOOTH → `ACTION_BLUETOOTH_SETTINGS`; ACCESSIBILITY → `ACTION_ACCESSIBILITY_SETTINGS`; NOTIFICATION_ACCESS → `ACTION_NOTIFICATION_LISTENER_SETTINGS`; APP_SETTINGS → `ACTION_APPLICATION_DETAILS_SETTINGS` + `package:` URI |

## 6. Tests
Registry: duplicate rejection, `forAgent` filtering, schema snapshot tests. Validator: missing/extra/wrong-type/out-of-range/too-long. AppActions: intent builders (Robolectric or pure assertions on Intent fields), ambiguous app names, unavailable app. SystemControl: volume conversion tables (min/max edge cases), stream name mapping, no-flash path, settings intents per API level. Emulator: open Settings by name, set an alarm (Clock app), open SMS composer (no send), volume change reflected in `adb shell dumpsys audio`, device status JSON sanity.

## 7. As built (Phase 2, before the registry exists)

Phase 2 builds the four modules behind interfaces in `:domain`; the registry, `AgentTool`, schemas and the security pipeline arrive in Phase 3 and wrap these. For each module:

| Concern | As built |
|---|---|
| Contract | `AccessibilityAutomation`, `AppActions`, `NotificationTools`, `SystemControl` in `:domain` return rich `AppResult` values |
| Spec signatures | `getScreenContent`, `clickElementByTextOrId`, `inputText`, `performGlobalAction`; `openApp`, `draftSmsOrMessage`, `setAlarm`, `searchWeb`; `getRecentNotifications`, `replyToNotification`, `dismissNotification`; `getDeviceStatus`, `setVolume`, `toggleFlashlight`, `openSpecificSettingsPanel` exist on the implementation classes as thin wrappers (Boolean / JSON String). The wrappers can never bypass approval: they call the rich method with `approved = false` |
| Approval | Rich methods take `approved` (click, reply, search). Without it they return `ApprovalRequired`; critical targets return `Blocked` even with it. Phase 3 supplies the real approval |
| Seams for tests | `AccessibilityGateway`, `NotificationSource`/`NotificationActions`, `ActivityLauncher` (+ `LaunchRequest`), `LaunchableApps`, `VolumeControl`, `TorchControl`, `DeviceStatusSource` |
| Android Intents | `IntentFactory` builds them from `LaunchRequest`; unit tests cover decisions, device tests cover the real Intents |
| Settings panels | `SettingsDeepLinker` (`:core:platform`) is the one place building Settings Intents; `WIFI` and `BLUETOOTH` targets were added. The spec's `APP_SETTINGS` maps to this app's detail page |
| Package visibility | Manifest `<queries>` (launcher, SMS, alarm, web search); no `QUERY_ALL_PACKAGES` |
| Manifest permissions | `SET_ALARM`, `ACCESS_NETWORK_STATE`, `ACCESS_WIFI_STATE` (module manifests); no `INTERNET`, `SEND_SMS`, `CAMERA` |

### AppFunctions (investigated, not integrated)
`AppFunctionManager` exists from API 36 (service present on the API 37 emulator, absent on API 35). Executing another app's function needs `android.permission.EXECUTE_APP_FUNCTIONS`, whose protection level is `internal|privileged`; a sideloaded app cannot hold it, and the test image has no functions registered. It is therefore documented as unavailable rather than faked (KNOWN_LIMITATIONS L15).

## 8. As built (Phase 3)

| Concern | As built |
|---|---|
| Contract | `AgentTool(name, description, spec, execute(ValidatedArgs, approved), summarize)`. `ValidatedArgs` can only be created by `ArgumentValidator` (ADR-014). Parameter kinds are `Text` (length, pattern, `isTarget`), `Whole` (range), `Flag`, `Choice` |
| Results | `ToolResult` (`Success(JsonElement)`, `Failure(code, message, retryable)`, `Denied`, `AwaitingApproval`) and `ToolCall` live in `:domain` so screens can use them. `ToolResultMapper` is the single `AppResult` to `ToolResult` mapping (`Blocked` becomes `Denied`, `ApprovalRequired` becomes `APPROVAL_REQUIRED`) |
| Registry | `ToolRegistry` (duplicate names fail at start-up), `find`, `all`, `forAccess(ToolAccess)`. `ToolAccess` is `All` (the manual-test principal) or `Only(names)`; an agent never gets `All` |
| Schemas | `JsonSchemaGenerator` (object, `additionalProperties: false`, required list), snapshot-tested |
| Pipeline | `ToolGate` (known and permitted, valid, capabilities, risk, policy) then `ApprovalGate` then `ToolRunner` (journal, timeout, execute, journal result) under `ToolExecutor`, which writes exactly one audit row per call |
| Idempotency | `ToolCall.idempotencyKey`; `tool_journal` allows one start per key. A failed call keeps its key used (L30). A call that is parked for approval is not journaled |
| Wrappers | 15 tools in the four tool modules, contributed through Hilt `@ElementsIntoSet`. Names, risks and capabilities follow the catalogue in section 3; `ui.click` marks `query` as a target so the sensitive-word list applies |
| Entry point | `ToolInvoker` (in `:domain`), implemented by `ScopedToolInvoker(principal, executor)`. Tool Testing holds only this; Konsist forbids screens and agents from importing a tool facade or calling `execute` |
| Unexpected failure | Any exception in the pipeline (including a failed audit write) becomes `Failure(EXECUTION_FAILED)`; cancellation is never swallowed |

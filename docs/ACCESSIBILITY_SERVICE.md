# Accessibility Automation (Module 1)

**Module:** `:tools:accessibility` · **Phase:** 2 · **Class:** `AccessibilityAutomationService : AccessibilityService`

## 1. Responsibilities split

| Class | Job | Testable on JVM |
|---|---|---|
| `AccessibilityAutomationService` | Android entry point only: lifecycle, publishes itself to `ServiceConnectionHolder` | No |
| `ServiceConnectionHolder` | `StateFlow<AccessibilityGateway?>`. Tools depend on this, never on the service class | Yes |
| `AccessibilityTreeReader` | Walks `rootInActiveWindow` with depth/node limits → `UiNode` snapshot (plain data), releasing every native node via `NodeRef.use {}` | Instrumented |
| `UiTreeSerializer` | `UiNode` → token-efficient JSON | Yes |
| `NodeMatcher` | Query → unique match: exact id → exact text → exact content-desc → partial (only if unique). Ambiguous → error listing candidates | Yes |
| `NodeActionPerformer` | Re-finds the matched node in the live tree by stable path + bounds, performs `ACTION_CLICK` / `ACTION_SET_TEXT` / scroll | Instrumented |
| `GlobalActionMapper` | `BACK/HOME/RECENTS` → `GLOBAL_ACTION_*`; `SCROLL_FORWARD/BACKWARD` → node action on the first visible scrollable | Yes |
| `SensitiveActionLexicon` (`:core:security`) | Pay, Delete, Send, Transfer, Submit, Buy, Purchase, Confirm payment, … (localisable list) → risk escalation | Yes |

## 2. Public API (spec signatures)
```kotlin
suspend fun getScreenContent(): String
suspend fun clickElementByTextOrId(query: String): Boolean
suspend fun inputText(query: String, text: String): Boolean
suspend fun performGlobalAction(action: String): Boolean
```
These live on `AccessibilityAutomationTools`, a thin facade over the collaborators. The `AgentTool` wrappers (`screen.read`, `ui.click`, `ui.input`, `ui.global_action`) call the same internal functions and get rich results.

## 3. Token-efficient JSON
```json
{"pkg":"com.android.settings","n":[
  {"i":3,"c":"Button","id":"search","t":"Search","b":[0,96,1080,240],"f":"ce"},
  {"i":4,"c":"EditText","t":"","d":"Search settings","f":"cef"}]}
```
- Short keys. Class names are shortened to the simple name. The resource-id package prefix is stripped.
- Flags are packed into one string: `c`=clickable, `e`=enabled, `d`=editable, `f`=focused, `s`=scrollable.
- Only "interesting" nodes are emitted: those with text/desc/id or that are actionable. Pure layout containers are skipped.
- Limits: `maxDepth=25`, `maxNodes=300`, text truncated to 120 chars. Truncation sets `"trunc":true`.
- **Password fields** (`isPassword`) are emitted with `"t":"•"` and are never matchable for input.

## 4. Safety rules
- **Approval for sensitive targets.** If the matched node's text/desc/id hits `SensitiveActionLexicon`, the tool call's risk rises to HIGH (or CRITICAL for payment/transfer/purchase terms, which are always blocked, see SECURITY_MODEL). This happens in `RiskClassifier` using the matched node snapshot, so the decision is deterministic.
- Never act on `FLAG_SECURE` windows where the tree is withheld, on the system auth/lock screen, or on password fields.
- Never act on our own app's approval screen (`packageName == BuildConfig.APPLICATION_ID` blocked for `ui.*`), so an agent can't approve itself through the UI.
- Each action re-verifies the target. If the screen changed since the match (different window id or the node is gone), the action fails as `STALE_TARGET` and is not retried.

## 5. Configuration
`res/xml/accessibility_service_config.xml`:
```xml
<accessibility-service xmlns:android="http://schemas.android.com/apk/res/android"
    android:accessibilityEventTypes="typeWindowStateChanged|typeWindowContentChanged"
    android:accessibilityFeedbackType="feedbackGeneric"
    android:accessibilityFlags="flagReportViewIds|flagRetrieveInteractiveWindows|flagIncludeNotImportantViews"
    android:canRetrieveWindowContent="true"
    android:canPerformGestures="false"
    android:notificationTimeout="100"
    android:description="@string/accessibility_service_description" />
```
The service is declared with `android:permission="android.permission.BIND_ACCESSIBILITY_SERVICE"`. **The user must enable it manually** in Settings (deep link from the Permissions screen). On API 33+ a sideloaded app may need "Allow restricted settings" first. That is documented in ANDROID_PERMISSIONS.

## 6. Tests
Unit: serializer output and limits, matcher precedence/ambiguity/partial uniqueness, lexicon escalation, global-action mapping. Instrumented on `Agent_API35`: enable the service via `adb shell settings put secure enabled_accessibility_services ...` (test-only script, allowed for emulator automation), open the Settings app, read the tree, click "Network & internet" by text, type into search, perform BACK/HOME. Verify that nothing leaks: the node count returns to baseline after 100 reads (API < 33 recycle path).

## 7. As built (Phase 2)

Design differences, all deliberate:

| Design above | As built | Why |
|---|---|---|
| `ServiceConnectionHolder` | `ConnectedService<AccessibilityGateway>` in `:core:common` | One holder type for every system-created service (also used by the notification listener) |
| Gateway interface in the tool module | `AccessibilityGateway`, `UiNode`, `UiSnapshot`, `GlobalAction` in `:domain` | Fakes live in `:core:testing`, which cannot depend on Android modules |
| `NodeRef.use {}` | `NodeRefs.kt` (`use`, `copyRef`) | Same idea; the only place nodes are recycled |
| `GlobalActionMapper` | `GlobalAction.parse()` in `:domain` plus a small `when` in `AndroidAccessibilityGateway` | A separate mapper class was not needed |
| Matching, serializing, acting | `NodeMatcher`, `UiTreeSerializer`, `NodeActionPerformer`, `ScreenTargets`, `AccessibilityAutomationTools` | `ScreenTargets` holds the shared connection check, own-app guard and ambiguity message so the four operations stay one-liners |
| Config flags `flagRetrieveInteractiveWindows` etc. | `flagReportViewIds\|flagIncludeNotImportantViews`, event type `typeWindowStateChanged` only | Tools pull the tree on demand, so fewer events and flags are needed |

Behaviours verified on a real device (not just designed):
- **Matching:** exact id, then text, then content description, then a unique partial match; two hits in any tier are rejected as ambiguous (the real query `e` on the Settings home is rejected and changes nothing).
- **Safety:** this app's own screens are refused (`Blocked`); sensitive labels (Send, Delete, Submit...) need approval; payment/transfer/purchase/account-security labels are refused even with approval; password fields are masked and never matchable.
- **Scrolling** targets the largest scrollable node that can currently move in the requested direction (a tab strip above a list is ignored). At the top of a list `SCROLL_BACKWARD` is refused by Android and reported as `Unavailable` instead of pretending success.
- **Re-find before acting:** every click/type re-resolves the node by path and re-checks id, text and class; a changed screen gives "read the screen again".
- **Android disables an accessibility service when its app is force-stopped.** After a crash or force-stop the user must re-enable it (emulator tests re-enable it through adb).
- Enabling: the user turns it on in Settings > Accessibility. On Android 13+ a sideloaded app may first need *App info > Allow restricted settings*. Emulator tests use `settings put secure enabled_accessibility_services`, which is test-only.

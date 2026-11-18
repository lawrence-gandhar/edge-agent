# Notification Intelligence (Module 3)

**Module:** `:tools:notifications` · **Phase:** 2 (listener and tools), 7 (agent intelligence) · **Class:** `AgentNotificationListener : NotificationListenerService`

## 1. Responsibilities split

| Class | Job |
|---|---|
| `AgentNotificationListener` | Android entry point: `onNotificationPosted/Removed`, `onListenerConnected/Disconnected`. Forwards to the buffer |
| `NotificationExtractor` | `StatusBarNotification` → `CapturedNotification` (pure mapping of extras: `EXTRA_TITLE`, `EXTRA_TEXT`, `category`, actions, RemoteInput presence) |
| `NotificationBuffer` | Thread-safe ring buffer, capacity 50, `StateFlow<List<CapturedNotification>>`. Update via `MutableStateFlow.update {}` (atomic CAS); de-duplicates by key (an update replaces the entry) |
| `ActionHandleStore` | In-memory `key → Notification.Action` handles (PendingIntents can't be persisted). Cleared on removal |
| `NotificationReplier` | Finds the action with a `RemoteInput`, fills it via `RemoteInput.addResultsToIntent`, sends the `PendingIntent`. Maps `CanceledException` → `ACTION_EXPIRED` |
| `NotificationDismisser` | `cancelNotification(key)` |
| `AppLabelResolver` (`:core:platform`) | Package → app name. Shared with `:tools:appactions` via `:core:platform`, so the two tool modules never depend on each other |

```kotlin
data class CapturedNotification(
    val key: String, val packageName: String, val appName: String,
    val title: String?, val text: String?, val postedAt: Instant, val category: String?,
    val actions: List<String>, val canReply: Boolean,
)
```

## 2. Public API (spec signatures)
```kotlin
suspend fun getRecentNotifications(count: Int, packageFilter: String?): String
suspend fun replyToNotification(notificationKey: String, replyText: String): Boolean
suspend fun dismissNotification(notificationKey: String): Boolean
```

## 3. Privacy rules
- The buffer is **memory only**. Notification text is not persisted by Module 3.
- If an agent later stores a summary (Phase 7), it's an `AgentArtifact` encrypted through `FieldCipher` and subject to memory retention settings.
- Logs record `key`, `packageName` and timestamp, **never** title or text (the `Redactor` applies).
- Our own app's notifications (foreground service, approvals) are excluded from the buffer.

## 4. Safety rules
- `notifications.reply` is HIGH risk and **always requires explicit approval** bound to `(key, replyText)`.
- The listener checks the notification still exists and the action is still present **at execution time**. Missing → `NOT_FOUND`, expired → `ACTION_EXPIRED`. Neither is retried.

## 5. Configuration
Declared with `android:permission="android.permission.BIND_NOTIFICATION_LISTENER_SERVICE"` and the intent filter `android.service.notification.NotificationListenerService`. The user grants access manually (`ACTION_NOTIFICATION_LISTENER_SETTINGS`). The emulator can use `adb shell cmd notification allow_listener <component>` in test scripts only.

## 6. Tests
Unit: buffer capacity/eviction order/dedup/concurrent posts (100 coroutines), extractor mapping with fixtures, reply-action selection, expired PendingIntent mapping, JSON output filter by package. Emulator: a debug-only `TestNotificationPoster` (debug source set) posts messaging-style notifications with a RemoteInput reply action whose receiver records the reply. Assert capture, reply delivery after approval, dismissal, and that title/text are absent from the log tables.

## 7. As built (Phase 2)

| Design above | As built |
|---|---|
| `ActionHandleStore` of `PendingIntent`s | Not needed: replies and dismissals look the notification up live with `getActiveNotifications(arrayOf(key))`, which also proves it still exists |
| `AppLabelResolver` | In `:core:platform` (`AppLabelResolver`), shared, falls back to the package name for apps outside package visibility |
| Own notifications excluded by package | Excluded only for channels whose id starts with `ea_` (the agent service and approval channels). The debug test notifications use another channel so they can be captured |
| `ConnectedService<NotificationActions>` | Same holder type as accessibility; the listener publishes itself in `onListenerConnected` |

### Android 15+ hides sensitive notifications from third-party listeners
Found on the API 35 emulator: a notification with a reply (`RemoteInput`) action arrives with the title replaced by the app name, the text replaced by "Sensitive notification content hidden" and its action labels blanked. Plain and message-category notifications without a reply action arrive in full. Reply and dismiss still work on the live notification.

- **The tool reports it.** `CapturedNotification.contentHidden` is set when the text equals the system placeholder (read from the system's own localized resource `redacted_notification_message`, with an English fallback). The JSON then contains `"contentHidden": true`. Agents must not treat the placeholder as the message.
- **How a user lifts it (one time, personal sideloaded app):** `adb shell appops set com.personal.edgeagent RECEIVE_SENSITIVE_NOTIFICATIONS allow`, then switch notification access off and on again, because Android decides a listener's trust when it binds. This is a user-granted app-op; the app never grants it to itself.
- Verified on the API 35 emulator only. It was **not** redacted on the API 37 emulator build. **Physical-device validation is pending** (KNOWN_LIMITATIONS L14).

### Other behaviour verified
- Capture, field mapping, package filter, 50-entry limit and 100/200-way concurrent updates (unit tests); capture and reply delivery through the notification's own `RemoteInput` action, dismissal and expired `PendingIntent` handling (device tests).
- A reply without approval is refused and nothing is sent; an expired reply action is reported once and never retried (spec rule 15).
- Listener lifecycle is logged by package and key only (`EA/Notifications`), never content.
- Android 8 has no `cmd notification`; there the secure setting `enabled_notification_listeners` enables the listener (test setup and `scripts/grant-test-access.ps1`).

# Phase 1 — Android Foundation

## 1. Goal and exit gate
Set up the app skeleton every later phase builds on: DI, navigation for all spec screens, theme, permissions, capability detection, preferences and the base database.
**Exit gate:** *The application must install, launch and operate correctly on the emulator.*

## 2. Status
`APPROVED` by the owner on 2026-11-13. Implementation and all tests are complete; results are in TEST_RESULTS.md.

## 3. Prerequisites
Phase 0 `APPROVED`. Convention plugins, detekt and scripts exist.

## 4. Scope
**In:** Hilt, Navigation Compose with placeholder destinations for every §19 screen, Material 3 theme (dynamic colour on 31+, fallback palette), PermissionManager, DeviceCapabilityManager (probes that don't need later modules), DataStore settings, base Room DB (empty schema v1 + `log_entries`), `StructuredLogger`.
**Out:** Tool implementations (P2), security (P3), domain entities beyond logs (P4).

## 5. Gradle modules touched
New: `:domain`, `:core:common`, `:core:platform`, `:core:database`, `:core:datastore`, `:core:testing`, `:presentation`. Modified: `:app`.

## 6. Components
| Class | Responsibility | Module |
|---|---|---|
| `AppResult`, `AppError`, `suspendRunCatching` | Single result/error model | `:core:common` |
| `DispatcherProvider`, `TimeProvider`, `IdGenerator`, `AppJson` | Injectable primitives | `:core:common` |
| `withRetry`, `withTimeoutResult` | Shared retry/timeout helpers | `:core:common` |
| `Sdk`, `IntentLauncher`, `AppLabelResolver`, `Redactor` | Shared Android helpers | `:core:platform` |
| `Capability`, `CapabilityState`, `CapabilitySnapshot`, `DeviceCapabilityManager` (interface) | Capability contract | `:domain` |
| `CapabilityProbe` impls (POST_NOTIFICATIONS, NETWORK, STORAGE, FLASHLIGHT, CAMERA_HARDWARE, THERMAL_API, handlers for alarm/SMS/web search) | One capability each | `:app` (bound via `@IntoMap`) |
| `DefaultDeviceCapabilityManager` | Aggregates probes into a `StateFlow` | `:app` |
| `PermissionStatusReader`, `SettingsDeepLinker` | Read status / open Settings | `:core:platform` |
| `AppSettingsRepository` | DataStore: network policy, limits, retention defaults | `:core:datastore` |
| `EdgeAgentDatabase` v1, `LogEntryEntity`, `LogDao`, `RoomStructuredLogger` | Base DB + structured logs | `:core:database` |
| `EdgeAgentTheme`, `components/` (StatusChip, SectionCard, EmptyState, ListRow) | Shared UI building blocks | `:presentation` |
| `AppNavHost`, `Destination` (sealed) | Navigation for Dashboard, Agents, Monitor, Memory, Models, Permissions, Approvals, Workflows, Tool Testing, Logs, Privacy, Settings | `:presentation` / `:app` |
| `DashboardScreen` (real: capability + battery + local-only status), `PermissionsScreen` (real), other screens placeholder | UI | `:presentation` |

## 7. Reuse from earlier phases
- Phase 0 convention plugins (each new module's build file is 3–5 lines), detekt config, scripts, theme seed from `Phase0Screen`.

## 8. Implementation steps
1. Create `:core:common` + tests, then `:core:platform`.
2. Create `:domain` capability contracts.
3. Add Hilt to `:app` (`@HiltAndroidApp`, `@AndroidEntryPoint`) and the convention plugin `edgeagent.hilt`.
4. Create `:core:datastore` + `AppSettingsRepository`.
5. Create `:core:database` v1 with schema export + `RoomStructuredLogger`.
6. Capability probes + manager. Permission reader/deep links.
7. `:presentation` theme, shared components, NavHost, Dashboard, Permissions and placeholder screens.
8. Create `:core:testing` with the first fakes (`FakeTimeProvider`, `TestDispatcherProvider`, `FakeCapabilityManager`).
9. Konsist rules for ARCHITECTURE §4 (rules 1, 5, 6 apply now).

## 9. Test plan
| Level | Tests |
|---|---|
| Unit | `withRetry`/`withTimeoutResult`/`suspendRunCatching` (cancellation rethrown), each capability probe with fakes, manager aggregation, settings repository defaults and updates (DataStore test file), Redactor |
| Database | Room in-memory: log insert/query, schema v1 exported |
| Compose UI | NavHost reaches every destination; Permissions screen shows granted/denied states from `FakeCapabilityManager`; Dashboard shows the local-only chip |
| Architecture | Konsist: `:domain`/`:core:common` have no `android.*` imports; presentation depends only on interfaces |
| Emulator | Install/launch on API 35; navigate all screens (UI test); `pm revoke/grant POST_NOTIFICATIONS` updates the Permissions screen on resume; API 26 smoke (launch + navigate) |

## 10. Acceptance criteria
- [x] App installs and launches on API 35 and API 26 (also API 37)
- [x] All 12 destinations reachable; back navigation correct (`NavigationTest`)
- [x] Capability snapshot is correct on the emulator (see TEST_RESULTS for the observed values; flashlight reports Available on this AVD, see KNOWN_LIMITATIONS L4)
- [x] Permissions screen reflects real state and the deep link opens system Settings
- [x] Settings persist across app restart (process kill)
- [x] All tests and static checks green (49 unit, 14 instrumented on API 35 and API 26, detekt, lint)
- [x] **Owner approval** given 2026-11-13

## 11. Physical-device validation pending
Flashlight capability = available on the real device. Dynamic colour rendering.

## 12. Risks and mitigations
| Risk | Mitigation |
|---|---|
| Hilt + KSP + AGP 9 compatibility | Versions validated in Phase 0 |
| Placeholder screens become dead code | Each placeholder lists its owning phase; Phase 10 checklist |

## 13. Docs to update
IMPLEMENTATION_STATUS, TEST_RESULTS, KNOWN_LIMITATIONS, ANDROID_PERMISSIONS (actual probe list), ARCHITECTURE (if module boundaries changed).

## 14. Deviations from this plan (recorded after implementation)
| Plan said | What was built | Why |
|---|---|---|
| `AppLabelResolver` in `:core:platform` | Deferred to Phase 2 | Nothing uses it in Phase 1 (rule 25) |
| One probe class per capability, `@IntoMap` | `PredicateProbe` + `PermissionProbe`, `@IntoSet` | Two classes cover all 11 probes (DRY); each probe knows its own capability |
| Settings and other screens placeholders | Settings is real | Needed to demonstrate persistence |
| `PermissionStatusReader` | `AndroidPermissionStatusSource` behind the domain `PermissionStatusSource` interface | Lets the manager be unit-tested with a fake |
| Capability probes for ACCESSIBILITY and NOTIFICATION_ACCESS arrive in Phase 2 | Added now as permission-state probes | The Permissions screen needs the state; service binding is still verified in Phase 2 |
| `canRequestInApp` not mentioned | Added to `PermissionManager` | Presentation may not depend on `Sdk` (layer rule), so the platform answers "can an in-app dialog be shown" |
| Dashboard: capabilities, battery, local-only | Same, plus navigation list; order changed to navigation first | A test showed navigation was buried below 15 capability rows |
| Room tests in-memory | Instrumented only (no Robolectric) | One less dependency; the emulator is mandatory anyway |
| Phase 0 `Phase0Screen` | Replaced by Dashboard | Phase 0 screen was a placeholder; its launch check is now `NavigationTest` |

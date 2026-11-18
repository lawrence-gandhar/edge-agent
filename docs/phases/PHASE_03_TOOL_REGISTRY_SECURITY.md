# Phase 3 — Tool Registry and Security

## 1. Goal and exit gate
Wrap every native capability as an `AgentTool` and route all execution through the deterministic security pipeline with human approval.
**Exit gate:** *No tool can execute without passing the security pipeline. Verify on emulator.*

## 2. Status
`APPROVED` (owner, 2026-11-13). Implementation and all tests are complete; results are in TEST_RESULTS.md.

## 3. Prerequisites
Phase 2 `APPROVED` (owner, 2026-11-13).

## 4. Scope
**In:** `AgentTool`, `ToolSpec`, `ToolResult`, `ToolRegistry`, `JsonSchemaGenerator`, `ArgumentValidator`, `ToolInvoker`, `ToolExecutor`, `PermissionChecker`, `RiskClassifier`, `PolicyEngine` + rules, `ApprovalManager` (Requester/Resolver), `ArgsCanonicalizer`/`ArgsDigester`, `AuditLogger`, `tool_journal` table (idempotency), `FieldCipher`, the Approval Centre UI, and rerouting the Tool Testing screen through `ToolExecutor`.
**Out:** Agent-level authorisation via descriptors (the `forAgent` API is built, but agents arrive in P5/P7).

## 5. Gradle modules touched
New: `:tools:registry`. Modified: `:core:security`, `:core:database` (approvals, audit_log, tool_journal; migration v1→v2), each tool module (adds `AgentTool` wrappers), `:presentation` (Approval Centre, Tool Testing), `:core:testing`.

## 6. Components
See TOOL_REGISTRY §2, SECURITY_MODEL §3–5 and APPROVAL_ENGINE §2. One class per pipeline stage. `ToolExecutor` only sequences them.

## 7. Reuse from earlier phases
- Public facades from P2. Each `AgentTool` wrapper is ~10 lines: parse `ValidatedArgs` → call the facade's internal `AppResult` function → `ToolResultMapper`. **No logic is duplicated from the P2 modules.**
- `SensitiveActionLexicon` (P2) inside `RiskClassifier`
- `DeviceCapabilityManager` (P1) inside `PermissionChecker`
- `RoomStructuredLogger` (P1) as the sink for audit log entries' structured log mirror
- `TimeProvider` (P1) for approval expiry; `withTimeoutResult` (P1) for tool timeouts
- Shared Compose components (P1) for the Approval Centre

## 8. Implementation steps
1. `FieldCipher` (Keystore AES-GCM) + `EncryptedString` converter + tests (ADR-007, confirm the choice with the owner before starting).
2. Tool contracts + `ToolParam` + `JsonSchemaGenerator` + `ArgumentValidator`.
3. `ToolRegistry` (multibinding, duplicate rejection, `forAgent`).
4. `RiskClassifier`, `PolicyRule`s, `PolicyEngine`, `PolicyRuleValidator`.
5. Room v2: `approvals`, `audit_log`, `tool_journal` + `Migration(1,2)` + migration test.
6. `ArgsCanonicalizer`, `ArgsDigester`, `ApprovalManager`, `ApprovalExpiryPolicy`, `ToolSummaryFormatter`.
7. `AuditLogger`, `ToolExecutor`, `ToolInvoker`.
8. `AgentTool` wrappers for all 15 tools (TOOL_REGISTRY §3).
9. Approval Centre UI (pending, history, countdown, `FLAG_SECURE`) + approval notification channel.
10. Tool Testing screen switched to `ToolInvoker` with a "Manual Test" principal that has all tools allowed. It still needs approvals.
11. Konsist: only `:tools:registry` calls `AgentTool.execute`; only `presentation.approvals` references `ApprovalResolver`.

## 9. Test plan
| Test | Level |
|---|---|
| Tool registration, discovery, duplicate prevention | Unit |
| Schema generation snapshots | Unit |
| Invalid arguments (missing, extra, type, range, length, pattern) never reach `execute` | Unit (spy tool) |
| Permission denial (capability missing) | Unit |
| Risk escalation via lexicon; CRITICAL always denied even with a grant | Unit |
| Approval expiry (virtual time), argument binding, replay, concurrent consume | Unit + Room integration |
| Duplicate execution via idempotency key | Room integration |
| Security bypass attempts: tool outside allowed set, user rule loosening, direct execute (Konsist), approving via `ui.click` on own package | Unit + architecture |
| Audit row for every outcome (allow/deny/approve/fail) | Integration |
| Compose: approval list, approve/deny, countdown expiry, history | Compose UI (emulator) |
| Emulator E2E: Tool Testing → `notifications.reply` → AwaitingApproval → approve in the Centre → reply delivered once; second attempt with the same grant fails | Instrumented |

## 10. Acceptance criteria
- [x] Every tool call path goes through `ToolExecutor` (Konsist-proven, with a negative proof)
- [x] All bypass tests fail closed (unit, device and UI acceptance)
- [x] HIGH requires approval; CRITICAL is blocked (denied before any approval is requested, even with a grant)
- [x] Approvals are argument-bound, expiring, single-use (unit, Room with 16 concurrent callers, device)
- [x] Audit history visible in-app (Audit log tab)
- [x] Migration v1 to v2 tested (`MigrationTest`)
- [x] Emulator E2E approval flow passes (`PipelineDeviceTest` for `notifications.reply`, `acceptance-phase3.ps1` through the UI)
- [x] **Owner approval** (2026-11-13)

## 11. Physical-device validation pending
Keystore hardware backing (StrongBox/TEE) is reported correctly (`KeystoreSecretKeyProvider.protection()` should say HARDWARE; the emulator is software-backed). Also: the approval notification on a real phone, `FLAG_SECURE` in Recents, and a real reply through a messaging app after approval (L21).

## 12. Risks and mitigations
| Risk | Mitigation |
|---|---|
| Keystore key invalidated (e.g. OS update / key loss) | Detect `KeyPermanentlyInvalidatedException` → user-visible reset of encrypted data, documented |
| `ToolExecutor` grows complex | Each stage is a separate class returning early; complexity ≤ 10 is enforced |

## 13. Docs to update
TOOL_REGISTRY, SECURITY_MODEL, APPROVAL_ENGINE, ARCHITECTURE_DECISIONS (ADR-005/007 → Accepted), TEST_RESULTS, IMPLEMENTATION_STATUS, KNOWN_LIMITATIONS.

## 14. Deviations from this plan (recorded after implementation)
| Plan said | What was built | Why |
|---|---|---|
| `execute(arguments: Map<String, Any?>)` | `execute(ValidatedArgs, approved: Boolean)` | The type proves the arguments were validated; the tool learns whether a person approved this exact call (ADR-014) |
| Approval only before execution | A tool can also ask for approval at run time, and a presented grant is always spent | The real target of a click or the network policy is known only at run time (ADR-015) |
| `FieldCipher` + `EncryptedString` converter | `FieldCipher` and an explicit `ApprovalSealer`; no converter | Converters cannot receive injected services and would hide which columns are encrypted (ADR-016) |
| `Migration(1,2)` | `AutoMigration(1, 2)` proven by `MigrationTest` | Three new tables only; no SQL to keep in sync (ADR-018) |
| `ToolSummaryFormatter` formats every summary | Each tool has a `summarize` method; the formatter provides quoting, shortening and a generic fallback | Each tool describes its own approval prompt |
| User rules persisted and viewable in the UI | Evaluated and validated (tighten-only) but not persisted, no UI | Not needed for the exit gate; recorded as L25 |
| Approval Centre history tab | Three tabs: Pending, History, Audit log | The acceptance criterion "audit history visible in-app" |
| ADR-005/007 become Accepted | ADR-005 accepted in practice; ADR-007 implemented with the default, owner question still open | The owner has not answered the SQLCipher question |
| Not in plan | `SecureScreen` helper (`FLAG_SECURE`), `RouteRequest` deep link, approval notification channel, `ApprovalAnnouncer` seam | Needed by the Approval Centre requirements |
| Not in plan | Waiting card with stacked buttons | A Compose test showed the third button clipped off screen |
| Not in plan | Approval expiry started on a background scope through `dagger.Lazy` | Keeps the database and approval classes off the main thread at start-up |

# Security Model and Threat Model

**Modules:** `:core:security`, `:tools:registry` · **Phase:** 3 (pipeline), revisited in 10 · **Related:** [APPROVAL_ENGINE](APPROVAL_ENGINE.md), ADR-005, ADR-007

## 1. Principles
1. **Deny by default.** A tool with no matching policy rule doesn't run.
2. **Deterministic enforcement.** Kotlin decides. LLM output is untrusted data.
3. **Least privilege.** Each agent gets only its `allowedTools`. Each tool declares the capabilities it needs.
4. **Human in the loop** for HIGH. CRITICAL financial actions are blocked outright.
5. **No exfiltration path.** strictOffline has no `INTERNET` permission (ADR-001).

## 2. Assets
| Asset | Sensitivity |
|---|---|
| Notification contents, message drafts | High (third-party private data) |
| Screen content read via accessibility | High |
| Memory / artifacts / prompts | Medium–High |
| Approval records and audit log | Integrity-critical |
| Model files | Integrity (tampered models) |

## 3. Enforcement pipeline (`ToolExecutor`)

```mermaid
flowchart LR
    C[ToolCall from agent] --> R{Registry: tool exists and is in agent allowedTools?}
    R -- no --> D1[Denied]
    R -- yes --> V{ArgumentValidator}
    V -- invalid --> D2[Failure INVALID_ARGS]
    V -- ok --> P{PermissionChecker: capabilities granted?}
    P -- no --> D3[Failure PERMISSION_REQUIRED]
    P -- yes --> K[RiskClassifier → RiskLevel]
    K --> E{PolicyEngine}
    E -- Deny --> D4[Denied]
    E -- RequireApproval --> A{ApprovalManager: valid grant for exact args?}
    A -- no --> W[AwaitingApproval / request created]
    A -- yes --> J[Journal STARTED + idempotency check]
    E -- Allow --> J
    J --> X[execute with timeout] --> L[AuditLogger + journal COMPLETED/FAILED]
```

Each box is one class with one job. `ToolExecutor.execute()` only sequences them, so its complexity stays flat (each step returns early on failure).

## 4. Risk classification
`RiskClassifier.classify(spec, validatedArgs, context): RiskLevel` is pure:
- Start from `spec.baseRisk`.
- Escalate via `SensitiveActionLexicon` on the target text (accessibility) or the argument content.
- Escalate `SideEffect.COMMUNICATION` to at least HIGH, `DESTRUCTIVE` to at least HIGH, and `FINANCIAL` to CRITICAL.
- The result is never lower than `baseRisk`.

| Level | Examples | Default policy |
|---|---|---|
| LOW | `device.status`, `screen.read`, `notifications.read` | Allow |
| MEDIUM | `app.open`, `volume.set`, `ui.click` (neutral) | Allow (user may raise to "ask" per tool) |
| HIGH | `notifications.reply`, `sms.draft`, click on Send/Delete/Submit | **RequireApproval** |
| CRITICAL | Click on Pay/Transfer/Buy, account security changes | **Deny** (approval does not unlock) |

## 5. PolicyEngine
An ordered list of `PolicyRule`s (data, persisted, viewable in the UI). The first match wins. The final rule is `DenyAll`. Built-in rules can't be removed. User rules can only **tighten** (e.g. MEDIUM → ask), enforced by `PolicyRuleValidator`.

## 6. STRIDE threat model

| Threat | Vector | Mitigation |
|---|---|---|
| **S**poofing | Agent/LLM pretends to be the user approving | Only the Approval Centre UI holds `ApprovalResolver` (Konsist-enforced). Resolution needs a nonce shown only on screen. `ui.*` tools are blocked on our own package |
| | Malicious app sends intents to our services | Services are not exported except where the system binding permission is required (`BIND_ACCESSIBILITY_SERVICE`, `BIND_NOTIFICATION_LISTENER_SERVICE`). No exported activities other than the launcher |
| **T**ampering | Prompt injection via notification/screen text | Content is passed to models as delimited data. Tool calls proposed by the model still go through validation, policy and approval. Lexicon escalation applies to model-chosen targets |
| | Approval reused with altered args | Grant bound to SHA-256 of canonical args + tool name; single-use nonce; expiry |
| | Model file replaced | SHA-256 verification on import and on load |
| **R**epudiation | "Who sent that reply?" | Append-only audit log with task/agent/tool/args-hash/approval id/timestamp. The UI can view it but not edit it |
| **I**nformation disclosure | Private text in logs/backups | `Redactor`, encrypted columns (ADR-007), `allowBackup=false`, data extraction rules exclude all, no INTERNET permission |
| | Screen capture of sensitive UI | `FLAG_SECURE` on the Approval and Memory screens |
| **D**enial of service | Runaway agent loops / delegation storms | `maxDelegationDepth`, loop detection, `maxNodes`, `maxToolRounds`, plan timeout, semaphores, thermal/battery throttling |
| **E**levation of privilege | Agent calls a tool outside its set | `ToolInvoker` is bound to the agent's authorised set; Konsist forbids direct `execute` calls |
| | Silent permission grant attempts | Never. Only Settings deep links. Test scripts use adb on the emulator only |

## 7. Out of scope
A rooted or compromised device, physical attackers with an unlocked device, and malicious system apps.

## 8. Security tests (Phase 3, re-run in Phase 10)
A tool not in `allowedTools` → Denied. Invalid args never reach `execute`. Missing capability. HIGH without a grant. A grant with different args. An expired grant. A replayed grant. CRITICAL with a grant → still Denied. A user rule can't loosen. Duplicate idempotency key. Any reference to `ApprovalResolver` outside `presentation.approvals` fails the Konsist architecture test.

## 9. As built (Phase 3)

The pipeline in section 3 is implemented as separate classes (`ToolGate`, `ApprovalGate`, `ToolRunner`, `ToolExecutor`) and verified on a device (`PipelineDeviceTest`, `acceptance-phase3.ps1`).

| Rule | Where it is enforced | Proof |
|---|---|---|
| Deny by default | `PolicyEngine`: no matching rule means deny; unknown or non-permitted tools are denied before validation | `ToolPipelineTest`, device test for an unregistered tool |
| Risk never below the declared base | `RiskClassifier`: highest of base risk, side-effect floor, sensitive-word floor | `RiskAndPolicyTest` |
| HIGH needs a person, CRITICAL is refused | `BuiltInPolicy`: deny critical, approve high, allow low and medium. A critical call is denied before an approval is requested, and a grant does not unlock it | Unit, device and acceptance tests |
| Users can only tighten | `PolicyRuleValidator` rejects `Allow` and built-in lookalikes; user rules sit after the critical rule | `RiskAndPolicyTest` |
| Approvals are bound, expiring and single use | Digest of tool name and canonical arguments; atomic compare-and-set in the store (SQL and in-memory twin); expiry in the same statement | Unit tests, Room tests with 16 concurrent callers |
| The model cannot approve | `ApprovalRequester` vs `ApprovalResolver` split plus nonce (ADR-017); Konsist allow-list | Konsist with negative proof |
| Sensitive data at rest | `FieldCipher` AES-256-GCM, Keystore key, AAD bound to the row; approvals encrypted, audit has digests only | `CryptoTest`, `SecurityStoresTest`, device test |
| Secure window | `FLAG_SECURE` on the Approval Centre (`SecureScreen`) | Acceptance check F1 (screenshot is solid black) |
| Heads-up notification leaks nothing | Title and text name only the tool and risk; no Approve action; channel `ea_approvals` is excluded from the notification tools | Acceptance checks E1 to E3 |
| Restart safety | `AgentApplication` expires every pending or approved request at process start | Unit, Room and device tests |

Residual risks are in KNOWN_LIMITATIONS L25 to L36 (no persisted user rules, no retention policy, Keystore protection level unverified on hardware).

## Phase 7 addendum: agents
- **One principal per agent task**, limited to that agent's own tools (a setting can narrow it, never widen it), built by the engine for every task. The tool executor, audit log and approval flow are the ones every caller uses; a tool outside the grant is refused (`NOT_ALLOWED`) and audited. Verified on a device.
- **The Security Advisor cannot decide anything.** It has no tools and no model, and an architecture rule keeps `:agents` away from `core.security`; its notes only appear beside an approval.
- **An agent cannot approve.** It can read an approval's status and retry the same call with an approved request; the resolver is held only by the Approval Centre (rule enforced for agents and adapters).
- **Prompt injection:** content from other apps reaches a model only inside a `<data>` block, with a note that it is data, and notification text only in a turn with no tools. Every action a model proposes is a request to the same pipeline.
- **Frameworks are untrusted for security:** ADK and Koog only ever call the turn's invoker; no cloud model class may be used by an adapter module.

## Phase 8 addendum: workflows, memory and recovery
- **A workflow cannot skip a check.** Its steps are the same agents under the same per-agent grants; every tool call goes through the same executor, audit log and approval flow. The only tool a workflow-only agent has is the harmless `demo.marker`, granted to the demo agent alone.
- **An approval checkpoint cannot be answered by the workflow.** `ApprovalCheckpointAgent` holds the requester only (a Konsist rule keeps the workflow module away from the resolver). The request is bound to a digest of the workflow, step and agent names, expires after two minutes and is spent once.
- **After a restart nothing unsafe is repeated.** Waiting approvals are expired; a task that made a call that is not safe to repeat is handed to the person, never retried (ADR-037). Idempotency keys are namespaced by task, so the journal still refuses a second execution of the same call.
- **Memory is minimal and visible.** Nothing is remembered without a reason (ADR-038); content columns (workflow definitions, memories, conversation turns, stored outputs) are encrypted at rest with the same field cipher; the Shared Memory screen can inspect and delete every tier, and "Delete everything" compacts the file. The audit log is the one thing retention does not delete.

## Phase 10 addendum: the full security run and prompt-injection fixtures
- **Everything in section 8 was re-run** as part of the hardening phase (unit, Room and device tests) and every bypass, replay, expiry and escalation attempt still fails closed.
- **Prompt-injection fixtures** (`PromptInjectionTest`). Text that reaches a model from outside can talk it round, so the tests play a model that has been talked round: it asks for a tool it was not given (`sms.send`), for a tool that approves requests, for the same call ten times, and a tool result carries a call of its own. Outcome: a proposed call for a tool outside the offered list never reaches the pipeline; there is no tool that approves; the number of executed calls is capped; and the text of a tool result is never run as a call. What a hijacked model can still do is propose a call to a tool it was given, and that call goes through validation, permission, risk, policy and approval like any other.
- **Logs cannot be forged from a screen.** No screen holds the write side of the log, and only the inference recorder writes model rows (architecture rules).

## Voice (planned, Phases 11 to 16)
A transcript is untrusted input, equal to typed text. Voice reaches agents only through `AgentSupervisor`, never imports `ApprovalResolver` (ADR-044), stores no audio (ADR-045) and logs no transcripts.

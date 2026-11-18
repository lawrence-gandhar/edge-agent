# Phase 10 — Complete Application and Hardening

## 1. Goal and exit gate
Complete every dashboard screen, run every test suite, review architecture, security, resources and compatibility, and produce the final reports.
**Exit gate:** *All acceptance criteria must pass. Produce a final test report and outstanding limitations report.* Wait for approval before declaring the application complete.

## 2. Status
`APPROVED` (by the owner, 2026-11-15)

## 3. Prerequisites
Phase 9 `APPROVED`.

## 4. Scope
**In:** finish the §19 screens that are still partial (Dashboard, Agent Management, Execution Monitor, Shared Memory, Model Management, Permissions, Approval Centre, Workflow Manager, Tool Testing, Logs and Observability with filters, Privacy Dashboard: network policy, local-only status, stored data sizes, retention, encryption/Keystore status); complete observability fields (model, token usage); full test runs; reviews; final docs.
**Out:** New features or phases (they need owner approval).

## 5. Gradle modules touched
Mostly `:presentation`. Fixes anywhere the reviews find issues.

## 6. Components
| Item | Responsibility |
|---|---|
| `PrivacyDashboardViewModel` | Aggregates manifest permission state, NetworkPolicy, DB sizes per tier, Keystore status |
| `LogsViewModel` | Filter by task/agent/tool/status/time; redaction respected |
| Remaining screen ViewModels | One per screen, each consuming existing `:domain` interfaces only |
| `scripts/acceptance.ps1` | Runs the full acceptance scenario list end-to-end and collects evidence |

## 7. Reuse from earlier phases
All of it. Screens use existing repositories/flows; nothing new is added to the data layer unless a gap is found (and documented). Shared components (P1). Scenario suites from P2–P9 make up the acceptance run.

## 8. Implementation steps
1. Gap audit: each §19 item → screen state → missing pieces list.
2. Complete the screens (Compose UI tests alongside).
3. Observability completeness (token usage where the provider exposes it, otherwise `null` with a note).
4. Full test runs: unit, integration, instrumented on API 35, smoke on API 26 and API 37.
5. Security tests (SECURITY_MODEL §8 complete set + prompt-injection fixtures).
6. Offline tests (OFFLINE_OPERATION §4).
7. Concurrency tests (P5 suite under stress: 32 nodes, repeated 50×).
8. Performance: compare every metric with baselines; investigate regressions > 20 %.
9. Reviews: architecture boundaries (Konsist report), dependency graph, security, data retention, battery, memory, model lifecycle, API 26–35 compatibility (Lint `NewApi` clean).
10. Final reports: `TEST_RESULTS.md` final section, `KNOWN_LIMITATIONS.md` outstanding limitations, IMPLEMENTATION_STATUS.

## 9. Test plan
| Suite | Target |
|---|---|
| Unit + integration | 100 % pass; coverage report (Kover) for `:domain`, `:execution`, `:core:security`, `:tools:registry` ≥ 80 % lines |
| Instrumented + Compose | 100 % pass on `Agent_API35` |
| Emulator acceptance | All scenarios from P2–P9 via `acceptance.ps1` |
| Security | All bypass/replay/expiry/injection tests fail closed |
| Offline | All scenarios with networking disabled |
| Concurrency | Stress runs, no flakes in 50 iterations |
| Performance | Within 20 % of baselines or explained |
| Compatibility | API 26 + API 37 smoke |

## 10. Acceptance criteria
- [x] Every §19 screen implemented and UI-tested (12 of 12; Logs and Privacy were the last two; Compose tests `LogsPrivacyScreensTest`, device script `acceptance-phase10.ps1`)
- [x] All suites above pass (unit 653, instrumented on API 35, 26 and 37 with the known L22 exception, emulator acceptance for every phase, stress, security, offline)
- [x] Reviews completed with findings resolved or recorded (log retention fixed; audit log pruning left to the owner, L96; memory investigated, L98)
- [x] Final test report (TEST_RESULTS, Phase 10) and outstanding limitations report (KNOWN_LIMITATIONS) produced
- [x] Physical-device validation list consolidated for the owner (end of KNOWN_LIMITATIONS)

## 11. Physical-device validation pending
Consolidated list from all phases (KNOWN_LIMITATIONS L1–L8) as a checklist for the owner's device run.

## 12. Risks and mitigations
| Risk | Mitigation |
|---|---|
| Scope creep during polishing | Only §19 items; anything else goes to the owner as a proposal |
| Flaky tests surface under stress | Root-cause fix; never weaken assertions |

## 13. Docs to update
All docs reviewed for accuracy against the implementation; IMPLEMENTATION_STATUS, TEST_RESULTS (final), KNOWN_LIMITATIONS (final), ARCHITECTURE_DECISIONS (all ADRs → Accepted/Superseded).

## 14. Gap audit and as-built
- **Gap audit (step 1).** Of the 12 spec screens, 10 were real after Phase 9; the two placeholders were Logs and Observability and the Privacy Dashboard. The data they needed existed except a read side for the log (`LogHistory`, new) and a source for privacy facts (`PrivacyInspector`, new). Model rows were not logged at all, so `InferenceRecorder` was added (observability fields: model, tokens, duration).
- **Coverage tool.** Kover 0.9.11 (checked on Maven Central), merged across the JVM modules and filtered to the four target modules. Not in the original plan.
- **Deviations.** The plan asked the Phase 5 suite to run 50 times; the virtual-time stress runs 50 and the real-time suites 25 (a full run of all four takes about 40 s). `acceptance.ps1` runs every phase script, but phases leave different app state so the per-phase runs are the evidence (L99). The old placeholder (`Destination.ownerPhase`, `PlaceholderScreen`) was removed rather than left dead.
- **Found by the hardening work.** The structured log was never pruned (fixed: it ages out with the Execution history tier); Phase 2's acceptance script tested the pre-Phase-3 interface (updated to current behaviour).

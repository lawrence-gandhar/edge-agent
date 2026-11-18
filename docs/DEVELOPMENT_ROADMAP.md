# Development Roadmap

Development is strictly sequential. Each phase ends at an exit gate and **waits for the owner's explicit approval** before the next starts.

## Phase sequence

```mermaid
flowchart LR
    P0[P0 Architecture] --> P1[P1 Foundation] --> P2[P2 Native toolkit] --> P3[P3 Registry + security]
    P3 --> P4[P4 Data + shared state] --> P5[P5 Engine w/ mock agents] --> P6[P6 Local inference]
    P6 --> P7[P7 Multi-agent AI] --> P8[P8 Workflow, memory, recovery] --> P9[P9 Background + resources] --> P10[P10 Hardening]
```

| Phase | Builds on | Key output | Exit gate (summary) |
|---|---|---|---|
| 0 | — | Docs, environment, minimal app | Minimal app compiles and launches on emulator |
| 1 | 0 | Hilt, nav shell, theme, permissions, capabilities, DataStore, Room base | App installs, launches, navigates on emulator |
| 2 | 1 | Four native tool modules + fakes | All four modules pass automated + emulator tests |
| 3 | 2 | Registry, validation, policy, approvals, audit | No tool executes without passing the security pipeline |
| 4 | 1, 3 | Room entities, SharedStateManager, events | Simulated agents share state without corruption |
| 5 | 3, 4 | Execution engine, ≥ 5 mock agents, scenarios A–E | All scenarios pass tests + dashboard demo |
| 6 | 1, 4 | LLM providers, router, scheduler | ≥ 1 local backend runs inference on the test env |
| 7 | 5, 6, 3 | Supervisor + specialists, ADK/Koog adapters | End-to-end multi-agent workflow with local inference |
| 8 | 5, 7 | Workflows, memory tiers, recovery | Workflow survives process death and recovers safely |
| 9 | 5, 8 | Foreground service, WorkManager, ResourceManager | Compliant background execution + recovery |
| 10 | all | Complete UI, full suites, reports | All acceptance criteria pass; final reports |

## Per-phase plans
[PHASE_00](phases/PHASE_00_ARCHITECTURE.md) · [01](phases/PHASE_01_FOUNDATION.md) · [02](phases/PHASE_02_NATIVE_TOOLKIT.md) · [03](phases/PHASE_03_TOOL_REGISTRY_SECURITY.md) · [04](phases/PHASE_04_DATA_SHARED_STATE.md) · [05](phases/PHASE_05_EXECUTION_ENGINE.md) · [06](phases/PHASE_06_LOCAL_INFERENCE.md) · [07](phases/PHASE_07_MULTI_AGENT_AI.md) · [08](phases/PHASE_08_WORKFLOW_MEMORY_RECOVERY.md) · [09](phases/PHASE_09_BACKGROUND_RESOURCES.md) · [10](phases/PHASE_10_HARDENING.md)

## Phase completion protocol (spec §24)
At the end of every phase, report:
1. What was implemented
2. Files created
3. Files modified
4. Gradle build result
5. Unit test result
6. Integration test result
7. Emulator test result
8. Failed tests
9. Known limitations
10. Security observations
11. Resource observations
12. Outstanding work
13. Physical-device validation requirements

Then update `IMPLEMENTATION_STATUS.md`, `TEST_RESULTS.md` and `KNOWN_LIMITATIONS.md`, set the status to `AWAITING_APPROVAL`, and stop.

## Spec traceability

| Spec § | Topic | Covered in |
|---|---|---|
| 1 | Role | CLAUDE.md |
| 2 | Vision / local-first | README, OFFLINE_OPERATION, ADR-001 |
| 3 | Technology stack | BUILD_AND_DEPLOY, ADR-008 |
| 4 | Architectural principles | ARCHITECTURE |
| 5 | Project structure | ARCHITECTURE §3–4, ADR-006 |
| 6 | Multi-agent system | MULTI_AGENT_DESIGN, PHASE_07 |
| 7 | Parallel execution / chaining / DAG | PARALLEL_EXECUTION, PHASE_05 |
| 8 | Shared state | SHARED_STATE, PHASE_04 |
| 9 | Local inference | LLM_RUNTIME, MODEL_MANAGEMENT, PHASE_06 |
| 10 | Four native tool modules | ACCESSIBILITY_SERVICE, NOTIFICATION_SERVICE, TOOL_REGISTRY §6, PHASE_02 |
| 11 | Tool registry | TOOL_REGISTRY, PHASE_03 |
| 12 | Security and approval | SECURITY_MODEL, APPROVAL_ENGINE, PHASE_03 |
| 13 | Workflow engine | WORKFLOW_ENGINE, PHASE_08 |
| 14 | Memory and persistence | MEMORY_ARCHITECTURE, PHASE_04, PHASE_08 |
| 15 | Device capability manager | ANDROID_PERMISSIONS §4, PHASE_01 |
| 16 | Resource manager | RESOURCE_MANAGEMENT, PHASE_09 |
| 17 | Background execution | RESOURCE_MANAGEMENT §6, TASK_RECOVERY, PHASE_09 |
| 18 | Observability | TESTING §7, PHASE_10 |
| 19 | Compose dashboard | PHASE_01 (shell), PHASE_10 (complete) |
| 20 | Android configuration | ANDROID_PERMISSIONS, BUILD_AND_DEPLOY |
| 21 | Documentation | this folder |
| 22 | Phases and gates | docs/phases/*, this doc |
| 23 | Emulator / hardware validation | TESTING §3–6, KNOWN_LIMITATIONS |
| 24 | Completion protocol | this doc, CLAUDE.md |
| 25 | Engineering rules | CODING_STANDARDS |
| 26 | Initial instructions | PHASE_00 |

## Voice extension (added 2026-11-15, owner request)
| Phase | Title | Plan |
|---|---|---|
| 11 | Voice foundation and decisions | [PHASE_11](phases/PHASE_11_VOICE_FOUNDATION.md) |
| 12 | Voice model assets | [PHASE_12](phases/PHASE_12_VOICE_MODEL_ASSETS.md) |
| 13 | Speech to text, push-to-talk | [PHASE_13](phases/PHASE_13_SPEECH_TO_TEXT.md) |
| 14 | Voice to agents and spoken replies | [PHASE_14](phases/PHASE_14_VOICE_TO_AGENTS_AND_TTS.md) |
| 15 | Hands-free surfaces and lifecycle | [PHASE_15](phases/PHASE_15_HANDS_FREE_SURFACES.md) |
| 16 | Optional wake word and hardening | [PHASE_16](phases/PHASE_16_WAKE_WORD_AND_HARDENING.md) |
Design: [VOICE_ARCHITECTURE](VOICE_ARCHITECTURE.md), [VOICE_MODELS](VOICE_MODELS.md). Decisions: ADR-043 to 045.

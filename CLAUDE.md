# CLAUDE.md — Standing instructions for this repository

## What this project is
A local-first Android multi-agent AI platform. Read [README.md](README.md) and [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) first.

## Phase-gate protocol (non-negotiable)
1. Work **only** on the phase marked `IN_PROGRESS` in [IMPLEMENTATION_STATUS.md](IMPLEMENTATION_STATUS.md).
2. Follow that phase's plan in [docs/phases/](docs/phases/). If the plan is wrong, update the plan doc first, then the code.
3. A phase is done only after: compile → unit → integration → emulator tests → acceptance criteria → docs updated.
4. At the end of a phase, update `IMPLEMENTATION_STATUS.md`, `TEST_RESULTS.md` and `KNOWN_LIMITATIONS.md`, then **STOP**.
5. **Never set a phase to `APPROVED`.** Only the user does that. Never start the next phase without explicit approval.
6. Never weaken or delete a test to get a pass. Fix the root cause.
7. Don't add phases. Don't `git init` or commit unless the user asks.

## Coding rules (full detail in [docs/CODING_STANDARDS.md](docs/CODING_STANDARDS.md))
- **Reuse first.** Before writing a new type, helper, fake or mapper, search `:core:common`, `:domain`, `:core:testing` and earlier-phase modules. Extend what exists.
- **DRY.** One implementation per concept: one argument validator, one `ToolResult` mapper, one `FieldCipher`, one retry/timeout helper, one set of test fakes.
- **One function = one job.** Aim for ≤ 30 lines. A class has one reason to change.
- **Cognitive complexity ≤ 10** per function (detekt-enforced). Nesting depth ≤ 3. Prefer early returns, `when` on sealed types, and small named helpers.
- Structured concurrency only: no `GlobalScope`, inject dispatchers, never block Main.
- Keep Android APIs behind interfaces. Keep AI, tools and framework adapters in separate modules (see the dependency rules in ARCHITECTURE.md).
- Security is deterministic Kotlin. An LLM never approves its own actions.
- Don't invent APIs. Verify library versions and signatures against official docs or sources before use.

## Environment
- Windows 11, PowerShell scripts in `scripts/`, JDK 17, SDK at `%LOCALAPPDATA%\Android\Sdk`. No Android Studio, so everything runs from the CLI.
- AVDs: `Agent_API35` (primary target), `Agent_API26` (minSdk smoke), `Pixel_8_API37` (forward-compat).

## Voice extension (Phases 11 to 16)
The owner added Phases 11 to 16 on 2026-11-15 (on-device voice assistant; plans in `docs/phases/PHASE_11..16`, design in `docs/VOICE_ARCHITECTURE.md`). All rules above apply unchanged. Extra standing rules: enterprise-grade edge AI (offline, no `INTERNET`, no audio at rest), voice never touches approvals (ADR-044), and after each phase STOP and tell the owner to run `/compact` before the next phase.

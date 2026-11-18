# Personal Android Edge AI Operating Platform

A local-first Android application. It interprets natural-language instructions, plans tasks, and runs multiple logical AI agents (in parallel, chained, or as hybrid DAGs) against native Android capabilities. All of this runs **entirely on the device**.

> **Status:** All phases (0 to 10) are approved; the application is complete. Physical-device validation is still pending (see KNOWN_LIMITATIONS.md).
> See [IMPLEMENTATION_STATUS.md](IMPLEMENTATION_STATUS.md).

## Local-first guarantees

| Guarantee | How it is enforced |
|---|---|
| No third-party cloud inference | On the phone: LiteRT-LM and Gemini Nano (AICore). Optionally ("My server", off by default, ADR-050) the person's own Ollama and speech server. No cloud provider and no fallback between the two. |
| No remote database / memory | Room + DataStore only. `allowBackup=false`. |
| No telemetry | No analytics SDKs. Logs are stored locally and viewable in-app. |
| No transmission of agent state | Nothing is sent while "On this phone" is active (the default). The app holds `INTERNET` only for the optional "My server" mode, which asks for agreement and contacts only the address entered (ADR-050). |
| Human control | HIGH/CRITICAL tool calls require explicit, argument-bound, single-use approval. |

## Documentation map

| Area | Documents |
|---|---|
| Overview | [ARCHITECTURE](docs/ARCHITECTURE.md), [DEVELOPMENT_ROADMAP](docs/DEVELOPMENT_ROADMAP.md), [CODING_STANDARDS](docs/CODING_STANDARDS.md) |
| Agents and execution | [MULTI_AGENT_DESIGN](docs/MULTI_AGENT_DESIGN.md), [PARALLEL_EXECUTION](docs/PARALLEL_EXECUTION.md), [SHARED_STATE](docs/SHARED_STATE.md), [WORKFLOW_ENGINE](docs/WORKFLOW_ENGINE.md), [TASK_RECOVERY](docs/TASK_RECOVERY.md) |
| AI runtime | [LLM_RUNTIME](docs/LLM_RUNTIME.md), [MODEL_MANAGEMENT](docs/MODEL_MANAGEMENT.md), [RESOURCE_MANAGEMENT](docs/RESOURCE_MANAGEMENT.md) |
| Tools | [TOOL_REGISTRY](docs/TOOL_REGISTRY.md), [ACCESSIBILITY_SERVICE](docs/ACCESSIBILITY_SERVICE.md), [NOTIFICATION_SERVICE](docs/NOTIFICATION_SERVICE.md) |
| Security and privacy | [SECURITY_MODEL](docs/SECURITY_MODEL.md), [APPROVAL_ENGINE](docs/APPROVAL_ENGINE.md), [MEMORY_ARCHITECTURE](docs/MEMORY_ARCHITECTURE.md), [OFFLINE_OPERATION](docs/OFFLINE_OPERATION.md), [ANDROID_PERMISSIONS](docs/ANDROID_PERMISSIONS.md) |
| Engineering | [TESTING](docs/TESTING.md), [BUILD_AND_DEPLOY](docs/BUILD_AND_DEPLOY.md), [TROUBLESHOOTING](docs/TROUBLESHOOTING.md) |
| Phase plans | [docs/phases/](docs/phases/) — one plan per phase (00–10) |
| Tracking | [IMPLEMENTATION_STATUS](IMPLEMENTATION_STATUS.md), [ARCHITECTURE_DECISIONS](ARCHITECTURE_DECISIONS.md), [TEST_RESULTS](TEST_RESULTS.md), [KNOWN_LIMITATIONS](KNOWN_LIMITATIONS.md) |

## Quick start

```powershell
./scripts/emulator.ps1 -Avd Agent_API35   # boot the target emulator
./scripts/build.ps1                       # assemble debug + static checks
./scripts/install.ps1; ./scripts/launch.ps1   # install.ps1 does not rebuild: build first
./scripts/test.ps1 -Suite unit            # unit | instrumented | all
./scripts/logs.ps1                        # filtered logcat capture
```

The app is for personal use and is sideloaded. It is not distributed through Google Play.

## Native tools (Phase 2)
The four Android modules (accessibility, app actions, notifications, system control) can be tried on the **Tool Testing** screen. Enable the accessibility service and notification access in Settings first; on an emulator `./scripts/grant-test-access.ps1` does it through adb. Sensitive actions always show an approval dialog. See [ANDROID_PERMISSIONS](docs/ANDROID_PERMISSIONS.md) for the Android 15 notification note.

## Security pipeline and approvals (Phase 3)
Every tool call, from the Tool Testing screen now and from agents later, goes through one pipeline: allowed tool, validated arguments, capabilities, risk, policy, then (for HIGH risk) a human decision in the **Approval Centre**, then execution and an audit row. Money and account-security actions are refused outright. Approvals are bound to the exact arguments, expire after two minutes, work once, and are stored encrypted. See [SECURITY_MODEL](docs/SECURITY_MODEL.md), [APPROVAL_ENGINE](docs/APPROVAL_ENGINE.md) and [TOOL_REGISTRY](docs/TOOL_REGISTRY.md).

## Local models (Phase 6)
Import a `.litertlm` model on the **Model Management** screen (or put it in the app's models folder with `scripts/push-model.ps1` on an emulator), load it, and ask it a question. Everything runs on the device, with no network permission. See [LLM_RUNTIME](docs/LLM_RUNTIME.md) and [MODEL_MANAGEMENT](docs/MODEL_MANAGEMENT.md).

## Agents (Phase 7)
Type a request in the **Ask your agents** box on the Dashboard. Common requests ("what is my battery", "turn off the flashlight", "reply to my latest notification saying on my way") are planned with fixed rules and need no model; "summarize my notifications" uses the local model; anything else is planned by the model. Six agents do the work, each with only its own tools, and every action goes through the security pipeline: a reply waits in the **Approval Centre** until you approve it. **Agent Management** switches agents on and off and edits their prompts, tools, concurrency and runtime (native loop, Google ADK or JetBrains Koog). See [MULTI_AGENT_DESIGN](docs/MULTI_AGENT_DESIGN.md).

## Workflows, memory and recovery (Phase 8)
The **Workflow Manager** lists reusable workflows (the built-in Morning Assistant and Recovery Demo, and your own), lets you create or edit one in a form, run it, cancel it and read each step's outcome. A step can ask for your approval before it runs, or run only if an earlier step's result matches. If the app is killed in the middle of a run, the next start picks the run up: steps that finished are not repeated, safe steps run again, and a step that may already have acted (it sent something, for example) is left for you to review and is never run again on its own. **Shared Memory** shows what the app keeps in three tiers (conversation, long-term memory you asked for, execution history), how big each is, lets you delete an item, a tier or everything, and sets how long each tier is kept. See [WORKFLOW_ENGINE](docs/WORKFLOW_ENGINE.md), [TASK_RECOVERY](docs/TASK_RECOVERY.md) and [MEMORY_ARCHITECTURE](docs/MEMORY_ARCHITECTURE.md).

## Background and resources (Phase 9)
While a plan runs, a foreground service (type special use, with a notification and a Stop button) keeps the app alive, and it ends itself when the work ends. How much runs at once follows the phone: heat, battery, battery saver and memory lower the number of agents and model requests, give the model back, and make scheduled work wait; what a person asks for is never slowed by the battery. The Dashboard shows the condition and what it allows. Workers recover a run cut off by a restart (a setting, off by default) and run scheduled workflows without the screen. See [docs/RESOURCE_MANAGEMENT.md](docs/RESOURCE_MANAGEMENT.md) and `scripts/acceptance-phase9.ps1`.

## Hardening (Phase 10)
All 12 screens of the spec are real. The Logs screen shows what agents, tools and models did (filters, model, tokens, duration), and the Privacy Dashboard reads the installed app's real permissions, stored data, retention and key protection, so "local only" is shown, not promised. See TEST_RESULTS.md (the final test report), KNOWN_LIMITATIONS.md (the outstanding limitations and the checklist for a physical-device run) and `scripts/acceptance.ps1`.

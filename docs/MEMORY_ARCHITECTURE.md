# Memory Architecture

**Modules:** `:core:database` (storage), `:execution` (working/shared memory access), `:agents` (usage) · **Phases:** 4 (base tables), 8 (tiers, retention, inspection)

## 1. Memory tiers

| Tier | Lifetime | Storage | Content |
|---|---|---|---|
| Working | One node execution | In memory (`AgentExecutionContext`) | Intermediate values for the current agent turn |
| Shared agent | One plan/workflow run | `shared_state` (scope = Plan/Workflow) | Values exchanged between agents (SHARED_STATE) |
| Conversation | One user session, bounded turns | `conversation_turns` (encrypted) | User requests + supervisor final answers only. Never raw tool output |
| Long-term | Until deleted or retention expiry | `memory_items` (encrypted content, plain tags) | User facts and preferences the user chose to save, plus workflow learnings |
| Execution | Retention period (default 30 days) | `tasks`, `node_runs`, `event_log`, `tool_journal`, `audit_log` | History for the Logs screen and recovery |

## 2. Rules
- **Minimal collection.** Agents write long-term memory only through `MemoryWriter`, which needs an explicit `MemoryIntent` (user said "remember…" or a workflow declares it). There is no silent accumulation.
- **Encryption.** Content columns use `EncryptedString` (ADR-007). Tags, timestamps and IDs stay plain so they can be filtered.
- **Retention.** `RetentionPolicy` per tier (DataStore setting). `RetentionWorker` (WorkManager, daily, idle + charging) deletes expired rows in batches.
- **Inspection and deletion.** The Shared Memory screen lists items per tier with size. You can delete one item, a whole tier or everything. Deletion is a hard delete followed by `VACUUM` when the user chooses "Delete all".
- **Retrieval.** Phase 8 starts with tag and recency retrieval (deterministic). **Vector retrieval is added only if a concrete agent need is shown.** In that case a local embedding model runs through LiteRT, and vectors are stored as BLOBs with brute-force cosine search (record count is small). No external vector DB or embedding API.

## 3. Persisted configuration (spec §14)
Agent configs and prompts (`agent_configs`), workflows (`workflows`), tasks, shared context, artifacts, execution history, approval records. All of these are Room entities with migrations (`exportSchema = true`, schemas committed under `core/database/schemas/`).

## 4. Backup
`android:allowBackup="false"` plus `dataExtractionRules` (API 31+) and `fullBackupContent` (API 23–30) exclude every domain. The encryption key is Keystore-bound and non-exportable, so even an extracted DB would be unreadable.

## 5. Tests
Retention deletes only expired rows, deletion cascades (deleting a task removes its node_runs/events), encrypted round-trip, inspection counts, `MemoryWriter` rejects writes without intent, and migration tests for every schema version.

## 6. Tables that exist after Phase 4 (Room v3)
| Table | Purpose | Encrypted columns | Added in |
|---|---|---|---|
| `log_entries` | Phase 1 diagnostic log | none | 1 |
| `approvals`, `audit_log`, `tool_journal` | Approval requests, audit trail (digests only), idempotency journal | approval payload | 3 |
| `shared_state` | Versioned key/value state per scope (plan, workflow, global) | `value` | 4 |
| `tasks` | Agent tasks with status | `goal` | 4 |
| `artifacts` | Task outputs (cascade-deleted with their task) | `content` | 4 |
| `events` | Ordered domain events, identifiers only | none (ADR-021) | 4 |

Not created yet (L42): `node_runs` (Phase 5), `agent_configs` (Phase 7), `conversation_turns` and `memory_items` (Phase 8). Migrations: 1 to 2 and 2 to 3 are Room auto-migrations, proven by `MigrationTest` against the exported schemas.

## 7. As built (Phase 8)
| Table | Purpose | Encrypted columns | Added in |
|---|---|---|---|
| `workflows` | Saved workflows (the whole definition) | definition | 8 |
| `workflow_runs` | One row per run, with its own copy of the definition | definition | 8 |
| `memory_items` | Long-term memory: content, plain tags, intent, size | content | 8 |
| `conversation_turns` | The request and the supervisor's answer, per session | text | 8 |

`tasks` gained `ownerProcess`; Room is at version 6 (an auto-migration from 5, proven by `MigrationTest`). Node outputs are stored in `artifacts` (one `output` row per task, encrypted, removed with the task).

- **Rules as built:** `MemoryWriter` refuses a write without an intent, with empty or over-long text (2,000 characters), or with bad tags (at most 8, letters, digits and dashes). `MemoryReader` is recent-first or by tag (no vectors, ADR-039). `ConversationRecorder` keeps at most 40 turns per session and 1,000 characters per turn, and records only the request and the supervisor's answer (`RecordingSupervisor`); raw tool output never goes through it.
- **Retention:** `RetentionPolicy` is a pure cutoff from a number of days; the periods are kept with the settings (DataStore): conversation 7 days, long-term until deleted, execution 30 days; zero means "until deleted". `applyRetention` runs at start-up and from the screen. Execution retention removes finished tasks (their outputs cascade), finished runs, old events and old plan-scoped shared state, and never pending, running, interrupted or review tasks.
- **Inspection and deletion:** the Shared Memory screen shows each tier's count and size, lists items (80-character previews), deletes an item, a tier or everything (always after a confirmation), and "Delete everything" ends with `VACUUM`. Remembering something from the screen records the intent "the person asked".
- **Backup:** unchanged (section 4).

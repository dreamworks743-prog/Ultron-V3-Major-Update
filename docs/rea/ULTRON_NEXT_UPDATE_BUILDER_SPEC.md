# ULTRON — Next Update Builder Specification

**Target Codebase:** `/data/user/0/ai.antigem/files/home/projects/ultron-android-v2`  
**Scope Approved:** Implement Blueprint Stage 0–7 core systems into `ultron-android-v2` while preserving minimal Chat UI and gating Developer Studio + Read-Only Source Vault cleanly inside the Drawer; add WorkManager Proactive Scheduler + Activity screen; skip intrusive OS Accessibility/MediaProjection hooks (honestly marked `NOT_IMPLEMENTED` in the truth matrix).

---

## Acceptance Criteria & Engineering Modules

### 1. Database Migration (`v3 -> v4`) — `UltronDatabase`
- Extend `user_memory` (`provenance`, `confidence`, `scope`).
- Add tables:
  - `audit_events`: immutable 4-level governance + parameter hash + policy/execution/verification trace.
  - `task_plans`: persisted Brahma DAG plans (`goal`, `status`, `failure_category`, `verification_summary`, `steps_json`).
  - `proactive_insights`: scheduled/manual proactive observations (`kind`, `title`, `summary`, `recommended_action`, `status`, `source`).
- Add tested `MIGRATION_3_4` in `DatabaseModule` and verify SQL statements in `DatabaseMigrationTest`.

### 2. Brahma-Class Brain (`domain/planner/`, `domain/policy/`, `domain/run/RunExecutor.kt`)
- **4-Level Governance (`GovernanceLevel`)**:
  - `LEVEL_0_READ`: internal intelligence, read-only utilities, search, memory read.
  - `LEVEL_1_OBSERVE`: device snapshot, installed app list, clipboard read, photo/attachment read.
  - `LEVEL_2_ACT`: app launch, URL/web search, settings screen, timer/alarm, clipboard copy, save draft/memory.
  - `LEVEL_3_CONFIRM`: external HTTP fetch, memory deletion/modification requiring confirmation.
- **DAG Planner (`BrahmaPlanEngine`)**:
  - Tracks multi-step execution graphs (`TaskPlan`, `PlanStep` with `dependsOn` dependencies and `PlanStepStatus`).
  - Executes independent read-only tool proposals concurrently inside a round while enforcing dependency/write serialization.
- **Failure Classifier (`FailureClassifier`)**:
  - Maps `UltronError` & tool errors into `TEMPORARY_NETWORK`, `RATE_LIMIT`, `TIMEOUT`, `MISSING_INFO`, `INVALID_ARGUMENTS`, `TOOL_UNAVAILABLE`, `PERMISSION_DENIED`, `CANCELLED`, `VERIFICATION_FAILED`, `INTERNAL_FAILURE` with concrete recovery hints.
- **Action Verification (`ActionVerifier`)**:
  - Independently verifies postconditions after tool calls (e.g., `memory.save` confirmed persisted, `http.fetch` non-empty response status) before recording `VERIFIED` vs `FAILED` into `audit_events` & `task_plans`.
- **Audit Recording**: every tool execution (approved, denied, blocked, executed, verified) writes an `AuditEventEntity`.

### 3. Unified 6-Category Memory (`preference`, `fact`, `project`, `episodic`, `learned_rule`, `conversation`)
- Expand `UserMemoryRepository` / `UserMemory` with `provenance`, `confidence`, `scope`.
- Auto-capture explicit user rules (`"always ..."`, `/rule <instruction>`) and concise `episodic` summaries on verified tool runs.
- Ground `RunExecutor` system context with dedicated sections for **Learned Rules** and **Personal/Project Memory**.
- Build Drawer `MemoryScreen` allowing filtering across categories, adding memories/rules, searching, and 1-tap deletion.

### 4. Truthful Capability Registry & Sanitized Read-Only Source Vault
- Introduce 6 explicit states: `VERIFIED_WORKING`, `PARTIALLY_WORKING`, `IMPLEMENTED_BUT_UNVERIFIED`, `NOT_IMPLEMENTED`, `BLOCKED`, `UNKNOWN`.
- Upgrade `scripts/generate_arch_index.py` to generate redacted, read-only source excerpts + `snapshotHash` (excluding keys, build outputs, local properties) into `ultron_knowledge_index.json`.
- Upgrade `SelfKnowledgeEngine` to evaluate truth states for all core capabilities + planned perception (`NOT_IMPLEMENTED` until Accessibility/MediaProjection is added) and feed truth-grounded self-awareness evidence into chat without fabricating functionality.

### 5. Developer Studio, Activity & Permissions Screens
- **Developer Studio (`DeveloperStudioScreen`)** reachable from Drawer:
  - Tab 1 *Overview*: Build version, `snapshotHash`, 6-state Capability Truth Matrix.
  - Tab 2 *Testing Centre*: Run live self-diagnostics right inside the app, persisting verified snapshots in `technical_memory` (`kind="verification"`) with before/after build comparison (`Verification History`).
  - Tab 3 *Issues & Repair Briefs*: Lists failed runs, crashes, and open issues, with 1-tap **Copy Antigravity Repair Brief** generating a structured Markdown repair prompt.
  - Tab 4 *Source Explorer*: Search & view read-only sanitized source vault entries (`moduleLayer`, `filePath`, `symbols`, `deps`, `excerpt`).
- **Activity (`ActivityScreen`)** reachable from Drawer:
  - Displays `TaskPlans` (step statuses + verification summaries), **Proactive Insights**, quiet-hours toggles, and manual **"Run proactive review"** action backed by `ProactiveReviewWorker`.
- **Permissions (`PermissionsScreen`)** reachable from Drawer:
  - Live Android permission status (`RECORD_AUDIO`, `POST_NOTIFICATIONS`, AntiGem Termux bridge), 4-Level Governance overview, web allowlist summary, and immutable `AuditEvents` log.

### 6. Minimal Premium Home UI & Reactive Emblem
- Upgrade `UltronLogo` into a circular Ultron Emblem reacting smoothly inside Compose to `IDLE`, `LISTENING`, `THINKING`, `EXECUTING`, `SPEAKING`.
- Keep Chat TopBar + Empty Screen clean and ChatGPT-inspired (model picker, fast/deep toggle, clean starter chips, optional live Plan step pill only while executing).
- Organize Drawer cleanly around real functional destinations: Conversations + Search, Memory, Activity & Plans, Permissions & Safety, Developer Studio, Settings.

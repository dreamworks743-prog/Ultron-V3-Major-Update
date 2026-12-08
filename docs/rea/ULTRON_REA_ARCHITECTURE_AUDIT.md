# ULTRON — REA Architecture Audit

**Repository:** `/data/user/0/ai.antigem/files/home/projects/ultron-android-v2` (`com.ultron.assistant`, v2.0.0 / versionCode 2)  
**Baseline Observed (2026-12-08):** 212 main Kotlin files indexed, 25 built-in tools, Room DB v3 (`Exported schema`), 40 JVM unit test suites / 210 passing unit tests (`Fake`/`MockK`/`MockEngine`).

---

## 1. End-to-End Verified Architecture Strengths
1. **Resilient Run Execution (`RunExecutor`)**:
   - Persists user messages and gapless `run_events` before any network call.
   - Enforces token budgets (`ContextBuilder`), retry policy (`RetryPolicy`), idle/first-chunk deadlines (`StreamDeadlines`), cancellation preservation (`MessageState.PARTIAL`), and bounded approvals.
2. **12-Stage Deterministic Tool Governance (`ToolPipeline`)**:
   - Sequential stages: `Parse -> Exists -> Capable -> Granted -> Validate -> Risk -> Approve -> Budget -> Dedupe -> Execute -> Observe -> Verify`.
   - `RiskStage` + `ApproveStage` compute parameter-bound SHA hashes (`ApprovalHash`) so approval for one action never covers altered arguments.
3. **Multi-Provider Gateway & Fast Voice Path**:
   - Local Ollama (`OllamaModelAdapter`) + 6 cloud adapters (`Groq`, `Cerebras`, `OllamaCloud`, `Gemini`, `Nvidia`, `OpenRouter`) with streaming tool calls (`CloudToolBridge`), latency tracking (`VoiceLatencyTracker`), overlapped phrase TTS (`VoiceChunker`), hands-free continuous voice (`ChatViewModel`), and <5ms zero-LLM local fast commands (`JarvisFastCommandRouter`).
4. **Super Intelligence & Build Index Foundation**:
   - `scripts/generate_arch_index.py` compiles build-time architecture metadata into `assets/internal/ultron_knowledge_index.json` indexed in Room (`arch_knowledge`, `capability_registry`, `technical_memory`).
   - `SelfInvestigationGrounder` retrieves live redacted dossiers cleanly when queried without flooding ordinary conversations.

---

## 2. Verified Gaps Against the Ultron Master Blueprint
| ID | Gap | Current Observed Evidence | Target Upgrade |
|---|---|---|---|
| **REA-001** | Sequential tool rounds without explicit DAG Plan persistence | `RunExecutor` loops model rounds sequentially (`while (true)`), without persisting `TaskPlan`/`PlanStep` DAGs or classifying structured failures (`FailureCategory`) or running independent safe read calls concurrently. | Add `domain/planner/` (`BrahmaPlanEngine`, `TaskPlan`, `FailureClassifier`, `ActionVerifier`) + Room `task_plans` table + parallel read-only round execution. |
| **REA-002** | Capability truth states are binary/tri-state only & un-synced | `SuperIntelligenceModels` uses 3 states (`AVAILABLE/LIMITED/UNAVAILABLE`); `ToolRegistry` & LLM system prompt lack a 6-state truth registry (`VERIFIED_WORKING`..`NOT_IMPLEMENTED`). | Add `CapabilityTruthState` (6 states) & `FeatureCapabilityRegistry` synced with live checks and model grounding. |
| **REA-003** | Governance audit lacks standalone immutable ledger & 4-level tags | Approvals and `run_events` exist, but there is no queryable `audit_events` ledger tagged with Blueprint Levels `0..3` (`READ`, `OBSERVE`, `ACT`, `CONFIRM`) & verification status. | Add `audit_events` Room entity, `GovernanceLevel` mapping on tool manifests, and `Permissions & Safety` screen. |
| **REA-004** | Personal memory lacks full 6-category schema provenance & dedicated screen | `user_memory` supports basic categories/importance; no `provenance`, `confidence`, `scope` fields, no automatic `learned_rule`/`episodic` capture, and memory management is tucked inside Settings. | Upgrade `user_memory` in Room v4, support `preference`, `fact`, `project`, `episodic`, `learned_rule` + `conversation`, and add Drawer `Memory` screen. |
| **REA-005** | Source Vault carries symbol metadata only; Developer Studio UI missing | `generate_arch_index.py` strips source excerpts; UI has consumer-only `SuperIntelligenceScreen` + `DiagnosticsScreen` without Testing Centre, Issue Investigation, Repair Brief Generator, Verification History, or read-only Source Explorer. | Add sanitized build-time read-only `sourceVault` with snapshot hash + dedicated Drawer `Developer Studio` screen. |
| **REA-006** | No Proactive Intelligence Scheduler or Activity Hub | Only `ModelSyncScheduler` uses `WorkManager`. No battery-aware quiet-hours periodic review or Activity view. | Add `ProactiveReviewWorker`, `ProactiveScheduler` (quiet hours + battery-not-low), `proactive_insights` table, and Drawer `Activity` screen. |
| **REA-007** | Home screen & Drawer lack reactive state Emblem & Blueprint navigation | `UltronLogo` is a static rounded `U`; Drawer has only `Super Intelligence` and `Settings`. | Upgrade `UltronLogo` to state-reactive circular Emblem (`IDLE/LISTENING/THINKING/EXECUTING/SPEAKING`), refine minimal ChatGPT-style empty state, and expose working Drawer routes. |

---

## 3. Architectural Preservation Rules
- Keep `com.ultron.assistant` package structure, Hilt DI, offline-first Room persistence (with non-destructive migrations + migration tests), and warm paper/slate Material 3 theme (`#F5F4EF` / `#FAF9F5` / `#1F1E1B` / `#35537A`).
- Keep the 12-stage `ToolPipeline` intact; wrap governance audit & postcondition reflection cleanly around/after execution.
- Keep normal Chat UI serene and non-technical; restrict raw symbols, source excerpts, and repair briefs to **Developer Studio**.

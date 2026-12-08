# ULTRON v2.1 — Next Roadmap

**Ordering principle:** dependency → benefit → risk → effort. No advanced feature is started until the trust-update batches pass their acceptance tests on a real device/emulator.

---

## Phase 0 — Ship the trust update (v2.1)

Complete and validate the changes already made in source (see `ULTRON_V2_1_IMPLEMENTATION_REPORT.md`):

- **Batch 1** Approval + cancellation safety (exact-hash single-use, `CANCELLED` distinct).
- **Batch 2** Goal verification + honest history (plan outcome aggregation, honest episodic memory).
- **Batch 3** Network boundary (streaming byte cap, SSRF guard; redirect-hop validation follow-up).
- **Batch 4** Provider/capability truth (defaults to unverified).
- **Batch 5** Source-vault integrity (full hash, fail-closed secret scan, no static improvements).
- **Batch 6** Memory integrity (scope-aware DAO/repository).
- **Batch 7** Build/release gates (fail-closed signing, blocking lint, instrumentation CI).

**Exit criteria:** `testDebugUnitTest` passes, `lintDebug` blocks, `assembleDebug` succeeds, Verification Matrix green on emulator/device.

---

## Phase 1 — Harden what exists (v2.1.x follow-ups)

| Item | Why | Dependency | Effort |
|---|---|---|---|
| Dedicated non-redirecting `SafeHttpClient` for public fetch | Close redirect-hop SSRF gap | Batch 3 network work | Medium |
| Fail-closed release signing (no debug-key fallback) | Prevent debug-signed "release" | Batch 7 / CI | Low |
| Blocking lint + lint job in CI | Code-quality gate | Batch 7 | Low |
| Instrumentation test workflow on emulator | Device-level confidence | Batch 7 + emulator | Medium |
| `checkedAt` vs `lastVerifiedAt` split in SelfKnowledge | Honest verification timestamps | Data-model change | Medium |
| Live provider capability probes (bounded, no paid calls in CI) | `verified = false → tested` only by evidence | Batch 4 follow-up | Medium |
| Source-vault output under `build/generated/`, fail-closed generation | Never package stale JSON | Batch 5 / Gradle | Low |

---

## Phase 2 — Deterministic fast path (after trust update)

**5.1 Quick Intent Router** — a deterministic local classifier for clear, low-risk actions (time, calculator, simple device status) that avoids a model call for trivial commands. Same capability/permission policy as the agent path. Logs route/reason.

- Depends on: Phase 0 trust update (approval/policy must apply to the fast path too).
- Risk: Low (read-only, bounded actions).
- Do not: give it shell access or broad permissions.

---

## Phase 3 — Real goal planner and resumable runs

**5.2 Brahma DAG planner** — typed `PlanNode` with `dependsOn[]`, preconditions, expected outputs, topological validation, cycle detection, bounded parallel read-only waves, serialized mutations, global budgets (tokens/time/network/tool calls), checkpoints, safe resume, pause/cancel/needs-user-input, independent completion verifier.

- Depends on: Phase 0 (verifier/postconditions must be solid first).
- Risk: Medium — a planner that can loop or exceed budget is a reliability hazard. Add budgets and a hard stop.
- Do not: let a long-running goal loop indefinitely.

---

## Phase 4 — Memory quality (measured stages)

**5.3 Hybrid retrieval** — only after scope correctness is proven:
1. Lexical scoring + recency/importance/confidence + scope filters.
2. Golden retrieval evaluation set.
3. Local embeddings / sqlite-vec **only** if a benchmark proves benefit on the target device (RAM, storage, latency, privacy).

- Depends on: Phase 0 Batch 6 (memory scope).
- Do not: install large embedding models or a knowledge graph just to look advanced.

---

## Phase 5 — Voice progression

**5.4 True voice assistant** — harden push-to-talk / continuous turn loop first (audio focus, mic/TTS arbitration, duplicate partials, interruption, errors). Then evaluate optional offline ASR/TTS (Sherpa-ONNX / Piper / Kokoro-class) with licence, ABI, APK size, RAM, latency and language-quality review.

- Full-duplex barge-in **only** with measured echo cancellation and device tests.
- Optional wake word **only** as explicit opt-in, visibly running, with pause/stop control, foreground disclosure and battery tests. No invisible always-on mic.

- Depends on: Phase 0 + device access for audio tests.

---

## Phase 6 — Perception and controlled phone operation

**5.5 Screen understanding** — user-initiated foreground sessions only: MediaProjection with per-session consent and visible active-capture status + immediate stop. Accessibility tree only after the user explicitly enables the service. Observe → interpret → plan → show action/target → get required approval → act → re-observe → verify.

- Never claim all apps/protected screens are controllable. No stealth capture, no OTP/password harvesting, no hidden background interaction.

---

## Phase 7 — Optional local reasoning

**5.6 Local-first privacy** — keep the current local Ollama/AntiGem route. Evaluate Android-native local inference (LiteRT-LM / Gemma-class) **only after** checking actual device RAM, ABI, thermal, storage and battery. Present download size and performance trade-offs. A genuine local-only mode that never silently switches to cloud.

---

## Phase 8 — Specialist subagents and skills

**5.7** Bounded researcher/planner/reviewer subagents; declarative versioned skills with approval; shared task budget; one shared tool audit trail. Subagents get no broader permissions than the parent task. No arbitrary generated code, raw shell or unrestricted plugins.

---

## Phase 9 — Proactive personal workflows

**5.8** Build on WorkManager/quiet-hours: user-defined recurring tasks, follow-ups, due-time reminders, opt-in project reviews. Start from explicit schedules/events, not perpetual polling. Honour battery/network budgets and quiet hours. Side-effect actions still require approval.

---

## Phase 10 — Rich outputs and connectors

**5.9** Connector registry with per-connector permissions (web search, files, calendar, maps, email, media, MCP). Each needs manifest, auth scope, data retention, output provenance, timeout, cancellation, rate budget, approval policy. Web research stays untrusted and cited.

**5.10 Developer Studio** — accurate source-snapshot manifest, real DiagnosticProbe registry, test history with evidence/run ID, issue reproduction with confidence, build comparison. Boundary preserved: Ultron diagnoses and drafts; Antigravity modifies source and builds; owner installs and reviews. No Antigravity↔Ultron bridge, local server, daemon or background sync.

---

## What we deliberately do NOT do (per the Antigravity prompt)

- No merge with JARVIS/Myraa or any other project.
- No arbitrary shell or raw command execution exposed to the model.
- No "full auto" approvals for communications, purchases or deletion.
- No hidden screen capture, invisible always-on microphone, or wake word without visible control.
- No huge bundled models without device RAM/thermal/storage checks.
- No vector DB or knowledge graph before memory scope is proven.
- No feature count or README claim used as proof of operation.
- No dummy counts, fake conversations, fake verified improvements or simulated test success in a real build.

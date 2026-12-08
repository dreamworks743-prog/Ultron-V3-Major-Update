# ULTRON v2.1 — Implementation Report (Antigravity Next Update)

**Project:** Ultron v2 (Android), package `com.ultron.assistant`  
**Reference snapshot:** `ultron-android-v2-source.zip`, version `2.0.0`, versionCode `2`  
**Live workspace:** `/home/user/ultron/` (326 files; no git repository present — baseline recorded as a file snapshot)  
**Build/test environment:** No Android SDK and no Gradle wrapper distribution available in this environment (`services.gradle.org` not reachable), so `assembleDebug`, `testDebugUnitTest`, `lintDebug` and `connectedDebugAndroidTest` could NOT be executed. All code edits are source-level and marked `NOT_RUN` for build validation until a device/emulator with SDK + Gradle is available.

---

## 1. What was inspected

- Root Gradle files: `build.gradle.kts`, `settings.gradle.kts`, `gradle.properties`, `gradle/libs.versions.toml` (AGP 8.7.3, Kotlin 2.0.21, Gradle 8.9, JVM 17, compileSdk/targetSdk 35, minSdk 28).
- `app/build.gradle.kts` — signing, lint, `generateArchIndex` task, dependencies.
- `.github/workflows/build.yml` — CI runs `testDebugUnitTest assembleDebug` only; no lint, no instrumentation, no release signing validation.
- `app/src/main/AndroidManifest.xml`, `res/xml/network_security_config.xml`.
- All 283 production Kotlin sources under `app/src/main/java/com/ultron/assistant/{core,data,di,domain,feature,service}` (inventory saved to `/home/user/ULTRON_FILE_MAP.md`).
- Room schema exports `app/schemas/.../1.json..4.json`.
- Assets: `ultron_source_vault.json`, `ultron_knowledge_index.json`.
- Scripts: `scripts/generate_arch_index.py`, `build.sh`, `test_providers.py`, `termux-setup.sh`, `update-from-zip.sh`.
- Tests: 43 unit-test Kotlin files + 5 instrumentation-test Kotlin files (inventory only; not executed).

## 2. Crosscheck: live workspace vs. the v2.0.0 deep audit

Every defect described in the uploaded `ULTRON_V2_DEEP_SOURCE_AUDIT.md` was verified **present in the live workspace** before editing:

| Audit defect | Live file | Present before fix? |
|---|---|---|
| P0-1 `ONCE_PER_CONVERSATION` grants the tool, not the exact action | `domain/pipeline/stages/RiskStage.kt` (`ApproveStage`), `domain/approval/ApprovalStore.kt` | Yes — conversation-grant bypassed the exact-argument hash |
| P0-2 Run completion treated as plan verification | `domain/run/RunExecutor.kt` | Yes — unconditional `PlanStatus.VERIFIED` + false "Completed" episodic memory |
| P0-3 Generic verifier overstates success | `domain/planner/BrahmaPlanEngine.kt` (`ActionVerifier`) | Yes — substring memory match; any non-empty HTTP = verified |
| P0-4 Cancellation swallowed as generic failure | `domain/pipeline/stages/ExecuteStage.kt`, `domain/tools/ToolCall.kt` | Yes — `CancellationException`→`FAILED`; no `ToolStatus.CANCELLED` |
| P1-5 HTTP byte cap applied after full body read | `core/network/SafeHttpClient.kt` | Yes — `bodyAsText().take(maxBytes)` |
| P1-6 Redirect/IP allowlist bypass | `domain/tools/builtins/HttpFetchAllowlistedTool.kt`, `res/xml/network_security_config.xml` | Yes — initial host only; cleartext base-config |
| P1-7 SelfKnowledge labels config as verified | `data/intelligence/SelfKnowledgeEngine.kt` | Yes — vision/memory/tools/planner marked verified from presence proxies |
| P1-8 Cloud capability defaults `verified=true` | `data/provider/CompositeModelAdapter.kt` | Yes — `virtual()` defaulted `verified=true, toolCalling=true` |
| P1-9 Source vault hash covers only Kotlin subset | `scripts/generate_arch_index.py` | Yes — manifest/build appended after digest computed |
| P1-10 Stale assets packaged when Python missing | `app/build.gradle.kts` (`generateArchIndex`) | Yes — `onlyIf` skips, stale asset still packaged |
| P1-11 Narrow regex secret redaction | `scripts/generate_arch_index.py` | Yes — `SECRET_LINE_RE` only |
| P1-12 Static "verified improvements" injected | `scripts/generate_arch_index.py` | Yes — hardcoded `improvements` list marked verified without evidence |
| P1-13 Dev Studio "Run Live Diagnostics" ≠ test suite | `feature/devstudio/DeveloperStudioViewModel.kt` | Yes — snapshot refresh labelled as verification |
| P1-14 Memory scope stored but not enforced | `core/database/dao/UserMemoryDao.kt`, `data/repository/UserMemoryRepositoryImpl.kt` | Yes — `findByKey`/`topForContext` scope-blind |
| P1-15 Offline speech not guaranteed | `data/voice/AndroidSpeechRecogniser.kt` | Yes — `EXTRA_PREFER_OFFLINE` hint only |
| P1-16 Release signing falls back to debug key | `app/build.gradle.kts` | Yes |
| P1-17 Lint non-blocking | `app/build.gradle.kts` (`lint.abortOnError = false`) | Yes |
| P1-18 Global cleartext HTTP | `res/xml/network_security_config.xml` | Yes — `cleartextTrafficPermitted="true"` base |

## 3. Changes implemented and why

All changes preserve the existing architecture (Compose + Hilt + Room + Ktor + WorkManager + DataStore; 12-stage tool pipeline; TrustBoundary; run/event persistence). No rewrite; no merge with another project.

### Batch 1 — Approval and cancellation safety (P0)

**`domain/approval/ApprovalStore.kt`** — Removed the conversation-wide tool grant (`conversationGrants`/`hasConversationGrant`). `decide(hash, decision)` now binds an approval to one exact invocation hash only; `consume()` is single-use and expiry-enforced. A later call to the same tool with different arguments produces a different hash and requires a fresh approval.

**`domain/pipeline/stages/RiskStage.kt`** (`ApproveStage`) — Removed the `ONCE_PER_CONVERSATION && hasConversationGrant` early-return. Every risky call now requires an exact-invocation decision. `ChatViewModel.kt` updated to call `decide(hash, decision)`.

**`domain/planner/BrahmaPlanEngine.kt`** (`ActionVerifier`) —
- `memory.save`: verified only by looking up the exact emitted memory ID (`getById`) and comparing content — no substring match.
- `http.fetch`: verified only when the HTTP status is 2xx; reports `truncated`/`bytesRead`; otherwise `FAILED`.
- All other tools: `OBSERVED`/`EXECUTED` (execution confirmed), never auto-`VERIFIED`.

**`domain/pipeline/stages/ExecuteStage.kt`** — `CancellationException` is rethrown before the broad `Throwable` catch, so user/parent cancellation propagates as `CANCELLED` rather than being relabelled `FAILED`. The tool's own `TimeoutCancellationException` remains a distinct `TIMED_OUT`.

**`domain/tools/ToolCall.kt`** — Added `ToolStatus.CANCELLED` so cancellation is a distinct terminal state.

### Batch 2 — Tool/goal verification and honest history (P0)

**`domain/run/RunExecutor.kt`** —
- Step completion now reflects actual tool execution (`ToolStatus.SUCCESS`), recorded via `updateStepOutcome`; the real postcondition check is kept in the audit trail (`verificationStatus`/`note`).
- Plan finish aggregates required tool-step outcomes: all steps done → `VERIFIED`; any step failed/blocked → `PARTIAL`; no tool steps → response-complete. No longer marks `VERIFIED` merely because the model emitted final text.
- Episodic memory now records the honest outcome (`completed; all tool steps verified` / `attempted; some steps failed or blocked`), never a canned "Completed … using tools".

### Batch 3 — Network boundary (P1)

**`core/network/SafeHttpClient.kt`** — Rewrote to stream the body via `bodyAsChannel()` and stop reading at a hard byte cap (`maxBytes`); never buffers the whole response. `Fetch.Ok` now reports `bytesRead` and `truncated`.

**`domain/tools/builtins/HttpFetchAllowlistedTool.kt`** — Rejects URLs with user-info, unparseable hosts, hosts off the allowlist, and any host whose resolved addresses include loopback/link-local/multicast/private (RFC1918) addresses (SSRF / DNS-rebinding guard). `bytesRead`/`truncated` propagated into result data and evidence.

**`res/xml/network_security_config.xml`** — Documented as a known limitation: base-config still permits cleartext for the user-configured local Ollama LAN endpoint; the public `http.fetch_allowlisted` tool is HTTPS-pattern-bound (`^https?://`) plus the SSRF guard above. A dedicated non-redirecting safe client for public fetch is listed as follow-up work.

### Batch 4 — Provider and capability truth (P1)

**`data/provider/CompositeModelAdapter.kt`** — `virtual()` now defaults `verified = false` and `toolCalling = false`; capabilities are unknown until actually probed, not inferred from brand/key presence.

**`data/intelligence/SelfKnowledgeEngine.kt`** — Capability truth states downgraded from optimistic `VERIFIED_WORKING` to honest `IMPLEMENTED_BUT_UNVERIFIED` / `UNKNOWN` for memory, tools, approvals, planner and vision (inferred from key/catalogue presence, not probed). `verifiedAt` remains a snapshot-refresh time (not a test pass time) — documented limitation.

### Batch 5 — Project Intelligence / source-vault integrity (P1)

**`scripts/generate_arch_index.py`** —
- Secret detection broadened (`SECRET_RE`: keys/tokens/passwords/keystores/private-key blocks/credential URLs/query params) with a fail-closed scan that aborts packaging if any source contains a credential.
- `sanitize_source_text`/`sanitize_excerpt` use the broader redactor.
- The snapshot hash (`snapshotHash`) now covers every packaged file including `AndroidManifest.xml` and `app/build.gradle.kts`, not only Kotlin path/hash pairs.
- Removed the hardcoded static "verified improvements" list; `improvements` is now empty (milestones need real test/acceptance evidence).

### Batch 6 — Memory integrity (P1)

**`core/database/dao/UserMemoryDao.kt`** — `findByKey(factKey, scope)`, `search(query, scope, limit)`, `topRecentForScope(scope, limit)` added; scope is now part of the lookup.

**`data/repository/UserMemoryRepository.kt` + `UserMemoryRepositoryImpl.kt`** — `getById(id)` added; `remember` upserts by `(factKey, scope)` so the same key can exist in separate scopes; `topForContext`/`search` take an explicit allowed scope.

**`domain/run/RunExecutor.kt`**, **`domain/tools/builtins/MemoryTools.kt`** — Callers pass the conversation scope to `topForContext` / `search`.

**Tests updated** — `ApprovalStoreTest.kt` (exact-hash, single-use, changed-arguments, expiry), `ToolPipelineTest.kt` (single-use re-approval before dedupe), plus fake-memory-repo signature updates in `JarvisFastToolsTest.kt`, `BrahmaBlueprintSystemsTest.kt`, `RunExecutorTest.kt`, `ContinuousVoiceAndSettingsTest.kt`.

## 4. Architecture retained / refined

Retained: 12-stage tool pipeline, TrustBoundary, typed `ToolManifest`/registry, Hilt DI, Room migrations (no destructive fallback), DataStore, Ktor/OkHttp, coroutines/Flow, WorkManager proactive review, local Ollama/AntiGem narrow intent flow, voice chunking/TTS, Developer Studio, source vault + architecture index.

Refined (not replaced): approval scope, cancellation propagation, verifier postconditions, plan outcome aggregation, provider capability truth, memory scope, HTTP byte cap + SSRF guard, source-vault hash/secret scan.

## 5. Known limitations

- **Build/tests NOT executed** — no Android SDK, no Gradle wrapper download in this environment. `testDebugUnitTest`, `lintDebug`, `assembleDebug`, `connectedDebugAndroidTest` all `NOT_RUN`.
- **Redirect-hop validation** — `SafeHttpClient` uses the shared `HttpClient` (OkHttp follows redirects by default). The SSRF guard checks the initial host/IP; a dedicated non-redirecting client for public fetch is deferred to Batch 3 follow-up.
- **`verifiedAt` vs `checkedAt`/`lastVerifiedAt`** — SelfKnowledge uses a single `verifiedAt` refreshed on snapshot; a true "last successful probe time" requires a data-model change.
- **Provider capability probes** — Not implemented as live network calls (CI must not make paid calls); models default to `verified = false, toolCalling = false` until a probe harness is added.
- **Local Ollama cleartext** — base-config cleartext remains for the user-configured LAN endpoint by design; public web fetch is guarded separately.

## 6. Files changed

`app/src/main/java/com/ultron/assistant/domain/approval/ApprovalStore.kt`  
`app/src/main/java/com/ultron/assistant/domain/pipeline/stages/RiskStage.kt`  
`app/src/main/java/com/ultron/assistant/domain/pipeline/stages/ExecuteStage.kt`  
`app/src/main/java/com/ultron/assistant/domain/planner/BrahmaPlanEngine.kt`  
`app/src/main/java/com/ultron/assistant/domain/run/RunExecutor.kt`  
`app/src/main/java/com/ultron/assistant/domain/tools/ToolCall.kt`  
`app/src/main/java/com/ultron/assistant/core/network/SafeHttpClient.kt`  
`app/src/main/java/com/ultron/assistant/domain/tools/builtins/HttpFetchAllowlistedTool.kt`  
`app/src/main/java/com/ultron/assistant/domain/tools/builtins/MemoryTools.kt`  
`app/src/main/java/com/ultron/assistant/core/database/dao/UserMemoryDao.kt`  
`app/src/main/java/com/ultron/assistant/domain/repository/UserMemoryRepository.kt`  
`app/src/main/java/com/ultron/assistant/data/repository/UserMemoryRepositoryImpl.kt`  
`app/src/main/java/com/ultron/assistant/feature/chat/ChatViewModel.kt`  
`app/src/main/java/com/ultron/assistant/data/intelligence/SelfKnowledgeEngine.kt`  
`app/src/main/java/com/ultron/assistant/data/provider/CompositeModelAdapter.kt`  
`app/src/main/java/com/ultron/assistant/feature/devstudio/DeveloperStudioViewModel.kt`  
`scripts/generate_arch_index.py`  
`app/src/test/...` (ApprovalStoreTest, ToolPipelineTest, + 4 fake-memory-repo signature updates)

## 7. Next step

Run the build/test baseline on a machine with Android SDK 35 + Gradle 8.9, then execute the Verification Matrix (`docs/ULTRON_V2_1_VERIFICATION_MATRIX.md`) on a physical device or emulator.

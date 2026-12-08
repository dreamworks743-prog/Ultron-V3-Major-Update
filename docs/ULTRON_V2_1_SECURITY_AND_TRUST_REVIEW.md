# ULTRON v2.1 — Security and Trust Review

**Project:** Ultron v2 (Android), package `com.ultron.assistant`, version `2.0.0` → v2.1 trust update  
**Review basis:** Source-level review of the live workspace (`/home/user/ultron/`) against the v2.0.0 deep audit. No device/penetration test performed (no Android SDK, no device/emulator in this environment).

---

## 1. Approvals and tool governance

### Before (v2.0.0 defects)
- `ApprovalStore` kept `conversationId -> Set<toolId>` grants. `ApproveStage` bypassed the exact-argument hash when a tool was already approved "once per conversation" — so a later call to the same tool with different arguments (different app, URL, recipient, content) inherited the broad grant.
- `ApprovalHash` existed (tool ID/version + canonical args) but was bypassed by the conversation grant.
- `consume()` was single-use, but the grant path never used it.

### After (v2.1)
- Removed `conversationGrants` and `hasConversationGrant` entirely.
- `decide(hash, decision)` binds an approval to one exact invocation: call ID, tool ID/version, canonical argument hash, conversation/run identity, TTL, and a single-use decision.
- `consume()` remains single-use and expiry-enforced; an unanswered approval counts as denial.
- A remembered grant, if ever reintroduced, must be a separate user-configured scope with explicit target/domain/operation subset, expiry and revocation UI — not a blanket tool grant.

### Verification needed (NOT_RUN)
- Approve App A → launch App B in same conversation must re-prompt.
- Change message/recipient/content must invalidate prior approval.

---

## 2. Permissions

Declared in `AndroidManifest.xml`: `INTERNET`, `ACCESS_NETWORK_STATE`, `RECORD_AUDIO`, `com.android.alarm.permission.SET_ALARM`, `ai.antigem.permission.RUN_COMMAND`, `POST_NOTIFICATIONS`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_DATA_SYNC`. Package queries for `ai.antigem`, speech recognition, TTS and launcher intents.

- `allowBackup="false"`; data extraction/backup rules present.
- Hilt WorkManager initializer removed (manual control).
- Notification permission is runtime-requested on API 33+; foreground service used only while a run is active.

### Trust caveat
Notification permission being granted does **not** prove the approval pipeline enforces policy (SelfKnowledge previously conflated these). SelfKnowledge now reports approvals as `IMPLEMENTED_BUT_UNVERIFIED` unless probed.

---

## 3. Network policy

### Base config
`res/xml/network_security_config.xml` still sets `cleartextTrafficPermitted="true"` in base-config to accommodate the user-configured local Ollama LAN endpoint. This is a documented trade-off: any `http://` target the app is pointed at is unencrypted on the LAN.

### Public fetch tool (`http.fetch_allowlisted`)
- Input schema constrains URL to `^https?://`.
- Host must be on the user-configured allowlist.
- User-info (`user:pass@host`) rejected; unparseable hosts rejected.
- SSRF guard: resolved addresses are checked — loopback, any-local, link-local, multicast and RFC1918 private IPv4 (10/8, 172.16–31/12, 192.168/16) are rejected, providing defence against DNS rebinding.
- Hard streaming byte cap (`MAX_BYTES = 200_000`); never buffers the whole body; reports `bytesRead` and `truncated`.

### Remaining gap (NOT_RUN)
- The shared `HttpClient` (OkHttp) follows redirects by default, so redirect-hop validation is not yet enforced for the public fetch tool. A dedicated non-redirecting `SafeHttpClient` instance (or engine config `followRedirects(false)`) is deferred follow-up work.
- HTTPS remains mandatory for cloud/public connectors; local Ollama is a separate connector policy.

---

## 4. Secrets and source vault

### Before
- `SECRET_LINE_RE` matched only a narrow `key = "value"` pattern.
- Static "verified improvements" injected into every build without evidence.
- Snapshot hash covered only Kotlin path/hash pairs; `AndroidManifest.xml` and `app/build.gradle.kts` appended after the digest.

### After
- `SECRET_RE` broadened: API keys, tokens, passwords, passwd, keystore, private keys, client secrets, OAuth/refresh tokens, credential-bearing URLs (`user:pass@host`), query-string credentials, and PEM private-key blocks.
- `sanitize_source_text` / `sanitize_excerpt` redact the broader set.
- Fail-closed scan: `generate_arch_index.py` aborts packaging (`RuntimeError`) if any source file or the manifest/build files contain a secret pattern.
- Snapshot hash now covers **every** packaged file (Kotlin + manifest + build.gradle.kts).
- No static verified improvements; `improvements` is empty — milestones need real test/acceptance evidence.

### Trust caveat
The packaged source vault is readable from the APK; it is a **self-inspection snapshot, not a secret store**. Never package `local.properties`, `.env`, keystores, API keys or local credentials.

---

## 5. Provider and capability truth

- Provider API-key presence is **not** reported as `reachable` / `READY`.
- `virtual()` model defaults changed to `verified = false`, `toolCalling = false`; capability is unknown until actually probed.
- SelfKnowledge truth states downgraded to `IMPLEMENTED_BUT_UNVERIFIED` / `UNKNOWN` for memory, tools, approvals, planner and vision where they were previously inferred from key/catalogue presence.
- A model's verified capability does not bleed to another model; capability is stored per model ID with evidence.

### Verification needed (NOT_RUN)
- Invalid key → `CONFIGURED` but not reachable; probe fails.
- Per-model tool/vision support verified only by a bounded capability probe (CI must not make paid calls).

---

## 6. Memory

- `scope` field existed but was not enforced in retrieval or upsert (`findByKey`, `topForContext` were scope-blind).
- Now: `findByKey(factKey, scope)`, `search(query, scope, limit)`, `topRecentForScope(scope, limit)`; `remember` upserts by `(factKey, scope)`; same key can exist in separate scopes; retrieval takes an explicit allowed-scope set.
- Cross-conversation isolation and same-key multi-scope tests added.

---

## 7. Cancellation and outcome truth

- `ExecuteStage` rethrows `CancellationException` before the broad `Throwable` catch; user/parent cancellation propagates as `CANCELLED`, distinct from the tool's own `TIMED_OUT`.
- `ToolStatus.CANCELLED` added as a terminal state.
- Plan completion aggregates required tool-step outcomes; a completed model response is **not** proof the goal succeeded. Episodic memory records the honest outcome, never a canned "Completed".

---

## 8. Developer Studio

- "Run Live Diagnostics" now records a **capability snapshot**, explicitly labelled "a snapshot, not a test suite" in the notice and the recorded evidence.
- It refreshes `SelfKnowledge` and audit stats; it does **not** execute the Gradle/Compose/instrumentation test suite.

---

## 9. Build and release

### Gaps remaining (source-level; NOT_RUN)
- Release signing still falls back to the debug key when `ULTRON_KEYSTORE` is unset → production release must fail closed (fix deferred).
- Lint `abortOnError = false`, `checkReleaseBuilds = false` → lint does not block CI (fix deferred).
- CI runs only `testDebugUnitTest assembleDebug`; no lint, no instrumentation, no release-signing validation job.

---

## 10. Residual threats (honest)

| Threat | Residual risk | Mitigation status |
|---|---|---|
| Broad approval granting a later different action | Fixed — exact-hash single-use | Implemented, NOT_RUN on device |
| Cancellation relabelled as generic failure | Fixed — `CANCELLED` distinct | Implemented, NOT_RUN on device |
| HTTP fetch SSRF / redirect to private IP | Partial — initial-host guard; redirect-hop validation deferred | Initial guard implemented; redirect follow-up open |
| Full response buffered before truncation | Fixed — streaming byte cap | Implemented, NOT_RUN on device |
| Provider/model overclaiming | Fixed — defaults to unverified | Implemented; probe harness open |
| Memory leaking across scopes | Fixed — scope-aware DAO/repository | Implemented, NOT_RUN on device |
| Stale/secret-bearing source vault packaged | Fixed — fail-closed scan + full hash | Implemented, NOT_RUN (needs Python/Gradle) |
| Debug-signed "release" shipped | Open — fallback to debug key remains | Deferred (build config) |
| Lint not a gate | Open — `abortOnError = false` | Deferred (build config) |

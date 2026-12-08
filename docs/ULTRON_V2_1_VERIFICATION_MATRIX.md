# ULTRON v2.1 — Verification Matrix

**Status key:** `PASS` | `FAIL` | `BLOCKED` | `NOT_RUN` | `UNKNOWN`  
**Environment note:** This environment has no Android SDK and no Gradle wrapper distribution (`services.gradle.org` unreachable), so all Gradle/build/device results are `NOT_RUN`. They must be executed on a machine with JDK 17, Android SDK 35, Gradle 8.9 and a physical device or emulator.

---

## Build / CI (Batch 7)

| # | Test / procedure | Command | Expected | Status | Evidence |
|---|---|---|---|---|---|
| B1 | Unit tests pass | `gradle --no-daemon testDebugUnitTest` | All green; no test failure ships an APK | NOT_RUN | Requires SDK + Gradle |
| B2 | Lint blocks the build | `gradle --no-daemon lintDebug` | `abortOnError` must fail on lint errors | NOT_RUN | `lint.abortOnError` currently `false` in source (fix pending) |
| B3 | Debug APK assembles | `gradle --no-daemon assembleDebug` | `app-debug.apk` produced | NOT_RUN | Requires SDK + Gradle |
| B4 | Instrumented tests | `connectedDebugAndroidTest` | Runs on emulator/device | NOT_RUN | No emulator/device attached |
| B5 | Release signing fails closed | `assembleRelease` with no `ULTRON_KEYSTORE` | Task fails; no debug-key-signed "release" | NOT_RUN | Source still falls back to debug key (fix pending) |
| B6 | Secret scan + source-vault validation | `scripts/generate_arch_index.py` with a secret fixture | Packaging aborted | NOT_RUN | Requires Python + Gradle task wiring |
| B7 | Stale asset impossible | `generateArchIndex` with Python missing | Build fails or marks snapshot missing; never packages stale JSON | NOT_RUN | `onlyIf` skip still present (fix pending) |

---

## Approval (P0)

| # | Test | Expected | Status | Evidence |
|---|---|---|---|---|
| AP1 | Approve `apps.launch` for App A; launch App B in same conversation → second target pauses for approval | App B re-prompts | NOT_RUN | — |
| AP2 | Approve URL A; URL B not auto-approved | URL B re-prompts | NOT_RUN | — |
| AP3 | Changed message/recipient/content invalidates prior approval | New hash → new approval required | NOT_RUN | Unit-tested in `ApprovalStoreTest` |
| AP4 | Expired / reused / revoked approval fails closed | `consume` returns DENIED / null | NOT_RUN | Unit-tested in `ApprovalStoreTest` |
| AP5 | Same tool, different arguments in same conversation → fresh approval | Different hash, no prior decision | NOT_RUN | Unit-tested in `ApprovalStoreTest` |

---

## Cancellation and timeout (P0)

| # | Test | Expected | Status | Evidence |
|---|---|---|---|---|
| CX1 | Cancel a suspended async tool → `CANCELLED` | `ToolStatus.CANCELLED`, run `RunState.CANCELLED` | NOT_RUN | — |
| CX2 | Tool exceeds own timeout → `TIMED_OUT` (not user cancellation) | `ToolStatus.TIMED_OUT` | NOT_RUN | — |
| CX3 | No dependent step starts after cancellation | Wave loop stops; audit event recorded | NOT_RUN | — |
| CX4 | HTTP cancellation not converted into retryable failure | `CancellationException` rethrown, not `FAILED` | NOT_RUN | — |

---

## Verification (P0)

| # | Test | Expected | Status | Evidence |
|---|---|---|---|---|
| VE1 | Successful tool response with no postcondition → `EXECUTED`/`UNVERIFIABLE`, not `VERIFIED` | `verification.verified == false` | NOT_RUN | — |
| VE2 | `memory.save` → exact memory ID confirmed, not substring | `getById(id)` matches content | NOT_RUN | Unit-tested in `ApprovalStoreTest`/action flow |
| VE3 | Blocked step + final explanation → goal NOT verified | Plan `PARTIAL`, not `VERIFIED` | NOT_RUN | — |
| VE4 | One failed required step → partial/failed goal state | Plan `PARTIAL`/`FAILED` | NOT_RUN | — |
| VE5 | No false episodic "completed" memory | Memory records `attempted` or `completed; all tool steps verified` honestly | NOT_RUN | — |

---

## Network (P1)

| # | Test | Expected | Status | Evidence |
|---|---|---|---|---|
| NW1 | Body larger than max bytes → stream stops at hard cap; `truncated=true` | `bytesRead <= maxBytes`, `truncated` set | NOT_RUN | — |
| NW2 | Allowlisted host redirects to non-allowlisted host → redirect blocked | Request rejected | NOT_RUN | Redirect-hop validation deferred (shared client follows redirects) |
| NW3 | Redirect to loopback/private/link-local/metadata → blocked for public fetch | `fetch.private_host` rejection | NOT_RUN | Initial-host SSRF guard implemented |
| NW4 | Invalid scheme/port/user-info/malformed URL/IDN/IPv6 → fail safely | `fetch.bad_url` rejection | NOT_RUN | — |
| NW5 | Content marked truncated when it reaches the limit | `truncated=true` in data + evidence | NOT_RUN | — |

---

## Provider / capability (P1)

| # | Test | Expected | Status | Evidence |
|---|---|---|---|---|
| PV1 | Invalid saved key → configured-but-unreachable (not READY) | Probe fails; `DEGRADED`/`UNKNOWN` | NOT_RUN | — |
| PV2 | Per-model tool/vision support unknown until verified | Defaults `verified=false, toolCalling=false` | NOT_RUN | Source edited; probe harness pending |
| PV3 | One model's verified capability does not bleed to another | Capability stored per model ID + evidence | NOT_RUN | — |
| PV4 | API errors / timeout / rate limit / offline are distinct | Separate `FailureCategory` values | NOT_RUN | — |

---

## Self-knowledge (P1)

| # | Test | Expected | Status | Evidence |
|---|---|---|---|---|
| SK1 | Key exists alone → not `READY` | `CONFIGURED`/`CREDENTIAL_STORED`, not verified | NOT_RUN | Truth states downgraded in source |
| SK2 | Memory row count alone → not verified | `IMPLEMENTED_BUT_UNVERIFIED` | NOT_RUN | Source edited |
| SK3 | Proactive enabled alone → scheduler not verified | `IMPLEMENTED_BUT_UNVERIFIED` | NOT_RUN | Source edited |
| SK4 | `checkedAt` and `lastVerifiedAt` differ correctly | `lastVerifiedAt` null until a real diagnostic succeeds | NOT_RUN | Data-model change deferred |
| SK5 | Source-vault hash changes when any included file changes | Digest covers manifest + build + all Kotlin | NOT_RUN | Source edited; needs run |
| SK6 | Source-generation failure cannot package an older asset as current | Fail-closed | NOT_RUN | `onlyIf` skip still present (pending) |
| SK7 | Synthetic secret blocks vault packaging | `generate_arch_index.py` raises | NOT_Run | Source edited; needs run |
| SK8 | Missing source path → "not included", not invented code | Reader says unavailable | NOT_RUN | — |
| SK9 | Dev Studio calls something a test only if an actual probe ran | Notice: "snapshot, not a test suite" | NOT_RUN | Source edited |

---

## Memory (P1)

| # | Test | Expected | Status | Evidence |
|---|---|---|---|---|
| ME1 | Same key in two scopes → persists independently | `findByKey(key, scope)` isolates | NOT_RUN | Source edited |
| ME2 | Conversation-A scoped fact unavailable to conversation B | Scope filter in `topForContext`/`search` | NOT_RUN | Source edited |
| ME3 | Project scope isolated to that project | DAO `scope = :scope` predicate | NOT_RUN | Source edited |
| ME4 | Forget/search obey scope | `deleteMatching`/`search` scoped | NOT_RUN | Source edited |
| ME5 | Migrations preserve existing user data | Room migration chain intact (no destructive fallback) | NOT_RUN | — |

---

## Source vault / project intelligence (P1)

| # | Test | Expected | Status | Evidence |
|---|---|---|---|---|
| SV1 | Any included file changes → complete manifest hash changes | `snapshotHash` changes | NOT_RUN | Source edited; needs run |
| SV2 | Python/index generator missing → build fails or snapshot missing; never stale | Fail-closed | NOT_RUN | Pending build wiring |
| SV3 | Synthetic API key/private key in source fixture → scanner blocks packaging | `generate_arch_index.py` raises RuntimeError | NOT_RUN | Source edited; needs run |
| SV4 | Requested path not present → "not included", no hallucinated content | Vault reader reports unavailable | NOT_RUN | — |

---

## Real-device acceptance checklist (owner to run on target phone)

*Supply exact results; do not invent if no device is attached.*

1. Clean install / update from previous version installs next to old Ultron (`dev.ultron.app`), empty database, no migration.
2. Provider valid key → connects; invalid key → configured-but-unreachable, no false READY.
3. Text stream / Stop / retry-from-here works; partial answers kept.
4. New conversation created; history persists across app restart.
5. Image attachments sent (newest message only).
6. Microphone grant → voice input works; denial → degrades to text-only, disclosed.
7. TTS read-aloud works; continuous voice relistens after speech.
8. Each safe tool (`time.now`, `reminder.create_draft`, `http.fetch_allowlisted`, `conversation.search`) executes via the 12-stage pipeline.
9. Approval change-of-parameters → re-prompts; cancellation during a tool → `CANCELLED`.
10. Network offline → graceful degradation, no crash.
11. Local Ollama connection via AntiGem Termux; setup flow; "not started automatically on launch" disclosure.
12. Scheduled review / quiet hours respected.
13. Source snapshot freshness in Developer Studio; hash changes after a source edit.
14. Developer Studio diagnostics = snapshot, not a test suite; no false "test suite ran" claim.
15. App restart recovery: run awaiting approval marked interrupted, not resumed.

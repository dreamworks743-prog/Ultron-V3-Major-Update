# ULTRON — Pre-Update Verification Matrix (Baseline Observed)

Truth states follow the Blueprint taxonomy:
- `VERIFIED_WORKING` — Implemented and verified working end-to-end or by deterministic check.
- `PARTIALLY_WORKING` — Core code works, missing planned sub-capabilities or UX surface.
- `IMPLEMENTED_BUT_UNVERIFIED` — Code compiled/exists on disk, requires live device verification (e.g., mic/TTS/hardware intents).
- `NOT_IMPLEMENTED` — Not yet built; Ultron must never claim it is active.
- `BLOCKED` — Blocked on user permission/API key/external service.
- `UNKNOWN` — Cannot verify without runtime telemetry.

| Capability | Baseline Truth State | Observed Code / Test Evidence | Post-Update Target |
|---|---|---|---|
| Multi-provider AI Chat & Streaming | `VERIFIED_WORKING` | `OpenAiCompatEngine`, `GeminiAdapter`, `OllamaModelAdapter`, unit tests (`MockEngine`) | Preserve |
| Cloud Function / Tool Calling | `VERIFIED_WORKING` | `CloudToolBridge`, `CloudToolCallingTest` (mocked streams) | Add Audit + Verifier |
| 12-Stage Safe Tool Pipeline & Param Approvals | `VERIFIED_WORKING` | `ToolPipeline`, `ApprovalHash`, `ToolPipelineTest` | Add 4-Level Governance Ledger |
| Sub-5ms Local Jarvis Fast Commands | `VERIFIED_WORKING` | `JarvisFastCommandRouter`, `JarvisFastToolsTest` | Add `/rule`, `/audit` |
| On-Device STT/TTS Voice & Hands-Free Loop | `IMPLEMENTED_BUT_UNVERIFIED` | `VoiceChunker`, `ChatViewModel`, `VoiceEngineTest`, `ContinuousVoiceAndSettingsTest` (JVM mocks; hardware STT/TTS needs device test) | Add Reactive Emblem state |
| Unified 6-Category Personal Memory | `PARTIALLY_WORKING` | `UserMemoryEntity` (`v3`); missing provenance, scope, learned rules prompt separation, Memory UI | Upgrade (`v4` + `MemoryScreen`) |
| Brahma DAG Planner & Reflection | `PARTIALLY_WORKING` | Sequential round loop in `RunExecutor`; no persisted `TaskPlan`, DAG dependencies, or `FailureClassifier` | Implement (`BrahmaPlanEngine`) |
| Project Self-Awareness & Build Source Vault | `PARTIALLY_WORKING` | `SelfKnowledgeEngine` + `ultron_knowledge_index.json`; missing sanitized excerpts, `snapshotHash`, 6 truth states | Upgrade Indexer + Registry |
| Developer Studio (QA, Repair Briefs, History, Vault) | `NOT_IMPLEMENTED` | Only consumer `SuperIntelligenceScreen` + `DiagnosticsScreen` exist | Implement (`DeveloperStudioScreen`) |
| 4-Level Permission Center & Audit Trail | `PARTIALLY_WORKING` | Runtime permission checks in `PermissionChecker`; missing dedicated Drawer screen & `audit_events` | Implement (`PermissionsScreen` + `audit_events`) |
| Proactive WorkManager Reviews & Activity | `NOT_IMPLEMENTED` | Only `ModelSyncScheduler` exists | Implement (`ProactiveReviewWorker` + `ActivityScreen`) |
| Live Accessibility / Screen Capture Perception | `NOT_IMPLEMENTED` | Attachment photo vision only; no `AccessibilityService` or `MediaProjection` | Keep `NOT_IMPLEMENTED` (honest boundary) |
| Desktop Computer Control / External MCP | `NOT_IMPLEMENTED` | Not built in this Android codebase | Keep `NOT_IMPLEMENTED` |

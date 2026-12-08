# Ultron v2 (Android)

Personal AI assistant that runs on your phone. Package `com.ultron.assistant`, version `2.0.0`.

This is a **trust update** toward v2.1: approvals are bound to exact actions, cancellation is distinct from failure, tool results are verified by real postconditions, provider capabilities are not overclaimed, and memory is scope-isolated. Build/test validation is pending a machine with Android SDK 35 + Gradle 8.9 (see `docs/ULTRON_V2_1_VERIFICATION_MATRIX.md`).

---

## Model backends

- **Gemini** (cloud) — API key stored in Settings.
- **NVIDIA NIM** (cloud, optional) — API key stored in Settings.
- **Ollama** (local) — on this phone via AntiGem Termux (`ai.antigem`), or on your own server. Default endpoint `http://127.0.0.1:11434`; the address can be changed in Settings.

**Capability truth:** cloud models are text + image only. They **cannot** call tools. Tool runs require a local tool-capable model (Ollama). A stored API key means "configured", not "reachable" — a connection probe is required before a model is marked ready.

---

## What is in it

- Streaming chat with Stop, retry-from-here, partial-answer keeping and conversation search.
- Model routing with a stated reason per run. Virtual models: **Auto** (falls through only before the first output and records a notice), **Gemini**, **NVIDIA**. Local models are listed from Ollama.
- Tools (switch on with the wrench in the composer; local models that report tool support only):
  - `time.now`
  - `reminder.create_draft`
  - `http.fetch_allowlisted` (empty allowlist = nothing fetched; SSRF-guarded; hard byte cap; reports truncation)
  - `conversation.search`
  - Device actions (app launch/list, timers/alarms via Clock intents, clipboard, flashlight) where the platform exposes a postcondition.
- Every call passes a 12-stage pipeline; risky calls wait for your approval, and an unanswered approval counts as a denial. Approval is bound to the exact arguments/target — approving one call never approves a later call with different arguments.
- Image attachments (Gemini or a local vision model), voice input, read-aloud, foreground notification during long runs.
- Run history with per-run timeline and a crash log, data export, delete-everything.
- AntiGem Termux setup: starts Ollama in `ai.antigem`, picks the largest qwen2.5 tier your RAM and storage allow, downloads it.
- Developer Studio: source-vault inspection, capability snapshot (a snapshot, not a test suite), run/audit history, repair briefs.

---

## Limits you should know

- Cloud models are text and image only. They **cannot** call tools. Tool runs need a local tool-capable model.
- Auto routing sends your message to Gemini/NVIDIA first when a key is saved. Turn off "Choose the model automatically" and pick a local model if you want nothing to leave the phone.
- This is a new application id. It installs next to the old Ultron (`dev.ultron.app`), starts with an empty database, and asks for the API keys again. Nothing is migrated.
- A run waiting for approval does not survive the app being killed; it is marked interrupted at the next start.
- Only the newest message's images are re-sent to the model, to protect the context window.
- Ollama is not started automatically on app launch; use Settings > "Set up Ollama and best model" after a phone reboot.
- Voice: on-device speech recognition is used when the device supports it; otherwise the system recogniser may send audio to the network — this is disclosed, never silent for a local-only request.

---

## Build

- **Phone only:** push to GitHub, Actions > build-apk > download `ultron-debug-apk` (tests run first).
- **PC:** `scripts/build.sh` (JDK 17, Android SDK 35, Gradle 8.9).
- Release signing: set `ULTRON_KEYSTORE`, `ULTRON_KEYSTORE_PASSWORD`, `ULTRON_KEY_ALIAS`, `ULTRON_KEY_PASSWORD` and run `gradle assembleRelease`.
  - **Known gap (v2.1 fix pending):** without those variables the release build currently falls back to the debug key. Treat any debug-signed artifact as non-production; do not ship it as a release.
- Lint is currently non-blocking (`abortOnError = false`); a blocking lint gate is part of the v2.1 CI work.

---

## First run

1. Settings > paste a Gemini and/or NVIDIA key (optional).
2. Local AI: install/open AntiGem (`ai.antigem`). Settings > **Copy command** > **Open AntiGem**, paste it, Enter. Then tap **Set up Ollama and best model**.
3. Check without the app: `GEMINI_API_KEY=... NVIDIA_API_KEY=... python3 scripts/test_providers.py`.

Troubleshooting in Termux: `tail -n 40 ~/ultron-setup.log ~/ollama-serve.log`.

---

## Update an existing project from a zip (Termux)

    pkg install -y unzip git
    bash scripts/update-from-zip.sh /sdcard/Download/ultron-android-v2.zip ~/ultron-android --push

---

## Honest capability states

Ultron shows `checking`, `configured`, `reachable`, `unavailable`, `permission required`, `action executing`, `action accepted`, `verified`, `partial`, `failed`, `blocked` and `unknown` where they apply. A stored key, a saved setting or a memory row count is never shown as proof that a capability works.

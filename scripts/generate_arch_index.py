#!/usr/bin/env python3
"""
Build-time repository indexer for Ultron Super Intelligence.

Generates a compact internal architecture knowledge artifact inside APK assets
(`app/src/main/assets/internal/ultron_knowledge_index.json`) from the real
Kotlin/Android/Gradle sources—never shipping raw source code into the UI or
including secrets.
"""

from __future__ import annotations

import hashlib
import json
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
APP_JAVA = ROOT / "app" / "src" / "main" / "java" / "com" / "ultron" / "assistant"
TEST_JAVA = ROOT / "app" / "src" / "test" / "java" / "com" / "ultron" / "assistant"
MANIFEST_PATH = ROOT / "app" / "src" / "main" / "AndroidManifest.xml"
BUILD_GRADLE = ROOT / "app" / "build.gradle.kts"
OUT_PATH = ROOT / "app" / "src" / "main" / "assets" / "internal" / "ultron_knowledge_index.json"
VAULT_PATH = ROOT / "app" / "src" / "main" / "assets" / "internal" / "ultron_source_vault.json"

KDOC_RE = re.compile(r"/\*\*\s*(.*?)\s*\*/", re.DOTALL)
SYMBOL_RE = re.compile(
    r"^(?:@(?:Singleton|HiltViewModel|Entity|Dao|Database|Module)\s+)*"
    r"(?:(?:public|internal|private|abstract|sealed|data|open|enum)\s+)*"
    r"(?:class|interface|object)\s+([A-Za-z0-9_]+)",
    re.MULTILINE,
)
INJECT_PARAM_RE = re.compile(r"private\s+val\s+[A-Za-z0-9_]+\s*:\s*([A-Za-z0-9_.<>]+)")
FUN_RE = re.compile(r"^\s*(?:override\s+)?(?:suspend\s+)?fun\s+([A-Za-z0-9_]+)\s*\(", re.MULTILINE)
VERSION_CODE_RE = re.compile(r"versionCode\s*=\s*(\d+)")
VERSION_NAME_RE = re.compile(r'versionName\s*=\s*"([^"]+)"')
PERM_RE = re.compile(r'<uses-permission\s+android:name="([^"]+)"')
TOOL_ID_RE = re.compile(r'id\s*=\s*"([a-z0-9_]+\.[a-z0-9_]+)"')


def extract_kdoc_summary(text: str) -> str:
    m = KDOC_RE.search(text)
    if not m:
        return ""
    lines = []
    for raw in m.group(1).splitlines():
        cleaned = raw.strip().lstrip("*").strip()
        if cleaned and not cleaned.startswith("@"):
            lines.append(cleaned)
    joined = " ".join(lines)
    return joined[:220]


def classify_layer(rel_path: str) -> str:
    parts = rel_path.split("/")
    if not parts:
        return "app"
    head = parts[0]
    if head in {"core", "data", "domain", "feature", "di", "service"}:
        if len(parts) > 1 and head in {"core", "data", "domain", "feature"}:
            return f"{head}.{parts[1]}"
        return head
    return "app"


# Conservative secret patterns: API keys, tokens, passwords, keystore references,
# PEM private-key blocks, bearer/basic auth URLs and query-string credentials.
SECRET_RE = re.compile(
    r"(?i)"
    r"(api[_-]?key|secret|token|password|passwd|keystore|private.?key|access[_-]?token|"
    r"client[_-]?secret|application[_-]?credentials|oauth[_-]?token|refresh[_-]?token)\s*[:=]\s*[\"'][A-Za-z0-9_\-]{16,}[\"']|"
    r"-----BEGIN [A-Z ]*PRIVATE KEY-----|"
    r"https?://[^:@\s]+:[^:@\s]+@|"          # URL with user:password credentials
    r"[?&](api[_-]?key|access[_-]?token|token|secret|password)=[^&\s]+",  # query credentials
)


def scan_for_secrets(text: str) -> list[str]:
    """Return every line that still looks like it carries a secret. Used to fail
    closed: never package a vault that contains credentials."""
    findings = []
    for line in text.splitlines():
        if SECRET_RE.search(line):
            findings.append(line.strip())
    return findings


def _redact_secret(match: re.Match[str]) -> str:
    # Replace the captured secret value with a placeholder while keeping the key name.
    groups = match.groups()
    # The first non-None group is the key/label; redact everything after it.
    prefix = groups[0] or ""
    return f'{prefix} = "<redacted>"'


def sanitize_excerpt(text: str, max_lines: int = 38, max_chars: int = 1600) -> tuple[int, str]:
    all_lines = text.splitlines()
    picked = []
    for line in all_lines:
        stripped = line.rstrip()
        if not stripped:
            continue
        cleaned = SECRET_RE.sub(_redact_secret, stripped)
        picked.append(cleaned)
        if len(picked) >= max_lines:
            break
    return len(all_lines), "\n".join(picked)[:max_chars]


def sanitize_source_text(text: str) -> str:
    return SECRET_RE.sub(_redact_secret, text)


def index_sources() -> tuple[list[dict], list[dict], list[str], str]:
    modules = []
    vault_files = []
    tools_found: list[str] = []
    digest = hashlib.sha256()
    for kt_file in sorted(APP_JAVA.rglob("*.kt")):
        rel = kt_file.relative_to(APP_JAVA).as_posix()
        text = kt_file.read_text(encoding="utf-8", errors="replace")
        sanitized_full = sanitize_source_text(text)
        sha = hashlib.sha256(text.encode("utf-8")).hexdigest()[:12]
        digest.update(f"{rel}:{sha}\n".encode("utf-8"))
        symbols = SYMBOL_RE.findall(text)
        primary_symbol = symbols[0] if symbols else kt_file.stem
        deps = sorted(set(INJECT_PARAM_RE.findall(text)))[:16]
        funcs = [f for f in FUN_RE.findall(text) if not f.startswith("_")][:12]
        summary = extract_kdoc_summary(text)
        if not summary:
            summary = f"{primary_symbol} in {classify_layer(rel)}"
        line_count, excerpt = sanitize_excerpt(text)
        full_path = f"app/src/main/java/com/ultron/assistant/{rel}"
        layer = classify_layer(rel)

        if "/domain/tools/builtins/" in f"/{rel}":
            for tid in TOOL_ID_RE.findall(text):
                if tid not in tools_found:
                    tools_found.append(tid)

        modules.append(
            {
                "id": rel.removesuffix(".kt").replace("/", "."),
                "layer": layer,
                "path": full_path,
                "symbol": primary_symbol,
                "symbols": symbols[:12],
                "deps": deps,
                "methods": funcs,
                "summary": summary,
                "sha": sha,
                "lineCount": line_count,
                "excerpt": excerpt,
            }
        )
        vault_files.append(
            {
                "path": full_path,
                "symbol": primary_symbol,
                "layer": layer,
                "sha": sha,
                "lineCount": line_count,
                "content": sanitized_full,
            }
        )

    for extra_path, layer_name, sym_name in [
        (MANIFEST_PATH, "manifest", "AndroidManifest"),
        (BUILD_GRADLE, "build", "AppBuildGradle"),
    ]:
        if extra_path.exists():
            raw = extra_path.read_text(encoding="utf-8", errors="replace")
            sanitized = sanitize_source_text(raw)
            sha = hashlib.sha256(raw.encode("utf-8")).hexdigest()[:12]
            rel_extra = extra_path.relative_to(ROOT).as_posix()
            # The snapshot hash must cover every packaged file, not only Kotlin.
            digest.update(f"{rel_extra}:{sha}\n".encode("utf-8"))
            vault_files.append(
                {
                    "path": rel_extra,
                    "symbol": sym_name,
                    "layer": layer_name,
                    "sha": sha,
                    "lineCount": len(sanitized.splitlines()),
                    "content": sanitized,
                }
            )

    return modules, vault_files, sorted(tools_found), digest.hexdigest()[:16]


def main() -> None:
    gradle_text = BUILD_GRADLE.read_text(encoding="utf-8", errors="replace")
    manifest_text = MANIFEST_PATH.read_text(encoding="utf-8", errors="replace")

    version_code = int(VERSION_CODE_RE.search(gradle_text).group(1)) if VERSION_CODE_RE.search(gradle_text) else 1
    version_name = VERSION_NAME_RE.search(gradle_text).group(1) if VERSION_NAME_RE.search(gradle_text) else "1.0.0"
    permissions = sorted(set(PERM_RE.findall(manifest_text)))

    modules, vault_files, tools, snapshot_hash = index_sources()
    test_count = len(list(TEST_JAVA.rglob("*.kt"))) if TEST_JAVA.exists() else 0

    # Fail closed: never package a source vault that contains credentials.
    secret_findings: list[str] = []
    for kt_file in sorted(APP_JAVA.rglob("*.kt")):
        secret_findings.extend(scan_for_secrets(kt_file.read_text(encoding="utf-8", errors="replace")))
    for extra_path in (MANIFEST_PATH, BUILD_GRADLE):
        if extra_path.exists():
            secret_findings.extend(scan_for_secrets(extra_path.read_text(encoding="utf-8", errors="replace")))
    if secret_findings:
        raise RuntimeError(
            "Secret(s) detected in source; refusing to package the source vault.\n" +
            "\n".join(secret_findings[:20])
        )

    layers_summary: dict[str, int] = {}
    for mod in modules:
        top = mod["layer"].split(".")[0]
        layers_summary[top] = layers_summary.get(top, 0) + 1

    payload = {
        "schemaVersion": 2,
        "versionCode": version_code,
        "versionName": version_name,
        "snapshotHash": snapshot_hash,
        "excludedPaths": ["local.properties", "*.keystore", "app/build/**", ".gradle/**"],
        "sourceFileCount": len(modules),
        "unitTestFileCount": test_count,
        "layers": layers_summary,
        "permissionsDeclared": permissions,
        "builtinToolIds": tools,
        "modules": modules,
        # Milestones are labelled IMPLEMENTED_BUT_UNVERIFIED unless linked to a real
        # test/acceptance record. No static "verified improvements" are injected.
        "improvements": [],
        # Full source consciousness flag: the vault contains complete file content
        # (secret-redacted) so Ultron can read its own source line by line.
        "fullSourceVault": True,
    }

    OUT_PATH.parent.mkdir(parents=True, exist_ok=True)
    OUT_PATH.write_text(json.dumps(payload, separators=(",", ":"), ensure_ascii=True), encoding="utf-8")

    vault_payload = {
        "schemaVersion": 1,
        "versionCode": version_code,
        "versionName": version_name,
        "snapshotHash": snapshot_hash,
        "fileCount": len(vault_files),
        "files": vault_files,
    }
    VAULT_PATH.write_text(json.dumps(vault_payload, separators=(",", ":"), ensure_ascii=True), encoding="utf-8")
    print(f"Indexed {len(modules)} Kotlin files, {len(tools)} tools, {len(vault_files)} vault sources -> {OUT_PATH}")


if __name__ == "__main__":
    main()

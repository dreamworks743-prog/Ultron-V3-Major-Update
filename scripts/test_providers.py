#!/usr/bin/env python3
"""Real end-to-end check of the three providers, using the same endpoints the app uses.
Stdlib only. Works in Termux or on a PC.

  GEMINI_API_KEY=... NVIDIA_API_KEY=... python3 scripts/test_providers.py
  OLLAMA_URL=http://127.0.0.1:11434 (default) ; OLLAMA_MODEL=qwen2.5:1.5b (optional)
"""
import json, os, re, sys, urllib.request, urllib.error

PROMPT = "Reply with exactly one word: pong"

def call(url, headers=None, body=None, timeout=120):
    data = json.dumps(body).encode() if body is not None else None
    h = {"Content-Type": "application/json", **(headers or {})}
    req = urllib.request.Request(url, data=data, headers=h)
    try:
        with urllib.request.urlopen(req, timeout=timeout) as r:
            return json.loads(r.read().decode())
    except urllib.error.HTTPError as e:
        raise RuntimeError(f"HTTP {e.code}: {e.read().decode()[:300]}")

def rank_gemini(models):
    skip = ("image", "tts", "audio", "live", "embedding", "robotics", "computer", "thinking", "exp", "vision")
    rx = re.compile(r"^gemini-(\d+(?:\.\d+)?)-(flash-lite|flash|pro)(?:-(.+))?$")
    out = []
    for m in models:
        if "generateContent" not in m.get("supportedGenerationMethods", []):
            continue
        mid = m["name"].removeprefix("models/")
        g = rx.match(mid)
        if not g or any(s in (g.group(3) or "") for s in skip):
            continue
        suffix = g.group(3) or ""
        stable = 1 if (suffix == "" or re.fullmatch(r"\d{3}", suffix)) else 0
        fam = {"flash": 3, "flash-lite": 2, "pro": 1}[g.group(2)]
        out.append((stable, fam, float(g.group(1)), mid))
    out.sort(reverse=True)
    return [o[3] for o in out] + ["gemini-flash-latest"]

NV_PREF = ["meta/llama-3.3-70b-instruct", "meta/llama-3.1-70b-instruct", "nvidia/llama-3.1-nemotron-70b-instruct",
           "mistralai/mixtral-8x22b-instruct-v0.1", "meta/llama-3.1-8b-instruct", "meta/llama3-8b-instruct"]
NV_SKIP = re.compile(r"vision|embed|guard|reward|safety|parse|retriev|clip|vlm|rerank|-vl|nemoguard|translate")

def rank_nvidia(ids):
    pref = [p for p in NV_PREF if p in ids]
    rest = [i for i in ids if i not in pref and ("instruct" in i or "chat" in i) and not NV_SKIP.search(i)]
    return pref + rest

def test_gemini(key):
    base = "https://generativelanguage.googleapis.com/v1beta"
    h = {"x-goog-api-key": key}
    ranked = rank_gemini(call(f"{base}/models?pageSize=200", h).get("models", []))
    print("  ranked:", ranked[:4])
    last = None
    for m in ranked[:4]:
        try:
            r = call(f"{base}/models/{m}:generateContent", h, {"contents": [{"role": "user", "parts": [{"text": PROMPT}]}]})
            text = "".join(p.get("text", "") for p in r["candidates"][0]["content"]["parts"])
            return f"model {m} replied {text.strip()[:40]!r}"
        except RuntimeError as e:
            last = e
            if not re.match(r"HTTP (404|429|500|503)", str(e)):
                raise
    raise last

def test_nvidia(key):
    base = "https://integrate.api.nvidia.com/v1"
    h = {"Authorization": f"Bearer {key}"}
    ranked = rank_nvidia([m["id"] for m in call(f"{base}/models", h).get("data", [])])
    print("  ranked:", ranked[:4])
    last = None
    for m in ranked[:4]:
        try:
            r = call(f"{base}/chat/completions", h, {"model": m, "max_tokens": 16,
                     "messages": [{"role": "user", "content": PROMPT}]})
            return f"model {m} replied {r['choices'][0]['message']['content'].strip()[:40]!r}"
        except RuntimeError as e:
            last = e
            if not re.match(r"HTTP (404|429|500|502|503)", str(e)):
                raise
    raise last

def test_ollama(url):
    url = url.rstrip("/")
    tags = [m["name"] for m in call(f"{url}/api/tags", timeout=5).get("models", [])]
    if not tags:
        raise RuntimeError("server is up but no model is installed")
    model = os.environ.get("OLLAMA_MODEL") or tags[0]
    r = call(f"{url}/api/chat", body={"model": model, "stream": False,
             "messages": [{"role": "user", "content": PROMPT}]}, timeout=600)
    return f"model {model} replied {r['message']['content'].strip()[:40]!r}"

def main():
    jobs = [("Gemini", os.environ.get("GEMINI_API_KEY"), test_gemini),
            ("NVIDIA", os.environ.get("NVIDIA_API_KEY"), test_nvidia),
            ("Ollama", os.environ.get("OLLAMA_URL", "http://127.0.0.1:11434"), test_ollama)]
    bad = 0
    for name, arg, fn in jobs:
        if not arg:
            print(f"{name}: SKIPPED (no key set)"); continue
        try:
            print(f"{name}: OK, {fn(arg)}")
        except Exception as e:
            bad += 1; print(f"{name}: FAILED, {e}")
    sys.exit(1 if bad else 0)

if __name__ == "__main__":
    main()

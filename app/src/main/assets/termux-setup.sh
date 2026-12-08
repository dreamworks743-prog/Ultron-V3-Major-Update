#!/data/data/ai.antigem/files/usr/bin/bash
# Narrowly scoped Ollama runtime preparation & loopback server start for AntiGem Termux (ai.antigem).
# Idempotent and never downloads model weights.
LOG="$HOME/ultron-setup.log"
exec >>"$LOG" 2>&1
echo "== ultron antigem setup $(date)"

ARCH="$(uname -m)"
if [ "$ARCH" != "aarch64" ]; then
  echo "UNSUPPORTED ARCHITECTURE: $ARCH"
  exit 2
fi

export DEBIAN_FRONTEND=noninteractive
APT_OPTS='-o Dpkg::Options::=--force-confnew'
command -v termux-wake-lock >/dev/null 2>&1 && termux-wake-lock || true

if ! command -v ollama >/dev/null 2>&1; then
  echo "installing verified ollama runtime package"
  pkg update -y $APT_OPTS && pkg install -y $APT_OPTS ollama curl || { echo "RUNTIME INSTALL FAILED"; exit 1; }
fi
command -v curl >/dev/null 2>&1 || pkg install -y $APT_OPTS curl

if ! curl -fsS --max-time 2 http://127.0.0.1:11434/api/tags >/dev/null 2>&1; then
  echo "starting loopback ollama serve"
  OLLAMA_HOST=127.0.0.1:11434 \
  OLLAMA_KEEP_ALIVE=30m \
  OLLAMA_FLASH_ATTENTION=1 \
  OLLAMA_NUM_PARALLEL=1 \
  nohup ollama serve >>"$HOME/ollama-serve.log" 2>&1 &
  disown || true
else
  echo "ollama serve already running"
fi
echo "setup script finished"

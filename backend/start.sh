#!/usr/bin/env bash
# Start everything the app needs: database, LLM, phone tunnel, then the API (in this terminal).
# Stop with Ctrl+C (API) and ./stop.sh (database).
set -euo pipefail
cd "$(dirname "$0")"

PORT=8000
ADB="${ANDROID_HOME:-$HOME/Android/Sdk}/platform-tools/adb"
[ -x "$ADB" ] || ADB="$(command -v adb || true)"

# Docker works directly once you're in the docker group; until you log out/in, fall back to `sg`.
docker_cmd() { if docker info >/dev/null 2>&1; then docker "$@"; else sg docker -c "docker $*"; fi; }

echo "▶ Database"
docker_cmd compose up -d >/dev/null 2>&1
for _ in $(seq 1 30); do
  docker_cmd compose exec -T db pg_isready -U www >/dev/null 2>&1 && break
  sleep 1
done
echo "  ready"

echo "▶ LLM (Ollama)"
if curl -s -m 2 localhost:11434/api/tags >/dev/null; then
  echo "  already running"
else
  nohup ollama serve >/tmp/ollama.log 2>&1 &
  sleep 3
  curl -s -m 2 localhost:11434/api/tags >/dev/null && echo "  started" || echo "  ⚠ not reachable: Ask will fail (see /tmp/ollama.log)"
fi

echo "▶ Phone"
if [ -n "$ADB" ] && "$ADB" get-state >/dev/null 2>&1; then
  "$ADB" reverse tcp:$PORT tcp:$PORT >/dev/null && echo "  USB: tunnel set → use http://localhost:$PORT in the app"
else
  echo "  USB: no phone connected (plug in and run: adb reverse tcp:$PORT tcp:$PORT)"
fi
IP="$(hostname -I 2>/dev/null | awk '{print $1}')"
[ -n "$IP" ] && echo "  Wi-Fi: use http://$IP:$PORT in the app (same network)"

if fuser $PORT/tcp >/dev/null 2>&1; then
  echo "⚠ Port $PORT is already in use: the backend may already be running. Run ./stop.sh first."
  exit 1
fi

echo "▶ API on port $PORT (Ctrl+C to stop)"
exec .venv/bin/uvicorn app.main:app --host 0.0.0.0 --port $PORT

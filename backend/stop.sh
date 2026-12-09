#!/usr/bin/env bash
# Stop the API and the database. Your data is kept.
cd "$(dirname "$0")"
docker_cmd() { if docker info >/dev/null 2>&1; then docker "$@"; else sg docker -c "docker $*"; fi; }

if fuser -k 8000/tcp >/dev/null 2>&1; then echo "■ API stopped"; else echo "■ API was not running"; fi
docker_cmd compose stop >/dev/null 2>&1 && echo "■ Database stopped"
# Ollama is left running: it's a shared system service and idles at ~0% CPU.

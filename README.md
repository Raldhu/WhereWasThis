# WhereWasThis

**Search inside your recordings and jump to the exact second something was said.**

[![Download APK](https://img.shields.io/github/v/release/Raldhu/WhereWasThis?label=Download%20APK&logo=android&color=3DDC84)](https://github.com/Raldhu/WhereWasThis/releases/latest)

Upload a lecture, meeting, podcast or video from your phone. It's transcribed, indexed and made
searchable by meaning, not just keywords. Tap a result and the player seeks to the sentence. Or just
ask a question and get an answer with cited, clickable timestamps.

Everything runs locally on your own machine: no cloud APIs, no API keys, no cost.

<p align="center">
  <img src="docs/screenshots/demo.gif" width="300" alt="Demo: search a recording and jump to the moment">
</p>

| Library | Search | Player + Ask |
|---|---|---|
| <img src="docs/screenshots/library.png" width="240"> | <img src="docs/screenshots/search.png" width="240"> | <img src="docs/screenshots/player.png" width="240"> |

**[▶ Try the search in your browser](https://wherewasthis.onrender.com)** (the first visit can take a few minutes)

## Features

- **Semantic search** across all recordings or within one, in 100+ languages (including Hindi)
- **Sentence-level jumps**: results point to the exact sentence, not a 45-second chunk
- **Ask questions (RAG)**: streamed answers from a local LLM, citing timestamps you can tap
- **Exact words always count**: a word that was said is found, even when the relevance score is low
- **Says "not found"** instead of making things up when the recordings don't cover the question
- **Hybrid retrieval**: vector + keyword search, then a cross-encoder reranker
- **Custom video/audio player**: gradient seekbar with match markers, playback speed, fullscreen
- **MCP server**: lets AI assistants such as Claude search your recordings and cite timestamps ([mcp/](mcp/README.md))
- **Background ingestion** with live status (`queued → transcribing → indexing → ready`)

## How it works

```
Android app (Kotlin, Jetpack Compose, Media3)
        │  HTTP + Server-Sent Events
        ▼
FastAPI backend
  ├─ faster-whisper ........ speech → text with word timestamps
  ├─ chunker ............... ~45 s chunks with 8 s overlap
  ├─ multilingual-e5-small . embeddings (384-dim)
  ├─ Postgres + pgvector ... vector + full-text index
  ├─ mMiniLM cross-encoder . reranking
  ├─ locate ................ picks the best sentence inside a chunk → seek position
  └─ Ollama (qwen3:4b) ..... streamed, cited answers
```

## Quick start

**Requirements:** Linux/macOS, Docker, Python 3.10+, [Ollama](https://ollama.com), Android Studio,
an Android phone (Android 7.0+) or emulator. A CPU is enough; no GPU needed.

### 1. Backend (one-time setup)
```bash
cd backend
python3 -m venv .venv
.venv/bin/pip install torch --index-url https://download.pytorch.org/whl/cpu
.venv/bin/pip install -r requirements.txt
cp .env.example .env
ollama pull qwen3:4b-instruct
```

### 2. Start / stop
```bash
./start.sh   # database + Ollama + USB tunnel to the phone + API on :8000
./stop.sh    # stops API and database (data is kept)
```
API docs: http://localhost:8000/docs

### 3. App
Open the project in Android Studio and run the `app` configuration. In the app, open **Server
settings** and set the backend URL:
- USB: `http://localhost:8000` (`start.sh` sets up `adb reverse` for you)
- Wi-Fi: `http://<your-computer-ip>:8000` (`start.sh` prints it)

### 4. Web page (optional)
The backend also has a small search page at http://localhost:8000.

### 5. AI assistant (optional)
The [MCP server](mcp/README.md) lets Claude, Cursor and other assistants search your recordings. It needs Node.js 24 or later.

## Online demo
**[wherewasthis.onrender.com](https://wherewasthis.onrender.com)** searches three public-domain recordings. It's read-only and
runs on a free server, which sleeps when nobody uses it: the first visit can take a few minutes. To use it in the Android
app, enter that address in **Server settings**. How it works and how to put it online: [backend/demo](backend/demo/README.md).

## API

| Method | Path | Purpose |
|---|---|---|
| POST | `/media` (multipart `file`, `title`) | upload, queued for ingestion |
| GET | `/media`, `/media/{id}` | list / status |
| GET | `/media/{id}/file` | stream media (Range supported for seeking) |
| GET | `/media/{id}/transcript` | sentence segments with timestamps |
| DELETE | `/media/{id}` | delete media and its index |
| GET | `/search?q=&k=&media_id=&mode=hybrid\|vector\|keyword&rerank=true` | timestamped hits |
| POST | `/ask` `{question, media_id?, k?}` | SSE: `sources` → `token`* → `done {answer, cited}` |

## Configuration

All settings live in `backend/.env` (see `backend/app/config.py` for every option):

| Variable | Default | Notes |
|---|---|---|
| `WHISPER_MODEL` | `small` | `tiny`/`base` faster, `medium` more accurate |
| `EMBED_MODEL` | `intfloat/multilingual-e5-small` | changing it needs `scripts/reembed.py` |
| `RERANK_MODEL` | `cross-encoder/mmarco-mMiniLMv2-L12-H384-v1` | |
| `LLM_MODEL` | `qwen3:4b-instruct` | any Ollama model |
| `DATABASE_URL` | `postgresql://www:www@localhost:5433/wherewasthis` | |

## Evaluation

```bash
cd backend
cp eval/questions.example.json eval/questions.json   # add your own questions
.venv/bin/python -m eval.run_eval eval/questions.json
```
Reports hit@1/3/5, MRR, latency and no-answer rejection for each retrieval configuration.

## Project layout
```
app/        Android client (Compose UI: library, global search, player)
backend/    FastAPI service, ingestion worker, eval harness, online demo, start/stop scripts
mcp/        MCP server for AI assistants (TypeScript)
docs/       README screenshots and demo
scripts/    capture.sh: grab screenshots/recordings from a USB-connected phone
```

## Updating screenshots
With the phone plugged in and the app open on the right screen:
```bash
./scripts/capture.sh shot library
./scripts/capture.sh shot search
./scripts/capture.sh shot player
./scripts/capture.sh record demo 30     # makes demo.mp4 and demo.gif (needs ffmpeg)
```

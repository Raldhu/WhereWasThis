# WhereWasThis — backend

Semantic search + RAG over audio/video transcripts. 100% local & free: faster-whisper, bge embeddings,
bge reranker, Postgres+pgvector (Docker), Ollama.

## Run
```bash
docker compose up -d                       # Postgres+pgvector on localhost:5433
python3 -m venv .venv
.venv/bin/pip install torch --index-url https://download.pytorch.org/whl/cpu
.venv/bin/pip install -r requirements.txt
cp .env.example .env
ollama pull qwen3:4b
.venv/bin/uvicorn app.main:app --host 0.0.0.0 --port 8000   # docs at http://localhost:8000/docs
```

## API
| Method | Path | Purpose |
|---|---|---|
| POST | `/media` (multipart `file`, `title`) | upload → queued for ingestion |
| GET | `/media`, `/media/{id}` | list / status (`queued→transcribing→indexing→ready|failed`) |
| GET | `/media/{id}/file` | stream media (supports Range for seeking) |
| GET | `/media/{id}/transcript` | sentence segments with timestamps |
| DELETE | `/media/{id}` | delete media + chunks |
| GET | `/search?q=&k=&media_id=&mode=hybrid|vector|keyword&rerank=true` | timestamped hits |
| POST | `/ask` `{question, media_id?, k?}` | SSE: `sources` → `token`* → `done {answer, cited}` |

## Eval
`python -m eval.run_eval eval/questions.json` — hit@1/3/5, MRR, latency, no-answer rejection per config.

# WhereWasThis
**Semantic search for audio and video: find the exact second something was said.**

*Android (Kotlin, Jetpack Compose, Media3) · Python (FastAPI) · PostgreSQL + pgvector · faster-whisper · Sentence Transformers · Ollama*

## The problem
Long recordings like lectures, meetings and podcasts are hard to search. You remember something was said, but not when, so you end up scrubbing through an hour of audio.

## What I built
A full-stack Android app and a backend that turn recordings into a searchable index. You can search by meaning or ask a question in plain language. The app answers with cited timestamps and jumps the player to the exact sentence. It runs entirely on local, open-source models, with no cloud APIs and no running cost.

## Highlights
- **End-to-end ingestion pipeline:** faster-whisper transcription with word timestamps → overlapping ~45 s chunks → multilingual embeddings (100+ languages, including Hindi) → stored in Postgres with pgvector, processed by a background worker with live status.
- **Hybrid retrieval:** vector and full-text search combined, then reranked with a multilingual cross-encoder.
- **Sentence-level seeking:** chunks are big enough to give retrieval context but too coarse to seek to, so a second pass scores each sentence inside a chunk and seeks to the best one.
- **Grounded answers (RAG):** a local LLM (Qwen3 via Ollama) streams its answer over Server-Sent Events with tappable citations. It says "not found" instead of guessing when the relevance score is too low.
- **Custom media player:** a Compose UI with a gradient seekbar that marks matches, plus playback speed and fullscreen. It streams with HTTP Range requests.
- **MCP server (TypeScript):** lets AI assistants such as Claude search the recordings through tool calls and answer with timestamps and play links. Its tools are read-only, and matches the search isn't sure about are marked as such.
- **Evaluation harness:** measures hit@1/3/5, MRR, latency and no-answer rejection for each retrieval configuration, so tuning decisions are based on data. On a hand-labeled set of 25 questions over ~28 minutes of real news footage, hybrid search put the correct moment first **80%** of the time (hit@1) and in the top 3 **90%** of the time. With the reranker on, it also correctly returned "not found" for **5/5** off-topic questions.
- **Developer experience:** one-command `start.sh` / `stop.sh` that brings up the database and LLM and creates the USB tunnel to the phone.

## Results
| Retrieval config | hit@1 | hit@3 | hit@5 | MRR | ms/query | "not found" correct |
|---|---|---|---|---|---|---|
| Vector | 0.75 | 0.95 | 1.00 | 0.85 | 394* | – |
| Keyword | 0.70 | 0.90 | 0.95 | 0.79 | 10 | – |
| Hybrid | 0.80 | 0.90 | 0.95 | 0.86 | 28 | – |
| Hybrid + rerank | **0.80** | 0.90 | 0.90 | 0.85 | ~1200 | **5/5** |

*20 answerable + 5 unanswerable questions, CPU only. With keyword matching fixed, hybrid alone ranks as well as reranking; the reranker's ~1 s buys calibrated scores, which is what makes "not found" detection reliable. \*Vector ran first, so its 394 ms includes model warm-up; hybrid, which also runs a vector search, took 28 ms.*

## What I learned
- Trading off retrieval context against seeking precision
- Why reranking and confidence thresholds matter for trustworthy RAG
- Streaming LLM output to a mobile client
- Running a whole ML pipeline on CPU

## Short version
> Built an Android app and local AI backend for semantic search over audio and video. It transcribes recordings with Whisper, indexes them with pgvector hybrid search and reranking, and answers questions with a local LLM, citing timestamps that jump the player to the exact sentence.

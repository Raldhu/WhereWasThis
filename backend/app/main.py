"""FastAPI app: upload media, poll status, stream it back, search, and ask (SSE)."""
import json
import logging
import re
import shutil
from pathlib import Path

from fastapi import FastAPI, File, Form, HTTPException, UploadFile
from fastapi.responses import FileResponse, StreamingResponse
from pydantic import BaseModel

from . import worker
from .answer import cited_indices, stream_answer
from .config import settings
from .db import connect, init_db
from .ingest import create_media
from .search import search as do_search
from .summarize import build_outline, get_outline, is_overview_question

logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(message)s")


class _QuietPolling(logging.Filter):
    """The app polls GET /media every few seconds; successful polls are noise in the log."""
    _poll = re.compile(r'"GET /media(/\d+)? HTTP/[\d.]+" 200')

    def filter(self, record: logging.LogRecord) -> bool:
        return not self._poll.search(record.getMessage())


logging.getLogger("uvicorn.access").addFilter(_QuietPolling())
app = FastAPI(title="WhereWasThis API")
ALLOWED = {".mp3", ".m4a", ".wav", ".flac", ".ogg", ".opus", ".aac", ".mp4", ".mkv", ".mov", ".webm"}


@app.on_event("startup")
def _startup():
    init_db()
    Path(settings.media_dir).mkdir(parents=True, exist_ok=True)
    worker.start()


@app.get("/health")
def health():
    return {"ok": True}


# ---------- media ----------
MEDIA_COLS = "id, title, duration_ms, status, error, created_at, progress"


def _media_row(r):
    return dict(id=r[0], title=r[1], duration_ms=r[2], status=r[3], error=r[4], created_at=r[5].isoformat(),
                progress=r[6])


@app.post("/media", status_code=202)
def upload(file: UploadFile = File(...), title: str | None = Form(None)):
    ext = Path(file.filename or "").suffix.lower()
    if ext not in ALLOWED:
        raise HTTPException(415, f"Unsupported file type {ext!r}")
    safe = re.sub(r"[^A-Za-z0-9._-]", "_", Path(file.filename).stem)[:80]
    media_id = create_media(title or Path(file.filename).stem, Path("pending"))
    dst = Path(settings.media_dir) / f"{media_id}_{safe}{ext}"
    with dst.open("wb") as out:
        shutil.copyfileobj(file.file, out)
    with connect() as conn:
        conn.execute("UPDATE media SET path=%s WHERE id=%s", (str(dst), media_id))
    worker.enqueue(media_id)
    return {"id": media_id, "status": "queued"}


@app.get("/media")
def list_media():
    with connect() as conn:
        return [_media_row(r) for r in conn.execute(f"SELECT {MEDIA_COLS} FROM media ORDER BY id DESC")]


@app.get("/media/{media_id}")
def get_media(media_id: int):
    with connect() as conn:
        r = conn.execute(f"SELECT {MEDIA_COLS} FROM media WHERE id=%s", (media_id,)).fetchone()
    if not r:
        raise HTTPException(404)
    return _media_row(r)


@app.get("/media/{media_id}/file")
def media_file(media_id: int):
    """FileResponse supports HTTP Range requests, so ExoPlayer can seek without downloading everything."""
    with connect() as conn:
        r = conn.execute("SELECT path FROM media WHERE id=%s", (media_id,)).fetchone()
    if not r or not Path(r[0]).is_file():
        raise HTTPException(404)
    return FileResponse(r[0])


@app.get("/media/{media_id}/transcript")
def transcript(media_id: int):
    """Non-overlapping segments for a synced transcript view (built from word timestamps)."""
    with connect() as conn:
        rows = conn.execute("SELECT words FROM chunks WHERE media_id=%s ORDER BY idx", (media_id,)).fetchall()
    seen_until, words = -1, []
    for (ws,) in rows:  # chunks overlap; drop words we already emitted
        for w in ws or []:
            if w[0] > seen_until:
                words.append(w)
                seen_until = w[0]
    segments, cur = [], []
    for w in words:  # split into sentence-ish lines
        cur.append(w)
        if w[2].strip().endswith((".", "?", "!")) or (cur[-1][1] - cur[0][0]) > 15000:
            segments.append({"start_ms": cur[0][0], "end_ms": cur[-1][1], "text": "".join(x[2] for x in cur).strip()})
            cur = []
    if cur:
        segments.append({"start_ms": cur[0][0], "end_ms": cur[-1][1], "text": "".join(x[2] for x in cur).strip()})
    return segments


@app.delete("/media/{media_id}", status_code=204)
def delete_media(media_id: int):
    with connect() as conn:
        r = conn.execute("DELETE FROM media WHERE id=%s RETURNING path", (media_id,)).fetchone()
    if r:
        Path(r[0]).unlink(missing_ok=True)


# ---------- retrieval ----------
@app.get("/search")
def search(q: str, k: int = 5, media_id: int | None = None, mode: str = "hybrid", rerank: bool = True):
    if mode not in ("hybrid", "vector", "keyword"):
        raise HTTPException(400, "mode must be hybrid|vector|keyword")
    results = do_search(q, min(k, 20), media_id, mode, rerank)
    if rerank:  # reranker scores are calibrated: drop clearly irrelevant matches instead of showing junk
        results = [r for r in results if r["score"] >= settings.search_min_score]
    return results


class AskBody(BaseModel):
    question: str
    media_id: int | None = None
    k: int = 5


def _sse(event: str, data) -> str:
    return f"event: {event}\ndata: {json.dumps(data)}\n\n"


@app.post("/ask")
def ask(body: AskBody):
    """Server-Sent Events: `sources` first (so the UI can show chips immediately), then `token`s, then `done`."""
    overview = body.media_id is not None and is_overview_question(body.question)
    sources = [] if overview else do_search(body.question, body.k, body.media_id, "hybrid", rerank=True)

    def events():
        nonlocal sources
        if overview:
            # Whole-recording question: answer from the cached section outline instead of retrieval.
            sources = get_outline(body.media_id)
            if not sources:
                yield _sse("status", "Reading the whole recording (first time only)…")
                try:
                    sources = build_outline(
                        body.media_id, on_progress=lambda i, n: None
                    )
                except Exception as e:
                    yield _sse("error", {"message": f"LLM unavailable: {e}"})
                    return
        yield _sse("sources", sources)
        if not overview and (not sources or sources[0]["score"] < settings.answer_min_score):
            msg = "I couldn't find that in the recordings."
            yield _sse("token", msg)
            yield _sse("done", {"answer": msg, "cited": []})
            return
        answer = ""
        try:
            for tok in stream_answer(body.question, sources, overview=overview):
                answer += tok
                yield _sse("token", tok)
        except Exception as e:
            yield _sse("error", {"message": f"LLM unavailable: {e}"})
            return
        yield _sse("done", {"answer": answer, "cited": cited_indices(answer, len(sources))})

    return StreamingResponse(events(), media_type="text/event-stream", headers={"Cache-Control": "no-cache"})

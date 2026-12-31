"""Full pipeline: media file -> transcript -> chunks -> embeddings -> pgvector."""
import json
import logging
from pathlib import Path

from psycopg.types.json import Jsonb

from .chunking import chunk_words
from .config import settings
from .db import connect
from .embed import embed_passages
from .transcribe import Word, transcribe

log = logging.getLogger(__name__)


def create_media(title: str, path: Path) -> int:
    with connect() as conn:
        return conn.execute(
            "INSERT INTO media (title, path) VALUES (%s, %s) RETURNING id", (title, str(path))
        ).fetchone()[0]


def _status(conn, media_id: int, status: str, error: str | None = None):
    conn.execute("UPDATE media SET status=%s, error=%s, progress=NULL WHERE id=%s", (status, error, media_id))


def _progress_reporter(conn, media_id: int):
    """Whisper reports progress per segment (many per second); only act when the whole % changes."""
    last = {"pct": -1}

    def report(p: float):
        pct = int(p * 100)
        if pct == last["pct"]:
            return
        last["pct"] = pct
        conn.execute("UPDATE media SET progress=%s WHERE id=%s", (p, media_id))
        if pct % 5 == 0:
            log.info("media %s: transcribed %d%%", media_id, pct)

    return report


def index(conn, media_id: int, title: str, words: list[Word], duration: float) -> int:
    """Makes a transcript searchable. Returns the number of chunks."""
    chunks = chunk_words(words, settings.chunk_target_s, settings.chunk_overlap_s)
    # Contextual header: helps the embedding know what the chunk belongs to.
    vectors = embed_passages([f"{title}\n{c.text}" for c in chunks])

    with conn.transaction():
        conn.execute("DELETE FROM chunks WHERE media_id=%s", (media_id,))
        with conn.cursor() as cur:
            cur.executemany(
                "INSERT INTO chunks (media_id, idx, start_ms, end_ms, text, words, embedding)"
                " VALUES (%s,%s,%s,%s,%s,%s,%s)",
                [
                    (
                        media_id, k, int(c.start * 1000), int(c.end * 1000), c.text,
                        Jsonb([[int(w.start * 1000), int(w.end * 1000), w.text] for w in c.words]),
                        vec,
                    )
                    for k, (c, vec) in enumerate(zip(chunks, vectors))
                ],
            )
        conn.execute(
            "UPDATE media SET duration_ms=%s, status='ready', error=NULL, progress=NULL WHERE id=%s",
            (int(duration * 1000), media_id),
        )
    return len(chunks)


def ingest(media_id: int) -> None:
    with connect() as conn:
        title, path = conn.execute("SELECT title, path FROM media WHERE id=%s", (media_id,)).fetchone()
        try:
            _status(conn, media_id, "transcribing")
            conn.execute("UPDATE media SET progress=0 WHERE id=%s", (media_id,))
            words, duration = transcribe(Path(path), on_progress=_progress_reporter(conn, media_id))

            _status(conn, media_id, "indexing")
            count = index(conn, media_id, title, words, duration)
            log.info("media %s ready: %d chunks", media_id, count)
        except Exception as e:
            _status(conn, media_id, "failed", str(e)[:500])
            raise

"""Section outline: split a recording into ~8 time sections and summarize each once (cached in DB).

Retrieval can't answer "what are the main points?": no single chunk matches a whole-recording
question. Instead we answer those from this outline (map-reduce summarization: summarize parts,
then let the answer step combine them). Built in the background after ingestion, or on demand.
"""
import logging
import math
import re
import threading
from collections import defaultdict

from .answer import complete
from .db import connect

log = logging.getLogger(__name__)

SECTION_SYSTEM = (
    "Summarize this part of a recording's transcript in 2-3 sentences. Be specific: name the people, "
    "topics, examples and claims. Write in plain prose, no preamble, no bullet points."
)
_locks: dict[int, threading.Lock] = defaultdict(threading.Lock)
# Finished section summaries of a paused build, so resuming doesn't redo LLM work: {media_id: {idx: (s, e, text)}}
_partial: dict[int, dict[int, tuple]] = defaultdict(dict)


class OutlinePaused(Exception):
    """Raised when a background outline build yields to a higher-priority job."""

OVERVIEW_RX = re.compile(
    r"\b(summar|main (point|idea|topic|theme)s?|key (point|idea|takeaway|topic)s?|takeaways?|overview|"
    r"tl;?dr|gist|recap|outline|highlights|what (is|was) (this|it|the (video|talk|recording|episode)) about|"
    r"what (topics|things) (are|were|does|did))",
    re.IGNORECASE,
)


def is_overview_question(q: str) -> bool:
    return bool(OVERVIEW_RX.search(q))


def _plan_sections(chunks: list[tuple]) -> list[list[tuple]]:
    """Group consecutive chunks into sections of ~4 minutes (3-10 sections), so citations stay useful."""
    duration_s = (chunks[-1][1] - chunks[0][0]) / 1000
    n = max(math.ceil(duration_s / 240), 3)  # at least 3 so a summary can point to different moments
    n = max(1, min(10, n, len(chunks)))
    per = math.ceil(len(chunks) / n)
    return [chunks[i : i + per] for i in range(0, len(chunks), per)]


def get_outline(media_id: int) -> list[dict]:
    with connect() as conn:
        rows = conn.execute(
            "SELECT s.id, s.media_id, m.title, s.start_ms, s.end_ms, s.summary FROM sections s"
            " JOIN media m ON m.id = s.media_id WHERE s.media_id=%s ORDER BY s.idx",
            (media_id,),
        ).fetchall()
    return [
        dict(chunk_id=-r[0], media_id=r[1], title=r[2], start_ms=r[3], end_ms=r[4], text=r[5], score=1.0,
             match_ms=r[3], snippet=r[5])
        for r in rows
    ]


def build_outline(media_id: int, on_progress=None, should_pause=None) -> list[dict]:
    """Idempotent: returns the cached outline if another thread already built it.
    should_pause() is checked between sections; if true, raises OutlinePaused (progress is kept)."""
    with _locks[media_id]:
        if existing := get_outline(media_id):
            return existing
        with connect() as conn:
            chunks = conn.execute(
                "SELECT start_ms, end_ms, text FROM chunks WHERE media_id=%s ORDER BY idx", (media_id,)
            ).fetchall()
        if not chunks:
            return []
        sections = _plan_sections(chunks)
        done = _partial[media_id]
        for i, sec in enumerate(sections):
            if i in done:
                continue
            if should_pause and should_pause():
                raise OutlinePaused()
            if on_progress:
                on_progress(i, len(sections))
            text = " ".join(c[2] for c in sec)
            done[i] = (sec[0][0], sec[-1][1], complete(SECTION_SYSTEM, text))
            log.info("media %s: outline section %d/%d", media_id, i + 1, len(sections))
        summaries = [done[i] for i in range(len(sections))]
        with connect() as conn, conn.transaction():
            conn.execute("DELETE FROM sections WHERE media_id=%s", (media_id,))
            for i, (s, e, summ) in enumerate(summaries):
                conn.execute(
                    "INSERT INTO sections (media_id, idx, start_ms, end_ms, summary) VALUES (%s,%s,%s,%s,%s)",
                    (media_id, i, s, e, summ),
                )
        _partial.pop(media_id, None)
        return get_outline(media_id)

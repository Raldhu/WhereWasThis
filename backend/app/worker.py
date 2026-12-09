"""Tiny in-process job queue: one background thread ingests uploads one at a time.

Good enough for a single-user demo (and keeps us free of Redis/Celery). Ingestion is CPU-bound,
so running jobs one at a time is actually what we want on a laptop.
"""
import logging
import queue
import threading

from .db import connect
from .ingest import ingest
from .summarize import build_outline

log = logging.getLogger(__name__)
_jobs: "queue.Queue[tuple[str, int]]" = queue.Queue()


def enqueue(media_id: int) -> None:
    _jobs.put(("ingest", media_id))


def _loop() -> None:
    while True:
        kind, media_id = _jobs.get()
        try:
            if kind == "ingest":
                ingest(media_id)
                # Searchable now; the outline (for "summarize this") is built right after.
                _jobs.put(("outline", media_id))
            else:
                build_outline(media_id)
        except Exception:
            log.exception("%s failed for media %s", kind, media_id)


def start() -> None:
    # Re-queue anything interrupted by a restart.
    with connect() as conn:
        for (mid,) in conn.execute(
            "SELECT id FROM media WHERE status IN ('queued','transcribing','indexing') ORDER BY id"
        ):
            _jobs.put(("ingest", mid))
        for (mid,) in conn.execute(
            "SELECT id FROM media m WHERE status='ready'"
            " AND NOT EXISTS (SELECT 1 FROM sections s WHERE s.media_id=m.id) ORDER BY id DESC"
        ):
            _jobs.put(("outline", mid))
    threading.Thread(target=_loop, daemon=True, name="ingest-worker").start()

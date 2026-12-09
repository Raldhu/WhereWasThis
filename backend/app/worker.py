"""Tiny in-process job queue: one background thread runs jobs one at a time.

Two kinds of jobs, with priority:
  ingest  (transcribe + index an upload): what the user is waiting for, always runs first
  outline (section summaries for "summarize this"): background nice-to-have; yields to uploads
          between sections and resumes later without redoing finished sections.

Good enough for a single-user demo (no Redis/Celery). Jobs run one at a time on purpose: Whisper
and the LLM each already use every CPU core.
"""
import logging
import queue
import threading

from .db import connect
from .ingest import ingest
from .summarize import OutlinePaused, build_outline

log = logging.getLogger(__name__)
INGEST, OUTLINE = 0, 1  # lower = higher priority
_jobs: "queue.PriorityQueue[tuple[int, int, int]]" = queue.PriorityQueue()
_seq = 0
_seq_lock = threading.Lock()


def _put(kind: int, media_id: int) -> None:
    global _seq
    with _seq_lock:
        _seq += 1
        _jobs.put((kind, _seq, media_id))  # seq keeps FIFO order within the same priority


def enqueue(media_id: int) -> None:
    _put(INGEST, media_id)


def _ingest_waiting() -> bool:
    with _jobs.mutex:
        return any(job[0] == INGEST for job in _jobs.queue)


def _loop() -> None:
    while True:
        kind, _, media_id = _jobs.get()
        try:
            if kind == INGEST:
                ingest(media_id)
                # Searchable now; the outline (for "summarize this") is built afterwards.
                _put(OUTLINE, media_id)
            else:
                build_outline(media_id, should_pause=_ingest_waiting)
        except OutlinePaused:
            log.info("media %s: outline paused for an upload, will resume", media_id)
            _put(OUTLINE, media_id)
        except Exception:
            log.exception("%s failed for media %s", "ingest" if kind == INGEST else "outline", media_id)


def start() -> None:
    with connect() as conn:
        # Re-queue anything interrupted by a restart.
        for (mid,) in conn.execute(
            "SELECT id FROM media WHERE status IN ('queued','transcribing','indexing') ORDER BY id"
        ):
            _put(INGEST, mid)
        for (mid,) in conn.execute(
            "SELECT id FROM media m WHERE status='ready'"
            " AND NOT EXISTS (SELECT 1 FROM sections s WHERE s.media_id=m.id) ORDER BY id DESC"
        ):
            _put(OUTLINE, mid)
    threading.Thread(target=_loop, daemon=True, name="worker").start()

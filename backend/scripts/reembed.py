"""Re-embed every chunk with the current EMBED_MODEL (after switching models). No re-transcription.

Usage: python -m scripts.reembed
"""
from app.db import connect
from app.embed import embed_passages

with connect() as conn:
    media = conn.execute("SELECT id, title FROM media WHERE status='ready' ORDER BY id").fetchall()
    for mid, title in media:
        rows = conn.execute("SELECT id, text FROM chunks WHERE media_id=%s ORDER BY idx", (mid,)).fetchall()
        vecs = embed_passages([f"{title}\n{t}" for _, t in rows])
        with conn.transaction(), conn.cursor() as cur:
            cur.executemany("UPDATE chunks SET embedding=%s WHERE id=%s", [(v, cid) for (cid, _), v in zip(rows, vecs)])
        print(f"media {mid}: re-embedded {len(rows)} chunks")

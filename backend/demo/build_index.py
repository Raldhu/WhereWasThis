"""Fills the demo's database while its image is built, so the server starts ready to search."""
import json
from pathlib import Path

from app.db import connect, init_db
from app.ingest import create_media, index
from app.locate import sentences
from app.onnx_models import save_in_advance
from app.transcribe import Word

HERE = Path(__file__).parent

init_db()
for item in reversed(json.loads((HERE / "recordings.json").read_text())):  # the app lists the newest first
    transcript = json.loads((HERE / "transcripts" / f"{item['file']}.json").read_text())
    words = [Word(start / 1000, end / 1000, text) for start, end, text in transcript["words"]]
    media_id = create_media(item["title"], HERE / "recordings" / f"{item['file']}.mp3")
    with connect() as conn:
        chunks = index(conn, media_id, item["title"], words, transcript["duration_ms"] / 1000)
    print(f"{item['title']}: {chunks} chunks")
with connect() as conn:
    conn.execute("VACUUM ANALYZE")
    # Search compares the query with every sentence of the results. Doing the sentences now saves seconds per search.
    chunks = conn.execute("SELECT words FROM chunks").fetchall()
    save_in_advance(sorted({text for (words,) in chunks for _, _, text in sentences(words)}))

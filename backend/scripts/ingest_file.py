"""Usage: python -m scripts.ingest_file path/to/file.mp4 [--title "My talk"]"""
import argparse
import logging
import shutil
from pathlib import Path

from app.config import settings
from app.db import init_db
from app.ingest import create_media, ingest

logging.basicConfig(level=logging.INFO, format="%(asctime)s %(message)s")

p = argparse.ArgumentParser()
p.add_argument("file", type=Path)
p.add_argument("--title")
a = p.parse_args()

init_db()
dst_dir = Path(settings.media_dir)
dst_dir.mkdir(parents=True, exist_ok=True)
dst = dst_dir / a.file.name
if a.file.resolve() != dst.resolve():
    shutil.copy2(a.file, dst)
mid = create_media(a.title or a.file.stem, dst)
ingest(mid)
print(f"media_id={mid}")

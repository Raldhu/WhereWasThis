"""Adds a recording to the online demo: shrinks the audio and writes down every word with its time.
Needs the full backend's packages (Whisper), so it runs on your computer, not on the demo's server.

Usage: python -m demo.transcribe path/to/file.mp3 short-name    then add it to demo/recordings.json
"""
import json
import subprocess
import sys
from pathlib import Path

from app.transcribe import transcribe

HERE = Path(__file__).parent


def main(src: str, name: str) -> None:
    audio = HERE / "recordings" / f"{name}.mp3"
    # 32 kbit/s mono is plenty for speech: about 14 MB an hour.
    subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-i", src, "-vn", "-map_metadata", "-1",
                    "-ac", "1", "-ar", "22050", "-b:a", "32k", str(audio)], check=True)
    words, duration = transcribe(audio)
    out = {"duration_ms": int(duration * 1000),
           "words": [[int(w.start * 1000), int(w.end * 1000), w.text] for w in words]}
    (HERE / "transcripts" / f"{name}.json").write_text(json.dumps(out, ensure_ascii=False, separators=(",", ":")))
    print(f"{name}: {len(words)} words, {duration / 60:.1f} min, {audio.stat().st_size / 1e6:.1f} MB")


if __name__ == "__main__":
    main(*sys.argv[1:3])

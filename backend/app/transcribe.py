"""Audio extraction + Whisper transcription with word-level timestamps."""
import subprocess
import tempfile
from dataclasses import dataclass
from functools import lru_cache
from pathlib import Path

from .config import settings


@dataclass
class Word:
    start: float  # seconds
    end: float
    text: str


@lru_cache(maxsize=1)
def _model():
    from faster_whisper import WhisperModel
    return WhisperModel(settings.whisper_model, device="cpu", compute_type=settings.whisper_compute_type)


def extract_audio(src: Path, dst: Path) -> None:
    """Any audio/video -> 16 kHz mono WAV (what Whisper expects)."""
    subprocess.run(
        ["ffmpeg", "-y", "-loglevel", "error", "-i", str(src), "-vn", "-ac", "1", "-ar", "16000", str(dst)],
        check=True,
    )


def transcribe(src: Path, on_progress=None) -> tuple[list[Word], float]:
    """Returns (words, duration_seconds)."""
    with tempfile.TemporaryDirectory() as tmp:
        wav = Path(tmp) / "audio.wav"
        extract_audio(src, wav)
        segments, info = _model().transcribe(
            str(wav), word_timestamps=True, vad_filter=True, beam_size=5
        )
        words: list[Word] = []
        for seg in segments:  # generator: transcription happens lazily here
            for w in seg.words or []:
                words.append(Word(w.start, w.end, w.word))
            if on_progress and info.duration:
                on_progress(min(seg.end / info.duration, 1.0))
        return words, info.duration

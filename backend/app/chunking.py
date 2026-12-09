"""Group word timestamps into ~N-second chunks that end on sentence boundaries, with overlap."""
from dataclasses import dataclass

from .transcribe import Word

SENTENCE_END = (".", "?", "!")


@dataclass
class Chunk:
    start: float
    end: float
    words: list[Word]

    @property
    def text(self) -> str:
        return "".join(w.text for w in self.words).strip()


def chunk_words(words: list[Word], target_s: float = 45.0, overlap_s: float = 8.0) -> list[Chunk]:
    if not words:
        return []
    chunks: list[Chunk] = []
    i = 0
    n = len(words)
    while i < n:
        start = words[i].start
        j = i
        # grow until target length, then keep going to the next sentence end (hard cap 1.5x)
        while j < n:
            dur = words[j].end - start
            if dur >= target_s and words[j].text.strip().endswith(SENTENCE_END):
                break
            if dur >= target_s * 1.5:
                break
            j += 1
        j = min(j, n - 1)
        chunks.append(Chunk(start, words[j].end, words[i : j + 1]))
        if j == n - 1:
            break
        # next chunk starts overlap_s before this one ended (but always moves forward)
        next_i = j + 1
        while next_i - 1 > i + 1 and words[j].end - words[next_i - 1].start < overlap_s:
            next_i -= 1
        i = next_i
    return chunks

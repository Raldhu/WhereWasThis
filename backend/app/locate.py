"""Find the exact sentence inside each retrieved chunk that best matches the query.

Chunks are ~45 s long so that retrieval has enough context, but a result that says "0:08" and shows
a paragraph is a bad experience when the thing you searched for is said at 0:30. Using the stored
word timestamps we split each chunk into sentences, score them (embedding similarity + exact-term
bonus), and return `match_ms` (where to seek) and `snippet` (what to show).
"""
import re

import numpy as np

from .embed import embed_passages, embed_query

PRE_ROLL_MS = 1000  # start a moment before the sentence so the jump doesn't clip the first word
TERM_BONUS = 0.25


def _sentences(words: list) -> list[tuple[int, int, str]]:
    out, cur = [], []
    for w in words:
        cur.append(w)
        if w[2].strip().endswith((".", "?", "!")) or (cur[-1][1] - cur[0][0]) > 12000:
            out.append(cur)
            cur = []
    if cur:
        out.append(cur)
    return [(s[0][0], s[-1][1], "".join(x[2] for x in s).strip()) for s in out]


def locate(conn, q: str, results: list[dict]) -> list[dict]:
    if not results:
        return results
    rows = conn.execute(
        "SELECT id, words FROM chunks WHERE id = ANY(%s)", ([r["chunk_id"] for r in results],)
    ).fetchall()
    words_by_id = {cid: ws or [] for cid, ws in rows}

    per_result = [_sentences(words_by_id.get(r["chunk_id"], [])) for r in results]
    flat = [s[2] for sents in per_result for s in sents]
    if not flat:
        return results
    sims = embed_passages(flat) @ embed_query(q)
    terms = [t for t in re.findall(r"\w+", q.lower()) if len(t) >= 3]

    k = 0
    for r, sents in zip(results, per_result):
        if not sents:
            r["match_ms"], r["snippet"] = r["start_ms"], r["text"]
            continue
        scores = []
        for s in sents:
            low = s[2].lower()
            bonus = TERM_BONUS * (sum(t in low for t in terms) / len(terms)) if terms else 0.0
            scores.append(float(sims[k]) + bonus)
            k += 1
        best = int(np.argmax(scores))
        start, _, text = sents[best]
        # Very short sentence ("Babe Ruth?") reads better with its neighbour for context.
        if len(text.split()) < 8 and best + 1 < len(sents):
            text = f"{text} {sents[best + 1][2]}"
        r["match_ms"] = max(r["start_ms"], start - PRE_ROLL_MS)
        r["snippet"] = text
    return results

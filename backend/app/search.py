"""Retrieval: vector, keyword (full-text), and hybrid via Reciprocal Rank Fusion."""
from .config import settings
from .db import connect
from .embed import embed_query

COLS = "c.id, c.media_id, m.title, c.start_ms, c.end_ms, c.text"


def _rows(rows, score_idx=6):
    return [
        dict(chunk_id=r[0], media_id=r[1], title=r[2], start_ms=r[3], end_ms=r[4], text=r[5], score=float(r[score_idx]))
        for r in rows
    ]


def vector_search(conn, q: str, k: int, media_id: int | None):
    return _rows(conn.execute(
        f"SELECT {COLS}, 1 - (c.embedding <=> %(v)s) AS score FROM chunks c JOIN media m ON m.id=c.media_id"
        " WHERE (%(mid)s::bigint IS NULL OR c.media_id=%(mid)s) ORDER BY c.embedding <=> %(v)s LIMIT %(k)s",
        {"v": embed_query(q), "mid": media_id, "k": k},
    ).fetchall())


def keyword_search(conn, q: str, k: int, media_id: int | None):
    # websearch_to_tsquery ANDs every term, so a natural-language question almost never matches a chunk.
    # Rewrite top-level ANDs to OR (quoted phrases keep <->) and let ts_rank_cd favour chunks matching more terms.
    return _rows(conn.execute(
        f"SELECT {COLS}, ts_rank_cd(c.tsv, query) AS score"
        " FROM chunks c JOIN media m ON m.id=c.media_id, to_tsquery('english', replace(websearch_to_tsquery('english', %(q)s)::text, ' & ', ' | ')) query"
        " WHERE c.tsv @@ query AND (%(mid)s::bigint IS NULL OR c.media_id=%(mid)s)"
        " ORDER BY score DESC LIMIT %(k)s",
        {"q": q, "mid": media_id, "k": k},
    ).fetchall())


def hybrid_search(conn, q: str, k: int, media_id: int | None, rrf_k: int = 60):
    pool = max(k * 4, 20)
    fused: dict[int, dict] = {}
    for results in (vector_search(conn, q, pool, media_id), keyword_search(conn, q, pool, media_id)):
        for rank, r in enumerate(results):
            entry = fused.setdefault(r["chunk_id"], {**r, "score": 0.0})
            entry["score"] += 1.0 / (rrf_k + rank + 1)
    return sorted(fused.values(), key=lambda r: r["score"], reverse=True)[:k]


def _with_all_words(conn, q: str, results: list[dict]) -> set[int]:
    """Chunk IDs whose text contains every word of the query (in any form: "run" also finds "running")."""
    return {cid for (cid,) in conn.execute(
        "SELECT id FROM chunks WHERE id = ANY(%s) AND tsv @@ websearch_to_tsquery('english', %s)",
        ([r["chunk_id"] for r in results], q),
    )}


def _once_per_moment(results: list[dict]) -> list[dict]:
    """Chunks overlap, so one sentence can be found twice. Results are best first: keep the first."""
    kept: list[dict] = []
    for r in results:
        start = r.get("match_ms", r["start_ms"])
        if not any(k["media_id"] == r["media_id"] and abs(k.get("match_ms", k["start_ms"]) - start) < 2000 for k in kept):
            kept.append(r)
    return kept


MODES = {"vector": vector_search, "keyword": keyword_search, "hybrid": hybrid_search}


def search(q: str, k: int = 5, media_id: int | None = None, mode: str = "hybrid", rerank: bool = False,
           locate: bool = True, min_score: float | None = None):
    """mode picks the first-stage retriever; rerank re-scores a wider candidate pool with a cross-encoder;
    locate pins each result to the exact matching sentence (match_ms + snippet);
    min_score (needs rerank) drops irrelevant results. The reranker is trained on questions and scores a
    bare word like "laptop" near 0 even where it was said, so chunks with all the words are kept anyway."""
    from .locate import locate as do_locate
    from .rerank import rerank as do_rerank

    with connect() as conn:
        if rerank:
            pool = max(settings.rerank_candidates, k) if settings.rerank_candidates else max(k * 4, 20)
            results = do_rerank(q, MODES[mode](conn, q, pool, media_id))
            if min_score is not None:  # before cutting to k, or irrelevant results could push the exact words out
                exact = _with_all_words(conn, q, results)
                results = [r for r in results if r["score"] >= min_score or r["chunk_id"] in exact]
            results = results[:k]
        else:
            results = MODES[mode](conn, q, k, media_id)
        return _once_per_moment(do_locate(conn, q, results)) if locate else results

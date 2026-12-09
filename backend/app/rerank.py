"""Cross-encoder reranking: scores (query, chunk) pairs jointly — slower but much more precise than embeddings."""
from functools import lru_cache

from .config import settings


@lru_cache(maxsize=1)
def _model():
    from sentence_transformers import CrossEncoder
    return CrossEncoder(settings.rerank_model, device="cpu")


def rerank(q: str, results: list[dict], k: int) -> list[dict]:
    if not results:
        return []
    import torch
    # Force a sigmoid so every reranker gives a 0..1 relevance (some models output raw logits).
    scores = _model().predict([(q, r["text"]) for r in results], activation_fn=torch.nn.Sigmoid())
    for r, s in zip(results, scores):
        r["retrieval_score"], r["score"] = r["score"], float(s)
    return sorted(results, key=lambda r: r["score"], reverse=True)[:k]

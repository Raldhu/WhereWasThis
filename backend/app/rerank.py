"""Cross-encoder reranking: scores (query, chunk) pairs jointly — slower but much more precise than embeddings."""
from functools import lru_cache

from . import onnx_models
from .config import settings


@lru_cache(maxsize=1)
def _model():
    from sentence_transformers import CrossEncoder
    return CrossEncoder(settings.rerank_model, device="cpu")


def rerank(q: str, results: list[dict]) -> list[dict]:
    if not results:
        return []
    pairs = [(q, r["text"]) for r in results]
    if settings.onnx_dir:
        scores = onnx_models.relevance(pairs)
    else:
        import torch
        # Force a sigmoid so every reranker gives a 0..1 relevance (some models output raw logits).
        scores = _model().predict(pairs, activation_fn=torch.nn.Sigmoid())
    for r, s in zip(results, scores):
        r["retrieval_score"], r["score"] = r["score"], float(s)
    return sorted(results, key=lambda r: r["score"], reverse=True)

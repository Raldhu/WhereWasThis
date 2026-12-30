from functools import lru_cache

import numpy as np

from . import onnx_models
from .config import settings

# Some embedding models were trained with instruction prefixes; using them noticeably improves retrieval.
#   e5:  "query: ..." / "passage: ..."      bge (English): prefix on queries only
def _prefixes() -> tuple[str, str]:
    name = settings.embed_model.lower()
    if "e5" in name:
        return "query: ", "passage: "
    if "bge" in name and "m3" not in name:
        return "Represent this sentence for searching relevant passages: ", ""
    return "", ""


@lru_cache(maxsize=1)
def _model():
    from sentence_transformers import SentenceTransformer
    return SentenceTransformer(settings.embed_model, device="cpu")


def embed_passages(texts: list[str]) -> np.ndarray:
    p = _prefixes()[1]
    if settings.onnx_dir:
        return onnx_models.embed([p + t for t in texts])
    return _model().encode([p + t for t in texts], batch_size=32, normalize_embeddings=True, show_progress_bar=False)


def embed_query(q: str) -> np.ndarray:
    if settings.onnx_dir:
        return onnx_models.embed([_prefixes()[0] + q])[0]
    return _model().encode(_prefixes()[0] + q, normalize_embeddings=True)

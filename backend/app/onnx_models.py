"""Small ONNX versions of the two search models, for a server with too little memory for PyTorch.

Expects <onnx_dir>/embed and <onnx_dir>/rerank, each with model.onnx and tokenizer.json.
"""
from functools import lru_cache
from pathlib import Path

import numpy as np

from .config import settings

MAX_TOKENS = {"embed": 256, "rerank": 512}


@lru_cache(maxsize=None)
def _load(name: str):
    import onnxruntime as ort
    from tokenizers import Tokenizer

    folder = Path(settings.onnx_dir) / name
    options = ort.SessionOptions()
    options.intra_op_num_threads = 1
    options.enable_cpu_mem_arena = False  # give memory back after every run
    session = ort.InferenceSession(str(folder / "model.onnx"), options, providers=["CPUExecutionProvider"])
    tokenizer = Tokenizer.from_file(str(folder / "tokenizer.json"))
    tokenizer.enable_truncation(MAX_TOKENS[name])
    tokenizer.no_padding()
    return session, tokenizer


def _run(name: str, text) -> np.ndarray:
    """One text (or pair) at a time: on one processor, padding a batch to equal lengths costs more than it saves."""
    session, tokenizer = _load(name)
    row = tokenizer.encode(*text) if isinstance(text, tuple) else tokenizer.encode(text)
    inputs = {"input_ids": row.ids, "attention_mask": row.attention_mask, "token_type_ids": row.type_ids}
    wanted = {i.name for i in session.get_inputs()}
    return session.run(None, {k: np.array([v], dtype=np.int64) for k, v in inputs.items() if k in wanted})[0][0]


@lru_cache(maxsize=1)
def _made_in_advance() -> dict[str, np.ndarray]:
    if not Path(settings.embed_cache).is_file():
        return {}
    with np.load(settings.embed_cache) as saved:
        return dict(zip(saved["texts"].tolist(), saved["vectors"]))


def save_in_advance(texts: list[str]) -> None:
    np.savez(settings.embed_cache, texts=np.array(texts), vectors=embed(texts))
    _made_in_advance.cache_clear()


def embed(texts: list[str]) -> np.ndarray:
    """Average of the word vectors, scaled to length 1 (what sentence-transformers does for this model)."""
    made = _made_in_advance()
    out = []
    for text in texts:
        vector = made.get(text)
        if vector is None:
            total = _run("embed", text).mean(axis=0)
            vector = total / np.linalg.norm(total)
        out.append(vector)
    return np.stack(out)


def relevance(pairs: list[tuple[str, str]]) -> np.ndarray:
    """0 to 1 for each (query, passage)."""
    return np.array([1 / (1 + np.exp(-_run("rerank", pair)[0])) for pair in pairs])

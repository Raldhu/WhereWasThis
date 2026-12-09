"""RAG answer generation with citations, streamed token-by-token from Ollama."""
import json
import re
from collections.abc import Iterator

import httpx

from .config import settings

SYSTEM = """You answer questions about audio/video recordings using ONLY the numbered transcript excerpts provided.
Rules:
- Cite every claim with the excerpt number in square brackets, like [1] or [2][3].
- If the excerpts do not contain the answer, reply exactly: "I couldn't find that in the recordings."
- Be concise: 1-4 sentences. Do not mention "excerpts"; talk about what was said."""


OVERVIEW_SYSTEM = """You are given short summaries of consecutive sections of ONE recording, in order, numbered [1], [2], ...
Answer the user's request about the recording as a whole (summary, main points, takeaways, topics) using ONLY these summaries.
Rules:
- Cite the section number(s) for every point, like [2] or [3][4].
- For "main points"/"takeaways" use a short bulleted list (3-7 bullets). For a summary use one short paragraph.
- Do not mention "sections" or "summaries"; talk about what the recording covers."""


def _fmt_ts(ms: int) -> str:
    s = ms // 1000
    return f"{s // 3600}:{s // 60 % 60:02d}:{s % 60:02d}" if s >= 3600 else f"{s // 60}:{s % 60:02d}"


def build_prompt(question: str, sources: list[dict]) -> str:
    blocks = [
        f"[{i}] ({s['title']} @ {_fmt_ts(s['start_ms'])})\n{s['text']}" for i, s in enumerate(sources, 1)
    ]
    return "Transcript excerpts:\n\n" + "\n\n".join(blocks) + f"\n\nQuestion: {question}"


def stream_answer(question: str, sources: list[dict], overview: bool = False) -> Iterator[str]:
    system = OVERVIEW_SYSTEM if overview else SYSTEM
    payload = {
        "model": settings.llm_model,
        "stream": True,
        "think": False,  # qwen3 is a reasoning model; skip the hidden thinking for speed
        "options": {"temperature": 0.2},
        "messages": [
            {"role": "system", "content": system},
            # "/no_think" is qwen3's soft switch; older Ollama builds ignore the "think" flag above.
            {"role": "user", "content": build_prompt(question, sources) + ("\n/no_think" if _is_reasoner() else "")},
        ],
    }
    with httpx.stream("POST", f"{settings.ollama_url}/api/chat", json=payload, timeout=300) as r:
        r.raise_for_status()
        yield from _strip_thinking(_tokens(r), active=_is_reasoner())


def complete(system: str, user: str, max_tokens: int = 200) -> str:
    """One-shot (non-streaming) LLM call; used for background section summaries."""
    payload = {
        "model": settings.llm_model,
        "stream": False,
        "think": False,
        "options": {"temperature": 0.2, "num_predict": max_tokens, "num_ctx": 8192},
        "messages": [
            {"role": "system", "content": system},
            {"role": "user", "content": user + ("\n/no_think" if _is_reasoner() else "")},
        ],
    }
    r = httpx.post(f"{settings.ollama_url}/api/chat", json=payload, timeout=600)
    r.raise_for_status()
    text = r.json()["message"]["content"]
    return "".join(_strip_thinking(iter([text]), active=_is_reasoner())).strip()


def _is_reasoner() -> bool:
    name = settings.llm_model.lower()
    return "instruct" not in name and any(m in name for m in ("qwen3", "deepseek-r1"))


def _tokens(r) -> Iterator[str]:
    for line in r.iter_lines():
        if not line:
            continue
        msg = json.loads(line)
        if tok := msg.get("message", {}).get("content"):
            yield tok
        if msg.get("done"):
            break


def _strip_thinking(tokens: Iterator[str], active: bool) -> Iterator[str]:
    """Reasoning models may emit '...thinking...</think>' before the answer: hold tokens until the
    closing tag, drop everything before it, then stream normally. If no tag ever comes, flush at the end."""
    if not active:
        yield from tokens
        return
    buf, started = "", False
    for tok in tokens:
        if buf is not None:
            buf += tok
            if "</think>" not in buf:
                continue
            tok, buf = buf.split("</think>", 1)[1], None
        if not started:  # drop leading whitespace before the real answer
            tok = tok.lstrip()
            started = bool(tok)
        if tok:
            yield tok
    if buf:
        yield buf.strip()


def cited_indices(answer: str, n_sources: int) -> list[int]:
    """1-based source numbers the model actually cited (ignoring hallucinated numbers)."""
    nums = {int(m) for m in re.findall(r"\[(\d+)\]", answer)}
    return sorted(i for i in nums if 1 <= i <= n_sources)

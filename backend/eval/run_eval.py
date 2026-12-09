"""Retrieval eval: hit@k + MRR across retrieval configs, plus "no-answer" rejection.

A question is a HIT at rank r if the r-th result is from the right media and its time range overlaps
[start_s, end_s]. Questions with start_s = null have no answer: we check the top rerank score stays
below ANSWER_MIN_SCORE (i.e. the API would correctly say "not found").

Usage: python -m eval.run_eval eval/questions.json
"""
import json
import sys
import time

from app.config import settings
from app.search import search

CONFIGS = [
    ("vector", False), ("keyword", False), ("hybrid", False),
    ("vector", True), ("hybrid", True),
]
K = 5


def is_hit(r, item):
    return (
        r["media_id"] == item["media_id"]
        and r["start_ms"] <= item["end_s"] * 1000
        and r["end_ms"] >= item["start_s"] * 1000
    )


def main(path):
    items = json.load(open(path))
    answerable = [i for i in items if i["start_s"] is not None]
    unanswerable = [i for i in items if i["start_s"] is None]
    print(f"{len(answerable)} answerable, {len(unanswerable)} no-answer questions\n")
    print(f"{'config':<18}{'hit@1':>7}{'hit@3':>7}{'hit@5':>7}{'MRR':>7}{'ms/q':>8}{'no-ans ok':>11}")
    for mode, rr in CONFIGS:
        hits = {1: 0, 3: 0, 5: 0}
        mrr, t0 = 0.0, time.perf_counter()
        for item in answerable:
            res = search(item["q"], K, None, mode, rr, locate=False)
            rank = next((i + 1 for i, r in enumerate(res) if is_hit(r, item)), None)
            if rank:
                mrr += 1 / rank
                for k in hits:
                    hits[k] += rank <= k
        ms = (time.perf_counter() - t0) * 1000 / max(len(answerable), 1)
        n = max(len(answerable), 1)
        no_ans = "-"
        if rr and unanswerable:  # only rerank scores are calibrated enough to threshold
            ok = sum(
                (not (res := search(i["q"], 1, None, mode, True, locate=False))) or res[0]["score"] < settings.answer_min_score
                for i in unanswerable
            )
            no_ans = f"{ok}/{len(unanswerable)}"
        name = f"{mode}{'+rerank' if rr else ''}"
        print(f"{name:<18}{hits[1]/n:>7.2f}{hits[3]/n:>7.2f}{hits[5]/n:>7.2f}{mrr/n:>7.2f}{ms:>8.0f}{no_ans:>11}")


if __name__ == "__main__":
    main(sys.argv[1] if len(sys.argv) > 1 else "eval/questions.example.json")

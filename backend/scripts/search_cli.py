"""Usage: python -m scripts.search_cli "where did they talk about X" [--mode hybrid|vector|keyword]"""
import argparse

from app.search import search

p = argparse.ArgumentParser()
p.add_argument("q")
p.add_argument("--mode", default="hybrid")
p.add_argument("-k", type=int, default=5)
a = p.parse_args()
for r in search(a.q, a.k, mode=a.mode):
    s = r["start_ms"] // 1000
    print(f"[{s // 60:02d}:{s % 60:02d}] ({r['score']:.3f}) {r['title']}: {r['text'][:160]}")

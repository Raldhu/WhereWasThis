from pydantic_settings import BaseSettings, SettingsConfigDict


class Settings(BaseSettings):
    model_config = SettingsConfigDict(env_file=".env", extra="ignore")

    database_url: str = "postgresql://www:www@localhost:5433/wherewasthis"
    whisper_model: str = "small"          # tiny/base/small/medium, or distil-*; small is a good CPU tradeoff
    whisper_compute_type: str = "int8"    # int8 on CPU keeps RAM low
    embed_model: str = "intfloat/multilingual-e5-small"  # 100 languages incl. Hindi; 384-dim
    embed_dim: int = 384
    media_dir: str = "data/media"
    chunk_target_s: float = 45.0          # target chunk length
    chunk_overlap_s: float = 8.0          # carried-over context between chunks
    rerank_model: str = "cross-encoder/mmarco-mMiniLMv2-L12-H384-v1"  # multilingual cross-encoder, CPU-friendly
    ollama_url: str = "http://localhost:11434"
    llm_model: str = "qwen3:4b-instruct"   # non-thinking variant: much faster on CPU
    search_min_score: float = 0.08        # hide search results the reranker considers irrelevant, unless they contain every word
    answer_min_score: float = 0.08        # below this rerank score we say "not found" instead of guessing

    # The online demo (see demo/README.md)
    demo: bool = False                    # read-only: no uploads, no deleting, no LLM
    onnx_dir: str = ""                    # folder with small ONNX models to use instead of PyTorch
    embed_cache: str = ""                 # file with embeddings made in advance (only used with onnx_dir)
    rerank_candidates: int = 0            # how many chunks to rerank; 0 means 4 per result, at least 20


settings = Settings()

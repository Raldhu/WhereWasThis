import psycopg
from pgvector.psycopg import register_vector

from .config import settings

SCHEMA = f"""
CREATE EXTENSION IF NOT EXISTS vector;

CREATE TABLE IF NOT EXISTS media (
    id          BIGSERIAL PRIMARY KEY,
    title       TEXT NOT NULL,
    path        TEXT NOT NULL,
    duration_ms BIGINT,
    status      TEXT NOT NULL DEFAULT 'queued',  -- queued|transcribing|indexing|ready|failed
    error       TEXT,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS chunks (
    id        BIGSERIAL PRIMARY KEY,
    media_id  BIGINT NOT NULL REFERENCES media(id) ON DELETE CASCADE,
    idx       INT NOT NULL,
    start_ms  BIGINT NOT NULL,
    end_ms    BIGINT NOT NULL,
    text      TEXT NOT NULL,
    words     JSONB,                                   -- [[start_ms, end_ms, word], ...] for precise seeking
    embedding vector({settings.embed_dim}) NOT NULL,
    tsv       tsvector GENERATED ALWAYS AS (to_tsvector('english', text)) STORED
);

ALTER TABLE media ADD COLUMN IF NOT EXISTS progress REAL;  -- 0..1 while transcribing

CREATE TABLE IF NOT EXISTS sections (
    id        BIGSERIAL PRIMARY KEY,
    media_id  BIGINT NOT NULL REFERENCES media(id) ON DELETE CASCADE,
    idx       INT NOT NULL,
    start_ms  BIGINT NOT NULL,
    end_ms    BIGINT NOT NULL,
    summary   TEXT NOT NULL
);

CREATE INDEX IF NOT EXISTS chunks_embedding_hnsw ON chunks USING hnsw (embedding vector_cosine_ops);
CREATE INDEX IF NOT EXISTS chunks_tsv_gin ON chunks USING gin (tsv);
CREATE INDEX IF NOT EXISTS chunks_media ON chunks (media_id, idx);
"""


def connect() -> psycopg.Connection:
    conn = psycopg.connect(settings.database_url, autocommit=True)
    register_vector(conn)
    return conn


def init_db() -> None:
    with psycopg.connect(settings.database_url, autocommit=True) as conn:
        conn.execute(SCHEMA)

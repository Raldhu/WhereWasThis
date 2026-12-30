# syntax=docker/dockerfile:1
# The online demo in one container: Postgres with the recordings already indexed, small search models, and the API.
# From the backend folder:
#   docker build -f demo/Dockerfile -t wherewasthis-demo . && docker run --rm -p 8000:8000 wherewasthis-demo

FROM pgvector/pgvector:pg16
RUN apt-get update && apt-get install -y --no-install-recommends python3 python3-venv && rm -rf /var/lib/apt/lists/*
WORKDIR /srv

COPY demo/requirements.txt demo/
RUN python3 -m venv /venv && /venv/bin/pip install --no-cache-dir -r demo/requirements.txt

# English-only models, 21 MB each, fixed to one version.
ARG HF=https://huggingface.co
ARG EMBED=sentence-transformers/all-MiniLM-L6-v2/resolve/1110a243fdf4706b3f48f1d95db1a4f5529b4d41
ARG RERANK=cross-encoder/ms-marco-MiniLM-L6-v2/resolve/233902d25c440f23af6f7d6e94d2946bac0bee0a
ADD --checksum=sha256:b941bf19f1f1283680f449fa6a7336bb5600bdcd5f84d10ddc5cd72218a0fd21 $HF/$EMBED/onnx/model_quint8_avx2.onnx /models/embed/model.onnx
ADD --checksum=sha256:be50c3628f2bf5bb5e3a7f17b1f74611b2561a3a27eeab05e5aa30f411572037 $HF/$EMBED/tokenizer.json /models/embed/tokenizer.json
ADD --checksum=sha256:c80a8b34256ea453093d612e3ac48d3d965a0c0a48c7906709af8b8e28461bf9 $HF/$RERANK/onnx/model_quint8_avx2.onnx /models/rerank/model.onnx
ADD --checksum=sha256:d241a60d5e8f04cc1b2b3e9ef7a4921b27bf526d9f6050ab90f9267a1f9e5c66 $HF/$RERANK/tokenizer.json /models/rerank/tokenizer.json
RUN chmod -R a+rX /models

COPY app/ app/
COPY demo/ demo/

ENV DEMO=true ONNX_DIR=/models EMBED_MODEL=all-MiniLM-L6-v2 EMBED_CACHE=/srv/index/sentences.npz RERANK_CANDIDATES=10 \
    PGDATA=/srv/index/db DATABASE_URL="postgresql://postgres@/wherewasthis?host=/tmp" \
    PYTHONUNBUFFERED=1 PYTHONPATH=/srv
RUN mkdir -p "$PGDATA" && chown -R postgres /srv/index && /venv/bin/python -m compileall -q app
USER postgres
# Only this container can reach the database (no network, just a socket), and its data comes with the image.
RUN initdb -A trust --locale=C.UTF-8 > /dev/null \
  && printf '%s\n' "listen_addresses = ''" "unix_socket_directories = '/tmp'" "shared_buffers = 16MB" \
       "max_connections = 45" "max_parallel_workers_per_gather = 0" "jit = off" "autovacuum = off" "fsync = off" >> "$PGDATA/postgresql.conf" \
  && pg_ctl -w start > /dev/null && createdb -h /tmp wherewasthis \
  && /venv/bin/python -m demo.build_index && pg_ctl -w stop > /dev/null

EXPOSE 8000
ENTRYPOINT []
CMD ["sh", "-c", "pg_ctl -w start > /dev/null && exec /venv/bin/uvicorn app.main:app --host 0.0.0.0 --port ${PORT:-8000}"]

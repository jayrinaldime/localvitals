# syntax=docker/dockerfile:1
FROM python:3.12-slim AS runtime

ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1 \
    PIP_NO_CACHE_DIR=1

# Install runtime D-Bus libraries required by bleak on Linux BlueZ
RUN apt-get update \
    && apt-get install -y --no-install-recommends dbus libdbus-1-3 tzdata \
    && rm -rf /var/lib/apt/lists/*

# Install uv for deterministic lockfile installation
COPY --from=ghcr.io/astral-sh/uv:0.7.12 /uv /usr/local/bin/uv

WORKDIR /app

# Copy workspace metadata & only the packages needed by sync-server (no fastapi/uvicorn)
COPY pyproject.toml uv.lock README.md ./
COPY core/pyproject.toml ./core/pyproject.toml
COPY core/src/ ./core/src/
COPY cli/pyproject.toml ./cli/pyproject.toml
COPY web_dashboard/pyproject.toml ./web_dashboard/pyproject.toml
COPY sync_server/pyproject.toml ./sync_server/pyproject.toml
COPY sync_server/src/ ./sync_server/src/

# Install locked runtime dependencies for sync-server only
RUN uv sync --frozen --no-dev --package sync-server

ENV PATH="/app/.venv/bin:$PATH" \
    WATCH_DB_PATH="/app/data/watch_health.db" \
    WATCH_BACKUP_DIR="/app/data/backups" \
    WATCH_HEARTBEAT_PATH="/tmp/watch_sync_heartbeat"

HEALTHCHECK --interval=60s --timeout=10s --start-period=45s --retries=3 \
    CMD python -c "import os, time, sys; p=os.environ.get('WATCH_HEARTBEAT_PATH','/tmp/watch_sync_heartbeat'); sys.exit(0 if os.path.exists(p) and (time.time()-int(open(p).read().strip())) < 900 else 1)"

CMD ["sync-server"]

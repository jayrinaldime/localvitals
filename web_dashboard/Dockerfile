# syntax=docker/dockerfile:1

# --- Stage 1: Build React + Vite + ECharts static SPA ---
FROM node:22-slim AS frontend-builder

WORKDIR /frontend
COPY web_dashboard/frontend/package.json web_dashboard/frontend/package-lock.json* ./
RUN if [ -f package-lock.json ]; then npm ci; else npm install; fi

COPY web_dashboard/frontend/ ./
RUN npm run build

# --- Stage 2: Python FastAPI backend serving API + built SPA ---
FROM python:3.12-slim AS runtime

ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1 \
    PIP_NO_CACHE_DIR=1

RUN apt-get update \
    && apt-get install -y --no-install-recommends tzdata \
    && rm -rf /var/lib/apt/lists/*

COPY --from=ghcr.io/astral-sh/uv:0.7.12 /uv /usr/local/bin/uv

WORKDIR /app

# Copy workspace metadata & only the packages needed by web-dashboard (no paho-mqtt)
COPY pyproject.toml uv.lock README.md ./
COPY core/pyproject.toml ./core/pyproject.toml
COPY core/src/ ./core/src/
COPY cli/pyproject.toml ./cli/pyproject.toml
COPY cli/src/ ./cli/src/
COPY web_dashboard/pyproject.toml ./web_dashboard/pyproject.toml
COPY web_dashboard/backend/src/ ./web_dashboard/backend/src/
COPY sync_server/pyproject.toml ./sync_server/pyproject.toml
COPY --from=frontend-builder /frontend/dist ./web_dashboard/frontend/dist

RUN uv sync --frozen --no-dev --package web-dashboard

ENV PATH="/app/.venv/bin:$PATH" \
    WATCH_DB_URL="sqlite:////app/data/watch_health.db" \
    WATCH_VIZ_HOST="0.0.0.0" \
    WATCH_VIZ_PORT="8765" \
    WATCH_VIZ_DIST="/app/web_dashboard/frontend/dist"

EXPOSE 8765

HEALTHCHECK --interval=60s --timeout=5s --start-period=20s --retries=3 \
    CMD python -c "import urllib.request, sys; sys.exit(0 if urllib.request.urlopen('http://127.0.0.1:8765/').status == 200 else 1)"

CMD ["web-dashboard", "--host", "0.0.0.0", "--port", "8765"]

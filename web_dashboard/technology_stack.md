# Technology Stack & Code Quality Guide: Watch Health Visualization (`watch-viz`)

> **Status:** Implemented v1.0  
> **Date:** 2026-11-29  
> **Companion Docs:** [`prd.md`](./prd.md) · [`architectural_design.md`](./architectural_design.md) · [`design.md`](./design.md)  
> **Parent Stack Reference:** [`../decisions.md`](../decisions.md) (`D-004`, `D-005`, `D-006`)

---

## 1. Guiding Constraints

Every technology choice in `web_dashboard/` follows four project constraints:
1. **Snappy UX & Fast Dev Loop:** Sub-50 ms API responses, 60 fps Canvas charts, millisecond linting/formatting, and instant HMR.
2. **100% Local & Zero Telemetry:** Bound strictly to `127.0.0.1`, all frontend assets/fonts bundled offline, zero external CDNs.
3. **Reuse Existing Parent Stack:** Share `core.db.models` (SQLAlchemy 2.x) and `WATCH_DB_URL` directly so there is zero schema duplication and full DB portability (SQLite today, PostgreSQL/MySQL anytime).
4. **Keep Host macOS Clean:** Use only runtimes already present on the host (`uv` + Python 3.12, `bun` / `node` v24) — zero `brew install` or global system packages.

---

## 2. Runtime & Package Management

| Layer | Runtime / Manager | Version / Notes |
| --- | --- | --- |
| **Backend (Python)** | `uv` + Python `>=3.11` (host `3.12`) | Pinned exact versions in `pyproject.toml` / `uv.lock`, matching `D-004`. |
| **Frontend (JS/TS)** | `bun` (or `npm` on Node `v24`) | Fast local installs & script execution; lockfile committed in `web_dashboard/frontend/`. |

---

## 3. Backend Technology Stack (`web_dashboard/backend/`)

| Layer | Technology | Why We Chose It | Alternatives Considered |
| --- | --- | --- | --- |
| **Web Framework** | **FastAPI** | Native Pydantic v2 serialization, automatic OpenAPI docs, async-ready, tiny overhead, clean dependency injection for read-only DB sessions. | Flask (manual validation), Node/Express (would duplicate SQLAlchemy schema & Python analytics). |
| **ASGI Server** | **Uvicorn** | Lightweight, fast local server; serves both `/api/v1/*` and the compiled static SPA (`frontend/dist/`) in a single command (`watch-viz`). | Gunicorn (unnecessary for single-user localhost). |
| **ORM & DB Access** | **SQLAlchemy 2.x** (`2.1.9`, shared from parent) | Direct reuse of [`core/src/core/db/models.py`](../core/src/core/db/models.py); SQLite WAL read-only mode (`PRAGMA query_only = ON`) avoids locking `watchctl sync`. | Raw `sqlite3` SQL (loses PostgreSQL/MySQL portability). |
| **Validation & Schemas** | **Pydantic v2** (`2.14.4`, shared from parent) | Strict typed API response contracts (`schemas.py`) with fast Rust-backed JSON serialization. | Dataclasses (no runtime validation / OpenAPI). |
| **Analytics & Trends** | **Pandas** (`3.1.1`) + Python `math` / `statistics` | Already pinned in parent repo; clean rolling windows (SMA-7/30), 30-day baselines, OLS slopes, Z-score anomalies, and Pearson/Spearman correlations. | SciPy (heavy dependency unnecessary for OLS/Pearson/Spearman). |
| **Caching** | **In-Memory Sync-Aware LRU Cache** (`cachetools` or stdlib) | Keyed on `MAX(sync_runs.run_id)` + `MAX(energy_scores_5m.computed_utc)`; `< 1 ms` cache hits and automatic invalidation right after `watchctl sync`. | Redis (overkill for single-user local app). |

---

## 4. Frontend Technology Stack (`web_dashboard/frontend/`)

| Layer | Technology | Why We Chose It | Alternatives Considered |
| --- | --- | --- | --- |
| **UI Library** | **React 19** + **TypeScript 5.x** | Mature ecosystem, strict compile-time safety across API contracts, seamless integration with ECharts and TanStack Query. | Svelte/Solid (smaller charting/query ecosystem). |
| **Build Tool** | **Vite** | Sub-second dev startup, instant HMR, clean proxy to `127.0.0.1:8765`, tree-shaken static bundle for single-command production serving. | Webpack (slower, heavier config). |
| **Charting Engine** | **Apache ECharts (`echarts`, Canvas renderer)** | **Best fit for multi-chart health dashboards:** Canvas rendering keeps 60 fps on dense 5-min series & 365-day heatmaps; built-in `echarts.connect()` for synchronized intraday crosshairs; native range bars (SpO2, bedtime), calendar heatmaps, matrix heatmaps, custom Gantt hypnograms, and dataZoom. | Recharts / Victory (SVG-based, sluggish with linked dense charts); Chart.js (weaker heatmap/hypnogram & linked-axis support). |
| **Data Fetching & Client Cache** | **TanStack Query v5** | Enables `0 ms` timeframe switching (`Today` ↔ `7D` ↔ `30D` ↔ `1Y`) via client cache + idle/hover prefetching + `placeholderData: keepPreviousData` for flicker-free stepping. | Manual `fetch` + `useEffect` (boilerplate, no caching/prefetching). |
| **Styling** | **Tailwind CSS v4** | Zero-runtime utility CSS, fast dark-first health UI theming, tiny compiled CSS bundle, no external font/style CDN needed. | CSS-in-JS (runtime overhead), Bootstrap (generic look). |
| **Routing & Icons** | **React Router** + **Lucide React** | Clean URL-synced routes (`/`, `/trends`, `/device` with `?range=&date=`) and tree-shaken inline SVG icons (100% offline). | External icon fonts (offline/CSP violation). |

---

## 5. Linting, Formatting & Typechecking Toolchain

Yes — adding automated linting, formatting, and static typechecking across **TypeScript, CSS, HTML, and Python backend** is strongly recommended and cheap to enforce from Day 1. The toolchain below prioritizes **speed** (Rust-based tools where possible) and **minimal config overlap**.

### 5.1 Frontend (`web_dashboard/frontend/`): TypeScript, TSX, CSS & HTML

| Target | Tool | Role | Key Rules / Configuration |
| --- | --- | --- | --- |
| **TypeScript / TSX** | **`tsc --noEmit`** | Strict static typechecking | `strict: true`, `noUncheckedIndexedAccess: true`, `noUnusedLocals: true`, `noUnusedParameters: true`, `exactOptionalPropertyTypes: true`. |
| **TypeScript, TSX, JSON & CSS** | **Biome (`@biomejs/biome`)** | Unified linter + formatter (replaces ESLint + Prettier + Stylelint in one Rust binary) | Enforces consistent formatting (2-space indent, 100-char line width), React hooks rules, accessibility (`a11y`), no unused imports/vars, no `any` abuse, and **native CSS linting & formatting** (duplicate selectors, invalid properties, Tailwind v4 `@theme`/`@import` support). |
| **HTML (`index.html`)** | **`html-validate`** | Dedicated HTML5 & accessibility linter | Validates semantic structure, required `lang`/`title`/`meta` attributes, valid ARIA roles, and disallows inline event handlers or external CDN `<script>`/`<link>` tags (enforcing our offline-only rule). |
| **Frontend Tests** | **Vitest** | Fast Vite-native unit tests | Tests timeframe date math, URL state parsing, unit/format helpers, and chart option builders. |

> **Why Biome + `html-validate` instead of ESLint + Prettier + Stylelint?**  
> Biome lints and formats TypeScript, TSX, JSON, and CSS in a single `< 50 ms` pass with one config file (`biome.json`) and zero plugin version conflicts. Pairing it with lightweight `html-validate` gives complete coverage across **TS + CSS + HTML** without maintaining four separate overlapping toolchains.

### 5.2 Backend (`web_dashboard/backend/`): Python

| Target | Tool | Role | Key Rules / Configuration |
| --- | --- | --- | --- |
| **Python Formatting** | **Black** (`black==26.10.1`) | Deterministic code formatting | Matches parent repo `D-004` (`line-length = 100`), guaranteeing identical style across `src/`, `tests/`, `scripts/`, and `web_dashboard/backend/`. |
| **Python Linting & Imports** | **Ruff** (`ruff`) | Fast Rust-based linter & import sorter | Rule sets: `E`/`W` (pycodestyle), `F` (Pyflakes), `I` (isort), `B` (flake8-bugbear), `UP` (pyupgrade for Python 3.11+), `SIM` (simplify), `FAST` (FastAPI best practices), `S` (Bandit security checks, e.g., catching accidental SQL string interpolation). Configured with `line-length = 100` to stay 100% compatible with Black. |
| **Python Static Typing** | **Mypy** (`mypy`) | Static type checking | Validates FastAPI route signatures, Pydantic v2 schemas, SQLAlchemy 2.x `Mapped[...]` queries, and statistical analytics functions (`disallow_untyped_defs = true`, `warn_return_any = true`). |
| **Backend Tests & Perf** | **Pytest** (`pytest==9.2.0`) + **`httpx`** | Unit, API contract & latency tests | Runs FastAPI `TestClient` contract tests, statistical math verification, cache invalidation tests, and 365-day SQLite latency budget assertions (`< 20 ms` 30D, `< 50 ms` 1Y). |

---

## 6. Unified Quality Check Commands

Once scaffolded, every change can be verified with two fast commands (or a single combined check script):

```bash
# Backend checks (from repo root or web_dashboard/backend/)
uv run ruff check web_dashboard/backend
uv run black --check web_dashboard/backend
uv run mypy web_dashboard/backend/src/web_dashboard
uv run pytest web_dashboard/backend/tests -v

# Frontend checks (from web_dashboard/frontend/)
bun run check        # biome check . (lint + format for TS/TSX/JSON/CSS)
bun run lint:html    # html-validate index.html
bun run typecheck    # tsc --noEmit
bun run test         # vitest run
```

---

## 7. Full Stack Summary Matrix

| Domain | Core Libraries | Quality / Verification Tools |
| --- | --- | --- |
| **Database** | SQLite 3 (WAL, `query_only=ON`) via SQLAlchemy 2.x (`core.db.models`) | Schema-enforced PK/CHECK constraints, read-only pragma tests |
| **Backend API** | Python 3.12, FastAPI, Uvicorn, Pydantic v2, Pandas | `ruff`, `black`, `mypy`, `pytest` + `httpx` |
| **Frontend App** | React 19, TypeScript 5, Vite, Tailwind CSS v4, Apache ECharts (Canvas), TanStack Query v5 | `@biomejs/biome` (TS/TSX/JSON/CSS), `html-validate` (HTML), `tsc --noEmit`, `vitest` |
| **Packaging** | `uv` (Python) + `bun`/`npm` (JS/TS), single-command localhost server on `127.0.0.1:8765` | CSP header check (zero external network requests) |

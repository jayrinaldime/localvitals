# Decisions Log (`decisions.md`)

A chronological record of all project decisions and **why** we made each choice. Append new entries whenever a scope, design, or technical choice is made.

---

## Summary Table

| ID | Date | Decision | Status |
| --- | --- | --- | --- |
| D-001 | 2026-11-28 | Store decompiled QWatch Pro APK source under `src_apk/decompiled/` and document full BLE protocol in `docs/bluetooth_spec.md` | Accepted |
| D-002 | 2026-11-28 | Organize project files into `docs/`, `scripts/`, and `data/` while keeping `AGENTS.md`, `notes.md`, `decisions.md`, and Python project config at the repo root | Accepted |
| D-003 | 2026-11-28 | Recreate QWatch Pro functionality locally as an offline Python CLI/package (`watch-ble-tools`) with SQLite persistence and schema-enforced deduplication, omitting cloud telemetry and fabricated metrics | Accepted |
| D-004 | 2026-11-29 | Standardize Python stack on pinned SQLAlchemy 2.x ORM (DB-portable table classes), Pydantic v2 (struct validation), Pandas (analytics/exports), pytest, and Black formatting | Accepted |
| D-005 | 2026-11-29 | Create `visualization/` subproject (`watch-viz`) using read-only FastAPI (reusing `watch_companion.db.models`) + React/Vite/TypeScript/ECharts SPA for local-first relative-time and trend visualization | Accepted |
| D-006 | 2026-11-29 | Standardize `visualization/` code quality toolchain on Biome (TS/TSX/JSON/CSS) + `html-validate` (HTML) + `tsc --noEmit` (frontend) and Ruff + Black + Mypy + Pytest (backend) | Accepted |
| D-007 | 2026-11-29 | Install global Antigravity skill `watch-health` at `~/.gemini/config/skills/watch-health/` for health insights/advice and BLE watch control, reusing `watch-viz` read-only analytics and `watchctl` CLI | Accepted |
| D-008 | 2026-11-29 | Add `daily_notes` table and isolated notes write engine in `watch-viz` for daily context journaling and structured ground-truth sleep labels (bedtime, wake time, quality, naps, tags) | Accepted |
| D-009 | 2026-11-29 | Create Dockerized home sync server (`sync-server/`) using `paho-mqtt==2.1.0` for 10-min passive BLE presence scans, 30-min `SyncEngine` syncs, Home Assistant MQTT auto-discovery, and HA-triggered watch vibration (`0x72`/`0x50`) | Accepted |
| D-010 | 2026-11-29 | Refactor repository into a root-level `uv` workspace monorepo with shared `core/` library (`core`) consumed by `cli/`, `scripts/`, `web_dashboard/`, `sync_server/`, and `watch-health` skill | Accepted |
| D-011 | 2026-11-29 | Pin Linux BLE adapter dynamically by MAC address (`BLE_ADAPTER`) via BlueZ D-Bus ObjectManager and automate `main` deploys via a self-hosted GitHub Actions runner + `.github/workflows/deploy.yml` | Accepted |
| D-012 | 2026-11-30 | Harden BLE GATT connect timeout (`20s` + retry) and sync immediately after first presence scan via `asyncio.Event`; enforce public-repo privacy rules in `AGENTS.md` | Accepted |
| D-013 | 2026-12-03 | Add `desired_device_configs` table, `SyncEngine` `"configs"` domain reconciliation/drift repair, `/api/v1/device/config` endpoints, and Watch Sensor Settings UI in `web_dashboard/` | Accepted |
| D-014 | 2026-12-03 | Extract shared `core.queries.report.build_health_report`, expose `GET /api/v1/health-report`, `POST /api/v1/device/find`, and optional `WATCH_API_TOKEN` Bearer auth in `web_dashboard/`, and upgrade `watch-health` skill to stdlib HTTP API client mode with local DB fallback | Accepted |
| D-014 | 2026-12-03 | Prioritize `daily_notes` sleep windows (full or partial start/end) over watch-measured sleep across dashboard analytics, include `daily_notes` in the sync cache token, and render next-day evening sleep spillover on the 24h intraday timeline | Accepted |
| D-015 | 2026-12-03 | Make `watch-health` skill strictly backend-only (remove local DB fallback and direct `watchctl` BLE control) and trim internal implementation details from `SKILL.md` and `watch_reference.md` | Accepted |
| D-016 | 2026-12-03 | Add lightweight `GET /api/v1/version` endpoint (extending `get_sync_version_token` with `device_configs` & `desired_device_configs`) and active-tab change-aware auto-refresh (default 20m, configurable `Off`/`15m`/`20m`/`30m`) with draft protection in `web_dashboard/` | Accepted |
| D-017 | 2026-12-03 | Build standalone 3D body measurement web prototype on separate branch `prototype/body-3d-visualization` (kept off `main` until `web_dashboard/` integration) using CC0 MakeHuman Male/Female meshes, proportion warps, virtual tape solver, privacy clothing, and browser `localStorage` persistence | Accepted |
| D-018 | 2026-12-04 | Upgrade shared SQLAlchemy schema to `v2` multi-user profiles, user-owned health data, ORM copy/swap migration, multi-watch merging, and per-profile sync/MQTT | Accepted |
| D-019 | 2026-12-04 | Add per-profile dated body weight (`body_weight_logs`) and height (`body_height_logs`) time-series tracking across `core/`, `web_dashboard/` (`/body`), `cli/` (`watchctl body`), and `watch-health` skill | Accepted |

---

### D-001: Decompiled APK Location & BLE Protocol Specification
- **Date:** 2026-11-28
- **Decision:** Place the `jadx`-decompiled source of `QWatch+Pro_1.0.3.61_APKPure.apk` in `src_apk/decompiled/` and maintain the watch BLE protocol specification in `docs/bluetooth_spec.md` with direct relative links to the decompiled Java classes.
- **Rationale:** Keeps all protocol findings verifiable against the exact decompiled implementation while using portable `jadx` in scratch without installing host packages.

### D-002: Project Directory Organization
- **Date:** 2026-11-28
- **Decision:** Group analysis and specification Markdown documents under `docs/`, BLE Python utilities under `scripts/`, and raw capture CSV logs under `data/`, while preserving `AGENTS.md`, `notes.md`, `decisions.md`, `pyproject.toml`, `uv.lock`, `.venv/`, and `src_apk/` at the repository root.
- **Rationale:** Keeps the project root clean and easy to navigate while preserving standard workspace context files and Python `uv` tooling at root.

### D-003: Local-First Python Companion & SQLite Deduplication Architecture
- **Date:** 2026-11-28
- **Decision:** Replace the official QWatch Pro app with an offline, zero-telemetry Python package/CLI (`src/watch_companion/`, CLI `watchctl`) backed by a local SQLite database (`data/watch_health.db`), documented in `prd.md` and `architectural_design.md`. Scope is limited to real, hardware-verified `HK13_XXXX` capabilities (HR, Sleep/Naps, 15-min Activity & Daily Totals, Hourly/Manual SpO2, 30-min Stress, 30-min HRV, Battery, Sensor Configs, Live `0x69`/`0x6A` measurements, Find Device `0x50`, and host-computed Energy Score).
- **Rationale:** Eliminates Baidu LBS tracking, 6-hour QCWireless telemetry, 420 decoy Activities, and fabricated One-Key Measurement metrics (`docs/security_analysis.md`). Enforcing natural composite keys (`(device_mac, local_date, slot_index)` for bucketed series; `(device_mac, is_nap, start_ts_utc)` + segment hash for sleep; `(device_mac, metric_type, measured_ts_utc, source)` for point readings) plus per-domain atomic transactions and `sync_runs` audit logging guarantees that all watch data is durably stored with zero duplicates across overlapping syncs.

### D-004: Pinned Python Stack (SQLAlchemy 2.x, Pydantic v2, Pandas, Black)
- **Date:** 2026-11-29
- **Decision:** Use **SQLAlchemy 2.x** (`sqlalchemy==2.1.9`) with declarative ORM classes for every database table (defaulting to SQLite `sqlite:///data/watch_health.db`, switchable via `--db-url` to PostgreSQL/MySQL later), **Pydantic v2** (`pydantic==2.14.4`) for strict validation of all parsed BLE structs/configs/DTOs, **Pandas** (`pandas==3.1.1`) for Energy Score / Body Battery calculations, summaries, and CSV/JSON exports, and **Black** (`black==26.10.1`) + **pytest** (`pytest==9.2.0`) for formatting and verification. Pin all exact versions in `pyproject.toml`.
- **Rationale:** Decouples database persistence from raw SQLite SQL so migrating to another RDBMS later requires only changing the connection URL, catches malformed watch payloads at the boundary via Pydantic, and keeps code quality and reproducibility high.

### D-005: Local-First Health Visualization Subproject (`visualization/`)
- **Date:** 2026-11-29
- **Decision:** Add a dedicated `visualization/` subproject (`watch-viz`, documented in `visualization/prd.md` and `visualization/architectural_design.md`) built with a **read-only FastAPI** backend (reusing `watch_companion.db.models` over SQLite WAL with `PRAGMA query_only = ON` and sync-aware caching) and a **React + Vite + TypeScript + Tailwind CSS + Apache ECharts (Canvas) + TanStack Query** frontend served locally on `127.0.0.1:8765`.
- **Rationale:** Keeps the visualization app 100% offline with zero schema duplication and zero write contention with `watchctl sync`. Server-side adaptive rollups (5m/15m/30m for `1D`, daily for `7D`/`30D`, weekly/monthly for `1Y`), Canvas charting, and client prefetching guarantee snappy (`< 50 ms` API, `0 ms` cached switches) performance while powering transparent statistical trend analysis (period deltas, 30-day baselines, Z-score anomalies, weekday/weekend splits, and cross-metric correlations). Uses already-installed host runtimes (`uv`, `node`/`bun`) with zero host package installs.

### D-006: Linting, Formatting & Typechecking Toolchain for `visualization/`
- **Date:** 2026-11-29
- **Decision:** Documented in `visualization/technology_stack.md`: enforce automated linting, formatting, and static typechecking across every language in `visualization/`:
  - **Frontend (TypeScript, TSX, CSS, HTML):** **Biome** (`@biomejs/biome`) for unified TS/TSX/JSON/CSS linting & formatting, **`html-validate`** for HTML5 & accessibility linting, **`tsc --noEmit`** (strict mode) for typechecking, and **Vitest** for unit tests.
  - **Backend (Python):** **Ruff** (linting, import sorting, FastAPI/bugbear/security rules), **Black** (`line-length = 100`, consistent with `D-004`), **Mypy** (strict static typing), and **Pytest** (`+ httpx`).
- **Rationale:** Biome + Ruff give millisecond feedback with minimal config overlap (avoiding ESLint + Prettier + Stylelint bloat), `html-validate` covers HTML semantics/a11y and guards against accidental external CDN tags, and Black + Mypy keep backend code consistent with the parent `watch_companion` package.

### D-007: Global `watch-health` Antigravity Skill
- **Date:** 2026-11-29
- **Decision:** Create a global Antigravity skill at `~/.gemini/config/skills/watch-health/` (`SKILL.md`, `scripts/health_report.py`, `references/watch_reference.md`) that pulls read-only health snapshots & multi-day trends directly from `data/watch_health.db` (reusing `visualization/backend/app` analytics), delivers grounded wellness insights/advice, and invokes `watchctl` CLI commands for BLE device control (Find Device, sync, battery, worn check, live measurements, sensor config, time sync, and `watch-viz` launch).
- **Rationale:** Placing the skill in `~/.gemini/config/skills/` makes it available from any Antigravity workspace or conversation. Reusing `visualization/backend/app` queries and `watchctl` guarantees zero duplicated SQL/math, read-only WAL safety, and strict adherence to verified `HK13_XXXX` hardware capabilities.

### D-008: Daily Notes & Sleep Ground-Truth Storage in `watch-viz`
- **Date:** 2026-11-29
- **Decision:** Add a `daily_notes` ORM table (`DailyNote` in `src/watch_companion/db/models.py`, also registered in `EXPORTABLE_TABLES`) storing per-day `actual_sleep_start`, `actual_sleep_end`, `actual_sleep_quality` (1–5), `nap_windows_json`, `tags_json`, and free-form `notes`. Expose `GET/PUT/DELETE /api/v1/notes` via a dedicated SQLite WAL write engine (`build_notes_write_engine`) while keeping all watch telemetry/analytics endpoints strictly on the `PRAGMA query_only = ON` read-only engine from `D-005`.
- **Rationale:** Enables the user to annotate daily activities and clarify actual sleep/wake windows right alongside intraday HR, SpO2, HRV, and Stress charts, creating structured ground-truth labels in the same SQLite database for future multi-sensor (HR + SpO2) sleep inference without risking accidental writes to synced watch telemetry.

### D-009: Dockerized Home Sync Server & Home Assistant MQTT Bridge (`sync-server/`)
- **Date:** 2026-11-29
- **Decision:** Add `sync-server/` (`watch_sync_server`, pinned `paho-mqtt==2.1.0`, `Dockerfile` + `docker-compose.yml` using host BlueZ D-Bus) to run on the user's Linux home server. It performs 10-minute passive BLE presence scans (zero GATT connections), 30-minute incremental `SyncEngine` syncs when home, offline state evaluation from the shared SQLAlchemy DB (wear derived from `heart_rate_5m` + `charging == 0`, low-battery `<= 10%`, full-charge `100%`, latest HR/Stress/SpO2, Sleep/Activity detection), Home Assistant MQTT Discovery, and bidirectional MQTT commands (`find_device` `0x50` and `vibrate` `0x72`/`0x50` with ack events for follow-up HA TTS). Watch sensor config editing (`0x16`/`0x2C`/`0x36`/`0x38`) is deferred to `watch-viz` (`visualization/todo.md`).
- **Rationale:** Replaces the official QWatch Pro background service with zero cloud telemetry, avoids extra watch battery drain from separate PPG wear probes or persistent GATT connections, and integrates natively with the user's existing Home Assistant + MQTT home server.

### D-010: Root-Level `uv` Workspace Monorepo & Shared `core` Python Library
- **Date:** 2026-11-29
- **Decision:** Refactor the codebase into a root-level `uv` workspace with four installable packages without redundant `watch_` prefixes: `core/` (`core` shared library: `protocol`, `ble`, `db`, `sync`, `queries`, `analytics`), `cli/` (`cli`, entry point `watchctl`), `web_dashboard/` (`web_dashboard`, renamed from `visualization/`, entry points `web-dashboard` / `watch-viz`), and `sync_server/` (`sync_server`, renamed from `sync-server/`, entry point `sync-server`). Refactor `scripts/_ble_common.py` and the global `watch-health` skill to import directly from `core`, update all Dockerfiles to install only per-app dependencies via `uv sync --frozen --no-dev --package <pkg>`, and unify system documentation in root `architectural_design.md`.
- **Rationale:** Eliminates duplicated BLE/protocol framing in `scripts/`, duplicated SQLite engine factories, generic `app` package naming, and all `sys.path`/`PYTHONPATH` hacks, while shrinking Docker images by isolating FastAPI/Uvicorn (`web_dashboard`) from `paho-mqtt` (`sync_server`).

### D-011: Dedicated Linux BLE Adapter Resolution by MAC & Self-Hosted GitHub Runner Deploys
- **Date:** 2026-11-29
- **Decision:** Add optional `BLE_ADAPTER` setting (accepting a Linux `hciX` name or adapter MAC address) resolved dynamically via BlueZ D-Bus `org.freedesktop.DBus.ObjectManager.GetManagedObjects` in `core.ble.discovery.resolve_ble_adapter`, configured per-host via gitignored `.env`. Automate deployments on push to `main` via a self-hosted GitHub Actions runner (`systemd` service, labels `[self-hosted, linux, x64]`) paired with `.github/workflows/deploy.yml` to pull `main` and run `docker compose up -d --build`.
- **Rationale:** Linux `hci0`/`hci1` indices can swap across reboots based on USB enumeration order; resolving by adapter MAC over the mounted `/var/run/dbus` socket avoids hardcoded indices and allows pinning whichever host BLE controller has the best RF performance. Using a self-hosted GitHub Actions runner triggers immediate, auditable deployments on push to `main` without polling cron jobs.

### D-012: BLE GATT Connect Hardening, Event-Driven Startup Sync & Public-Repo Privacy Rules
- **Date:** 2026-11-30
- **Decision:** Raise `WatchBLEClient` GATT connect timeout from Bleak's 10s default to `20s` with 1 automatic retry on transient connect failure (`core/src/core/ble/transport.py`), replace `_sync_loop`'s hardcoded startup sleep with a `_first_presence_done` `asyncio.Event` plus typed exception logging (`sync_server/src/sync_server/daemon.py`), and add Rule 7 to `AGENTS.md` strictly forbidding real MAC addresses, device names, UUIDs/UDIDs, server hostnames, IP addresses, or server filesystem paths in tracked repository files (scrubbing all existing occurrences).
- **Rationale:** Live Linux BlueZ testing showed that `HK13_XXXX` advertising gaps (~7–10s average) can cause 10s GATT connect timeouts and that fixed startup sleeps break when `SCAN_TIMEOUT_SEC` is tuned via `.env` (e.g., `120s`). Switching host adapter selection cleanly via `.env` (and enforcing redaction in `AGENTS.md`) keeps the public repository safe while preserving full per-host configurability.

### D-013: Watch Sensor Settings UI & Desired-vs-Actual Config Sync Handoff
- **Date:** 2026-12-03
- **Decision:** Add a `desired_device_configs` ORM table (`DesiredDeviceConfig` in `core/src/core/db/models.py`, registered in `EXPORTABLE_TABLES`) created alongside `daily_notes` in `build_notes_write_engine`. Add a `"configs"` domain to `SyncEngine` (`core/src/core/sync/engine.py`) that reads actual `0x16`/`0x2C`/`0x36`/`0x38` configs on every BLE sync, compares against desired configs, pushes only pending or drifted settings, re-reads to confirm, and stamps `applied_utc`. Expose `GET/PUT/DELETE /api/v1/device/config` in `web_dashboard` and render an interactive **Watch Sensor Settings** panel (`WatchConfigCard.tsx`) on `/device` with per-sensor `Synced` / `Pending` / `Drift` status badges.
- **Rationale:** Keeps `web_dashboard` decoupled from BLE hardware while giving `sync_server` (and `watchctl sync`) automatic configuration reconciliation and post-reboot drift repair via the shared SQLAlchemy database, reusing the isolated write-engine pattern from `D-008`.

### D-014: Remote HTTP API Support for `watch-health` Skill
- **Date:** 2026-12-03
- **Decision:** Extract the compact LLM-friendly health report builder into `core/src/core/queries/report.py` (`build_health_report`, enriched with `daily_notes` and desired-vs-actual `config_status`), expose `GET /api/v1/health-report`, `POST /api/v1/device/find`, and optional `WATCH_API_TOKEN` Bearer authentication middleware on `/api/v1/*` in `web_dashboard/`, and update the global `watch-health` skill (`health_report.py` + new stdlib-only `watch_api.py`) to query health reports and trigger remote actions (`sync`, `find`, `config`, `notes`) over HTTP via `WATCH_API_URL` / `WATCH_API_TOKEN` (or `~/.gemini/config/skills/watch-health/.env`) with lazy-imported local DB fallback.
- **Rationale:** Decouples the `watch-health` skill from local SQLite files and database drivers so it works remotely against the always-on home server regardless of the underlying SQLAlchemy RDBMS, requires zero third-party packages in remote mode, and preserves seamless offline/local fallback when `WATCH_API_URL` is unset.

### D-014: Logged Sleep Precedence & Evening Overnight Sleep Spillover
- **Date:** 2026-12-03
- **Decision:** Treat user-authored `daily_notes` sleep timestamps (`actual_sleep_start` and/or `actual_sleep_end`) as ground truth that overrides watch-measured sleep across `query_today_dashboard` (Sleep KPI, RHR/Overnight HRV windows), `query_daily_rollups` (`sleep_total_min`, `bedtime_hour`, `waketime_hour`, `sleep_source="note"`, preserving `watch_sleep_total_min`), Range/Trends/Correlations, and the 7D Sleep chart. Partial overrides (entering only start or only end) automatically merge with the watch's remaining boundary via `resolve_effective_sleep`. Extend `get_sync_version_token` with `daily_notes` count and `MAX(updated_utc)` and invalidate dashboard TanStack Query keys on note save/delete. Additionally, include any next-day `SleepSession` starting before midnight of `target_date` in `query_today_dashboard.sleep_sessions` so evening bedtime onset renders on the starting day's 24-hour chart while keeping KPI totals scoped to `target_date`.
- **Rationale:** Watch sleep detection can misclassify quiet evening sitting as early sleep onset or miss sleep entirely; computing logged-sleep overrides and midnight-crossing projections dynamically at query time preserves raw watch telemetry untouched while immediately reflecting accurate sleep across every view and deployment.

### D-015: Backend-Only `watch-health` Skill & Token-Efficient Skill Docs
- **Date:** 2026-12-03
- **Decision:** Remove local database fallback (`build_local_report`, `--local`, `--fallback-local`, `--db-url`, `WATCH_REPO_ROOT`) from `skills/watch-health/scripts/health_report.py` and remove all direct BLE (`watchctl`) instructions from `skills/watch-health/SKILL.md`, `references/watch_reference.md`, and `README.md`. Strip internal implementation details (HTTP paths, DB table names, raw BLE opcodes, setup boilerplate) from `SKILL.md` and `watch_reference.md` while retaining all script CLI flags.
- **Rationale:** The backend server is the single source of truth for all historical health data and device state (the watch itself only holds a rolling buffer), and keeping `SKILL.md` / `watch_reference.md` free of internal implementation details reduces token overhead on every skill invocation.

### D-016: Web Dashboard Active-Tab Auto-Refresh & Draft Protection
- **Date:** 2026-12-03
- **Decision:** Extend `get_sync_version_token` in `core/src/core/db/connection.py` to include `device_configs` and `desired_device_configs` alongside `sync_runs`, `energy_scores_5m`, and `daily_notes`, and expose a lightweight `GET /api/v1/version` endpoint (`VersionResponse`) in `web_dashboard/`. Implement `useAutoRefresh` (`web_dashboard/frontend/src/state/autoRefresh.ts`) with a configurable `autoRefreshMin` preference (`Off` / `15m` / `20m` / `30m`, default `20m`) that checks `/api/v1/version` only when the tab is visible (`document.visibilityState === "visible"`) or upon returning via `visibilitychange` / `focus` after the interval elapses, invalidating TanStack Query caches only when `sync_version` changes or the local calendar date rolls past midnight. Disable default `refetchOnWindowFocus` in `QueryClient`, add a manual refresh trigger + last-checked status in `AppShell`, and guard `DailyNoteCard` and `WatchConfigCard` so background refetches never overwrite unsaved form drafts.
- **Rationale:** Keeps long-lived browser tabs automatically fresh as `sync_server` syncs new watch data or updates occur from other clients, avoids wasted background polling or heavy query refetches when nothing changed, and guarantees non-disruptive editing on `/notes` and `/device`.

### D-017: Standalone 3D Body Measurement Prototype on Separate Branch (`prototype/body-3d-visualization`)
- **Date:** 2026-12-03
- **Decision:** Keep the standalone frontend-only 3D body measurement web prototype (`body_3d_prototype/`, React + Vite + TypeScript + Three.js with CC0 MakeHuman Male/Female meshes, height/limb/cheek proportion controls, `±0.1 cm` virtual tape-measure solver, matte black privacy clothing, and per-gender `localStorage` + camera persistence) isolated on branch `prototype/body-3d-visualization`, while recording its status and validated findings in `roadmap/` on `main`.
- **Rationale:** Keeps `main` clean and free of experimental prototype code while preserving the working 3D engine and visual validation results on a dedicated branch ready for future `web_dashboard/` integration.

### D-018: Multi-User Profiles, User-Owned Health Data & ORM-Driven `v1 → v2` Migration
- **Date:** 2026-12-04
- **Decision:** Upgrade the shared SQLAlchemy schema in `core/` to `SCHEMA_VERSION = 2` with `schema_migrations`, `users` (including partial unique default profile index and optional local `256×256` EXIF-stripped WebP avatars under `data/avatars/`), and `device_assignments` (at most one active owner per physical `device_mac`, supporting simultaneous multi-watch ownership per user). Decouple health history from physical devices by keying raw telemetry tables by `(user_id, source_device_mac, ...)` with `ON DELETE CASCADE` on `users` and `ON DELETE RESTRICT` on `devices` (soft-archiving watches via `devices.is_archived` instead of hard deletion), and keying user-level derived/personal tables (`energy_scores_5m`, `daily_notes`) by `user_id`. Implement `watchctl db migrate` using an ORM-driven staged copy/swap (`Base.metadata.create_all()` + reflected SQLAlchemy Core copy + integrity/FK/row-parity checks + timestamped backup + atomic `os.replace()`) with a fail-fast `ensure_schema_v2` startup guard across all services. Add an overlap-aware multi-watch merge layer (`core/src/core/queries/merge.py` + SQL-first rollups for `max`/`average` strategies), BLE factory reset (`0xFF`) and `> 1 day` history probe on watch removal/pairing, full profile & multi-watch management in `cli/` and `web_dashboard/`, dynamic active-assignment discovery and per-profile Home Assistant MQTT namespacing in `sync_server/`, and `--user` / `WATCH_PROFILE_SLUG` profile pinning in `skills/watch-health/`.
- **Rationale:** Ensures health history belongs permanently to the user across watch upgrades, handoffs, and multi-watch wear without double-counting, keeps `models.py` as the single source of truth for `v2` schema DDL during migration, and preserves sub-100ms dashboard query latency on 365-day datasets.

### D-019: Per-Profile Dated Body Weight & Height Tracking
- **Date:** 2026-12-04
- **Decision:** Add two additive user-owned time-series ORM tables in `core/src/core/db/models.py` (`body_weight_logs` storing canonical `weight_kg` + optional `body_fat_pct`, and `body_height_logs` storing canonical `height_cm`), auto-created on existing `v2` databases via `ensure_schema_v2`, registered in `EXPORTABLE_TABLES`, and included in `get_sync_version_token`. Keep `users.height_cm` automatically synchronized with each profile's latest `body_height_logs` entry. Add `core.queries.body` (BMI + WHO category, 30-day weight delta, total height delta, 7-day rolling weight average) and include `body_metrics` in `build_health_report`. Expose `/api/v1/body/{summary,weight,height}` endpoints and a unit-aware (`metric`/`imperial`) **Body** page (`/body`) with ECharts trend visualizations and inline edit/delete in `web_dashboard/`, plus `watchctl body weight|height` CLI commands and `watch_api.py body` commands in `skills/watch-health/`.
- **Rationale:** Storing dated logs for both weight and height supports full longitudinal tracking (including height growth over time), keeps canonical metric values in SQLite/PostgreSQL while honoring each profile's unit preference in the UI, and makes body composition context immediately available to the `watch-health` AI advisor.

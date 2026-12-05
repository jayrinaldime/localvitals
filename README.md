# VWAR Air Ultra Smart Band — Local-First Companion Platform

A **100% offline, zero-telemetry** Python & Web companion platform for the **VWAR Air Ultra Smart Band** *(Fitbit Air clone / `HK13` hardware, QCWireless / Oudmon BLE protocol)*.

## Project Goal

The official companion app (**QWatch Pro**) bundles third-party cloud telemetry, Baidu LBS location tracking, and fabricated health metrics (e.g., randomized SpO2/fatigue values in One-Key Measurement).

This project replaces the official app end-to-end with a **local-first, privacy-respecting alternative** built directly against the watch's verified BLE GATT protocol:
- **Zero cloud calls & zero trackers** — all biometric data stays in your own local SQLite (or PostgreSQL/MySQL) database.
- **Only real, hardware-verified metrics** — Heart Rate, Sleep & Naps, Steps/Calories/Distance, SpO2, Stress, HRV, Battery/Charging, and transparent host-computed Energy Score.
- **Modular architecture** — one shared Python library (`core`) powering a CLI (`watchctl`), diagnostic BLE scripts (`scripts/`), an offline web dashboard (`web_dashboard/`), and an always-on Docker home sync server with Home Assistant MQTT integration (`sync_server/`).

## Stack
- **BLE:** `bleak==3.1.0` (16-byte command channel + `0xBC` BigData CRC-16/MODBUS)
- **ORM / Storage:** `sqlalchemy==2.1.9` (typed table classes; SQLite default at `data/watch_health.db`, switchable to PostgreSQL/MySQL via `--db-url` or `WATCH_DB_URL`)
- **Validation:** `pydantic==2.14.4` (strict schema validation for all parsed packets, configs, and write accounting)
- **Analytics & Export:** `pandas==3.1.1` (Energy Score / Body Battery, daily summaries, CSV/JSON exports)
- **Quality:** `black==26.10.1` + `pytest==9.2.0`

## Quick Start

```bash
# 1. Install dependencies
uv sync

# 2. Sync all health data from watch into local SQLite (auto-bridges unworn gaps, zero duplicates)
uv run watchctl sync

# 3. Verify database integrity, foreign keys, and zero duplicates
uv run watchctl verify

# 4. View today's offline summary (steps, HR, sleep, SpO2, stress, HRV, Energy Score, battery)
uv run watchctl summary
```

## `watchctl` Commands

| Command | Description |
| --- | --- |
| `watchctl db migrate [--dry-run]` | Upgrade a legacy `v1` database to `v2` multi-user schema (ORM copy/swap + SHA-256 backup) |
| `watchctl profile <create\|list\|edit\|use\|delete>` | Manage user profiles (display name, slug, timezone, merge strategy, default profile) |
| `watchctl device <list\|add\|remove>` | Assign/unassign watches per profile (`>1d` history probe on add, BLE `0xFF` reset on remove) |
| `watchctl [--user SLUG] sync [--days N] [--only ...] [--save-raw]` | Pull health history into DB with zero duplicates (default: auto incremental sync bridging unworn gaps) |
| `watchctl info` | Read Firmware/Hardware revisions, sync clock, decode `0x01`/`0x3C` capability bitmasks |
| `watchctl battery` | Read battery % & charging state (`0x03`) and evaluate Low Battery alert (`<= 10%`) |
| `watchctl sync-time` | Sync host local clock & timezone to watch (`0x01`) |
| `watchctl find` | Trigger **Find Device** vibration alert (`0x50 [0x55, 0xAA]`) |
| `watchctl worn [--duration 10]` | Check whether the watch is currently worn (charging check + PPG `0x69` wear probe) |
| `watchctl config get` / `watchctl config set ...` | Read/write continuous HR (`0x16`), timed SpO2 (`0x2C`), Stress (`0x36`), and HRV (`0x38`) |
| `watchctl live <hr\|spo2\|stress\|hrv> [--duration 30]` | Stream real-time sensor readings (`0x69`/`0x6A`) and persist final reading to DB |
| `watchctl energy [--date YYYY-MM-DD]` | Compute/recompute 288×5-min Energy Score (`BodyBattery`) from DB via Pandas |
| `watchctl summary [--date YYYY-MM-DD]` | Print offline daily health summary JSON from DB |
| `watchctl history <hr\|steps\|sleep\|spo2\|stress\|hrv\|energy\|battery>` | Query stored metric history offline |
| `watchctl [--user SLUG] body <weight\|height> <add\|list\|delete>` | Log, list, or delete dated body weight (`kg`, optional body fat %) and height (`cm`) entries per profile |
| `watchctl verify` | Run integrity check, foreign-key check, duplicate audit, and sync run coverage report |
| `watchctl export <table\|all> --format csv\|json --out <path>` | Export tables via Pandas |

> **Connection behavior:** `watchctl` automatically tries the cached CoreBluetooth UUID first (10s timeout) and falls back to a 60s BLE scan if unreachable. Use `--address <UUID>` to force a specific address or `--no-cache` to force a fresh scan.

## Running the Web Dashboard (`web_dashboard/`)

```bash
# Start the local web dashboard (serves API + built React/ECharts SPA on http://127.0.0.1:8765)
uv run web-dashboard

# Optional flags: custom host, port, DB URL, or backend auto-reload
uv run web-dashboard --host 0.0.0.0 --port 8765 --db-url sqlite:///data/watch_health.db --reload
```

- **Dashboard UI:** `http://127.0.0.1:8765`
- **API Docs (Swagger):** `http://127.0.0.1:8765/api/docs`
- **Alias:** `uv run watch-viz` is also supported as an alias for `uv run web-dashboard`.
- **Rebuilding the Frontend SPA (if editing `web_dashboard/frontend/`):**
  ```bash
  cd web_dashboard/frontend
  bun install && bun run build
  ```

## Workspace Packages & Applications
- **Shared Core Library (`core/`):** Installable Python library (`core`) providing BLE protocol codecs (including `0xFF` factory reset & history probe), transport, passive presence scanning, SQLAlchemy 2.x `v2` multi-user ORM + ORM copy/swap migration + WAL/RO/app-write engines, overlap-aware multi-watch merging, `SyncEngine`, read-only queries, Energy Score, trends/correlations, and offline state evaluation.
- **CLI & Diagnostic Scripts (`cli/` + `scripts/`):** `uv run watchctl` CLI (`cli`, with `db migrate`, `profile`, `device`, and `--user` scoping) and thin standalone BLE scripts in [`scripts/`](./scripts/README.md) delegating to `core`.
- **Web Dashboard (`web_dashboard/`):** `uv run web-dashboard` (alias `uv run watch-viz`) serves the offline React + ECharts dashboard on `http://127.0.0.1:8765` with multi-user profile switching (including birth year/age, sex, and local `256×256` WebP avatars), onboarding wizard, multi-watch management, and unit-aware `/body` weight & height tracking with BMI and trend charts (docs in [`web_dashboard/`](./web_dashboard/prd.md)).
- **Home Sync Server (`sync_server/`):** `uv run sync-server` or root [`docker-compose.yml`](./docker-compose.yml) (`cp .env.template .env && docker compose up -d --build`) to run both `sync-server` (with dynamic active-assignment multi-user discovery & per-profile HA MQTT) and `web-dashboard` on a Linux home server (docs in [`sync_server/README.md`](./sync_server/README.md)).
- **Antigravity Skill (`skills/watch-health/`):** [`watch-health`](./skills/watch-health/README.md) for AI health insights (incorporating profile age/sex and body weight/height/BMI trends), daily note/sleep logging, body weight/height logging, sensor config updates, and remote watch actions — connects exclusively to the `web_dashboard` REST API (`WATCH_API_URL`, optional `WATCH_API_TOKEN`, optional `WATCH_PROFILE_SLUG` / `--user`) using Python stdlib only.

## Documentation & Tests
- **Roadmap & Future Scope:** [`roadmap/`](./roadmap/README.md) (per-feature roadmap specs, starting with [`android_mobile_app.md`](./roadmap/done/android_mobile_app.md))
- **Unified Architectural Design:** [`architectural_design.md`](./architectural_design.md)
- **PRDs:** [`prd.md`](./prd.md) · [`web_dashboard/prd.md`](./web_dashboard/prd.md) · [`sync_server/prd.md`](./sync_server/prd.md)
- **Decisions Log:** [`decisions.md`](./decisions.md)
- **Standalone Feature Scripts:** [`scripts/README.md`](./scripts/README.md)
- **BLE Protocol & Security Analysis:** [`docs/bluetooth_spec.md`](./docs/bluetooth_spec.md) · [`docs/watch_capability_investigation.md`](./docs/watch_capability_investigation.md) · [`docs/security_analysis.md`](./docs/security_analysis.md)
- **Run Tests & Linter:**
  ```bash
  uv run pytest -v
  uv run ruff check core cli web_dashboard/backend sync_server scripts/_ble_common.py skills/watch-health/scripts
  uv run black --check core cli web_dashboard/backend sync_server scripts/_ble_common.py skills/watch-health/scripts
  ```

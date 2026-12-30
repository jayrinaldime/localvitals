# Unified Architectural Design: LocalVitals Local-First Multi-Device Health Platform

> **Status:** Implemented v2.x (Workspace Monorepo & Multi-Wearable Driver Registry)  
> **Date:** 2026-12-30  
> **Decisions:** [`decisions.md`](./decisions.md) (`D-001` – `D-041`)  
> **Protocol Specs:** [`bluetooth_spec.md`](./bluetooth_spec.md) (`HK13_XXXX`) · [`amazfit_helio_strap_spec.md`](./amazfit_helio_strap_spec.md) (`zepp_helio_strap`) · [`omron_krd703t_spec.md`](./omron_krd703t_spec.md) (`KRD-703T`)

---

## 1. System Overview & Dependency Architecture

**LocalVitals** replaces vendor cloud apps with a **100% local-first, zero-telemetry `uv` workspace** built around one shared Python library (`core`) consumed by three server/CLI applications (**CLI + Scripts**, **Web Dashboard**, and **Home Sync Server**), an offline-first **Android Companion App** (`android_app/`), and the backend-only **`health-coach`** Antigravity skill.

Every Python application imports `core` directly as an installed package—with zero duplicated BLE/protocol/DB/analytics code and zero `sys.path` or `PYTHONPATH` hacks.

```mermaid
flowchart TD
    HK13(("HK13_XXXX Watch<br/>QCWireless BLE"))
    HELIO(("Amazfit Helio Strap<br/>Channel V2 / GDSP"))
    SCALE(("Omron KRD-703T<br/>WLP BLE Scale"))
    TAPE(("Renpho R-Y002<br/>Zero-Pairing Tape"))
    SQLITE[("SQLite WAL DB<br/>(or PostgreSQL/MySQL)")]
    SECRETS[("DeviceSecretStore<br/>chmod 600 Keyfiles")]
    HA(("Home Assistant<br/>MQTT Broker"))
    BROWSER(("Browser SPA<br/>React + ECharts"))
    ANDROID(("Android App<br/>Kotlin + Room v8"))

    subgraph CORE["Shared Library: core/ (import core)"]
        PROTO["protocol/<br/>16B, 0xBC BigData, Zepp V2/GDSP"]
        BLE["ble/<br/>WearableDriverRegistry, Scale/Tape Drivers, SecretStore"]
        DB["db/<br/>SQLAlchemy 2.x ORM (v2/v3+), RW/RO/Write Engines"]
        SYNC["sync/<br/>SyncEngine, Mobile Push/Pull, Timestamps"]
        QUERIES["queries/<br/>Adaptive 1m/5m Intraday, Rollups, Schemas"]
        ANALYTICS["analytics/<br/>Energy Score, Skin Temp Baseline, Coach, Alerts"]
    end

    subgraph APPS["Root-Level Applications"]
        CLI["cli/ (watchctl)<br/>& thin scripts/"]
        WEB["web_dashboard/<br/>FastAPI + React/Vite SPA"]
        SERVER["sync_server/<br/>BlueZ Daemon + HA MQTT Bridge"]
        SKILL["health-coach Skill<br/>API Client (stdlib)"]
    end

    HK13 --> BLE
    HELIO --> BLE
    SCALE --> BLE
    BLE --> SECRETS
    TAPE --> ANDROID
    ANDROID <-->|"LAN/VPN Sync + authKey"| WEB
    CLI --> CORE
    WEB --> CORE
    WEB -. "subprocess sync" .-> CLI
    SERVER --> CORE
    SKILL -->|"REST API"| WEB
    CORE --> SQLITE
    SERVER --> HA
    WEB --> BROWSER
```

### Dependency Rules
1. **`core` has zero dependency on any application** (`cli`, `web_dashboard`, `sync_server`). It depends only on `bleak`, `sqlalchemy`, `pydantic`, `pandas`, and `pycryptodome`.
2. **Applications depend downward on `core` only:**
   - `cli` → `core`
   - `scripts/` → `core` (via thin `scripts/_ble_common.py` facade)
   - `web_dashboard` → `core`, `fastapi`, `uvicorn` (+ `cli` for optional on-demand sync button)
   - `sync_server` → `core`, `paho-mqtt`
   - `health-coach` skill → `web_dashboard` REST API (Python stdlib only)
3. **Isolated Docker dependencies:** Each container runs `uv sync --frozen --no-dev --package <pkg>`, so `sync_server` never installs FastAPI/Uvicorn and `web_dashboard` never installs `paho-mqtt`.

---

## 2. Repository & Workspace Layout

```text
watch_apk/
├── pyproject.toml                  # uv workspace root + unified pytest/ruff/black/mypy config
├── uv.lock                         # Single deterministic lockfile for all workspace members
├── architectural_design.md         # This unified system architecture document
├── notes.md / decisions.md         # Working notes & numbered architecture decisions (D-001..D-010)
├── data/                           # Shared SQLite WAL database & raw BLE capture logs
├── docs/                           # BLE protocol spec, capability & security analyses
│
├── core/                           # Shared Python library (`core`, import `core`)
│   ├── pyproject.toml
│   ├── src/core/
│   │   ├── config.py               # Default MAC, device name, timeouts, DB path
│   │   ├── schemas.py              # Pydantic v2 BLE/domain DTOs
│   │   ├── protocol/               # Constants, BCD, 16B/BigData parsers, 0x72 notifications
│   │   ├── ble/                    # Discovery, passive presence scan, framer, WatchBLEClient
│   │   ├── db/                     # ORM models, RW/RO/notes engines, repository, verifier
│   │   ├── sync/                   # SyncEngine & local/UTC timestamp helpers
│   │   ├── queries/                # Read-only intraday, rollup, device queries + Pydantic contracts
│   │   └── analytics/              # Energy Score, alerts, metrics, trends, correlations, state evaluator
│   └── tests/                      # 34 unit tests (protocol, BLE, DB engines, dedup, sync, analytics)
│
├── cli/                            # App 1: Offline CLI (`cli`, entry point `watchctl`)
│   ├── pyproject.toml
│   ├── src/cli/main.py             # sync / live / config / summary / energy / verify / export / find
│   └── tests/                      # CLI parser & scripts/_ble_common delegation tests
│
├── scripts/                        # Standalone diagnostic BLE scripts
│   └── _ble_common.py              # Thin CLI-arg facade delegating framing & discovery to `core`
│
├── web_dashboard/                  # App 2: Local Web Dashboard (`web-dashboard`, `watch-viz`)
│   ├── pyproject.toml
│   ├── Dockerfile                  # Multi-stage Node 22 SPA build + Python 3.12 runtime
│   ├── backend/
│   │   ├── src/web_dashboard/      # FastAPI factory, offline CSP, cache, sync_runner, routers/
│   │   └── tests/                  # API, 365-day perf budget, and daily_notes tests
│   └── frontend/                   # React + Vite + TypeScript + Tailwind + ECharts Canvas SPA
│
└── sync_server/                    # App 3: Home Sync Server (`sync-server`)
    ├── pyproject.toml
    ├── Dockerfile                  # Linux BlueZ D-Bus + Python 3.12 runtime
    ├── docker-compose.yml          # Orchestrates `sync-server` + `web-dashboard` sharing `../data`
    ├── src/sync_server/            # Daemon loop, BLE ops wrapper, HA MQTT bridge & discovery
    └── tests/                      # Daemon lifecycle, backup pruning & MQTT bridge tests
```

---

## 3. Shared `core` Library Architecture

| Subpackage | Responsibilities | Key Consumers |
| --- | --- | --- |
| `core.protocol` | GATT UUIDs, command IDs, BCD encode/decode, 16-byte & `0xBC` BigData parsers (`0x01`, `0x03`, `0x15`, `0x27`, `0x2A`, `0x37`, `0x39`, `0x3C`, `0x43`, `0x48`, `0x49`, `0x50`, `0x69`/`0x6A`, `0x72` notification push, `0x73`/`0x78` push) | `core.sync`, `cli`, `scripts`, `sync_server` |
| `core.ble` | Multi-signal watch discovery (name, MAC, manufacturer data), passive BLE presence scanning (`scan_presence`, zero GATT connections), 16-byte checksum & CRC-16/MODBUS BigData reassembly, `WatchBLEClient` transport | `core.sync`, `cli`, `scripts`, `sync_server` |
| `core.db` | Declarative SQLAlchemy 2.x ORM models (`v2` multi-user telemetry tables + `users`, `device_assignments`, `daily_notes`, `body_weight_logs`, `body_height_logs`, `sync_runs`), unified engine factories (`build_engine`, `build_readonly_engine`, `build_app_write_engine`), O(1) `get_sync_version_token`, idempotent `WatchRepository`, integrity `verifier` | All apps + `watch-health` |
| `core.sync` | Transactional `SyncEngine` with auto-lookback bridging, per-domain error isolation, natural-key deduplication, and `sync_runs` / `sync_domain_logs` audit trail | `cli`, `sync_server` |
| `core.queries` | Read-only intraday, daily rollup, device metadata, and sync status queries returning strict Pydantic v2 contracts (`core.queries.schemas`) | `web_dashboard`, `watch-health` |
| `core.analytics` | Host-computed Energy Score (`BodyBattery`), low-battery alerts, resting HR / overnight HRV / sleep efficiency metrics, 30-day baselines, Z-score anomalies, Pearson/Spearman lag correlations, and offline `evaluate_watch_snapshot` (wear, battery, sleep/activity state) | `core.sync`, `cli`, `web_dashboard`, `sync_server`, `watch-health` |

---

## 4. Database Concurrency & Safety Model

All processes share a single SQLite database (`data/watch_health.db`) configured in **WAL mode** (`PRAGMA journal_mode = WAL;`), with strict role separation enforced by `core.db.connection`:

```mermaid
flowchart LR
    SYNC["sync_server / watchctl<br/>(build_engine)<br/>RW + WAL + FK"] -->|Writes telemetry & sync_runs| DB[("data/watch_health.db<br/>(SQLite WAL)")]
    VIZ_RO["web_dashboard & watch-health<br/>(build_readonly_engine)<br/>PRAGMA query_only = ON"] -->|Read-only queries| DB
    VIZ_NOTES["web_dashboard /api/v1/notes<br/>(build_notes_write_engine)<br/>WAL + busy_timeout=5000"] -->|Writes daily_notes only| DB
```

- **Zero write contention:** WAL allows concurrent readers (`web_dashboard`, `watch-health`) while `sync_server` or `watchctl` commits a sync.
- **Read-only telemetry guarantee:** All dashboard analytics & `watch-health` queries run on `PRAGMA query_only = ON`.
- **Automatic cache invalidation:** `web_dashboard` caches read responses keyed by `get_sync_version_token(session)` (`max(run_id):max(finished_utc):max(computed_utc)`), so any new sync from `sync_server` or `watchctl` invalidates stale dashboard responses immediately.
- **RDBMS portability:** All table definitions and queries use SQLAlchemy 2.x ORM; switching to PostgreSQL/MySQL only requires setting `WATCH_DB_URL`.

---

## 5. Application Responsibilities

### 5.1 CLI & Diagnostic Scripts (`cli/` & `scripts/`)
- **`watchctl` (`cli.main:main`)**: Full interactive & scriptable local companion (`info`, `battery`, `sync-time`, `find`, `sync`, `config`, `live`, `worn`, `energy`, `summary`, `history`, `verify`, `export`).
- **`scripts/`**: Standalone single-purpose BLE diagnostic scripts (`check_battery.py`, `read_hr.py`, `read_sleep.py`, etc.). `scripts/_ble_common.py` re-exports UUIDs, BCD, framing, CRC-16, and `discover_watch` directly from `core`.

### 5.2 Web Dashboard (`web_dashboard/`)
- **Entry points:** `web-dashboard` (and alias `watch-viz`), default `127.0.0.1:8765` locally or `0.0.0.0:8765` in Docker.
- **Backend (`web_dashboard`)**: FastAPI app with offline Content Security Policy, sync-aware LRU cache, read-only dashboard/trends/device/meta routers backed by `core.queries` & `core.analytics`, isolated `/api/v1/notes` CRUD backed by `build_notes_write_engine`, and single-flight `/api/v1/sync` runner invoking `cli.main:main`.
- **Frontend (`web_dashboard/frontend/`)**: React + Vite + TypeScript + Tailwind CSS + Apache ECharts (Canvas) SPA with 6 synchronized 24h intraday timelines, 7D/30D/90D/1Y trends & correlations, and `/notes` ground-truth sleep journaling.
- See [`web_dashboard/architectural_design.md`](./web_dashboard/architectural_design.md) for frontend & API details.

### 5.3 Home Sync Server (`sync_server/`)
- **Entry point:** `sync-server` (`sync_server.main:main`).
- **Passive presence loop (10 min):** Uses `core.ble.discovery.scan_presence` (zero GATT connections) to detect when the watch is home and publish Home Assistant presence/RSSI.
- **Periodic sync loop (30 min when home):** Runs `core.sync.engine.SyncEngine`, evaluates derived states offline via `core.analytics.state_evaluator.evaluate_watch_snapshot` (worn, low/full battery, latest HR/Stress/SpO2, sleep/activity detection), and publishes Home Assistant MQTT Discovery + state topics.
- **Bidirectional HA commands:** Listens on MQTT for `find_device` (`0x50`) and `vibrate` (`0x72` via `core.protocol.notifications` with `0x50` fallback) and publishes command acks for HA TTS automations.
- **Maintenance:** Daily SQLite backup with retention pruning and `core.db.verifier.verify_database` integrity checks.
- See [`sync_server/architectural_design.md`](./sync_server/architectural_design.md) for MQTT topic & Docker details.

---

## 6. Deployment Topology (Docker Compose on Linux Host)

[`docker-compose.yml`](./docker-compose.yml) (at repo root) runs both always-on containers against the shared `./data` volume:

| Container | Dockerfile | Installed Workspace Packages | Network / Hardware |
| --- | --- | --- | --- |
| `watch-sync-server` | [`sync_server/Dockerfile`](./sync_server/Dockerfile) | `core`, `sync-server` | `network_mode: host`, `/var/run/dbus:/var/run/dbus:ro` (BlueZ), local MQTT |
| `watch-web-dashboard` | [`web_dashboard/Dockerfile`](./web_dashboard/Dockerfile) | `core`, `cli`, `web-dashboard` | Port `8765:8765`, read-only telemetry + `daily_notes` write |

---

## 7. Verification & Quality Gates

All workspace packages share a single root toolchain configured in [`pyproject.toml`](./pyproject.toml):
- **Tests (`uv run pytest`):** Runs `core/tests/`, `cli/tests/`, `web_dashboard/backend/tests/`, and `sync_server/tests/` (47 tests covering protocol framing, parsers, deduplication, sync integrity, DB engines, trends/correlations math, offline state evaluation, FastAPI endpoints + 365-day latency budgets, notes API, daemon lifecycle, and MQTT bridge).
- **Static Quality:** `uv run ruff check`, `uv run black --check`, and `uv run mypy` across Python packages; Biome, `tsc --noEmit`, `html-validate`, and Vitest in `web_dashboard/frontend/`.

# Product Requirements Document (PRD): Local-First Watch Companion (`watch-ble-tools`)

> **Status:** Implemented v1.0 (Phases 1–4 Complete, Live Sync Verified)  
> **Date:** 2026-11-29  
> **Target Device:** `HK13_XXXX` (MAC `AA:BB:CC:DD:EE:FF`, FW `HK13_1.00.10_260902`, HW `HK13_V1.0`, screenless band)  
> **Protocol Family:** Oudmon / QCWireless BLE SDK (replaces `com.qcwireless.qcwatch` / QWatch Pro)  
> **Reference Docs:** [`docs/bluetooth_spec.md`](./docs/bluetooth_spec.md) · [`docs/watch_capability_investigation.md`](./docs/watch_capability_investigation.md) · [`docs/feature_analysis_via_sourcecode.md`](./docs/feature_analysis_via_sourcecode.md) · [`docs/broadcast_interval.md`](./docs/broadcast_interval.md) · [`docs/app_data_sync.md`](./docs/app_data_sync.md) · [`docs/security_analysis.md`](./docs/security_analysis.md)

---

## 1. Problem Statement & Motivation

Security and privacy analysis of the official QWatch Pro Android APK ([`docs/security_analysis.md`](./docs/security_analysis.md)) revealed unacceptable privacy and software-trust issues:
- Unconditional Baidu Location SDK (`com.baidu.location`) force-consented on startup, scanning Wi-Fi BSSIDs and cell towers and sending GPS coordinates every 15 minutes.
- Periodic 6-hour telemetry uploading static watch MAC, phone metadata, and user identifiers to QCWireless servers.
- 420 decoy/junk Activities (`com.smartapp.*`), global cleartext HTTP (`usesCleartextTraffic="true"`), hardcoded keys, and plaintext logging of SMS/phone numbers.
- Fabricated health metrics in the "One-Key Measurement" screen (randomly generated SpO2 `{96..99}` and random time-of-day Fatigue).

Meanwhile, the watch itself (`HK13_XXXX`) records genuine biometric and activity data locally into its onboard rolling flash buffer and exposes it over an open, documented BLE GATT protocol ([`docs/bluetooth_spec.md`](./docs/bluetooth_spec.md)).

**Goal:** Recreate all genuine, hardware-supported companion app functionality as a **100% offline, zero-telemetry Python CLI & library** backed by a **local SQLite database**, guaranteeing that:
1. All data pulled from the watch is reliably persisted and verified in SQLite.
2. Repeated or overlapping syncs **never create duplicate records**.
3. The architecture cleanly supports a future local dashboard or mobile companion app on top of the same SQLite store.

---

## 2. Target Users & Operating Environment

- **Primary User:** Single owner of `HK13_XXXX` running on macOS (Apple Silicon / CoreBluetooth via `bleak`), with portability to Linux/Windows.
- **Connectivity Constraint:** The watch stops BLE advertising while connected to a phone ([`docs/broadcast_interval.md`](./docs/broadcast_interval.md)). The user disconnects/unpairs from QWatch Pro (or stops using it entirely) and syncs directly with this Python tool.
- **Tooling Constraint:** Managed via `uv` (`pyproject.toml`, Python `>=3.10`) with pinned latest versions of `bleak`, `sqlalchemy` (ORM with table classes for future DB portability), `pydantic` (struct validation), `pandas` (analytics & exports), and `black` + `pytest` for formatting/testing. Zero cloud dependencies, zero host package installations.

---

## 3. Product Goals & Non-Goals

### 3.1 Goals
1. **Complete Local Feature Parity (Real Hardware Features):** Expose every verified capability of `HK13_XXXX` via a clean Python CLI and reusable Python package.
2. **Reliable Watch-to-SQLite Persistence:** Guarantee that every record retrieved from the watch is atomically committed to SQLite, with an audit log of every sync run and post-sync verification.
3. **Strict Deduplication (Idempotent Sync):** Syncing multiple times per day or across overlapping 7-day / 30-day rolling buffers must produce **zero duplicate rows**, while accurately updating in-progress buckets for the current day.
4. **Transparent, Genuine Metrics:** Store only authentic watch sensor data plus transparent, auditable host-side derived metrics (Energy Score / Body Battery, Low Battery alerts). Never fabricate sensor values.
5. **Zero Telemetry & Local Ownership:** No outbound network calls, no third-party SDKs, full SQLite data portability (queryable with standard SQL, exportable to CSV/JSON).

### 3.2 Explicit Non-Goals (Out of Scope)
- **Cloud sync or accounts:** No QCWireless, Baidu, Google Fit, Strava, or FCM integration.
- **Fabricated "One-Key Measurement" (`0x69(5)`):** Explicitly omitted because the app fabricates SpO2 and Fatigue. Users should run real standalone measurements (`HR`, `SpO2`, `Stress`, `HRV`) instead.
- **Hardware-unsupported features on `HK13_XXXX`** (verified via `0x01`, `0x3C`, `0x05`, `0x3B`):
  - Watchfaces / screen display settings (`deviceNoScreen = true`, `0 × 0`).
  - Blood Pressure, Blood Sugar, ECG, Built-in GPS, Body Temperature UI card.
  - Wrist-raise wake (`0x05` returns error `0x85`), Alarms, DND, Sedentary/Drink reminders, Contacts, Bluetooth Calling, Local Audio/Music, Meeting Recording, Automatic Workout Recognition (`0x3B state = 0`).
- **Destructive watch operations:** Factory reset (`0xFF`) and OTA/DFU flashing (`0x02`/`0x03`) are out of scope and must not be exposed in normal CLI commands.
- **Mobile/Web UI in Phase 1:** Phase 1 is Python script/CLI + SQLite. A local dashboard or mobile UI is a future phase built on the same database schema.

---

## 4. Functional Requirements

### FR-1: Device Discovery, Connection & Handshake
- **FR-1.1:** Discover `HK13_XXXX` by BLE name (`HK13_XXXX`), OS address/UUID, and embedded static MAC in Manufacturer Data (`0x1234` containing `aabbccddeeff`).
- **FR-1.2:** Support direct connection by cached CoreBluetooth UUID (`--address`) and a default scan timeout of `60s` to account for the `1000 ms` firmware advertising interval and macOS ~1-in-10 scan capture rate.
- **FR-1.3:** Enable notifications on both GATT channels: Primary Command (`6e400003`) and BigData (`de5bf729`).
- **FR-1.4:** Read DIS (`0x180A`: Firmware `0x2A26`, Hardware `0x2A27`), query primary (`0x01`) and extended (`0x3C`) capability bitmasks, and persist device metadata & capabilities in SQLite (`devices` table).
- **FR-1.5:** Synchronize watch clock & timezone (`0x01`) on demand or automatically during sync so watch timestamps remain accurate.

### FR-2: Watch Status, Alerts & Sensor Configuration
- **FR-2.1 (Battery):** Read battery percentage and charging state (`0x03`), listen for unsolicited `0x73` subtype `0x0C` pushes while connected, persist readings to SQLite, and emit a host-side **Low Battery warning** when `battery <= 10%` and not charging.
- **FR-2.2 (Find Device):** Trigger watch vibration alert via command `0x50` with payload `[0x55, 0xAA]` (`50 55 AA 00 00 00 00 00 00 00 00 00 00 00 00 4F`, fire-and-forget per `x8/m.java` / `V6/g.java`); the watch vibrates and automatically stops after its firmware timeout (verified working on `HK13_XXXX`).
- **FR-2.3 (Continuous HR & Threshold Config):** Read and write `0x16` — enable (`0x01`) / disable (`0x02`), interval (`5, 10, 15, 20, 30, 60` min), low/high HR warning thresholds, and warning switch. Persist active configuration snapshot to SQLite.
- **FR-2.4 (Timed SpO2 Config):** Read and write `0x2C` (enable/disable scheduled hourly SpO2).
- **FR-2.5 (Continuous Stress Config):** Read and write `0x36` (enable/disable 30-min stress logging).
- **FR-2.6 (Continuous HRV Config):** Read and write `0x38` (enable/disable 30-min HRV logging).

### FR-3: Historical Health Data Sync (Non-Destructive)
All history reads are non-destructive on the watch. The CLI must support both `sync` (all supported domains) and selective domain sync (`--only hr,sleep,steps,spo2,stress,hrv`).
- **FR-3.1 (5-Min Heart Rate — `0x15`):** Fetch 288 × 5-min samples/day automatically backwards from today until reaching already-stored DB data or the end of the watch buffer (or explicit `--days N`). Filter invalid/unworn `0` values while preserving valid BPM (`30..240`).
- **FR-3.2 (Manual / Interval HR — BigData `0x28` / `0x75`):** Fetch manual/high-res HR measurements if present on device.
- **FR-3.3 (Sleep & Naps — BigData `0x27` & `0x3E`):** Fetch main sleep sessions and nap sessions as `(stage, duration_min)` blocks; persist both session summaries (start, end, deep/light/REM/awake minutes) and individual stage segments. (Support legacy `0x44` only as fallback if `0x01 b[8] == 0`.)
- **FR-3.4 (Daily Activity 15-Min Buckets — `0x43`):** Fetch 96 × 15-min slots/day of steps, calories (honoring the `b[2]==1` ×10 scaling flag), and distance (meters) across configurable lookback (default 7 days, up to 30 days `dayOffset 0..29`).
- **FR-3.5 (Today's Total Summary — `0x48`):** Fetch live daily totals (total steps, running steps, calories, distance, active seconds) and store as daily summary.
- **FR-3.6 (Hourly SpO2 — BigData `0x2A` & Manual SpO2 — BigData `0x49`):** Fetch 24 hourly `(min_spo2, max_spo2)` pairs per day (`0x2A`) and timestamped manual SpO2 readings (`0x49`).
- **FR-3.7 (30-Min Stress — `0x37`):** Fetch 48 × 30-min stress values (`0–100`) per day (`dayOffset 0..6`).
- **FR-3.8 (30-Min HRV — `0x39`):** Fetch 48 × 30-min HRV (RMSSD, ms) values per day (`dayOffset 0..6`).

### FR-4: Real-Time On-Demand Measurements
- **FR-4.1:** Trigger live sensor measurements via `0x69` and stop cleanly via `0x6A` (including on `Ctrl+C` / timeout):
  - Heart Rate (`type=1`, `param=0x00`)
  - Blood Oxygen / SpO2 (`type=3`, `param=0x25`)
  - Stress (`type=8`, `param=0x25`)
  - HRV (`type=10`, `param=0x25`)
- **FR-4.2:** Stream live values to the terminal and persist the final valid measurement (plus optional stream samples) into SQLite with `source='live'`.
- **FR-4.3:** Listen for unsolicited `0x73` alerts during connected sessions (e.g., subtype `0x31` elevated HR alert, subtype `0x0C` battery update) and log/store them.
- **FR-4.4 (Wear Detection — `watchctl worn`):** Check whether the watch is currently worn via fast charging check (`0x03`) followed by a brief PPG `0x69(type=1)` probe that stops early on BPM lock (`Worn: YES`) or watch `not_worn` status (`errCode != 0, 1`), always sending `0x6A` to shut off the LED.

### FR-5: SQLite Persistence, Data Integrity & Zero-Duplication Guarantees
- **FR-5.1 (Database Engine):** Local SQLite 3 database (default `data/watch_health.db`) using WAL journal mode, `FOREIGN KEYS = ON`, and versioned schema migrations.
- **FR-5.2 (Guaranteed Storage & Auditability):**
  - Every sync operation creates a `sync_runs` row recording start/end timestamps, device MAC, firmware version, status (`completed`, `partial`, `failed`), and per-domain counts (`fetched`, `inserted`, `updated`, `unchanged`, `skipped_invalid`).
  - Domain writes execute inside atomic SQLite transactions. If a BLE disconnect occurs mid-sync, already-fetched domains remain committed and the run is marked `partial` with the exact error and remaining domains.
  - Post-commit verification confirms that `inserted + updated + unchanged == valid_fetched` for every synced domain.
- **FR-5.3 (Strict Deduplication):**
  - Enforced **at the database schema level** via composite `PRIMARY KEY` / `UNIQUE` constraints — never relying solely on in-memory Python checks.
  - Re-running `sync` immediately after a completed sync must result in `inserted = 0` and `updated = 0` (except for newly elapsed watch buckets).
  - **In-progress current-day buckets** (e.g., current 15-min step slot, current hour SpO2 min/max, today's `0x48` summary, extending sleep session) use conditional `ON CONFLICT DO UPDATE` so the single row is updated in place without creating duplicates.
  - **Completed historical buckets** remain immutable unless a previously missing value arrives.
- **FR-5.4 (Optional Raw Evidence Archive):** Optionally store raw decoded protocol payload hashes/JSON blobs per sync (`raw_sync_payloads`) or via `--save-raw` flag so data can be audited or re-parsed if parser logic improves.

### FR-6: Host-Side Derived Analytics & Query / Export CLI
- **FR-6.1 (Energy Score / Body Battery):** Compute the 1–100 Energy Score across 288 × 5-min buckets/day from SQLite data (Sleep, HR, HRV, Stress, Steps, Calories, SpO2), replicating the algorithm documented in `D9/J.java` / `D9/C0116l.java`, and store results in `energy_scores` (recomputable idempotently).
- **FR-6.2 (Inspection & Reporting CLI):** Provide CLI subcommands to inspect stored data without connecting to the watch:
  - `summary` (daily/weekly overview of steps, sleep, HR min/avg/max, SpO2, HRV, stress, energy score, battery)
  - `history <metric>` (query date ranges)
  - `verify` (database integrity check, duplicate audit, sync run history, coverage gaps)
  - `export` (CSV / JSON export by table or date range)

---

## 5. Non-Functional Requirements

| Category | Requirement |
| --- | --- |
| **Privacy & Security** | Zero network calls. Local SQLite file permissions restricted to user (`0600`). No hardcoded external APIs. |
| **Reliability** | Strict packet checksum validation (16-byte additive checksum; `0xBC` CRC-16/MODBUS). Automatic retry (up to 3 attempts) on transient BLE timeouts; graceful handling of watch disconnect. |
| **Idempotency** | Running `sync` N times consecutively yields identical database state (`0` duplicates, deterministic row counts). |
| **Performance** | Full 7-day sync completes in `< 30 seconds` over BLE; SQLite queries for 1 year of data complete in `< 100 ms` with proper indexing. |
| **Maintainability** | Modular Python package (`src/watch_companion/`) with clear separation between BLE transport, protocol codecs, sync engine, SQLite repository, analytics, and CLI. Unit-testable without live hardware using captured raw hex fixtures. |
| **Host Cleanliness** | Pure Python + `uv` virtual environment; no `brew install` or system-level modifications. |

---

## 6. Phased Delivery Roadmap

| Phase | Scope | Exit Criteria |
| --- | --- | --- |
| **Phase 1: Core BLE Protocol & SQLite Foundation** | Package scaffold, BLE client (16B + `0xBC` BigData), device handshake (`0x01`, `0x3C`, `0x03`, DIS), SQLite schema + migrations, `sync_runs` audit table. | `connect`, `info`, `battery`, `sync-time` work reliably against live `HK13_XXXX` and persist to SQLite. |
| **Phase 2: Full Historical Sync & Deduplication** | Implement codecs and idempotent upserts for HR (`0x15`, `0x28`), Sleep/Naps (`0x27`, `0x3E`), Steps (`0x43`, `0x48`), SpO2 (`0x2A`, `0x49`), Stress (`0x37`), HRV (`0x39`). | Running `sync` twice in a row against live watch shows `0` new rows on second run; `verify` passes 100% integrity checks. |
| **Phase 3: Config, Live Measurements & Alerts** | Sensor config read/write (`0x16`, `0x2C`, `0x36`, `0x38`), live measurements (`0x69`/`0x6A`), Find Device (`0x50`), unsolicited `0x73` push handling, Low Battery alert. | All configs read/write cleanly; Find Device vibrates watch; live HR/SpO2/Stress/HRV stream and store without duplicates. |
| **Phase 4: Analytics, Reporting & Export** | Host-side Energy Score (`BodyBattery`) calculator, `summary`, `history`, `verify`, and CSV/JSON `export` commands. | Daily reports and Energy Score match watch data; full offline test suite passes with hex fixtures. |
| **Phase 5 (Future): Scheduled Sync / Local UI** | Optional background polling daemon (when watch is in range) and local web dashboard or mobile companion reading the same SQLite DB. | Deferred until Phases 1–4 are complete and validated. |

---

## 7. Acceptance Criteria & Verification Plan

1. **Live End-to-End Persistence Test:** Run `sync` against `HK13_XXXX`, inspect `sync_runs`, and verify every non-zero metric returned by the watch exists in SQLite with matching timestamps and values.
2. **Idempotency / Zero-Duplication Test:** Run `sync` twice back-to-back (and again across a day boundary); verify `inserted = 0` for all unchanged historical buckets and `0` duplicate keys across all tables via `verify`.
3. **Partial-Failure Resilience Test:** Simulate a BLE disconnect mid-sync; verify committed domains are intact, `sync_runs.status = 'partial'`, and a subsequent `sync` cleanly completes missing domains without duplicating earlier ones.
4. **Protocol Unit Tests:** Unit-test every 16-byte and `0xBC` BigData packet encoder/decoder and checksum/CRC-16 validator against real hex fixtures captured from `HK13_XXXX` and verified against `src_apk/decompiled/`.

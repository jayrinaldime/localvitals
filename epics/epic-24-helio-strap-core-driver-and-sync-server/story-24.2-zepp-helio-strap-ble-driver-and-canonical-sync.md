# Story 24.2: `ZeppHelioStrapDriver` &amp; Canonical Rollup Ingestion

**Status:** `[x]` Completed  
**Scope:** `core/`

## Goal
Implement the complete `zepp_helio_strap` BLE driver in `core/src/core/ble/zepp/` and ingest Helio Strap telemetry into LocalVitals' existing canonical tables (plus desired-vs-actual config reconciliation, clock sync, and Find Device vibration), backed by a hardware-free `HelioStrapVirtualTwin` test suite.

## Implementation Tasks
1. **Dependency (`core/pyproject.toml` + `uv.lock`):**
   - Add pinned `pycryptodome` for AES-128-ECB (NIST B-163 ECDH remains pure Python with zero native C build requirements).
2. **Protocol &amp; Transport (`core/src/core/ble/zepp/`):**
   - `crypto_b163.py`: Pure-Python NIST B-163 ECDH (`GF(2^163)`) + `o4g` AES-128-ECB/CRC32/nonce encrypt &amp; decrypt.
   - `channel_v2.py`: ZeppOS Channel V2 (`0016`/`0017`) MTU chunking, ACK (`0x04`), unsolicited packet filtering, `AuthModule2` (Mod `130`), and `EchoModule` (Mod `0`).
   - `gdsp.py`: Non-destructive GDSP Module `75` (`0x004B`) + `00000005` streaming (`0x01 → 0x02 → 0x03 0x00`) with multi-segment pagination and persisted incremental per-stream cursors.
   - `decoders.py`: Typed Pydantic decoders for `0x01` (activity/HR/wear), `0x13` (stress, 1 B/min, `0`/`0xFF`=null), `0x25` (SpO2 v2 `65 B/rec`), `0x48` (sleep `594 B/day`, stage codes `4=light, 5=deep, 7=awake, 8=rem`), `0x49` (HRV RMSSD `6 B/rec` `<IbB>`) / `0x4E` (HRV SDNN `9 B/rec` `<bII>` — `tz_q` precedes `ts`), Mod `22` (realtime steps), Battery (standard `0x2A19` read + Huami `00000006` notify), and Clock (`0x2A2B` `11 B`).
   - `controls.py`: Find Device vibration (Mod `24`), `SettingsModule` V5 schema/read/write (Mod `10`, `ftype=0x0B` bool / `0x10` enum), and Clock write (`0x2A2B` `11 B` `<HBBBBBBBBBb>`).
3. **Canonical Rollup Ingestion (`core/src/core/ble/zepp/driver.py`):**
   - Roll up `0x01` → `heart_rate_5m` (5-min mean BPM) and `activity_15m` (15-min steps + scaled kcal/distance from Mod `22`), `0x25` → `spo2_hourly` (min/max), `0x13` → `stress_30m` (30-min mean), `0x49` → `hrv_30m`, `0x48` → `sleep_sessions` + `sleep_segments`, `00000006` → `battery_readings`, and Mod `22` → `daily_activity_summary`.
   - Reconcile `desired_device_configs` against Mod `10` `HEALTH` settings, store `config_schema_json` on `devices`, log `sync_runs`/`sync_domain_logs`, and trigger `compute_energy_score_for_date()`.
4. **Virtual Digital Twin (`core/tests/twins/helio_strap_twin.py`):**
   - Build in-memory `HelioStrapVirtualTwin` replaying Story 23.3 golden fixtures through `ZeppHelioStrapDriver` to verify auth, encryption, non-destructive close, idempotent re-sync deduplication, and multi-watch merge parity alongside `HK13_XXXX`.

## Automated Unit Test &amp; Lint Criteria
- Unit tests for B-163 ECDH, `o4g` encrypt/decrypt + CRC32 mismatch handling, Channel V2 fragmentation/unsolicited filtering, every decoder, and canonical rollup math.
- End-to-end `HelioStrapVirtualTwin` sync test asserting idempotent DB writes (0 duplicates on second sync) and accurate Energy Score calculation.
- `uv run pytest core/ && uv run ruff check core/ && uv run black --check core/ && uv run mypy core/`.

## Evidence &amp; Artifacts
- [`artifacts/story-24.1-24.3-verification.txt`](./artifacts/story-24.1-24.3-verification.txt) — Full `pytest` (118 passed), `ruff`, `black --check`, and `mypy` verification output including `core/tests/test_zepp_helio_strap.py` and `core/tests/twins/helio_strap_twin.py`.

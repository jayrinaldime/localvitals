# Story 1.3: Sequential Shared-Adapter `ScaleSyncScheduler`, Rate Limiting & Home Assistant MQTT

**Epic:** [Epic 1 — Bluetooth Smart Scale Integration](./README.md)  
**Phase:** Phase 3  
**Status:** `Completed`

## Scope
Integrate smart scale syncing into `sync_server` (`WatchSyncDaemon`) sharing the exact same `BLE_ADAPTER` as the smartwatch, strictly serialized via `_ble_lock` (never running watch and scale BLE sessions in parallel), governed by configurable battery-saving rate limits (`30 min` check interval, `4 h`–`24 h` post-new-data cooldown, daily attempt cap) plus manual override, and publishing per-profile body composition + device-level `battery` sensors to Home Assistant MQTT.

## Tasks
- [x] Create `sync_server/src/sync_server/scale_syncer.py` implementing `ScaleSyncScheduler`:
  - Evaluates persisted `scale_sync_settings` (`sync_interval_minutes`, `post_data_cooldown_minutes`, `max_daily_attempts`, `cooldown_until_utc`, `attempts_today_count`) before touching BLE.
  - Acquires `WatchSyncDaemon._ble_lock` (strictly sequential with smartwatch syncs on the shared `BLE_ADAPTER`).
  - Connects to the scale with 1 automatic retry on transient BlueZ service-discovery disconnect, reads battery (`0x2A19`), runs read-only WLP sync for all mapped slots, closes the session in `finally`, and releases `_ble_lock`.
  - Persists new records via `core` repository (`ignore_before_utc` respected, idempotent ring-buffer backfill), logs battery to `battery_readings`, increments `attempts_today_count`, and sets `cooldown_until_utc = now + post_data_cooldown_minutes * 60` whenever `new_records > 0`.
  - Exposes an on-demand `trigger_scale_sync(device_mac, force=True)` hook bypassing automatic cooldown/daily cap for **"Sync Scale Now"**.
- [x] Wire `ScaleSyncScheduler` into `sync_server/src/sync_server/daemon.py` and HTTP control endpoints (scan/pair/sync-now) so `web_dashboard` and `cli` can trigger sequential BLE actions safely.
- [x] Extend Home Assistant MQTT publisher in `sync_server/` to publish:
  - Per-profile entities: `weight`, `body_fat_pct`, `skeletal_muscle_pct`, `visceral_fat_level`, `bmr_kcal`, `last_weigh_in`.
  - Device-level entity: `battery` (`%`, `device_class: battery`, `state_class: measurement`) on every scale sync for low-battery automations.
- [x] Add mock-transport tests in `sync_server/tests/test_scale_syncer.py` verifying sequential `_ble_lock` exclusion against watch syncs, `30m` check gating, `4h`/`24h` post-data cooldown, daily max-attempt cap, manual force override, `ignore_before_utc` filtering, ring-buffer backfill, and MQTT payloads.

## Acceptance Criteria
- Watch sync and scale sync never hold BLE concurrently (proven via concurrency assertion in unit tests).
- Automatic connections stop for `post_data_cooldown_minutes` after ingesting new records and never exceed `max_daily_attempts` per local day.
- Manual force sync works even during cooldown and queues cleanly behind an in-progress watch sync.
- `uv run pytest sync_server/`, `uv run ruff check sync_server/`, `uv run black --check sync_server/`, and `uv run mypy sync_server/` pass.

## Evidence & Artifacts
- [`story-1.3-tests.txt`](./artifacts/story-1.3-tests.txt) — `uv run black --check`, `uv run ruff check`, `uv run mypy`, and `uv run pytest sync_server/ -v` (`9 passed`).

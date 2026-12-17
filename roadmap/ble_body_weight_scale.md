# Feature: Bluetooth Smart Scale (Omron KRD-703T / HBF-702T WLP Integration)

> **Status:** Phases 1–5 & `D-029` 14-Metric Decoding Implemented; **Phase 5B UI Redesign Spec Finalized**; Phase 6 Profile Write-Back Gated (`epics/epic-01-ble-smart-scale/`)  
> **Target Components:** `core/` (WLP BLE driver + body composition schema + analytics) + `sync_server/` (sequential shared-adapter scale syncer + Home Assistant MQTT) + `cli/` (`watchctl`) + `web_dashboard/` (`/body` UI & API) + `watch-health` skill *(BLE capture is server-only for MVP; `android_app/` receives synced readings via existing mobile pull)*  
> **Related Roadmap:** [`device_digital_twin_architecture.md`](./device_digital_twin_architecture.md) · [`body_metrics_and_blood_pressure.md`](./body_metrics_and_blood_pressure.md) · [`body_measurement_3d_visualization.md`](./body_measurement_3d_visualization.md) · [`done/user_profiles_and_device_ownership.md`](./done/user_profiles_and_device_ownership.md) · [`satellite_ble_scanners.md`](./satellite_ble_scanners.md)

---

## Problem Statement

Weighing yourself daily is a foundational health habit, and the **Omron KRD-703T / HBF-702T** 8-electrode body composition scale is now verified locally over BLE. Live hardware testing and comparison with `openScale` (`OmronWlcHandler.kt`) confirmed two key constraints: (1) we must keep the WLP session **strictly read-only after unlock** (never writing EEPROM to clear unread flags), and (2) the `KRD-703T` continues low-power BLE standby advertisements even when `unread == 0`—meaning naive "connect on every advertisement" behavior would repeatedly wake the scale and drain its batteries. We need a **battery-conscious, configurable** server-side sync pipeline that stays responsive (default `30 min` check cadence), backs off for hours (`4 h`–`24 h`) once new data is captured, caps daily connection attempts via user settings, maps slots `1–4` to LocalVitals profiles, and persists all 14 hardware + 9 derived metrics locally.

---

## Verified Hardware Protocol (`KRD-703T` / `HBF-702T`)

Verified via clean-room testing with [`scripts/omron_scale_proto.py`](../scripts/omron_scale_proto.py) (referencing open-source `openScale` WLC/WLP framing):

- **Advertisement Signature & Standby Behavior:** Local name `BLESmart_<group><model><mac>`, Omron SIG Company ID `0x020E`, advertised `0x181D` Weight Scale UUID. Live testing confirmed the `KRD-703T` continues low-power standby advertisements even when `unread == 0x00` and accepts bonded WLP connections while its display is off.
- **Read-Only After Unlock (Matching `openScale`):** Like `oliexdev/openScale` (`OmronWlcHandler.kt` / `OmronLib.kt`), `core/` performs **no EEPROM writes after unlock** (no unread-flag clearing at `0x0230`) so a misread can never corrupt stored measurements. New records are identified server-side via natural-key deduplication.
- **BLE Bonding + WLP Key:**
  - Linux BlueZ SMP bonding (`Paired` + `Bonded` + `Trusted`) paired with Omron Wellness Link (`WLP`) custom service `ecbe3980-c9a2-11e1-b1bd-0002a5d5c51b`.
  - One-time 16-byte WLP pairing key programming on `b305b680-aee7-11e1-a730-0002a5d5c51b` (`0x02` enter programming → `0x00` + key → `0x8000` ack); all subsequent syncs unlock directly with `0x01` + key (`0x8100` ack) without pairing mode.
- **EEPROM Ring Buffer:**
  - 4 independent user slots (`Slot 1 @ 0x02C0`, `Slot 2 @ 0x0890`, `Slot 3 @ 0x0E60`, `Slot 4 @ 0x1430`), `30` records × `48` bytes per slot, read in 32-byte chunks across `CHR_TX` (`db5b55e0-...`) / `CHR_RX` (`49123040-...`, `4d0bf320-...`, `5128ce60-...`, `560f1420-...`) with XOR BCC validation.
  - Index/settings block at `0x01A0`–`0x02BF` (write pointers, scale clock, and per-slot DOB/sex/height).
  - Always send `endTransmission` (`08 0F 00 00 00 00 00 07`) in a `finally` block to prevent leaving the scale in an `Err` state.
- **14 Hardware Metrics Decoded per 48-Byte Record:**
  - **Whole-Body (6):** Weight (`0.05 kg`), BMI (`0.1`), Body Fat % (`0.1%`), Visceral Fat Level (`0.5`), BMR (`kcal`), Body Age (`years`) + Timestamp.
  - **Segmental (8):** Skeletal Muscle % (`Whole Body`, `Both Arms`, `Trunk`, `Both Legs`) and Subcutaneous Fat % (`Whole Body`, `Both Arms`, `Trunk`, `Both Legs`).
- **9 Derived Metrics Computed in `core/`:** Fat Mass (`kg`), Fat-Free / Lean Mass (`kg`), Skeletal Muscle Mass (`kg`), Subcutaneous Fat Mass (`kg`), Internal/Non-Subcutaneous Fat Mass (`kg`) & `%`, FFMI (`kg/m²`), FMI (`kg/m²`), and Skeletal Muscle-to-Fat Ratio.

---

## Reliability & Battery-Conscious Sync Architecture

Because the `KRD-703T` can be connected to over BLE even in standby and `core/` stays strictly read-only (no EEPROM unread-flag clearing), `sync_server` balances **weigh-in responsiveness** against **scale battery life** using configurable rate limits:

1. **Configurable Sync Cadence & Battery Guardrails (`Settings`):**
   - **Check Interval (`scale_sync_interval_minutes`, default `30` min):** Minimum interval between automatic BLE connection attempts when the scale is seen advertising—giving ≤ 30-minute responsiveness after a weigh-in without hammering the scale.
   - **Post-New-Data Cooldown (`scale_post_data_cooldown_minutes`, default `240` min / `4 h`, configurable up to `1440` min / `24 h`):** As soon as a sync succeeds **and ingests at least one new measurement**, automatic connections are suppressed for this cooldown window so the scale isn't woken again for the rest of the session/day.
   - **Max Daily Connection Attempts (`scale_max_daily_attempts`, configurable in settings, e.g. default `8` / day):** Hard daily cap on how many automatic BLE connection attempts `sync_server` may initiate toward the scale, protecting battery life even if no new measurements are found.
   - **Manual Override (`Sync Scale Now`):** An explicit user action in the Web UI or `watchctl scale sync` bypasses the automatic cooldown/cap for immediate on-demand readout.
2. **Single Shared `BLE_ADAPTER` — Strictly Sequential Execution:**
   - Scale syncing runs inside `sync_server` on the **exact same `BLE_ADAPTER`** already used by the smartwatch (`HK13_XXXX`).
   - Watch syncing and scale syncing **never run in parallel**: both serialize through the daemon's single `_ble_lock` (whichever job is triggered first runs to completion before the next begins, e.g., watch sync → scale sync or scale sync → watch sync), completely avoiding BlueZ adapter contention and D-Bus collisions.
   - When the rate-limit window allows, `sync_server` acquires `_ble_lock`, connects to the scale (with 1 automatic retry on transient BlueZ service-discovery disconnect), reads battery (`0x2A19`), unlocks via WLP, reads mapped slots, closes the session cleanly, and releases `_ble_lock`.
3. **30-Record EEPROM Ring-Buffer Safety Net (Zero Data Loss):**
   - Because the scale retains the last **30 measurements per user slot** in non-volatile EEPROM, infrequent or delayed syncs (every `30 min`, or after a `4 h`–`24 h` post-data cooldown) **never lose measurements**.
   - Every readout scans the mapped slot ring buffers and **automatically backfills any missed records**, deduplicating idempotently by `(user_id, source_device_mac, measured_ts_utc)`.
4. **Safe Teardown & Clock Hygiene:**
   - Always close the WLP session (`endTransmission`) in a `finally` block even on partial read errors.
   - Optionally sync `Current Time (0x2A2B)` when scale clock drift exceeds a threshold (e.g. `> 2 min`).

---

## Multi-User Profile Mapping (`Slots 1–4` → LocalVitals Profiles)

Because the `KRD-703T` separates household members into 4 physical on-device slots (`Slot 1`–`Slot 4`), attribution is deterministic without fragile weight-guessing:

- **Per-Slot Mapping Table / Config (`scale_slot_mappings`):** Maps `(device_mac, slot_index 1..4) -> user_id`, with an optional `ignore_before_utc` watermark per slot so pre-existing/previous-owner records on a newly onboarded scale are never imported, plus `profile_sync_pending` tracking so profile edits (`birth_date`, `sex`, `height_cm`) in LocalVitals can be pushed back to the mapped scale slot once the safe write protocol is verified.
- **Full Birthday on User Profile (`users.birth_date`):** Add `birth_date` (`YYYY-MM-DD`, keeping `birth_year` synced for backwards compatibility) to `users` so LocalVitals matches the scale's full DOB field, and keep `users.height_cm` in sync whenever height is updated in the web app.
- **Unmapped Slots Ignored:** Any slot not bound to a LocalVitals `user_id` is skipped during ingestion (preventing guest or other-user data from leaking into another profile).
- **Server-Only BLE Scope (MVP):** Only `sync_server/` connects to the scale over BLE. `web_dashboard/` and `android_app/` automatically display per-profile weight and body composition via existing REST and mobile-pull endpoints.

---

## Implementation Roadmap (Phased)

### Phase 1 — Core WLP Driver, Secret Store & Unit Tests (`core/`)
- [x] Add `core/src/core/ble/scales/omron_wlp.py` (clean-room WLP framing, XOR BCC, 4-channel TX/RX reassembly, 48-byte `KRD-703T`/`HBF-702T` whole-body + segmental decoder, EEPROM header/profile parser, and standard BLE Battery Service `0x180F`/`0x2A19` readout).
- [x] Store the 16-byte WLP pairing key in a `chmod 600` secret file under `<data_dir>/secrets/` (outside SQLite DB, backups, and git, aligned with `D-022` `DeviceSecretStorePort`).
- [x] Add `core/tests/test_omron_wlp.py` with anonymized golden 48-byte replay fixtures (whole-body + segmental + blank/erased EEPROM + corrupted BCC).

### Phase 2 — Database Schema & Derived Analytics (`core/`)
- [x] Extend `body_weight_logs` (or add a companion `body_composition_details` table linked 1:1 to `body_weight_logs.log_id`) with additive nullable columns for `bmi`, `source_device_mac`, `scale_slot_index`, `skeletal_muscle_pct`, `visceral_fat_level`, `bmr_kcal`, `body_age_years`, `subcutaneous_fat_pct`, and the 6 segmental zone percentages (`arms`/`trunk`/`legs` × `muscle`/`subcutaneous_fat`), plus a natural unique index on `(user_id, source_device_mac, measured_ts_utc)` for idempotent ring-buffer backfill.
- [x] Enforce source-aware semantics: **`ble_scale` records** persist all 14 hardware metrics and compute all 9 derived metrics (Fat Mass, Lean Mass, Skeletal Muscle Mass, Subcutaneous/Internal Fat Mass, FFMI, FMI, Muscle-to-Fat Ratio); **`manual` records** only accept/store **Weight** and **BMI** and leave all other body-composition and derived fields `NULL` (not computed/synthesized).
- [x] Extend `core.queries.body` to expose the hardware + derived metrics for `ble_scale` records in `build_health_report()`, plus range-aware summary statistics (`1d`, `30d`, `90d`, `1y`, `all`, and custom date windows such as Month-to-Date): **first → latest delta** across all weight & composition metrics (`1d` compares latest vs. previous day/reading), along with **Min**, **Max**, **Mean**, and **Median** (typical weight) over the selected window.
- [x] Add `birth_date` (`YYYY-MM-DD`, nullable, auto-syncing `birth_year`) to `users`, and add `scale_slot_mappings` table (`device_mac`, `slot_index`, `user_id`, `ignore_before_utc`, `profile_synced_hash`, `profile_synced_utc`) so multi-user slot routing and profile drift detection are persisted in DB (and manageable via CLI/Web).

### Phase 3 — Battery-Conscious `sync_server/` Scale Syncer & MQTT (`sync_server/`)
- [x] Add `ScaleSyncScheduler` to `WatchSyncDaemon` sharing the existing `BLE_ADAPTER` and strictly serialized with watch syncing via `_ble_lock` (never running watch and scale BLE sessions in parallel; whichever is due/triggered first completes before the other starts), with 1-retry GATT connect, `0x2A19` battery readout, read-only WLP unlock + EEPROM read for all mapped slots, and idempotent DB upsert.
- [x] Enforce configurable battery-saving rate limits: `scale_sync_interval_minutes` (default `30` min), `scale_post_data_cooldown_minutes` (default `240` min / `4 h` after ingesting new records, configurable up to `24 h`), and `scale_max_daily_attempts` (daily connection attempt cap), plus an on-demand manual sync trigger.
- [x] Publish per-profile Home Assistant MQTT entities (`weight`, `body_fat_pct`, `skeletal_muscle_pct`, `visceral_fat_level`, `bmr_kcal`, `last_weigh_in`) upon every new record, plus a device-level `battery` sensor (`%` from `0x2A19`, `device_class: battery`) on every scale sync for low-battery alerts.
- [x] Add mock-transport tests in `sync_server/tests/` verifying check-interval gating, post-new-data `4 h`/`24 h` cooldown, daily max-attempt cap, manual override, lock coordination, ring-buffer backfill, slot routing, and `ignore_before_utc` filtering.

### Phase 4 — CLI Onboarding, Troubleshooting & Management (`cli/`)
- [x] Add `watchctl scale pair` / `watchctl scale repair` (one-time or re-pairing BlueZ bond + 16-byte WLP key programming into `<data_dir>/secrets/`), `watchctl scale sync` (manual readout + battery check), `watchctl scale inspect` (GATT/battery/EEPROM header & raw-record troubleshooting diagnostics), and `watchctl scale map-slot <slot> --user <slug> [--since YYYY-MM-DD]` commands.
- [x] Document the clean-room `KRD-703T` WLP protocol in `docs/omron_krd703t_spec.md` (with anonymized vectors only).

### Phase 5 — Web Dashboard, Settings, Profile Sync UI, Mobile Pull & `watch-health` Skill (`web_dashboard/`, `skills/watch-health/`)
- [x] Add full **Birthday (`birth_date`)** editing to the Web User Profile UI (auto-updating `birth_year`), keep `users.height_cm` synced when height is updated in `/body` or Profile, and allow mapping each user to a scale slot (`1–4`) from the Web UI.
- [x] Add a **Smart Scales** section in **Settings** (`web_dashboard/`) for adding/pairing/re-pairing scales, mapping users to scale slots (`1–4`), configuring scale sync settings (`scale_sync_interval_minutes`, `scale_post_data_cooldown_minutes`, `scale_max_daily_attempts`), viewing battery level, and triggering **"Sync Scale Now"**.
- [x] Enhance `/body` in `web_dashboard/` (and `BodyLogsContent.kt` in `android_app/`) with range-aware comparisons (`1D` compares latest vs. previous weigh-in; `30D`/`90D`/`1Y`/`All` show start-to-latest deltas across all metrics plus **Min / Max / Mean / Median** weight stats), manual logging restricted to **Weight** and **BMI**, and full whole-body + 3-zone segmental cards for `ble_scale` records.
- [x] Expose full body composition & segmental fields in `GET /api/v1/body/summary` and `GET /api/v1/health-report`.
- [x] Include new `ble_scale` weight/body-fat entries in `GET /api/v1/sync/mobile/pull` so `android_app/` stays automatically up to date without needing mobile BLE scale code.
- [x] Update the **`watch-health` skill** (`skills/watch-health/` & `watch_api.py`) so it can:
  - Retrieve synced scale measurements (all 14 hardware + 9 derived metrics) and scale battery level, and trigger an on-demand scale sync.
  - Create/update user profiles (`birth_date`, `sex`, `height_cm`), map users to scale slots (`1–4`), and sync profiles to the scale (once Phase 6 write-back is enabled).
  - Run scale **pair / re-pair** and **troubleshooting** workflows (`inspect`, bond/WLP key reset, EEPROM index/header diagnostics) via `watchctl scale` / backend endpoints.

### Phase 5B — Body UI Redesign, Hardware Rating Badges, Independent Profile Units & Dark/Light Mode Parity (`core/`, `web_dashboard/`, `android_app/`)
- [ ] **Hardware Rating Badges (`core/`, `android_app/`, `web_dashboard/`):** Decode Omron's 4-bit hardware judgement codes (`Low / Normal / High / Very High`) from the 48-byte packet (backfilling from `raw_payload_hex`) and display polarity-aware rating pills (high skeletal muscle = Emerald; high fat/visceral = Amber/Rose) on whole-body & 8-electrode segmental zones.
- [ ] **Independent Per-Profile Units (`users.weight_unit`, `height_unit`, `tape_unit`):** Allow each profile to independently pick Weight (`kg | lb`), Height (`cm | ft/in`), and Body Tape (`cm | in`) on both Android and Web (defaulting from `unit_system`, storing canonical metric), and fix all derived mass readouts (Fat Mass, Lean Mass, Skeletal Muscle Mass, Subcutaneous/Internal Fat Mass) to respect `weight_unit`.
- [ ] **Android Body & Settings Redesign (`android_app/`):** Unified top-level range bar (`1D | 30D | 90D | 1Y | All`), merged `WeightSummaryCard` with range-aware scrubbable sparkline, upgraded 2-column `ScaleCompositionCard` with lean-vs-fat bar & deltas, 3-tab `ScaleDetailModalSheet` (`Trends | Segmental | All Metrics`), read-only `WeighInDetailSheet` for `[Scale]` rows (with mixed-mode preservation when a manual weigh-in is logged), and `Settings → Smart Scale` card (battery, slot, policy status, remote `Sync Scale Now`).
- [ ] **Web `/body` & `/device` Redesign + Dark/Light Mode Parity (`web_dashboard/`):** Refactor `/body` into clean `Weight & Scale` sub-tab (4-card KPI strip combining `BMI & Height`, synchronized `echarts.connect` Weight + Composition charts, 2-column 8-Electrode Segmental Zones + Unit-Aware Derived Metrics, History table + Scale Weigh-In detail modal + `+ Log ▾` manual modals), upgrade `SmartScalesCard` with last-sync/cooldown/daily-attempts + `ignore_before_date`, and enforce strict Dark & Light Mode semantic CSS tokens (`viz-card`, `viz-pill`, CSS variables, theme-aware ECharts tooltips/axes).

### Phase 6 — Scale Profile Write-Back (`birth_date`, `sex`, `height_cm` → Scale Slot)
- [ ] **Hardware Protocol Verification (Required Gate):** Verify the safe write mechanism on the live `KRD-703T` in `scripts/omron_scale_proto.py` (testing standard BLE User Data Service `0x181C` `0x2A85`/`0x2A8C`/`0x2A8E` + `0x2A9F` UCP vs. WLP EEPROM settings block + checksum/mirror) and confirm round-trip readback without corrupting stored measurements.
- [ ] Implement verified profile write-back in `core/src/core/ble/omron_wlp.py` and wire `sync_server` to automatically push pending `birth_date`, `sex`, and `height_cm` updates to the mapped scale slot whenever a user's profile changes in the Web UI.

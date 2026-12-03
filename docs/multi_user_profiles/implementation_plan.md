# Multi-User Profiles: Comprehensive Review & Code Change Blueprint

This document reviews subtle edge cases across [`db_design.md`](./db_design.md) and [`ux_design.md`](./ux_design.md), and maps out the exact code changes across all 5 packages in the monorepo.

---

## 1. Pre-Implementation Review: 7 Edge Cases Addressed

| # | Area | Edge Case Found | How We Handle It Cleanly |
| --- | --- | --- | --- |
| 1 | **BLE Ops in `web_dashboard`** | `sync_server` and `web_dashboard` are separate Docker containers, yet `/device` needs live `ble_scan`, `ble_probe_history`, and `0xFF` reset. | `web-dashboard` **already** mounts `/var/run/dbus:ro` ([`docker-compose.yml`](../../docker-compose.yml)) and runs `core` BLE via [`sync_runner.py`](../../web_dashboard/backend/src/web_dashboard/sync_runner.py). We run `scan`/`probe`/`reset` through a single-flight BLE lock in `web_dashboard`—no custom IPC daemon needed. |
| 2 | **BLE `0xFF` Codec** | [`core/protocol/system.py`](../../core/src/core/protocol/system.py) does not yet implement factory reset (`0xFF`). | Add `CMD_FACTORY_RESET = 0xFF` (per [`docs/bluetooth_spec.md`](../bluetooth_spec.md)) + `factory_reset()` and `probe_history_days()` helpers in `core/ble/`. |
| 3 | **Deleting Default Profile** | If the user permanently deletes the profile with `is_default = 1`, `watchctl` / `watch-health` fallback could break. | In the delete transaction, if the deleted user had `is_default = 1` and other users remain, automatically promote the lowest `user_id` remaining profile to `is_default = 1`. |
| 4 | **`max` Merge on Non-Scalar Metrics** | `max` is obvious for HR/Steps/Stress/HRV, but needs explicit rules for `spo2_hourly`, `sleep_sessions`, and daily totals. | `spo2_hourly`: `MAX(min_spo2)` & `MAX(max_spo2)` per hour; `sleep_sessions`: pick the overlapping session with the highest `total_min` (`daily_notes` still overrides on top); `daily_activity_summary`: sum merged `activity_15m` buckets (fallback `MAX(total_steps)` if no 15m buckets). |
| 5 | **Backend Cache Isolation** | [`web_dashboard/cache.py`](../../web_dashboard/backend/src/web_dashboard/cache.py) currently caches queries without `user_id`. | Scope every cache key by `user_id` (and `device_mac` for device endpoints) so switching profiles never leaks cached responses. |
| 6 | **Avatar Processing** | Uploading raw phone photos (5–10 MB with GPS EXIF) shouldn't bloat disk or leak location metadata. | Add `pillow` to `web_dashboard` backend dependencies only (keeps `core`/`sync_server` lean); center-crop to `256×256` WebP, strip EXIF, save to `data/avatars/user_<id>.webp`. |
| 7 | **`sync_server` Watch Discovery** | Currently pinned to one static `WATCH_MAC` env var. | Query `device_assignments WHERE is_active = 1` on each poll/sync cycle so watches added/removed in the UI take effect automatically with zero container restarts. |

---

## 2. File-by-File Code Change Blueprint (6 Incremental Phases)

Each phase is self-contained, testable, and keeps `pytest` + `ruff` + `mypy` + `biome` + `tsc` green before moving to the next.

### Phase 1 — Core Database `v2`, Migration Engine & Multi-Watch Merge Layer (`core/`)
- **[`core/src/core/db/models.py`](../../core/src/core/db/models.py):** Add `User`, `DeviceAssignment`, `SchemaMigration`; update the 8 Tier A tables (`user_id` + `source_device_mac` with `ON DELETE RESTRICT`), 2 Tier B tables (`energy_scores_5m`, `daily_notes` with `user_id`), `Device.is_archived`, and `SyncRun.{user_id, assignment_id}`.
- **`core/src/core/db/migrations/` (new):** `v002_multi_user.py` + runner (`ensure_schema_v2`, `migrate_v1_to_v2`, automatic timestamped backup, `--dry-run` on copy, row-count parity + `PRAGMA foreign_key_check` gate).
- **[`core/src/core/db/connection.py`](../../core/src/core/db/connection.py):** Startup `v2` schema-version guard (fail fast on unmigrated `v1` DB), generalize `build_notes_write_engine` → `build_app_write_engine`, extend `get_sync_version_token(session, user_id=...)` with `users` + `device_assignments`.
- **[`core/src/core/db/repository.py`](../../core/src/core/db/repository.py) & [`verifier.py`](../../core/src/core/db/verifier.py):** Add CRUD for `users` and `device_assignments` (including atomic default-profile promotion on delete); thread `user_id` into all upserts and natural-key verification checks.
- **New `core/src/core/queries/merge.py` + update [`intraday.py`](../../core/src/core/queries/intraday.py), [`rollups.py`](../../core/src/core/queries/rollups.py), [`device.py`](../../core/src/core/queries/device.py), [`report.py`](../../core/src/core/queries/report.py), [`energy_score.py`](../../core/src/core/analytics/energy_score.py):** Scope all queries by `user_id`, dynamically merge multi-watch overlaps using `users.merge_strategy` (default `max`), and echo `profile` metadata in `build_health_report`.
- **[`core/src/core/protocol/system.py`](../../core/src/core/protocol/system.py), [`core/src/core/sync/engine.py`](../../core/src/core/sync/engine.py):** Add `0xFF` factory reset + `probe_history_days()`, and route `SyncEngine` writes to the watch's active `user_id` from `device_assignments`.

### Phase 2 — CLI Profile & Migration Commands (`cli/`)
- **[`cli/src/cli/main.py`](../../cli/src/cli/main.py):**
  - Add `watchctl db migrate` (`--dry-run`, `--default-user-name`, `--default-user-slug`, `--timezone`).
  - Add `watchctl profile create | list | edit | delete | use` (with explicit permanent-deletion confirmation).
  - Add `watchctl device add | remove | list` (with `> 1 day` probe prompt and `0xFF` reset / unreachable confirmation).
  - Add optional `--user <slug|id>` to `sync`, `export`, `verify`, and query commands.

### Phase 3 — Multi-User `web_dashboard` Backend API (`web_dashboard/backend/`)
- **New `routers/users.py`:** `GET/POST /api/v1/users`, `PUT/DELETE /api/v1/users/{user_id}`, `GET/PUT/DELETE /api/v1/users/{user_id}/avatar` (Pillow `256×256` WebP + EXIF strip in `data/avatars/`).
- **Update [`routers/device.py`](../../web_dashboard/backend/src/web_dashboard/routers/device.py) & [`sync_runner.py`](../../web_dashboard/backend/src/web_dashboard/sync_runner.py):** Multi-watch endpoints (`GET /api/v1/users/{id}/devices`, `POST /api/v1/ble/scan`, `POST /api/v1/ble/probe`, `POST /api/v1/users/{id}/devices`, `DELETE /api/v1/users/{id}/devices/{mac}` with `0xFF` reset + `force_without_reset` flag), plus per-device `sync` and `config`.
- **Update [`routers/dashboard.py`](../../web_dashboard/backend/src/web_dashboard/routers/dashboard.py), [`trends.py`](../../web_dashboard/backend/src/web_dashboard/routers/trends.py), [`notes.py`](../../web_dashboard/backend/src/web_dashboard/routers/notes.py), [`meta.py`](../../web_dashboard/backend/src/web_dashboard/routers/meta.py), [`report.py`](../../web_dashboard/backend/src/web_dashboard/routers/report.py), [`cache.py`](../../web_dashboard/backend/src/web_dashboard/cache.py):** Accept `?user=<id|slug>` (falling back to `is_default = 1`), scope cache keys by `user_id`, and include `users_count` / `active_user` in `/api/v1/meta`.

### Phase 4 — `web_dashboard` Frontend UI (`web_dashboard/frontend/`)
- **New `state/profile.ts` + updated [`api/client.ts`](../../web_dashboard/frontend/src/api/client.ts) & [`api/types.ts`](../../web_dashboard/frontend/src/api/types.ts):** Active profile state persisted in `localStorage`, threaded into every TanStack Query key and API request.
- **New `components/profile/`:** `ProfileSwitcher.tsx` (top-right avatar/initials pill + popover), `ProfileModal.tsx` (create/edit/avatar upload + permanent-delete confirmation), and `OnboardingWizard.tsx` (2-step Welcome Wizard when `users.length === 0`).
- **Update [`AppShell.tsx`](../../web_dashboard/frontend/src/components/layout/AppShell.tsx) & [`App.tsx`](../../web_dashboard/frontend/src/App.tsx):** Mount `ProfileSwitcher`, conditionally render `OnboardingWizard` on empty DBs, and show a clean "No watch paired" banner on Overview when a profile has 0 watches.
- **Update [`DevicePage.tsx`](../../web_dashboard/frontend/src/pages/DevicePage.tsx) + new `components/device/AddWatchModal.tsx` & `RemoveWatchModal.tsx`:** Multi-watch strip, BLE scan + `> 1 day` history probe modal, and `0xFF` reset / unreachable fallback modal.

### Phase 5 — Dynamic Multi-User `sync_server` (`sync_server/`)
- **[`sync_server/src/sync_server/daemon.py`](../../sync_server/src/sync_server/daemon.py), [`ble_ops.py`](../../sync_server/src/sync_server/ble_ops.py), [`mqtt_bridge.py`](../../sync_server/src/sync_server/mqtt_bridge.py):** Dynamically load all active `device_assignments` each cycle, sync each watch under its active `user_id`, and namespace Home Assistant MQTT discovery topics/entities per profile (`<slug>`).

### Phase 6 — `watch-health` Skill & Docs (`skills/watch-health/`, `decisions.md`, `roadmap/`)
- **[`skills/watch-health/scripts/health_report.py`](../../skills/watch-health/scripts/health_report.py) & [`watch_api.py`](../../skills/watch-health/scripts/watch_api.py):** Support `WATCH_USER` from `.env` + `--user <slug>` override, pass `?user=` to the backend, and surface the echoed `profile` in reports.
- Update [`decisions.md`](../../decisions.md), [`notes.md`](../../notes.md), and archive [`roadmap/user_profiles_and_device_ownership.md`](../../roadmap/user_profiles_and_device_ownership.md) → `roadmap/done/` once all phases are complete and verified.

---

## 3. Verification Strategy
- **Unit & Integration Tests:** Full `v1 → v2` migration test on a synthetic populated `v1` SQLite DB asserting 100% row-count parity, `PRAGMA integrity_check == ok`, `PRAGMA foreign_key_check == 0`, watch delete preserving history, watch handoff isolation, concurrent multi-watch `max` merging, and permanent profile cascade deletion.
- **Linters & Typechecks:** `uv run pytest`, `ruff`, `black --check`, `mypy`, plus frontend `biome check`, `tsc --noEmit`, `vitest`, and `vite build`.
- **Production Cutover:** Run `watchctl db migrate --dry-run` on a copy of the live `watch_health.db` before running the live migration and restarting Docker.

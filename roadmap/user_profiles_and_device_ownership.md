# Feature: Multi-User Profiles & User-Owned Health Data

> **Status:** In Design (`feature/multi-user-profiles`)  
> **Design Docs:** [`db_design.md`](../docs/multi_user_profiles/db_design.md) · [`ux_design.md`](../docs/multi_user_profiles/ux_design.md) · [`implementation_plan.md`](../docs/multi_user_profiles/implementation_plan.md)  
> **Target Components:** `core/` (shared DB, `SyncEngine`, queries) + `cli/` (`watchctl`) + `sync_server/` + `web_dashboard/` + `android_app/` + `watch-health` skill  
> **Related Roadmap:** [`satellite_ble_scanners.md`](./satellite_ble_scanners.md) · [`android_mobile_app.md`](./android_mobile_app.md) · [`home_assistant_integration.md`](./home_assistant_integration.md) · [`done/watch_health_skill_remote_api.md`](./done/watch_health_skill_remote_api.md)

---

## Goal

Support **multiple user profiles on a single self-hosted server** where all health data is owned by the **user profile** rather than the physical watch. Users can change, upgrade, or delete/unlink a watch at any time without losing any historical data, and the same physical watch can later be reassigned to a different user profile on the same server with clean data isolation:

- **Watch Deletion / Upgrade Preserves Server History & Wipes Watch:** If a watch is initially linked to **Profile A** and later deleted from Profile A, the server attempts a **watch factory reset (BLE `0xFF`)** to erase the data stored on the physical watch itself (prompting the user to confirm continuing if the watch is unreachable over BLE), while all historical health data on the server remains intact and visible to Profile A.
- **Clean Watch Handoff Between Profiles:** If **Profile B** is created on the same server and pairs/assigns that same physical watch, all new data synced from that watch is linked to **Profile B**—keeping Profile A's and Profile B's datasets cleanly separated so their readings never mix.
- **Simple Profile Switching (No Cross-Profile Privacy Locks for Now):** Health data is strictly separated per profile, but anyone using the same server can freely switch profiles and view any profile's data (trusted household model; per-profile login/access control is out of scope for v1).
- **Multi-Watch per User & Consistent Data Merging:** A single user can own and wear multiple watches concurrently (e.g., two watches at the same time, or a daytime watch + sleep band). Overlapping readings across watches for the same time span are merged into one consistent value per metric—never double-counted (e.g., walking while wearing two watches produces one step count for that interval, not 2×).

---

## Why This Matters

Today, every biometric table in `core/` (`heart_rate_5m`, `activity_15m`, `daily_activity_summary`, `spo2_hourly`, `stress_30m`, `hrv_30m`, `sleep_sessions`, `point_measurements`, `energy_scores_5m`) is keyed by `device_mac` with `ForeignKey("devices.device_mac", ondelete="CASCADE")`, and `daily_notes` is single-user (`local_date` primary key). Decoupling health history from physical hardware enables:
- Seamless hardware upgrades or replacements (continuity of multi-year trends across watches).
- Household / multi-user self-hosting on one server without spinning up separate containers or databases.
- Safe device reuse/handoff between family members without data loss or cross-profile contamination.

---

## Planned Capabilities

1. **User Profiles & Device Assignment Model (`core/`):**
   - Add a `users` (profile) table (`user_id`, `display_name`, `slug`, `timezone`, optional personal metadata such as height/birth year/units, optional local profile picture `avatar_path` / `avatar_updated_utc`, `created_utc`, `updated_utc`).
   - Add a `device_assignments` table (`assignment_id`, `device_mac`, `user_id`, `assigned_at_utc`, `unassigned_at_utc`, `is_active`) to track watch ownership over time.
   - Enforce at most **one active owner per physical `device_mac`** at any given time (while allowing a single user to own multiple watches over time, or even concurrently).
2. **User-Linked Health Data (No Cascade Delete from Watch):**
   - **Raw per-watch telemetry tables** (`heart_rate_5m`, `activity_15m`, `daily_activity_summary`, `spo2_hourly`, `stress_30m`, `hrv_30m`, `sleep_sessions`, `point_measurements`) are keyed by `(user_id, source_device_mac, ...)` with `source_device_mac` as a non-cascading provenance column (no `ON DELETE CASCADE` from `devices`), so raw samples from concurrently worn watches are preserved losslessly without overwriting each other and deleting a watch never deletes any user health records.
   - **User-level derived & personal tables** (`energy_scores_5m`, `daily_notes`, plus future non-watch domains such as workouts, body metrics, BP, glucose, diet, and medications) are keyed by `user_id` only (no `source_device_mac`).
   - **Operational/hardware tables** (`devices`, `device_configs`, `desired_device_configs`, `battery_readings`, `device_alerts`, `sync_runs`) remain associated with `device_mac` (and active `assignment_id` / `user_id` where relevant); `devices` rows are retained/soft-archived on delete rather than hard-deleted so `device_assignments` and `sync_runs` audit history stay intact.
3. **Watch Deletion & Add/Pair Reset (`0xFF`) + Initial Import Rule (`core/` + `sync_server/`):**
   - **When deleting a watch (`AA:BB:CC:DD:EE:FF`) from Profile A:**
     1. Attempt a **BLE Factory Reset (`0xFF`, see [`docs/bluetooth_spec.md`](../docs/bluetooth_spec.md))** on the physical watch so all on-device rolling data and state are wiped clean (no automatic final sync—users who want a last sync can trigger Sync manually before deleting).
     2. **If the watch is unreachable over BLE** (out of range or powered off), prompt the user to confirm whether they still want to continue deleting the watch from the server without resetting the physical device.
     3. Close the active `device_assignments` row (`unassigned_at_utc = now`, `is_active = 0`) and clear any stale server-side `desired_device_configs` for that watch (so Profile A's old desired overrides are not later pushed onto a reset or reassigned watch), while keeping all `user_id = A` server health data untouched.
   - **When adding/pairing a watch to a profile (e.g., Profile B):**
     1. Inspect/probe the watch's stored history on initial pairing: if the watch already contains **more than 1 day of data**, alert the user that the watch has prior historical data (e.g., it may be pre-owned or previously worn by someone else) and ask whether they want to **reset the watch (`0xFF`)** to start fresh or keep/import the existing data.
     2. Create a new active assignment (`user_id = B`, `assigned_at_utc = now`, `is_active = 1`).
     3. Leave the watch on **whatever its current (or post-reset default) settings are**; `SyncEngine` reads them into `device_configs` on first sync, and Profile B can adjust them anytime in `/device`.
   - **Initial Import Rule on Add:**
     - **≤ 1 day of data on the watch:** Automatically import it into the new user's profile (e.g., if the user wore the watch for a few hours before pairing it).
     - **> 1 day of data on the watch:** Prompt the user to either **reset the watch (`0xFF`)** to start fresh or explicitly **keep/import** the existing data into their profile.
4. **Simultaneous Multi-Watch Merging Engine (`core/`):**
   - Allow a user to have multiple simultaneously active watches (with optional **device priority order** or per-metric preference, e.g., primary daytime watch vs. overnight sleep band).
   - Provide a deterministic **multi-watch reconciliation / merge layer** over the user's raw per-watch records so overlapping time spans always yield one consistent user timeline without double-counting:
     - **Steps, Calories & Distance (`activity_15m` & daily totals):** Never sum overlapping 15-minute buckets across watches. Resolve each `(local_date, slot_index)` to a single value (e.g., primary-watch priority when worn/non-zero, or configurable `max` / `average` across worn watches) and derive unified daily totals from the merged 15-minute buckets rather than summing each watch's `daily_activity_summary`.
     - **Continuous Biometrics (`heart_rate_5m`, `stress_30m`, `hrv_30m`, `spo2_hourly`):** Merge overlapping time slots into one canonical reading per slot (e.g., primary-watch priority or median/mean across concurrently worn watches; for hourly SpO2, consistent min/max aggregation).
     - **Sleep & Naps (`sleep_sessions`):** Detect overlapping sleep windows across watches and resolve to one canonical sleep session (preferring the user's designated sleep watch or highest-completeness session, while preserving `daily_notes` ground-truth overrides on top).
     - **Energy Score (`energy_scores_5m`):** Compute per `user_id` directly from the merged biometric streams so Energy Score reflects the user's unified day rather than per-watch fragments.
5. **Multi-User & Multi-Watch Sync + Interactive BLE Bridge (`sync_server/`):**
   - Dynamically sync all watches that currently have an active user assignment (instead of a single static `WATCH_MAC` env var), routing each watch's telemetry to its active `user_id`.
   - Expose an interactive BLE command bridge for `web_dashboard/` (`ble_scan` for discovering nearby watches, `ble_probe_history` for checking `> 1 day` of data on add, and `ble_factory_reset` for `0xFF` with immediate reachability feedback on delete).
   - Automatically stop scanning/syncing watches with no active assignment, and resume syncing when assigned to a profile.
   - Namespace Home Assistant MQTT discovery topics and entities per profile so multiple users on one server have independent presence, wear, battery, and health sensors.
6. **Profile & Watch Management UI (`web_dashboard/`):**
   - Add a lightweight profile switcher + profile creation, editing (including local profile picture upload/removal stored under `data/avatars/` with EXIF stripped and initials fallback), and **deletion** UI so users on the same server can switch between profiles freely without per-profile logins or privacy restrictions.
   - **Permanent Profile Deletion:** Deleting a profile displays a confirmation pop-up warning that **the deletion is permanent (forever) and all health data for that profile will be lost if you proceed**. If the user clicks **OK**, the server permanently deletes the profile and all of its associated health data (and unlinks any assigned watches). *(Per-user data export for backup prior to deletion will be tracked as a separate roadmap feature.)*
   - Update `/device` so each user can add/pair multiple watches (checking if the watch already holds **more than 1 day of data** and prompting to **reset (`0xFF`)** in case it is pre-owned or has another user's history), set watch priority/merge preferences, swap/upgrade a watch, or delete a watch—with clear UX confirmation that **deleting a watch attempts a factory reset (`0xFF`) on the watch itself (or asks to continue if unreachable via BLE) while preserving all historical health data on the server**.
   - Scope all dashboard views, `daily_notes`, `/api/v1/version`, and `/api/v1/health-report` to the selected `user_id`, seamlessly displaying unified merged history across past and concurrently worn watches.
7. **CLI, Mobile & Skill Integration (`cli/`, `android_app/` & `watch-health`):**
   - Add full **profile configuration & management** to `watchctl` (`cli/`): create, list, edit, delete (with explicit permanent-deletion confirmation), and set the default profile (e.g., `watchctl profile create/list/edit/delete/use`), manage per-profile watch assignments & priority/merge preferences (including the `> 1 day` add prompt and `0xFF` delete reset flow), and accept `--user <slug|id>` on sync, query, and export commands.
   - Support selecting a target `user_id` / profile slug (reusing the existing server-level `WATCH_API_TOKEN`) so `watch-health` and `android_app` query the chosen profile's health data and send watch commands (`sync`, `find`, `config`) to that profile's currently active watch(es).
   - **AI Skill Profile Pinning (`watch-health`):** Pin the owner's profile via `WATCH_USER=<slug>` in the local skill `.env` (alongside `WATCH_API_URL` and `WATCH_API_TOKEN`), falling back to the server's `is_default = 1` profile if unset. Every `/api/v1/health-report` response echoes the active `profile` (`slug` + `display_name`) so the AI never silently mixes profiles; switching to another profile requires an explicit `--user <slug>` flag or user request.
8. **In-Place Migration for Existing Single-User Databases (`watchctl db migrate`):**
   - Provide an explicit, transactional CLI migration (`watchctl db migrate`) with automatic timestamped backup and `--dry-run` verification that creates a default profile (`is_default = 1`), creates an active `device_assignments` record for the existing watch, backfills `user_id` across all existing tables, and replaces `ON DELETE CASCADE` on `devices.device_mac` with `ON DELETE RESTRICT`.
   - Containers/services check `schema_migrations` on startup and fail fast with clear instructions if an unmigrated `v1` database is detected.

---

## Confirmed Design Decisions

- **Default Multi-Watch Merge Strategy:** Default `users.merge_strategy = 'max'` (take the highest value per data point across concurrently worn watches, computed dynamically at query time and cached via `sync_version`; `priority` and `average` remain supported per-profile options).
- **Migration Execution Mode:** Explicit CLI migration (`watchctl db migrate`) with automatic backup + `--dry-run` verification and a fail-fast startup schema-version guard (no silent auto-migration on container boot).
- **Profile Avatars:** Store resized, EXIF-stripped profile pictures locally under `data/avatars/` referenced by `users.avatar_path` + `users.avatar_updated_utc` (initials fallback when `NULL`, deleted automatically on permanent profile deletion).

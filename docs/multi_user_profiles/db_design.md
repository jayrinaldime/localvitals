# Multi-User Profiles: Database Design (`v2`) & Migration Plan

This document specifies the database schema redesign for **Multi-User Profiles & User-Owned Health Data** ([`user_profiles_and_device_ownership.md`](../../roadmap/done/user_profiles_and_device_ownership.md)) and the step-by-step migration plan for upgrading an existing single-user `data/watch_health.db` with zero data loss.

---

## 1. High-Level Architectural Shift

Today ([`models.py`](../../core/src/core/db/models.py)), all 18 tables are either:
- **Hardware-owned** (`device_mac` with `ON DELETE CASCADE` from `devices`), meaning deleting a watch would wipe all health history, or
- **Single-user global** (`daily_notes` keyed only by `local_date`).

In **`v2`**, every table falls cleanly into one of **4 ownership tiers**:

```mermaid
erDiagram
    users ||--o{ device_assignments : "owns over time"
    devices ||--o{ device_assignments : "assigned to"
    users ||--o{ raw_watch_telemetry : "owns (CASCADE)"
    devices ||--o{ raw_watch_telemetry : "provenance (RESTRICT)"
    users ||--o{ user_owned_data : "owns (CASCADE)"
    devices ||--o{ hardware_operational : "hardware state (CASCADE)"
    users |o--o{ sync_runs : "audit attribution (SET NULL)"

    users {
        int user_id PK
        string slug UK
        string display_name
        string timezone
        string unit_system
        string merge_strategy
        int is_default
    }

    device_assignments {
        int assignment_id PK
        string device_mac FK
        int user_id FK
        int priority
        int is_active
        int assigned_at_utc
        int unassigned_at_utc
    }

    devices {
        string device_mac PK
        string name
        int is_archived
    }

    raw_watch_telemetry {
        int user_id PK_FK
        string source_device_mac PK_FK
        string local_date PK
    }

    user_owned_data {
        int user_id PK_FK
        string local_date PK
    }

    hardware_operational {
        string device_mac PK_FK
    }

    sync_runs {
        int run_id PK
        string device_mac FK
        int user_id FK
        int assignment_id FK
    }
```

> [!NOTE]
> **Diagram Legend — Real Tables vs. Logical Groupings:**
> Only **3 new tables** are actually added in `v2`: **`users`**, **`device_assignments`** (the ownership/priority link between `users` and `devices` over time), and **`schema_migrations`** (schema version tracking).
>
> The other three boxes in the diagram are **not new tables**—they are shorthand groupings for the existing 18 tables (detailed in Section 3):
> - **`raw_watch_telemetry`** = the **8 existing sensor tables** (`heart_rate_5m`, `activity_15m`, `daily_activity_summary`, `spo2_hourly`, `stress_30m`, `hrv_30m`, `sleep_sessions`, `point_measurements`). Tagged with `(user_id, source_device_mac)` so multi-watch data never overwrites itself and unlinking a watch never deletes history.
> - **`user_owned_data`** = the **2 existing user-level tables** (`energy_scores_5m`, `daily_notes`) plus future non-watch domains (weight, BP, workouts, etc.). Keyed strictly by `user_id` with no watch column.
> - **`hardware_operational`** = the **4 existing watch-hardware tables** (`device_configs`, `desired_device_configs`, `battery_readings`, `device_alerts`). Physical device state keyed by `device_mac`.

### Core Guarantees Enforced by the Schema

| Scenario | What Happens in the Database |
| --- | --- |
| **Delete / Unlink Watch from Profile A** | Closes active `device_assignments` row (`is_active=0`, `unassigned_at_utc=now`), clears `desired_device_configs` for that watch, optionally marks `devices.is_archived=1`. **Zero health rows deleted** (`ON DELETE RESTRICT` on `source_device_mac`). |
| **Reassign Same Watch to Profile B** | Creates a new `device_assignments` row (`user_id=B`, `is_active=1`). Profile A's old rows remain `(user_id=A, source_device_mac=X)`; Profile B's new rows are `(user_id=B, source_device_mac=X)`. **Zero overlap or mixing**, even on the same calendar day. |
| **Wear Two Watches Concurrently** | Both watches have `is_active=1` for `user_id=A` with distinct `priority`. Raw samples store losslessly under `(user_id=A, source_device_mac=W1/W2, ...)`; queries merge overlaps without double-counting, and `energy_scores_5m` computes once per `(user_id, local_date, slot_index)`. |
| **Permanent Profile Deletion** | Deleting `users.user_id = A` triggers `ON DELETE CASCADE` across `device_assignments`, all 8 raw telemetry tables, `sleep_segments` (via `sleep_sessions`), `energy_scores_5m`, `daily_notes`, and any future user-owned tables, and removes the user's local avatar file from `data/avatars/`. `sync_runs.user_id` becomes `NULL` to preserve hardware sync audit logs. |

---

## 2. New Tables (3 Tables)

### 2.1 `users`
Stores user profiles and per-user preferences (ready for future Body Metrics / 3D Visualization without another migration).

| Column | Type | Constraints | Notes |
| --- | --- | --- | --- |
| `user_id` | `Integer` | `PRIMARY KEY AUTOINCREMENT` | Compact FK used across all biometric tables |
| `slug` | `String(64)` | `NOT NULL UNIQUE` | URL/CLI-safe handle (e.g. `default`, `alex`) |
| `display_name` | `String(128)` | `NOT NULL` | UI display name |
| `timezone` | `String(64)` | `NOT NULL` | Default server `TZ` (e.g. `Asia/Tokyo`) |
| `unit_system` | `String(16)` | `NOT NULL`, `CHECK IN ('metric','imperial')` | Display unit preference |
| `merge_strategy` | `String(24)` | `NOT NULL DEFAULT 'max'`, `CHECK IN ('max','priority','average')` | Default `'max'` (highest value per data point across worn watches) |
| `birth_year` | `Integer` | `NULLABLE` | Optional analytics/future profile metadata |
| `sex` | `String(16)` | `NULLABLE` | Optional (`'male'`, `'female'`, `'other'`) |
| `height_cm` | `Float` | `NULLABLE` | Optional (reused later by Body Metrics / 3D) |
| `avatar_path` | `String(256)` | `NULLABLE` | Relative path under `data/` (e.g. `avatars/user_1.webp`); `NULL` falls back to initials |
| `avatar_updated_utc` | `Integer` | `NULLABLE` | Cache-busting timestamp for avatar image URLs |
| `is_default` | `Integer` | `NOT NULL DEFAULT 0`, `CHECK IN (0, 1)` | Partial unique index `WHERE is_default = 1` |
| `created_utc` | `Integer` | `NOT NULL` | Unix timestamp |
| `updated_utc` | `Integer` | `NOT NULL` | Unix timestamp (included in `sync_version`) |

### 2.2 `device_assignments`
Tracks watch ownership over time and multi-watch priority order.

| Column | Type | Constraints | Notes |
| --- | --- | --- | --- |
| `assignment_id` | `Integer` | `PRIMARY KEY AUTOINCREMENT` | Referenced by `sync_runs` |
| `device_mac` | `String(32)` | `NOT NULL FK -> devices.device_mac (RESTRICT)` | Physical watch MAC |
| `user_id` | `Integer` | `NOT NULL FK -> users.user_id (CASCADE)` | Owning profile |
| `label` | `String(64)` | `NULLABLE` | Optional nickname (e.g. `"Sleep Band"`) |
| `priority` | `Integer` | `NOT NULL DEFAULT 100` | Lower = higher priority in multi-watch merges |
| `preferred_roles_json` | `Text` | `NULLABLE` | Optional JSON roles (e.g. `["sleep"]`) |
| `assigned_at_utc` | `Integer` | `NOT NULL` | Assignment start timestamp |
| `unassigned_at_utc` | `Integer` | `NULLABLE` | `NULL` while active |
| `is_active` | `Integer` | `NOT NULL DEFAULT 1`, `CHECK IN (0, 1)` | `CHECK ((is_active=1 AND unassigned_at_utc IS NULL) OR (is_active=0 AND unassigned_at_utc IS NOT NULL))` |

> [!IMPORTANT]
> **Database-enforced single active owner:** A partial unique index `uq_device_assignments_one_active` on `(device_mac) WHERE is_active = 1` (supported in both SQLite and PostgreSQL) guarantees a physical watch can never be actively assigned to two profiles at once.

### 2.3 `schema_migrations`
Tracks applied schema versions so `core/` never relies on `create_all()` alone for structural changes.

| Column | Type | Constraints | Notes |
| --- | --- | --- | --- |
| `version` | `Integer` | `PRIMARY KEY` | `1` = legacy single-user, `2` = multi-user profiles |
| `name` | `String(128)` | `NOT NULL` | Human-readable migration name |
| `applied_utc` | `Integer` | `NOT NULL` | Unix timestamp |
| `checksum` | `String(64)` | `NULLABLE` | Optional verification hash |

---

## 3. Changes to All 18 Existing Tables

### Tier A — Raw Per-Watch Telemetry (8 Modified, 1 Unchanged)
Every table below gains `user_id` (`FK -> users.user_id ON DELETE CASCADE`), renames `device_mac` → `source_device_mac` (`FK -> devices.device_mac ON DELETE RESTRICT`), and prepends `user_id` to its Primary Key / Unique Constraint:

| Table | Old Key | New Key (`v2`) | New Indexes |
| --- | --- | --- | --- |
| `heart_rate_5m` | `(device_mac, local_date, slot_index)` | `(user_id, source_device_mac, local_date, slot_index)` | `(user_id, local_date, slot_index)`, `(user_id, bucket_ts_utc)` |
| `activity_15m` | `(device_mac, local_date, slot_index)` | `(user_id, source_device_mac, local_date, slot_index)` | `(user_id, local_date, slot_index)`, `(user_id, bucket_ts_utc)` |
| `daily_activity_summary` | `(device_mac, local_date)` | `(user_id, source_device_mac, local_date)` | `(user_id, local_date)` |
| `spo2_hourly` | `(device_mac, local_date, hour_index)` | `(user_id, source_device_mac, local_date, hour_index)` | `(user_id, bucket_ts_utc)` |
| `stress_30m` | `(device_mac, local_date, slot_index)` | `(user_id, source_device_mac, local_date, slot_index)` | `(user_id, bucket_ts_utc)` |
| `hrv_30m` | `(device_mac, local_date, slot_index)` | `(user_id, source_device_mac, local_date, slot_index)` | `(user_id, bucket_ts_utc)` |
| `sleep_sessions` | PK `session_id`; UQ `(device_mac, is_nap, start_ts_utc)` | PK `session_id`; UQ `(user_id, source_device_mac, is_nap, start_ts_utc)` | `(user_id, local_date)` |
| `point_measurements` | `(device_mac, metric_type, measured_ts_utc, source)` | `(user_id, source_device_mac, metric_type, measured_ts_utc, source)` | `(user_id, metric_type, measured_ts_utc)` |
| `sleep_segments` | `(session_id, seq_index)` | **Unchanged** (cascades from `sleep_sessions.session_id`) | — |

### Tier B — User-Owned Derived & Personal Tables (2 Modified)
No `device_mac` column at all—strictly owned by `user_id`:

| Table | Old Key | New Key (`v2`) | Notes |
| --- | --- | --- | --- |
| `energy_scores_5m` | `(device_mac, local_date, slot_index)` | `(user_id, local_date, slot_index)` | Computed from the user's merged biometrics |
| `daily_notes` | `(local_date)` | `(user_id, local_date)` | Per-profile notes & ground-truth sleep overrides |

### Tier C — Hardware & Operational Tables (2 Modified, 6 Unchanged)

| Table | Change in `v2` | Rationale |
| --- | --- | --- |
| `devices` | Add `is_archived INTEGER NOT NULL DEFAULT 0` | Soft-archive unlinked watches instead of hard-deleting, preserving `sync_runs` & `device_assignments` history |
| `sync_runs` | Add nullable `user_id` (`FK -> users`, `SET NULL`) and `assignment_id` (`FK -> device_assignments`, `SET NULL`) | Audit which profile owned the watch during each sync |
| `device_configs` | **Unchanged** | Hardware sensor state belongs to physical `device_mac` |
| `desired_device_configs` | **Unchanged** (rows cleared on watch unlink) | Pending settings for physical `device_mac` |
| `battery_readings` | **Unchanged** | Battery belongs to physical `device_mac` |
| `device_alerts` | **Unchanged** | Hardware alerts belong to physical `device_mac` |
| `sync_domain_logs` | **Unchanged** | Cascades from `sync_runs.run_id` |
| `raw_sync_payloads` | **Unchanged** | Cascades from `sync_runs.run_id` |

### Tier D — Version Token & Engine Impact (`connection.py`)
- `get_sync_version_token(session, user_id=...)` will also incorporate `users.updated_utc` and `device_assignments` (`COUNT(*)`, `MAX(assigned_at_utc)`, `MAX(unassigned_at_utc)`) so profile/watch changes immediately refresh dashboard caches.
- `build_notes_write_engine` will be generalized to `build_app_write_engine` (handling `users`, `device_assignments`, `daily_notes`, `desired_device_configs`, and permanent profile deletion) while read-only analytics remain on `build_readonly_engine` (`PRAGMA query_only = ON`).

---

## 4. Migration Plan for Existing Single-User Databases

> [!WARNING]
> SQLite's `ALTER TABLE` cannot alter primary keys or foreign-key `ON DELETE` rules. Upgrading `watch_health.db` from `v1` → `v2` therefore uses **SQLite's official transactional table-rebuild pattern** inside a single atomic transaction (`PRAGMA foreign_keys = OFF` during rebuild, validated by `PRAGMA foreign_key_check` before commit).

We implement a dedicated, idempotent migration module (`core/src/core/db/migrations/v002_multi_user.py`) exposed via CLI (`watchctl db migrate`), run through a 5-stage procedure:

### Stage 1 — Quiesce & Snapshot (Zero-Loss Safety Net)
1. Stop both containers so no BLE sync or dashboard write races the migration:
   ```bash
   docker compose stop sync-server web-dashboard
   ```
2. Flush the SQLite WAL file into the main database file (`PRAGMA wal_checkpoint(TRUNCATE);`).
3. Create an immutable pre-migration backup with SHA-256 checksum:
   ```bash
   cp data/watch_health.db data/backups/watch_health_pre_v2_$(date +%Y%m%d_%H%M%S).db
   ```
4. Capture baseline row counts for all 18 existing tables.

### Stage 2 — Dry-Run on a Copy First
1. Copy `data/watch_health.db` to a temporary file (`data/watch_health_dryrun.db`).
2. Run the migration against the copy:
   ```bash
   watchctl db migrate --db-path data/watch_health_dryrun.db \
     --default-user-name "<Name>" --default-user-slug "default" --timezone "Asia/Tokyo"
   ```
3. Verify `PRAGMA integrity_check`, `PRAGMA foreign_key_check`, and 100% row-count parity before touching the live DB. Delete the dry-run file once verified.

### Stage 3 — Atomic In-Place Migration (`v1` → `v2`)
Inside a single SQLite transaction (`BEGIN IMMEDIATE`):
1. **Guard check:** Abort cleanly (no-op) if `schema_migrations` already contains `version = 2`.
2. **Create new tables:** `schema_migrations`, `users`, `device_assignments`.
3. **Create default profile (`user_id = 1`):** Insert the default profile (`slug`, `display_name`, `timezone`, `unit_system='metric'`, `merge_strategy='max'`, `is_default=1`).
4. **Update `devices` & create assignments:**
   - `ALTER TABLE devices ADD COLUMN is_archived INTEGER NOT NULL DEFAULT 0;`
   - For every existing watch in `devices`, insert an active `device_assignments` row (`user_id = 1`, `priority = 100`, `assigned_at_utc = devices.first_seen_utc`, `is_active = 1`).
5. **Rebuild the 8 Tier A telemetry tables** (`heart_rate_5m`, `activity_15m`, `daily_activity_summary`, `spo2_hourly`, `stress_30m`, `hrv_30m`, `sleep_sessions`, `point_measurements`):
   - Create `<table>__v2` with `(user_id, source_device_mac, ...)` and new FKs (`users` CASCADE, `devices` RESTRICT).
   - Copy all existing rows with `user_id = 1` and `source_device_mac = device_mac`.
   - *(For `sleep_sessions`, preserve exact `session_id` values so all `sleep_segments.session_id` foreign keys stay 100% intact without touching `sleep_segments`.)*
   - Drop old table, rename `<table>__v2` → `<table>`, and recreate indexes.
6. **Rebuild the 2 Tier B user-owned tables:**
   - `energy_scores_5m`: rebuild with PK `(user_id, local_date, slot_index)` and copy rows with `user_id = 1` (using `MAX(computed_utc)` tie-breaking in the unlikely event multiple devices ever overlapped on a slot).
   - `daily_notes`: rebuild with PK `(user_id, local_date)` and copy all rows with `user_id = 1`.
7. **Update `sync_runs`:**
   - Add `user_id` and `assignment_id` columns, backfilling `user_id = 1` and matching `assignment_id` from `device_assignments`.
8. **Stamp migration version:** Insert `(2, 'multi_user_profiles', <now_utc>)` into `schema_migrations`.
9. **Validate before commit:** Execute `PRAGMA foreign_key_check;` — if **any** violation is returned, `ROLLBACK` immediately and leave the database untouched.

### Stage 4 — Post-Migration Verification & Startup
1. Run `PRAGMA integrity_check;` (`ok`) and `watchctl verify` (updated for `v2` natural keys).
2. Confirm exact 1:1 row-count parity for every table before vs. after migration (plus `sleep_segments` orphan count = `0`).
3. Start updated containers (`docker compose up -d --build`) and verify:
   - `web-dashboard` loads full historical charts, Energy Score, and `daily_notes` under the default profile.
   - `sync-server` discovers active watches from `device_assignments` and completes a clean incremental sync.

### Stage 5 — Instant Rollback Plan
- **During migration:** Any error triggers an automatic SQLite `ROLLBACK`, leaving `watch_health.db` completely unchanged.
- **After migration (if anything unexpected appears):**
  1. `docker compose stop sync-server web-dashboard`
  2. Restore the Stage 1 snapshot over `data/watch_health.db` (and remove any stale `-wal` / `-shm` sidecar files).
  3. Deploy the previous commit and `docker compose up -d`.

---

## 5. Confirmed Design Decisions

1. **Default Multi-Watch Merge Strategy:** Default `users.merge_strategy = 'max'` — take the highest value per data point across concurrently worn watches (computed dynamically at query time, cached via `sync_version`; `priority` and `average` remain supported options).
2. **Migration Execution Mode:** Explicit CLI command (`watchctl db migrate`) with automatic timestamped backup and `--dry-run` verification; containers/services check `schema_migrations` on startup and fail fast with clear instructions if an unmigrated `v1` database is detected.

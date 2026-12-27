"""ORM-driven v1 -> v2 (Multi-User Profiles) migration & schema-version guard.

Creates the target v2 schema directly from SQLAlchemy ORM (`Base.metadata.create_all`),
copies all v1 rows into the v2 tables with `user_id = 1`, verifies integrity / FKs / row counts,
and atomically swaps the SQLite file after creating a timestamped backup.
"""

from __future__ import annotations

import datetime as dt
import hashlib
import os
import shutil
import sqlite3
import tempfile
import time
import uuid
from dataclasses import dataclass, field
from pathlib import Path
from typing import Any, cast

from sqlalchemy import Engine, MetaData, Table, create_engine, event, func, inspect, select, text
from sqlalchemy.orm import Session

from core.db.models import (
    SCHEMA_VERSION,
    Activity15m,
    Base,
    BatteryReading,
    DailyActivitySummary,
    DailyNote,
    DesiredDeviceConfig,
    Device,
    DeviceAlert,
    DeviceAssignment,
    DeviceConfig,
    EnergyScore5m,
    HeartRate5m,
    HRV30m,
    PointMeasurement,
    RawSyncPayload,
    SchemaMigration,
    SleepSegment,
    SleepSession,
    SpO2Hourly,
    Stress30m,
    SyncDomainLog,
    SyncRun,
    User,
)

LEGACY_TABLES = (
    "devices",
    "device_configs",
    "desired_device_configs",
    "sync_runs",
    "sync_domain_logs",
    "raw_sync_payloads",
    "heart_rate_5m",
    "activity_15m",
    "daily_activity_summary",
    "spo2_hourly",
    "stress_30m",
    "hrv_30m",
    "sleep_sessions",
    "sleep_segments",
    "point_measurements",
    "battery_readings",
    "device_alerts",
    "energy_scores_5m",
    "daily_notes",
)

# Tier A tables: gain user_id=1 and rename device_mac -> source_device_mac
_TIER_A_MODELS: tuple[tuple[str, type[Base]], ...] = (
    ("heart_rate_5m", HeartRate5m),
    ("activity_15m", Activity15m),
    ("daily_activity_summary", DailyActivitySummary),
    ("spo2_hourly", SpO2Hourly),
    ("stress_30m", Stress30m),
    ("hrv_30m", HRV30m),
    ("sleep_sessions", SleepSession),
    ("point_measurements", PointMeasurement),
)

# Hardware/child tables copied verbatim (same columns as v1)
_PASSTHROUGH_MODELS: tuple[tuple[str, type[Base]], ...] = (
    ("device_configs", DeviceConfig),
    ("desired_device_configs", DesiredDeviceConfig),
    ("battery_readings", BatteryReading),
    ("device_alerts", DeviceAlert),
    ("sync_domain_logs", SyncDomainLog),
    ("raw_sync_payloads", RawSyncPayload),
    ("sleep_segments", SleepSegment),
)


class SchemaVersionError(RuntimeError):
    """Raised when a service connects to an unmigrated legacy v1 database."""


@dataclass(slots=True)
class MigrationReport:
    db_path: str
    dry_run: bool
    already_v2: bool
    backup_path: str | None = None
    backup_sha256: str | None = None
    default_user_id: int = 1
    default_user_slug: str = "default"
    devices_assigned: int = 0
    before_counts: dict[str, int] = field(default_factory=dict)
    after_counts: dict[str, int] = field(default_factory=dict)
    integrity_ok: bool = True
    fk_violations: int = 0
    orphan_sleep_segments: int = 0


def _default_timezone() -> str:
    env_tz = os.environ.get("TZ", "").strip()
    return env_tz or "UTC"


def _sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(65536), b""):
            h.update(chunk)
    return h.hexdigest()


def get_schema_version(engine: Engine) -> int:
    """Detect database schema version: 0 (empty), 1 (legacy single-user), or >=2 (multi-user)."""
    inspector = inspect(engine)
    tables = set(inspector.get_table_names())
    if not tables:
        return 0
    if "schema_migrations" in tables:
        with engine.connect() as conn:
            ver = conn.execute(
                text("SELECT COALESCE(MAX(version), 0) FROM schema_migrations")
            ).scalar()
            if ver and int(ver) >= 2:
                return int(ver)
    if "users" in tables and "device_assignments" in tables:
        return 3 if "body_composition_details" in tables else 2
    if "devices" in tables or "heart_rate_5m" in tables:
        return 1
    return 0


def _ensure_additive_sync_columns(engine: Engine) -> None:
    """Idempotently add mobile-sync columns (`client_uuid`, `deleted_utc`) on existing v2 DBs."""
    inspector = inspect(engine)
    tables = set(inspector.get_table_names())
    alter_specs: list[tuple[str, str, str]] = [
        ("body_weight_logs", "client_uuid", "VARCHAR(36)"),
        ("body_weight_logs", "deleted_utc", "INTEGER"),
        ("body_height_logs", "client_uuid", "VARCHAR(36)"),
        ("body_height_logs", "deleted_utc", "INTEGER"),
        ("daily_notes", "deleted_utc", "INTEGER"),
        ("desired_device_configs", "deleted_utc", "INTEGER"),
        ("devices", "config_schema_json", "TEXT"),
        ("devices", "sync_interval_minutes", "INTEGER"),
        ("devices", "last_gdsp_cursors_json", "TEXT"),
    ]
    with engine.begin() as conn:
        for table_name, col_name, col_type in alter_specs:
            if table_name not in tables:
                continue
            existing_cols = {c["name"] for c in inspector.get_columns(table_name)}
            if col_name not in existing_cols:
                conn.execute(text(f"ALTER TABLE {table_name} ADD COLUMN {col_name} {col_type}"))

        for table_name, idx_name in (
            ("body_weight_logs", "uq_body_weight_user_client_uuid"),
            ("body_height_logs", "uq_body_height_user_client_uuid"),
        ):
            if table_name not in tables:
                continue
            null_ids = (
                conn.execute(text(f"SELECT log_id FROM {table_name} WHERE client_uuid IS NULL"))
                .scalars()
                .all()
            )
            for log_id in null_ids:
                conn.execute(
                    text(f"UPDATE {table_name} SET client_uuid = :u WHERE log_id = :lid"),
                    {"u": str(uuid.uuid4()), "lid": log_id},
                )
            conn.execute(
                text(
                    f"CREATE UNIQUE INDEX IF NOT EXISTS {idx_name} "
                    f"ON {table_name} (user_id, client_uuid) "
                    "WHERE client_uuid IS NOT NULL"
                )
            )


def ensure_schema_v2(engine: Engine, *, create_if_empty: bool = True) -> None:
    """Fail fast on legacy v1 databases; initialize/sync additive tables on v2/v3 databases."""
    from core.db.migrations.v003_ble_scale import ensure_v3_ble_scale_columns, migrate_v2_to_v3

    version = get_schema_version(engine)
    if version >= SCHEMA_VERSION:
        if create_if_empty:
            Base.metadata.create_all(engine, checkfirst=True)
            _ensure_additive_sync_columns(engine)
            ensure_v3_ble_scale_columns(engine)
        return
    if version == 2:
        if create_if_empty:
            Base.metadata.create_all(engine, checkfirst=True)
            _ensure_additive_sync_columns(engine)
            migrate_v2_to_v3(engine)
        return
    if version == 1:
        raise SchemaVersionError(
            "Database is on legacy v1 single-user schema. "
            "Run `watchctl db migrate --dry-run` to test, then `watchctl db migrate` "
            "to upgrade in-place to v2 multi-user schema."
        )
    if version == 0 and create_if_empty:
        Base.metadata.create_all(engine)
        now_utc = int(time.time())
        with Session(engine) as sess, sess.begin():
            if sess.get(SchemaMigration, SCHEMA_VERSION) is None:
                sess.add(
                    SchemaMigration(
                        version=SCHEMA_VERSION,
                        name="ble_scale",
                        applied_utc=now_utc,
                    )
                )


def _create_sqlite_engine(path: Path, *, foreign_keys: bool = True) -> Engine:
    engine = create_engine(f"sqlite:///{path.resolve()}", future=True)

    @event.listens_for(engine, "connect")
    def _pragmas(dbapi_conn: Any, _conn_record: Any) -> None:
        cur = dbapi_conn.cursor()
        cur.execute(f"PRAGMA foreign_keys = {'ON' if foreign_keys else 'OFF'};")
        cur.execute("PRAGMA synchronous = NORMAL;")
        cur.execute("PRAGMA busy_timeout = 5000;")
        cur.close()

    return engine


def _count_tables(engine: Engine, table_names: set[str]) -> dict[str, int]:
    counts: dict[str, int] = {}
    with engine.connect() as conn:
        for name in LEGACY_TABLES:
            if name in table_names:
                val = conn.execute(text(f"SELECT COUNT(*) FROM {name}")).scalar()
                counts[name] = int(val or 0)
    return counts


def _copy_v1_to_v2_orm(
    src_engine: Engine,
    dst_engine: Engine,
    *,
    default_user_name: str,
    default_user_slug: str,
    timezone: str,
) -> int:
    """Create v2 schema from ORM models and copy all v1 data into dst_engine."""
    Base.metadata.create_all(dst_engine)

    src_meta = MetaData()
    src_meta.reflect(bind=src_engine)
    src_tables = src_meta.tables
    now_utc = int(time.time())

    with src_engine.connect() as src_conn, Session(dst_engine) as dst_sess, dst_sess.begin():
        # 1. Default user (user_id = 1)
        dst_sess.add(
            User(
                user_id=1,
                slug=default_user_slug,
                display_name=default_user_name,
                timezone=timezone,
                unit_system="metric",
                merge_strategy="max",
                is_default=1,
                created_utc=now_utc,
                updated_utc=now_utc,
            )
        )
        dst_sess.flush()

        # 2. Devices + active DeviceAssignments
        assignment_by_mac: dict[str, int] = {}
        devices_assigned = 0
        if "devices" in src_tables:
            dev_rows = src_conn.execute(select(src_tables["devices"])).mappings().all()
            for idx, row in enumerate(sorted(dev_rows, key=lambda r: int(r["first_seen_utc"]))):
                data = dict(row)
                data.setdefault("is_archived", 0)
                dst_sess.add(Device(**data))
                dst_sess.flush()
                assignment = DeviceAssignment(
                    device_mac=str(row["device_mac"]),
                    user_id=1,
                    priority=100 + idx * 10,
                    assigned_at_utc=int(row["first_seen_utc"]),
                    unassigned_at_utc=None,
                    is_active=1,
                )
                dst_sess.add(assignment)
                dst_sess.flush()
                assignment_by_mac[str(row["device_mac"])] = assignment.assignment_id
                devices_assigned += 1

        # 3. SyncRuns (preserving exact run_id, backfilling user_id=1 & assignment_id)
        if "sync_runs" in src_tables:
            run_rows = src_conn.execute(select(src_tables["sync_runs"])).mappings().all()
            for row in run_rows:
                data = dict(row)
                data["user_id"] = 1
                data["assignment_id"] = assignment_by_mac.get(str(row["device_mac"]))
                dst_sess.add(SyncRun(**data))
            dst_sess.flush()

        # 4. Tier A telemetry tables (user_id=1, device_mac -> source_device_mac)
        for table_name, model in _TIER_A_MODELS:
            if table_name not in src_tables:
                continue
            rows = src_conn.execute(select(src_tables[table_name])).mappings().all()
            if not rows:
                continue
            payload: list[dict[str, Any]] = []
            for row in rows:
                d = dict(row)
                d["source_device_mac"] = d.pop("device_mac")
                d["user_id"] = 1
                payload.append(d)
            dst_sess.execute(cast(Table, model.__table__).insert(), payload)
            dst_sess.flush()

        # 5. Tier B: energy_scores_5m (tie-break by latest computed_utc) & daily_notes
        if "energy_scores_5m" in src_tables:
            e_rows = src_conn.execute(select(src_tables["energy_scores_5m"])).mappings().all()
            dedup_energy: dict[tuple[str, int], dict[str, Any]] = {}
            for row in sorted(e_rows, key=lambda r: int(r["computed_utc"])):
                key = (str(row["local_date"]), int(row["slot_index"]))
                dedup_energy[key] = {
                    "user_id": 1,
                    "local_date": str(row["local_date"]),
                    "slot_index": int(row["slot_index"]),
                    "score": int(row["score"]),
                    "delta": float(row["delta"]),
                    "driver": str(row["driver"]),
                    "computed_utc": int(row["computed_utc"]),
                }
            if dedup_energy:
                dst_sess.execute(
                    cast(Table, EnergyScore5m.__table__).insert(), list(dedup_energy.values())
                )
                dst_sess.flush()

        if "daily_notes" in src_tables:
            n_rows = src_conn.execute(select(src_tables["daily_notes"])).mappings().all()
            if n_rows:
                notes_payload = [{**dict(r), "user_id": 1} for r in n_rows]
                dst_sess.execute(cast(Table, DailyNote.__table__).insert(), notes_payload)
                dst_sess.flush()

        # 6. Passthrough hardware & child tables (device_configs, sleep_segments, etc.)
        for table_name, model in _PASSTHROUGH_MODELS:
            if table_name not in src_tables:
                continue
            rows = src_conn.execute(select(src_tables[table_name])).mappings().all()
            if not rows:
                continue
            dst_sess.execute(cast(Table, model.__table__).insert(), [dict(r) for r in rows])
            dst_sess.flush()

        # 7. Stamp schema_migrations version = 2
        dst_sess.add(
            SchemaMigration(
                version=SCHEMA_VERSION,
                name="multi_user_profiles",
                applied_utc=now_utc,
            )
        )

    return devices_assigned


def migrate_v1_to_v2(
    db_path: Path | str,
    *,
    default_user_name: str = "Default",
    default_user_slug: str = "default",
    timezone: str | None = None,
    dry_run: bool = False,
    create_backup: bool = True,
) -> MigrationReport:
    """Upgrade an existing v1 SQLite watch_health.db to v2 using ORM schema + atomic file swap."""
    src_path = Path(db_path).resolve()
    if not src_path.is_file():
        raise FileNotFoundError(f"Database file not found: {src_path}")

    tz_name = timezone.strip() if timezone and timezone.strip() else _default_timezone()

    # Checkpoint WAL on source before reading/backing up
    with sqlite3.connect(str(src_path), isolation_level=None) as ck_conn:
        try:
            ck_conn.execute("PRAGMA wal_checkpoint(TRUNCATE);")
        except sqlite3.OperationalError:
            pass

    src_engine = _create_sqlite_engine(src_path, foreign_keys=True)
    try:
        src_tables = set(inspect(src_engine).get_table_names())
        before_counts = _count_tables(src_engine, src_tables)
        if get_schema_version(src_engine) >= SCHEMA_VERSION:
            return MigrationReport(
                db_path=str(src_path),
                dry_run=dry_run,
                already_v2=True,
                default_user_id=1,
                default_user_slug=default_user_slug,
                before_counts=before_counts,
                after_counts=before_counts,
                integrity_ok=True,
                fk_violations=0,
                orphan_sleep_segments=0,
            )

        backup_path_str: str | None = None
        backup_sha: str | None = None
        if not dry_run and create_backup:
            backup_dir = src_path.parent / "backups"
            backup_dir.mkdir(parents=True, exist_ok=True)
            stamp = dt.datetime.now(dt.UTC).strftime("%Y%m%d_%H%M%S")
            bpath = backup_dir / f"{src_path.stem}_pre_v2_{stamp}.db"
            shutil.copy2(src_path, bpath)
            backup_path_str = str(bpath)
            backup_sha = _sha256_file(bpath)

        # Build the new v2 database in a staging file next to src_path (or temp dir for dry-run)
        stage_dir = (
            tempfile.TemporaryDirectory(prefix="watch_v2_dryrun_")
            if dry_run
            else tempfile.TemporaryDirectory(prefix="watch_v2_stage_", dir=str(src_path.parent))
        )
        try:
            staged_path = Path(stage_dir.name) / f"{src_path.stem}_v2.db"
            dst_engine = _create_sqlite_engine(staged_path, foreign_keys=True)
            try:
                devices_assigned = _copy_v1_to_v2_orm(
                    src_engine,
                    dst_engine,
                    default_user_name=default_user_name,
                    default_user_slug=default_user_slug,
                    timezone=tz_name,
                )

                # Verify integrity, foreign keys, orphan segments, and row-count parity
                dst_tables = set(inspect(dst_engine).get_table_names())
                after_counts = _count_tables(dst_engine, dst_tables)
                with dst_engine.connect() as conn:
                    integrity_rows = conn.execute(text("PRAGMA integrity_check;")).fetchall()
                    integrity_ok = [str(r[0]) for r in integrity_rows] == ["ok"]
                    fk_rows = conn.execute(text("PRAGMA foreign_key_check;")).fetchall()
                    fk_violations = len(fk_rows)
                    orphan_segments = int(
                        conn.execute(
                            select(func.count())
                            .select_from(SleepSegment)
                            .outerjoin(
                                SleepSession, SleepSession.session_id == SleepSegment.session_id
                            )
                            .where(SleepSession.session_id.is_(None))
                        ).scalar()
                        or 0
                    )
            finally:
                dst_engine.dispose()

            if not integrity_ok or fk_violations > 0 or orphan_segments > 0:
                raise RuntimeError(
                    f"Post-migration verification failed: integrity_ok={integrity_ok}, "
                    f"fk_violations={fk_violations}, orphan_sleep_segments={orphan_segments}"
                )

            for table, before_n in before_counts.items():
                after_n = after_counts.get(table, 0)
                if table == "energy_scores_5m":
                    if after_n > before_n:
                        raise RuntimeError(
                            f"Row count mismatch for {table}: before={before_n}, after={after_n}"
                        )
                elif after_n != before_n:
                    raise RuntimeError(
                        f"Row count mismatch for {table}: before={before_n}, after={after_n}"
                    )

            if not dry_run:
                # Dispose source engine before atomic replacement
                src_engine.dispose()
                # Remove stale WAL/SHM sidecars if present before replacing
                for suffix in ("-wal", "-shm"):
                    sidecar = Path(f"{src_path}{suffix}")
                    if sidecar.exists():
                        sidecar.unlink()
                os.replace(staged_path, src_path)
                try:
                    os.chmod(src_path, 0o600)
                except OSError:
                    pass

            return MigrationReport(
                db_path=str(src_path),
                dry_run=dry_run,
                already_v2=False,
                backup_path=backup_path_str,
                backup_sha256=backup_sha,
                default_user_id=1,
                default_user_slug=default_user_slug,
                devices_assigned=devices_assigned,
                before_counts=before_counts,
                after_counts=after_counts,
                integrity_ok=integrity_ok,
                fk_violations=fk_violations,
                orphan_sleep_segments=orphan_segments,
            )
        finally:
            stage_dir.cleanup()
    finally:
        src_engine.dispose()

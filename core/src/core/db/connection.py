"""SQLAlchemy Engine & Session factories (read-write, read-only WAL, and app write)."""

from __future__ import annotations

import os
from collections.abc import Iterator
from pathlib import Path
from typing import Any

from sqlalchemy import Engine, create_engine, event, text
from sqlalchemy.engine import make_url
from sqlalchemy.orm import Session, sessionmaker

from core.config import DEFAULT_DB_PATH
from core.db.migrations import ensure_schema_v2


def resolve_db_url(db_path: Path | str | None = None, db_url: str | None = None) -> str:
    if db_url:
        return db_url
    env_url = os.environ.get("WATCH_DB_URL")
    if env_url:
        return env_url
    path = Path(db_path) if db_path is not None else DEFAULT_DB_PATH
    if str(path) == ":memory:":
        return "sqlite:///:memory:"
    path.parent.mkdir(parents=True, exist_ok=True)
    return f"sqlite:///{path.resolve()}"


def build_engine(db_path: Path | str | None = None, db_url: str | None = None) -> Engine:
    """Create a read-write SQLAlchemy engine (WAL + foreign keys for SQLite) and ensure v2 schema."""
    url_str = resolve_db_url(db_path=db_path, db_url=db_url)
    url = make_url(url_str)
    engine = create_engine(url_str, future=True)

    if url.get_backend_name() == "sqlite":
        is_memory = url.database in (None, "", ":memory:")

        @event.listens_for(engine, "connect")
        def _set_sqlite_pragmas(dbapi_conn: Any, _conn_record: Any) -> None:
            cursor = dbapi_conn.cursor()
            if not is_memory:
                cursor.execute("PRAGMA journal_mode = WAL;")
            cursor.execute("PRAGMA synchronous = NORMAL;")
            cursor.execute("PRAGMA foreign_keys = ON;")
            cursor.execute("PRAGMA busy_timeout = 5000;")
            cursor.close()

    ensure_schema_v2(engine, create_if_empty=True)

    # Restrict local SQLite file permissions to owner read/write (0600)
    if url.get_backend_name() == "sqlite" and url.database and url.database != ":memory:":
        db_file = Path(url.database)
        if db_file.exists():
            try:
                os.chmod(db_file, 0o600)
            except OSError:
                pass

    return engine


def build_readonly_engine(
    db_path: Path | str | None = None,
    db_url: str | None = None,
    *,
    ensure_schema: bool = False,
) -> Engine:
    """Create a read-only SQLAlchemy engine (WAL + query_only=ON for SQLite)."""
    url_str = resolve_db_url(db_path=db_path, db_url=db_url)
    url = make_url(url_str)

    # Always run schema-version guard (fail fast on unmigrated v1 DBs)
    init_engine = create_engine(url_str, future=True)
    try:
        ensure_schema_v2(init_engine, create_if_empty=ensure_schema)
    finally:
        init_engine.dispose()

    connect_args: dict[str, Any] = {}
    if url.get_backend_name() == "sqlite":
        connect_args["check_same_thread"] = False

    engine = create_engine(url_str, future=True, connect_args=connect_args)

    if url.get_backend_name() == "sqlite":
        is_memory = url.database in (None, "", ":memory:")

        @event.listens_for(engine, "connect")
        def _set_readonly_pragmas(dbapi_conn: Any, _conn_record: Any) -> None:
            cursor = dbapi_conn.cursor()
            if not is_memory:
                cursor.execute("PRAGMA query_only = ON;")
            cursor.execute("PRAGMA busy_timeout = 3000;")
            cursor.execute("PRAGMA temp_store = MEMORY;")
            cursor.execute("PRAGMA cache_size = -16000;")
            cursor.close()

    return engine


def build_app_write_engine(
    db_path: Path | str | None = None,
    db_url: str | None = None,
) -> Engine:
    """Create a dedicated read-write SQLAlchemy engine for dashboard user/device/notes mutations."""
    url_str = resolve_db_url(db_path=db_path, db_url=db_url)
    url = make_url(url_str)

    connect_args: dict[str, Any] = {}
    if url.get_backend_name() == "sqlite":
        connect_args["check_same_thread"] = False

    engine = create_engine(url_str, future=True, connect_args=connect_args)

    if url.get_backend_name() == "sqlite":
        is_memory = url.database in (None, "", ":memory:")

        @event.listens_for(engine, "connect")
        def _set_write_pragmas(dbapi_conn: Any, _conn_record: Any) -> None:
            cursor = dbapi_conn.cursor()
            if not is_memory:
                cursor.execute("PRAGMA journal_mode = WAL;")
                cursor.execute("PRAGMA synchronous = NORMAL;")
            cursor.execute("PRAGMA busy_timeout = 5000;")
            cursor.execute("PRAGMA foreign_keys = ON;")
            cursor.close()

    ensure_schema_v2(engine, create_if_empty=True)
    return engine


# Backwards-compatible alias
build_notes_write_engine = build_app_write_engine


def build_session_factory(engine: Engine) -> sessionmaker[Session]:
    return sessionmaker(bind=engine, expire_on_commit=False, future=True)


def build_readonly_session_factory(engine: Engine) -> sessionmaker[Session]:
    return sessionmaker(bind=engine, expire_on_commit=False, future=True)


def build_write_session_factory(engine: Engine) -> sessionmaker[Session]:
    return sessionmaker(bind=engine, expire_on_commit=False, future=True)


def get_sync_version_token(session: Session, user_id: int | None = None) -> str:
    """O(1) version token advancing on sync, energy, notes, body logs, configs, or profiles."""
    run_row = session.execute(
        text("SELECT COALESCE(MAX(run_id), 0), COALESCE(MAX(finished_utc), 0) FROM sync_runs")
    ).first()
    if user_id is not None:
        energy_row = session.execute(
            text(
                "SELECT COALESCE(MAX(computed_utc), 0) FROM energy_scores_5m WHERE user_id = :uid"
            ),
            {"uid": user_id},
        ).first()
        notes_row = session.execute(
            text(
                "SELECT SUM(CASE WHEN deleted_utc IS NULL THEN 1 ELSE 0 END), "
                "COALESCE(MAX(updated_utc), 0), COALESCE(MAX(deleted_utc), 0) "
                "FROM daily_notes WHERE user_id = :uid"
            ),
            {"uid": user_id},
        ).first()
        weight_row = session.execute(
            text(
                "SELECT SUM(CASE WHEN deleted_utc IS NULL THEN 1 ELSE 0 END), "
                "COALESCE(MAX(updated_utc), 0), COALESCE(MAX(deleted_utc), 0) "
                "FROM body_weight_logs WHERE user_id = :uid"
            ),
            {"uid": user_id},
        ).first()
        height_row = session.execute(
            text(
                "SELECT SUM(CASE WHEN deleted_utc IS NULL THEN 1 ELSE 0 END), "
                "COALESCE(MAX(updated_utc), 0), COALESCE(MAX(deleted_utc), 0) "
                "FROM body_height_logs WHERE user_id = :uid"
            ),
            {"uid": user_id},
        ).first()
        diet_row = session.execute(
            text(
                "SELECT "
                "(SELECT COALESCE(MAX(updated_utc), 0) FROM food_items WHERE user_id = :uid), "
                "(SELECT COALESCE(MAX(updated_utc), 0) FROM meal_combos WHERE user_id = :uid), "
                "(SELECT COALESCE(MAX(updated_utc), 0) FROM nutrition_goals WHERE user_id = :uid), "
                "(SELECT COALESCE(MAX(updated_utc), 0) FROM meal_entries WHERE user_id = :uid), "
                "(SELECT COALESCE(MAX(updated_utc), 0) FROM pending_meal_photos WHERE user_id = :uid), "
                "(SELECT COALESCE(MAX(updated_utc), 0) FROM water_logs WHERE user_id = :uid)"
            ),
            {"uid": user_id},
        ).first()
        workout_row = session.execute(
            text(
                "SELECT "
                "(SELECT COALESCE(MAX(updated_utc), 0) FROM workout_exercises WHERE user_id = :uid), "
                "(SELECT COALESCE(MAX(updated_utc), 0) FROM workout_plans WHERE user_id = :uid), "
                "(SELECT COALESCE(MAX(updated_utc), 0) FROM workout_schedule WHERE user_id = :uid), "
                "(SELECT COALESCE(MAX(updated_utc), 0) FROM workout_sessions WHERE user_id = :uid), "
                "(SELECT COALESCE(MAX(updated_utc), 0) FROM workout_sets WHERE user_id = :uid)"
            ),
            {"uid": user_id},
        ).first()
        tape_row = session.execute(
            text(
                "SELECT "
                "(SELECT COALESCE(MAX(updated_utc), 0) FROM body_measurement_sessions WHERE user_id = :uid), "
                "(SELECT COALESCE(MAX(updated_utc), 0) FROM body_measurements WHERE user_id = :uid), "
                "(SELECT COALESCE(MAX(updated_utc), 0) FROM body_tape_custom_parts WHERE user_id = :uid), "
                "(SELECT COALESCE(MAX(updated_utc), 0) FROM body_tape_presets WHERE user_id = :uid)"
            ),
            {"uid": user_id},
        ).first()
        intervention_row = session.execute(
            text(
                "SELECT SUM(CASE WHEN deleted_utc IS NULL THEN 1 ELSE 0 END), "
                "COALESCE(MAX(updated_utc), 0), COALESCE(MAX(deleted_utc), 0) "
                "FROM coach_interventions WHERE user_id = :uid"
            ),
            {"uid": user_id},
        ).first()
        highres_row = session.execute(
            text(
                "SELECT "
                "(SELECT COUNT(*) FROM heart_rate_1m WHERE user_id = :uid), "
                "(SELECT COUNT(*) FROM heart_rate_1s_blocks WHERE user_id = :uid), "
                "(SELECT COUNT(*) FROM activity_1m WHERE user_id = :uid), "
                "(SELECT COUNT(*) FROM spo2_readings WHERE user_id = :uid), "
                "(SELECT COUNT(*) FROM stress_1m WHERE user_id = :uid), "
                "(SELECT COUNT(*) FROM skin_temperature_1m WHERE user_id = :uid), "
                "(SELECT COUNT(*) FROM sleep_respiratory_rate WHERE user_id = :uid), "
                "(SELECT COALESCE(MAX(updated_utc), 0) FROM daily_readiness_metrics WHERE user_id = :uid)"
            ),
            {"uid": user_id},
        ).first()
    else:
        energy_row = session.execute(
            text("SELECT COALESCE(MAX(computed_utc), 0) FROM energy_scores_5m")
        ).first()
        notes_row = session.execute(
            text(
                "SELECT SUM(CASE WHEN deleted_utc IS NULL THEN 1 ELSE 0 END), "
                "COALESCE(MAX(updated_utc), 0), COALESCE(MAX(deleted_utc), 0) FROM daily_notes"
            )
        ).first()
        weight_row = session.execute(
            text(
                "SELECT SUM(CASE WHEN deleted_utc IS NULL THEN 1 ELSE 0 END), "
                "COALESCE(MAX(updated_utc), 0), COALESCE(MAX(deleted_utc), 0) FROM body_weight_logs"
            )
        ).first()
        height_row = session.execute(
            text(
                "SELECT SUM(CASE WHEN deleted_utc IS NULL THEN 1 ELSE 0 END), "
                "COALESCE(MAX(updated_utc), 0), COALESCE(MAX(deleted_utc), 0) FROM body_height_logs"
            )
        ).first()
        diet_row = session.execute(
            text(
                "SELECT "
                "(SELECT COALESCE(MAX(updated_utc), 0) FROM food_items), "
                "(SELECT COALESCE(MAX(updated_utc), 0) FROM meal_combos), "
                "(SELECT COALESCE(MAX(updated_utc), 0) FROM nutrition_goals), "
                "(SELECT COALESCE(MAX(updated_utc), 0) FROM meal_entries), "
                "(SELECT COALESCE(MAX(updated_utc), 0) FROM pending_meal_photos), "
                "(SELECT COALESCE(MAX(updated_utc), 0) FROM water_logs)"
            )
        ).first()
        workout_row = session.execute(
            text(
                "SELECT "
                "(SELECT COALESCE(MAX(updated_utc), 0) FROM workout_exercises), "
                "(SELECT COALESCE(MAX(updated_utc), 0) FROM workout_plans), "
                "(SELECT COALESCE(MAX(updated_utc), 0) FROM workout_schedule), "
                "(SELECT COALESCE(MAX(updated_utc), 0) FROM workout_sessions), "
                "(SELECT COALESCE(MAX(updated_utc), 0) FROM workout_sets)"
            )
        ).first()
        tape_row = session.execute(
            text(
                "SELECT "
                "(SELECT COALESCE(MAX(updated_utc), 0) FROM body_measurement_sessions), "
                "(SELECT COALESCE(MAX(updated_utc), 0) FROM body_measurements), "
                "(SELECT COALESCE(MAX(updated_utc), 0) FROM body_tape_custom_parts), "
                "(SELECT COALESCE(MAX(updated_utc), 0) FROM body_tape_presets)"
            )
        ).first()
        intervention_row = session.execute(
            text(
                "SELECT SUM(CASE WHEN deleted_utc IS NULL THEN 1 ELSE 0 END), "
                "COALESCE(MAX(updated_utc), 0), COALESCE(MAX(deleted_utc), 0) "
                "FROM coach_interventions"
            )
        ).first()
        highres_row = session.execute(
            text(
                "SELECT "
                "(SELECT COUNT(*) FROM heart_rate_1m), "
                "(SELECT COUNT(*) FROM heart_rate_1s_blocks), "
                "(SELECT COUNT(*) FROM activity_1m), "
                "(SELECT COUNT(*) FROM spo2_readings), "
                "(SELECT COUNT(*) FROM stress_1m), "
                "(SELECT COUNT(*) FROM skin_temperature_1m), "
                "(SELECT COUNT(*) FROM sleep_respiratory_rate), "
                "(SELECT COALESCE(MAX(updated_utc), 0) FROM daily_readiness_metrics)"
            )
        ).first()

    cfg_row = session.execute(
        text("SELECT COUNT(*), COALESCE(MAX(updated_utc), 0) FROM device_configs")
    ).first()
    alarms_row = session.execute(
        text(
            "SELECT SUM(CASE WHEN deleted_utc IS NULL THEN 1 ELSE 0 END), "
            "COALESCE(MAX(updated_utc), 0), COALESCE(MAX(applied_utc), 0), "
            "COALESCE(MAX(deleted_utc), 0) "
            "FROM device_alarms"
        )
    ).first()
    desired_cfg_row = session.execute(
        text(
            "SELECT SUM(CASE WHEN deleted_utc IS NULL THEN 1 ELSE 0 END), "
            "COALESCE(MAX(updated_utc), 0), COALESCE(MAX(applied_utc), 0), "
            "COALESCE(MAX(deleted_utc), 0) "
            "FROM desired_device_configs"
        )
    ).first()
    users_row = session.execute(
        text("SELECT COUNT(*), COALESCE(MAX(updated_utc), 0) FROM users")
    ).first()
    assign_row = session.execute(
        text(
            "SELECT COUNT(*), COALESCE(MAX(assigned_at_utc), 0), COALESCE(MAX(unassigned_at_utc), 0) "
            "FROM device_assignments"
        )
    ).first()

    parts = [
        int(run_row[0]) if run_row else 0,
        int(run_row[1]) if run_row else 0,
        int(energy_row[0]) if energy_row else 0,
        int(notes_row[0] or 0) if notes_row else 0,
        int(notes_row[1] or 0) if notes_row else 0,
        int(notes_row[2] or 0) if notes_row else 0,
        int(weight_row[0] or 0) if weight_row else 0,
        int(weight_row[1] or 0) if weight_row else 0,
        int(weight_row[2] or 0) if weight_row else 0,
        int(height_row[0] or 0) if height_row else 0,
        int(height_row[1] or 0) if height_row else 0,
        int(height_row[2] or 0) if height_row else 0,
        int(cfg_row[0] or 0) if cfg_row else 0,
        int(cfg_row[1] or 0) if cfg_row else 0,
        int(desired_cfg_row[0] or 0) if desired_cfg_row else 0,
        int(desired_cfg_row[1] or 0) if desired_cfg_row else 0,
        int(desired_cfg_row[2] or 0) if desired_cfg_row else 0,
        int(desired_cfg_row[3] or 0) if desired_cfg_row else 0,
        int(users_row[0]) if users_row else 0,
        int(users_row[1]) if users_row else 0,
        int(assign_row[0]) if assign_row else 0,
        int(assign_row[1]) if assign_row else 0,
        int(assign_row[2]) if assign_row else 0,
        *(int(v or 0) for v in (diet_row or (0, 0, 0, 0, 0))),
        *(int(v or 0) for v in (workout_row or (0, 0, 0, 0, 0))),
        *(int(v or 0) for v in (tape_row or (0, 0, 0, 0))),
        *(int(v or 0) for v in (intervention_row or (0, 0, 0))),
        *(int(v or 0) for v in (highres_row or (0, 0, 0, 0, 0, 0, 0, 0))),
        *(int(v or 0) for v in (alarms_row or (0, 0, 0, 0))),
    ]
    return ":".join(str(p) for p in parts)


def session_scope(factory: sessionmaker[Session]) -> Iterator[Session]:
    with factory() as session:
        yield session

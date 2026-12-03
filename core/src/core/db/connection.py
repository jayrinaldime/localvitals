"""SQLAlchemy Engine & Session factories (read-write, read-only WAL, and isolated notes write)."""

from __future__ import annotations

import os
from collections.abc import Iterator
from pathlib import Path
from typing import Any

from sqlalchemy import Engine, create_engine, event, text
from sqlalchemy.engine import make_url
from sqlalchemy.orm import Session, sessionmaker

from core.config import DEFAULT_DB_PATH
from core.db.models import Base, DailyNote, DesiredDeviceConfig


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
    """Create a read-write SQLAlchemy engine (WAL + foreign keys for SQLite) and ensure schema."""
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

    Base.metadata.create_all(engine)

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

    if ensure_schema:
        init_engine = create_engine(url_str, future=True)
        Base.metadata.create_all(init_engine)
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


def build_notes_write_engine(
    db_path: Path | str | None = None,
    db_url: str | None = None,
) -> Engine:
    """Create a dedicated read-write SQLAlchemy engine for user notes only."""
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

    # Ensure user-managed tables exist even on pre-existing databases
    Base.metadata.create_all(
        bind=engine,
        tables=[
            Base.metadata.tables[DailyNote.__tablename__],
            Base.metadata.tables[DesiredDeviceConfig.__tablename__],
        ],
        checkfirst=True,
    )
    return engine


def build_session_factory(engine: Engine) -> sessionmaker[Session]:
    return sessionmaker(bind=engine, expire_on_commit=False, future=True)


def build_readonly_session_factory(engine: Engine) -> sessionmaker[Session]:
    return sessionmaker(bind=engine, expire_on_commit=False, future=True)


def build_write_session_factory(engine: Engine) -> sessionmaker[Session]:
    return sessionmaker(bind=engine, expire_on_commit=False, future=True)


def get_sync_version_token(session: Session) -> str:
    """O(1) version token advancing on sync, energy score, daily_notes, or device config updates."""
    run_row = session.execute(
        text("SELECT COALESCE(MAX(run_id), 0), COALESCE(MAX(finished_utc), 0) FROM sync_runs")
    ).first()
    energy_row = session.execute(
        text("SELECT COALESCE(MAX(computed_utc), 0) FROM energy_scores_5m")
    ).first()
    notes_row = session.execute(
        text("SELECT COUNT(*), COALESCE(MAX(updated_utc), 0) FROM daily_notes")
    ).first()
    cfg_row = session.execute(
        text("SELECT COUNT(*), COALESCE(MAX(updated_utc), 0) FROM device_configs")
    ).first()
    desired_cfg_row = session.execute(
        text(
            "SELECT COUNT(*), COALESCE(MAX(updated_utc), 0), COALESCE(MAX(applied_utc), 0) "
            "FROM desired_device_configs"
        )
    ).first()
    max_run_id = int(run_row[0]) if run_row else 0
    max_finished = int(run_row[1]) if run_row else 0
    max_energy = int(energy_row[0]) if energy_row else 0
    notes_cnt = int(notes_row[0]) if notes_row else 0
    notes_updated = int(notes_row[1]) if notes_row else 0
    cfg_cnt = int(cfg_row[0]) if cfg_row else 0
    cfg_updated = int(cfg_row[1]) if cfg_row else 0
    desired_cnt = int(desired_cfg_row[0]) if desired_cfg_row else 0
    desired_updated = int(desired_cfg_row[1]) if desired_cfg_row else 0
    desired_applied = int(desired_cfg_row[2]) if desired_cfg_row else 0
    return (
        f"{max_run_id}:{max_finished}:{max_energy}:{notes_cnt}:{notes_updated}:"
        f"{cfg_cnt}:{cfg_updated}:{desired_cnt}:{desired_updated}:{desired_applied}"
    )


def session_scope(factory: sessionmaker[Session]) -> Iterator[Session]:
    with factory() as session:
        yield session

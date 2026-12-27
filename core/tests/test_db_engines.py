"""Tests for shared SQLAlchemy engines (RW, RO query_only=ON, notes write) and sync token."""

from __future__ import annotations

from pathlib import Path

import pytest
from sqlalchemy import text
from sqlalchemy.exc import OperationalError

from core.db.connection import (
    build_engine,
    build_notes_write_engine,
    build_readonly_engine,
    build_readonly_session_factory,
    build_session_factory,
    build_write_session_factory,
    get_sync_version_token,
)
from core.db.models import DailyNote, Device, SyncRun, User


def test_readonly_engine_blocks_writes_while_notes_engine_allows_notes(tmp_path: Path) -> None:
    db_file = tmp_path / "engines_test.db"

    # 1. Seed via main read-write engine
    rw_engine = build_engine(db_path=db_file)
    rw_factory = build_session_factory(rw_engine)
    with rw_factory() as s:
        s.add(
            User(
                user_id=1,
                slug="default",
                display_name="Default",
                timezone="UTC",
                unit_system="metric",
                merge_strategy="max",
                is_default=1,
                created_utc=1764400000,
                updated_utc=1764400000,
            )
        )
        s.add(
            Device(
                device_mac="AA:BB:CC:DD:EE:FF",
                name="HK13_XXXX",
                first_seen_utc=1764400000,
                last_seen_utc=1764400000,
            )
        )
        s.commit()

    # 2. Read-only engine enforces PRAGMA query_only = ON
    ro_engine = build_readonly_engine(db_path=db_file)
    ro_factory = build_readonly_session_factory(ro_engine)
    with ro_factory() as s:
        assert (
            get_sync_version_token(s) == "0:0:0:0:0:0:0:0:0:0:0:0:0:0:0:0:0:0:"
            "1:1764400000:0:0:0:0:0:0:0:0:0:0:0:0:0:0:0:0:0:0:0:0:0:0:0:0:0:0:0:0:0:0:0:0:0"
        )
        with pytest.raises(OperationalError):
            s.execute(text("DELETE FROM devices"))

    # 3. Notes write engine can write daily_notes while RO sees the sync token advance after sync
    notes_engine = build_notes_write_engine(db_path=db_file)
    notes_factory = build_write_session_factory(notes_engine)
    with notes_factory() as s:
        s.add(
            DailyNote(
                user_id=1,
                local_date="2026-11-29",
                notes="Refactored core DB engines",
                created_utc=1764400000,
                updated_utc=1764400000,
            )
        )
        s.commit()

    with rw_factory() as s:
        s.add(
            SyncRun(
                device_mac="AA:BB:CC:DD:EE:FF",
                user_id=1,
                started_utc=1764400000,
                finished_utc=1764400020,
                status="completed",
                tz_offset_min=540,
                lookback_days=7,
            )
        )
        s.commit()

    with ro_factory() as s:
        assert (
            get_sync_version_token(s) == "1:1764400020:0:1:1764400000:0:0:0:0:0:0:0:0:0:0:0:0:0:"
            "1:1764400000:0:0:0:0:0:0:0:0:0:0:0:0:0:0:0:0:0:0:0:0:0:0:0:0:0:0:0:0:0:0:0:0:0"
        )

    rw_engine.dispose()
    ro_engine.dispose()
    notes_engine.dispose()

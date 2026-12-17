"""Backwards-compatible v2 -> v3 migration for BLE smart scale support."""

from __future__ import annotations

import time

from sqlalchemy import Engine, inspect, text
from sqlalchemy.orm import Session

from core.db.models import Base, SchemaMigration


def ensure_v3_ble_scale_columns(engine: Engine) -> None:
    """Idempotently add v3 BLE scale columns, tables, and partial unique index."""
    Base.metadata.create_all(engine, checkfirst=True)
    inspector = inspect(engine)
    tables = set(inspector.get_table_names())

    alter_specs: list[tuple[str, str, str]] = [
        ("users", "birth_date", "VARCHAR(10)"),
        ("users", "weight_unit", "VARCHAR(8)"),
        ("users", "height_unit", "VARCHAR(8)"),
        ("users", "tape_unit", "VARCHAR(8)"),
        ("devices", "device_type", "VARCHAR(24) NOT NULL DEFAULT 'watch'"),
        ("devices", "driver_id", "VARCHAR(48)"),
        ("body_weight_logs", "bmi", "FLOAT"),
        ("body_weight_logs", "source_device_mac", "VARCHAR(32)"),
        ("body_weight_logs", "scale_slot_index", "INTEGER"),
        ("body_composition_details", "ratings_json", "TEXT"),
    ]

    with engine.begin() as conn:
        for table_name, col_name, col_type in alter_specs:
            if table_name not in tables:
                continue
            existing_cols = {c["name"] for c in inspector.get_columns(table_name)}
            if col_name not in existing_cols:
                conn.execute(text(f"ALTER TABLE {table_name} ADD COLUMN {col_name} {col_type}"))

        if "body_weight_logs" in tables:
            conn.execute(
                text(
                    "CREATE UNIQUE INDEX IF NOT EXISTS uq_body_weight_scale_natural "
                    "ON body_weight_logs (user_id, source_device_mac, measured_ts_utc) "
                    "WHERE source_device_mac IS NOT NULL AND deleted_utc IS NULL"
                )
            )


def migrate_v2_to_v3(engine: Engine) -> None:
    """Upgrade an existing v2 database in-place to v3 (idempotent)."""
    ensure_v3_ble_scale_columns(engine)
    now_utc = int(time.time())
    with Session(engine) as sess, sess.begin():
        if sess.get(SchemaMigration, 3) is None:
            sess.add(
                SchemaMigration(
                    version=3,
                    name="ble_scale",
                    applied_utc=now_utc,
                )
            )
